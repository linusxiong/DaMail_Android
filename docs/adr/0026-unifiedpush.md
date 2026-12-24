# 0026 UnifiedPush：服务端推送的 Web Push 渠道，手机端经 UnifiedPush 分发器实时收到新邮件

- 状态：Accepted
- 日期：2026-12-15；2026-12-24 改为由 App 内置的分发器接收 FCM，不再推荐安装 gCompat-UP

## 背景
[ADR 0007](0007-realtime-and-notifications.md) 只做了前台 SSE 和 15 分钟的 WorkManager 检查，后台新邮件最长延迟约 15 分钟（Doze 下更长）。
DaMail 是自托管的，没有任何移动推送。想要「秒级」到达，需要一条从服务端到手机的推送通道。

两个分发器的实际行为（读了源码，并在模拟器上验证过）决定了推荐哪个：
- **gCompat-UP**（包名 `org.unifiedpush.distributor.fcm`，源码 <https://codeberg.org/UnifiedPush/fcm-distributor>，UnifiedPush 项目自己的分发器；
  在 IzzyOnDroid 和 Codeberg 发布，**不在 Google Play**）：通过 Google Play 服务注册。应用传了 VAPID 公钥时，它直接给出
  `https://fcm.googleapis.com/fcm/send/<token>`，没有中间网关；送达走 Play 服务已有的连接，**没有自己的前台服务和常驻通知**。
  FCM 接受标准的 VAPID Web Push，所以服务端、DaMail 和用户都不需要任何 FCM 凭据。
- **ntfy**（`io.heckel.ntfy`）：给每个 UnifiedPush 订阅都设 `instant = true`（源码注释「No Firebase, always instant!」，Play 版和 F-Droid 版相同）。
  所以对 UnifiedPush，ntfy 永远走自己的前台服务（`SubscriberService`，带常驻通知）和自己的长连接，**不会经过 FCM**。
  它到处都能用，包括没有 Google 服务的手机（那就用指向自建 ntfy 服务器的订阅）。

## 决策
服务端新增一种通用的 **`webpush` 通知渠道**（RFC 8030 推送、RFC 8291 `aes128gcm` 加密、RFC 8292 VAPID 认证），
安卓端用 **UnifiedPush** 把它接起来：

```
DaMail 服务端 ──Web Push──▶ 推送服务器 ──▶ 分发器 ──▶ DaMail App
有 Google 服务的手机（默认）：  fcm.googleapis.com ──Play 服务的连接──▶ DaMail App（内置分发器）
任意手机：                      ntfy 服务器（ntfy.sh 或自建）──ntfy 自己的长连接 + 常驻通知──▶ ntfy ──▶ DaMail App
```

- **分发器**：有 Google 服务的手机用 App 内置的那个，不用装任何东西、不用选；ntfy 到处可用，但要自己保持一条连接并常驻一条通知，没有 Google 服务的手机用它指向自建的 ntfy。
  任何 UnifiedPush 分发器都能用（如 NextPush）。DaMail 本身不含 Google 的库、不需要任何 FCM 凭据：FCM 认服务端自己的 VAPID 密钥。
- **内置分发器**：`org.unifiedpush.android:embedded-fcm-distributor:3.1.0`（Apache-2.0，Maven Central，UnifiedPush 项目自己的库）。做的事和 gCompat-UP 一样：
  用服务端的 VAPID 公钥经 Messenger IPC 向 Play 服务申请地址，用清单里的接收器收 FCM 广播。3.x 起不再带 Firebase 或 Play 服务的库，AAR 里只有它自己的类，
  依赖只有 kotlin-stdlib 和 kotlinx-coroutines。我们不调用它的代码，只用它清单里的两个接收器，所以是 `runtimeOnly`。
  **为什么不再经过 gCompat-UP**：多一个应用就多一个会被系统停掉的环节。在一台 ColorOS 手机上，Play 服务一秒内就收到了推送，但 gCompat-UP 处于「已停止」状态，
  广播送不出去；它活着时，它转给 DaMail 的广播又因为 DaMail 被冻结而一直排队。Play 服务直接唤醒 DaMail 就没有这两步。
- **用哪个分发器（`chooseDistributor`）**：用户选过的（或手机上唯一的、默认的）其他分发器保持不变；gCompat-UP 例外，走的是同一条 Play 服务连接，自动换成内置的；其余情况有 Play 服务就用内置的。
  没有 Play 服务时和以前一样，只看装了哪些分发器。
- **库**：`org.unifiedpush.android:connector:3.3.6`（Apache-2.0，Maven Central，间接依赖 Tink 用于解密）。
  `PushService` 子类 `UnifiedPushService` 接收事件，不导出。
- **接口**（只认会话 Cookie，`/api/admin` 下）：`GET /api/admin/channels` 每个版本都有、永远回 JSON，App 读它的 `types`（含 `"webpush"` 才表示服务端支持，
  否则设置里不显示入口）和 `items[].id`（确认自己的渠道还在）；只有 `types` 含 `webpush` 时才请求 `GET /api/admin/channels/webpush/vapid` 取服务端的 VAPID 公钥。
  **不能靠请求一个旧服务端可能没有的路由来探测**：官方镜像对未知的 `/api/admin/...` 路由不回 404，而回 SPA 的网页（`200 text/html`），网络层的访问网关检测
  （「本该是 JSON 的成功回答是 HTML」）会把它当成网关，App 每次启动都弹「需要访问权限」；
  vapid 路由本身也不参与网关检测：它只在列表请求通过网关之后才请求，若列表含 `webpush` 而 vapid 回网页（比如上游评审时改了路由），
  说明服务端没有这个路由，按「不支持」处理，不弹「需要访问权限」。这样服务端接口还没定稿时发布的 App 也不会出问题。
  `POST/PATCH/DELETE /api/admin/channels` 管理本机自己的 `webpush` 渠道，配置是 `{endpoint, p256dh, auth}`，事件只订阅 `message.received`
  （用户可以在网页端给这个渠道加别的事件，所以 PATCH 只发 `config`，不发 `events`、`enabled`、`name`），渠道名 `DaMail Android · <机型>`。
- **何时启用**：已登录、App 里的通知开关开着、服务端支持 Web Push、有分发器（内置的或另装的）。其余情况只有原来的 15 分钟检查，
  它**一直保留**作兜底，两者共用 `NewMailChecker` 的基线，不会重复通知。
- **注册流程（`PushRegistrar`，纯逻辑，用假实现做单元测试）**：
  1. 会话、开关变化，或 App 启动、设置页回到前台、15 分钟检查跑一次时 `reconcile`：先 `GET /api/admin/channels`（看 `types`，同一个回答也用来核对自己的渠道，见 3），支持时再 `GET …/vapid`，通过后向分发器 `register(vapid = 公钥)`。
     **同一时间只有一个注册在等答复**：会话变化、设置页回到前台、选完分发器会同时触发 `reconcile`，而内置分发器（和 gCompat-UP 一样）每收到一次注册都向 Play 服务申请一次地址。
     首次注册重叠时，FCM 会给出不同的地址，只有一个有效，而且不一定是最后到的那个；存错了，第一次推送就回 410，渠道被服务端删掉。
     所以发出注册后，到分发器答复（`onNewEndpoint`、`onRegistrationFailed`、`onUnregistered`）之前不再发；30 秒没有答复视为丢失，下次 `reconcile` 重发。
     换了分发器或 VAPID 公钥、注销之后不受这个限制。
     App 管不到的一种情况：只注册一次时，FCM 对刚发出的地址也偶尔短暂回 410（跟踪到的一次约 3 秒后恢复），服务端仍会删掉渠道，靠下面第 3 步重建。
  2. 分发器回 `onNewEndpoint`（每次启动都会再回一次）。没有登记 → `POST` 建渠道；有登记且端点或密钥的摘要变了 → `PATCH`
     （404 说明渠道已被服务端删除，改为 `POST`）；摘要没变 → 什么都不做。登记 `{用户, 渠道 id, 摘要, 分发器包名}` 存在私有 DataStore，
     **不保存端点本身**（它是能力 URL，相当于口令），只存 SHA-256 摘要。网络类失败按 30 秒、2 分钟、10 分钟重试，之后留给下次 `reconcile`。
  3. **渠道被服务端删掉后的自愈**：服务端在推送服务器对端点回 404/410 时会删除渠道，而分发器之后仍然报同一个端点、摘要没变，
     只看摘要永远不会重建。所以 `reconcile` 在服务端支持、且本机有这个用户的登记时，先 `GET /api/admin/channels` 看登记的渠道 id 还在不在：
     （登记要在发列表请求**之前**读：请求途中刚建好的渠道不在列表里，但不是被删了）
     明确不在 → `unregister`（保留用户选的分发器）、清登记、再 `register`，分发器给出全新的端点和密钥，随后 `POST`。
     列表请求失败、未知或 5xx 一律什么都不改；每次 `reconcile` 最多一次列表请求加一次 vapid 请求，最多重新注册一次。周期性的 `NewMailWorker`（不含推送触发的那次）每次也调用 `refresh()`，
     所以即使进程一直活着，约 15 分钟内也会发现并修复。
  4. 关闭开关：先 `DELETE` 渠道（会话仍有效），再 `unregister`。退出登录：`DELETE` 在清除 Cookie **之前**，最多等 3 秒，
     失败或超时照样退出，本地注册随后由会话变化清掉。401 导致的退出登录只能在本地注销（Cookie 已无效）；
     渠道留在服务端，等推送服务器对这个端点回 404/410 时服务端会自己删除。换服务器或换用户同样当作旧用户退出。
  5. 分发器注销我们（用户卸载、退出分发器、30 天无联系）：`DELETE` 渠道并清登记，不立即重新注册，等下次 `reconcile`；这时不恢复分发器的选择。
     **正在用的分发器被卸载是另一回事**：登记里记着它的包名，`reconcile` 一开始就检查它还在不在。不在了 → 先由我们 `unregister`，再选下一个（有 Play 服务时是内置的）并注册，
     渠道保留，新端点用 `PATCH` 换上；没有别的可用 → `DELETE` 渠道并清登记。必须抢在向连接库询问分发器之前：它发现分发器不在了，会给自己发一条「已注销」广播，
     这条广播晚几毫秒才处理，会把刚选好的下一个也一起删掉。
  6. **分发器的选择是设备偏好，不属于某次注册**：连接库在注销最后一个注册时会一并忘掉已保存的分发器，装了两个又没有默认时用户就得重新选。
     所以关开关、退出登录、换用户、服务端不支持、渠道自愈这些会 `unregister` 的路径，先记下 `saved()`，注销后只要那个应用仍然装着就用 `use()` 放回去。
- **收到消息**（连接库已解密；JSON 与服务端 `webhook` 一致 `{event, title, body, timestamp, …}`）：
  - `message.received`、`message.important`：立即入队一次**加急**的 `NewMailWorker`（唯一名 `new_mail_push_check`，`APPEND_OR_REPLACE`，
    需要网络，配额用完退化为普通任务），即与 15 分钟检查同一个 `NewMailChecker`，所以通知内容、去重、跨邮箱副本、「前台不通知」规则全都不变。
    推送里的标题和正文**不直接用来发通知**。这次运行带 `push=true` 标记，不触发上面的自愈（否则每封邮件都会查一次渠道列表）。
  - 其他事件（`test`、`message.verification`、`rule.matched`、`draft.*`、`followup.due`、`account.error`、`report.*`）：
    只在已登录且开关开着时，用 `title`/`body`（去控制字符、截断）在渠道 `server_events` 里发一条通知，点击打开应用。
    通知 id 取 `event + timestamp + title + body` 的哈希：不同事件各占一条，同一条重复投递只替换自己；不用计数器，因为进程可能在两条之间被回收，
    计数器会从 0 重来，后一条覆盖前一条。
  - 解不开、不是 JSON、没有 `event` 或超长的消息忽略，不崩溃。
- **界面**：设置 → 通知里一行「UnifiedPush」，只在服务端支持且开关开着时显示。值是「Google Play 服务」（内置分发器）或已注册分发器的应用名，没有注册时是「未启用」。
  只有内置分发器时没有可选的，这一行不能点。另外还装了别的分发器：点击出现菜单，内置的排第一，gCompat-UP 不列出。
  没有 Play 服务：没装分发器 → 打开商店里的 ntfy（`market://details?id=io.heckel.ntfy`，没有商店应用则打开 Play 网页）；装了一个 → 直接选它；多个 → 同样的菜单。
  选中另装的分发器时打开它自己的 link 页面（`unifiedpush://link`，限定包名），返回成功才保存并注册。不能退化成「只保存」：刚装好、从没打开过的应用处于 Android 的
  「已停止」状态，会丢掉发给它的所有广播（包括我们的注册，所以永远等不到端点），只有启动它的 Activity 才能解除。
  `reconcile` 发现所选分发器处于已停止状态（`ApplicationInfo.FLAG_STOPPED`）时不发注册（发了也会被丢弃），行保持「未启用」。没有说明文字。

## 放弃的方案
- **Google 的 Firebase SDK**：要有人持有 Firebase 凭据——要么每个自托管用户自己建 Firebase 项目并给服务端配置，要么由我们提供中继服务；
  它是专有库（违反 [ADR 0003](0003-dependencies.md) 与 F-Droid）。内置分发器绕开了这些：FCM 接受标准 VAPID Web Push，凭据不需要存在于任何地方。
- **App 自己的常驻前台服务保持长连接**：状态栏常驻通知、更耗电；ntfy 已经提供同样的东西（且共享一条连接给所有应用），重复。
- **只推荐 ntfy**：它对 UnifiedPush 永远走自己的前台服务和长连接（带常驻通知），而不是 FCM；有 Google 服务的手机上走 Play 服务更轻。
- **推荐安装 gCompat-UP**（2026-12-15 到 12-24 的做法）：送达路径相同，但多一个必须活着的应用，见上面「为什么不再经过 gCompat-UP」。
- **只靠 15 分钟 WorkManager**：延迟太大，是本 ADR 要解决的问题；保留它作为兜底。
- **推送正文直接当通知内容（新邮件）**：与 15 分钟检查两套内容与去重规则，容易重复或漏；改成「推送只是触发检查」更简单可靠。
- **自己实现向 Play 服务注册**：官方库就是这几百行，协议细节（IPC、确认、地址刷新）由 UnifiedPush 项目跟进。
- **用请求 vapid 路由的结果（404）来探测服务端是否支持**：官方镜像对未知路由回 200 的 HTML 页面，被当成访问网关，每次启动都弹「需要访问权限」。
- **只比较端点摘要来判断渠道是否在**：服务端删了渠道后分发器仍报同一个端点，永远不会重建（模拟器端到端里发生过一次）。

## 影响
- 依赖：`org.unifiedpush.android:connector`（Apache-2.0）和它带来的 Tink，以及 `embedded-fcm-distributor`（Apache-2.0）；发布包体积变化见 [ADR 0003](0003-dependencies.md) 的登记。
- 清单增加：连接库的 `MessagingReceiverImpl`（`exported=true`，分发器的广播必须能进来；只认注册时随机生成的令牌，未知令牌的请求被忽略）、
  `RaiseToForegroundService`（`exported=true`，规范要求，仅返回一个空 Binder）、不导出的 `LinkActivity`，以及我们的不导出的 `UnifiedPushService`；
  内置分发器的 `FirebaseReceiver`（`exported=true`，发送者必须持有 `com.google.android.c2dm.permission.SEND`，即 Play 服务）和不导出的 `UnifiedPushReceiver`；
  权限 `WAKE_LOCK`；`<queries>` 里查找分发器的几条和 `com.google.android.gms`（判断有没有 Google 服务），都来自这两个库。见 [security.md](../spec/security.md)。
- 数据：连接库自己的 SQLite 库与密钥（私钥用 Android Keystore 的 AES 密钥加密）都在应用私有目录，已排除备份。
- 「退出登录」不再完全是本地操作：会对服务端发一次 `DELETE /api/admin/channels/:id`（与 [ADR 0005](0005-session-auth.md) 一致的一点是仍不调用服务端的登出）。
- 同一机型的多台手机在网页里的渠道名相同；以渠道 id 区分，不会互相覆盖。
- 有 Play 服务的手机登录后默认就经 FCM 收推送。内容端到端加密（RFC 8291），Google 能看到的是时间、大小和服务端的公钥；不想经过 Google 的用户可以装 ntfy 并在这一行切换。
- 内置分发器用的是 Play 服务给 Firebase SDK 用的底层接口，不是公开文档里的 API，Google 有可能改；15 分钟检查和其他分发器仍在，是它的后备。
- 服务端要求 DaMail 带有 `webpush` 渠道的版本；旧服务端（列表的 `types` 不含 `webpush`）一切照旧，不再请求任何它没有的路由。
- 周期检查多了一次渠道列表请求和一次向分发器的重新登记（每 15 分钟一次，只在已启用推送时）。
- 已在模拟器上验证（release 包，本地测试实例）：ntfy 与 gCompat-UP 的注册、渠道 POST/PATCH、新邮件约 2–3 秒到达、网页「测试」显示为服务器事件、经系统选择器切换分发器、release 包解密。
- 内置分发器已在 Pixel 9a（Android 17）上验证（2026-12-24，本地测试实例，服务端 v0.7.0）：登录后自动注册，约 1.5 秒；从投递邮件到出现通知，后台 4.5 秒、进程不在 5.0 秒、
  锁屏且进程不在 2.5 秒、强制深度 Doze 且进程不在 4.8 秒；前台不弹通知；从 gCompat-UP 覆盖升级、与 ntfy 来回切换、卸载正在用的 ntfy、关开关再打开都正常；R8 压缩包的注册、送达、解密正常。
- ColorOS 16 上的实测（2026-12-24，R8 压缩包，没有改任何后台权限）：退到后台约 3 秒后系统就冻结 App，但 FCM 消息到达时 Play 服务以 App 的名义申请唤醒锁，系统随即解冻约 3 秒，足够完成检查：
  后台冻结后 1.0 秒、锁屏并连续冻结 398 秒后 1.0 秒、强制深度 Doze 1.4 秒出现通知。
  **进程不在时收不到**：系统拦下 Play 服务的广播，不启动进程（日志 `OplusAppStartupManager: prevent start … by broadcast com.google.android.gms`），要用户在系统设置里允许 App「自启动」。
  从最近任务里划掉 App，系统会把它**强制停止**（日志 `Force stopping … o-stop(40)`，`stopped=true`），之后的邮件也收不到（测了 1 次，40 秒内没有通知）。
  **允许自启动之后两种情况都能收到**（各测 1 次）：划掉只结束进程（`remove task`），不再强制停止，系统为 FCM 广播重新启动进程，1.0 秒出现通知；更新后没打开过，0.9 秒。
  App 里暂不加提示，只写在更新日志里；系统有没有公开接口能查询自启动状态，还没有查过。
- 退出登录的服务端清理在同一台真机上验证过：渠道随退出删除，通知清空。
  还要验证：长期送达。
