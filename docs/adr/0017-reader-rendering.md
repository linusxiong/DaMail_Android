# 0017 阅读页：邮件正文渲染边界与附件分享

- 状态：Accepted（正文边距由 [0028](0028-apple-mail-design.md) 修订）
- 日期：2026-12-14

## 背景
邮件 HTML 是不可信输入：脚本、追踪像素、仿冒链接、改写页面的 CSS。安全规格见 [security.md](../spec/security.md)；
本 ADR 记录 feature:reader 怎样落实，以及为什么这样组织页面。

## 决策
**页面结构**
- 会话是一个可滚动的 `Column`，不是 `LazyColumn`。会话邮件数有限；而 WebView 离开屏幕会被懒列表销毁，重建后丢失
  高度、缩放和选择，滚动时还会跳；自适应高度也要求父级高度无界。
- 折叠的邮件只是一行文本，不建 WebView；展开一封才建一个，折叠或离开页面即销毁。「全部展开」最多展开最新 20 封。
- 无 HTML 的邮件（含纯文本译文）用 Compose 的可选择文本，链接走同一套确认逻辑。

**WebView**
- 不开 JS，所以不能靠脚本量高度：WebView 以 wrap-content 在无界高度里测量，整页一起滚动，没有嵌套滚动。宽内容用
  `useWideViewPort` + `loadWithOverviewMode` 缩到屏宽，保留捏合缩放。高度怎样跟随文档（图片加载、缩放）、为什么不改写 Chromium 量出的高度、
  宽邮件怎样折叠到屏宽，见 [0019](0019-reader-scroll-and-height.md)。
- 文档由 `HtmlPreparer`（纯字符串，后台线程）生成：CSP `<meta>` 放在最前面；去掉 `meta refresh`、`<base>`、`<link>`（预连接会泄露「已打开」）、
  发件人的 doctype；默认样式放在发件人样式之前；所有正则的量词都有上限，恶意邮件不能把预处理拖成平方级。`default-src 'none'`，图片只允许 `data:`、占位主机和（用户同意后）https。
- 文档用 `about:blank` 加载，不给它 http(s) 地址（2026-12-21 起；之前是占位主机的地址，正文因此总要空白半秒，见 [mistakes.md](../mistakes.md)）。
  占位主机改由自己的 `<base>` 给出，相对地址和不带协议的地址（`//cdn…`）与以前解析得一样；以前由混合内容检查拦下的明文 http 图片改由 CSP 和 `ResourcePolicy` 拦。
- 第二道防线 `ResourcePolicy`（`shouldInterceptRequest`）：占位主机上只放行**本邮件**、**HTML 里引用过**的附件序号；其他域名
  在用户同意前一律返回 403；其他 scheme 一律拒绝。`shouldOverrideUrlLoading` 取消所有导航，只把地址交给 `Route`/Custom Tab。
- **`cid:` 改写成 `https://damail.invalid/api/v1/messages/<id>/attachments/<n>?inline=1`**，而不是保留 `cid:`：http(s) 子资源一定会
  经过 `shouldInterceptRequest`，自定义 scheme 没有这个保证；占位主机永远解析不了，漏网的请求也到不了任何地方。拦截时用带
  Cookie 的 OkHttp 客户端取回，`BaseUrlInterceptor` 负责改写到实例；响应类型必须在图片白名单内（SVG 不放行）。
- 用户点「显示图片」后，远程图片由 WebView 自己加载（不经过带会话 Cookie 的客户端），第三方 Cookie 关闭；邮件被判
  `dangerous` 时先确认。设置里的 `loadRemoteImages` 可自动放行，危险邮件除外。
- 深色：WebView 的 context 用 `ContextThemeWrapper` 套上与 App 主题一致的 Material 明/暗主题，再开 `ALGORITHMIC_DARKENING`；
  这样 App 内强制深色而系统是浅色时也一致。
- 渲染进程崩溃（`onRenderProcessGone`）时重建 WebView，不让进程崩溃。

- WebView 等页面停稳再建，会话里远处的等滚到附近再建，正文未排版时由外层占住高度（2026-12-21，规则见 [performance.md](../spec/performance.md)）。

**链接**：`mailto:` → `Route.Compose(to)`；http(s) → Custom Tab；链接在 `security.links` 里带风险标记，或整封邮件是 `dangerous` 时，
先弹确认框，显示真实目标（高亮主域名）、重定向目标和原因；其他 scheme 忽略；指向占位主机的链接忽略。

**附件**：下载到 `cache/attachments/<message>-<n>/<清洗后的文件名>`（去掉路径分隔符与控制字符，校验规范路径仍在目录内），
通过独立的 `FileProvider` 子类共享（`exported=false`、`grantUriPermissions`、只暴露 `attachments/`），每次一个 intent、显式选择器；
保存到「下载」用 MediaStore（无需权限）。每次进入阅读页清理超过 24 小时的下载。

**数据**：缓存先行（`thread:<id>`）；写操作先改界面状态，请求成功再写回缓存，失败回滚并提示；移动类操作成功后重新拉取。
实时事件按本会话邮箱过滤，防抖 400 ms 后刷新。

## 放弃的方案
- **一个 WebView 渲染整个会话**：要把多封不可信 HTML 拼进同一个文档，隔离和「只为这封邮件加载图片」都做不到。
- **LazyColumn + 回收 WebView**：见上，状态丢失、滚动跳动。
- **用脚本量高度 / 开 JS**：违反安全规格，收益只是更精确的高度。
- **在客户端清洗 HTML（jsoup/DOMPurify 式）**：新增依赖（需登记 ADR 0003），且 JS 关闭 + CSP + 导航拦截已覆盖同一风险。
- **保留 `cid:` scheme 让 WebView 自己处理**：拦截回调不保证对自定义 scheme 触发。
- **经服务端代理远程图片**：服务端没有这个接口。

## 影响
- 展开的 HTML 邮件各占一个 WebView；极长会话里请不要一次展开很多封（有上限保护）。
- 不处理合并副本（`copyThreadIds`）：`Route.Thread` 不带「合并视图」标记，操作只作用于本会话。
- 跟进提醒除了预设时间（1/3/7/14 天），可以用「选择日期和时间…」自选（日期滚轮 + 时、分滚轮，范围从 5 分钟后到 364 天内，对应服务端「晚于现在、一年内」）；
  miuix 0.9.4 没有日期/时间选择器，用它的 `NumberPicker` 组成，没有新依赖。
