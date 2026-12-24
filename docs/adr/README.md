# 架构决策记录（ADR）

| 编号 | 标题 | 状态 |
|---|---|---|
| [0001](0001-native-kotlin-compose-miuix.md) | 原生 Kotlin + Jetpack Compose + miuix，不用 GPUI | Accepted |
| [0002](0002-platform.md) | 平台基线：minSdk 31、targetSdk 37、AGP 9、JDK 21 | Accepted |
| [0003](0003-dependencies.md) | 依赖选择与手动依赖注入 | Accepted |
| [0004](0004-local-cache.md) | Room 本地缓存：按响应存 JSON | Accepted |
| [0005](0005-session-auth.md) | 账号密码会话登录，退出只清本机 | Accepted |
| [0006](0006-scope-app-vs-web.md) | 功能范围：配置类功能留在网页 | Accepted |
| [0007](0007-realtime-and-notifications.md) | 前台 SSE + 后台 WorkManager 通知 | Accepted |
| [0008](0008-self-hosted-network.md) | 自托管网络：允许 http，信任用户证书 | Accepted |
| [0009](0009-signing-and-distribution.md) | 签名与分发：GitHub Releases + F-Droid | Accepted |
| [0010](0010-rich-text-editor.md) | 写信编辑器：compose-rich-editor | Accepted |
| [0011](0011-modules.md) | 多模块结构与并行开发的文件归属 | Accepted |
| [0012](0012-assistant-streaming.md) | AI 助手：流式对话、会话路由与引用 | Accepted |
| [0013](0013-settings-and-background-notifications.md) | 设置页与后台新邮件通知的具体做法 | Accepted |
| [0014](0014-mail-list-behavior.md) | 邮件列表：合并刷新、乐观操作与滑动手势 | Accepted |
| [0015](0015-overview-analytics-people.md) | 概览、统计、联系人与订阅的实现取舍 | Accepted |
| [0016](0016-compose-draft-sync.md) | 写信：草稿保存、发送与撤销 | Accepted |
| [0017](0017-reader-rendering.md) | 阅读页：邮件正文渲染边界与附件分享 | Accepted |
| [0018](0018-access-gate-and-onboarding.md) | 访问网关（Cloudflare Access 等）与首次引导向导 | Accepted |
| [0019](0019-reader-scroll-and-height.md) | 阅读页：整页滚动、WebView 高度与宽邮件 | Accepted |
| [0020](0020-glass-theme-and-liquid-glass.md) | 主题与液态玻璃：KernelSU 式配色、模糊顶栏、悬浮标签栏 | Accepted |
| [0021](0021-mailto-links.md) | mailto: 链接带主题、正文、抄送、密送 | Accepted |
| [0022](0022-mail-sync-indicator.md) | 邮件列表：不再用顶栏转圈表示「正在同步」 | Accepted |
| [0023](0023-drawer-navigation.md) | 邮件标签页：Gmail 式左侧导航抽屉取代筛选弹层 | Superseded by 0028 |
| [0024](0024-crash-reporting.md) | 崩溃与诊断报告：自己收集，征得同意才发送 | Accepted |
| [0025](0025-fdroid-channels.md) | 开源商店渠道：自建 F-Droid 源 + Obtainium，满足条件后再上官方 F-Droid | Accepted |
| [0026](0026-unifiedpush.md) | UnifiedPush：服务端 Web Push 渠道，经内置分发器（Google Play 服务）或 ntfy 等实时收到新邮件 | Accepted |
| [0027](0027-in-app-updates.md) | 应用内更新：读自建 F-Droid 源，交给系统安装器 | Accepted |
| [0028](0028-apple-mail-design.md) | 界面全面对齐 Apple 邮件（iOS 26）：邮箱页、分类标签、通栏正文、底部工具条 | Accepted |
| [0029](0029-custom-inbox-tabs.md) | 收件箱分类由用户自己组合：每页由 AI 分类和标签组成，存在手机上 | Accepted |

## 模板

```markdown
# NNNN 标题

- 状态：Proposed | Accepted | Superseded by NNNN
- 日期：YYYY-MM-DD

## 背景
## 决策
## 放弃的方案
## 影响
```
