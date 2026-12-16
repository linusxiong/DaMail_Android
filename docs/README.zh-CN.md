# 文档索引

[English](README.md) | 简体中文

DaMail Android 是 [DaMail](https://github.com/gopkg-dev/damail) 的原生安卓客户端，可连接任意自托管实例。
所有规格（spec）和决策（ADR）都记录在这里；代码与文档不一致时，以修正后的文档为准再改代码。

| 目录 | 内容 |
|---|---|
| [mistakes.md](mistakes.md) | 错题本。**开工前先读与任务相关的条目**，犯错后补充（不重复） |
| [adr/](adr/README.md) | 架构决策记录：做了什么选择、为什么、放弃了什么 |
| [spec/](spec/) | 规格：架构、功能清单、接口契约、UI、性能、安全、测试、发布 |
| [dev/](dev/setup.md) | 本地开发环境：SDK、模拟器、测试实例 |

## Spec 列表

- [architecture.md](spec/architecture.md) — 模块划分、数据流、依赖注入、导航、如何新增页面
- [features.md](spec/features.md) — 网页端功能 → App 页面映射与进度
- [api.md](spec/api.md) — App 使用的 DaMail 接口、认证、错误、SSE
- [ui.md](spec/ui.md) — 界面规范（miuix、文案、图标、状态页）
- [performance.md](spec/performance.md) — 性能规则
- [security.md](spec/security.md) — 邮件渲染、链接、存储安全
- [testing.md](spec/testing.md) — 测试策略与测试环境
- [release.md](spec/release.md) — 版本号、签名、CI/CD、F-Droid

## 文档规则

1. **不写任何个人信息**：不出现真实实例地址、用户名、邮箱、API Key、本机路径。示例统一用
   `mail.example.com`、`alice@example.com`。测试数据一律合成。
2. 新决策写 ADR（编号递增，模板见 [adr/README.md](adr/README.md)），被推翻时新建 ADR 并把旧的标记为 Superseded。
3. 规格变化与代码改动在同一个提交里更新。
4. 面向用户的文档（根目录 `README.md`、`CHANGELOG.md`、本索引）以英文为默认，中文版放在同名的 `.zh-CN.md`，开头互相链接，改一份必须同时改另一份；
   其余文档（规格、ADR、错题本、开发环境说明）用中文。代码标识符、接口路径保持原样。
