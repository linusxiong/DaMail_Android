# 界面规范

## 原则
1. **简洁，不写解释性文字。** 页面上只有标签、数据和操作；不加说明段落、提示语、引导文案。
   空状态只用一个短语（「暂无邮件」），错误用一句话加「重试」。
2. 全部使用 miuix 组件（`top.yukonga.miuix.kmp.basic.*`、`.preference.*`、`.overlay.*`/`.window.*`），
   不混用 Material 组件。参考 miuix 源码中 `example/` 的用法（v0.9.4）。
3. 视觉层级靠 miuix 的卡片分组（`Card` + `SmallTitle`）和列表，不自造装饰。

## 页面结构
- 推入页面用 `PageScaffold(title, onBack = rememberPop())`；标签页根用 `onBack = null` 并传 `bottomInset`。
- 默认大标题随滚动折叠；表单、对话类页面用 `largeTitle = false`。大标题要短，一行放得下（概览的大标题只是问候语，用户名和日期放副标题）。
- 对话页（助手）的顶栏：标题 = 会话标题，副标题 = 当前模型与强度，右侧依次是模型菜单、更多菜单（重命名、删除）。
- 列表把 `PageScaffold` 给的 padding 传给 `LazyColumn(contentPadding = …)`，不要用 `Modifier.padding` 包住列表（edge-to-edge 规则）。
- 有输入框的页面：`Modifier.consumeWindowInsets(padding).imePadding()` 放在 `verticalScroll` 之前。
- 对话框和底部弹层用 miuix 的 `OverlayDialog`/`WindowDialog`、`OverlayBottomSheet`、`OverlayListPopup`。
- 所有滚动内容的 padding 来自 `PageScaffold` 给的 `PaddingValues`，放进滚动容器自己的 `contentPadding`（或 `verticalScroll` 内部），
  这样内容能滚到半透明的顶栏、底栏后面。例外：搜索页的输入框与条件条是固定在列表上方的头部，不随列表滚动。
- 栏上和行上的操作用图标按钮（`IconButton` + `contentDescription`）：排序、更多、退订。文字按钮只用在对话框、空状态的主操作和需要词义区分的行内操作（发件箱的审阅/拒绝/撤销）。

## 文案
- 所有文字放 `strings.xml`，英文在 `values/`，简体中文在 `values-zh-rCN/`，两份必须同步。
- 资源名前缀为模块名：`mail_`、`reader_`、`compose_`、`outbox_`、`home_`、`people_`、`assistant_`、`settings_`；
  通用词放 `core:ui` 的 `common_`。
- 服务端返回的错误文本已按 `x-damail-locale` 本地化，直接显示。

## 图标
- 只用 `DamailIcons`（Material Symbols Outlined）。缺图标时运行 `tools/icons/fetch.sh <name>` 并加 getter。
- 图标按钮必须有 `contentDescription`。

## 阅读页（feature:reader）
- 主题 17 sp 半粗，最多 3 行（点按展开），邮件数在主题下方，不挤占主题的宽度。发件人名独占一行（只给小状态图标让位），日期在收件人行的行尾，折叠时在名字行尾。
- 快捷操作一律是**图标按钮**（翻译、跟进提醒、退订、重新分析、重新翻译、显示图片、忽略/恢复「需回复」），带 `contentDescription`，不用文字按钮；
  状态用颜色表达：翻译显示中用主色，提醒已设置显示日期、到期用错误色。含义不明确的（「显示全部」）保留文字，字号 13 sp。
- 回复/转发按钮 40 dp 高、14 sp。整页是一个滚动容器，邮件 WebView 与文档等高，不出现内层滚动（ADR 0019）。
- 自选日期时间用底部弹层里的三个滚轮（日期、时、分），右上角一个对勾；miuix 没有日期选择器，不引入平台对话框。

## 颜色与状态
- 颜色只取 `MiuixTheme.colorScheme`；分类、标签颜色用服务端给的色值。
- 未读：标题加粗 + 主色圆点；风险：`error` 色图标；星标：黄色星。
- 加载优先显示缓存；首次无缓存时显示 `LoadingState`。

## 邮件列表行
手机宽度约 347dp，一屏要能看到尽量多的邮件，且不丢信息：
- 第一行：发件人（15sp，未读加粗并带主色圆点；多人会话列出参与者）、会话邮件数、风险/附件/星标小图标（14dp）、时间（12sp）；
- 第二行：主题（14sp，未读半粗）；第三行：摘要（13sp，灰）或「等待回复」信息（12sp）；
- 第四行（有内容才出现）：标签、分类、需回复，**限一行**，放不下的丢弃，邮箱（彩色圆点 + 名称，最多 120dp）固定在行尾；标签 10sp；
- 竖向 padding 8dp，行间不再加间距；头像 40dp，点击区域 48dp；分隔线从文字起点（60dp）开始。

## 无障碍
- 点击区域不小于 48dp；装饰图片 `contentDescription = null`。
- 支持系统字体缩放，不写死文字区域高度。
