# 错题本

**开工前**：读与本次任务相关的分类。**发现错误后**：补一条；已有相似条目就改进它（可注明「N 次」），不要重复。
格式：错在哪 → 规则。保持简短。

## 构建与 Gradle

- **不要在没有自动下载的情况下声明 `jvmToolchain(N)`。** build-logic 写了 `jvmToolchain(21)`，本机只有
  JDK 25，配置阶段直接失败。规则：本地用当前 JDK 构建；CI 用 `actions/setup-java` 固定 JDK 21。
- **build-logic 里不要定义叫 `libs` 的扩展。** 公开的 `val Project.libs` 遮蔽了 Gradle 生成的类型安全
  `libs` 访问器，所有构建脚本报 Unresolved reference。规则：build-logic 的辅助函数一律 `internal`，换名字（`catalog`）。
- **KSP 报 `Number of loaded files in snapshots differs`（`:core:data:kspDebugKotlin`）。** 构建被打断、并发，或另一个模块
  编译失败后的增量构建里，KSP 增量缓存损坏（四次）。**已根治**：`gradle.properties` 设 `ksp.incremental=false`
  （只有 core:data 用 KSP，代价可忽略）。若再出现：`rm -rf <模块>/build/kspCaches` 再重跑，不要整个 clean。
- **`generateLocaleConfig = true` 需要 `res/resources.properties`**（含 `unqualifiedResLocale`），
  否则 `extract*SupportedLocales` 任务失败。
- **不要在 Gradle 构建或 lint 运行时改源文件。** lint 正在分析时源码被换掉，报 `Unexpected failure during lint analysis … No fir element was found for KtProperty`，
  看起来像 lint 自己的 bug。规则：等构建结束再改文件，再重跑。
- **新 worktree 里构建报 `SDK location not found`。** `local.properties`（`sdk.dir=`）被忽略，不随分支带过来。规则：把主仓库的
  `local.properties` 复制到 worktree 根目录（不提交）。
- **Spotless 的 `**/*.kt` 会扫到 `.claude/worktrees/` 里其他代理的代码。** 规则：`targetExclude` 包含 `.claude/**`（已配置）。

- **1.0.0 正式版上线后，标记已读等 10 个接口全部失败（「服务器版本不兼容」），调试版一切正常。** R8 完整模式删掉了
  只靠反射创建、代码里没人读取的 `@Serializable` 返回类型（例如批量操作的 `MailBatchResult`、只被传递的 `List<PendingDraft>`），
  把 Retrofit 方法泛型签名里的类型改成 `Object`，请求发出前就抛 `Unable to create converter`。发布前只验证过调试版和崩溃流程。
  规则：`app/proguard-rules.pro` 保留所有 `@Serializable` 类；CI 与发布流程在 `assembleRelease` 后运行
  `tools/check-release-signatures.py`；发版前把 release 包装到模拟器，至少走一遍登录、列表批量操作、阅读页操作、概览、设置。
- **功能模块里调用 `SettingsStore.setX()` 报 `Cannot access class 'androidx.datastore.preferences.core.Preferences'`。** 这些函数的返回类型来自 `edit {}`，
  是 `Preferences`。规则：该模块加 `implementation(libs.androidx.datastore.preferences)`（目录里已有）。

## 资源与文案

- **Material Symbols 的 XML 视口不统一（960 或 24），`<vector>` 标签在哪一行闭合也不固定。** 按单一格式写的
  sed 弄坏了 `ic_auto_awesome.xml`。规则：只删除 `android:tint` 属性，并校验每个下载的 XML
  （`tools/icons/fetch.sh` 已经做了这两件事）。
- **带数量的文案用 `<plurals>`**（「已选 %d 个」），否则 lint 报 PluralsCandidate；读资源用 `LocalResources.current`，
  不要 `LocalContext.current.resources`（LocalContextResourcesRead：配置变化后可能是旧值）。

## 工具、环境与协作

- **没读源码就向用户断言「Play 版 ntfy 经 FCM 送达 UnifiedPush」，并据此选了分发器。** 实际上 ntfy 给每个 UnifiedPush 订阅都设
  `instant = true`（`up/BroadcastReceiver.kt`，Play 版和 F-Droid 版相同）：对 UnifiedPush 它永远跑自己的前台服务（常驻通知）和长连接，从不走 FCM；
  真正经 Play 服务送达、没有常驻通知的是 gCompat-UP（`org.unifiedpush.distributor.fcm`）。规则：第三方组件的运行时行为，先在它的源码里或设备上验证，
  再对用户陈述、再围绕它做设计；ADR 里写「某组件会这样做」时要写明依据。
- **不要把真实实例的响应存成文件，哪怕放在临时目录。** 为了批量检查模型能否解码，有代理写脚本把真实实例的 GET 响应落盘，被权限系统拦下。
  规则：真实实例只打印字段名和类型；要做解码验证就用本地测试实例（合成数据）的响应。
- **用脚本做字符串替换时，原文匹配不上会静默跳过。** 修 401 时用 Python `str.replace`，但 Spotless 已经重排过
  那段代码，替换没生效，错题本却记成了「已修复」，直到另一个代理发现。规则：修改代码用 Edit 工具（匹配失败会报错）；
  脚本替换必须先 `assert old in s`；修复后用测试或 grep 验证，再写进错题本。
- **共享网络命名空间的容器（`network_mode: service:app`）在 app 重启后会断网。** 测试实例 app 容器崩溃重启后，
  GreenMail 连不上（宿主机 `13025` 能连但立刻断开）。另外 db 曾经没设重启策略，WSL 重启后只有 app 自动起来，连不上 db 一直崩溃重启。
  规则：compose 里每个服务都设 `restart: unless-stopped`；app 重启后执行
  `docker restart damail-testenv-greenmail-1` 并重新灌数据（`tools/testenv/up.sh` 已处理）。并行代理不要自己重启共享实例，告诉负责人。
- **worktree 可能从 `main` 而不是 `dev` 切出**：开工时只有 LICENSE 和 README，缺 docs 与全部代码（五个代理都遇到）。
  规则：开工第一步 `git log --oneline` 加 `ls` 确认基线含 `dev` 的提交；不对且自己分支还没有提交时 `git merge --ff-only dev`。
- **并行代理都会选「下一个 ADR 编号」，合并时撞号。** 规则：代理用临时编号，负责人合并时按合并顺序重新编号并改掉所有引用。
- **`adb shell input text` 在密码框里会丢字符。** 规则：自动化输入后先截图核对字符数，或分段输入。
- **模拟器里的 App 访问 `10.0.2.2` 会超时**（新版模拟器 App 走 wlan 10.0.2.16，shell 能通 App 不通）。
  规则：联调本地测试实例用 `adb reverse tcp:18787 tcp:18787`，App 里填 `http://127.0.0.1:18787`。
- **新 worktree 里没有 `local.properties`（被 git 忽略），Gradle 报 `SDK location not found`。** 规则：从主仓库复制一份（不提交、不打印内容）。
- **Python 的 `BaseHTTPRequestHandler.send_response` 自带 `Server` 头**，桩再加一个就有两个，OkHttp 的 `header("server")` 取最后一个。
  规则：覆盖 `version_string()`，不要重复发。写完桩先用 curl 走一遍完整流程（含 SSE），再上模拟器。
- **Bash 工具实际是 zsh：`$var` 不会按空格拆分。** `cmd $names` 被当成一个超长参数；`ADB="adb -s X"; $ADB ...`
  会被当成一个不存在的命令名（犯过两次）。规则：多词展开用 `bash -c` 包起来或用数组；adb 设备用 `ANDROID_SERIAL` 环境变量指定。
  同源：`grep --include=*.kt` 不加引号时 zsh 先展开通配符，报 `no matches found`。规则：写成 `--include='*.kt'`。
- **共享模拟器在宿主过载时被自己的卡死检测结束（一小时内两次）。** 第一次是四个代理同时编译，负载 78（20 核）；
  第二次是内存：宿主没有 swap，内存 PSI full 达到 61%，模拟器 CPU 线程超过 15 秒没响应。测试实例的 app 容器也跟着重启。
  规则：`tools/gradlew-locked` 以 `nice -n 10` 运行并限制 `--max-workers=8`；模拟器以 `nice -n -5`、`-memory 2048`
  启动，并由守护脚本在消失后自动拉起（用户数据保留，`adb reverse` 要重做）；看到 `hanging thread` 先查
  `/proc/pressure/memory`；测试实例重启后执行 `tools/testenv/up.sh` 并重新灌数据。
- **定发布渠道前没读商店的收录政策。** 计划首发上官方 F-Droid，到提交时才发现要求公开开发满 6 个月；备选的 IzzyOnDroid
  不收 AI 参与编写或接入 LLM 的应用。规则：选渠道时先读收录政策（官方 F-Droid Inclusion Policy、IzzyOnDroid
  App Inclusion Policy），把限制写进 ADR 再动手。
- **Python heredoc 里又写了 `<<EOF`。** 外层 `python3 - <<'EOF'` 在内层第一行 `EOF` 处就结束，整条命令语法错误。
  规则：外层 heredoc 用独有的结束符（`PYEOF`），或把脚本写成文件再执行。
- **`adb shell cmd uimode night yes` 改的是整台共享模拟器的深色模式，所有代理的截图都会变。** 规则：验收深色后立刻改回 `cmd uimode night no`，并释放模拟器锁。
- **真机的输入法是中文拼音时，`adb shell input text` 会把标点变成全角、丢或挪动字符**（`http://127.0.0.1` 变成 `HTTP：／／127..0.01`，登录报「地址无效」）。模拟器是英文键盘，发现不了。
  规则：真机上输入前先切到英文布局，输完切回用户原来的布局；输入后核对输入框内容。`uimode` 也一样，先记下原值，看完恢复成原值，不是一律改回浅色。
- **用 `adb input` 脚本截图时，根页面上的「返回」会退出应用，之后的点击落到启动器、Google 应用上**（截图里全是别的应用，还可能误点）。
  规则：每一步前用 `uiautomator dump` 按文字/`content-desc` 找控件再点（脚本里带等待），返回用点「返回」按钮而不是返回键，
  找不到就停；应用冷启动在机器负载高时要等几十秒，先等到标签栏出现再操作（两次）。第二次是批量造搜索记录：点了输入框的 × 后焦点丢了，
  后面的 `input text` 和回车落到页面上，回车把搜索页关掉、又打开了抽屉。输入前也要点一下输入框，并在循环里每轮确认还在目标页面。
  第三次是 `uimode` 切换：Activity 重建后选中的标签回到「邮件」，脚本接着按固定坐标左滑「助手」里的行，把测试实例的一封邮件滑进了垃圾箱（已移回）。
  规则：切主题、重启之后先重新进入目标页面并确认，滑动的坐标从刚取到的 `dump` 里算，不写死；一步找不到就让整个脚本退出，不要继续往下跑。
- **模拟器上弹出「没有响应」，先看 `/data/anr` 里的 RenderThread 再下结论。** 发版检查时「新分类」页卡了 8 秒：主线程在等 `syncAndDrawFrame`，
  RenderThread 停在 `qemu_pipe_write_fully`（向虚拟显卡上传图片），宿主当时正被别的项目的编译占满。重做一遍没有再现，真机上 783 帧零掉帧。
  规则：RenderThread 在 `qemu_pipe` 里是模拟器的问题，但仍要重做一遍并在真机上测同一页；停在自己的代码里就是真问题。`adb root` 会重启 adbd，
  `adb reverse` 随之失效，应用显示「网络不可用」，要重新执行。
- **在模拟器上制造 ANR 用固定的 `sleep` 数秒会错过。** 主线程阻塞期间 `adb shell input tap` 每次要一秒以上，「+8 秒」其实是二十多秒后；
  ANR 对话框只在 ANR 宣告后出现约 13 秒，阻塞 20 秒的应用在这之前自己恢复，没有 `REASON_ANR`，连续几次都白做。
  规则：阻塞 45 秒；点完后轮询 logcat 里的 `Application Not Responding: <包名>`，出现后立刻 `uiautomator dump` 找「Close app」再点
  （系统记为 `REASON_ANR`，描述 `user request after error`）。`dumpsys activity exit-info` 里原生崩溃显示 `trace=null`，但 `getTraceInputStream()` 能读到墓碑。
- **原生崩溃的 trace 是 protobuf 墓碑，字段号别凭记忆定。** `tombstone.proto` 的字段号（pid 5、tid 6、signal 10、abort 14、causes 15、threads 16，线程里回溯是 4）
  里 pid、tid、signal、threads 与回溯在模拟器的真实墓碑（`SIGABRT`）上核对过；abort 信息（14）和原因（15）只对照了 proto 定义，没有真机样本（`kill` 发的信号没有 abort 信息），下次遇到真的 `abort()` 先核对；墓碑里还有 logcat 尾部和内存转储，所以只读白名单字段，别做「抽可打印字符串」的兜底。
  主线程上抛出的受检异常到达处理器时被包成 `RuntimeException(InvocationTargetException(真实异常))`（`RuntimeInit.MethodAndArgsCaller`）：报告标题是 `RuntimeException`，真实原因在链的最后，所以要保存完整的链。

- **以为 USB 没反应是手机或驱动的问题。** 实际是 Windows 的 5037 端口被 `wslrelay.exe`（WSL 端口转发）占着，
  Windows 的 `adb.exe` 连上的是 WSL 里的 Linux adb 服务，它看不到 Windows 的 USB 设备。规则：先看
  `netstat -ano | findstr :5037` 的 PID 属于谁，再查手机；WSL 里用 USB 设备走 usbipd-win（`docs/dev/setup.md`）。

- **往测试实例手工插 `message_insights` 时 `extracted` 写成 `{}`，`view=all` 的列表接口直接 500**（`Cannot read properties of undefined (reading 'length')`，服务端读 `extracted.codes.length`）。
  标签名最多 20 个字、颜色只能是预设名（blue、green、orange、purple、cyan、magenta、gold、geekblue、volcano、lime）。规则：造数据脚本（`tools/testenv/seed_drawer.py`）补全 `extracted` 的全部字段，插完立刻 GET 一次列表确认没坏。
- **用 `git checkout <文件>` 还原临时改动，而这个文件里还有本次任务没提交的修改。** 为端到端测试临时把 `versionCode` 加一，打算构建后 `git checkout app/build.gradle.kts`，
  会连同刚写的更新配置一起丢掉（被权限检查拦下，没有发生）。规则：临时改动用 Edit 改、再用 Edit 精确改回，改回后 `git diff` 确认只剩应有的改动；不要用 checkout/restore 还原有未提交工作的文件。
- **用 `sed 's/=.*/=<hidden>/'` 给凭据文件打码，文件却是 `键: 值` 格式，密码原样打印进了会话输出。** 规则：不要为了看格式而输出凭据文件；
  只需要键名时用 `cut -d: -f1`（或 `grep -o '^[^:=]*'`）这种只取键名的命令，并且先用不含秘密的样例确认打码规则真的生效；
  构建时直接从文件读进环境变量，不回显。
- **脚本从控件列表里挑一行来长按，挑中了滚到状态栏下面的行，长按变成了下拉通知栏**，随后的截图拍到用户的通知（已删除），通知栏还开着就释放了锁，下一个代理的点击可能落在上面。
  `topResumedActivity` 在通知栏打开时仍是自己的应用，所以「确认顶层是自己的包」没拦住。规则：手势只落在屏幕中间，避开状态栏和手势条；点击、滑动、截图都走会检查前台的驱动脚本（看 `mCurrentFocus`），
  不直接用 `adb shell input` / `screencap`；前台不是自己的包就整个脚本停下，不去操作通知栏。
- **真机脚本里一步没找到控件还继续点，下一步就可能点到别处。** 「删除」没出现，脚本接着点「取消」，按部分匹配命中了滚到状态栏底下的「取消定时」，点在 (936, 19)；
  另一次页面自己关闭后，按旧坐标的点击落到了列表的写信按钮上。规则：点击前要求文字完全一致且中心在内容区内（不在状态栏、手势条里），任何一步失败就结束整个脚本；
  会自己消失的界面（发送、定时后的停留）用测试验证，不靠脚本抢时间。

- **在 ColorOS 上测「从最近任务划掉」，划掉的是别的 App，差点当成通过。** 从 App 里打开最近任务时，居中的是上一个 App，当前 App 只在右侧露出一部分；划中间会划掉别人的卡片，还可能是用户自己的正式版。
  规则：先用 `uiautomator dump` 定位自己的卡片，只划只属于它的区域；划完看日志里 `wm_task_removed` 的包名和 `pidof`，确认划掉的是谁，再下结论。
  同理，`am kill` 之后进程号没变就是没有结束，那次结果不算。

- **zsh 里 `$R:refs/heads/main` 不是「变量加冒号」。** `:r`、`:a`、`:m` 等会被当成修饰符，推送目标被改写成别的名字；接着又用 `| tail` 收尾，失败的退出码被管道吞掉，后面的打标签照常执行。
  规则：引用后面跟冒号时写 `"${R}:refs/heads/main"`；发布步骤用 `bash` 加 `set -eo pipefail`，先推 `main`、核对远端，再推标签。

## Kotlin 与 Lint

- **Kotlin 的块注释会嵌套：KDoc 里写 `/api/admin/*` 里的 `/*` 会再开一层注释**，文件末尾报 `Unclosed comment`，
  错误位置离原因很远（三个代理各踩了一次）。规则：注释里不写 `/*`，改写成文字（「`/api/admin` 下的路由」）或用 `:id` 之类的占位。
- **ktlint 的命名与行宽**：`const val` 用 SCREAMING_SNAKE_CASE（`ProjectUrl`、`MaxAge` 会被拒绝）；只有 `@Composable` 函数可以大驼峰；
  行宽上限 140（长 CSS/正则拆成多段拼接，测试里的长 JSON 用多行原始字符串加 `trimIndent()`）。规则：写完先跑 `spotlessApply`。
- **Compose lint 的几条硬错误**（会让 `lintDebug` 失败）：composable 里读 `Locale.getDefault()`（`NonObservableLocale`）→ 用
  `LocalLocale.current.platformLocale`；`remember { 改外部对象 }`（返回 Unit）→ 用 `rememberSaveable(saver) { … }` 或 `SideEffect`。
  另外 `BasicTextField(value: String, …)` 已弃用，新代码用 `TextFieldState` 的重载（监听变化用 `snapshotFlow`）。
- **`@Composable` 的 `key(…) { … ?: return@key }` 编译通过，类一加载就 `ClassFormatError: Illegal method name "<anonymous>"`。** 编译器把它当成非局部返回，留下一个假的方法调用，那个文件里的所有函数都用不了；
  只有真正渲染这一页的测试看得出来。规则：在 `key` 里不用 `return@key`，写成 `if (x != null) { … }`。
- **`ByteArray.decodeToString(throwOnInvalidSequence = true)` 抛 `CharacterCodingException`（`IOException` 的子类），不是 `IllegalArgumentException`。** 推送正文解析只接住了
  `SerializationException` 与 `IllegalArgumentException`，非 UTF-8 的垃圾数据会把异常抛进连接库的接收线程（单元测试里的「垃圾输入」用例抓到）。
  规则：处理不可信字节的解析函数，测试里要有非法 UTF-8 的用例，并对解码、反序列化的全部异常类型各写一个 `catch`。
- **一个类实现两个接口，两个接口里有同名无参函数（`load()`）而返回类型不同，会报冲突。** `SessionStore` 已经实现 `CookiePersistence.load()`，
  再实现 `ServiceTokenPersistence.load()` 就编译失败。规则：同一个类会同时实现的接口，成员名用不同的名字（`loadToken`）。
- **Compose 测试 API 别凭记忆写。** `assertWidthIsAtMost` 不存在（只有 `assertWidthIsAtLeast`/`IsEqualTo`），`longClick` 要单独 `import androidx.compose.ui.test.longClick`，
  `DpRect.width` 是扩展 `androidx.compose.ui.unit.width`。规则：量宽度用 `getBoundsInRoot().width` 加 `assertTrue`；写完立刻 `testDebugUnitTest`，别攒到最后。
- **没有源码时别猜第三方库的参数名**：`markdownAlertColors(isDark = …)` 编译失败（实际叫 `darkTheme`）；aar 里 `javap` 看不到参数名。
  规则：到上游仓库看源码（raw.githubusercontent.com），或只用位置参数。
- **lint 的 `NewApi` 按 minSdk 31 检查 JDK 方法**：`InputStream.readNBytes` 要 API 33，单元测试通过但 `lintDebug` 失败。
  规则：用平台通用的写法（手写读循环）；改完先跑 `:feature:<x>:lintDebug`，别留到最后。
- **脱敏的主机名规则把代码当成主机。** 顶级域列表里放过 `run`、`so`、`sh`，于是 ANR 追踪里的 `MethodAndArgsCaller.run(…)` 和 `libc.so` 都变成 `<host>`，
  诊断文本没法读；压缩 IPv6 的正则写成「零个或多个组加一个冒号」，连 JSON 里的单个 `":"` 都被当成 `<ip>`。规则：栈帧行（`at …`、`native: #n …`）只做代码模式
  （不套主机、长串规则）；顶级域列表保持短，不放会撞方法名或文件后缀的（`run`、`so`、`sh`、`md`、`kt`）；IPv6 至少要求相连的两个冒号或五个以上的组；
  用真机取到的 ANR/墓碑文本做回归用例（`RuntimeInit$MethodAndArgsCaller.run`、`libc.so … (BuildId: …)` 的真实行在 `RedactorTest`），别只用手写的句子。
## Compose 与 miuix

- **LazyColumn 按 key 锚定首个可见项：新行插到顶部时列表会「自己往下滚」，大标题却不收起，压在新行上。** 真机上新邮件到达后
  「收件箱」大标题盖住了最新一封；模拟器冷启动看不出来（没有新邮件）。第一版只判断 `firstVisibleItemIndex`，新行落在顶部留白里，
  index 仍是 0，修复无效。规则：用户在顶部时记住顶行 key，若它被推到 index > 0 且不是手势滚动，就 `scrollToItem(0)`
  （`ThreadListView.StayAtTopOnNewMail`）；验证要在 App 停在顶部时真的投递新邮件（`seed.py --mail` 后再同步）。
  同一个坑也藏在「出错时在最前面插一行提示」里：概览、联系人、订阅、发件箱的错误行都落在标题栏后面，用户看不到。这种时有时无的首行要
  **始终保留 item，内容为空时高度为 0**；测试的内容必须超过一屏（不满一屏时列表会自己补上前面的行，测不出来）。
- **只用空数据或短数据验收，真机上一有内容就露馅。** 助手会话行（miuix `Card` 默认无内边距，文字贴边成一条窄条）、
  概览副标题（用户名是完整邮箱时折行）在模拟器上都没出现：测试实例没有会话，用户名是 `admin`。规则：
  验收前按真实形态造数据（有内容的列表、邮箱形式的用户名、长标题）；用户报告的问题先在真机上复现到具体组件再派工。
- **WebView 不能被画进离屏图层（模糊顶栏的录制）。** 玻璃顶栏把页面内容录制成图层再模糊；打开 HTML 邮件时 hwui 在
  `GLFunctorDrawable::onDraw` 原生崩溃（Android 13 模拟器），进程直接消失，回到上一个 App。代理验收时只看了短邮件和列表页。
  规则：含 WebView 的页面一律 `PageScaffold(blurBar = false)`；任何给 WebView 祖先加 `graphicsLayer` 离屏合成、
  `alpha` 动画或录制的改动，都要在模拟器上打开一封 HTML 邮件验证。
- **不要把含集合的模型声明为稳定，也不要用 ImmutableList。** 骨架最初加了 `compose-stability.conf`
  把整个 core.model 声明为稳定，并引入了 kotlinx-collections-immutable。android/skills 的
  jetpack-compose-performance 明确反对：强跳过模式下按实例（`===`）比较，强制稳定会对列表做 O(n) 的 `equals()`。
  规则：先读该技能再做性能相关的决定；ViewModel 只在数据真正变化时发出新实例。
- **miuix 的对话框、弹层渲染在「最外层」Scaffold 的宿主里（`renderInRootScaffold` 默认 true）。** 页面之间没有公共根
  Scaffold 时，写在 `PageScaffold` 外面（兄弟位置）的对话框静默不出现——阅读页的风险链接确认框、报告页的生成对话框都中招，
  而单元测试因为自己套了 `Scaffold` 没发现（三次）。**已根治**：`AppRoot` 加了不占 inset 的根 `Scaffold`。
  规则：Robolectric 测试里对话框外面也只套一层 `Scaffold`（`DiagnosticsScreensTest` 的「清除全部」没套时对话框在测试里不出现）；真机/模拟器上把每个对话框点出来看一眼。
- **miuix `OverlayDialog` 的默认底色是页面背景（`background`）**，深色下是纯黑，叠在纯黑页面上看不出边界（备注名对话框真机截图才发现，浅色下看不出问题）。
  规则：对话框一律用 `core:ui` 的 `AppAlert`，不直接用 `OverlayDialog`；凡是盖在页面上的东西，浅色、深色各看一眼。
- **Vico 折线图右边缘没有留白时，最后一个点被裁掉一半，纵轴用数据最大值会出现 63/47/32/16 这种刻度。**
  规则：`layerPadding` 给右侧留 10 dp；纵轴顶端用 `ChartData.axisMax` 取整。
- **`DamailIcons.X` 是 `@Composable` getter，不能在 `remember { }`、`DropdownItem` 的 lambda 等非 Composable
  lambda 里读。** 一个菜单项列表放进 `remember` 就编译失败。规则：菜单条目直接在 Composable 里构建（条目少，
  不值得 `remember`），或先把图标取到局部变量再捕获。
- **miuix `DropdownItem.icon` 的类型是 `@Composable ((Modifier) -> Unit)?`，用 `icon?.let { { m -> … } }` 推不出 Composable
  lambda。** 规则：声明带类型的局部变量 `val c: (@Composable (Modifier) -> Unit)? = if (icon == null) null else { m -> … }`。
- **用户已经同意的动作不能放在弹窗自己的 `rememberCoroutineScope()` 里。** 崩溃提示的「发送」先把报告标为已决定，对话框随即离开组合，
  它的作用域被取消，上传的结果被丢弃，报告停在「未发送」，没有任何报错（模拟器上第一次发送就这样「失败」，日志里没有请求）。
  规则：上传、写入这类动作放在应用作用域（`graph.appScope`），状态记录用 `NonCancellable`（`CrashReporter.upload`，有测试）；弹窗回调不依赖弹窗自己的组合作用域。
- **`LazyColumn` 里先存在的项会成为滚动锚点。** 详情页数据没到时只有末尾间距项（key `end`），数据到了在它前面插入内容，列表为保持该项位置，页面一打开就滚到最底。
  搜索页也中过：快捷筛选先在，「最近搜索」从数据库读到后插在它上面，键盘弹出时整组被顶到屏幕外，看起来像没有历史。
  规则：依赖数据的页面，末尾间距项和内容同在 `if (data != null)` 里；`StateFlow` 的初始值尽量从内存里已有的数据算出，别先给空。「还没读到」用 `null` 和「没有」分开，
  没读到时一组都不放（`SearchUiState.history`，测试 `SearchScreenTest`）。
- **`PageScaffold(largeTitle = false)` 曾经把整页的上滑吞掉。** 内容容器无条件挂了 `nestedScroll(MiuixScrollBehavior().nestedScrollConnection)`，
  但 `SmallTopAppBar` 没有拿到这个 behavior，它的 `heightOffsetLimit` 一直是默认的 `-Float.MAX_VALUE`：`onPreScroll` 把每次上滑都当成
  「折叠标题栏」消费掉，内容拿到 0。阅读页（纯文本邮件也不能向下滚）、邮件源码、写信等所有 `largeTitle = false` 的可滚动页面都中招。
  规则：嵌套滚动连接只在标题栏真正接上同一个 behavior 时才挂（现在是 `if (largeTitle)`，回归测试 core:ui `PageScaffoldTest`）；
  看到「手势有、位移没有」先查有没有祖先的 `NestedScrollConnection` 在 `onPreScroll` 里消费。
- **`OverlayIconDropdownMenu` 有多个分组（多个 `DropdownEntry`）时默认不收起：`collapseOnSelection = entries.size <= 1`。** 动作菜单点完条目后菜单还开着，
  再弹出的面板叠在它下面。规则：动作菜单显式写 `collapseOnSelection = true`。
- **邮件 WebView 比一屏高很多时，第一帧会把背景画到自己的边界之外**，盖住上面的标题与邮件头（空白一片，划一下才恢复，截图里像「页面坏了」）。
  规则：`AndroidView(modifier = …clipToBounds())`；排查这类问题时第一眼看「打开后不动手」的那一帧，别只看滚动之后的截图。
- **别改 Chromium 给 WebView 量出来的高度，哪怕 1 px。** 让邮件 WebView 的 `onMeasure` 结果与 Chromium 自己的不同，它就退出 wrap-content 模式，
  按新高度重新排版，文档随之变高，再量再变高（实测 38 335 → 88 813 → 120 000 px）。规则：只在 `onDraw` 里比较 `contentHeight * scale` 与已量高度，
  差超过容差再 `requestLayout()`，由 Chromium 重新量；`computeVerticalScrollRange()` 在视图被改高后会跟着涨，不能当内容高度。
- **给 `loadDataWithBaseURL` 传 http(s) 地址，wrap-content 的 WebView 要空白半秒才出正文。** 真机 trace 里 6 次「创建 → 第一次绘制」都是 564–575 ms，与邮件大小无关：
  Chromium 对地址是 http(s) 的文档推迟提交第一帧，直到画出内容或满 500 ms（paint holding，`LocalFrameView`）；而高度为 0 的视图什么也画不出，高度又要等第一帧提交才报上来。
  规则：用 `null`（`about:blank`）加载，相对地址用文档里的 `<base>` 解决；时间总是同一个整数附近时先怀疑有定时器，不要先去优化内容。
- **页面重建后滚动位置回到顶部，因为正文是异步的。** 页面被两层以上的页面盖住、旋转、切换深色都会重建；`ScrollState` 恢复了位置，但第一次测量时 WebView 还是 0 高，
  位置被夹到 `maxValue`，内容回来后也不会再滚回去。规则：高度异步得出的内容，把上次的高度存进 `rememberSaveable` 并先占住（`BodyHeight`），不要只恢复滚动位置。
- **WebView 的算法变暗不会把 `#fff` 变成纯黑，而是 `#121212`。** 发件人只要写了一句 `background:#fff`，深色下邮件就是黑页面上的一个灰盒子；
  自己的基础 CSS 写白底也一样。规则：基础 CSS 不写背景，只有白底的邮件由 `HtmlPreparer` 让背景透明；深色效果用截图取像素核对，肉眼分不出 #000 和 #121212。
- **`Row(horizontalArrangement = spacedBy(n))` 里的空 `FlowRow`（没有任何子项）仍占一个间距**，行尾的邮箱名因此缩进 8dp。
  规则：没有内容的块不要组合（`if (has) FlowRow { … }`），不要靠它自己「空了就没有宽度」。
- **`Text(fontSize = …)` 的改动要看真机截图的行距才算数**：邮件行密度靠去掉 `spacedBy`、统一 padding 才真正变矮（行高 313px → 273px），
  只改字号只缩了一点；改完用同一屏对比截图量行距。
  含中文的一行也会比 `lineHeight` 高（回退字体的行框更高，约 +2 sp），同一个列表里中文行就比英文行高一截。规则：要等高的行给每一行文字 `heightIn(min = …)`（按 sp 换算），种子数据里中英文标题都要有。
- **`OverlayDropdownPopup` 对齐的是它父布局的右缘**：直接放在通栏的行里，菜单就贴住屏幕边（助手会话列表的长按菜单）。规则：在行里包一层 `Box(Modifier.matchParentSize().padding(horizontal = PageMargin))` 再放菜单。

- **miuix `TextField` 带 `leadingIcon` 时，文字框没有起始内边距，文字紧贴图标；图标矢量的「墨迹」大小也各不相同。** 搜索页的占位字离放大镜只有 3 dp，
  右侧星花（矢量占满 24 dp 视口，墨迹 22 dp）比放大镜（墨迹 18 dp）大一圈；`TextButton` 放进没有水平 padding 的 `Row` 贴到屏幕右缘。
  规则：前置图标自己加 `padding(start, end)`（14 / 10 dp）；对比图标大小看墨迹而不是 `size`（viewport 960 的 Material Symbols 四边留白，放大镜墨迹 18 dp、× 只有 14 dp；viewport 24 的老图标几乎不留白）；
  行内操作用图标按钮并让它的墨迹对齐 16 dp 页边距。
- **输入框旁的按钮用 `Alignment.Bottom` 对齐，单行时就偏下。** 助手的发送键比输入框矮（48 dp 对 52 dp，输入框还有 4 dp 外边距），贴底后中心比输入框中心低约 9 dp；
  改成 `CenterVertically` 又会让多行时的按钮悬在中间。规则：按钮槽高 = 单行输入框高（2 × `TextFieldDefaults.InsideMargin` + 固定行高），两者共用下边缘，
  单行居中、多行自然对齐最后一行；用截图分别看单行和三行。同类问题：`Row` 里给 `trailing` 再加一层 `padding(top)`，
  而内容自己已有垂直 padding（写信页的「抄送/密送」比「收件人」低 6 dp）。
- **库的默认控件替你做了「截断」这类决定。** mikepenz 的表格把每格限成 1 行省略、列宽固定 160 dp，手机上「Acme Sound Be…」「#…」读不全也点不到，
  而服务端的提示词恰恰要求模型用表格列邮件（第一列「主题 `[#id]`」）。规则：接第三方渲染库时，把服务端提示词规定的输出形态（表格、列表、引用）都造一份真实内容放进测试会话；
  表格自己实现（`AssistantTable`），不要在默认样式上缝缝补补。
- **先在设备上逐条复现，再下结论。** 「表格里的引用点不了」被猜成库没接线链接点击；实际在模拟器上点可见的 `#383` 能打开会话，
  真正的问题是单元格被截成「#…」和没有整行点击。规则：怀疑某条路径失效，就在设备上把段落、列表、表格、芯片逐个点一遍并记录结果，再动代码。
- **正常状态画成灰色。** 邮箱页的状态点 `Idle` 用 `onSurfaceVariantSummary`，看上去和「停用」一样。规则：正常 = 绿（`StatusColors.success`），异常 = 红，进行中 = 主色，
  灰只给停用和未知；判定规则对着网页端（`AccountsPage`、`OverviewPage`）核对，不凭想象。
- **Kyant `rememberLayerBackdrop(onDraw = …)` 的 lambda 必须 `remember`。** 它按 lambda 的身份缓存 `LayerBackdrop`，每次重组都传新 lambda，
  录制结果就被丢掉重来（顶栏闪烁）。同理，`drawBackdrop` 的 `shape`/`effects` lambda 若捕获会变的值，要提到外面或 `remember`，
  否则每次重组都重建效果（`ShapeProvider` 没有 `equals`）。
- **用 `HorizontalPager` 做标签页后，「谁把录制交给标签栏」要重新想。** 原来每个页面的 `PageScaffold` 把自己的录制发布给标签栏；pager 同时组合四页，
  最后一个发布的赢，滑动中两页错开时也只有一页的画面。规则：标签栏用对整个 pager 的一份录制；页面各自的录制只给自己的顶栏。
- **`ThreadScreen` 的回复按钮在每封邮件的正文里，长邮件要滚到底才能点。** 改成悬浮工具条（`PageScaffold(bottomToolbar=)`）之后，Snackbar 也要抬到条的上方（用 `content` 收到的底部 padding）；
  这一页有 WebView，条**不能取样**（`blurBar = false` 时玻璃只画色、高光、阴影）。
- **玻璃的颜色要在绘制时从状态读，不能只靠换一个新的修饰符。** `Modifier.glass` 把颜色放进 `remember` 的键，颜色一变就换新修饰符；
  高版本系统上 Kyant 的玻璃更新后不会自己重画（API 35 测得重画 0 次，API 32 是 1 次），发送、筛选、完成这些按钮生效后一直是灰的。以前每次定位都重画，
  把这个问题盖住了，省掉多余的重画后才露出来。规则：`rememberUpdatedState(color)`，在 `onDrawSurface` 里读 `.value`；减少重画之后，
  逐一检查**原地变样**的控件；玻璃的重画测试在 API 32 和 35 上各跑一遍（`GlassRedrawTest`）。
- **玻璃效果的取样源只录页面内容，不能包含画它的栏。** 把 `layerBackdrop` 套在整页（含顶栏）上，栏会取样到自己上一帧的画面。
  规则：`layerBackdrop` 只加在内容容器上，栏是它的兄弟；多个栏共用一份录制（`GlassBackdropHost`），不要各录一份。

- **`-gpu swiftshader_indirect`（宿主端 gfxstream 软件渲染）一遇到「模糊 + 任何叠加绘制」就原生段错误，整个模拟器消失。**
  `dmesg`：`qemu-system-x86_64-headless: RenderThread: potentially unexpected fatal signal 11`。渐变顶栏合并后共享模拟器每次启动 App 都崩，
  Pixel 9a 真机完全正常。逐项对照实验（同一宿主、同一操作序列，每次只改一处）：去掉顶栏模糊 → 稳；24dp 纯模糊 → 稳；
  模糊 + 在 `onDrawSurface` 里画渐变底色 → 崩；模糊放进单独离屏层再用 `DstIn` 渐隐 → 崩；关掉整页录制、关掉页面预载 → 仍崩。
  结论：是模拟器渲染后端的缺陷，不是 App 逻辑。规则：共享模拟器一律 `-gpu guest`（客户机内软件渲染，慢但稳，见 `docs/dev/setup.md`）；
  怀疑渲染崩溃时先用同一 APK 在真机上复现，再用「每次只改一处」的对照实验定位，别同时改多处。
- **顶栏渐变带与栏等高，不要多铺一截。** 曾让带比测得的栏高多 14dp（画到父级边界外）；它没有必要（渐变本来就在栏的下沿归零），而且是上面那串崩溃里最先复现的一个组合。

- **miuix 的 `colorScheme.surface` 不是「卡片色」。** 浅色下它是页面灰（F7F7F7），深色下是纯黑，抽屉面板用它与页面分不出层次（深色下只剩遮罩后页面的文字轮廓）。
  规则：浮层面板、卡片用 `surfaceContainer`（浅色白、深色 242424）；`primaryContainer` 是饱和蓝不是浅底，选中底色用 `primary.copy(alpha = 0.14f)`。
- **边缘到边缘的滚动列表从状态栏、手势条下面滚过去时，文字与时钟、手势条叠在一起。** 规则：用面板色的渐变盖住两条栏的 inset（`BarFade`，只画不拦截触摸），列表本身仍用 `contentPadding` 承接 inset。
- **miuix 的 `OverlayBottomSheet` 不避开导航栏**（默认 `insideMargin` 底部为 0，只做 `imePadding`），六个底部弹层的最后一行都压在手势条上，用户在真机上才报告（收件人卡片的「写邮件」贴着手势条）。
  对话框没有这个问题（miuix 的对话框自己加了 `navigationBarsPadding`），所以只看对话框看不出来。规则：底部弹层一律用 `core:ui` 的 `AppBottomSheet`（内容后补导航栏高度与 8 dp）；
  用第三方容器时先读它的源码确认它处理了哪些 inset，并在手势导航的真机上看最后一行。
- **标签页根里写 `LaunchedEffect(vm) { vm.refresh() }`，以为每次进入标签都会刷新。** 主页的 pager 让四个标签常驻组合，这个效果每次启动只跑一次；
  服务端不推事件的数据（AI 助手会话）于是从不更新，网页上新问的对话在手机上看不到，代码注释还写着「每次聊天后重新进入标签」。
  规则：「回到前台就刷新」用 `lifecycle.repeatOnLifecycle(RESUMED)`，标签页再加「当前选中」的条件（`navigator.tab == MainTab.X`）；
  验证时真的在另一端改数据，再分别试切标签、退到后台再回来。
- **自定义浮层的返回手势：用 miuix-nav 公开的 `PredictiveBackHandler`（`enabled = show`），写在宿主内容里。** 它走共享的 navigation-event 分发器，
  「后注册且启用的先收到」，所以浮层打开时它先于页面和 `NavDisplay` 的处理器收到返回；关着时 `enabled = false`，返回键照常往下传（Robolectric 里 `onBackPressedDispatcher.onBackPressed()` 也能验证）。
- **在布局阶段从 `LazyListState.layoutInfo` 取视口、内边距算尺寸，总是晚一帧。** `layoutInfo` 是上一次测量的结果；助手的最新回答用它算「屏幕剩余高度」做最小高度，
  键盘收起那一帧内边距已经变了、回答还是旧高度，列表被「内容不够长」往回夹，问题被带离顶部 300 dp（Robolectric 测试暴露）。
  规则：随内边距变的量，用交给列表的同一次组合里已知的内边距（作为修饰符参数）加上不随它变的视口高度；`layoutInfo` 只用来观察结果（是否在末尾、视口变了没有）。
- **一张「卡片」由多个惰性行拼成时，行的增减不能用 `animateItem`。** 每行各自位移、各自淡入淡出，过程中卡片裂成几块、行互相叠在一起，静止截图看不出来，
  录屏逐帧看才发现（邮箱页进出编辑）。规则：同一张卡里的行增减用一个共享的动画值改行高（`layout` 里读），下面的内容自然跟着走；`animateItem` 只用在整组折叠。
  动画改完要逐帧看：`adb exec-out screenrecord --output-format=raw-frames --size 180x404 -` 取原始帧，挑出有变化的拼成一张图。
  原始帧很大，尺寸要小、自己计时停掉录制，不要用 `--time-limit` 等它结束。
- **`focusManager.clearFocus()` 在非触摸模式（实体键盘、Robolectric）下没用：系统马上把焦点还给输入框。** 搜索页用「输入框有焦点」决定显示建议，点「AI 搜索」后结果一直被建议盖住；
  触屏真机上看不出来，是 Robolectric 屏幕测试发现的。规则：要让输入框失去焦点，就把焦点移给内容容器（`Modifier.focusRequester(x).focusTarget()` 加 `x.requestFocus()`），不要清空。
- **`snapshotFlow { textState.text }` 看到的是每一帧的文字，不是每一次编辑。** 收件人框用「比上次多出一个以上字符」判断粘贴，真机上打字快一点，
  同一帧的几个字符一起到达，打到一半的 `ann@team.examp` 被当成粘贴收成胶囊，剩下的 `le` 留在框里变红；逐字输入的 Robolectric 测试看不出来。
  规则：要区分「一次编辑」（粘贴、键盘整词填入）就用 `InputTransformation`，它逐次收到编辑；测试里也要造一次「多个字符合成一次回调」。
- **延迟上报的输入框，在发送、离开前要先把当前文字推给 ViewModel。** 正文停笔 300 ms 才上报，打完最后几个字立刻点发送，发出去的是旧正文。
  规则：发送、关闭、切到后台前先调 `ComposeFormState.commit()` / `pushText()`，再读 ViewModel 的状态。
- **放在 `key(generation)` 里的「只做一次」效果会随表单重建再做一次。** 写信页撤销发送后服务端副本重新载入，表单重建，「打开时聚焦」又跑一遍，键盘自己弹起来。
  规则：一次性的标记放在 `key` 外面（页面级 `rememberSaveable`）。
- **miuix 的底部弹层和对话框关完时会收键盘，不管键盘是谁弹的。** 从弹层里点「回复」，写信页在弹层还在关的时候就聚焦并弹出键盘，约 450 ms 后弹层消失，`MiuixPopupUtils` 看到键盘占着位置就 `hide()`。
  单独渲染写信页的测试看不出来：要有正在关闭的弹层，还要把键盘的 insets 派发给窗口（`ComposeKeyboardTest`）。规则：从弹层打开、又要弹键盘的页面，等弹层关完再聚焦；弹层关闭期间它还盖着页面，触摸也到不了下面。
- **对话框关闭的 260 ms 里还能点，文字也还在按传进来的参数重画。** 连点两下「删除」执行两次；「彻底删除 3 个会话？」的数字取自多选，点确认后多选清空，关闭途中就变成「彻底删除 0 个会话？」，
  「发送记录」变成「草稿」。又一次：确认回调先「关闭」再「执行」，而要执行的内容就存在决定显示与否的那个状态里，关闭先把它清掉，点确认什么也没发生（屏幕测试抓到）。
  规则：`AppAlert` 自己只认第一次确认；标题、正文、按钮状态用 `rememberLast(对象)` 取；先执行再关闭。测试停掉时钟逐帧断言文字，并且一定要有「点了确认真的执行」的用例。
- **弹簧会越过终点，用「现在在哪一侧」拦不住另一侧的内容露出来。** 行弹回原位时第一帧被夹到 0，「哪一侧」随之归零，下一帧的 1 px 就露出了右滑的按钮（还白白组合了一次）。规则：用动画开始时的那一侧判断（`RowSwipe.slide`）。
- **同一行里的中文标签和英文内容，内边距相同也对不齐。** 中文走后备字体，行更高、基线更低（16 sp 时差约 4 dp）；`lineHeight` 的首尾又默认被裁掉。
  规则：标签与内容用 `alignByBaseline()`；高度不能随文字变化的地方（占位的一行、富文本的每一段）给固定高度或 `LineHeightStyle(Center, Trim.None)`。
- **下拉刷新把「向下拖」全部吃掉，收起的大标题再也拉不开。** `PullToRefresh` 在列表和 `PageScaffold` 之间，列表到顶后的剩余位移先到它手里；只有滚到顶、点标签回顶时标题才展开，截图里一直是小标题才发现。
  规则：页面有可折叠标题时传 `PullToRefresh(topAppBarScrollBehavior = LocalPageScrollBehavior.current)`；提示语用 `pullRefreshTexts()`，miuix 默认的是英文。
- **设了 `lineHeight` 加 `LineHeightStyle(Center, Trim.None)`，中文行仍比拉丁行高 1–2 dp，列表里各行高矮不齐。** 回退字体（中文、emoji、箭头）的行距由 `StaticLayout` 另算，不受行高样式约束。
  规则：要求等高的行用 `Modifier.layout` 直接报「行高 × 行数」，文字居中放进去（`ThreadRow` 的 `Line`），不要用固定 dp（字体缩放会裁字）。
- **给第三方组件的静态 `CompositionLocal` 传了每次新建的对象，它下面的所有内容每次都强制重组，连参数没变的也不例外。** Markdown 库的链接表、图片加载器都是 `staticCompositionLocalOf`，
  默认参数每次新建一个，流式回答因此每 50 ms 整篇重组。规则：用第三方组件前看它提供了哪些 `CompositionLocal`、哪些是静态的；给静态的传常量，会变的内容放进它持有的快照状态里。
- **每次写入各自 `scope.launch { store.edit … }`，先后顺序没有保证。** 令牌和 Cookie 连续保存时旧值会盖住新值，退出登录后还可能被晚到的写入写回来；
  表现只是 CI 上一个测试偶尔失败（`SessionRepositoryGateTest`）。规则：不等结果的写入排成一队（公平的 `Mutex` 加 `CoroutineStart.UNDISPATCHED`，
  见 `SessionStore`）；偶尔失败的测试先当成真问题查，用重复几十轮的测试稳定复现，不要只点重跑。
- **`LaunchedEffect(text) { parse(text) }` 在 `text` 变得比解析快时永远解析不完**（每次变化都取消重来）。规则：高频输入用一个长期协程
  `snapshotFlow { latest }.collect { }`（收集慢时自然跳过中间值），不要用键重启。

## 网络与接口

- **两个模块各自在 `core/model`（同一个包）定义了同名的 `MessageBatchRequest`**，合并后 Redeclaration。
  规则：新建模型前先 `grep -rn "class <名字>" core/model`；已有就复用，语义不同就换名字。
- **给共享接口（如 `MailApi`）加方法，会让其他模块里实现它的测试 Fake 编译失败**，而且要等合并后才暴露。
  规则：改共享接口前 `grep -rn ": MailApi"` 找出所有实现（含其他模块的 `src/test`）一起改；合并后跑全量 `testDebugUnitTest`。
  第二次：两个并行代理，一个给 `ChatActions` 加了构造参数，另一个的新测试里构造了 `ChatActions`，各自分支都绿，合并后测试编译失败。
  派工时若两边都会碰同一个类型，在任务说明里写明谁改它的签名；合并后先跑测试编译再看 Git 冲突是否解决干净。
- **接口文档里的路径要对着服务端路由核对。** `api.md` 写过 `PUT /api/v1/contacts/:address/alias` 和 `DELETE /api/v1/reports/:id`，
  服务端只在 `/api/admin` 下有它们（只认会话 Cookie）。规则：新接口先在 `server/src/app.ts` 找挂载前缀，再在 `api/*.ts`
  看路由和 zod 模式，最后用本地实例发一次请求。
- **`DamailJson` 省略 null，PATCH 会把省略读成「不变」。** 要清空的字段（草稿的 `fromAddress`、`bodyHtml`、`followUpDays`）必须显式发 JSON `null`，
  清空列表要发 `[]`。这类请求体手工构造 `JsonObject`，并在单元测试里断言。
- **401 也带服务端的本地化 `error` 文本，不能丢。** `apiCall` 最初把 401 直接映射成不带消息的
  `Unauthorized`，登录时「用户名或密码错误」变成了通用的「登录失败」。规则：所有错误状态都先解析 `error` 字段再分类（`ApiCallTest` 覆盖）。
- **凭证请求头不要放在 OkHttp 应用拦截器里加。** OkHttp 默认跟随重定向，应用拦截器只看到跟随之后的结果，而且重定向时自定义头
  （`CF-Access-Client-Secret`）会原样带到另一个主机，`Authorization` 才会被剥掉。规则：按跳加头、按「协议+主机+端口」比对源，
  用网络拦截器；要在重定向前拦下（访问网关）就在网络拦截器里抛 `ProtocolException` 的子类（OkHttp 不重试它，普通 `IOException` 会被换路由重试）。
- **网关/代理的回答别当成「不是 DaMail」或解析失败。** Cloudflare Access 等对 API 请求回 302（到另一个主机）、非 JSON 的 401/403，
  或 200 的 HTML 登录页；DaMail 自己的 API 永远回 JSON。规则：这三种按「网关」处理（`GateDetector`），不退出登录；`/api/auth/status` 回 HTML 才是「不是 DaMail」。
- **`SessionRepository` 的 `serverUrl` 会被会话存储的每次更新重置。** `state` 的 `onEach` 在 DataStore 任何键变化时（写 Cookie 也算）把内存里的
  地址设成「已登录会话的地址」，未登录时是 null，向导正在用的地址就丢了，请求抛 `NoServerException`（测试里偶发）。
  规则：向导用的地址放进 `pending`，`onEach` 在 `pending != null` 时不清空；登录成功或退出后才清掉。
- **`CookieManager.getCookie()` 只给 `名=值`，没有域、路径、过期。** 重建 Cookie 时按服务器主机做 host-only，过期取 JWT 的 `exp`；
  还要带上全部 Cookie（`CF_Binding` 等），只留 `CF_Authorization` 会被边缘拒绝。
- **测试桩在 http 上设 `SameSite=None` 而不带 `Secure`，Chromium/WebView 会直接丢掉这个 Cookie。** 规则：http 的桩不要写 `SameSite=None`。
- **SSE 里 `callbackFlow` 默认缓冲只有 64，`trySend` 满了只返回失败、不报错，事件被静默丢掉。** 文本增量不能丢。
  规则：不能丢的流在 `callbackFlow { … }` 后加 `.buffer(Channel.UNLIMITED)`（`AssistantStream` 已这样做；`LiveEventSource` 没有，它的刷新类事件可丢）。
- **`apiCall` 拿不到响应头**（`DamailException.Http` 没有 `Retry-After`），翻译排队已满时无法按服务端给的秒数暂停。
  规则：需要响应头的接口返回 `retrofit2.Response<T>`，在 core:network 里包一个只暴露自家类型的扩展，功能模块不依赖 Retrofit 类型。
- **别把服务端的「进行中」状态直接画成转圈。** 邮件页顶栏转圈绑定了邮箱的服务端状态 `syncing`：大邮箱初次同步本来就可能持续很久，
  漏掉事件或缓存里存着旧值时会一直转（真机上转了几分钟）。规则：转圈只表示自己发出的、还没返回的请求（`finally` 里清除）；
  服务端状态放在它自己的页面（邮箱页）显示。
- **解析导出的 `mailto:` 用 `Uri.toString()`（保留编码），不是 `schemeSpecificPart`（已解码）。** 已解码的串里 `%2C`、`%26` 会和分隔符混在一起；
  RFC 6068 里 `+` 是加号不是空格（不能用 `URLDecoder`）。规则：见 `MailtoLink`（有单元测试），主题去控制字符，各字段设长度上限。
- **服务端会自己删渠道，而只比较端点摘要发现不了。** 服务端在推送服务器对端点回 404/410 时删除 `webpush` 渠道，分发器之后仍报同一个端点，
  摘要没变，应用永远不重建（模拟器端到端里发生过，重启 App 也没用）。规则：登记「我在服务端创建了什么」的客户端，要能核对它还在不在
  （`GET /api/admin/channels` 看 `items[].id`），只在明确不在时才重建，错误和未知什么都不改；并且在周期任务里复查，不只在启动时。
- **连接库的 `unregister` 顺带丢掉了已保存的分发器，两个分发器又没有默认时，关开关再打开就是「未启用」。** 库在注销最后一个注册时一并忘掉分发器；
  我们只在自愈那一条路径上放回了它，关开关、退出登录、换用户、服务端不支持都漏了（第二轮模拟器端到端发现）。规则：包装第三方库的「取消」操作时，
  先列出它顺带丢弃的状态，把属于别的层的（这里是设备上的分发器选择）自己保存、之后放回；测试里的假实现要照库的真实副作用写，否则测不出来。
- **刚装好、从没打开过的应用处于 Android 的「已停止」状态，会丢掉所有发给它的广播。** 装了 gCompat-UP 后回到应用，设置里一直是「未启用」，点了也没用：只装一个分发器时
  我们走「只保存再 `refresh()`」，那是又一条会被丢弃的广播；之前用系统选择器选成功，是因为选择器启动了它的 `LinkActivity`（`dumpsys package` 里
  `stopped=true notLaunched=true`，第二轮模拟器端到端发现）。规则：要给另一个应用发广播，先确保它不在停止状态——用户操作里启动它的 Activity
  （连接库的 link 流程，一个分发器也一样走）；注册前检查 `ApplicationInfo.FLAG_STOPPED`，处于停止状态就不发，让用户点一下。
- **卸载正在用的分发器后，刚选好的下一个被连接库一起删掉。** 问它「保存的是哪个分发器」（`getSavedDistributor`）有副作用：那个应用不在了，它会给自己发一条「已注销」广播，
  处理时删掉所有分发器，包括我们几毫秒前刚保存的；设置里变成「未启用」，推送停到下次检查（9a 真机上发现，单元测试的假实现没有这个副作用）。
  规则：第三方库的「读取」方法也要看源码有没有副作用；换掉一个外部依赖时，先自己同步地清干净旧的，再设置新的，不要和库的异步清理抢。
- **自动化测试把真机锁了屏。** 9a 有锁屏密码，`input keyevent 223` 之后脚本解不开，只能等手机主人。规则：在真机上测熄屏、Doze 放在最后一步，先说一声，或者只用 `deviceidle force-idle` 而不熄屏。
- **用「请求一个旧服务端可能没有的路由」来探测功能，对官方镜像是灾难。** 旧版本对未知的 `/api/admin/...` 路由不回 404，而是 SPA 的回退页面（`200 text/html`）；
  `GateDetector` 把「本该是 JSON 的成功回答是 HTML」当成访问网关，于是每次启动和每次进通知设置都弹「需要访问权限」（用最新的官方镜像做端到端时才发现，之前只对着带新功能的服务端测过）。
  规则：功能探测只读一个**每个版本都有、永远回 JSON** 的接口里的字段（这里是 `GET /api/admin/channels` 的 `types`），有了才请求新路由；
  任何新请求都要在「旧服务端」上测过（回退页面是 200 HTML，不是 404），测试里用真实的网络层加会回 HTML 的假服务端，断言没有网关上报、没请求新路由。
- **列表行上的信息和搜索条件的范围不同：行上的 `labels`、`unread` 是整个会话的，搜索比较的是单封邮件。** 按行上的标签把会话从「主要」里拿走、
  再用 `label:` 查询去显示它，标签只贴在已发送那封上的会话就哪一页都没有了（写代码前在测试实例上造数据才发现）。
  规则：把一个列表拆成几个查询时，先验证「每一行至少在一个查询里」，用随机数据做成测试（`ThreadPagerTest`，假服务端 `FakeInbox` 照真实语义写）；拿不准的行留在原处。
- **把「重复发一次注册也没关系」当成前提，没有限制并发。** 设置页回到前台、选完分发器、会话变化各触发一次 UnifiedPush 注册，首次注册重叠时 FCM 给出不同的地址，
  服务端存下的那个可能已经失效，第一次推送就回 410。模拟器上 30 轮里有 3 轮地址变了，3 轮都是 410；之前的端到端只跑了一遍，没有发现。
  规则：异步请求、答复另外送达的接口（广播、回调），发出后记下「在等答复」，答复、失败或超时之前不再发；验证首次注册要连做多轮（重叠触发、加网络延迟），每轮都真的推送一次。
- **先取服务端列表、后读本地记录，再用「本地有、列表没有」判断「被删了」。** 请求途中刚创建的记录会被误判。规则：先读本地记录，再请求列表。

## 测试

- **偶发失败先当成真问题查，不要直接重跑。** `ContactsViewModelTest` 高负载时偶发「忽略名单为空」，原因不在测试：打开页面时请求的旧名单晚于用户的修改返回，把修改盖掉了。
  规则：本地修改过的数据，修改之前发出的读取回来后要作废重取；用「先拦住第一个响应、改完再放行」的测试固定下来。
- **ViewModel 测试在机器有负载时偶发 `CoroutinesInternalError … UnconfinedTestDispatcher … SubscriptionsRepository.load`**（`SubscriptionsViewModelTest` 的
  `filterChangeRequestsThatFilterAndKeepsCountsMeanwhile`、`alreadyUnsubscribedRowsCannotBeConfirmedAgain`，单独跑能过）。后一次的堆栈最里层是
  「Dispatchers.Main is accessed after resetMain」：上一个测试的 ViewModel 没人停，它没等完的请求在 `resetMain()` 之后才回到 Main，失败算在下一个测试头上。
  现在 `feature:people` 的 ViewModel 测试用 `ViewModelRule`：先取消并等待每个 ViewModel，再 `resetMain()`。旧写法重复 8 遍的对照没有复现，所以只堵住了这条路径，不能算证实修好。
  2026-12-21 又在 `feature:home` 出现（失败算到了 `ReportsRepositoryTest` 头上），那里的三个 ViewModel 测试也改用 `ViewModelRule`；其余模块仍是旧写法。
  试过把 io 换成 `Dispatchers.IO`：`flowOn(io)` 的缓存流在 IO 线程上结束、回到 unconfined 的 Main，同类异常**每次**出现，已撤回。
  规则：走真 HTTP 的 ViewModel 测试在 `resetMain()` 之前停掉 ViewModel；看这类失败先翻到堆栈最里层的 `Caused by`，出错的往往是前一个测试。

- **`runTest` 里 `advanceUntilIdle()` 不会推进 `backgroundScope` 里的任务**（只剩后台任务就算空闲），被测协程永远不执行（两个代理都遇到）。
  规则：要靠 `advanceUntilIdle()` 推进的被测对象（含当作 `appScope` 传入的作用域）用 `TestScope` 本身；`backgroundScope` 只给永不结束的收集器。
  ViewModel 里的 `flowOn(Dispatchers.Default)` 同理：构造函数注入 dispatcher，测试传测试调度器。
- **DataStore 的文件读写不在测试调度器上，`advanceUntilIdle()` 等不到它。** 用 `StandardTestDispatcher` 改了设置后立刻
  `expectMostRecentItem()` 拿到的还是旧值。规则：涉及 DataStore 的 ViewModel 测试用 `UnconfinedTestDispatcher`，
  并用 Turbine 的 `awaitItem()` 循环等到目标状态。
- **协程边界会复制异常（栈追踪恢复）**：Turbine 的 `awaitError()` 拿到的不是原来的异常对象，`assertSame(原异常, …)` 失败。
  规则：断言类型和 message。
- **mockwebserver3 与旧版 API 不同**：`server.close()`（没有 `shutdown`），`RecordedRequest.body` 是 `ByteString`（`.utf8()`）。
- **Robolectric 的 Compose 测试默认屏幕只有约 470dp 高**，`LazyColumn` 下半部分的行根本不会被组合，`assertIsDisplayed()` 报「not displayed」。
  规则：测试类加 `@Config(qualifiers = "w411dp-h2400dp-xxhdpi")`。
- **测试里打开 miuix 的弹出菜单报 `No NavigationEventDispatcher was provided`**：模块的测试 classpath 上 `androidx.activity` 太旧。规则：模块加 `testImplementation(libs.androidx.activity.compose)`（`feature:reader`、`feature:assistant` 已有）。
- **一个测试里 `compose.setContent` 只能调一次**（第二次抛 `IllegalStateException`）。要比较多种主题，把变体并排放进同一个 `Column` 里一起组合。
- **Robolectric 里文字宽度几乎为 0**：不带 `fillMaxWidth()` 的 `Column` 只有几像素宽，`onRoot().performTouchInput { swipeUp() }` 落在它旁边，
  列表「滚不动」其实是测试没点到它（几乎被当成产品 bug）。规则：被滚动的容器加 `fillMaxSize()`，并先写一个「裸 Column 能滚」的对照用例。
- **`performClick()` 之后直接 `waitUntil { 读状态 }` 永远等不到**：点击事件要主线程消息队列处理过才生效，`waitUntil` 不会处理。
  规则：点击后先 `waitForIdle()` 再轮询；读 DataStore 用 `runBlocking(Dispatchers.Default) { … }`，不要在主线程 `runBlocking`。
  只在轮询前 `waitForIdle()` 一次也不够：本机能过，GitHub Actions 上超时，挡住了 v1.0.0 的发布。规则：用每轮都 `waitForIdle()` 的轮询
  （`SettingsScreensTest.awaitStored`，15 秒），不要用 `compose.waitUntil(5_000) { 读存储 }`。
  第三次：`ThreadScreenSmokeTest` 点删除后 `waitUntil { navigator.current() == … }` 超时，先误以为是机器慢，把超时加到 30 秒。条件里不读语义树的都算这一类，加超时没有用。
- **用墙钟给「不是二次方」的测试设上限，机器同时跑几个构建时就会失败**（38 秒，上限 10 秒）。规则：量当前线程的 CPU 时间（`feature:reader` 测试里的 `cpuSeconds`）。
- **测试里点完开关马上 `runBlocking` 读 DataStore 会死锁，`awaitStored` 的 15 秒期限也救不了它。** DataStore 在持锁期间把写入的变换派发回调用方的调度器（主线程），
  而第一次读取要等同一把锁；主线程正被 `runBlocking` 占着，两边互相等。平时首次读取早已完成所以能过，机器负载高时卡了十分钟，还一直占着全机的 Gradle 锁。
  规则：测试开始时先读一次存储（`SettingsScreensTest.loadStore`），`runBlocking` 里套 `withTimeout`；测试十分钟没有新结果就用 `jstack` 看自己的测试进程卡在哪。
- **阅读页的滚动只用短邮件验证过，长邮件和长会话一次都没试。** 上一轮模拟器检查只打开了几行的邮件，页面本来就不用滚，「整页滚动」和「WebView 自适应高度」
  都没有被检验到，用户在真机上打开第一封长邮件才发现不能下滑。规则：改动滚动、高度、手势相关的代码，种子数据里必须有长 HTML 简报（宽表格加图片）和多封长邮件的会话
  （`tools/testenv/seed_reader.py --long`），并且**分别从正文和从头部各划一次**，对比划前划后的截图，再看日志里的滚动值；纯文本邮件和 HTML 邮件各一封，
  这样才分得出是 WebView 的问题还是整页容器的问题。
- **Turbine 里「等到状态里某字段变回初始值」会被缓冲里更早的状态提前满足。** 例如 `until { it.working.isEmpty() }` 先收到请求发出前的旧状态，
  随后断言「请求已发送一次」读到 0（`webPageUnsubscribeOpensTheLinkFirstThenRecordsIt` 在机器有负载时十有八九失败）。
  规则：等待条件里同时带上副作用已发生的证据（请求已被记录），不要只看状态字段。
- **Compose 整屏测试里，`waitUntil { 读假 API 的记录 }` 等不到 ViewModel 的协程**（主线程 Looper 没人跑，点击后的筛选请求要等到测试结束才发出，表现为「点了没反应」）。
  规则：轮询里调 `compose.waitForIdle()`；需要 `.activity`（发系统返回）用 `createAndroidComposeRule<ComponentActivity>()`；整屏测试用 `AppGraph.singleton(MailRepository::class) { 带假 API 的仓库 }` 预先注册，不必起 MockWebServer。
- **屏幕测试里有两个可滚动节点（背后的列表和浮层的列表），`onNode(hasScrollAction())` 报「找到 2 个」。** 规则：用 `hasScrollAction() and hasAnyDescendant(hasText(…))` 限定。
- **Compose 测试里 `getBoundsInRoot()` 是被列表裁剪后的矩形**：半个屏幕外的行 `bottom` 被截在列表边缘，「没有跟随到末尾」被断言成「在末尾」。
  规则：要量行的真实位置用 `fetchSemanticsNode().positionInRoot` 加 `size`。
- **检验「第一帧就在末尾」的测试，最后一行必须比屏幕高、并记录哪些行被组合过。** 最后一行比屏幕矮时，从「最后一行、偏移 0」开始也会被列表夹到末尾，
  把初始偏移改成 0 测试照样通过。规则：滚动类测试写完后故意弄坏实现（偏移 0、关掉跟随、去掉最小高度）确认会红；
  「从没显示过开头」用组合记录（`SideEffect` 里记 key）断言，不要只看最后的位置（后续效果会把位置纠正过来）。
- **数「重画了几次」的测试用 `view.draw(Canvas(bitmap))`，次数永远偏多。** 位图画布没有 RenderNode，每一层每次都从头执行绘制代码，改没改都是红的。
  规则：录进 `RenderNode("window").beginRecording()`，和真实窗口一样只重录失效的层（`GlassRedrawTest`）。Robolectric 的原生渲染编译不了玻璃和圆角的 AGSL
  （`cannot swizzle value of type 'shader'`、`'color' is not a valid layout qualifier`），这类测试加 `sdk = [32]`，走没有 RuntimeShader 的分支。
- **`mainClock.autoAdvance = false` 时，`runOnUiThread { 改状态 }` 之后直接推进时钟，界面不会变。** 快照的变更通知还在主线程队列里。
  规则：改完先 `waitForIdle()`（时钟不会走），再 `advanceTimeBy`。
- **拿几小时前量的旧数字当「改前」，得出了不存在的改善。** 收件箱滚动的 p95 从 23 ms「降」到 14 ms，把旧包重新装上再量也是 15 ms：变的是手机的状态，不是代码。
  规则：改前改后的包交替安装、同一时段各量至少三轮，范围重叠就算没有变化；没这样量过之前不对外说「变快了」。
- **从 trace 推断「哪个页面重组了」时，只看时间先后会认错页面。** 返回后 700 ms 的 41 ms 长帧先被当成收件箱列表重组，其实是首页：它在返回动画的最后一帧才重新进入组合。
  规则：对照帧里的线索（`compose:pager`、`insertMovableContent`、`onForgotten`），再用一个只记录进入和离开组合的小测试跑一遍同样的导航。
