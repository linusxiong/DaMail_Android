# 测试

## 分层
| 层 | 工具 | 位置 | 覆盖 |
|---|---|---|---|
| 单元 | JUnit4、coroutines-test、Turbine | 各模块 `src/test` | ViewModel、仓库、解析、工具函数（有逻辑的都要测） |
| 接口契约 | MockWebServer + `DamailJson` | `core/network`、各仓库 | 请求路径/参数/请求头、响应解析、错误映射 |
| Compose UI | Robolectric + compose-ui-test | 功能模块 `src/test` | 关键交互（登录表单、列表多选、发送确认） |
| 端到端（手动/脚本） | 模拟器 + 本地测试实例 | — | 每个功能完成后跑一遍主流程并截图 |

不为 Activity、纯布局、DI 配置写单元测试。依赖 Android 框架或网络的类先抽接口、在测试里用 Fake。

没有设备时也能看到页面：临时写一个 Robolectric 测试，加 `@GraphicsMode(GraphicsMode.Mode.NATIVE)` 和 `@Config(sdk = [32], qualifiers = "zh-rCN-w411dp-h891dp-xhdpi", fontScale = …)`，
`compose.onRoot().captureToImage()` 存成 PNG（深浅色、中英文、大字体、拖到一半都行，不画模糊）。文字宽度也是真的，默认的 LEGACY 模式里几乎为 0。看完删掉，不提交；动画、震动、玻璃仍要在真机上看。

## 测试数据
- **只用合成数据**。fixture 里的地址用 `example.com` / `local.test`，主题和正文自拟。
- 禁止把真实实例返回的任何内容（主题、地址、正文、ID 对应关系）写进仓库。

## 测试环境
1. **本地测试实例（可读写）**：`tools/testenv/up.sh` 启动 DaMail + PostgreSQL + GreenMail，地址
   `http://127.0.0.1:18787`（模拟器需先 `adb reverse tcp:18787 tcp:18787`），`tools/testenv/seed.py` 创建测试管理员和两个
   GreenMail 邮箱并投递测试邮件。账号见 [dev/setup.md](../dev/setup.md)。所有写操作只在这里验证。
   访问网关（Cloudflare Access 等）用 `tools/testenv/access_stub.py` 套在本地实例前面，见 [dev/setup.md](../dev/setup.md)；端到端要覆盖：
   普通实例的向导、经网关 + 浏览器登录、经网关 + 服务令牌、会话中过期 → 重新验证 → 恢复。
2. **真实实例（只读）**：仓库根目录 `.env` 里的 `DAMAIL_REAL_URL` / `DAMAIL_REAL_KEY`（API Key，只能访问 `/api/v1`）。
   只允许 GET；只用来核对接口返回结构（打印字段和类型，不打印内容）。不得写入任何文件。

## 崩溃收集的手工验证（debug 包，见 ADR 0024）
诊断页底部「Crash now (debug)」有四个触发器；验证时用 `-Pdamail.crashDsn=http://k@127.0.0.1:<端口>/1` 把上传指到本机的桩（`adb reverse` 该端口），不要发到真实的 GlitchTip（额度有限）：
- **异常**：点一下，进程结束；重新打开应用（`am start`，若系统先弹「已停止运行」对话框，先点「Close app」）后弹提示。
- **ANR**：点「ANR」（主线程阻塞 45 秒）→ 再点一次屏幕 → 约 6 秒后出现「DaMail isn't responding」→ 点「Close app」（`uiautomator dump` 找控件）。系统记为 `REASON_ANR`，描述 `user request after error`，trace 可读。
  阻塞期间 `adb` 命令变慢，别用固定的 `sleep` 去数秒，轮询 logcat 里的 `Application Not Responding` 再截图。
- **原生崩溃**：点「native」→ `Process.sendSignal(SIGABRT)`，系统记为 `REASON_CRASH_NATIVE`（`dumpsys activity exit-info <包名>` 里 `trace=null` 不代表读不到，`getTraceInputStream()` 返回墓碑）。
- 发布包没有触发器：用 `adb shell am crash <包名>`（shell 用户可用）制造一次 JVM 崩溃。
- 验证清单：提示出现且「查看报告」里已脱敏；「不发送」不上传；「发送」后桩收到一个信封；勾选「记住我的选择」后下次不再弹窗；诊断页的分享、复制、GitHub、深浅色、中英文。

## AI 助手的手工验证（流式回答，ADR 0012）
测试实例没有模型。`tools/testenv/llm_stub.py` 是一个假的 OpenAI 兼容模型：先发几段「思考」、调用一次搜索工具（参数按工具的 JSON Schema 填，
字符串填 `Test`，能搜到 `seed.py` 的「Test message N」），拿到结果后分小段流式返回一篇长 Markdown（标题、表格、有序与无序列表、引用块、代码块），
引用工具结果里的邮件 id。服务端（Docker Desktop）访问不到 WSL 主机，所以把它跑在与 app 容器共享网络的容器里：
```bash
docker run -d --name damail-testenv-llm --network container:damail-testenv-app-1 \
  -v "$PWD/tools/testenv/llm_stub.py:/stub/llm_stub.py:ro" python:3.12-alpine \
  python -u /stub/llm_stub.py --host 127.0.0.1 --port 18995 [--delay 0.05 --chunk 6]
```
再用管理员会话 `PUT /api/admin/ai`（带 `x-damail: 1`）：`{"enabled":true,"channels":[{"id":"stub","name":"Stub","provider":"openai",
"baseUrl":"http://127.0.0.1:18995/v1","apiKey":"stub-key","models":["stub-model"]}],"channelId":"stub","model":"stub-model","effort":"low",
"assistantChannelId":"stub","assistantModel":"stub-model"}`。app 容器重建后共享网络会断，重跑上面的容器。用完 `docker rm -f damail-testenv-llm`，
并把 `enabled` 改回 `false`（否则后台分析也会调用它）。
阅读页的「总结」「重新分析」也用它验证：要 JSON 的请求等 3 秒后返回一份固定的分析结果，能看到「总结中…」和结果出现。
「网页上新问的问题」可以直接写数据库模拟（`assistant_conversations` 表，`messages` 为 JSON 数组），不必开网页。

## UnifiedPush 的手工验证（ADR 0026，需要带 `webpush` 渠道的服务端）
- 测试实例用带该功能的服务端镜像；有 Google 服务的手机什么都不用装（App 内置分发器）；另外用 ntfy（`io.heckel.ntfy`，自己的前台服务和长连接，永远不走 FCM）测其他分发器。服务端要能访问推送服务器（出网）；服务端的 SSRF 防护拒绝内网目标，所以推送服务器必须是公网地址（自建的才需要 `ALLOW_PRIVATE_WEBHOOKS`）。
- 验证清单：设置 → 通知出现「UnifiedPush」行，值为「Google Play 服务」或所用分发器的名字；网页端「通知渠道」里多出一个 `DaMail Android · <机型>` 的 webpush 渠道，事件只有 `message.received`；
  向 GreenMail 邮箱投递新邮件，几秒内出现通知（App 在后台、在前台各试一次：前台不弹）；网页端对该渠道点「测试」，手机上出现「服务器事件」通知；
  关闭「新邮件」开关：渠道从网页端消失，ntfy 里的订阅消失；重新打开恢复；退出登录：渠道消失；断网退出登录：渠道留下，之后下一次推送服务器回 404/410 时由服务端删除。
- 有 Google 服务、没装别的分发器：该行不能点。装了 ntfy：点该行出现菜单（Google Play 服务、ntfy），切换后网页端渠道的端点被 PATCH，来回切都要成功；选定后关闭再打开「新邮件」开关、或退出再登录，自动用同一个分发器；
  卸载 ntfy 后回到设置页，换回「Google Play 服务」。只装 ntfy 而且从没打开过它（`dumpsys package` 里 `stopped=true`）时，选它之后注册成功（link 页面启动了它）。
- 从 gCompat-UP 升级：旧版本注册在 gCompat-UP 上，装新版本后自动变成「Google Play 服务」，网页端仍是同一个渠道，推送继续到达。
- 没有 Google 服务的手机：没装分发器时点该行打开商店里的 ntfy；装了一个直接打开它；多个出现菜单。
- 后台送达（内置分发器）：App 从最近任务划掉、进程不在（`pidof` 为空）、锁屏后各投递一封，都在几秒内出现通知。强行停止（系统设置里的「强行停止」）之后收不到是 Android 的规定，打开一次 App 恢复。
- 官方镜像（没有 webpush 的版本，如 `ghcr.io/gopkg-dev/damail:latest`）：启动 App、进设置 → 通知，**不出现「需要访问权限」对话框**，也没有 UnifiedPush 一行；抓请求只有 `GET /api/admin/channels`，没有 `…/webpush/vapid`。
- 首次注册只发一次：关掉再打开「新邮件」，马上在 App 和别的应用之间切换几次；每轮服务端只有一个 `POST /api/admin/channels`、没有紧跟的 `PATCH`，logcat 里只有一条 `Registration succeed`（内置分发器的 `C2mRequests`），网页「发送测试」成功。连做多轮，可用 `adb emu network delay 400:700` 放大问题。
- 渠道被服务端删除后重建：在网页端删掉这个渠道（或让推送服务器对端点回 404/410），然后重启 App（或等 15 分钟的检查）；几秒内网页端又出现一个新的 webpush 渠道，推送恢复。
- 用 release 包（至少一次）：R8 会内联连接库与 Tink 的解密代码，只有 release 包能证明解密还在工作。

## 命令
```bash
./gradlew testDebugUnitTest          # 全部单元测试
./gradlew :feature:mail:testDebugUnitTest
./gradlew lint                       # Android Lint
./gradlew spotlessCheck              # 格式（spotlessApply 自动修复）
```
