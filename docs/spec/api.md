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

## 阅读（`ReaderApi` + `MailApi.thread`，feature:reader）

缓存键 `thread:<threadId>`（整个 `MailThread` 的 JSON）。请求体字段为 null 时省略。

| 方法 | 路径 | 请求体 → 响应 |
|---|---|---|
| GET | `/api/v1/threads/:id` | → `{threadId, subject, messages[], copyThreadIds[], copiesFlagged}`；404 表示已不存在。`messages[]` 在列表字段之外还有 `text`、`html`（原始 HTML，未清洗）、`attachments[{index, filename, contentType, size, cid, inline}]`、`truncated`、`insight`、`labels`、`followUp`、`unsubscribe`、`translation`、`security` |
| POST | `/api/v1/messages/batch` | `{ids[], action, folderId?}` → `{updated?, moved?, deleted?, destination?, ids?}`。`action`：`read unread star unstar archive trash inbox junk move delete dismiss_needs_reply restore_needs_reply`；`move` 必须带 `folderId`；邮箱没有垃圾箱时 `junk` 返回 400 |
| PUT | `/api/v1/messages/:id/labels` | `{add?: id[], remove?: id[]}` → 该邮件现在的 `LabelBrief[]`（手动去掉的标签重新分析也不会再打回） |
| PUT | `/api/v1/messages/:id/follow-up` | `{dueAt}`（ISO-8601，晚于现在、一年内）或 `{done: true}` → `{id, status, dueAt}`；DELETE → `{ok}` |
| POST | `/api/v1/messages/:id/translate` | `{force}` → `Translation`（`html` 为替换了文字的原 HTML，纯文本邮件为 null）。AI 未启用 400；**排队已满 503 + `Retry-After: 30`**：客户端暂停翻译按钮这么多秒 |
| POST | `/api/v1/messages/:id/reanalyze` | 空 → 202 `{queued: true}`；只入队，完成后 `messages.updated` 事件，`insight.createdAt` 变化即完成 |
| POST | `/api/v1/messages/:id/unsubscribe` | 空 → `{method, status, message, url?, draftId?}`：`one-click`→`done|unconfirmed`，`mailto`→`done`（在发件箱排一封退订邮件），`link`→`opened`（只记录，网页由客户端打开）；失败 400 带原因 |
| GET | `/api/v1/messages/:id/attachments/:index[?inline=1]` | 附件字节。不带 `inline` 一律 `application/octet-stream` + `attachment`；`inline=1` 仅对 png/jpeg/gif/webp/bmp/pdf/text 返回真实类型，其余仍是 octet-stream。**文件名在 `Content-Disposition`，以邮件元数据为准** |
| GET | `/api/v1/messages/:id/raw` | 原始 RFC 822（`message/rfc822`，`attachment`） |

客户端约定：
- 附件与原始邮件用同一个带 Cookie 的 OkHttp 客户端流式写到 `cache/attachments/`，地址用占位主机 `http://damail.invalid/…`，由 `BaseUrlInterceptor` 改写到当前实例（含子路径前缀）。
- 正文里的 `cid:<Content-ID>` 改写为 `https://damail.invalid/api/v1/messages/<id>/attachments/<index>?inline=1`，只由 WebView 客户端接管，不会真的发到网络（ADR 0012）。
- `security.links[].href` 是服务端按 WHATWG URL 规范化后的地址；链接是否需要确认以此匹配（忽略末尾 `/` 差异），邮件整体 `dangerous` 时所有 http(s) 链接都需要确认。
- 实时：事件 `messages.updated`、`messages.new`、`followups.updated` 的 `accountId` 属于本会话的邮箱时，延迟 400 ms 重新拉取会话。
