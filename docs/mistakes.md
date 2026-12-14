# 错题本

**开工前**：读与本次任务相关的分类。**发现错误后**：补一条；已有相似条目就改进它，不要重复。
格式：错在哪 → 规则。保持简短。

## 构建与 Gradle

- **不要在没有自动下载的情况下声明 `jvmToolchain(N)`。** build-logic 写了 `jvmToolchain(21)`，本机只有
  JDK 25，配置阶段直接失败。规则：本地用当前 JDK 构建；CI 用 `actions/setup-java` 固定 JDK 21。
- **build-logic 里不要定义叫 `libs` 的扩展。** 公开的 `val Project.libs` 遮蔽了 Gradle 生成的类型安全
  `libs` 访问器，所有构建脚本报 Unresolved reference。规则：build-logic 的辅助函数一律 `internal`，换名字（`catalog`）。
- **KSP 报 `Number of loaded files in snapshots differs`（`:core:data:kspDebugKotlin`）。** 出现在另一个模块编译失败之后的
  增量构建里（共享守护进程 + 构建缓存恢复）。规则：删掉该模块的 `build/kspCaches` 再重跑；不要 `--rerun-tasks`，也不要停共享的守护进程。
- **`generateLocaleConfig = true` 需要 `res/resources.properties`**（含 `unqualifiedResLocale`），
  否则 `extract*SupportedLocales` 任务失败。

## 资源

- **Material Symbols 的 XML 视口不统一（960 或 24），`<vector>` 标签在哪一行闭合也不固定。** 按单一格式写的
  sed 弄坏了 `ic_auto_awesome.xml`。规则：只删除 `android:tint` 属性，并校验每个下载的 XML
  （`tools/icons/fetch.sh` 已经做了这两件事）。

## 工具与环境

- **用脚本做字符串替换时，原文匹配不上会静默跳过。** 修 401 时用 Python `str.replace`，但 Spotless 已经重排过
  那段代码，替换没生效，错题本却记成了「已修复」，直到另一个代理发现。规则：修改代码用 Edit 工具（匹配失败会报错）；
  脚本替换必须先 `assert old in s`；修复后用测试或 grep 验证，再写进错题本。
- **共享网络命名空间的容器（`network_mode: service:app`）在 app 重启后会断网。** 测试实例 app 容器崩溃重启后，
  GreenMail 连不上。规则：app 设 `restart: unless-stopped`；app 重启后执行 `docker restart damail-testenv-greenmail-1`
  并重新灌数据（`tools/testenv/up.sh` 已处理）。

- **worktree 可能从 `main` 而不是 `dev` 切出**：开工时只有 LICENSE 和 README，缺 docs 与全部代码。规则：开工第一步
  `git log --oneline` 加 `ls` 确认基线含 `dev` 的提交；不对且自己分支还没有提交时 `git merge --ff-only dev`。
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
- **SSE 里 `callbackFlow` 默认缓冲只有 64，`trySend` 满了只返回失败、不报错，事件被静默丢掉。** 文本增量不能丢。
  规则：不能丢的流在 `callbackFlow { … }` 后加 `.buffer(Channel.UNLIMITED)`（`AssistantStream` 已这样做；`LiveEventSource` 没有，它的刷新类事件可丢）。

## Kotlin 与测试

- **Kotlin 的块注释会嵌套，KDoc 里写路径通配符 `/api/admin/*` 里的 `/*` 会再开一层注释**，整个文件报 `Unclosed comment`，
  位置指向文件末尾。规则：KDoc 里不写 `/*`，用「`/api/admin` 下的路由」之类的写法。
- **协程边界会复制异常（栈追踪恢复）**：Turbine 的 `awaitError()` 拿到的不是原来的异常对象，`assertSame(原异常, …)` 失败。
  规则：断言类型和 message。
- **没有源码时别猜第三方库的参数名**：`markdownAlertColors(isDark = …)` 编译失败（实际叫 `darkTheme`）；aar 里 `javap` 看不到参数名。
  规则：到上游仓库看源码（raw.githubusercontent.com），或只用位置参数。
