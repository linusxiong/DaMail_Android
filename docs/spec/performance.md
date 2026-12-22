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
- 邮件正文 WebView 不在列表里创建；同一时刻只存在当前展开邮件的 WebView。
- 正文高度自适应，避免嵌套滚动冲突。
