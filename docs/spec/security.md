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
- 默认拦截所有远程资源（`shouldInterceptRequest` 对 http/https 返回 403）；用户点「显示图片」后仅放行本封邮件的图片（CSP 与拦截两层）。
  `cid:` 图片改写为占位主机上的附件地址（`https://damail.invalid/api/v1/messages/<id>/attachments/<n>?inline=1`），
  只放行本邮件、HTML 里引用过的序号，用带 Cookie 的客户端拉取后交给 WebView，类型必须是白名单图片（不含 SVG）。见 ADR 0017。
- 注入 CSP：`default-src 'none'; img-src data: cid: https://damail.invalid <允许时 https: http:>; style-src 'unsafe-inline'; font-src data:; form-action 'none'; base-uri 'none'`；
  同时去掉 `meta refresh`、`<base>`、`<link>`；预处理用的正则全部有长度上限。
- 所有导航（`shouldOverrideUrlLoading`）都拦下：`mailto:` 打开写信，http(s) 链接交给 Custom Tab；
  链接在 `security.links` 中带风险标记时，先弹确认框显示真实目标地址。其他 scheme 一律忽略。
- 深色模式下用 `WebSettingsCompat` 的算法变暗（支持时）。

## Intent 与组件
- 只有 `MainActivity` 导出（启动器、`mailto:`）。所有传入 Intent 视为不可信：只接受已知形状，长度校验，`onNewIntent` 同样校验。
- `mailto:` 只读 `to/cc/bcc/subject/body`，其余头字段忽略；主题去掉控制字符，各字段有长度上限；Intent 附加项读取失败不影响启动（`MailtoLink`，XXXX-polish-mailto）。
- 通知点击用显式 Intent + `PendingIntent.FLAG_IMMUTABLE`；携带的 threadId 只用于打开会话。
- 附件分享用 `FileProvider`：`exported=false`、`grantUriPermissions=true`，路径仅限 `cache/attachments/`，分享后定期清理。

## 网络
- 见 ADR 0008：允许 http（界面提示）、信任用户证书。
- 不跟随跨主机重定向到非 http(s) scheme；服务器主机的跨主机重定向按「访问网关」处理（上节）：不跟随，作为 `Gated` 失败。
