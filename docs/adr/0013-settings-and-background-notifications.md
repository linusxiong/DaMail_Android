# 0013 设置页与后台新邮件通知的具体做法

- 状态：Accepted
- 日期：2026-12-14

## 背景
[ADR 0007](0007-realtime-and-notifications.md) 决定了「前台 SSE + 后台 WorkManager」。这里记录实现时做的具体选择，
以及设置页里几个有取舍的点。

## 决策

### 后台检查（`feature:settings` 的 `notifications` 包）
- **调度**：唯一的周期任务 `new_mail_check`（15 分钟，需要网络，`ExistingPeriodicWorkPolicy.KEEP`）。
  `BackgroundController` 观察「会话状态 × 通知开关」：已登录且开启 → 调度；退出登录或关闭 → 取消任务、清掉已发通知和基线；
  会话还在加载 → 什么都不做。401 导致的退出登录走同一条路径，所以不需要在退出代码里再取消一次。
- **WorkManager 初始化**：Application 实现 `Configuration.Provider`，用自定义 `WorkerFactory` 把应用图（AppGraph）交给 Worker；
  因此清单里移除默认的 `WorkManagerInitializer`（按 WorkManager 文档，否则自定义配置被忽略）。Worker 类名不被 R8 改名
  （work-runtime 的 consumer 规则保留），已入队的任务在升级后仍能找到类。
- **检查内容**：`GET /api/v1/threads?view=inbox&limit=50`，用一页收件箱会话和上次基线比较，不额外请求 `stats`。
- **基线与水位线**：每个用户（`<服务器地址>#<用户 id>`）保存 `watermark`（收件箱会话里最大的 `latestMessageId`，服务端全局递增）
  和最近 200 个已处理的会话 id。**第一次检查只记录基线，不通知。** 之后一个会话需同时满足：未读、`latestMessageId` 大于水位线、
  `lastDate` 在 3 天内（新添加的邮箱会回填旧邮件，它们有新的 id 但不是新邮件；3 天与网页端桌面通知一致）。
- **跨邮箱副本**：服务端把同一封邮件在多个邮箱里的会话合并成一行，其余 id 放在 `copyThreadIds`。一行如果自己的 id 没出现过、
  但它的某个副本 id 已经通知过（或在同一批里已经出现），就是副本，不再通知；已通知会话里来了新回复（id 相同，`latestMessageId` 更大）仍会通知。
- **前台不发通知**：应用可见时仍然推进基线（SSE 已经让界面更新），但不发通知；先保存基线再发通知，崩溃时宁可少一条也不重复。
- **系统通知被关闭**时不请求网络、清空基线，重新允许后从新的基线开始，不会一次性补发旧邮件。
  新的基线要马上记：`MainActivity` 每次回到前台时，能发通知却还没有基线（`needsBaseline`）就立即检查一次。否则刚登录、刚点「允许」之后到下次周期检查（最长 15 分钟）之间的第一封新邮件，
  会被当成基线，不通知（登录时的那次检查早于权限对话框，被跳过了；2026-12-24 真机上发现）。
- **通知**：渠道 `new_mail`（默认重要性）；每个会话一条（最多 5 条）+ 分组摘要「收到 N 封新邮件」；标题发件人、正文主题
  （和网页端桌面通知一致）。点击用显式 Intent（`ACTION_OPEN_THREAD` + `threadId`）和 `FLAG_IMMUTABLE` 的 PendingIntent，
  每条通知的 requestCode 不同（PendingIntent 的相等性不比较 extras）。`MainActivity` 只通过 `NotificationIntents.threadIdOf`
  接受这个 Intent（动作固定、`threadId` 只含可打印 ASCII 且不超过 200 字符），`onCreate` 与 `onNewIntent` 共用；
  `onCreate` 只在非重建时处理 Intent，避免旋转或切换语言后重复打开。
- **权限**：Android 13+ 登录后进入主界面 2 秒、应用处于前台时请求一次 `POST_NOTIFICATIONS`（记住「已问过」，之后不再主动问）；
  在通知设置里打开开关时，没有权限就请求，被永久拒绝则打开系统的应用通知设置。开关显示的是「应用开关 且 系统允许」。

### 语言
- Android 13+：`LocaleManager` 的单应用语言，三个选项：跟随系统、简体中文、English。
- Android 12/12L（minSdk 31，见 ADR 0002）没有单应用语言：设置里的「语言」一行显示设备语言，点击打开系统语言设置。
  不引入 AppCompat 只为了向后移植这个功能。
- 只在用户**主动**切换时 `PUT /api/auth/locale`（「跟随系统」发设备语言对应的 zh-CN/en）；失败只提示，本机语言照样切换。
  不在启动时自动同步，否则手机和网页端语言不同时会反复互相覆盖。
- 切换后活动会重建；`MainActivity` 不再重放启动 Intent。

### 邮箱状态点（`MailboxHealth`）
判定与网页端一致：网页只把 `status = error` 当作异常（概览横幅、账号表标签），`idle` 是绿色，`syncing` 是蓝色，`connecting` 是橙色，`disabled` 是灰色。
- **绿**（`StatusColors.success`）：`idle` 且没有错误文本，标签「正常」。
- **红**（主题 `error`）：`error`，或者任何状态下 `lastError` 非空的 `idle`/未知（点不能在错误文本上方显示绿色），标签「异常」并列出原因。
- **蓝**（主题 `primary`）：`syncing`、`connecting`。
- **橙**（`StatusColors.warning`）：`connecting` 且带原因（服务端在连接断开重连时写「连接已断开，正在重连」），瞬时状态，不当作异常。
- **灰**：`disabled`、未知。
不按「多久没有成功同步」判红：IDLE 长连接的邮箱可以几小时没有新的 `lastSyncAt`，网页端也没有这个判定。
miuix 没有「成功」色：`core:ui` 的 `StatusColors`（浅色 `#34C759`，深色 `#30D158`；警告 `#FF9500` / `#FF9F0A`）。

### 其他
- **退出登录**在 `appScope` 里执行：会话变为未登录后界面和 ViewModel 立即销毁，放在 `viewModelScope` 里会把清缓存的最后一步取消掉。
- **关于**：服务端不暴露自身版本，所以只显示 GitHub 最新版本、检查时间、更新说明链接和「检查更新」（`?refresh=1`）。
  项目链接指向 DaMail 主仓库（与网页端「关于」页相同）。
- **开源许可**：静态列表，按 `libs.versions.toml` 的 Maven group 分组；单元测试读取版本目录，目录里新增了没有被列表覆盖的库就会失败，
  所以不需要 AboutLibraries 插件（构建时生成、依赖解析、额外资源）。
- **在网页中打开**：网页端的路由和名称见 `WebGroups`；邮箱管理页另有「添加邮箱」直达 `/settings/accounts`。
  「修改用户名和密码」在网页端是弹窗，没有地址，不提供入口。

## 放弃的方案
- **WorkManager 的 `ExistingPeriodicWorkPolicy.UPDATE`**：任务内容不会变（参数都在代码里），KEEP 足够。
- **用 `stats` 的未读数判断有没有新邮件**：看不到是哪封，也无法区分读过又来新的情况，还要再请求会话列表。
- **只按 `lastDate` 判断新邮件**：服务端按邮件头日期排序，晚到或回填的邮件会漏掉或误报；水位线用的是入库 id。
- **AppCompat 向后移植单应用语言**：为一个设置项引入整套 AppCompat。
- **AboutLibraries 插件**：见上，静态列表加测试够用。

## 影响
- 通知延迟最长约 15 分钟，Doze 下更长（ADR 0007 已接受）。
- `messages.new` 的 SSE 事件里带 `inbox.messages` 预览，前台将来如果要显示应用内提示可以直接用，目前模型没有解析。
- 增加了 `androidx.work:work-testing`（仅测试），用来验证调度参数。
