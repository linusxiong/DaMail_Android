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
| 联系人 | `GET /api/v1/contacts`（补全）、`GET /api/admin/contacts`、`PUT /api/admin/contacts/:address/alias`、`GET/POST/DELETE /api/admin/ignored-senders`（详见下文） |
| 订阅 | `GET /api/v1/subscriptions`（详见下文） |
| 统计与报告 | `GET /api/v1/analytics?days=`、`GET /api/v1/reports`、`GET /api/v1/reports/:id`、`POST /api/admin/reports/generate`、`DELETE /api/admin/reports/:id`（详见下文） |
| 助手 | `GET /api/admin/assistant/models`、`GET/PATCH/DELETE /api/admin/assistant/conversations[/:id]`、`POST /api/admin/assistant/chat`（SSE，每条 `data:` 为 JSON 事件） |
| 邮箱 | `POST /api/admin/accounts/:id/sync`、`POST /api/admin/accounts/sync` |
| 其他 | `GET /api/admin/icons/:domain`（发件人图标）、`GET /api/admin/updates` |

> 注意：`/api/admin/*` 只接受会话 Cookie，API Key 访问会 401。

## 概览、统计、报告、联系人、订阅（feature:home、feature:people）

模型见 `core/model/.../Insights.kt`、`People.kt`，接口见 `core/network/.../api/InsightsApi.kt`、`PeopleApi.kt`。
以下均为 JSON；`/api/admin/*` 只接受会话 Cookie（API Key 返回 401），其余 GET 两种凭证都行。

### 概览
没有专用接口，由已有接口拼成（缓存键 `stats` 与 `overview`）：

| 内容 | 请求 |
|---|---|
| 计数 | `GET /api/v1/stats`（`MailStats`，与邮件模块共用缓存键 `stats`） |
| 需要回复 | `GET /api/v1/threads?view=inbox&q=is:needs-reply -is:answered&limit=30`（取前 5 条，条数作计数；有 `nextCursor` 表示不止） |
| 重要未读 | `GET /api/v1/threads?view=important&q=is:unread&limit=5` |
| 待审批草稿数 | `GET /api/v1/drafts?status=pending`（只数条数，只读 `id`） |
| 今日摘要与待付账单 | `GET /api/v1/reports?kind=daily&limit=1`，其 `periodEnd` 在两天内才取 `GET /api/v1/reports/:id` |

### 统计 `GET /api/v1/analytics?days=7|30|90|365`
其它 `days` 返回 400。响应：`days start until bucket('day'|'week')`、`totals{received receivedPrev sent sentPrev senders analyzed needsReply replied}`、
`series[{date(YYYY-MM-DD) received sent}]`（365 天按周汇总，`date` 为周一）、`heatmap[7][24]`（第一维 0=周日）、
`categories[{category label count unread}]`（`category=unanalyzed` 表示未分析）、`senders[{address name count unread last}]`（前 10）、
`domains[{domain count}]`（前 8）、`accounts[{accountId name email received sent}]`、`backlog{d1 d7 d30 older}`（收件箱未读按邮件年龄，与时间范围无关）。
只限定部分邮箱的 API Key 返回 403。缓存键 `analytics:<days>`。

### 报告
| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/reports?kind=daily\|weekly&limit=` | `[{id kind title periodStart periodEnd createdAt received}]`，新的在前，`limit` 最大 200 |
| GET | `/api/v1/reports/:id` | 上面的字段（无 `received`）加 `data`、`summary`（AI 简报纯文本，行首可带 `-`）、`summaryError` |
| POST | `/api/admin/reports/generate` | `{kind, date?}`，`date` 为周期内任意一天 `YYYY-MM-DD`，缺省 = 上一个完整周期；周期还没开始返回 400；返回完整报告（同一周期会覆盖），可能要几十秒（AI 简报） |
| DELETE | `/api/admin/reports/:id` | `{ok:true}` |

`data` 字段：`until received receivedPrev sent unreadNow analyzed verificationCount byAccount byCategory byDay topSenders important needsReply bills drafts`；
`bills[]` 在条目字段（`id threadId subject from summary date accountId`）之外有已格式化的 `amount`（字符串，可空）和 `dueDate`（`YYYY-MM-DD`，可空）。
`title` 与 `periodStart` 按**服务器时区**生成，App 直接显示 `title`，不用本机时区重算日期。缓存键 `reports`（列表）、`report:<id>`。

### 联系人与忽略名单（`/api/admin`）
| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/admin/contacts?q=&sort=count\|recent\|sent&ignored=1&limit=&offset=` | `{total, items:[{address name alias received sent lastDate ignored}]}`，偏移分页，`limit` 1–200（默认 50） |
| PUT | `/api/admin/contacts/:address/alias` | `{alias}`（≤100 字，空串 = 去掉备注）→ `{address, alias\|null}` |
| GET | `/api/admin/ignored-senders` | `[{pattern createdAt}]`，`pattern` 是地址或 `@域名`（含子域名） |
| POST | `/api/admin/ignored-senders` | `{pattern}` → `{pattern, removedInsights}`：同时删除该发件人已有的 AI 分析；格式不对返回 400 |
| DELETE | `/api/admin/ignored-senders/:pattern` | → `{pattern}`；`pattern` 原样放进路径（`@example.com` 不需要转义）。只删精确匹配的一条，所以由 `@域名` 忽略的联系人要删域名那条 |

`contacts[].ignored` 已包含域名匹配；要知道是哪一条，对照 `ignored-senders`（`matchedIgnorePattern`）。缓存键 `contacts` 只存不带搜索、按往来排序的第一页。
`GET /api/v1/ignored-senders` 与 `/api/admin/ignored-senders` 等价，但需要 `automation` 权限，App 用 `/api/admin`。

### 订阅 `GET /api/v1/subscriptions`
带 `page`（从 1 开始）时返回分页：`?days=90&page=1&pageSize=50&filter=all|ignored|unsubscribed&sort=count|openRate|lastDate&order=asc|desc`
→ `{items, total, counts{all ignored unsubscribed}}`；不带 `page` 返回至多 300 条的数组（App 不用）。`days` 7–365，`pageSize` 1–200。
`items[]`：`accountId listKey name address count unread lastDate latestMessageId threadId oneClick method('one-click'|'mailto'|'link') fromBody url?(仅 link) unsubscribed{method status at}|null`。
`filter=ignored` 的含义是「很少打开」（没退订、近 N 天至少 3 封、打开率低于 20%）。`unsubscribed.status` 为 `failed` 时不算已退订。缓存键 `subscriptions:<filter>`（第一页）。

### 退订 `POST /api/v1/messages/:id/unsubscribe`
无请求体（需要 `x-damail: 1` 与 `send` 权限）。`:id` 用订阅行的 `latestMessageId`。响应 `{method, status, message, url?, draftId?}`：

| method | status | 含义与 App 的处理 |
|---|---|---|
| `one-click` | `done` | 对方接受了 RFC 8058 请求 → 提示 `message` |
| `one-click` | `unconfirmed` | 对方没及时响应，可能已生效 → 提示 `message` |
| `mailto` | `done` | 已用收件邮箱排队一封退订邮件（`draftId`），发出前可在发件箱撤销 → 提示 `message`，带「发件箱」入口 |
| `link` | `opened` | 只记录为已打开；`url` 是退订网页 → 在 Custom Tab 打开（App 在发请求前就打开行里的 `url`，与网页端一致） |

失败返回 400 与本地化的 `error`（一键退订失败还会把该行记为 `failed`，仍可重试）。成功后 App 重新取第一页，行会在筛选之间移动。
