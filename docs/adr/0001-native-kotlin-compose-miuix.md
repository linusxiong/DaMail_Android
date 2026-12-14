# 0001 原生 Kotlin + Jetpack Compose + miuix，不用 GPUI

- 状态：Accepted
- 日期：2026-12-14

## 背景
需要一个高性能的原生安卓客户端，UI 指定用 miuix（compose-miuix-ui）。讨论过是否要用 GPUI 自己绘制界面。

## 决策
- 语言 Kotlin，UI 用 Jetpack Compose，组件库用 miuix（`miuix-ui`、`miuix-preference`、`miuix-nav`）。
- 只构建 Android 目标，不做 Kotlin Multiplatform。miuix 是 KMP 库，在安卓上解析为普通的 Android 构件，KMP 对本项目没有收益。
- 邮件 HTML 正文用系统 WebView 渲染（见 [security.md](../spec/security.md)），这是所有主流邮件客户端的做法。

## 放弃的方案
- **GPUI**：Zed 编辑器的 Rust GPU UI 框架，只支持桌面端，没有安卓后端，也和 miuix 不兼容；自己绘制还会丢掉无障碍、输入法、文本选择、系统手势等原生能力。
- **Material 3 组件**：和 miuix 的视觉风格冲突，除非某个依赖间接引入，否则不直接用。

## 影响
性能优化手段是 Compose 的常规手段：稳定的状态类型、列表 key、Baseline Profile、R8（见 [performance.md](../spec/performance.md)）。
