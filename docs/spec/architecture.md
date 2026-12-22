# 架构

## 模块

```
:app                 Application、MainActivity、导航宿主、底部标签栏
:core:model          服务端 JSON 对应的数据类（kotlinx.serialization），无 Android 依赖逻辑
:core:network        OkHttp/Retrofit/SSE、Cookie、实例地址改写、访问网关检测、错误映射、各功能的 *Api 接口
:core:data           AppGraph（手动 DI）、会话、设置、Room 缓存、LiveEvents、各功能的仓库
:core:ui             主题、DamailIcons、路由 Route、Navigator、PageScaffold、通用组件、通用文案
:core:crash          崩溃/ANR/原生崩溃的收集、脱敏、Sentry 信封与上传、征得同意的发送规则（不依赖其他项目模块）
:feature:auth        首次引导向导、访问网关（浏览器登录、服务令牌、重新验证）、账号登录
:feature:mail        邮件标签页、各视图列表、搜索（含 AI 语义搜索）、批量操作
:feature:reader      会话详情、HTML 正文、附件、AI 洞察/翻译/安全/退订/跟进/标签
:feature:compose     写信、草稿编辑、附件上传、联系人补全
:feature:outbox      发件箱：草稿、待审批、定时、失败
:feature:home        概览标签页、统计、日报周报
:feature:people      联系人、订阅管理
:feature:assistant   AI 助手标签页与对话
:feature:settings    设置标签页、外观、语言、通知与后台检查、邮箱状态、关于
```

依赖方向：`feature → core:ui → core:data → core:network → core:model`。功能模块之间**不互相依赖**，
跨功能跳转只通过 `Route`。`:core:crash` 在依赖图之外：只被 `:app`（安装处理器、配置、注册到 `AppGraph`）与 `:feature:settings`（诊断页、提示）依赖。
`CrashReporter` 由 `DamailApplication` 预先注册为图里的单例，页面通过 `AppGraph.crashReporter()` 取。

## 数据流

```
Composable ──事件──▶ ViewModel ──▶ Repository ──▶ *Api (Retrofit) ──▶ DaMail
    ▲                    │               │
    └──── StateFlow ◀────┘               └──▶ JsonCache (Room) ── Flow ──┘
```

- ViewModel 暴露一个 `StateFlow<XxxUiState>`，界面用 `collectAsStateWithLifecycle()` 收集。
- 仓库负责「先缓存、后网络、写回缓存」（ADR 0004），所有网络调用包在 `apiCall { }` 里，失败抛 `DamailException`。
- 实时事件：仓库或 ViewModel 订阅 `graph.liveEvents.events`，按事件类型刷新。

## 依赖注入（ADR 0003）

```kotlin
// 仓库：在功能模块里定义，按需懒注册为单例
class MailRepository(private val api: MailApi, private val cache: JsonCache, ...)
fun AppGraph.mailRepository() = singleton { MailRepository(it.network.service(), it.cache) }

// 界面：ViewModel 随导航条目作用域
val vm = graphViewModel { MailListViewModel(it.mailRepository(), filter) }
```

## 导航

- 所有目的地都在 `core/ui/.../navigation/Route.kt`（一个 sealed 层级，miuix-nav 用它保存返回栈）。
  路由参数只放 id 和过滤条件，不放加载好的数据。
- 每个功能模块提供 `fun NavEntryBuilder.xxxEntries()` 注册自己的页面；`:app` 的 `AppRoot` 统一调用。
- 冷启动的返回栈是 `[Main, Mailbox(收件箱)]`（ADR 0028）：打开就是收件箱，返回到「邮件」标签的根，即邮箱页。列表打开邮件时把当前顺序写进 `Navigator.threadOrder`，阅读页的上一封 / 下一封用它。
- 标签页根（`MailTab`、`HomeTab`、`AssistantTab`、`SettingsTab`）由 `MainScreen` 显示，接收 `bottomInset`（悬浮标签栏占用的空间，见 [ui.md](ui.md)）。
- 跳转：`LocalNavigator.current.push(Route.Thread(id))`；返回：`rememberPop()`；切标签：`navigator.openTab(MainTab.Mail)`。
- 返回手势由系统预测性返回处理。

## 缓存键

| 键 | 内容 | 负责模块 |
|---|---|---|
| `accounts` `folders` `labels` `categories` `stats` | 共享读取（reader 的移动、标签面板只读） | mail |
| `search:history` | 最近搜索（最多 8 条） | mail |
| `threads:<view>:<account>:<folder>:<q>` | 列表第一页。几次查询合并的列表，`<q>` 是用 `\|` 连起来的各次查询，没有查询的是 `!`。去掉行的列表后面还有规则：「主要」是 `:-<别处的分类>,#<别处的标签 id>`，用户的分类标签是 `:~<排在前面的标签页的标签 id>*<本页的>/<后面的>`（以 `ThreadQuery.kt` 的 `TabRules.key` 为准），存的是去掉后的行。内容变了键就变，旧规则的缓存不会再被读到 | mail |
| `thread:<threadId>` | 会话详情 | reader |
| `drafts` | 草稿列表 | outbox |
| `overview` `analytics:<days>` `reports` `report:<id>` | | home |
| `contacts` `subscriptions:<filter>` | | people |
| `assistant:conversations` `assistant:conversation:<id>` | | assistant |

## 新增一个页面

1. 在 `Route.kt` 追加路由（只追加）。
2. 在所属功能模块写 `XxxScreen` + `XxxViewModel` + 必要的 `XxxRepository`。
3. 在该模块的 `xxxEntries()` 里 `entry<Route.Xxx> { XxxScreen(it) }`。
4. 新接口写在 `core/network/.../api/<Area>Api.kt`，新模型写在 `core/model/.../<Area>.kt`，并更新 [api.md](api.md)。
5. 文案写进模块自己的 `res/values/strings.xml` 和 `values-zh-rCN/strings.xml`，前缀用模块名。
6. 更新 [features.md](features.md) 的状态。
