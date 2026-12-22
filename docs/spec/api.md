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

## 访问网关（Cloudflare Access、SSO 代理）

服务器前面可能还有一层网关，它的回答不是 DaMail 的回答。App 的约定（实现与理由见 [ADR](../adr/0018-access-gate-and-onboarding.md)）：

| 网关的回答 | 判断 |
|---|---|
| 重定向到**另一个主机**（Cloudflare：`<team>.cloudflareaccess.com/cdn-cgi/access/login/…`） | 网关；**不跟随**，抛 `DamailException.Gated` |
| 401/403 且 `Content-Type` 不是 JSON（DaMail 的错误永远是 `{"error"}`） | 网关 |
| `/api/` 下 2xx 的 `text/html`（附件、`/raw`、`/api/auth/status`、`/api/admin/channels/webpush/vapid` 除外） | 网关（登录页冒充 API） |
| 同主机的重定向（http→https、斜杠） | 普通重定向，照常跟随 |

- 服务令牌：每个请求带 `CF-Access-Client-Id` 与 `CF-Access-Client-Secret`，**只发给与服务器协议、主机、端口完全一致的请求**；网关仍然拒绝则是「令牌被拒绝」。
- 网关 Cookie（`CF_Authorization`、`CF_Binding`、`CF_AppSession` 等）与 `dm_session` 存在同一个 Cookie 罐里，只对服务器主机保存和发送（host-only）。
- `DamailException.Gated` 是 `Unauthorized` 的子类：只关心「没授权」的调用方（后台检查、SSE 重连）自动安静；会话不会因它退出登录。需要区分时先判断 `Gated`。
- SSE（`LiveEventSource`）、助手流（`AssistantStream`）、Coil、阅读页内嵌图与附件都走同一个客户端，遇到网关同样失败为 `Gated`（流式的在 `onFailure` 里映射）。
- 恢复访问后 `AccessGate.epoch` 递增；`LiveEvents` 重连并补发一组未限定账号的 `MessagesUpdated`/`DraftsUpdated`/`FollowUpsUpdated`（账号 id 为 0）。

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
- **搜索条件比较的是单封邮件，不是会话。** 会话只要有一封匹配就出现，行的 `lastDate`、`latestMessageId`、`insight` 是**最新的匹配邮件**的；
  而 `labels`、`unread`、`flagged`、`messageCount` 是**整个会话**的，包括已发送、归档里的邮件。由此：
  - 行上有标签 X，不等于 `view=inbox&q=label:X` 能查到它（标签可能只在已发送的那封上）；行上的分类 a 则一定能用 `category:a` 查到。
  - 同一会话在 `label:X` 里的位置是最新一封带 X 的邮件的位置，可能比在收件箱里靠后；`label:X is:unread` 要求**同一封**既带 X 又未读。
  - 一个会话的几封邮件分类不同时，会出现在几个 `category:` 查询里。
- 条件的组合：`category:a category:b` 是「或」；`label:a label:b`、`category:a label:b` 是「且」。`-label:a` 能排除（同样按单封邮件），`-category:a` 不起作用。
- 标签名按任一语言的名称精确比较，不分大小写。带空格的必须写成 `label:"a b"`，不带空格而含引号的直接写；既有空格又有引号的写不出来（换另一种语言的名称）。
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
| POST | `/api/v1/threads/mark-read` | `{view?, account?, folder?, q?}`（和会话列表同一组筛选；只标记匹配的邮件，不给 `q` 就是整个视图） | `{updated}` |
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

## 草稿与发件箱（`DraftsApi`，由 `DraftRepository` 使用）

写信与发件箱共用。服务端：`server/src/api/v1.ts`、`services/drafts.ts`；非 GET 都要 `x-damail: 1`。
草稿的状态：`draft`（可编辑）→ `pending`（Agent 提交，待用户审批）→ `queued`（已排队，`sendAt` 前可撤销）→ `sending` → `sent`；
`failed`、`rejected` 可编辑，保存后回到 `draft`。可编辑状态：`draft pending failed rejected`，其余 409。

| 方法 | 路径 | 请求 | 响应 / 说明 |
|---|---|---|---|
| GET | `/api/v1/drafts` | `status=a,b`（逗号分隔）`thread=` `limit=`（最多 200，默认 100） | `DraftSummary[]`（含 `accountEmail` `snippet` `attachmentCount`），按 `updatedAt` 倒序。发件箱发两个请求：`status=draft,pending,queued,sending,failed,rejected&limit=200` 与 `status=sent&limit=20`，避免已发送把旧的待审批挤出结果 |
| GET | `/api/v1/drafts/:id` | | `Draft` + `preview` + **`sendDelaySec`**（撤销窗口，默认 10） |
| POST | `/api/v1/drafts` | `{mode: new\|reply\|replyAll\|forward, sourceMessageId?, accountId?, to?}` | 201 `Draft`。回复/转发由服务端填收件人、主题（`Re:`/`Fwd:`）、引用 `quoteText`、发件别名；`accountId` 只有新邮件且有多个邮箱时必填。`to` 可写成 `"Name <a@b>, c@d"`，任何一个地址不合法整个请求 400 |
| PATCH | `/api/v1/drafts/:id` | 见下 | `Draft`（`revision` +1）。**不带** `revision`，服务端在读写之间检查，撞上并发修改返回 409 |
| DELETE | `/api/v1/drafts/:id` | | `{ok:true}`；`queued`/`sending` 返回 409（先撤销） |
| POST | `/api/v1/drafts/:id/attachments` | multipart，字段 `file` | `Draft`（含新 `attachments[]`：`path filename contentType size`）。请求体上限 = 附件上限 + 1 MB，超过 413 `{"error": …}`；单文件或总大小超限 400 |
| DELETE | `/api/v1/drafts/:id/attachments/:index` | | `Draft`；按下标，同样可能 409 |
| POST | `/api/v1/drafts/:id/send` | `{sendAt?, delaySec?, revision?}` | `Draft`（`status: queued`，`sendAt` = 发送时刻）。**`pending` 草稿批准时必须带 `revision`**（缺少 400），与服务端当前版本不符 409「草稿内容已被修改」；`sendAt` 为 ISO 时间，最多一年后，已过去则按正常延迟发 |
| POST | `/api/v1/drafts/:id/cancel` | 无请求体 | `Draft`（回到 `draft`，`sendAt: null`）；已开始发送 409 |
| POST | `/api/v1/drafts/:id/reject` | `{reason?}`（≤ 500） | `Draft`（`rejected`，`error` = 原因）；只有会话登录可用，只能拒绝 `pending` |
| GET | `/api/v1/contacts` | `q=`（空返回 `[]`） | `[{name?, address, alias?}]`，最多 10 个；`alias` 是本地备注名，只用于显示，收件人仍用 `name` |
| GET | `/api/admin/accounts` | | 邮箱配置，写信只读 `id` 和 `signatureHtml`；只接受会话 Cookie |

PATCH 的请求体：**每次发送全部可编辑字段**（`DraftFields.toPatchJson`）——服务端对缺少的字段保持原值，会留住用户没看到的改动（比如 Agent 后来加的密送），清空收件人必须发 `[]`。
`fromAddress`（回到主地址）、`bodyHtml`（没有 HTML）、`followUpDays`（不提醒）要显式发 JSON `null`，`DamailJson` 默认省略 null，所以请求体手工构造成 `JsonObject`。

```json
{"accountId": 1, "fromAddress": null,
 "to": [{"name": "Ann", "address": "ann@example.com"}], "cc": [], "bcc": [],
 "subject": "…", "body": "<纯文本>", "bodyHtml": "<p>…</p>", "bodyFormat": "rich",
 "includeSignature": true, "includeQuote": true, "followUpDays": null}
```
`bodyFormat`：`rich` 是编辑器输出（发送时服务端补内联样式），`html` 是用户写的源码（原样发出）。只改 `body` 不带 `bodyHtml` 会清掉 `bodyHtml`。
`revision` 每次改收件人、正文、附件都加一（取消/发送不加）；客户端取各响应里最大的，发送时带上。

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

## AI 助手 `/api/admin/assistant`

只接受会话 Cookie。请求体字段为 null 时省略。实现：`AssistantApi`、`AssistantStream`（`core/network/.../api/`），模型 `core/model/.../Assistant.kt`。
缓存键：`assistant:conversations`、`assistant:conversation:<id>`、`assistant:models`。

| 方法 | 路径 | 请求 → 响应 |
|---|---|---|
| GET | `/models` | → `{channels: [{id, name, provider, models: string[]}], default: {channelId, model, provider, effort}}`；`provider` 为 `anthropic`/`openai`/`openai-responses`，`effort` 可空 |
| GET | `/conversations` | → `{items: [{id, title, updatedAt}]}`，最新在前，最多 200 |
| GET | `/conversations/:id` | → `{id, title, updatedAt, messages: Message[]}`；不存在 404「会话不存在」 |
| PATCH | `/conversations/:id` | `{title}`（去空白后 1–60 字）→ `{id, title}` |
| DELETE | `/conversations/:id` | → `{ok: true}` |
| POST | `/chat` | 见下，返回 SSE |
| GET | `/api/v1/messages/:id?format=text` | 引用的邮件，只取 `threadId`（打开 `Route.Thread`） |

`Message`：`{role: user|assistant, content, context?: {threadId, subject}, steps?: Step[], error?, model?, channelName?, thinking?, thinkingMs?, usage?}`；
`Step`：`{id, label, status: running|ok|error, summary?, draftId?}`；`usage`：`{inputTokens, outputTokens, cacheReadTokens, cost|null, durationMs, rounds, genMs?, ttftMs?}`。
用户点「停止」时服务端存入的 `error` 与步骤 `summary` 都是固定字符串 `已停止`（不随语言），客户端自行翻译。

### 对话 `POST /chat`

请求体：`{content (1–20000 字), conversationId?, channelId?, model?, effort?: low|medium|high|xhigh|max, context?: {threadId}}`。
不传 `conversationId` 新建会话；给了 `model` 时 `channelId` 必须是存在的渠道（否则流内 `error`），渠道里没有这个模型则服务端静默用默认配置；不给 `model`/`channelId` 用模型配置里的助手默认；`effort` 不传用模型配置里的值。App 只在用户选了有效的模型/强度时才带这些字段。
`context.threadId` 必须是当前用户能看到的会话，主题以数据库为准，客户端不必传 `subject`。

响应 `200 text/event-stream`，每个块是一行 `data: <json>`（没有 `event:`、没有心跳），`type` 区分：

| type | 字段 | 说明 |
|---|---|---|
| `conversation` | `id`, `title` | 第一个事件；新会话的 id 与占位标题（第一句话前 30 字），已有会话回显当前标题 |
| `title` | `id`, `title` | 新会话的 AI 标题，回答期间到达 |
| `model` | `model`, `channelName` | 本次实际使用的模型 |
| `thinking` | `delta` | 思考摘要增量（App 不显示） |
| `text` | `delta` | 回答正文增量，含 `\n\n` 分隔与「工具调用次数达到上限」之类的追加文本 |
| `tool` | `id`, `name`, `label` | 工具调用开始，`label` 已本地化（「搜索邮件：账单」） |
| `tool_done` | `id`, `ok`, `summary`, `draftId?` | 工具结束；`draftId` 表示已生成待审批草稿（去发件箱审批） |
| `usage` | `inputTokens`, `outputTokens`, `cacheReadTokens`, `cost`, `durationMs`, `rounds`, `genMs?`, `ttftMs?` | 整个回答的用量（App 只保存不显示） |
| `error` | `message` | 回答失败（本地化文本，可能很长）；之后流仍正常结束 |
| `done` | — | 结束；**不保证出现**，流被关闭即结束 |

- 请求本身被拒绝时没有 SSE：400（内容为空等）、404（会话不存在）、401、`{"error": 本地化文本}`。AI 排队已满在这个接口里是流内 `error` 事件；服务端的全局处理器对同类错误返回 503 + `Retry-After: 30`，App 两种都按「一行文字 + 重试」处理，不读 `Retry-After`。
- 「AI 未启用」（没配模型）：`conversation`，然后 `error`「AI 未启用，请先在「模型配置」里配置模型」，流结束；会话和这条失败的回答都已被服务端保存。
- 客户端关闭连接 = 停止生成：服务端中止上游请求，把已生成的内容存进会话（没有任何内容也没有步骤时存 `error: 已停止`）。
- 回答里用 `[#<邮件 id>]` 引用邮件（消息 id，不是会话 id）。
- 客户端忽略未知 `type`、非 JSON 块和缺必需字段的事件；文本增量约每 50 ms 合并一次再渲染。
- 空闲读超时放宽到 300 秒：模型长时间思考时服务端不发任何字节。

## 设置与后台通知（feature:settings）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/admin/accounts/:id/sync` | 无请求体；开始同步该邮箱并立即返回 `{ok:true}`，进度通过 SSE `account.status`（`syncing` → `idle`/`error`）到达。同步被服务端关闭（`SYNC_ENABLED=false`）时 409 |
| POST | `/api/admin/accounts/sync` | 无请求体；轮询所有邮箱，**全部完成后**才返回 `{ok:true, count}`（可能较久，客户端读超时 60 秒） |
| GET | `/api/admin/updates[?refresh=1]` | `{enabled, repo, latest: {tag, name, url, publishedAt, body} \| null, checkedAt, error}`。服务端缓存 GitHub 查询（成功 6 小时、失败 30 分钟），`refresh=1` 立即重查（最短间隔 1 分钟）。`enabled=false` 表示运维关闭了检查。不含服务端自身版本号 |
| PUT | `/api/auth/locale` | `{locale: "zh-CN" \| "en"}`；App 只在用户**主动**切换语言时调用（选「跟随系统」时发设备语言对应的值），不在启动时自动同步，避免与网页端互相覆盖 |
| GET | `/api/v1/threads?view=inbox&limit=50` | 后台检查用：按时间倒序的收件箱会话。判断新邮件用 `unread`、`latestMessageId`（全局递增，作水位线）、`lastDate`、`threadId`/`copyThreadIds`（同一封邮件被多个邮箱收到时服务端合并成一行，其余会话 id 列在 `copyThreadIds`） |

后台新邮件检查的行为见 [ADR 0013](../adr/0013-settings-and-background-notifications.md)；通知点击进入会话的 Intent 形状见 [security.md](security.md)。

### Web Push 渠道（UnifiedPush，[ADR 0026](../adr/0026-unifiedpush.md)）
模型 `core/model/.../Channels.kt`，接口 `core/network/.../api/ChannelsApi.kt`。只接受会话 Cookie（API Key 返回 401）。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/admin/channels` | `{items: [{id, name, type, events, enabled, …}], events, types}`，**每个版本都有、永远回 JSON**。App 读两样：**`types` 含 `"webpush"` 才表示服务端支持 Web Push**（`ChannelList.types`，没有该字段按不支持；这是判断功能的唯一依据），和 `items[].id`（`ChannelRef`，其余忽略），用来确认登记的渠道还在——服务端在端点回 404/410 时会删除渠道，分发器之后仍报同一个端点，所以只看端点摘要发现不了；明确不在 → 重新注册并 `POST`。一次 `reconcile` 最多一次列表请求加一次 vapid 请求；列表失败或读不出 → 「未知」，什么都不改 |
| GET | `/api/admin/channels/webpush/vapid` | `{publicKey}`（base64url，未压缩 P-256，87 字符）；第一次调用时服务端生成密钥对。**只在上面的列表 `types` 含 `webpush` 之后才请求**：没有这个路由的服务端（官方镜像）对任何未知路由回 SPA 的网页（`200 text/html`，不是 404），网络层会把它当成访问网关，App 就会每次启动都弹「需要访问权限」。仍保留保护：这个请求回 404 或不是 JSON 按不支持处理；网络错误、5xx、网关、401 按「未知」处理 |
| POST | `/api/admin/channels` | `{name: "DaMail Android · <机型>", type: "webpush", config: {endpoint, p256dh, auth}, events: ["message.received"], enabled: true}` → 201，只用返回的 `id` |
| PATCH | `/api/admin/channels/:id` | `{config: {endpoint, p256dh, auth}}`（端点或密钥变了）→ 200；**只发 `config`**，不发 `events`、`enabled`、`name`（那是用户在网页端设置的，会被覆盖）；**404 = 渠道已不存在**（服务端在推送服务器回 404/410 时自己删除），App 改为 `POST` |
| DELETE | `/api/admin/channels/:id` | `{ok:true}`，渠道不存在时也是 200。退出登录前和关闭开关时调用（最多等 3 秒，失败照常继续） |

- `endpoint` 是推送服务器给的能力 URL，`p256dh`（未压缩 P-256 公钥）和 `auth`（16 字节）是连接库为这次注册生成的密钥，三者都是 base64url。
  `WebPushConfig.toString()` 不输出它们；日志里也不记录。
- 推送正文是服务端 `webhook` 同形的 JSON：`{event, title, body, url?, copy?, data?, timestamp}`，明文不超过 3800 字节。
  App 只读 `event`、`title`、`body`；`message.received`/`message.important` 触发一次新邮件检查，其余事件原样显示。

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
- 正文里的 `cid:<Content-ID>` 改写为 `https://damail.invalid/api/v1/messages/<id>/attachments/<index>?inline=1`，只由 WebView 客户端接管，不会真的发到网络（ADR 0017）。
- `security.links[].href` 是服务端按 WHATWG URL 规范化后的地址；链接是否需要确认以此匹配（忽略末尾 `/` 差异），邮件整体 `dangerous` 时所有 http(s) 链接都需要确认。
- 实时：事件 `messages.updated`、`messages.new`、`followups.updated` 的 `accountId` 属于本会话的邮箱时，延迟 400 ms 重新拉取会话。
