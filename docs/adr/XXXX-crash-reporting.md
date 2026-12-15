# XXXX 崩溃与诊断报告：自己收集，征得同意才发送

- 状态：Accepted
- 日期：2026-12-14
- 编号：XXXX 是临时编号，合并时按顺序改成真实编号并改掉所有引用（错题本：并行代理撞号）。

## 背景
崩溃、原生崩溃和 ANR（应用无响应）只在用户的手机上发生，维护者看不到。需要一条收集管线，但有三条硬约束：
- **不发送任何未经同意的数据。** F-Droid 把「在用户不知情时上报使用或崩溃数据」标为 Tracking 反特性；这也是产品的隐私立场（自托管邮件客户端）。
- **不用专有 SDK。** F-Droid 禁止；Firebase Crashlytics 依赖 Play Services，直接排除。
- **上报目标**：托管的 GlitchTip 免费层（兼容 Sentry 协议，每月 1000 个事件）。

## 决策

### 1. 不用 SDK，自己实现 Sentry 信封协议
一个事件就是一次 `POST`，协议很小，自己实现比引入 SDK 更轻、更可控（不会自动收集面包屑、不会自己上传）：
```
POST https://app.glitchtip.com/api/<项目 id>/envelope/
X-Sentry-Auth: Sentry sentry_version=7, sentry_key=<公钥>, sentry_client=damail-android/<版本>
Content-Type: application/x-sentry-envelope

{"event_id":…,"sent_at":…,"dsn":…,"sdk":{"name":"damail.crash","version":…}}\n
{"type":"event","length":<负载字节数>,"content_type":"application/json"}\n
<事件 JSON，一行>\n
```
事件字段：`event_id`（32 位十六进制，也是报告 id，重发是幂等的）、`timestamp`、`platform=java`、`level`（崩溃 fatal，ANR error）、
`release=app.damail.android@<versionName>+<versionCode>`、`dist`、`environment`（debug/release）、`sdk`、
`exception.values`（**最早的原因在前**，抛出的异常在最后；每项 `type`/`module`/`value`/`mechanism`/`stacktrace.frames`，
帧**最早的调用在前**，与 Java 打印顺序相反）、`contexts.os/device/app`、`tags`（kind、build_type、android_sdk、locale、thread）、
`extra`（只有 ANR 与原生崩溃：系统给出的原因和截断后的 trace）。没有 `user`、`request`、`server_name`、面包屑（单元测试固定了顶层键集合）。
成功时 GlitchTip 回 `200 {"id": "<event_id>"}`。

### 2. DSN 与构建开关
DSN（`https://<公钥>@app.glitchtip.com/30550`）里的公钥**只能写入事件，读不了任何东西**，所以可以提交。写在 `app/build.gradle.kts` 的一处，
成为 `BuildConfig.CRASH_DSN`；`-Pdamail.crashDsn=<dsn>` 改地址，`-Pdamail.crashDsn=`（空）关闭上传（报告仍会收集，仍可分享、复制、去 GitHub 反馈）。

### 3. 收集（三种）
- **JVM 崩溃**：`Application.attachBaseContext` 里（比图、WorkManager、任何界面都早）装 `UncaughtExceptionHandler`。它**不用 DI、不用协程**，
  只做普通文件 I/O：把报告写进 `filesDir/crashes/`（临时文件加重命名，最多保留 10 个），吞掉自己的一切异常，最后**一定**交给原来的处理器
  （由它结束进程）；同一进程只记一份，再次进入时不重复。写入失败不影响崩溃本身，下次启动由系统的退出记录补一份。
- **原生崩溃与 ANR**：下次启动时读 `ActivityManager.getHistoricalProcessExitReasons`，处理 `REASON_CRASH_NATIVE`、`REASON_ANR`，
  以及 `REASON_CRASH` 作兜底。**去重**：`REASON_CRASH` 若已有同 pid、时间相差 60 秒内的处理器报告就跳过（原生崩溃和 ANR 不会有 JVM 处理器报告）；
  已处理的最新退出时间戳存起来，每次退出只报告一次；首次运行只看本版本安装之后的退出（`lastUpdateTime`）。
  - ANR 的 trace 是 ART 线程转储（文本，系统已解压）：只保留进程行和 `DALVIK THREADS` 一节，`main` 线程放最前，去掉 `| …` 的线程簿记行和 GC 计时、类加载器、库列表。
  - 原生崩溃的 trace 是 Android 12+ 的 protobuf 墓碑：用二十几行的最小 protobuf 读取器**只读白名单字段**（信号、abort 信息、原因、崩溃线程名和回溯），
    墓碑里的 logcat 尾部、内存映射和寄存器转储**永远不读**。被截断的文件返回截断前的部分。
  - 读取上限 1 MiB，保存的文本上限 64 000 字符。
- **报告内容**：应用版本、versionCode、构建类型；Android 版本与 SDK；厂商、型号、ABI；应用语言；时间；线程；完整的异常链与栈（或 ANR/原生的 trace 文本）。
  没有账号、服务器地址、邮件内容、设备 id、安装 id。

### 4. 脱敏（存储前、发送前各做一次，规则幂等）
`Redactor` 把以下内容替换为占位符：URL → `<url>`；邮箱 → `<email>`；IPv4/IPv6 → `<ip>`；裸主机名（以常见顶级域结尾）→ `<host>`；
`Cookie:`/`Set-Cookie:`/`Authorization:` 整行、`Bearer …`、JWT、`dm_session=…`、`CF_Authorization=…`、`token`/`password`/`secret`/`api_key` 等键值 → `<token>`；
32 位以上的字母数字长串 → `<token>`；kotlinx.serialization 异常里 `JSON input:` 之后的响应片段 → `<omitted>`。
另外**已知值**：当前与上次使用的服务器主机（`KnownValues`，由 `:app` 从会话状态更新）在任何位置都被移除。每条消息上限 2 000 字符，每条异常链最多 8 层、每层 100 帧。
栈帧只用「代码模式」（不套主机与长串规则，否则 `app.damail.android` 或 `libc.so` 会被吃掉）；trace 里的帧行同样按代码处理，其余行按正文处理。
宁可多删：误删一个词没有代价，漏掉主机或会话有。局限：用户名不是邮箱形式时无法按模式识别。

### 5. 征得同意：逐条、默认询问
- **下次启动的提示**：`MainScreen` 里（所以不会出现在首次引导期间）弹**一个**miuix 对话框，标题「DaMail 上次意外退出」，折叠的「查看报告」展开后就是**将要发送的完整脱敏文本**，
  「记住我的选择」复选框，按钮「不发送」「发送」。关闭对话框（点外面、返回）不算回答，下次再问。
- 同时有多份新报告时只问最新一份；其余标为已决定（保留在本机，不发送）。
- `发送` 才上传；上传在应用作用域里进行，且不可取消（对话框一关，组合作用域就取消了，上传和状态记录不能丢）。成功或失败各一条短 toast；**失败的报告保留**，可在诊断页重试。
- **记住选择**：勾选后「发送」成为 `总是发送`（以后新报告启动时自动上传，不再弹窗，自动上传失败则保持未决定，下次启动重试），「不发送」成为 `从不发送`（只保存）。
  默认 `每次询问`。可在「诊断报告」页随时改回。
- 没有任何路径可以在 `每次询问` 下不经回答就上传（`CrashReporterTest`、`DiagnosticsScreensTest` 逐条验证）。

### 6. 设置 → 关于 → 诊断报告
- 路由 `Route.Diagnostics`（列表）与 `Route.DiagnosticReport(id)`（单条）。列表：发送选项（下拉）、报告（异常类型 + 时间 + 种类 + 是否已发送，新的在前）、清除全部（确认）；
  没有解释性文字。
- 单条：发送（到 GlitchTip）、分享（`.txt`，经 `DiagnosticsFileProvider`：`exported=false`、`grantUriPermissions=true`，路径只限 `cache/crash-reports/`，同时只留最新一份）、
  复制、「在 GitHub 反馈」、删除，下面是完整文本。GitHub 链接是预填的新 issue（标题、代码块里的报告），**整个 URL 不超过 7 000 字符**（GitHub 约 8 KB 的上限留余量），
  超长时在换行处截断并加 `... (cut)`，不会截在代理对中间。
- 所有动作携带的都是脱敏后的同一份文本。

### 7. 调试触发器（只存在于 debug 包）
诊断页底部的「Crash now (debug)」卡片：异常、带服务器地址的异常（验证脱敏）、ANR（阻塞主线程 45 秒）、原生崩溃（`Process.sendSignal(myPid, SIGABRT)`，
由 debuggerd 写墓碑，系统记为 `REASON_CRASH_NATIVE`；不需要 NDK）。代码在 `app/src/debug`，`app/src/release` 只有一个 `null` 的占位，
通过 `LocalDiagnosticsDebugTools` 传给页面，所以 release 包里**没有**这些代码和字符串（构建后检查）。debug 包还会把报告和上传结果打到 logcat（标签 `DamailCrash`）。

### 8. F-Droid 合规
- 无专有库、无新的第三方依赖：只用平台、OkHttp 和 kotlinx.serialization（已在 ADR 0003 中）。
- 不在用户不知情时发送：默认询问，逐条同意；唯一的自动发送是用户亲手选择的「总是发送」，可随时关闭。
- 上传目标写在源码里（DSN），可审计；可在构建时关掉。
- 隐私说明在 [security.md](../spec/security.md) 与 fastlane 描述里各一句。服务器会看到发送方的 IP 地址（任何网络请求都是如此），事件里不含它。

## 放弃的方案
- **sentry-android / ACRA**：额外依赖、体积、会自行上传或收集面包屑，需要逐项关掉；协议只有一个 POST，自己写更小。
- **Firebase Crashlytics**：专有、需要 Play Services。
- **默认自动发送、设置里关闭**：违背「征得同意」和 F-Droid 的 Tracking 规则。
- **只提供「用邮件发给开发者」**：用户要先配置邮件客户端，且维护者收不到结构化数据；保留分享与 GitHub 作为补充。
- **把脱敏只做在发送时**：本机保存的报告也可能被分享、复制，所以存储前就脱敏，发送前再来一遍。
- **把墓碑当文本整个收下**：里面有 logcat 尾部和内存转储。

## 影响
- 新模块 `:core:crash`（不依赖任何其他项目模块，见 [ADR 0011](0011-modules.md)）；`:app` 提供配置并注册到 `AppGraph`；诊断页与提示在 `:feature:settings`。
- 发布版 R8 保留 `SourceFile`/`LineNumberTable`（`-renamesourcefileattribute SourceFile`），栈可以用同一版本的 `mapping.txt` 还原；
  **还未做**：发布流程上传 `mapping.txt` 与在 GlitchTip 里做符号化。
- 额度：每月 1 000 个事件；所有上传都由人触发（或「总是发送」），验证时只发一条合成事件。
