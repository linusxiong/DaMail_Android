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
- **lint 把 composable 里的 `remember { 改外部对象 }`（返回 Unit）和 `Locale.getDefault()` 当错误。** 初始化外部对象用
  `rememberSaveable(saver) { … }`（或 `SideEffect`），取语言用 `LocalLocale.current.platformLocale`。
  `BasicTextField(value: String, …)` 已弃用，新代码用 `TextFieldState` 的重载（监听变化用 `snapshotFlow`）。
- **对话框、底部弹层要放在 `PageScaffold` 的内容里。** miuix 的 Overlay 组件挂在祖先 Scaffold 的弹层宿主上，
  放在 Scaffold 外面（兄弟位置）没有宿主。

## 测试

- **`advanceUntilIdle()` 不会运行 `backgroundScope` 里的任务。** ViewModel 用 `appScope.launch` 做网络请求时，测试里把
  `TestScope` 本身当 `appScope`，`backgroundScope` 只给永不结束的收集。ViewModel 里 `flowOn(Dispatchers.Default)` 同理：
  构造函数注入 dispatcher，测试传测试调度器。
- **mockwebserver3 与旧版 API 不同**：`server.close()`（没有 `shutdown`），`RecordedRequest.body` 是 `ByteString`（`.utf8()`）。

## 网络与接口

- **`DamailJson` 省略 null，PATCH 会把省略读成「不变」。** 要清空的字段（草稿的 `fromAddress`、`bodyHtml`、`followUpDays`）必须显式发 JSON `null`，
  清空列表要发 `[]`。这类请求体手工构造 `JsonObject`，并在单元测试里断言。
- **401 也带服务端的本地化 `error` 文本，不能丢。** `apiCall` 最初把 401 直接映射成不带消息的
  `Unauthorized`，登录时「用户名或密码错误」变成了通用的「登录失败」。规则：所有错误状态都先解析 `error` 字段再分类。
- **模拟器里的 App 访问 `10.0.2.2` 会超时**（新版模拟器 App 走 wlan 10.0.2.16，shell 能通 App 不通）。
  规则：联调本地测试实例用 `adb reverse tcp:18787 tcp:18787`，App 里填 `http://127.0.0.1:18787`。
- **`adb shell input text` 在密码框里会丢字符。** 规则：自动化输入后先截图核对字符数，或分段输入。
