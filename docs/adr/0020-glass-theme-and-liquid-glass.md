# 0020 主题与液态玻璃：KernelSU 式配色、模糊顶栏、悬浮标签栏

- 状态：Accepted（第 1 条的默认配色、第 10 条的回复条由 [0028](0028-apple-mail-design.md) 取代；玻璃、录制与 WebView 约束仍然有效）
- 日期：2026-12-14

## 背景
默认开着莫奈取色，整个界面（背景、输入框、底栏）被壁纸色染成薰衣草紫，用户反馈「配色太丑」。
用户要求：整体配色参考 [KernelSU 管理器](https://github.com/tiann/KernelSU/)（同样基于 miuix）；底部标签用
[Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) 做成悬浮胶囊（iOS 26 / `LiquidBottomTabs` 那种）；顶栏像 KernelSU 一样模糊。

## 决策
1. **主题**。`DamailTheme` 默认是 miuix 原生配色（KernelSU 默认也是：莫奈关、跟随系统）。设置项：颜色模式、莫奈（默认关）、
   主题色（预设种子，`0` = 壁纸取色，仅莫奈开启时有意义）、纯黑背景（只影响莫奈的深色，原生深色本来就是黑底）、模糊（默认开）。
   - 旧的 `dynamic_color` 键沿用（语义相同，默认由开改为关）；新增 `theme_key_color`、`theme_pure_black`、`theme_blur`。
     旧 DataStore 里的未知/缺失键不会崩溃（有测试）。
   - `DamailTheme(themeMode, dynamicColor, keyColor, pureBlack, blur)` 全带默认值，旧调用点（`dynamicColor = false`）不改；
     另有 `DamailTheme(settings: AppSettings)` 给 `MainActivity`。`blur` 默认 `false`，使测试不画特效。
   - 状态栏/导航栏图标深浅跟随生效的主题（`enableEdgeToEdge` 只跟系统）。
2. **玻璃库**。直接依赖 `io.github.kyant0:backdrop:2.0.2`（Apache-2.0，F-Droid 可接受），不用 miuix 0.9.5-rc 里的移植版（我们停在 0.9.4 稳定版）。
   标签栏代码改编自 Kyant 的 `LiquidBottomTabs`（文件头注明来源与许可），点按/降级部分参考 KernelSU 的 `FloatingBottomBar`。
3. **顶栏（渐变，见第 8 条）**。`PageScaffold` 在模糊开启时把内容 `layerBackdrop` 录下来，顶栏本身透明（`color = Transparent`），背后垫一层
   `GradientBar`：录制内容的模糊图 × 纵向 alpha 蒙版，再叠页面色渐变。miuix 的 `Scaffold` 本来就把内容铺满整页、顶栏盖在上面，
   所以不用改布局；`contentPadding` 方式传 padding 的列表自然在栏下滚动。
4. **录制**。每个页面的 `PageScaffold` 只录自己的内容给自己的顶栏用；标签栏用的是 `MainScreen` 对**整个 pager** 的一份录制
   （`rememberGlassBackdrop()` + `layerBackdrop`），两页滑动错开时胶囊下面也是对的。栏永远不进它自己采样的录制（采样源只含内容）。
   （最初的设计是页面把录制经 `GlassBackdropHost` 交给标签栏；换成 pager 之后四个页面同时存在，谁最后组合谁就赢，所以删掉了。）
5. **标签栏**。悬浮胶囊在导航栏 inset 之上、两侧留边；三层结构（胶囊 + 隐藏的强调色副本 + 透镜指示器），触摸由胶囊统一处理：
   点按等同零长度拖动，拖动时指示器跟手、橡皮筋效果。`MainScreen` 传给标签页的 `bottomInset` = 栏高 + 间距 + 导航栏 inset。
6. **降级**。API 33+：模糊 + 饱和 + 透镜；API 31–32：库内部按 `isRuntimeShaderSupported()` 跳过透镜和高光着色器，只剩模糊与着色
   （顶栏的渐变模糊只用 `blur` 与 `DstIn`，API 31 起都可用）；模糊关闭：不透明扁平胶囊，顶栏只有页面色渐变（不是一整条不透明栏）。
7. **嵌套滚动不变量**。`PageScaffold` 只在 `largeTitle = true` 时安装 `scrollBehavior.nestedScrollConnection`：小标题页不会把 behavior 交给栏，
   `heightOffsetLimit` 保持默认的 `-Float.MAX_VALUE`，miuix 的 ExitUntilCollapsed 会一直「折叠」不存在的栏并吞掉所有上滑（回归测试在 core:ui）。

8. **渐变顶栏（KernelSU 的 `GlassTopAppBar(progressiveBlur = true)` 的样子）**。旧的顶栏是一整条半透明色加硬下边，用户觉得「生硬」。
   现在 `GradientBar`（`core/ui/.../glass/GradientBar.kt`）在栏后面铺一块与栏等高的带（不溢出：曾试过多铺 14dp，见错题本）：
   - 模糊开：`drawPlainBackdrop(blur 28dp)` 取样页面录制，随后在同一个离屏层里先用 `drawRect(纵向渐变, BlendMode.DstIn)` 把模糊图按
     1 → 0 淡出（标题行处仍约 85%），再叠页面色的纵向渐变（顶部约 80%，到栏的下沿为 0）。顶部（状态栏、标题）模糊与着色最强，往下逐渐透出内容，
     下沿没有边。内容一页没滚动时栏后面只有页面色，带完全不可见，所以展开的大标题是干净的。
   - 模糊关、或 `blurBar = false`（WebView 页）：只有页面色渐变（标题行约 95% 不透明，下沿为 0；渐变只在最下面约三成里退去），不录制、不模糊。
   - 实现是「模糊图 × alpha 蒙版」的淡入淡出，不是 miuix-blur 那种变半径核。好处是一次 `blur` 加一次 `DstIn`，没有 RuntimeShader，API 31+ 都能跑，
     也不引入第二套 Backdrop 类型（miuix-blur 有自己的 `LayerBackdrop`，会和 Kyant 的录制并存、录两遍）。代价是渐变中段能看到一点锐利图叠在模糊图上；
     顶部的页面色足够浓，标题行读起来不受影响。若以后要真正的变半径，在 `GradientBar` 里换实现即可，调用方不变。
   - 带的高度随栏测量（`Layout` 里取栏高），大标题折叠时跟着变，不读任何滚动状态；不挂嵌套滚动（嵌套滚动不变量不变）。
9. **标签页切换：`HorizontalPager`，只响应点按**。`MainScreen` 用 `HorizontalPager(userScrollEnabled = false, overscrollEffect = null)`，
   一个标签一页，`beyondViewportPageCount` 从 0 加到 3，屏幕一秒没有被触摸才加一（`QuietTime`），所以四个标签始终存活，各自的状态和滚动位置保留
   （原来靠 `SaveableStateHolder`）。不允许滑动换页：邮件列表的行用横滑。切换用 miuix 的 `springAnimateToPage`（KernelSU 同款弹簧）。
   - `Navigator.tab` 仍是唯一事实来源：`FollowSelectedTab` 在它变化时让 pager 跟随；深链接、通知调用 `selectTab` 照旧生效。
     标签栏直接读 `navigator.tab`，所以点按的一瞬间就是选中态，不等动画结束。新的选择会取消正在跑的动画（效应重启），从当前位置继续，不排队。
   - 首次进入（含恢复出的 pager 状态与 `navigator.tab` 不一致）只跳转，不播动画。
   - 指示器用自己的弹簧（比页面的弹簧更快）追上选中项，没有绑定 pager 的位置：拖动指示器时它必须跟手，绑定会让两者打架。
   - 页面只在读 `navigator.tab` 的 `MainScreen` 里组合一次；pager 的偏移量没有在组合里读。
10. **悬浮的回复条：不取样的玻璃（`GlassActionBar`）**。邮件阅读页（`ThreadScreen`）底部悬浮着「回复 / 全部回复 / 转发」胶囊，作用于
    焦点邮件（已展开）、否则最新展开的一封、否则最新一封；每封邮件自己的「⋯」菜单里也有这三项，不丢功能。
    这一页有 WebView，**不能做取样的玻璃**（取样要把内容录进离屏层，WebView 画进去 hwui 原生崩溃，见下）。所以 `GlassActionBar`
    用和标签栏一样的胶囊形状、`Shadow.Default`、`Highlight.Default`（API 33+ 的高光着色器；API 31–32 画渐变细边），
    表面是 90% 不透明的 `surfaceContainer`，**`drawBackdrop(emptyBackdrop())`——不取样**；按下时胶囊微胀、动作后面亮起药丸、图标放大，
    与标签栏的按压动画同一套弹簧。这个条只画自己，必须放在滚动内容旁边（兄弟），不能包住内容。内容底部留出
    `GlassActionBarDefaults.Occupied`（条高 + 两道间距）的空间，最后几行不被盖住；Snackbar 也在条的上方。

## 放弃的方案
- **每个页面各自 `layerBackdrop`（KernelSU 的做法）**：顶栏和底栏各录一次，列表滚动时同一内容被重复录制。
- **`Modifier.blur` 或 `RenderEffect` 直接模糊内容本身**：模糊的是内容而不是它在栏下的映像。
- **继续用 miuix `NavigationBar`**：全宽、实色，不是用户要的悬浮胶囊。
- **直接用 miuix-blur 0.9.4 的 `progressiveTextureBlur`（真正的变半径模糊）**：它有自己的 `Backdrop`/`LayerBackdrop` 类型，
  与 Kyant 的录制是两套；顶栏和标签栏就得各录一遍内容，或整个换成 miuix-blur（超出本次范围）。还要多一个依赖。
- **标签页允许左右滑动（KernelSU 的 pager 手势）**：邮件行已经用横滑，会互相抢手势。
- **每个标签页各自把录制交给标签栏（`GlassBackdropHost`）**：四个页面同时组合，最后一个赢；两页滑动错开时只有一页的画面。
- **回复条也做真正的模糊取样**：WebView 页不允许录制。
- **自己写折射着色器**：Kyant 库已经做好（含色散、边缘高光、阴影）。

## 影响
- 新依赖 `io.github.kyant0:backdrop`（间接 `io.github.kyant0:shapes`），已在 ADR 0003 登记。
- core:ui 新增 `component/glass/*`、`theme/KeyColors.kt`，并有了自己的单元测试（Robolectric + compose-test）。
- 页面要在顶栏/底栏下滚动，必须把 `PageScaffold` 给的 padding 当 `contentPadding` 传给列表（`docs/spec/ui.md`）。
- 性能（模拟器，Android 13，软件 GL，宿主空闲，滚动邮件列表 12 次，`dumpsys gfxinfo`）：模糊开 帧时间中位数约 69 ms、p90 约 97 ms；
  模糊关 约 32 / 53 ms。代价约 2 倍，慢在 RenderThread 发命令（透镜着色器与模糊在软件 GL 上很慢）和录制；GPU 时间两边相当。
  软件 GL 不代表真机，只作相对比较。给录制内容套一层空 `graphicsLayer`（让 `layerBackdrop` 画两次时都只是引用）在这个环境里没有可测的差别，保留是因为它不增加成本。
  含 WebView 的页面**必须**传 `PageScaffold(blurBar = false)` 不录制：录制会把 WebView 画进离屏图层，
  hwui 在 `GLFunctorDrawable::onDraw` 原生崩溃（Android 13 上复现；阅读页、网关登录页已关闭）。
- 验证环境：宿主端 `swiftshader_indirect` 遇到「模糊 + 叠加绘制」会原生段错误（模拟器渲染后端的缺陷，对照实验见错题本），共享模拟器改为 `-gpu guest`；真机（Pixel 9a）上渐变顶栏、pager、回复条均正常。原句：私有的 `-gpu guest` 模拟器逐屏截图验证
  （浅色、深色；标签页切换中途、收件箱在栏下滚动、设置→关于、HTML 长邮件打开/滚到底/回复）。guest 渲染加宿主满载，`dumpsys gfxinfo` 的帧时间没有意义，
  这次**没有**给出新的帧时间数字；真机上的流畅度需要用户自己看。
