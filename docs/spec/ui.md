# 界面规范

## 原则
1. **简洁，不写解释性文字。** 页面上只有标签、数据和操作；不加说明段落、提示语、引导文案。
   空状态只用一个短语（「暂无邮件」），错误用一句话加「重试」。
2. 全部使用 miuix 组件（`top.yukonga.miuix.kmp.basic.*`、`.preference.*`、`.overlay.*`/`.window.*`），
   不混用 Material 组件。参考 miuix 源码中 `example/` 的用法（v0.9.4）。
3. 视觉层级靠 miuix 的卡片分组（`Card` + `SmallTitle`）和列表，不自造装饰。

## 页面结构
- 推入页面用 `PageScaffold(title, onBack = rememberPop())`；标签页根用 `onBack = null` 并传 `bottomInset`；标签页根需要自己的左上角按钮时传 `navigationIcon`（邮件页的菜单按钮），推入页永远是返回键。
- 默认大标题随滚动折叠；表单、对话类页面用 `largeTitle = false`。大标题要短，一行放得下（概览的大标题只是问候语，副标题只放日期：miuix 副标题不会省略号截断，用户名常是完整邮箱地址，放进去会折行）。
- miuix `Card` 默认没有内边距（`insideMargin` 为 0）：卡片里直接放文字时必须给 `insideMargin`，否则就是一条贴边的窄条（助手会话列表踩过）。
- 对话页（助手）的顶栏：标题 = 会话标题，副标题 = 当前模型与强度，右侧依次是模型菜单、更多菜单（重命名、删除）。
- 列表把 `PageScaffold` 给的 padding 传给 `LazyColumn(contentPadding = …)`，不要用 `Modifier.padding` 包住列表（edge-to-edge 规则）。
  这也是让内容在模糊顶栏下方滚动的前提：内容铺满整页，顶栏和底部标签栏只是盖在上面。
- `PageScaffold` 只在大标题（`largeTitle = true`）时给容器装 `nestedScroll`：小标题页没有可折叠的栏，装了连接会吞掉所有上滑。
- 标签页根传 `bottomInset` = 底部标签栏占用的空间（栏高 + 间距 + 导航栏 inset，已含导航栏，不要再加一次）；
  列表末项和邮件列表的 FAB 都以它为准，不被栏挡住。
- 有输入框的页面：`Modifier.consumeWindowInsets(padding).imePadding()` 放在 `verticalScroll` 之前。
- 对话框和底部弹层用 miuix 的 `OverlayDialog`/`WindowDialog`、`OverlayListPopup`；**底部弹层一律用 `core:ui` 的 `AppBottomSheet`**，不直接用 `OverlayBottomSheet`。
  miuix 的底部弹层底部内边距为 0、只避开键盘，最后一行会落在手势条或导航按钮下面；`AppBottomSheet` 在内容后面补上导航栏（与标题栏）高度和 8 dp 间距，
  键盘弹出时不重复计算（与 miuix 自带示例的做法相同）。对话框不受影响：miuix 的对话框自己处理导航栏。
- **邮件页的抽屉**（`NavDrawer` + `MailDrawer`，[0023](../adr/0023-drawer-navigation.md)）：miuix 没有抽屉，自己用 `MiuixPopupUtils.DialogLayout` 渲染到根 Scaffold 宿主，
  盖住顶栏、悬浮标签栏和按钮。宽度 80%（最大 360dp），终端侧圆角，面板色 `surfaceContainer`（浅色白、深色深灰；`surface` 在浅色是页面灰、深色是纯黑，分不出层次）。
  顶部是应用名，然后一个 `LazyColumn`（key + contentType）：视图、分类、标签（色点）、邮箱（色点，可展开文件夹），分组之间一条细线加小号灰色标题。
  行 = 图标/色点 + 名称 + 右对齐计数（未读加粗）；当前列表是终端侧圆角的整行高亮（主色 14% 底色 + 主色文字）。点行即应用并关闭；
  点遮罩、系统返回（预测式，面板跟手）、向起始侧拖动、选中行都会关闭。列表滚到状态栏和手势条下面时用面板色渐隐盖住，不让文字与时钟、手势条叠在一起。
- 所有滚动内容的 padding 来自 `PageScaffold` 给的 `PaddingValues`，放进滚动容器自己的 `contentPadding`（或 `verticalScroll` 内部），
  这样内容能滚到半透明的顶栏、底栏后面。例外：搜索页的输入框与条件条是固定在列表上方的头部，不随列表滚动。
- 栏上和行上的操作用图标按钮（`IconButton` + `contentDescription`）：排序、更多、退订。文字按钮只用在对话框、空状态的主操作和需要词义区分的行内操作（发件箱的审阅/拒绝/撤销）。

## 主题
- 默认是 miuix 原生配色（浅色：灰底白卡、miuix 蓝；深色：黑底深灰卡），跟随系统；与 KernelSU 管理器一致。
- 外观设置（`AppSettings`）：颜色模式（跟随系统/浅色/深色）、莫奈取色（默认关）、主题色（预设种子色，0 = 壁纸取色，仅莫奈开启时可选）、
  纯黑背景（深色下页面背景为黑，仅莫奈开启时可见）、模糊（默认开）。设置页只有开关和色块，不写说明。
- 状态栏/导航栏图标对比度跟随**生效的**主题（而不是系统）：`DamailTheme` 里设置 `isAppearanceLightStatusBars`。
- `DamailTheme(dynamicColor = false) { … }`、`DamailTheme(themeMode = …, dynamicColor = …)` 保持可用；`blur` 参数默认 `false`，
  所以测试和预览不画任何特效，`MainActivity` 才传入存储的设置。

## 模糊与液态玻璃
- 依赖 Kyant 的 `io.github.kyant0:backdrop`（Apache-2.0，ADR 见 [adr](../adr/README.md) 的「主题与液态玻璃」）。我们停在 miuix 0.9.4，不用 0.9.5 的移植版。
- **顶栏**：渐变（KernelSU 的 `progressiveBlur` 顶栏的样子）。栏本身透明，背后是 `GradientBar`：模糊开启时，`PageScaffold` 把内容录进一个
  `layerBackdrop`，栏后面铺「模糊图 × 纵向 alpha 蒙版 + 页面色渐变」，状态栏与标题处模糊、着色最强，向下逐渐透出内容，栏的下沿完全透明、没有边。
  内容一页没滚动时栏后面只有页面色，所以展开的大标题是干净的。用 `Modifier.padding` 包住的内容只会看到页面色。
  模糊关闭时只有页面色渐变（标题行几乎不透明，下沿为 0），不是一整条实色栏。
  含 WebView 的页面（阅读页、网关登录页）**必须**传 `PageScaffold(blurBar = false)`：栏背后只有页面色渐变，不录制内容；
  WebView 被画进离屏图层会原生崩溃（ADR 0020）。
- **标签页切换**：`MainScreen` 是一个 `HorizontalPager`，**只能点底栏切换，不能滑动**（邮件列表的行用横滑），切换用 miuix 的 `springAnimateToPage`，
  四个标签始终存活（状态、滚动位置保留）。`Navigator.tab` 是唯一事实来源：pager 跟随它，底栏直接读它，所以点按的瞬间就是选中态，
  不等动画结束；深链接、通知调用 `selectTab` 同样有滑动动画。
- **底部标签栏**：悬浮胶囊（iOS 26 / Kyant `LiquidBottomTabs` 风格），在导航栏 inset 之上，两侧留边，最大宽度 420dp。图标 + 标签，
  指示器可点按、可拖动，按下时放大并折射。`MainScreen` 对整个 pager 录一份交给标签栏（两页滑动错开时也对），每个页面另录自己的内容给自己的顶栏；栏从不进自己采样的录制。
- **悬浮回复条（阅读页）**：「回复 / 全部回复（收件人多于一个才有）/ 转发」悬浮在阅读页底部，导航栏 inset 之上，作用于焦点邮件、否则最新展开的一封、否则最新一封；
  每封邮件的「⋯」菜单里也有这三项。它是 `GlassActionBar`：与标签栏同一套胶囊、阴影、高光和按压动画，但**不取样背后的内容**（这一页有 WebView，不能录制）。
  内容底部留 `GlassActionBarDefaults.Occupied`，最后几行不被盖住。
- 降级：API 33+ 为 模糊 + 饱和 + 透镜折射；API 31–32 没有 RuntimeShader，库自己跳过透镜，只剩模糊与着色；
  设置里关闭模糊则是不透明的扁平胶囊，指示器仍可拖动。
- 性能：动画值只在 draw/layout lambda 里读，不触发重组（pager 的偏移量、栏高、按压进度都只在 draw/layout 里读）；
  录制只发生在 pager（一份）、各页内容（每页一份，只给自己的顶栏）和标签栏自身（小块）。

## 文案
- 所有文字放 `strings.xml`，英文在 `values/`，简体中文在 `values-zh-rCN/`，两份必须同步。
- 资源名前缀为模块名：`mail_`、`reader_`、`compose_`、`outbox_`、`home_`、`people_`、`assistant_`、`settings_`；
  通用词放 `core:ui` 的 `common_`。
- 服务端返回的错误文本已按 `x-damail-locale` 本地化，直接显示。

## 图标
- 只用 `DamailIcons`（Material Symbols Outlined）。缺图标时运行 `tools/icons/fetch.sh <name>` 并加 getter。
- 图标按钮必须有 `contentDescription`。

## 诊断报告（feature:settings，ADR 0024）
- 入口：设置 → 关于 → 「诊断报告」（图标 `BugReport`）。页面只有控件和数据，没有说明文字：
  第一张卡是发送选项（`OverlayDropdownPreference`：每次询问/总是发送/从不发送）；第二张卡是报告列表，行 = 异常类型（标题）+「时间 · 种类（崩溃/原生崩溃/无响应）· 已发送」（摘要），新的在前；
  第三张卡是「清除全部」（`error` 色，点后确认对话框）；没有报告时只显示一句「暂无报告」。
- 单条报告页（`largeTitle = false`，标题是异常类型）：动作卡（发送、分享、复制、在 GitHub 反馈、删除；删除为 `error` 色）+ 全文（等宽 11 sp）。
  发送行在上传中显示转圈、已发送显示「已发送」。列表项只在报告加载后才组合（含末尾间距项），否则 `LazyColumn` 会把滚动位置锚在先存在的末尾项上，页面一打开就在最底下。
- **下次启动的对话框**（`CrashReportPrompt`，放在 `MainScreen`，进入应用 1 秒后且已恢复前台才弹）：`OverlayDialog`，标题「DaMail 上次意外退出」，
  折叠的「查看报告」（展开后是等宽灰字、最高 240 dp、可滚动的完整脱敏文本），「记住我的选择」复选框，按钮「不发送」「发送」（主色）。没有说明文字。
- debug 包在诊断页底部多一张「Crash now (debug)」卡片（英文，不翻译；release 包没有）。

## 应用更新（feature:settings，ADR 0027）
- 关于页版本号下面第一张卡片，只在本构建能自更新时出现（发版密钥签名的包；调试版、官方 F-Droid 构建没有）。一行状态兼操作，下面是「自动检查更新」开关：
  - 未检查：「检查应用更新」；检查过且没有新版本：同一标题，摘要「已是最新版本，上次检查 …」；检查中：右侧转圈。
  - 有新版本：主色标题「更新到 1.2.0」，摘要是该版本的简短更新说明（按界面语言，来自 fastlane changelog）；点击下载并安装。
  - 下载中：「正在下载 1.2.0」，右侧百分比；交给系统后：「正在安装 1.2.0」加转圈（再点一次重新交给系统）。
  - 失败：`error` 色的「检查更新失败 / 下载失败 / 安装包校验失败 / 安装失败」，摘要是版本号，点击重试那一步。
- 设置页「关于 DaMail」一行：有新版本时摘要「新版本 1.2.0」。
- 自动检查发现新版本时的对话框（`UpdatePrompt`，在 `MainScreen`，崩溃报告提示在时先不弹）：`OverlayDialog`，标题「新版本 1.2.0」，正文是更新说明（最高 240 dp，可滚动），
  按钮「以后再说」「更新」（主色）。点「更新」开始下载并打开关于页；「以后再说」或点外面关闭后，这个版本不再弹。
- 安装确认、「安装未知应用」授权都是系统界面，应用里不写任何说明。

## 搜索页（feature:mail）
- 输入框：左侧放大镜（24 dp，起始 14 dp、右侧留 10 dp 与文字隔开），右侧是清除（×）与 AI 搜索（星花）两个 `IconButton`。miuix 的 `TextField` 带前置图标时不给文字框加起始内边距，间距要自己在图标上加；
  星花矢量占满 24 dp 视口（墨迹 22 dp），放大镜墨迹只有 18 dp，所以星花图标画 20 dp，两者看上去一样大；清除图标保持 24 dp。
- 快捷筛选与最近搜索都是一排 `FlowRow` 的小气泡（`SuggestionChip`：圆角 16 dp、`surfaceContainer` 底、14 sp、水平 12 dp 垂直 7 dp、间距 8 dp、单行省略、最宽 220 dp）。
  最近搜索：点按 = 执行该搜索，长按 = 删除这一条（有触感反馈，无障碍标签「从记录中删除」），气泡上没有 ×；标题行右侧一个 `DeleteSweep` 图标按钮（48 dp 点击区，图标墨迹落在 16 dp 页边距上）清空全部。

## 通知页的推送行（feature:settings，ADR 0026）
- 设置 → 通知：开关卡片之后一张只有一行的卡片「UnifiedPush」（`ArrowPreference`），**只在服务端支持 Web Push 且开关开着时出现**。值（摘要）是已注册分发器的应用名，没有注册时是「未启用」；没有说明文字。
- 点击：没装分发器 → 有 Google Play 服务打开 gCompat-UP 的安装页（IzzyOnDroid），否则打开商店里的 ntfy；装了一个或多个 → 连接库的 link 流程（打开分发器的 link 页面，多个时由系统选择器选），一个也不能只保存：刚装好、没打开过的分发器处于「已停止」状态，会丢掉注册广播，装好后要点一次这一行。从商店或选择器回到页面时自动重新检查（`ON_RESUME`）。
- 服务端事件通知（`test`、`rule.matched` 等）走单独的通知渠道「服务器事件」，用户可以在系统设置里单独关闭；每个事件一条通知（id 来自事件内容的哈希），后一条不会替换前一条。

## 阅读页（feature:reader）
- 主题 17 sp 半粗，最多 3 行（点按展开），邮件数在主题下方，不挤占主题的宽度。发件人名独占一行（只给小状态图标让位），日期在收件人行的行尾，折叠时在名字行尾。
- 快捷操作一律是**图标按钮**（翻译、跟进提醒、退订、重新分析、重新翻译、显示图片、忽略/恢复「需回复」），带 `contentDescription`，不用文字按钮；
  状态用颜色表达：翻译显示中用主色，提醒已设置显示日期、到期用错误色。含义不明确的（「显示全部」）保留文字，字号 13 sp。
- 回复/转发按钮 40 dp 高、14 sp。整页是一个滚动容器，邮件 WebView 与文档等高，不出现内层滚动（ADR 0019）。
- 自选日期时间用底部弹层里的三个滚轮（日期、时、分），右上角一个对勾；miuix 没有日期选择器，不引入平台对话框。

## 颜色与状态
- 颜色只取 `MiuixTheme.colorScheme`；分类、标签颜色用服务端给的色值。
- **状态用颜色表达，正常不是灰色**：正常/成功用 `StatusColors.success`（绿），需要留意用 `StatusColors.warning`（橙），异常用 `error`（红），进行中用 `primary`，
  停用/未知才是灰。miuix 没有成功色，所以放在 `core:ui`。邮箱状态点的规则见 ADR 0013。
- 未读：标题加粗 + 主色圆点；风险：`error` 色图标；星标：黄色星。
- 加载优先显示缓存；首次无缓存时显示 `LoadingState`。

## 输入栏（助手）
- 输入框右侧的发送/停止按钮所在的槽高 = 单行输入框的高度（2 × `TextFieldDefaults.InsideMargin` + 固定行高 22 sp），与输入框共用下边缘：
  单行时按钮正好在输入框中央，多行时与最后一行对齐。不要用 `Alignment.Bottom` 配一个比输入框矮的按钮（会偏下），
  也不要用 `CenterVertically`（多行时按钮悬在中间）。按钮点击区 48 dp。
- 上下文芯片、附件芯片在输入框上方单独一行，不参与这个对齐。

## 助手回答里的 Markdown
- 表格：单元格折行显示全文，不省略；列宽按内容分配，放不下才横向滚动；含 `[#id]` 的行整行可点并带按下态（ADR 0012）。
- 所有链接和引用都走同一个 `UriHandler`：`damail-mail://<id>` 打开会话，http(s) 开自定义标签页，其他忽略。

## 邮件列表行
手机宽度约 347dp，一屏要能看到尽量多的邮件，且不丢信息：
- 第一行：发件人（15sp，未读加粗并带主色圆点；多人会话列出参与者）、会话邮件数、风险/附件/星标小图标（14dp）、时间（12sp）；
- 第二行：主题（14sp，未读半粗）；第三行：摘要（13sp，灰）或「等待回复」信息（12sp）；
- 第四行（有内容才出现）：标签、分类、需回复，**限一行**，放不下的丢弃，邮箱（彩色圆点 + 名称，最多 120dp）固定在行尾；标签 10sp；
- 竖向 padding 8dp，行间不再加间距；头像 40dp，点击区域 48dp；分隔线从文字起点（60dp）开始。

## 无障碍
- 点击区域不小于 48dp；装饰图片 `contentDescription = null`。
- 支持系统字体缩放，不写死文字区域高度。

- **点当前标签回到顶部**：底栏上再点一次已选中的标签（手指几乎不动，玻璃底栏的拖动手势里区分），该标签页的列表滚回顶部、折叠的大标题重新展开（`Navigator.tapTab` → `LocalTabReselect`）。推入的页面不响应。
