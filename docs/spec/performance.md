# 性能规则

先读 android/skills 的 `jetpack-compose-performance`。以下是本项目的具体要求。

## 构建
- Release 开启 R8 全量优化与资源压缩；性能只在 `perf` 构建上测量：和 release 相同，但用调试签名、包名是 `app.damail.android.debug.perf`、
  允许分析（`profileable`），可以和其他版本同时安装。`tools/gradlew-locked :app:assemblePerf`。
- 帧时间用 `tools/perf/frames.py`（按脚本滑动、点按，读 `dumpsys gfxinfo`，给出各百分位和错过期限的帧数）。改前改后的两个包**交替安装、各量至少三轮**（旧新新旧…），
  同一场景看各轮的范围有没有重叠：手机状态不同，同一个包隔几个小时量，百分位能差一半。数字写进提交说明；
  需要看卡在哪里时用 `perfetto` 抓取（`sched gfx view` 加 `--app`）。
- 预编译的效果要单独量：安装后代码只解释执行加 JIT。`adb shell cmd package compile -m speed-profile -f <包名>` 模拟系统空闲时按配置文件的编译，
  `cmd package compile --reset <包名>` 回到刚安装的状态。改前改后用同一种状态比较。Baseline Profile 的生成见 [release.md](release.md)。
- `-PcomposeReports=true` 生成 Compose 编译报告，用于排查。

### 实测（2026-12-21，Pixel 9a，60 Hz，刚安装未预编译，新旧包交替各四轮）
旧包是界面改版后、性能调整前（`4f26534`）。「超时」是每 100 帧里错过期限的帧数，p95 单位毫秒。

| 场景 | 超时 | p95 |
|---|---|---|
| 打开邮件再返回，两封 | 9.5 → 4.6 | 43 → 33 |
| 上一封、下一封 | 8.7 → 5.9 | 32 → 28.5 |
| 底部标签切换 | 2.0 → 1.2 | 17 → 13 |
| 助手对话，打开并滚动 | 1.1 → 0.6 | 19.5 → 13 |
| 写信页，打开再返回 | 4.2 → 2.8 | 24.5 → 18.5 |
| 分类切换 | 4.5 → 4.4 | 27 → 22.5 |
| 收件箱滚动 | 1.1 → 1.3 | 15.5 → 15 |
| 邮箱页滚动 | 1.5 → 1.7 | 14.5 → 15 |
| 概览滚动 | 0.8 → 0.6 | 14 → 13.5 |

分类切换只有 p95 好一点，最后三行两边各轮的范围重叠，算没有变化。HTML 正文从创建 WebView 到第一次绘制：约 570 → 约 90 ms。打开一封邮件时占用的内存（PSS）：349 → 364 MB，各量一次，
首页留在内存里的代价。

## 状态与稳定性
- 不使用稳定性配置文件，不用 `ImmutableList`，不给含集合的模型加 `@Immutable/@Stable`。
  强跳过模式按实例比较即可；保证 ViewModel 只在数据真正变化时发出新实例。
- 高频变化（滚动位置、动画值）放到 lambda 里读（`Modifier.offset { }`、`graphicsLayer { }`）。
- 简单条件派生用 `computedStateOf`（Compose 1.13+），重计算才用 `derivedStateOf`。

- **边到达边显示的长内容（流式回答）按块复用实例**：每一版都是新对象时，整篇会重组。解析后与上一版逐块比较，没变的块沿用旧实例（ADR 0012 第 4 条）。
- 只有一小部分在高频变化的页面状态，页面级只读「去掉那部分」的派生值（`derivedStateOf { state.copy(messages = emptyList()) }`），变化的部分交给一个小组件自己读；否则顶栏、底栏跟着每次更新重组。
- 无限循环的动画只在看得见时运行（`Modifier.onVisibilityChanged`）：屏幕外的一个呼吸点也会让整页（连同玻璃取样）每帧重画。

## 打开页面
- 数据在转场途中到达时，一帧里只组合看得见的开头，其余晚一两帧（写信页：头部 → 正文与引用 → 工具条和弹层）；先出来的部分不能因为后面的到来而移动。
  转场的第一帧页面还在屏幕外，外壳和底部输入栏可以分在前两帧（助手对话的 `OneFrameLater`）。
  没打开过的对话框、底部弹层最后才组合。阶段用 `rememberSaveable` 记住：返回的页面要一次完整组合，否则滚动位置会被夹到较短的第一版。
- 已经到手的数据先在后台准备好（解析、排版要用的结构）再交给列表。空行进来再长高比晚一帧更糟：空行很矮，列表会把所有行都组合一遍，随后又全部重排。
- 换搜索词、排序、筛选、时间范围时，旧内容留到新内容到达（最多约 400 ms，之后才显示转圈），不要先清空再填回来；同时在状态里带上「眼前这份是哪个条件的」，
  行的显示方式和空列表文案按它来，滚动位置按它重置（`key(state.shown) { rememberLazyListState() }`）。
- 只显示前几行的长文本（折叠的引用）只把那几行交给 `Text`，并给定宽度（`fillMaxWidth`）；宽度由文本自己决定时，会先把全文按一行量一遍。

## 列表
- `LazyColumn` 的每个 item 必须给原始类型的 `key` 和 `contentType`。
- 不在 item 里读 `CompositionLocal`、不在 item 里收集 Flow、不在 item 里 `LaunchedEffect`。
- 行要的东西按值传：是否选中传 `Boolean`；导航数据（账户、计数、同步时间）每个事件都是新实例，只把行里用到的名字和颜色取成
  `data class` 再传。
- 行里不读「由父级状态算出来的 `derivedStateOf`」：派生值没变，但只要它的来源在同一次重组里变了，读它的作用域就被标记为失效，父级再调用到它时
  不会跳过（Compose 1.13 的 `addRecomposeScope`），结果每次翻页、选中一行，所有可见行都重组。传值，或用 `rememberUpdatedState`。
- 页面顶层不整个读列表状态：翻页、刷新只该重组列表，顶栏和工具栏用按值比较的那一小部分（`MailListScreen` 的 `ListPage`）。
- 行的位移动画只改放置位置。逐帧改宽度会让每行的全部文字逐帧重新排版；宽度只在动画的一端换一次。
- 所有行都有的图标共用一个 `Painter`：每个 `Icon(ImageVector)` 会各自栅格化一张位图。
- 换到一个没看过的列表时，手里已有的行先用上（只看未读：已加载的行里筛；「主要」：整个收件箱里筛），服务器的回答再合并进来。
  没有行时先问本机缓存，问过了还没有才画加载圈（`ThreadListState.lookedUp`）：几毫秒的等待不值得闪一下。
- 重组次数用 `Recompositions`（`feature/mail` 测试，读 Compose 编译器的 trace 标记）固定，见 `MailListRecompositionTest`。
- 日期格式化器等重对象 `remember` 或放在顶层。

## 页面外壳
- 大标题折叠时每帧只布局，不重组。`PageScaffold` 给内容的 `padding` 恒为**标题展开时**的高度，折叠靠内容容器整体上移并等量变高（`followTitle`）；
  标题与内容在同一次布局里读同一个 `ScrollBehavior.titleOffset()`。不要在组合里读 miuix `Scaffold` 传来的 `PaddingValues`：它每折叠 1 px 就变，
  整页跟着重组，内容还比标题晚一帧（`PageCollapseTest`）。
- 被盖住的页面保留组合、不绘制（`PageTransition`）：栈顶下面最多三层保持组合，完全盖住的那几层透明度为 0，不占全屏缓冲。
  miuix 默认只保留一层：从收件箱打开会话时首页就被丢弃，返回动画的最后一帧要把它从零组合（Pixel 9a 上 41 ms），之后每个预组合的标签页再来一帧 22–32 ms。
- 没有人在等的组合（首页垫在收件箱下面时、还没点过的标签页）放到 `QuietTime.await()` 之后：屏幕一秒没有被触摸才做，一次只做一件。不要用固定的 `delay`，它会落在滑动中间。
- 系统启动画面一直保留到会话和设置都读到、首屏组合完成。首屏需要的存储值放进 `DamailApplication.settings` 这样的 `StateFlow`，
  不要在界面里用「默认值先顶着」的写法：用户会先看到一帧默认主题，然后整棵树重组。

## 玻璃与背景录制
- 页面内容用 `rememberPageBackdrop()` 加 `Modifier.recordPage()` 录制，玻璃从它取样。Kyant 的玻璃只知道自己在屏幕上的位置，每次定位都重画并重新模糊；
  `GlassSource` 只在玻璃相对**所在页面**移动时才重画。转场、切标签时玻璃和页面一起动，画面不变，一次都不用重画（`GlassRedrawTest`）。
- 直接用 `rememberGlassBackdrop()` 加库自带的 `layerBackdrop` 仍然能用，但没有这层保护。
- `drawBackdrop(...)` 的 Modifier 要 `remember`：它的元素从不相等，控件每重组一次就重建一次模糊和折射效果。
- 真机验证看每帧重画了几层：抓 atrace（`gfx view`），数 RenderThread 上每个 `DrawFrames` 里的 `drawLayer`；每片玻璃占一到两层。

## 线程
- 主线程不做 I/O、JSON 解析、HTML 处理；仓库内部 `withContext(Dispatchers.IO/Default)`。
- Debug 构建开启 StrictMode（日志惩罚），新代码不得引入违规。

## 网络
- 一个 OkHttpClient（连接池复用）；SSE 用派生客户端。
- 列表默认每页 50 条；详情、附件按需加载。
- 图片（头像、内嵌图）走 Coil，带内存与磁盘缓存。

## WebView
- 邮件正文 WebView 不在列表里创建；只有展开的邮件才有，会话里离窗口底部超过两屏的等滚到附近再建（只推迟**下方**的，上方的高度不能再变）。
- 正文高度自适应，避免嵌套滚动冲突。
- **正文占多高由 `BodyHeight` 决定**：还没排版（WebView 高度 0）时沿用上次的高度，第一次打开留一屏，加载中只增不减；已知高度进 `rememberSaveable`。
  只改外面占的位置，不改 WebView 自己量出的高度（ADR 0019）。
- **页面移动时不创建 WebView**：创建占主线程 6–11 ms，头两帧占 RenderThread 14–19 ms（Pixel 9a）。阅读页等转场或翻页动画只差 5% 时才建（`Arriving` 的 `arrived`），
  正文的预处理照常提前做。判断转场用 `LocalNavTransitionScope.relativeDepth`，只在 lambda 里读。
- 移除 WebView 时 RenderThread 要 11–28 ms 释放（发生在离开窗口时，不是 `destroy()` 时，推迟 `destroy()` 没有用）；返回时它已经在转场结束之后。
- trace 里的段名：`MailBody.prepare`、`MailWebView.create`、`MailWebView.load`。

## 高度变化
- 内容到达、展开、折叠引起的高度变化用高度动画（`animateContentSize`、`AnimatedVisibility` 的 `expandVertically`），一处变化只由一个容器做动画；
  里面有 WebView 时不能加淡入淡出。
