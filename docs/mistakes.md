# 错题本

**开工前**：读与本次任务相关的分类。**发现错误后**：补一条；已有相似条目就改进它，不要重复。
格式：错在哪 → 规则。保持简短。

## 构建与 Gradle

- **不要在没有自动下载的情况下声明 `jvmToolchain(N)`。** build-logic 写了 `jvmToolchain(21)`，本机只有
  JDK 25，配置阶段直接失败。规则：本地用当前 JDK 构建；CI 用 `actions/setup-java` 固定 JDK 21。
- **build-logic 里不要定义叫 `libs` 的扩展。** 公开的 `val Project.libs` 遮蔽了 Gradle 生成的类型安全
  `libs` 访问器，所有构建脚本报 Unresolved reference。规则：build-logic 的辅助函数一律 `internal`，换名字（`catalog`）。
- **`generateLocaleConfig = true` 需要 `res/resources.properties`**（含 `unqualifiedResLocale`），
  否则 `extract*SupportedLocales` 任务失败。

## 资源

- **Material Symbols 的 XML 视口不统一（960 或 24），`<vector>` 标签在哪一行闭合也不固定。** 按单一格式写的
  sed 弄坏了 `ic_auto_awesome.xml`。规则：只删除 `android:tint` 属性，并校验每个下载的 XML
  （`tools/icons/fetch.sh` 已经做了这两件事）。

## 工具与环境

- **Bash 工具实际是 zsh：`$var` 不会按空格拆分。** `cmd $names` 被当成一个超长参数。规则：多词展开用
  `bash -c` 包起来，或用数组。

## Compose 性能

- **不要把含集合的模型声明为稳定，也不要用 ImmutableList。** 骨架最初加了 `compose-stability.conf`
  把整个 core.model 声明为稳定，并引入了 kotlinx-collections-immutable。android/skills 的
  jetpack-compose-performance 明确反对：强跳过模式下按实例（`===`）比较，强制稳定会对列表做 O(n) 的 `equals()`。
  规则：先读该技能再做性能相关的决定；ViewModel 只在数据真正变化时发出新实例。

## 网络与接口

- **401 也带服务端的本地化 `error` 文本，不能丢。** `apiCall` 最初把 401 直接映射成不带消息的
  `Unauthorized`，登录时「用户名或密码错误」变成了通用的「登录失败」。规则：所有错误状态都先解析 `error` 字段再分类。
- **模拟器里的 App 访问 `10.0.2.2` 会超时**（新版模拟器 App 走 wlan 10.0.2.16，shell 能通 App 不通）。
  规则：联调本地测试实例用 `adb reverse tcp:18787 tcp:18787`，App 里填 `http://127.0.0.1:18787`。
- **`adb shell input text` 在密码框里会丢字符。** 规则：自动化输入后先截图核对字符数，或分段输入。

## Kotlin 与 Lint

- **Kotlin 的块注释可以嵌套：KDoc 里写 `/api/admin/*` 里的 `/*` 会开启一层新注释**，文件末尾报 `Unclosed comment`，
  错误位置离原因很远。规则：注释里写路径通配符时改写成文字（「admin 接口」）或用 `:id` 之类的占位。
- **ktlint 要求 `const val` 用 SCREAMING_SNAKE_CASE**（`ProjectUrl`、`MaxAge` 会被 spotless 拒绝）。规则：一开始就按大写下划线写。
- **在 Composable 里读 `Locale.getDefault()` 是 lint 错误（`NonObservableLocale`），会让 `lintDebug` 失败。**
  规则：用 `LocalLocale.current.platformLocale`。

## 测试

- **DataStore 的文件读写不在测试调度器上，`advanceUntilIdle()` 等不到它。** 用 `StandardTestDispatcher` 改了设置后立刻
  `expectMostRecentItem()` 拿到的还是旧值。规则：涉及 DataStore 的 ViewModel 测试用 `UnconfinedTestDispatcher`，
  并用 Turbine 的 `awaitItem()` 循环等到目标状态。
- **Robolectric 的 Compose 测试默认屏幕只有约 470dp 高**，`LazyColumn` 下半部分的行根本不会被组合，`assertIsDisplayed()` 报「not displayed」。
  规则：测试类加 `@Config(qualifiers = "w411dp-h2400dp-xxhdpi")`。
- **`performClick()` 之后直接 `waitUntil { 读状态 }` 永远等不到**：点击事件要主线程消息队列处理过才生效，`waitUntil` 不会处理。
  规则：点击后先 `waitForIdle()` 再轮询；读 DataStore 用 `runBlocking(Dispatchers.Default) { … }`，不要在主线程 `runBlocking`。
- **`OverlayDialog` 默认渲染在最外层 miuix `Scaffold` 里**，没有它对话框根本不出现（MainScreen 有，测试里要自己套一层 `Scaffold`）。
