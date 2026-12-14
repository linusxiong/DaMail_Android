# 0002 平台基线：minSdk 31、targetSdk 37、AGP 9、JDK 21

- 状态：Accepted
- 日期：2026-12-14

## 决策
| 项 | 值 | 位置 |
|---|---|---|
| minSdk | 31（Android 12） | `build-logic/.../ProjectExtensions.kt` 的 `Sdk` |
| compileSdk / targetSdk | 37.2 / 37 | 同上，与 miuix 一致 |
| AGP | 9.x，使用内置 Kotlin（不应用 `kotlin-android` 插件） | `gradle/libs.versions.toml` |
| Kotlin | 2.5.x | 同上 |
| Gradle | 9.9.x，Wrapper 带 `distributionSha256Sum` | `gradle/wrapper` |
| JDK | 字节码目标 21；CI 固定 Temurin 21；本地可以用更高版本 JDK 运行 Gradle | `Sdk.JAVA` |

minSdk 31 带来的便利：系统自带 Monet 取色与启动画面、`PendingIntent` 可变性约束统一、无需大量兼容分支。
Android 13 以下没有系统的单应用语言设置：App 语言在这些版本上跟随系统。

## 影响
- 修改 SDK 级别需要新 ADR。
- AGP 9 的新 DSL：不使用 `applicationVariants`、`kotlinOptions`；Kotlin 编译选项写在 `kotlin { compilerOptions { } }`。
  升级 AGP 前先读 android/skills 的 `agp-9-upgrade`。
