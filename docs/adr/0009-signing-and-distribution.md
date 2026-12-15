# 0009 签名与分发：GitHub Releases + F-Droid

- 状态：Accepted
- 日期：2026-12-14

## 背景
安卓只安装签名过的 APK，并且升级要求签名一致。发布渠道选择 GitHub Releases 和 F-Droid。

## 决策
- **发版密钥自己保管**：本地用 `keytool` 生成一次（RSA 4096，有效期 30 年以上），离线备份至少两份；
  CI 通过 GitHub Secrets 获得（base64 后的 keystore 与密码），只在 release 工作流里使用。
- 签名方案 v2 + v3，不用 v1（minSdk 31）。
- **F-Droid 走可复现构建**：F-Droid 用相同源码构建出未签名 APK，与我们发布的 APK 去掉签名后比对，
  一致时直接分发我们签名的 APK。这样两个渠道签名相同，用户可以互相覆盖升级。要求：
  - 不嵌入依赖信息块（`dependenciesInfo { includeInApk = false }`）
  - 版本号写成字面量（F-Droid 读取 `app/build.gradle.kts` 的 `versionCode`/`versionName`）
  - 构建不依赖时间戳、主机名、绝对路径；固定 JDK 与构建工具版本
  - 所有依赖开源，无 Google 专有库
  - 元数据放 `fastlane/metadata/android/<locale>/`
- debug 包用 debug 签名，包名后缀 `.debug`，可与正式版共存。
- App 没有原生代码，只发一个通用 APK，不拆 ABI。

## 放弃的方案
- **Google Play App Signing**：只有上架 Play 时才需要；Play 外分发的签名会不一致。
- **云 KMS/HSM 签名**：对本项目过重。

## 影响
发布流程见 [release.md](../spec/release.md)。F-Droid 渠道的调整见 [0025](0025-fdroid-channels.md)：先自建源，官方 F-Droid 满足收录条件后再提交。
