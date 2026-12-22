# 性能规则

先读 android/skills 的 `jetpack-compose-performance`。以下是本项目的具体要求。

## 构建
- Release 开启 R8 全量优化与资源压缩；性能只在 `perf` 构建上测量：和 release 相同，但用调试签名、包名是 `app.damail.android.debug.perf`、
  允许分析（`profileable`），可以和其他版本同时安装。`tools/gradlew-locked :app:assemblePerf`。
- 帧时间用 `tools/perf/frames.py`（按脚本滑动、点按，读 `dumpsys gfxinfo`，给出各百分位和错过期限的帧数）。改前改后各量一次，数字写进提交说明；
  需要看卡在哪里时用 `perfetto` 抓取（`sched gfx view` 加 `--app`）。
- 计划：为冷启动和收件箱滚动生成 Baseline Profile（需要设备/模拟器，见 [release.md](release.md)）。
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
- **页面移动时不创建 WebView**：创建占主线程 6–11 ms，头两帧占 RenderThread 14–19 ms（Pixel 9a）。阅读页等转场或翻页动画只差 1% 时才建（`Arriving` 的 `arrived`），
  正文的预处理照常提前做。判断转场用 `LocalNavTransitionScope.relativeDepth`，只在 lambda 里读。
- 移除 WebView 时 RenderThread 要 11–28 ms 释放（发生在离开窗口时，不是 `destroy()` 时，推迟 `destroy()` 没有用）；返回时它已经在转场结束之后。
- trace 里的段名：`MailBody.prepare`、`MailWebView.create`、`MailWebView.load`。

## 高度变化
- 内容到达、展开、折叠引起的高度变化用高度动画（`animateContentSize`、`AnimatedVisibility` 的 `expandVertically`），一处变化只由一个容器做动画；
  里面有 WebView 时不能加淡入淡出。
