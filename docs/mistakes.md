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
- **不要在 Gradle 构建或 lint 运行时改源文件。** lint 正在分析时源码被换掉，报 `Unexpected failure during lint analysis … No fir element was found for KtProperty`，
  看起来像 lint 自己的 bug。规则：等后台构建结束（收到完成通知）再改文件，再重跑。
- **`:core:data:kspDebugKotlin` 报 `Number of loaded files in snapshots differs`**：构建被打断或并发后 KSP 增量缓存损坏。
  规则：`rm -rf core/data/build/kspCaches` 后重跑，不用整个 clean。

## 资源

- **Material Symbols 的 XML 视口不统一（960 或 24），`<vector>` 标签在哪一行闭合也不固定。** 按单一格式写的
  sed 弄坏了 `ic_auto_awesome.xml`。规则：只删除 `android:tint` 属性，并校验每个下载的 XML
  （`tools/icons/fetch.sh` 已经做了这两件事）。
- **带数量的文案用 `<plurals>`**（「已选 %d 个」），否则 lint 报 PluralsCandidate；读资源用 `LocalResources.current`，
  不要 `LocalContext.current.resources`（LocalContextResourcesRead：配置变化后可能是旧值）。

## 工具与环境

- **并行代理的 worktree 默认建在 main 的初始提交上，没有项目骨架。** 规则：开工先 `git merge --ff-only dev`（只动自己的分支）。
- **Bash 工具实际是 zsh：`$var` 不会按空格拆分。** `cmd $names` 被当成一个超长参数。规则：多词展开用
  `bash -c` 包起来，或用数组。

## Kotlin 与测试

- **注释和 KDoc 里不要写 `/*`**（例如 glob 路径 `/api/admin/*`）：Kotlin 注释可以嵌套，`/*` 会开一个新注释，报 `Unclosed comment`。
  规则：用文字描述（「admin 接口」），不要把通配符写进注释。
- **`runTest` 里 `advanceUntilIdle()` 不会推进 `backgroundScope` 里的任务**（只剩后台任务就算空闲）。把被测对象建在 `backgroundScope` 上，
  它的协程永远不执行，测试全红。规则：要靠 `advanceUntilIdle()` 推进的被测协程用 TestScope 本身（`this`）；`backgroundScope` 只给永不结束的收集器。
- **ktlint 的 max-line-length 会拦住测试里过长的 JSON 字符串拼接。** 规则：长 JSON 用多行原始字符串加 `trimIndent()`。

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
