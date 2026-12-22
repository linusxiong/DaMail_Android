# 功能清单

范围依据 [ADR 0006](../adr/0006-scope-app-vs-web.md)。状态：⬜ 未开始 · 🟨 进行中 · ✅ 完成。

## 首次引导与访问网关（feature:auth）

| 功能 | 接口 | 状态 |
|---|---|---|
| 向导：欢迎 → 服务器地址 → 网关（仅检测到时）→ 账号 → 通知权限（Android 13+）→ 完成；每步只有标题和输入/按钮 | `GET /api/auth/status`、`POST /api/auth/login` | ✅ 返回在步骤间移动；步骤、地址、用户名在旋转和进程被杀后保留（不存密码、令牌） |
| 地址探测：规范化（补 `https://`）、是不是 DaMail、有没有网关；`http://` 显示警告图标 | `GET /api/auth/status` | ✅ |
| 退出登录后回到服务器步骤，预填上次的地址、用户名、Client ID | 本地 | ✅ 会话被服务端结束（401）时保留网关凭证，向导自动跳过网关步骤 |
| 网关：浏览器登录（应用内 WebView，邮箱 PIN/Google/GitHub/SSO 均可，取 Cookie 后清空 WebView） | 本地 + 探测 | ✅ Google 禁止内嵌 WebView 的 OAuth，用服务令牌（[ADR](../adr/0018-access-gate-and-onboarding.md)） |
| 网关：Cloudflare Access 服务令牌（Client ID + Secret，只发给服务器源，退出登录时清除） | 请求头 `CF-Access-Client-Id/Secret` | ✅ 被撤销的令牌显示「令牌被拒绝」 |
| 会话中网关过期：全局「重新验证」对话框，不退出登录；恢复后 SSE 重连并刷新收件箱、概览、发件箱 | | ✅ 「稍后」后 2 分钟内不再弹；后台新邮件检查在网关拦截时安静跳过 |

## 邮件（feature:mail）

| 功能 | 接口 | 状态 |
|---|---|---|
| 统一收件箱（会话列表，游标分页，下拉刷新，加载更多） | `GET /api/v1/threads` | ✅ |
| 视图：收件箱/旗标/重要/需回复/等待回复/未读/已发送/所有邮件/垃圾/风险 | `view=` | ✅ 「邮件」标签的邮箱页（智能邮箱，[0028](../adr/0028-apple-mail-design.md)），右上角「编辑」可隐藏不用的；「所有邮件」「垃圾邮件」仅在有对应文件夹时出现 |
| 草稿与待发送入口 | `Route.Outbox`，`draftsTotal` | ✅ 邮箱页的一行，带数量 |
| 再点当前底栏标签：列表回到顶部、大标题展开 | — | ✅ |
| 按邮箱、文件夹筛选；分类（`category:`）、标签（`label:`）、需回复（`is:needs-reply`） | `account=` `folder=` `q=` | ✅ 邮箱页里每个邮箱一组可折叠的文件夹（嵌套的按层级缩进）；标签只列「侧栏显示」的；「只看未读」开关（`is:unread`）是列表底部工具条左侧的筛选钮 |
| 视图计数 | `GET /api/v1/stats` | ✅ 邮箱页每行右侧（未读半粗），实时事件后、回到页面时刷新 |
| 列表行：发件人头像、主题、摘要、时间、未读、旗标、附件、标签、分类、风险、需回复、等回复信息 | | ✅ |
| 收件箱分类标签：主要、用户自己组合的标签（默认交易、动态、推广）、所有邮件；可切成一个列表 | `view=inbox&q=category:…`、`view=inbox&q=label:…` | ✅ 一个标签由若干分类和邮件标签组成（ADR 0029），几次查询按时间合并；「主要」含未分析的邮件，在手机上从收件箱里去掉归别的标签的 |
| 自定义收件箱分类：开关、新建、改名、图标、颜色、排序、删除、恢复默认；每页包含哪些 AI 分类和标签 | `GET /api/v1/categories`、`GET /api/v1/labels`；设置存在本地 | ✅ 设置 → 收件箱分类。最多 8 页，一个分类或标签只属于一页，见 [0029](../adr/0029-custom-inbox-tabs.md) |
| 滑动（更多/旗标/归档或删除，右滑已读未读）、操作面板与多选批量：已读/未读/旗标/归档/移到文件夹/移到收件箱/删除/垃圾/取消需回复 | `POST /api/v1/threads/batch` | ✅ 乐观更新，失败回滚；删除、彻底删除、移到垃圾邮件先确认（[ui.md](ui.md) 的「什么操作要先确认」）；移到垃圾邮件、移到文件夹在会话接口里没有，改走 `POST /api/v1/messages/batch` |
| 全部标为已读 | `POST /api/v1/threads/mark-read` | ✅ 按当前列表和分类标签的范围，需确认；「主要」和涉及邮件标签的分类标签逐个会话标记（接口不知道归属） |
| 手动同步（单个/全部邮箱） | `POST /api/admin/accounts/:id/sync`、`/accounts/sync` | ✅ 邮箱页下拉 = 同步全部邮箱；列表的菜单项范围随当前列表；请求期间禁用菜单项，不显示顶栏转圈（见 [0022](../adr/0022-mail-sync-indicator.md)） |
| 搜索：关键词与搜索语法（中文写法转换同网页） | `GET /api/v1/threads?q=` | ✅ 快捷筛选、最近搜索、条件补全、范围切换（所有邮箱 / 来源列表）；发件人/收件人的联系人补全未做 |
| AI 语义搜索结果 | `POST /api/v1/search/semantic` | ✅ |
| 实时刷新（SSE `messages.*`、`account.status`） | `GET /api/v1/events` | ✅ 同时处理 `followups.updated`，事件突发合并为一次刷新 |

## 阅读（feature:reader）

| 功能 | 接口 | 状态 |
|---|---|---|
| 会话详情：多封邮件折叠/展开（最新、未读、定位的那封默认展开；全部展开/收起在操作面板），收件人详情，邮箱与文件夹；地址点开：写信、复制、TA 发来/发给 TA 的邮件；上一封/下一封（按打开它的列表的顺序） | `GET /api/v1/threads/:id` | ✅ 不处理合并副本（`copyThreadIds`，路由里没有「合并视图」标记） |
| HTML 正文（WebView，禁 JS，默认拦截远程图片，可单次加载），通栏：版式邮件占满屏宽、文字类邮件留边距；纯文本正文（可选择、链接可点） | | ✅ 见 ADR 0017、0019、0028 |
| 内嵌图片（cid）与附件列表：预览、下载、分享 | `GET /api/v1/messages/:id/attachments/:index` | ✅ 预览交给系统应用（FileProvider + 选择器）；保存到「下载」 |
| 打开时标为已读；旗标、已读/未读、归档、删除、移动、垃圾 | `POST /api/v1/messages/batch` | ✅ 工具条作用于整个会话，操作面板作用于一封；删除、移到垃圾邮件先确认；处理完去下一封 |
| AI 洞察：摘要（主题下面，可隐藏；没有时点「总结」）、分类、优先级、验证码（一键复制）、金额、截止日期、快递单号、待办；重新分析 | `POST /api/v1/messages/:id/reanalyze` | ✅ |
| 翻译 / 显示原文 / 重新翻译 | `POST /api/v1/messages/:id/translate` | ✅ 503 按 `Retry-After` 暂停 |
| 安全提示（可疑/危险、信号、SPF/DKIM/DMARC），风险链接打开前确认 | message `security` | ✅ |
| 退订（一键 / 邮件 / 链接） | `POST /api/v1/messages/:id/unsubscribe` | ✅ |
| 跟进提醒：设置/取消 | `PUT/DELETE /api/v1/messages/:id/follow-up` | ✅ 预设 1/3/7/14 天，或「选择日期和时间…」（滚轮选择，5 分钟后到 364 天内） |
| 标签：查看与编辑 | `PUT /api/v1/messages/:id/labels`、`POST /api/v1/threads/labels` | ✅ 按邮件加减；不用会话级接口 |
| 需回复：忽略/恢复 | `dismiss_needs_reply` / `restore_needs_reply` | ✅ |
| 回复/全部回复/转发 → 写信 | `Route.Compose` | ✅ |
| 查看原始邮件（源码） | `GET /api/v1/messages/:id/raw` | ✅ 显示前 256 KB；分享/保存完整 `.eml` |
| 「问 AI」：以本会话为上下文打开助手；在搜索中查看发件人 | `Route.AssistantChat(contextThreadId)`、`Route.Search` | ✅ |

## 写信（feature:compose）

| 功能 | 接口 | 状态 |
|---|---|---|
| 新建/回复/全部回复/转发（收件人与引用由服务端按 `sourceMessageId` 填好），自动保存草稿（停笔 1 秒后保存，离开页面、切到后台时立即保存）；关闭时可删除或存储 | `POST /api/v1/drafts`、`PATCH /api/v1/drafts/:id` | ✅ |
| 发件邮箱与别名选择 | `GET /api/v1/accounts` | ✅ |
| 收件人/抄送/密送：粘贴「姓名 <地址>, …」自动拆成胶囊，联系人补全，从联系人里挑选 | `GET /api/v1/contacts`、`GET /api/admin/contacts` | ✅ 挑选面板取前 100 个，其余靠搜索 |
| 富文本编辑（ADR 0010）与 HTML 源码模式；签名、引用开关（签名内容在网页中编辑） | `GET /api/admin/accounts`（只读签名） | ✅ |
| 附件上传（键盘上方的曲别针，系统选择器、流式上传、进度）/删除 | `POST/DELETE /api/v1/drafts/:id/attachments` | ✅ 去掉已上传的先确认 |
| 发送（写信页内倒计时撤销条；离开页面后到发件箱撤销）、「⋯」里稍后发送（预设 + 滚轮选择）、跟进天数 | `POST /api/v1/drafts/:id/send`、`/cancel` | ✅ 没有主题、正文说有附件却没有时先问 |
| mailto: 打开写信（RFC 6068：收件人、`cc`、`bcc`、`subject`、`body`；Intent 附加项作补充） | `Route.Compose`、`POST /api/v1/drafts` | ✅ 见 [0021](../adr/0021-mailto-links.md)；浏览器的 `ACTION_VIEW` 需要清单再加一个过滤器 |

## 发件箱（feature:outbox）

| 功能 | 接口 | 状态 |
|---|---|---|
| 待审批、待发送（含定时）、发送失败、草稿、已拒绝、最近已发送 分组 | `GET /api/v1/drafts` | ✅ |
| 审批 Agent 写的邮件：在写信页审阅/编辑后「批准并发送」（带审阅版本号 `revision`）、拒绝（可写说明） | `POST /api/v1/drafts/:id/send`、`/reject` | ✅ 都先确认；批准后同样有撤销倒计时，撤销回来是草稿 |
| 取消定时/撤销、重试失败（行尾按钮）、删除草稿或发送记录（左滑或长按，或在写信页里） | `/cancel`、`/send`、`DELETE` | ✅ |
| 实时更新（SSE `drafts.updated`） | | ✅ |

## 概览与报告（feature:home）

| 功能 | 接口 | 状态 |
|---|---|---|
| 概览：今日收件、重要未读、需回复、到期跟进、风险邮件、最新报告摘要、快捷入口 | `GET /api/v1/stats`、`/threads`、`/reports` | ✅ 数字卡点开对应列表，今日摘要点开日报，入口卡通往统计、报告、订阅、通讯录、发件箱；缓存优先，收到实时事件后自动刷新 |
| 统计：时间范围、收发趋势、星期×小时热力图、分类、发件人、域名、邮箱、积压 | `GET /api/v1/analytics` | ✅ 趋势用 Vico 折线图，热力图用 Canvas 自绘 |
| 日报/周报：列表、详情（重要、需回复、账单、统计、AI 摘要）、手动生成、删除 | `/api/v1/reports`、`POST /api/admin/reports/generate` | 🟨 生成只提供「上一期/当前期」，指定任意日期、重新生成和定时设置留在网页 |

## 联系人与订阅（feature:people）

| 功能 | 接口 | 状态 |
|---|---|---|
| 联系人：搜索、收发计数、最近往来、备注名、忽略发件人 | `/api/admin/contacts`、`/api/admin/ignored-senders` | ✅ 底部工具条搜索、排序（按往来/按最近，可叠加「不分析」筛选）；点开后可写信、看来信、改备注、开关「不分析」（打开会删除已有分析，先确认）；按域名新增忽略留在网页 |
| 订阅：按邮件数/打开率/最近排序（升降序），全部/已忽略/已退订，一键退订 | `GET /api/v1/subscriptions`、`POST /api/v1/messages/:id/unsubscribe` | ✅ 底部工具条的筛选（带数量）与排序菜单（默认邮件数降序，只缓存默认顺序）；分页、退订（一键/邮件/网页）已做；列表固定近 90 天 |

## AI 助手（feature:assistant）

| 功能 | 接口 | 状态 |
|---|---|---|
| 会话列表（缓存优先，按今天、昨天、过去 7 天、更早分组，第二行是最后一条消息的开头）、新对话（右上角）、重命名、删除（左滑或长按，乐观更新）；和网页同步：标签在前台时重新取、下拉刷新，对话页回到前台时重新取 | `/api/admin/assistant/conversations` | ✅ [ADR 0012](../adr/0012-assistant-streaming.md) 第 10 条 |
| 对话：流式回答（SSE）、工具步骤一行显示、引用来源（`[#id]` 行内编号标记与回答下方的来源列表）跳转会话、Markdown 渲染、停止生成、失败重试 | `POST /api/admin/assistant/chat` | ✅ |
| 模型与推理强度选择（顶栏菜单，只在有可选项时出现，选择记住） | `GET /api/admin/assistant/models` | ✅ |
| 对话页顶栏：标题、副标题（当前模型与强度）、模型菜单、更多菜单（重命名、删除；新对话在有 id 之前不出现） | `PATCH/DELETE /api/admin/assistant/conversations/:id` | ✅ |
| 以邮件为上下文提问（可移除的主题芯片） | `context.threadId` | ✅ |

说明：界面尚未在设备上验证（并行开发期间不使用模拟器）；思考过程文字与用量信息只解析、不显示；入口 `Route.AssistantChat(contextThreadId)` 由 reader 的「问 AI」调用。

## 设置（feature:settings）

| 功能 | 接口 | 状态 |
|---|---|---|
| 外观：自动/浅色/深色（三个预览）、莫奈取色（默认关）、主题色、纯黑背景、模糊 | 本地 | ✅ |
| 语言：系统单应用语言；同步服务端语言 | `PUT /api/auth/locale` | ✅ Android 13+ 在 App 内选（设置 → 语言：跟随系统/简体中文/English）；12/12L 没有单应用语言，点击打开系统语言设置（[ADR 0013](../adr/0013-settings-and-background-notifications.md)） |
| 通知：开关、权限请求、后台检查（WorkManager） | 本地 + `GET /api/v1/threads?view=inbox` | 🟨 逻辑与单元测试完成（基线、去重、跨邮箱副本、前台不通知、调度）；真机后台投递待验证 |
| 实时推送（UnifiedPush）：设置 → 通知里一行，选择分发器（没装则：有 Google 服务打开 gCompat-UP 的安装页，否则打开商店里的 ntfy）；新邮件秒级到达，其他服务端事件（测试、验证码、规则命中、日报…）原样显示 | `GET/POST/PATCH/DELETE /api/admin/channels`（`types` 判断支持）、`GET /api/admin/channels/webpush/vapid`（仅在支持时）+ 分发器 | 🟨 [ADR 0026](../adr/0026-unifiedpush.md)：注册状态机、消息路由、加急检查、退出登录先删渠道均有单元测试；模拟器端到端已验证（ntfy、gCompat-UP、release 包解密）；服务端删了渠道后自动重建；真机上的 Doze 与长期送达待验证。服务端不支持（列表的 `types` 不含 `webpush`）时不显示，一切照旧 |
| 邮箱状态：同步状态、错误、上次同步、手动同步 | `GET /api/v1/accounts`、`POST /api/admin/accounts/:id/sync`、`/accounts/sync`、SSE `account.status` | ✅ |
| 关于：App 版本、应用更新、服务端更新状态、开源许可 | `GET /api/admin/updates` | ✅ 服务端不暴露自身版本，只显示 GitHub 最新版本与检查时间；许可为静态列表（带目录覆盖测试） |
| 应用更新：检查、下载、安装本应用的新版本；每天自动检查一次（由 F-Droid 客户端、Obtainium 等安装的默认关闭），发现新版本弹一次 | 自建 F-Droid 源 `index-v2.json` 与其中的 APK（GitHub Pages） | ✅ [ADR 0027](../adr/0027-in-app-updates.md)：只在发版密钥签名的包里出现；系统安装器确认；Pixel 9a 上端到端验证（自动检查、弹窗、下载校验、授权「安装未知应用」后中止再重试、Play Protect、装上新版本） |
| 崩溃与诊断报告：JVM 崩溃、原生崩溃、ANR 的本机收集；下次启动弹一次提示，征得同意才发送到 GlitchTip；设置 → 关于 → 诊断报告 | 本地 + `POST https://app.glitchtip.com/api/30550/envelope/`（仅在同意后） | ✅ [ADR 0024](../adr/0024-crash-reporting.md)：默认每次询问，可记住「总是发送/从不发送」；报告可查看、发送、分享（`.txt`）、复制、在 GitHub 反馈（预填 issue，URL ≤ 7 000 字符）、删除、清除全部；最多保留 10 份；debug 包有崩溃触发器 |
| 在网页中打开（各网页配置页的入口） | Custom Tab | ✅ 邮箱管理页内有「添加邮箱」直达；其余入口在「在网页中打开」列表 |
| 退出登录（仅本机） | 本地；已注册推送时先 `DELETE /api/admin/channels/:id`（最多 3 秒） | ✅ 确认框；会话变为未登录时自动取消后台任务、清通知和基线，并注销 UnifiedPush |

## 留在网页（不在 App 实现）

见 [ADR 0006](../adr/0006-scope-app-vs-web.md)。
