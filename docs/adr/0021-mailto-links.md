# 0021 mailto: 链接带主题、正文、抄送、密送

- 状态：Accepted
- 日期：2026-12-14

## 背景
`MainActivity` 导出了 `mailto:`（`ACTION_SENDTO`），但之前只取收件人，`?subject=`、`body=`、`cc=`、`bcc=` 被丢掉。
网页里的邮件链接、其他应用的「发邮件」按钮都依赖这些参数（RFC 6068）。入口是导出的，所有内容都不可信。

## 决策
- **解析放在 `core:ui` 的 `MailtoLink`（纯 Kotlin，不依赖 `android.net.Uri`）**：功能模块互不依赖，阅读页里点到的 `mailto:` 链接
  以后也能直接用同一个函数；纯字符串让单元测试不需要 Robolectric。`MainActivity` 传 `Uri.toString()`（保留编码），不用
  `schemeSpecificPart`（已解码，`%2C`、`%26` 会和分隔符混在一起）。
- **只读 `to`、`cc`、`bcc`、`subject`、`body`**（名称不分大小写；路径里的收件人和 `to=` 合并；`subject`、`body` 取第一个）。
  `from`、`in-reply-to` 等其他头字段一律忽略：不能让链接决定发件人或线程。
- **百分号解码按 RFC 3986**：`+` 保持加号（不是表单编码的空格），UTF-8 多字节按字节解码，坏的转义原样保留。
- **清洗与上限**：主题里的控制字符（含换行，防头注入）变空格；正文统一为 `\n`，去掉其他控制字符；整条链接最多读 60000 字符，
  主题 998（服务端上限）、正文 20000、每个收件人字段 4000 字符、最多 20 项；没有 `@`、含控制字符的收件人整项丢弃。
  严格的地址校验仍在写信页（`Recipients.parse`，与服务端 `z.email()` 一致），单封最多 50 个地址。
- **Intent 附加项**（`EXTRA_EMAIL/CC/BCC/SUBJECT/TEXT`）作为链接没给的字段的补充，链接优先；读取包在 `try/catch(RuntimeException)`
  里（畸形的附加数据不能让启动崩溃）。同时接受 `ACTION_VIEW` + `mailto:`（清单里只声明了 `SENDTO`，见下）。
- **预填走创建草稿请求**：`Route.Compose` 增加 `cc/bcc/subject/body`，`DraftCreateRequest` 增加同名可选字段（服务端的创建接口本来就接受）。
  只对「新邮件」生效：回复、转发的主题和引用由服务端按源邮件生成，不被链接覆盖。正文是纯文本，写信页按文本显示。

## 放弃的方案
- **先创建空草稿再 PATCH 补字段**：多一次请求，还要处理两次之间用户已经开始输入的竞态。
- **正文当 HTML**：来源不可信，且 `mailto:` 的 body 定义就是纯文本。
- **在 `MainActivity` 里解析**：无法单元测试，阅读页也用不上。

## 影响
- 清单里只有 `SENDTO` 过滤器，浏览器发出的 `ACTION_VIEW mailto:` 不会选到本应用；需要在 `AndroidManifest.xml` 的同一个 `<activity>`
  里再加一个 `VIEW` + `BROWSABLE` + `DEFAULT` 的 `mailto` 过滤器（清单不在本次任务的修改范围，已交给负责人）。
- 阅读页（`feature/reader`）里点到的 `mailto:` 目前只取收件人（`mailtoAddress`），可改为 `MailtoLink.parse(url)` 的结果直接 `push`。
