# 0011 多模块结构与并行开发的文件归属

- 状态：Accepted
- 日期：2026-12-14

## 决策
按层和功能拆模块（详见 [architecture.md](../spec/architecture.md)）：
`:app`、`:core:model`、`:core:network`、`:core:data`、`:core:ui`、`:core:crash`、`:feature:*`。
`:core:crash`（崩溃收集、脱敏、Sentry 信封与上传，见 [XXXX](XXXX-crash-reporting.md)）**不依赖任何其他项目模块**：
它要在应用图存在之前就能工作（未捕获异常处理器不能用 DI），也因此可以单独测试。`:app` 与 `:feature:settings` 依赖它。
构建约定集中在 `build-logic` 的 convention 插件里，模块的构建脚本只写命名空间和额外依赖。

为了多人（多个代理）并行开发不互相冲突：
- 每个功能模块只由一方负责，只改自己的模块目录。
- 共享模块里按文件归属：接口 `core/network/.../api/<Area>Api.kt`、模型 `core/model/.../<Area>.kt`、
  仓库 `core/data/.../<area>/`，各自新建文件，不改别人的文件。
- 必须改共享文件时（`Route.kt`、`DamailIcons.kt`、`libs.versions.toml`、`core:ui` 字符串），只做追加，合并时解决。

## 放弃的方案
单模块：并行开发冲突多、增量编译慢。
