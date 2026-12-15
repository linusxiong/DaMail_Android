# XXXX 邮件标签页：Gmail 式左侧导航抽屉取代筛选弹层

- 状态：Accepted
- 日期：2026-12-14
- 编号是临时的（`XXXX`），合并时按顺序重排并改掉所有引用（错题本：并行代理撞号）。

## 背景
邮件标签页右上角的筛选图标打开一个底部弹层（`ViewPicker`）：四组卡片（视图、分类、标签、每个邮箱一张卡），
全部叠在一个弹层里。条目一多（二十几个标签、几个邮箱）就是一长串卡片，选中的行只有文字变色，计数挤在行尾，用户反馈「太丑、不好用」。
用户选定的方向：和 Gmail 一样的左侧导航抽屉。

## 决策
- **入口**：标签页根的顶栏左上角是菜单按钮（`PageScaffold(navigationIcon = …)`，`contentDescription` 为「菜单」），顶栏右侧去掉筛选图标，
  只留搜索和更多。推入的邮箱页（`Route.Mailbox`）仍是返回键；多选模式照旧是关闭键。「只看未读」留在更多菜单里。
- **抽屉自己实现**（`NavDrawer`）：miuix 0.9.4 没有抽屉。仿 `OverlayBottomSheet`，用 `MiuixPopupUtils.DialogLayout` 把内容交给根 Scaffold 的宿主，
  所以盖住顶栏、悬浮标签栏和 FAB，且不依赖 `MainScreen`、`PageScaffold` 的内部（标签页改成 `HorizontalPager` 也不受影响）。
  - 动画：一个 `Animatable`（0 关、1 开），开用 `folmeSpring(0.95, 0.36)`，关用 `folmeSpring(1, 0.3)`；面板偏移和遮罩透明度只在绘制阶段读取，不触发重组。
    关闭动画结束后才把宿主内容摘掉。
  - 手势：整屏一个水平 `draggable`，手指按住时手指决定位置，松手后动画接手；速度超过 700dp/s 或拖过一半就关，否则弹回。
    点遮罩关闭；面板自己吃掉点击。返回键用 miuix-nav 的 `PredictiveBackHandler`（写在宿主内容里，`enabled = show`），预测式返回时面板跟手。
  - 尺寸与颜色：宽度 80%、最大 360dp，终端侧圆角 24dp，面板色 `surfaceContainer`（浅色白、深色深灰；`surface` 在深色是纯黑，与页面分不出）。
    内容铺满整个面板（在状态栏、手势条下面），用 `contentPadding` 承接 inset；列表从两条栏下面滚过时用面板色渐变盖住（只画不拦截）。
  - 不做边缘滑动打开：标签页即将用 `HorizontalPager` 切换，起始边缘还有系统返回手势。
- **内容**（`MailDrawer`、`DrawerModel`）：一个 `LazyColumn`（key + contentType）。顶部应用名；视图（收件箱、星标、重要、需回复、等回复、未读、已发送、
  有对应文件夹时的全部邮件和垃圾邮件、风险）；分类（不含重要、垃圾）；只列「侧栏显示」的标签（色点）；邮箱（色点，失败的邮箱是错误色，可展开文件夹）。
  行 = 图标或色点 + 名称（一行，省略号）+ 右对齐计数；计数规则沿用旧选择器（`viewCount`、`unreadOrTotal`：有未读显示未读并加粗，否则显示总数）。
  当前列表是终端侧圆角的整行高亮。点行即应用并关闭；选中行不在首屏时，抽屉打开就滚到它附近。
- **数据与逻辑分开**：`drawerEntries(nav, current, lang, resources, expanded)` 是纯函数，输出一份只含普通数据的行列表（`DrawerEntry`），
  相等的行重组时被跳过，映射、计数、选中都可以单元测试。图标在行里才解析（`DamailIcons` 的 getter 是 `@Composable`）。
- **顺带修的两处旧行为**：邮箱的展开状态由 chevron 单独控制（旧版里选中邮箱内的文件夹后，chevron 再也收不起来）；
  标签的选中按它的任一语言名匹配（旧版切换界面语言后高亮丢失）。

## 放弃的方案
- **Material3 `ModalNavigationDrawer`**：违反 ADR 0001（只用 miuix）。
- **继续用 `OverlayBottomSheet`，只改样式**：弹层从底部来，不是用户要的；高度受限，长列表仍然难用。
- **抽屉挂在 `MainScreen`**：要改别人的文件，且标签页切换方式正在变；挂在宿主里，邮件页自己管就够了。
- **用 `surface` 做面板色**：深色下与页面同为黑色，没有层次。

## 影响
- 删除 `ViewPicker`、字符串 `mail_picker`；新增 `mail_drawer_open`、`mail_drawer_close`、`mail_drawer_title`、图标 `DamailIcons.Menu`。
- feature:mail 加了 Compose 测试依赖（Robolectric 整屏冒烟测试：菜单按钮打开抽屉，选行后应用筛选并关闭）。
- 测试实例造数据：`tools/testenv/seed_drawer.py`（二十多个标签含长名、分类计数、多个邮箱含一个失败的、自定义文件夹）。
