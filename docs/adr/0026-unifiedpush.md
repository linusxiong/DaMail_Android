# 0026 UnifiedPush：服务端推送的 Web Push 渠道，手机端经 ntfy 等分发器实时收到新邮件

- 状态：Accepted
- 日期：2026-12-15

## 背景
[ADR 0007](0007-realtime-and-notifications.md) 只做了前台 SSE 和 15 分钟的 WorkManager 检查，后台新邮件最长延迟约 15 分钟（Doze 下更长）。
DaMail 是自托管的，没有任何移动推送。想要「秒级」到达，需要一条从服务端到手机的推送通道。

## 决策
服务端新增一种通用的 **`webpush` 通知渠道**（RFC 8030 推送、RFC 8291 `aes128gcm` 加密、RFC 8292 VAPID 认证），
安卓端用 **UnifiedPush** 把它接起来：

```
DaMail 服务端 ──Web Push──▶ 推送服务器（如 ntfy.sh） ──▶ 分发器（ntfy App） ──▶ DaMail App
```

- **分发器**：目标是 Google Play 版 ntfy（`io.heckel.ntfy`，默认服务器 ntfy.sh，由 ntfy 自己经 FCM 送达手机）；
  装了别的 UnifiedPush 分发器（如 NextPush，或指向自建服务器的 ntfy）也能用。DaMail 本身不含 Google 服务、不需要任何 FCM 凭据。
- **库**：`org.unifiedpush.android:connector:3.3.6`（Apache-2.0，Maven Central，间接依赖 Tink 用于解密）。
  `PushService` 子类 `UnifiedPushService` 接收事件，不导出。
- **接口**（只认会话 Cookie，`/api/admin` 下）：`GET /api/admin/channels/webpush/vapid` 取服务端的 VAPID 公钥（404 = 服务端不支持，设置里不显示入口）；
  `POST/PATCH/DELETE /api/admin/channels` 管理本机自己的 `webpush` 渠道，配置是 `{endpoint, p256dh, auth}`，事件只订阅 `message.received`
  （用户可以在网页端给这个渠道加别的事件），渠道名 `DaMail Android · <机型>`。
- **何时启用**：已登录、App 里的通知开关开着、服务端支持 Web Push、系统里有分发器。其余情况只有原来的 15 分钟检查，
  它**一直保留**作兜底，两者共用 `NewMailChecker` 的基线，不会重复通知。
- **注册流程（`PushRegistrar`，纯逻辑，用假实现做单元测试）**：
  1. 会话、开关变化，或 App 启动、设置页回到前台时 `reconcile`：先 `GET …/vapid`，通过后向分发器 `register(vapid = 公钥)`。
  2. 分发器回 `onNewEndpoint`（每次启动都会再回一次）。没有登记 → `POST` 建渠道；有登记且端点或密钥的摘要变了 → `PATCH`
     （404 说明渠道已被服务端删除，改为 `POST`）；摘要没变 → 什么都不做。登记 `{用户, 渠道 id, 摘要}` 存在私有 DataStore，
     **不保存端点本身**（它是能力 URL，相当于口令），只存 SHA-256 摘要。网络类失败按 30 秒、2 分钟、10 分钟重试，之后留给下次启动。
  3. 关闭开关：先 `DELETE` 渠道（会话仍有效），再 `unregister`。退出登录：`DELETE` 在清除 Cookie **之前**，最多等 3 秒，
     失败或超时照样退出，本地注册随后由会话变化清掉。401 导致的退出登录只能在本地注销（Cookie 已无效）；
     渠道留在服务端，等推送服务器对这个端点回 404/410 时服务端会自己删除。换服务器或换用户同样当作旧用户退出。
  4. 分发器注销我们（用户卸载、退出分发器、30 天无联系）：`DELETE` 渠道并清登记，不自动重新注册，等下次启动或用户回到设置页。
- **收到消息**（连接库已解密；JSON 与服务端 `webhook` 一致 `{event, title, body, …}`）：
  - `message.received`、`message.important`：立即入队一次**加急**的 `NewMailWorker`（唯一名 `new_mail_push_check`，`APPEND_OR_REPLACE`，
    需要网络，配额用完退化为普通任务），即与 15 分钟检查同一个 `NewMailChecker`，所以通知内容、去重、跨邮箱副本、「前台不通知」规则全都不变。
    推送里的标题和正文**不直接用来发通知**。
  - 其他事件（`test`、`message.verification`、`rule.matched`、`draft.*`、`followup.due`、`account.error`、`report.*`）：
    只在已登录且开关开着时，用 `title`/`body`（去控制字符、截断）在渠道 `server_events` 里发一条通知，点击打开应用。
  - 解不开、不是 JSON、没有 `event` 或超长的消息忽略，不崩溃。
- **界面**：设置 → 通知里一行「UnifiedPush」，只在服务端支持且开关开着时显示。值是已注册分发器的应用名，否则「未启用」。
  点击：没装分发器 → 打开商店里的 ntfy（`market://details?id=io.heckel.ntfy`，没有商店应用则打开 Play 网页）；只有一个 → 直接使用；
  多个 → 系统选择器。没有说明文字。

## 放弃的方案
- **FCM**：要有人持有 Firebase 凭据——要么每个自托管用户自己建 Firebase 项目并给服务端配置，要么由我们提供中继服务；
  它是专有库（违反 [ADR 0003](0003-dependencies.md) 与 F-Droid），在没有 Google 服务的设备上不能用。
- **App 自己的常驻前台服务保持长连接**：状态栏常驻通知、更耗电，而 ntfy 已经做了同样的事（且共享一条连接给所有应用），重复。
- **只靠 15 分钟 WorkManager**：延迟太大，是本 ADR 要解决的问题；保留它作为兜底。
- **推送正文直接当通知内容（新邮件）**：与 15 分钟检查两套内容与去重规则，容易重复或漏；改成「推送只是触发检查」更简单可靠。
- **库内置的 `embedded_fcm_distributor`**：把 Play 服务和 Firebase 带进 APK，违反 ADR 0003。

## 影响
- 依赖：`org.unifiedpush.android:connector`（Apache-2.0）和它带来的 Tink；发布包体积变化见 [ADR 0003](0003-dependencies.md) 的登记。
- 清单增加：连接库的 `MessagingReceiverImpl`（`exported=true`，分发器的广播必须能进来；只认注册时随机生成的令牌，未知令牌的请求被忽略）、
  `RaiseToForegroundService`（`exported=true`，规范要求，仅返回一个空 Binder）、不导出的 `LinkActivity`，以及我们的不导出的 `UnifiedPushService`；
  权限 `WAKE_LOCK`；`<queries>` 三条（查找分发器）。见 [security.md](../spec/security.md)。
- 数据：连接库自己的 SQLite 库与密钥（私钥用 Android Keystore 的 AES 密钥加密）都在应用私有目录，已排除备份。
- 「退出登录」不再完全是本地操作：会对服务端发一次 `DELETE /api/admin/channels/:id`（与 [ADR 0005](0005-session-auth.md) 一致的一点是仍不调用服务端的登出）。
- 同一机型的多台手机在网页里的渠道名相同；以渠道 id 区分，不会互相覆盖。
- 服务端要求 DaMail 带有 `webpush` 渠道的版本；旧服务端 404 时一切照旧。
- 需要真机验证：ntfy（Play 版）注册与送达、Doze 下的加急任务、退出登录与关开关的服务端清理、分发器被卸载时的行为。
