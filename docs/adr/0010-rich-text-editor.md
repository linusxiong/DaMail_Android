# 0010 写信编辑器：compose-rich-editor

- 状态：Accepted
- 日期：2026-12-14

## 决策
用 [compose-rich-editor](https://github.com/MohamedRejeb/compose-rich-editor)（`BasicRichTextEditor`）：Compose 原生，
支持粗体、斜体、下划线、删除线、有序/无序列表、链接，HTML 导入导出。草稿保存为 `bodyHtml`（`bodyFormat = rich`）。
另提供「HTML 源码」模式（`bodyFormat = html`，纯文本框原样发送），与网页一致。

## 放弃的方案
- **WebView contenteditable 编辑器**：能力更全（表格、内嵌图片），但不是原生、重、输入法体验差。
- **仅纯文本**：回复 HTML 邮件体验差。

## 影响
不支持在编辑器里编辑表格和内嵌图片；带这些内容的草稿在 App 里以 HTML 源码模式打开。
