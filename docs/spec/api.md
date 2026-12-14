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

## 设置与后台通知（feature:settings）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/admin/accounts/:id/sync` | 无请求体；开始同步该邮箱并立即返回 `{ok:true}`，进度通过 SSE `account.status`（`syncing` → `idle`/`error`）到达。同步被服务端关闭（`SYNC_ENABLED=false`）时 409 |
| POST | `/api/admin/accounts/sync` | 无请求体；轮询所有邮箱，**全部完成后**才返回 `{ok:true, count}`（可能较久，客户端读超时 60 秒） |
| GET | `/api/admin/updates[?refresh=1]` | `{enabled, repo, latest: {tag, name, url, publishedAt, body} \| null, checkedAt, error}`。服务端缓存 GitHub 查询（成功 6 小时、失败 30 分钟），`refresh=1` 立即重查（最短间隔 1 分钟）。`enabled=false` 表示运维关闭了检查。不含服务端自身版本号 |
| PUT | `/api/auth/locale` | `{locale: "zh-CN" \| "en"}`；App 只在用户**主动**切换语言时调用（选「跟随系统」时发设备语言对应的值），不在启动时自动同步，避免与网页端互相覆盖 |
| GET | `/api/v1/threads?view=inbox&limit=50` | 后台检查用：按时间倒序的收件箱会话。判断新邮件用 `unread`、`latestMessageId`（全局递增，作水位线）、`lastDate`、`threadId`/`copyThreadIds`（同一封邮件被多个邮箱收到时服务端合并成一行，其余会话 id 列在 `copyThreadIds`） |

后台新邮件检查的行为见 [ADR 0012](../adr/0012-settings-and-background-notifications.md)；通知点击进入会话的 Intent 形状见 [security.md](security.md)。
