# 0012 AI 助手：流式对话、会话路由与引用

- 状态：Accepted
- 日期：2026-12-14

## 背景
助手对话是 `POST /api/admin/assistant/chat` 返回的 SSE（事件见 [api.md](../spec/api.md)）。需要决定：流放在哪一层、新会话拿到 id 后路由怎么保持一致、
长回答怎么渲染不卡、引用怎么跳转。

## 决策
1. **流在 `core:network`**（`AssistantStream`）：okhttp-sse + `callbackFlow`，**缓冲区设为 `UNLIMITED`**（默认 64，满了 `trySend` 会静默丢事件，
   文本增量不能丢）。流完成 = 服务端关闭连接（`done` 事件不保证出现）；非 2xx 在 `onFailure` 里读出本地化 `error` 抛 `DamailException`；
   收集者取消 = 取消 HTTP 调用 = 「停止生成」，服务端保存已生成部分。空闲读超时放宽到 300 秒（这个流没有心跳）。
   事件按 `type` 手写解析，未知类型、坏 JSON、缺字段都忽略。
2. **会话 id 放在 ViewModel，不改路由。** miuix-nav 的 ViewModel 按路由值分仓；`navigator.replace(AssistantChat(conversationId = id))` 会换掉仓，
   正在运行的流随旧 ViewModel 一起被取消。代价：进程被回收后恢复出来的是一个空的新对话（历史仍在会话列表里）。
3. **流式渲染只动最后一行。** ViewModel 把相邻 50 ms 内的文本增量合并成一次状态发射（`batchText`，其他事件先冲刷、结束与失败时冲刷尾部）；
   列表是反向布局（最新在底部），回答变长、键盘弹出都自动贴底，不需要手动滚动；只有流式那一行的参数在变，其余行按实例比较被跳过。
   思考增量不产生状态变化。
4. **Markdown 在后台线程解析**（`parseMarkdown` 跑在 `Dispatchers.Default`），解析完成前保留上一棵树（无闪烁），完成的文本进 LRU（48 条），
   滚回屏幕的旧消息不会先空白再弹出；流式中间文本不入缓存。渲染用库的核心模块，颜色与字号取自 miuix 主题；图片不加载；
   链接只放行 http(s)（Custom Tab）和引用，其他 scheme 忽略。
5. **引用**：回答里的 `[#id]` 是邮件消息 id。正文中改写成 `damail-mail://<id>` 链接，回答下方列出去重后的芯片；点击时才
   `GET /api/v1/messages/:id?format=text` 取 `threadId` 再打开 `Route.Thread`（结果在进程内记住）。取不到时提示「邮件已不可用」。
   - **表格**（模型被要求列 3 封以上邮件时用表格，第一列写「主题 `[#id]`」）：库自带的表格把每格限成一行省略、列宽固定 160 dp，手机上只剩「Acme Sound Be…」，
     而且点不开。改用自己的 `AssistantTable`（`markdownComponents(table = …)`）：单元格自然折行，列宽按内容分配（短列保持自然宽度，长列分剩余宽度，
     长文本列至少 120 dp（放得下常见单词，不会在单词中间断行）；放不下时整表横向滚动，长列停在这个宽度，`tableColumnWidths` 有单元测试）。
     **含 `[#id]` 的行整行可点**（任意单元格，按下态覆盖整行，通过 `LocalUriHandler` 走同一条引用路径，所以和行内引用、芯片一样取 `threadId` 再打开会话）；
     单元格里的链接仍先处理自己的点击；没有引用的行不可点。行内文本去掉 `| 单元格 |` 两侧的空格。
   - 链接点击本身没有问题（段落、列表、表格单元格里的 `LinkAnnotation` 都走 `LocalUriHandler`），问题是表格里引用被截成「#…」、点不到完整的链接，且没有整行点击。
6. **重命名与删除在缓存层乐观更新**：仓库先改缓存里的列表（观察者立刻看到），请求失败回滚并抛错，界面提示一次。ViewModel 不再叠加覆盖层。
7. **模型与强度**：顶栏图标菜单，仅当服务端有模型渠道时出现（只有一个且就是默认模型时不出模型组）；选择存 DataStore `assistant`，
   选中的模型已不存在或强度不被渠道接受时回落到默认，且不会发给服务端。
8. **邮件上下文**：用 `contextThreadId` 打开时加载主题显示为可移除芯片，随第一个问题发送后移入该问题的气泡，之后的问题不再附带。
9. **重试** 同网页：把最后一个问题再发一次。请求没到服务端就失败（被拒、断线）时先丢掉本地的问答对避免重复；服务端已记下的失败（`error` 事件、已停止）保留。

## 放弃的方案
- **`navigator.replace` 带 id**：见 2。
- **库的 `StreamingMarkdownState`（增量解析）**：状态要和列表行的生命周期绑定，行滚出再进、流式结束换成静态渲染时都会闪一下；
  整段解析在 50 ms 合并加后台线程下够用。回答特别长时再评估。
- **`-m3` 渲染模块**：会带进 Material3，违反只用 miuix 的规则。
- **在 ViewModel 里解析 Markdown**：ViewModel 就要依赖渲染库的类型，单元测试变重。
- **每条引用一次请求补全主题**：回答一出来就是 N 个请求；改为点击时才查。

## 影响
- 新依赖：无（feature:assistant 用到 DataStore，已在 ADR 0003 登记；测试用 retrofit 与 MockWebServer）。
- `core:model`、`core:network` 各新增一个助手文件；`DamailIcons` 追加 `Stop`、`Tune`。
- `LiveEventSource` 的 `callbackFlow` 也在用默认缓冲，事件突发时会丢；它的事件可丢（刷新类），暂不处理。
