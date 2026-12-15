# 0020 主题与液态玻璃：KernelSU 式配色、模糊顶栏、悬浮标签栏

- 状态：Accepted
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
3. **顶栏**。`PageScaffold` 在模糊开启时把内容 `layerBackdrop` 录下来，miuix `TopAppBar(color = 页面色 72%)` 叠在 `drawBackdrop(blur)` 上。
   miuix 的 `Scaffold` 本来就把内容铺满整页、顶栏盖在上面，所以不用改布局；`contentPadding` 方式传 padding 的列表自然在栏下滚动。
4. **同一份录制**。标签页根的 `PageScaffold` 把录制结果经 `LocalGlassBackdropHost` 交给 `MainScreen` 的标签栏：
   页面内容只录一份，顶栏与底栏共用（而不是每个特效各录一份）。推入的页面没有宿主，只给自己的顶栏用。
5. **标签栏**。悬浮胶囊在导航栏 inset 之上、两侧留边；三层结构（胶囊 + 隐藏的强调色副本 + 透镜指示器），触摸由胶囊统一处理：
   点按等同零长度拖动，拖动时指示器跟手、橡皮筋效果。`MainScreen` 传给标签页的 `bottomInset` = 栏高 + 间距 + 导航栏 inset。
6. **降级**。API 33+：模糊 + 饱和 + 透镜；API 31–32：库内部按 `isRuntimeShaderSupported()` 跳过透镜和高光着色器，只剩模糊与着色；
   模糊关闭：不透明扁平胶囊 + 不透明顶栏。
7. **嵌套滚动不变量**。`PageScaffold` 只在 `largeTitle = true` 时安装 `scrollBehavior.nestedScrollConnection`：小标题页不会把 behavior 交给栏，
   `heightOffsetLimit` 保持默认的 `-Float.MAX_VALUE`，miuix 的 ExitUntilCollapsed 会一直「折叠」不存在的栏并吞掉所有上滑（回归测试在 core:ui）。

## 放弃的方案
- **每个页面各自 `layerBackdrop`（KernelSU 的做法）**：顶栏和底栏各录一次，列表滚动时同一内容被重复录制。
- **`Modifier.blur` 或 `RenderEffect` 直接模糊内容本身**：模糊的是内容而不是它在栏下的映像。
- **继续用 miuix `NavigationBar`**：全宽、实色，不是用户要的悬浮胶囊。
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
