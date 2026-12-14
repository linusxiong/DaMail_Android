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
- **Spotless 的 `**/*.kt` 会扫到 `.claude/worktrees/` 里其他代理的代码。** 规则：`targetExclude` 包含 `.claude/**`（已配置）。

## 资源与文案

- **Material Symbols 的 XML 视口不统一（960 或 24），`<vector>` 标签在哪一行闭合也不固定。** 按单一格式写的
  sed 弄坏了 `ic_auto_awesome.xml`。规则：只删除 `android:tint` 属性，并校验每个下载的 XML
  （`tools/icons/fetch.sh` 已经做了这两件事）。
- **带数量的文案用 `<plurals>`**（「已选 %d 个」），否则 lint 报 PluralsCandidate；读资源用 `LocalResources.current`，
  不要 `LocalContext.current.resources`（LocalContextResourcesRead：配置变化后可能是旧值）。

## 工具、环境与协作

- **不要把真实实例的响应存成文件，哪怕放在临时目录。** 为了批量检查模型能否解码，有代理写脚本把真实实例的 GET 响应落盘，被权限系统拦下。
  规则：真实实例只打印字段名和类型；要做解码验证就用本地测试实例（合成数据）的响应。
- **用脚本做字符串替换时，原文匹配不上会静默跳过。** 修 401 时用 Python `str.replace`，但 Spotless 已经重排过
  那段代码，替换没生效，错题本却记成了「已修复」，直到另一个代理发现。规则：修改代码用 Edit 工具（匹配失败会报错）；
  脚本替换必须先 `assert old in s`；修复后用测试或 grep 验证，再写进错题本。
- **共享网络命名空间的容器（`network_mode: service:app`）在 app 重启后会断网。** 测试实例 app 容器崩溃重启后，
  GreenMail 连不上（宿主机 `13025` 能连但立刻断开）。规则：app 设 `restart: unless-stopped`；app 重启后执行
  `docker restart damail-testenv-greenmail-1` 并重新灌数据（`tools/testenv/up.sh` 已处理）。并行代理不要自己重启共享实例，告诉负责人。
- **worktree 可能从 `main` 而不是 `dev` 切出**：开工时只有 LICENSE 和 README，缺 docs 与全部代码（五个代理都遇到）。
  规则：开工第一步 `git log --oneline` 加 `ls` 确认基线含 `dev` 的提交；不对且自己分支还没有提交时 `git merge --ff-only dev`。
- **并行代理都会选「下一个 ADR 编号」，合并时撞号。** 规则：代理用临时编号，负责人合并时按合并顺序重新编号并改掉所有引用。
- **`adb shell input text` 在密码框里会丢字符。** 规则：自动化输入后先截图核对字符数，或分段输入。
- **模拟器里的 App 访问 `10.0.2.2` 会超时**（新版模拟器 App 走 wlan 10.0.2.16，shell 能通 App 不通）。
  规则：联调本地测试实例用 `adb reverse tcp:18787 tcp:18787`，App 里填 `http://127.0.0.1:18787`。
- **新 worktree 里没有 `local.properties`（被 git 忽略），Gradle 报 `SDK location not found`。** 规则：从主仓库复制一份（不提交、不打印内容）。
- **多个代理同时构建会把共享模拟器的 CPU 饿死，它的看门狗会杀掉模拟器。** 规则：构建一律走 `tools/gradlew-locked`（已 `nice` 并限制 worker）；
  模拟器消失时告诉负责人，不要自己重启，也不要碰 adb 里另一台设备（用户的真机）。
- **Bash 工具实际是 zsh：`$var` 不会按空格拆分。** `cmd $names` 被当成一个超长参数。规则：多词展开用
  `bash -c` 包起来，或用数组。

## Kotlin 与 Lint

- **Kotlin 的块注释会嵌套：KDoc 里写 `/api/admin/*` 里的 `/*` 会再开一层注释**，文件末尾报 `Unclosed comment`，
  错误位置离原因很远（三个代理各踩了一次）。规则：注释里不写 `/*`，改写成文字（「`/api/admin` 下的路由」）或用 `:id` 之类的占位。
- **ktlint 的命名与行宽**：`const val` 用 SCREAMING_SNAKE_CASE（`ProjectUrl`、`MaxAge` 会被拒绝）；只有 `@Composable` 函数可以大驼峰；
  行宽上限 140（长 CSS/正则拆成多段拼接，测试里的长 JSON 用多行原始字符串加 `trimIndent()`）。规则：写完先跑 `spotlessApply`。
- **Compose lint 的几条硬错误**（会让 `lintDebug` 失败）：composable 里读 `Locale.getDefault()`（`NonObservableLocale`）→ 用
  `LocalLocale.current.platformLocale`；`remember { 改外部对象 }`（返回 Unit）→ 用 `rememberSaveable(saver) { … }` 或 `SideEffect`。
  另外 `BasicTextField(value: String, …)` 已弃用，新代码用 `TextFieldState` 的重载（监听变化用 `snapshotFlow`）。
- **没有源码时别猜第三方库的参数名**：`markdownAlertColors(isDark = …)` 编译失败（实际叫 `darkTheme`）；aar 里 `javap` 看不到参数名。
  规则：到上游仓库看源码（raw.githubusercontent.com），或只用位置参数。
- **lint 的 `NewApi` 按 minSdk 31 检查 JDK 方法**：`InputStream.readNBytes` 要 API 33，单元测试通过但 `lintDebug` 失败。
  规则：用平台通用的写法（手写读循环）；改完先跑 `:feature:<x>:lintDebug`，别留到最后。
## Compose 与 miuix

- **不要把含集合的模型声明为稳定，也不要用 ImmutableList。** 骨架最初加了 `compose-stability.conf`
  把整个 core.model 声明为稳定，并引入了 kotlinx-collections-immutable。android/skills 的
  jetpack-compose-performance 明确反对：强跳过模式下按实例（`===`）比较，强制稳定会对列表做 O(n) 的 `equals()`。
  规则：先读该技能再做性能相关的决定；ViewModel 只在数据真正变化时发出新实例。
- **miuix 的对话框、弹层渲染在「最外层」Scaffold 的宿主里（`renderInRootScaffold` 默认 true）。** 页面之间没有公共根
  Scaffold 时，写在 `PageScaffold` 外面（兄弟位置）的对话框静默不出现——阅读页的风险链接确认框、报告页的生成对话框都中招，
  而单元测试因为自己套了 `Scaffold` 没发现（三次）。**已根治**：`AppRoot` 加了不占 inset 的根 `Scaffold`。
  规则：Robolectric 测试里对话框外面也只套一层 `Scaffold`；真机/模拟器上把每个对话框点出来看一眼。
- **`DamailIcons.X` 是 `@Composable` getter，不能在 `remember { }`、`DropdownItem` 的 lambda 等非 Composable
  lambda 里读。** 一个菜单项列表放进 `remember` 就编译失败。规则：菜单条目直接在 Composable 里构建（条目少，
  不值得 `remember`），或先把图标取到局部变量再捕获。
- **miuix `DropdownItem.icon` 的类型是 `@Composable ((Modifier) -> Unit)?`，用 `icon?.let { { m -> … } }` 推不出 Composable
  lambda。** 规则：声明带类型的局部变量 `val c: (@Composable (Modifier) -> Unit)? = if (icon == null) null else { m -> … }`。

- **不要安装没有接到可见栏的 nestedScroll 连接。** `PageScaffold` 总是给内容容器装 `scrollBehavior.nestedScrollConnection`，
  但 `largeTitle = false` 时 `SmallTopAppBar` 没拿到这个 behavior，`heightOffsetLimit` 停在默认的 `-Float.MAX_VALUE`；
  miuix 的 ExitUntilCollapsed 在 `onPreScroll` 里一直「折叠」不存在的栏，吞掉所有上滑，所有小标题页（阅读页、源码页、写信、表单）的内容都滚不动。
  规则：连接只在对应的栏真的渲染并接了该 behavior 时才安装（现在是 `if (largeTitle)`）；回归测试在 core:ui `PageScaffoldTest`。
- **Kyant `rememberLayerBackdrop(onDraw = …)` 的 lambda 必须 `remember`。** 它按 lambda 的身份缓存 `LayerBackdrop`，每次重组都传新 lambda，
  录制结果就被丢掉重来（顶栏闪烁）。同理，`drawBackdrop` 的 `shape`/`effects` lambda 若捕获会变的值，要提到外面或 `remember`，
  否则每次重组都重建效果（`ShapeProvider` 没有 `equals`）。
- **玻璃效果的取样源只录页面内容，不能包含画它的栏。** 把 `layerBackdrop` 套在整页（含顶栏）上，栏会取样到自己上一帧的画面。
  规则：`layerBackdrop` 只加在内容容器上，栏是它的兄弟；多个栏共用一份录制（`GlassBackdropHost`），不要各录一份。

## 网络与接口

- **两个模块各自在 `core/model`（同一个包）定义了同名的 `MessageBatchRequest`**，合并后 Redeclaration。
  规则：新建模型前先 `grep -rn "class <名字>" core/model`；已有就复用，语义不同就换名字。
- **给共享接口（如 `MailApi`）加方法，会让其他模块里实现它的测试 Fake 编译失败**，而且要等合并后才暴露。
  规则：改共享接口前 `grep -rn ": MailApi"` 找出所有实现（含其他模块的 `src/test`）一起改；合并后跑全量 `testDebugUnitTest`。
- **接口文档里的路径要对着服务端路由核对。** `api.md` 写过 `PUT /api/v1/contacts/:address/alias` 和 `DELETE /api/v1/reports/:id`，
  服务端只在 `/api/admin` 下有它们（只认会话 Cookie）。规则：新接口先在 `server/src/app.ts` 找挂载前缀，再在 `api/*.ts`
  看路由和 zod 模式，最后用本地实例发一次请求。
- **`DamailJson` 省略 null，PATCH 会把省略读成「不变」。** 要清空的字段（草稿的 `fromAddress`、`bodyHtml`、`followUpDays`）必须显式发 JSON `null`，
  清空列表要发 `[]`。这类请求体手工构造 `JsonObject`，并在单元测试里断言。
- **401 也带服务端的本地化 `error` 文本，不能丢。** `apiCall` 最初把 401 直接映射成不带消息的
  `Unauthorized`，登录时「用户名或密码错误」变成了通用的「登录失败」。规则：所有错误状态都先解析 `error` 字段再分类（`ApiCallTest` 覆盖）。
- **SSE 里 `callbackFlow` 默认缓冲只有 64，`trySend` 满了只返回失败、不报错，事件被静默丢掉。** 文本增量不能丢。
  规则：不能丢的流在 `callbackFlow { … }` 后加 `.buffer(Channel.UNLIMITED)`（`AssistantStream` 已这样做；`LiveEventSource` 没有，它的刷新类事件可丢）。
- **`apiCall` 拿不到响应头**（`DamailException.Http` 没有 `Retry-After`），翻译排队已满时无法按服务端给的秒数暂停。
  规则：需要响应头的接口返回 `retrofit2.Response<T>`，在 core:network 里包一个只暴露自家类型的扩展，功能模块不依赖 Retrofit 类型。
## 测试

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
- **一个测试里 `compose.setContent` 只能调一次**（第二次抛 `IllegalStateException`）。要比较多种主题，把变体并排放进同一个 `Column` 里一起组合。
- **Robolectric 里文字宽度几乎为 0**：不带 `fillMaxWidth()` 的 `Column` 只有几像素宽，`onRoot().performTouchInput { swipeUp() }` 落在它旁边，
  列表「滚不动」其实是测试没点到它（几乎被当成产品 bug）。规则：被滚动的容器加 `fillMaxSize()`，并先写一个「裸 Column 能滚」的对照用例。
- **`performClick()` 之后直接 `waitUntil { 读状态 }` 永远等不到**：点击事件要主线程消息队列处理过才生效，`waitUntil` 不会处理。
  规则：点击后先 `waitForIdle()` 再轮询；读 DataStore 用 `runBlocking(Dispatchers.Default) { … }`，不要在主线程 `runBlocking`。
