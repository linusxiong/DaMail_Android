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
10. **和网页同步**（2026-12-15 补）：服务端对助手会话不发任何实时事件（SSE 只有邮件、草稿、跟进、邮箱状态），网页上新问的问题只能靠再取一次。
    - 会话列表：助手标签**被选中且应用在前台**时取（`repeatOnLifecycle(RESUMED)`，切到这个标签、从后台回来、从对话页返回都会触发）；另有下拉刷新。
      正在进行的刷新不会再发一次。最初只写了 `LaunchedEffect(vm) { refresh() }`：标签页在 pager 里常驻组合，它每次启动只跑一次。
    - 对话页：回到前台时重新取这个会话；新对话还没有 id、正在生成回答、打开时的那次加载还没回来时都不取。取到的内容和已显示的相同则不重组。
11. **回答的呈现**（2026-12-15，参照 ChatGPT、Claude 手机端；细节与尺寸见 [ui.md](../spec/ui.md)「助手对话」）：
    - **引用改为编号**：`withCitationLinks` 把 `[#id]` 写成 `[n](damail-mail://id)`，n 是该邮件在**这条回答里**首次出现的顺序（流式时已出现的编号不会变，输出到一半的 `[#12` 仍被隐藏）。
      行内小号上抬标记由自定义 `MarkdownAnnotator` 画：只改写这种链接，网页链接不受影响；全局的 `textLink` 样式不能用，它对所有链接生效。
      回答下方不再是一堵 `#537 #538…` 的芯片墙，而是来源列表（编号徽标、主题、「发件人 · 日期」，先显示 3 行）；每行用 `produceState` 自己取邮件（`ChatActions.lookup` → `ChatViewModel.citedMessage` → `gateway.cited`，
      仓库在进程内记住结果），所以只有显示出来的行才发请求，仍然是第 5 条「点击时才查 threadId」的同一条路径；取不到的行置灰不可点。
    - **块间距自己排**：库的 `MarkdownSuccess` 在每个节点前放一个固定间距，换行符节点也算，首块上方还多一截；`block` 设成 12 dp 会变成 36 dp 的段间距。改用自己的 `success`（`answerBlocks`）逐块排，跳过换行符，
      标题上方多留、下方少留；文字样式、内边距、尺寸全部走库的 `markdownTypography`/`markdownPadding`/`markdownDimens`，列表标记、代码块、表格用库给的组件钩子（`markdownComponents`）替换。
    - **代码块复制**走 `LocalCodeCopy`（`AssistantMarkdown` 提供，值是 `ChatActions.onCopy`），组件本身是全屏一份的无状态实例，不随行变化。
    - **思考折叠行**只给已结束且 `thinking` 非空的回答；仍然不为思考增量保留状态（第 3 条），所以本机刚流式生成完的回答没有思考文字，要等会话重新取回（回到前台）才显示。
      等待首字时的秒数用该小组件内部的 `LaunchedEffect` 每秒一次，不进 ViewModel 状态。
    - **流式指示**（脉动圆点）与秒数计时只让各自的小组件重组：圆点的透明度在 `graphicsLayer` 里读取；只有最后一行（流式那一行）的参数在变，其余行仍被跳过。
    - 新增 `ChatActions.lookup`、`ChatActions.onShare`，仍是每个界面一份被 `remember` 的实例。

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
