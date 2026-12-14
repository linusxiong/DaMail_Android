# XXXX 阅读页：整页滚动、WebView 高度与宽邮件

- 状态：Accepted（补充 [0017](0017-reader-rendering.md) 的「页面结构」与「WebView」）
- 日期：2026-12-14

## 背景
用户在真机上反馈「邮件页面下滑不了」：从正文划，只有 WebView 里的内容动几个像素；从头部（AI 摘要卡片）划，页面完全不动。
在模拟器上用长 HTML 简报（宽表格加图片，约 38 000 px 高）和纯文本长邮件复现，**两个原因叠加**：

1. **页面容器吞掉了上滑（主因）。** `PageScaffold` 总是给内容区挂 `nestedScroll(scrollBehavior.nestedScrollConnection)`，
   但 `largeTitle = false` 时 `SmallTopAppBar` 没有拿到这个 behavior，`TopAppBarState.heightOffsetLimit` 保持默认的 `-Float.MAX_VALUE`。
   miuix 的 `onPreScroll` 把每次上滑都当作「折叠标题栏」整个消费掉，`verticalScroll` 拿到 0。**连纯文本邮件（没有 WebView）也不能向下滚**，
   所有 `largeTitle = false` 的可滚动页面都受影响。修复在 `core:ui`（只在 `largeTitle` 时挂连接，由负责 PageScaffold 的变更带测试合入），不在阅读页。
2. **WebView 的高度不跟随文档。** 实测日志：Chromium 在无界父级里按首次排版量出 38 335 px，之后文档涨到 88 806 px（宽表格触发缩放重算），
   它没有再要求重新测量，视图比内容矮了几十到几万像素，于是有了自己的竖向滚动范围，第一段拖动被 WebView 自己消费（`scrollY` 22 → 71 px）。

## 决策
**滚动模型不变**：一个 `verticalScroll` 的 `Column`，每封展开的邮件一个与文档等高的 WebView，整页一起滚，没有内层滚动。选这个而不是别的方案的理由见「放弃的方案」。

**`ContentWebView`**（`html/ContentWebView.kt`、`ContentHeight.kt`）
- 量高度仍交给 Chromium（wrap-content），**不改写** `onMeasure` 的结果，只做上限保护（120 000 px）。实测：给视图任何与 Chromium 不同的高度（哪怕差 1 px），
  它就离开 wrap-content 模式、按新高度重新排版、文档变高，循环涨到上限。
- 每次 `onDraw`（内容变化后 Chromium 一定会重绘）比较 `contentHeight * scale` 与已量高度，差超过 8 px（`contentHeight` 是整数 CSS 像素，3.5 倍下会差 4 px）
  才 `requestLayout()`；同一个文档高度只请求一次，不会量-画-量死循环。`onScaleChanged`（捏合缩放）里也请求一次。图片解码完成、缩放都走这条路。
- 竖向手势：视图与文档等高，没有竖向滚动范围，拖动整体交给父级的嵌套滚动，**从正文第一下就滚整页**（模拟器上 1000 px 的拖动，页面移动约 910 px，扣掉触摸斜率）。
  链接点击、长按选择文字不受影响（WebView 仍然收到点击与长按）。
- 一页多封展开：每封独立的 `ContentWebView`，互不影响；极长邮件靠 Chromium 只栅格化可见瓦片，内存与高度基本无关（38 335 px 的邮件正常滚动与渲染）。

**宽邮件折叠到屏宽**：视口 `<meta>` 由 `width=device-width, initial-scale=1` 改为 `width=device-width`，配合 `useWideViewPort` + `loadWithOverviewMode`，
内容比屏幕宽时整体缩小到刚好放进屏宽，**保留捏合与双击缩放**。原因：写死 `initial-scale=1` 时宽表格被裁掉右半边，并且 Chromium 为这类文档报告的内容高度不稳定
（上面的「38 335 → 88 806」就是这个组合），改后同一封邮件稳定在 16 549 px。代价：只要有一个宽元素，整封邮件都按它缩放，字会变小（需要捏合放大），这与大多数邮件客户端的「适应屏幕」一致。

**其他**
- 超高的 WebView 在第一帧会把自己的背景画到自己的边界之外，盖住上方的标题与邮件头（长会话、长简报都复现，划动一下才恢复）：`AndroidView` 加 `clipToBounds()` 后，同样的邮件、同样的时机（打开后 3 秒和 8 秒）都正常。
- 动作菜单显式 `collapseOnSelection = true`（miuix 默认多分组不收起）。
- 回归测试：`ContentWebViewTest`（Robolectric，高度偏差触发重新测量、舍入误差不触发、同一高度只请求一次、上限）、`ThreadScreenSmokeTest` 照旧。
  WebView 的真实排版只能在设备上验证，验证方法写在错题本：种子里放长邮件，从正文与头部各划一次。

## 放弃的方案
- **视口大小的 WebView + `scrollTo` 与父滚动同步**（只渲染可见一屏，彻底避开超高视图）：每一帧都要把 Compose 的滚动值同步给 WebView，并拦截它自己的竖向拖动；
  文字选择手柄、捏合缩放、链接点击在「浮动的视口」上都要重做；多封展开时多个浮动视图互相盖住。复杂度与风险远大于收益，在没有观察到超高视图渲染故障（38 335 px 正常）的前提下不值得。
- **让 WebView 保持内层滚动，靠 `NestedScrollingChild` 把剩余量交给父级**：违反「没有嵌套滚动」，滚动手感是两段（先内后外）。
- **用脚本量高度**（`document.scrollHeight`）：违反「不开 JS」的安全规格。
- **`LazyColumn` 回收 WebView**：状态丢失、滚动跳动（见 0017）。
- **改写 `onMeasure` 的结果为 `computeVerticalScrollRange()` 或 `contentHeight * scale`**：上面的循环涨高，已实测。

## 影响
- `PageScaffold` 的修复必须与本 ADR 一起合入，否则 `largeTitle = false` 的页面仍不能上滑。
- 宽邮件默认缩小显示；设置里没有「原始大小」开关（需要时再加）。
- 内容高度超过 120 000 px（约 34 000 dp）的邮件，超出部分留在 WebView 内部滚动（嵌套滚动会把余量交给页面）；实际邮件不会到这个量级。
- 捏合缩放后的高度跟随依赖 `onScaleChanged` 与 `onDraw` 检查，模拟器无法注入多点触控，**未在设备上亲手验证**。
