# 性能规则

先读 android/skills 的 `jetpack-compose-performance`。以下是本项目的具体要求。

## 构建
- Release 开启 R8 全量优化与资源压缩；性能只在 `perf` 构建上测量：和 release 相同，但用调试签名、包名是 `app.damail.android.debug.perf`、
  允许分析（`profileable`），可以和其他版本同时安装。`tools/gradlew-locked :app:assemblePerf`。
- 帧时间用 `tools/perf/frames.py`（按脚本滑动、点按，读 `dumpsys gfxinfo`，给出各百分位和错过期限的帧数）。改前改后各量一次，数字写进提交说明；
  需要看卡在哪里时用 `perfetto` 抓取（`sched gfx view` 加 `--app`）。
- 预编译的效果要单独量：安装后代码只解释执行加 JIT。`adb shell cmd package compile -m speed-profile -f <包名>` 模拟系统空闲时按配置文件的编译，
  `cmd package compile --reset <包名>` 回到刚安装的状态。改前改后用同一种状态比较。Baseline Profile 的生成见 [release.md](release.md)。
- `-PcomposeReports=true` 生成 Compose 编译报告，用于排查。

## 状态与稳定性
- 不使用稳定性配置文件，不用 `ImmutableList`，不给含集合的模型加 `@Immutable/@Stable`。
  强跳过模式按实例比较即可；保证 ViewModel 只在数据真正变化时发出新实例。
- 高频变化（滚动位置、动画值）放到 lambda 里读（`Modifier.offset { }`、`graphicsLayer { }`）。
- 简单条件派生用 `computedStateOf`（Compose 1.13+），重计算才用 `derivedStateOf`。

## 列表
- `LazyColumn` 的每个 item 必须给原始类型的 `key` 和 `contentType`。
- 不在 item 里读 `CompositionLocal`、不在 item 里收集 Flow、不在 item 里 `LaunchedEffect`。
- 多选状态用 `Set` 放在一个 `State` 里，item 通过 `() -> Boolean` 读取。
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
- 邮件正文 WebView 不在列表里创建；同一时刻只存在当前展开邮件的 WebView。
- 正文高度自适应，避免嵌套滚动冲突。
