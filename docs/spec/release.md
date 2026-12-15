# 发布

## 版本号
- `app/build.gradle.kts` 里的 `versionName`（语义化版本）和 `versionCode`（整数，单调递增）写成字面量（F-Droid 读取）。
- 发版：改这两个值 → 在 `CHANGELOG.md` 写本版说明 → 在 `fastlane/metadata/android/*/changelogs/<versionCode>.txt` 写简短说明 → 提交 → 打 tag `vX.Y.Z`。

## CI（`.github/workflows/ci.yml`）
PR 与推送到 main/dev 时：格式检查（spotless）→ Android Lint → 单元测试 → `assembleDebug` 与未签名 `assembleRelease`。
失败时上传 lint 与测试报告。

## 发布（`.github/workflows/release.yml`）
推送 `v*` tag 时：
1. 校验 tag 与 `versionName` 一致。
2. 从 Secrets 还原 keystore，构建签名的 release APK。
3. 生成 SHA-256，从 `CHANGELOG.md` 截取本版说明，创建 GitHub Release 并上传 APK。

需要的仓库 Secrets：

| 名称 | 内容 |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | `base64 -w0 release.jks` 的输出 |
| `RELEASE_KEYSTORE_PASSWORD` | keystore 密码 |
| `RELEASE_KEY_ALIAS` | 密钥别名 |
| `RELEASE_KEY_PASSWORD` | 密钥密码 |

生成密钥（只做一次，离线备份）：
```bash
keytool -genkeypair -v -keystore release.jks -alias damail -keyalg RSA -keysize 4096 -validity 12000
```

## F-Droid（ADR 0009）
- 元数据在 `fastlane/metadata/android/{en-US,zh-CN}/`。
- 提交到 fdroiddata 时使用 `Binaries:` 指向 GitHub Release 的 APK，开启可复现构建校验。
- 发版前本地自检可复现：同一提交在干净目录构建两次未签名 APK，`apksigner`/`diffoscope` 比较应一致。

## 崩溃报告与隐私（ADR XXXX）
- 崩溃报告只在用户同意后发送（默认每次询问），发往 `app/build.gradle.kts` 里的 DSN（公钥，只能写入事件）。F-Droid 构建使用同一个 DSN；
  这不构成 Tracking 反特性，因为没有任何未经同意的上传。想完全关闭：`-Pdamail.crashDsn=`（空值）。
- 发布包 R8 保留 `SourceFile`/`LineNumberTable`，栈用同一版本的 `mapping.txt` 还原（`app/build/outputs/mapping/release/mapping.txt`，
  **待办**：发布工作流把它作为附件上传；GlitchTip 上的符号化也未做）。
- 发布前检查：release 包里没有 `Crash now (debug)`、`Synthetic test crash`（`unzip -p app-release-unsigned.apk 'classes*.dex' | grep -c …` 应为 0）。

## Baseline Profile（待办）
新增 `:baselineprofile` 模块（需要模拟器），覆盖冷启动、收件箱滚动、打开会话。生成的 `baseline-prof.txt` 提交到仓库。
