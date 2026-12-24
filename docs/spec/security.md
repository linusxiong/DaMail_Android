# 安全规格

## 凭证与存储
- 会话 Cookie 与会话信息存应用私有 DataStore；`allowBackup=false`，备份与设备迁移全部排除。
- 退出登录清除 Cookie、会话、缓存（ADR 0005）。
- 不记录请求/响应正文；debug 日志只记录方法、路径、状态码。
- 代码、文档、测试中不得出现真实凭证或实例地址。本地只读验证用的凭证放仓库根目录 `.env`（已忽略，权限 600）。

## 访问网关凭证（Cloudflare Access 等，见 ADR 0018）
- **只发给服务器源**：服务令牌（`CF-Access-Client-Id/Secret`）只加到协议、主机、端口与服务器完全一致的请求上，令牌记着自己属于哪个源；
  网关的回答（跨主机重定向）在**第一跳就停下**，不跟随，所以令牌和 Cookie 不会到达登录主机。调用方自己设置的同名请求头会被删除。
- **Cookie 按主机限定**：`SessionCookieJar` 只为服务器主机保存和发送 Cookie；浏览器登录取回的网关 Cookie 重建为 host-only、路径 `/`、https 时 `Secure`，不导入 `dm_session`。
- **存储**：服务令牌与网关 Cookie 和会话一样存应用私有 DataStore（`allowBackup=false`）。显式退出登录清除它们；会话被服务端结束时保留（网关仍认），换服务器地址时清除。
  日志与 `toString` 不含令牌（`ServiceToken.toString()` 只写源）；debug 日志仍只有方法、路径、状态码。
- **网关 WebView**（`GateBrowser`）：只用于登录这一个流程；开 JavaScript 与 DOM Storage（身份提供商需要）；`allowFileAccess=false`、`allowContentAccess=false`、
  地理位置关闭、不开新窗口；`shouldOverrideUrlLoading` 只放行 http(s)，其他 scheme 一律拦下；不使用 JS 桥。取到 Cookie 或取消/离开后立即清空 Cookie、Web Storage、缓存、历史与表单数据。
  与邮件正文的 WebView（禁 JS、拦截所有远程资源）是两套，互不共用配置。
- 网关的判断（`GateDetector`）只看状态码、`Location` 主机、`Content-Type`；不读响应正文。

## 邮件 HTML 渲染（feature:reader）
- 系统 WebView：`javaScriptEnabled=false`、`allowFileAccess=false`、`allowContentAccess=false`、
  `domStorageEnabled=false`、`setGeolocationEnabled(false)`、禁止表单自动填充与保存密码。
- 默认拦截所有远程资源（`shouldInterceptRequest` 对 http/https 返回 403）；用户点「显示图片」后仅放行本封邮件的 https 图片（CSP 与拦截两层），明文 http 永远不加载。
  `cid:` 图片改写为占位主机上的附件地址（`https://damail.invalid/api/v1/messages/<id>/attachments/<n>?inline=1`），
  只放行本邮件、HTML 里引用过的序号，用带 Cookie 的客户端拉取后交给 WebView，类型必须是白名单图片（不含 SVG）。见 ADR 0017。
- 注入 CSP：`default-src 'none'; img-src data: cid: https://damail.invalid <允许时 https:>; style-src 'unsafe-inline'; font-src data:; form-action 'none'; base-uri https://damail.invalid`；
  同时去掉 `meta refresh`、发件人的 `<base>`、`<link>`；预处理用的正则全部有长度上限。
- 文档没有自己的地址（`loadDataWithBaseURL(null, …)`，即 `about:blank`，不透明源）；相对地址由我们自己的 `<base href="https://damail.invalid/">` 指向占位主机，到不了任何真实地方。
  没有地址的文档没有混合内容检查，所以明文 http 由 CSP 和 `ResourcePolicy` 自己拦。
- 所有导航（`shouldOverrideUrlLoading`）都拦下：`mailto:` 打开写信，http(s) 链接交给 Custom Tab；
  链接在 `security.links` 中带风险标记时，先弹确认框显示真实目标地址。其他 scheme 一律忽略。
- 深色模式下用 `WebSettingsCompat` 的算法变暗（支持时）。

## 崩溃与诊断报告（`:core:crash`，ADR 0024）
- **不经同意不发送。** 报告先存在本机（`filesDir/crashes/`，最多 10 份，应用私有，备份排除）；上传只发生在用户点「发送」、在诊断页点「发送」，或用户曾选择「总是发送」之后。
  默认「每次询问」；「从不发送」只保存。没有任何后台、启动或定时上传。
- **发送的内容**：应用版本、versionCode、构建类型；Android 版本与 SDK；厂商、型号、ABI；应用语言；时间；线程名；异常链与栈（或 ANR/原生崩溃的 trace 文本）。
  **不发送**：服务器地址、账号、邮件内容、设备或安装 id、IP（事件里没有；服务器作为网络请求的对端能看到 IP）、面包屑、logcat。用户在发送前可以读到完整文本。
- **脱敏**在存储前和发送前各做一次（幂等）：URL、邮箱、IP、主机名、`Cookie`/`Authorization` 头、`Bearer …`、JWT、`dm_session`/`CF_Authorization` 等键值、长令牌、序列化错误里的响应片段，
  以及当前与上次使用的服务器主机（已知值）。原生崩溃的墓碑只读白名单字段（信号、abort 信息、崩溃线程的回溯），不读 logcat 与内存转储。
- **上传通道**：只有 `EnvelopeUploader`，用自己的 OkHttp 客户端（无 Cookie、无服务器凭证、无拦截器），HTTPS 到 DSN 指定的地址；DSN 的公钥只能写入事件，写在源码里；
  `-Pdamail.crashDsn=` 可在构建时关闭。
- **分享**：`.txt` 经 `DiagnosticsFileProvider`（`exported=false`、`grantUriPermissions=true`、路径只限 `cache/crash-reports/`，只留最新一份），授予单次读取；
  GitHub 反馈是预填 URL，用户在 GitHub 页面上自己确认提交。
- **崩溃处理器**不用 DI 与协程，吞掉自身全部异常并总是交给原处理器。debug 包的触发器和 logcat 输出不存在于 release 包。

## Intent 与组件
- 只有 `MainActivity` 导出（启动器、`mailto:`）。所有传入 Intent 视为不可信：只接受已知形状，长度校验，`onNewIntent` 同样校验。
- `mailto:` 只读 `to/cc/bcc/subject/body`，其余头字段忽略；主题去掉控制字符，各字段有长度上限；Intent 附加项读取失败不影响启动（`MailtoLink`，ADR 0021）。
- 通知点击用显式 Intent + `PendingIntent.FLAG_IMMUTABLE`；携带的 threadId 只用于打开会话。
- 附件分享用 `FileProvider`：`exported=false`、`grantUriPermissions=true`，路径仅限 `cache/attachments/`，分享后定期清理。
- 诊断报告分享用另一个 `FileProvider`（`DiagnosticsFileProvider`，权限 `<应用 id>.diagnostics.fileprovider`），路径仅限 `cache/crash-reports/`，同时只有最新一份。

## UnifiedPush（ADR 0026）
- **清单里与推送有关的组件**（合并清单实测，`:app:processReleaseMainManifest`）：
  | 组件 | exported | 说明 |
  |---|---|---|
  | `app.damail.android.feature.settings.notifications.UnifiedPushService` | **false** | 我们的 `PushService` 子类，只有连接库在应用内绑定它（`PushBinder.getService()` 还校验调用者 UID 等于本应用） |
  | `org.unifiedpush.android.connector.internal.MessagingReceiverImpl`（连接库） | true | 分发器的广播必须能进来，规范要求导出；每条广播带注册时随机生成的 UUID 令牌，令牌未知的一律忽略；清单里 priority -500，真正的处理在应用内 |
  | `org.unifiedpush.android.connector.internal.RaiseToForegroundService`（连接库） | true | 规范要求；`onBind` 只返回一个空 `Binder`，没有任何方法可调 |
  | `org.unifiedpush.android.embedded_fcm_distributor.impl.FirebaseReceiver`（内置分发器） | true | 接收 Play 服务的 FCM 广播；发送者必须持有 `com.google.android.c2dm.permission.SEND`。没有 Play 服务的手机上别的应用可以自己定义这个权限，但它只把消息按注册时随机生成的 UUID 令牌转给连接库，令牌未知的被忽略 |
  | `org.unifiedpush.android.embedded_fcm_distributor.impl.UnifiedPushReceiver`（内置分发器） | **false** | 接收本应用自己的注册和注销请求，并再次核对发送者是本应用 |
  | `org.unifiedpush.android.connector.internal.LinkActivity`（连接库） | 无 intent-filter，默认 false | 只由本应用启动，用来向分发器取选择结果 |
  权限：连接库加入 `WAKE_LOCK`（接收消息时持有最长 10 秒）；`<queries>` 三条（`…distributor.LINK`、`REGISTER`、`UNREGISTER`，连接库的），只用于发现分发器；我们自己的 `<package>` 一条（`com.google.android.gms`），只用来判断有没有 Google Play 服务，以决定「没装分发器」时打开哪个安装页。
- **能力 URL 与密钥**：推送端点是能力 URL（知道它就能给这个渠道发推送），按口令对待：不写日志、不进崩溃报告（脱敏规则照旧）、`WebPushConfig.toString()` 不输出；
  本地只存它的 SHA-256 摘要，端点本身只在内存里经过。服务端渠道配置里端点和 `auth` 被遮盖。
  连接库为每个注册生成 P-256 密钥对和 auth，私钥用 Android Keystore 里的 AES-GCM 密钥加密后存在它自己的 SQLite 里（应用私有，`allowBackup=false`，备份规则排除 database 与 sharedpref）。
- **消息内容不可信**：只处理连接库标记为已解密的内容；先限长（4096 字节）、严格 UTF-8、JSON 解析失败即忽略；用于通知的 `title`/`body` 去控制字符并截断（200/1000 字符）；
  新邮件推送**不**用推送里的文字，只是触发一次与 15 分钟检查相同的检查。通知点击仍是显式 Intent + `FLAG_IMMUTABLE`，推送里的 `url` 不使用。
- **退出登录**：先 `DELETE` 服务端渠道（会话 Cookie 还在，最多 3 秒），再清 Cookie；会话被服务端结束（401）时只在本地注销，渠道由服务端在端点回 404/410 时删除。
- 没有任何新的 Intent 入口：`MainActivity` 仍是唯一导出的 Activity。

## 应用内更新（ADR 0027）
- **信任根是发版证书**：构建时写入证书 SHA-256（`BuildConfig.UPDATE_SIGNER`）。已安装的包不是这个证书签名的（调试版、F-Droid 构建、别人的构建），整个功能不出现。
  索引只取签名指纹相同的版本；下载后核对大小、SHA-256，再用 `getPackageArchiveInfo` 核对包名、`versionCode`、签名证书；最后系统安装器再要求同签名。
- 索引（`index-v2.json`）不做签名校验，只当作「去哪里下载」的提示：限 1 MB；文件名只能是 `[A-Za-z0-9._-]+.apk`，按索引地址解析后必须同协议、同主机、同端口。
- 请求用独立的 OkHttp 客户端：不带会话 Cookie、访问网关的服务令牌头、实例地址改写；只发 `User-Agent: DaMail-Android/<版本>`。
- 安装走 `PackageInstaller` 会话，每次都要用户在系统界面确认；权限只有 `REQUEST_INSTALL_PACKAGES`（不申请静默更新）。
  结果接收器 `UpdateInstallReceiver` 不导出，`PendingIntent` 显式指向它（`FLAG_MUTABLE` 是因为系统要写入状态）；收到的确认 Intent 启动前检查：
  不指向本应用、没有 selector、不带 URI 授权标志。
- 下载文件在 `cache/updates/`（应用私有），同时只有一个，启动时删除已安装或更旧的版本。

## 网络
- 见 ADR 0008：允许 http（界面提示）、信任用户证书。
- 不跟随跨主机重定向到非 http(s) scheme；服务器主机的跨主机重定向按「访问网关」处理（上节）：不跟随，作为 `Gated` 失败。
