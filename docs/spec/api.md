# DaMail 接口契约（App 视角）

服务端源码是最终依据：`server/src/api/*.ts`（路由）、`web/src/api.ts`（类型）。本文件记录 App
实际使用的接口与约定；新增接口时在对应小节追加。示例实例统一写作 `https://mail.example.com`。

## 通用约定

| 项 | 约定 |
|---|---|
| 认证 | 会话 Cookie `dm_session`（`POST /api/auth/login` 签发，30 天，HttpOnly） |
| 必带请求头 | `x-damail: 1`（非 GET 必需，CSRF 防护）、`x-damail-locale: zh-CN|en` |
| 请求体 | JSON；字段为 null 时省略（PATCH 语义为「不变」） |
| 错误 | 非 2xx 返回 `{"error": "<已本地化的说明>"}`；401 未登录；403 缺权限或缺请求头；409 冲突；413 过大；429 限流；502 邮件服务器失败；503 AI 排队已满（`Retry-After`） |
| 分页 | 游标：响应 `nextCursor`，下一页传 `cursor=` |
| 兼容性 | 客户端忽略未知字段，未知枚举值回退默认值（`DamailJson`） |
| 地址改写 | Retrofit baseUrl 是占位的 `http://damail.invalid/`，拦截器改写到当前实例（含子路径前缀） |

## 认证 `/api/auth`

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/auth/status` | `{needsSetup, user}`，用于判断地址是不是 DaMail、是否已初始化 |
| POST | `/api/auth/login` | `{username, password}` → `CurrentUser`；失败 401/429 带本地化 `error` |
| PUT | `/api/auth/locale` | `{locale}`，影响服务端通知、报告、AI 回答的语言 |
| ~~POST~~ | ~~`/api/auth/logout`~~ | **不使用**：会让所有设备下线（ADR 0005） |

## 实时事件 `GET /api/v1/events?userId=<id>`

SSE。事件：`ready`、`ping`（25 秒）、`messages.new {accountId, folderId, count}`、
`messages.updated {accountId, folderId}`、`account.status {accountId, status, error}`、
`drafts.updated {accountId, draftId, status}`、`followups.updated {accountId}`。
`userId` 与会话不符返回 409。60 秒没收到任何事件视为断线。

## 邮件读取（共享，`MailApi`）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/accounts` | `AccountSummary[]` |
| GET | `/api/v1/folders` | `Folder[]`，`specialUse` 为 IMAP 标志 |
| GET | `/api/v1/labels` | `Label[]` |
| GET | `/api/v1/stats` | `MailStats`，导航角标与概览 |
| GET | `/api/v1/threads` | `view` `account` `folder` `q` `cursor` `limit` → `{items, nextCursor}` |
| GET | `/api/v1/threads/:id` | `MailThread` |

`view` 取值：`inbox important unread starred waiting risky sent junk all`。

### 会话列表细节（feature:mail）

- `GET /api/v1/threads`：`view` 只在没有 `account`/`folder` 时随请求发送（和网页一致）；有 `q` 且没有 `view` 时服务端按「全部」搜。
  每页 `limit=50`，`nextCursor` 为 `null` 表示到底。`view=waiting` 不分页（忽略 `limit`/`cursor`，`nextCursor` 恒为 `null`）。
- 跨邮箱视图（没有 `account`/`folder`）里同一封邮件收到多个邮箱会合成一行：`copyThreadIds` 列出被并入的其他会话，
  对这一行做批量操作时 `threadIds` 要带上它们（网页的 `withCopies`）。
- `GET /api/v1/categories` → `[{key, name, description, i18n, color, builtin}]`，`name` 已按 `x-damail-locale` 本地化；
  `color`（分类、标签）是 Ant Design 预设色名（`blue`、`volcano`…），邮箱的 `color` 是 `#rrggbb`。
- `GET /api/v1/stats` 的 `labels` 以标签 id（字符串）为键，`categories` 以分类 key 为键，值为 `{total, unread}`。

## 邮件列表操作、AI 搜索与同步（feature:mail，`MailActionsApi`）

| 方法 | 路径 | 请求体 | 响应 |
|---|---|---|---|
| POST | `/api/v1/threads/batch` | `{threadIds: string[1..500], action}` | `{updated?, moved?, deleted?, destination?, ids?: number[]}` |
| POST | `/api/v1/messages/batch` | `{ids: number[], action, folderId?}` | 同上 |
| POST | `/api/v1/threads/mark-read` | `{view?, account?, folder?, q?}`（和会话列表同一组筛选） | `{updated}` |
| POST | `/api/v1/search/semantic` | `{q: string(1..500), limit?: 1..50}` | `{intent, filters, keywords: string[][], relaxed: none\|keywords\|filters, candidates, items: SemanticItem[]}` |
| POST | `/api/admin/accounts/sync` | 无 | `{ok, count}` |
| POST | `/api/admin/accounts/:id/sync` | 无 | `{ok}` |

- `threads/batch` 的 `action`：`read` `unread` `star` `unstar` `archive` `inbox` `trash` `delete` `dismiss_needs_reply` `restore_needs_reply`。
  服务端按会话挑选要处理的邮件：已读处理所有未读；标未读、加星标只处理最新一封；`archive` 只移收件箱里的；`inbox` 只移垃圾邮件里的；
  `trash` 跳过已在垃圾箱的；`delete`（彻底删除）只删垃圾箱里的；需回复的两个动作只处理对应状态的邮件。没有可处理的邮件时返回 `{updated:0,moved:0,ids:[]}`。
- App 里的「删除」用 `trash`（可恢复），只有在「已删除」文件夹里才用 `delete`，并先确认。
- 会话接口没有 `junk`；「移到垃圾邮件」先 `GET /api/v1/threads/:id` 取每个会话里不在垃圾邮件文件夹的邮件 id，再 `messages/batch {ids, action:"junk"}`。
  邮箱没有垃圾邮件文件夹时返回 400 `This mailbox has no "Junk" folder`（已本地化）。
- 同步：服务端 `SYNC_ENABLED=false` 时 409。同步是异步的，结果以 `messages.new`、`account.status` 事件到达。
- `semantic` 每次调用两次模型：只在用户明确点「AI 搜索」时调用；没启用 AI 返回 400 `AI search failed: AI is not enabled`。
  `SemanticItem`：`{id, threadId, accountId, accountEmail, folder, subject, fromName, fromAddress, date, snippet, seen, flagged, hasAttachments, category, priority, summary, reason}`。
- 失败的邮件服务器操作返回 502（文本是服务端本地化的），如 `Mail server operation failed: …`；列表据此回滚乐观更新。

## 其余接口（由各功能负责人补充完整的请求/响应说明）

| 区域 | 接口 |
|---|---|
| 邮件操作 | `POST /api/v1/threads/batch {threadIds, action}`、`POST /api/v1/messages/batch {ids, action, folderId?}`、`POST /api/v1/threads/mark-read`、`POST /api/v1/threads/labels`、`GET /api/v1/categories`、`GET /api/v1/messages`、`POST /api/v1/search/semantic` |
| 阅读 | `GET /api/v1/messages/:id`、`/attachments/:index[?inline=1]`、`/raw`；`POST .../reanalyze`、`.../translate`、`.../unsubscribe`；`PUT/DELETE .../follow-up`；`PUT .../labels` |
| 草稿 | `GET/POST /api/v1/drafts`、`GET/PATCH/DELETE /api/v1/drafts/:id`、`POST .../attachments`（multipart `file`）、`DELETE .../attachments/:index`、`POST .../send`、`.../cancel`、`.../reject`、`.../submit` |
| 联系人 | `GET /api/v1/contacts`（补全）、`GET /api/admin/contacts`、`PUT /api/v1/contacts/:address/alias`、`GET/POST/DELETE /api/admin/ignored-senders` |
| 订阅 | `GET /api/v1/subscriptions` |
| 统计与报告 | `GET /api/v1/analytics?days=`、`GET /api/v1/reports`、`GET/DELETE /api/v1/reports/:id`、`POST /api/admin/reports/generate` |
| 助手 | `GET /api/admin/assistant/models`、`GET/PATCH/DELETE /api/admin/assistant/conversations[/:id]`、`POST /api/admin/assistant/chat`（SSE，每条 `data:` 为 JSON 事件） |
| 邮箱 | `POST /api/admin/accounts/:id/sync`、`POST /api/admin/accounts/sync` |
| 其他 | `GET /api/admin/icons/:domain`（发件人图标）、`GET /api/admin/updates` |

> 注意：`/api/admin/*` 只接受会话 Cookie，API Key 访问会 401。
