# 0018 访问网关（Cloudflare Access 等）与首次引导向导

- 状态：Accepted
- 日期：2026-12-14

## 背景
1. 不少自托管实例前面套了「访问网关」：Cloudflare Access（Zero Trust）最常见，也有 Authelia、Authentik、oauth2-proxy 等 SSO 反向代理。
   网关在请求到达 DaMail 之前拦截：浏览器会被重定向到登录页，API 客户端拿到重定向或 401/403。App 原来把这类响应当成「不是 DaMail」或解析失败，
   实例前面有网关就完全不能用。
2. 没有首次引导：登录页是一张表单（地址、用户名、密码），地址对不对、有没有网关、要不要通知权限，用户都得自己摸索。

## Cloudflare 事实（官方文档与 cloudflared 源码）
来源（2026-12-14 读取）：
- 服务令牌：<https://developers.cloudflare.com/cloudflare-one/access-controls/service-credentials/service-tokens/>
- 授权 Cookie：<https://developers.cloudflare.com/cloudflare-one/access-controls/applications/http-apps/authorization-cookie/>
- 应用令牌：<https://developers.cloudflare.com/cloudflare-one/access-controls/applications/http-apps/authorization-cookie/application-token/>
- 校验 JWT：<https://developers.cloudflare.com/cloudflare-one/access-controls/applications/http-apps/authorization-cookie/validating-json/>
- CORS：<https://developers.cloudflare.com/cloudflare-one/access-controls/applications/http-apps/authorization-cookie/cors/>
- 对 Agent/非浏览器客户端的认证：<https://developers.cloudflare.com/cloudflare-one/access-controls/authenticate-agents/>
- 自托管应用设置：<https://developers.cloudflare.com/cloudflare-one/access-controls/applications/http-apps/self-hosted-public-app/>
- cloudflared 源码（`token/token.go`、`carrier/carrier.go`）：<https://github.com/cloudflare/cloudflared>

用到的事实：
- **服务令牌**：每个请求带两个头 `CF-Access-Client-Id` 和 `CF-Access-Client-Secret`；应用的策略动作必须是 *Service Auth*，否则 Access 仍然要求身份提供商登录。
  令牌有有效期（默认一年，可选永不过期），可以停用或删除；停用/删除/过期的令牌不再通过。2026-10-05 起新建的组织默认开启 *strict* 模式：
  令牌无效时一律 401/403，不再 302 到登录页，且不会返回 `CF_Authorization`；旧组织可以单独开启「Service Auth 策略返回 401」。
  所以关闭 strict 时，无效令牌的表现与「没登录」相同（302 到登录页）。
- **未认证的请求**：文档只写「重定向或 403」，没有写明具体头。cloudflared 的常量给出路径：登录在 `/cdn-cgi/access/login`（团队域
  `<team>.cloudflareaccess.com` 上，路径里带应用域名），登录完成后浏览器回到**应用域名**的 `/cdn-cgi/access/authorized`，由它写 Cookie 再跳回原地址。
  真实边缘的每个响应都带 `Server: cloudflare` 和 `CF-RAY`。
- **`CF_Authorization` Cookie**：内容是 JWT（应用令牌，`exp` 即会话到期）。应用域上的这一份默认 `HttpOnly` 关闭、`SameSite=None`，
  有效期取策略/应用的会话时长（默认 24 小时）。另有 `CF_AppSession`（24 小时，HttpOnly）；开启 *binding cookie* 时还有 `CF_Binding`——
  没有它，带着 `CF_Authorization` 的请求会在 Cloudflare 边缘被拒绝，而且它不会转发给源站。**所以要保存网关设置的全部 Cookie，不能只留 `CF_Authorization`。**
- **`cf-access-token` 头**：cloudflared 用它（`Cf-Access-Token`）把应用令牌带给边缘，是 Cookie 之外的另一种携带方式。App 用 Cookie 方式（与浏览器一致），不使用这个头。
- 非浏览器请求不能读到 `Cf-Access-Jwt-Assertion`（那是边缘发给源站的），App 也不需要校验 JWT。
- Google 等身份提供商禁止在内嵌 WebView 里做 OAuth（`disallowed_useragent`）；邮箱一次性 PIN、GitHub 等可用。需要 Google 时用服务令牌。

## 决策
### 检测（core:network）
一个**网络拦截器**（`GateInterceptor`）逐跳处理。OkHttp 默认跟随重定向，应用拦截器看到的已经是跟随之后的结果，而且会把自定义请求头带到别的主机，所以放在网络层：
1. **请求头只发给服务器源**：`CF-Access-Client-Id/Secret` 只加到「协议、主机、端口都与服务器一致」的请求上，令牌自己也记着它属于哪个源；调用方设置的同名头一律删掉。
2. **识别网关的回答**（`GateDetector`，对服务器主机的每一跳）：
   - 重定向到**另一个主机**（Cloudflare 的团队域，或 Authelia/Authentik 等的登录主机）；同主机重定向（http→https、斜杠）照常跟随；
   - 401/403 且**不是 JSON**（DaMail 的错误永远是 `{"error"}`）；
   - `/api/` 下返回 `text/html`（附件与 `raw` 下载、`/api/auth/status`、Web Push 公钥 `…/webpush/vapid` 除外，后者见 ADR 0026）：登录页冒充了 API。
   命中就关闭响应并抛 `GateSignal`（继承 `ProtocolException`，OkHttp 不会重试），**不跟随重定向**，所以令牌和 Cookie 不会到达网关主机。
3. **映射**：`apiCall`、`LiveEventSource`、`AssistantStream` 把 `GateSignal` 变成新的 `DamailException.Gated(info)`。它**继承 `Unauthorized`**：
   后台新邮件检查（`NewMailChecker` 对 `Unauthorized` 返回 Skipped）和 SSE 重连（遇到就停）不用改就会安静地跳过，不会循环、不会刷屏；
   而 `UnauthorizedInterceptor`（401 触发退出登录）看不到网关的响应，**会话不会因此丢失**。需要区分的地方先判断 `Gated`。
4. 厂商判断：响应带 `cf-ray`/`Server: cloudflare`，或重定向到 `*.cloudflareaccess.com` → Cloudflare（显示服务令牌选项）；重定向到别的主机 → 其他（只有浏览器登录）；无法判断 → 两个都显示。
5. SSE、Coil、阅读页内嵌图和附件下载都用同一个 `client`（`streamingClient` 由它派生），因此 Cookie、令牌头与检测一致；网关对它们的回答是失败而不是挂起。

### 两种通过方式
1. **浏览器登录（主要）**：应用内 WebView 打开服务器地址，用户在网关页面完成（邮箱 PIN、Google、GitHub、SSO…）。每次服务器源的页面加载完成，
   就用 `CookieManager.getCookie(服务器地址)`（含 HttpOnly）取出该源的全部 Cookie，做一次 API 探测；探测通过才算完成。
   `getCookie` 只返回 `名=值`，所以按服务器主机重建为 **host-only、`/`、https 时 Secure** 的 Cookie；到期时间取 JWT 的 `exp`，否则 30 天
   （最终以网关的回答为准，过期会再次检测到）。不导入 `dm_session`。取完立刻清空 WebView 的 Cookie、存储、缓存与历史（旋转屏幕时不清，保留进行中的登录）。
   WebView：开 JS 与 DOM Storage（身份提供商需要），关文件/内容访问、地理位置、多窗口，只允许 http(s) 导航，只用于这个流程。
2. **服务令牌**：用户填 Client ID / Client Secret，存应用私有 DataStore（绑定服务器源），之后每个请求带头。保存前先探测，失败不保存。
   被撤销的令牌表现为 `TokenRejected`，提示「令牌被拒绝」。

### 过期（会话中）
任何请求被网关拦下，`AccessGate.challenge` 置位；已登录的 App 在根上显示**重新验证**对话框（稍后 / 验证），验证打开与向导相同的网关步骤。
- 不显示通用错误、**不退出登录**、保留 `dm_session`。「稍后」之后 2 分钟内不再弹。
- 恢复后 `AccessGate.epoch` 递增：SSE 重连并发一组「可能变了」的合成事件（未限定账号的 `MessagesUpdated`/`DraftsUpdated`/`FollowUpsUpdated`），
  收件箱、概览、发件箱据此刷新；各页面自己的「重试」也恢复可用。
- DaMail 自己的 401（会话过期）仍然退出登录，但**保留网关的 Cookie 与令牌**（网关还认），向导直接跳过网关步骤。显式退出登录清除它们。

### 首次引导向导（feature:auth）
欢迎 → 服务器地址（规范化后探测：是不是 DaMail、有没有网关）→ 网关（仅在检测到时）→ 账号 → 通知权限（Android 13+，允许/跳过）→ 完成。
每步只有标题和输入/按钮，不写说明文字。返回在步骤间移动；步骤、地址、用户名存 `SavedStateHandle`（不存密码和令牌），进程被杀后回到服务器/网关/账号步骤并静默重新探测。
账号登录成功后向导继续显示最后两步（`holding`），做完才进入 App；通知步骤结束时调用 `SettingsStore.markNotificationPromptShown()`，主界面的一次性提示不再重复。
退出登录后直接落在服务器步骤，上次的地址、用户名、Client ID 预填。

## 放弃的方案
- **只跟随同源重定向（`followRedirects(false)` 自己实现）**：要重写 OkHttp 的重定向规则（方法、请求体、`Authorization`）；网络拦截器能在每一跳之前看到响应，改动更小。
- **只靠「最终 URL 与请求不同源」判断**：已经把令牌头带到了网关主机。
- **Custom Tabs 做浏览器登录**：拿不到 Cookie。
- **只保存 `CF_Authorization`**：开启 binding cookie 时无效。
- **欺骗 WebView 的 User-Agent 绕过 Google 的限制**：违反其政策，也不可靠；改用服务令牌。
- **把网关错误做成与 `Unauthorized` 无关的新类型**：后台检查、SSE 重连要逐个改，而它们分属其他模块。

## 影响
- 新代码：`core/network` 的 `AccessGate`、`GateInterceptor`、`GateCookies`、`SessionCookieJar`（按主机限定，网关/会话分开清除）；`core/data` 的 `SessionRepository`（`probe`、`verifyWith*`、`SetupFlow`）、
  `SessionStore`（令牌）、`LiveEvents`（等待恢复）；`feature/auth` 重写为向导。无新依赖。
- 已知限制：把「规范主机重定向」（`example.com` → `www.example.com`）也当成网关，向导会显示目标主机，用户改地址即可；网关用 200 的 HTML 回答 `/api/auth/status` 时被当成「不是 DaMail」。
- 其他模块可采纳：阅读页的附件下载把 `IOException` 包成 `Network`，网关拦截时仍会弹出重新验证框，但那一页的错误文案是「网络不可用」；`NewMailChecker` 可显式处理 `Gated`。
- 测试：`tools/testenv/access_stub.py`（见 [dev/setup.md](../dev/setup.md)）模拟 Cloudflare Access。
