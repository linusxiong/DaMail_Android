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
- **并行 worktree 里 KSP 报 `Number of loaded files in snapshots differs`。** 多个 worktree 共用 Gradle 守护进程和用户缓存时，
  `core:data` 的 KSP 增量缓存会与 transforms 缓存对不上，重试多少次都一样。规则：删掉该 worktree 的 `core/data/build/kspCaches` 再构建。
- **worktree 可能不是从 `dev` 建的。** 新 worktree 的 HEAD 是初始提交，里面只有 LICENSE 和 README。规则：开工先
  `git log --oneline -1`，不对就 `git merge --ff-only dev`。

## 资源

- **Material Symbols 的 XML 视口不统一（960 或 24），`<vector>` 标签在哪一行闭合也不固定。** 按单一格式写的
  sed 弄坏了 `ic_auto_awesome.xml`。规则：只删除 `android:tint` 属性，并校验每个下载的 XML
  （`tools/icons/fetch.sh` 已经做了这两件事）。

## 工具与环境

- **不要把真实实例的响应存成文件，哪怕放在临时目录。** 为了批量检查模型能否解码，我写了脚本把真实实例的 GET 响应落盘，被权限系统拦下。
  规则：真实实例只打印字段名和类型（`shape` 脚本）；要做解码验证就用本地测试实例（合成数据）的响应。
- **测试实例的 GreenMail 与 app 共用网络命名空间。** `app` 容器被重建后，GreenMail 还挂在旧命名空间上，宿主机 `13025`
  能连但立刻断开（`SMTPServerDisconnected`），邮件也不再同步。规则：先 `docker ps` 看两个容器的运行时间差；不要自己重启共享实例，告诉负责人。
- **Bash 工具实际是 zsh：`$var` 不会按空格拆分。** `cmd $names` 被当成一个超长参数。规则：多词展开用
  `bash -c` 包起来，或用数组。

## Compose 性能

- **不要把含集合的模型声明为稳定，也不要用 ImmutableList。** 骨架最初加了 `compose-stability.conf`
  把整个 core.model 声明为稳定，并引入了 kotlinx-collections-immutable。android/skills 的
  jetpack-compose-performance 明确反对：强跳过模式下按实例（`===`）比较，强制稳定会对列表做 O(n) 的 `equals()`。
  规则：先读该技能再做性能相关的决定；ViewModel 只在数据真正变化时发出新实例。

## 网络与接口

- **接口文档里的路径要对着服务端路由核对。** `api.md` 写过 `PUT /api/v1/contacts/:address/alias` 和 `DELETE /api/v1/reports/:id`，
  服务端只在 `/api/admin` 下有它们（只认会话 Cookie）。规则：新接口一律先在 `server/src/app.ts` 找挂载前缀，再在 `api/*.ts` 看路由和 zod 模式，最后用本地实例发一次请求。
- **401 也带服务端的本地化 `error` 文本，不能丢。** `apiCall` 最初把 401 直接映射成不带消息的
  `Unauthorized`，登录时「用户名或密码错误」变成了通用的「登录失败」。规则：所有错误状态都先解析 `error` 字段再分类。
- **模拟器里的 App 访问 `10.0.2.2` 会超时**（新版模拟器 App 走 wlan 10.0.2.16，shell 能通 App 不通）。
  规则：联调本地测试实例用 `adb reverse tcp:18787 tcp:18787`，App 里填 `http://127.0.0.1:18787`。
- **`adb shell input text` 在密码框里会丢字符。** 规则：自动化输入后先截图核对字符数，或分段输入。
