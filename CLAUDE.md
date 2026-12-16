# DaMail Android — 代理工作说明

DaMail（自托管多邮箱聚合服务）的原生安卓客户端。Kotlin + Jetpack Compose + miuix，多模块，手动 DI。

## 开工前必读
1. [docs/mistakes.md](docs/mistakes.md) 中与任务相关的分类。**犯错后补一条，不要重复。**
2. [docs/spec/architecture.md](docs/spec/architecture.md) 与任务相关的 spec / ADR（索引：[docs/README.md](docs/README.md)）。
3. 开发某个领域前，先读 android/skills（https://github.com/android/skills）中的相关技能：
   Compose 性能 `jetpack-compose/jetpack-compose-performance`、`system/edge-to-edge`、
   `navigation/navigation-3`（miuix-nav 概念相同）、`security/android-intent-security`、
   `security/android-permissions-security`、`testing/testing-setup`、`build-system/agp/agp-9-upgrade`、`performance/r8-analyzer`。

## 硬性规则
- **界面简洁，不写解释性文字**（docs/spec/ui.md）。只用 miuix 组件。
- **不泄露个人信息**：代码、文档、提交、测试数据中不出现真实实例地址、用户名、邮箱、Key。示例用 `mail.example.com`。
- 真实实例（仓库根目录 `.env`）**只读**：只发 GET，只看字段结构，不把内容写进任何文件。写操作只在本地测试实例验证。
- 新依赖先在 ADR 0003 登记理由；不引入专有库（F-Droid）。
- 并行开发时只改自己负责的模块和文件；共享文件（`Route.kt`、`DamailIcons.kt`、`libs.versions.toml`、`core:ui` 字符串）只追加。
- 规格与决策变化写进 docs（同一提交）。提交信息用 Conventional Commits。
- 面向用户的文档（`README.md`、`CHANGELOG.md`、`docs/README.md`）英文为默认，中文版是同名 `.zh-CN.md`，两份同时改；其余文档用中文。

## 常用命令
多个 worktree 并行开发时，构建一律用 `tools/gradlew-locked`（全机一把锁，复用同一个 Gradle 守护进程，避免内存耗尽）。
```bash
tools/gradlew-locked :feature:<x>:compileDebugKotlin
./gradlew assembleDebug
./gradlew :feature:<x>:compileDebugKotlin     # 只编译自己的模块（并行开发时优先用）
./gradlew testDebugUnitTest lint spotlessCheck
tools/testenv/up.sh && python3 tools/testenv/seed.py   # 本地测试实例
```
