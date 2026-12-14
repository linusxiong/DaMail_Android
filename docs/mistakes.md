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

- **并行构建时 `:core:data:kspDebugKotlin` 报「Number of loaded files in snapshots differs」。** 增量缓存
  `core/data/build/kspCaches` 在多个 worktree 共用 Gradle 缓存时会损坏，与代码无关。规则：删掉该目录再构建，
  不要为此改代码或重装依赖。
- **lint 的 `NewApi` 按 minSdk 31 检查 JDK 方法**：`InputStream.readNBytes` 要 API 33，单元测试通过但
  `lintDebug` 失败。规则：用平台通用的写法（手写读循环），改完先跑 `:feature:<x>:lintDebug`，别留到最后。
- **ktlint 的 `function-naming` 只允许 `@Composable` 函数用大驼峰，行宽上限 140。** 写完先跑 `spotlessApply`，
  长 CSS/正则字符串拆成多段拼接。

## 资源

- **Material Symbols 的 XML 视口不统一（960 或 24），`<vector>` 标签在哪一行闭合也不固定。** 按单一格式写的
  sed 弄坏了 `ic_auto_awesome.xml`。规则：只删除 `android:tint` 属性，并校验每个下载的 XML
  （`tools/icons/fetch.sh` 已经做了这两件事）。

## 工具与环境

- **代理的 worktree 可能从 `main` 的初始提交建出，而不是 `dev`**：里面只有 LICENSE 和 README。规则：开工先
  `git log` / `ls`，不对就 `git reset --hard dev`（只动自己的分支，没有改动时安全）。

- **Bash 工具实际是 zsh：`$var` 不会按空格拆分。** `cmd $names` 被当成一个超长参数。规则：多词展开用
  `bash -c` 包起来，或用数组。

## Compose 性能

- **不要把含集合的模型声明为稳定，也不要用 ImmutableList。** 骨架最初加了 `compose-stability.conf`
  把整个 core.model 声明为稳定，并引入了 kotlinx-collections-immutable。android/skills 的
  jetpack-compose-performance 明确反对：强跳过模式下按实例（`===`）比较，强制稳定会对列表做 O(n) 的 `equals()`。
  规则：先读该技能再做性能相关的决定；ViewModel 只在数据真正变化时发出新实例。

## Compose 写法

- **`DamailIcons.X` 是 `@Composable` getter，不能在 `remember { }`、`DropdownItem` 的 lambda 等非 Composable
  lambda 里读。** 一个菜单项列表放进 `remember` 就编译失败。规则：菜单条目直接在 Composable 里构建（条目少，
  不值得 `remember`），或先把图标取到局部变量再捕获。
- **miuix `DropdownItem.icon` 的类型是 `@Composable ((Modifier) -> Unit)?`，用 `icon?.let { { m -> … } }` 推不出 Composable
  lambda。** 规则：声明带类型的局部变量 `val c: (@Composable (Modifier) -> Unit)? = if (icon == null) null else { m -> … }`。

## 网络与接口

- **401 也带服务端的本地化 `error` 文本，不能丢。** `apiCall` 最初把 401 直接映射成不带消息的
  `Unauthorized`，登录时「用户名或密码错误」变成了通用的「登录失败」。规则：所有错误状态都先解析 `error` 字段再分类。
- **模拟器里的 App 访问 `10.0.2.2` 会超时**（新版模拟器 App 走 wlan 10.0.2.16，shell 能通 App 不通）。
  规则：联调本地测试实例用 `adb reverse tcp:18787 tcp:18787`，App 里填 `http://127.0.0.1:18787`。
- **`adb shell input text` 在密码框里会丢字符。** 规则：自动化输入后先截图核对字符数，或分段输入。
- **`apiCall` 把 503 的 `Retry-After` 丢了**（`DamailException.Http` 没有响应头），翻译排队已满时无法按服务端给的秒数暂停。
  规则：需要响应头的接口在 `ReaderApi` 里返回 `retrofit2.Response<T>`，在 core:network 里包一个只暴露自家类型的扩展
  （`translateMessage`），不要让功能模块依赖 Retrofit 类型。
