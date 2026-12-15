# 发布

## 版本号
- `app/build.gradle.kts` 里的 `versionName`（语义化版本）和 `versionCode`（整数，单调递增）写成字面量（F-Droid 读取）。
- `versionCode = 主版本 × 10000 + 次版本 × 100 + 修订号`（1.0.0 → 10000，1.2.3 → 10203），保证单调递增且一眼能对上版本号。
- 发版：改这两个值 → 在 `CHANGELOG.md` 写本版说明 → 在 `fastlane/metadata/android/*/changelogs/<versionCode>.txt` 写简短说明 → 提交 → 打 tag `vX.Y.Z`。

## CI（`.github/workflows/ci.yml`）
PR 与推送到 main/dev 时：格式检查（spotless）→ Android Lint → 单元测试 → `assembleDebug` 与未签名 `assembleRelease`。
失败时上传 lint 与测试报告。

## 发布（`.github/workflows/release.yml`）
推送 `v*` tag 时：
1. 校验 tag 与 `versionName` 一致。
2. 从 Secrets 还原 keystore，构建签名的 release APK。
3. 生成 SHA-256，从 `CHANGELOG.md` 截取本版说明，创建 GitHub Release 并上传 APK。
4. 正式版（tag 不含 `-`）再生成自建 F-Droid 源并部署到 GitHub Pages（见下文 F-Droid）。

CI 和发布流程都在 `assembleRelease` 之后运行 `tools/check-release-signatures.py <apk> <mapping.txt>`：逐个检查 Retrofit 方法的
泛型签名，R8 把其中的类型改成 `Object` 就失败（这类问题只在 release 包出现，单元测试和调试版都发现不了）。

发版前手动检查：release 包装到模拟器（本地测试实例），走一遍登录、列表批量操作（已读、加星、归档）、阅读页操作、概览、设置。

需要的仓库 Secrets：

| 名称 | 内容 |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | `base64 -w0 release.jks` 的输出 |
| `RELEASE_KEYSTORE_PASSWORD` | keystore 密码 |
| `RELEASE_KEY_ALIAS` | 密钥别名 |
| `RELEASE_KEY_PASSWORD` | 密钥密码 |
| `FDROID_REPO_KEYSTORE_BASE64` | F-Droid 源索引签名 keystore 的 base64 |
| `FDROID_REPO_KEYSTORE_PASSWORD` | 它的密码（store 与 key 相同） |

生成密钥（只做一次，离线备份）：
```bash
keytool -genkeypair -v -keystore release.jks -alias damail -keyalg RSA -keysize 4096 -validity 12000
```

## 崩溃报告与隐私（ADR 0024）
- 崩溃报告只在用户同意后发送（默认每次询问），发往 `app/build.gradle.kts` 里的 DSN（公钥，只能写入事件）。F-Droid 构建使用同一个 DSN；
  这不构成 Tracking 反特性，因为没有任何未经同意的上传。想完全关闭：`-Pdamail.crashDsn=`（空值）。
- 发布包 R8 保留 `SourceFile`/`LineNumberTable`，栈用同一版本的 `mapping.txt` 还原（`app/build/outputs/mapping/release/mapping.txt`，
  **待办**：发布工作流把它作为附件上传；GlitchTip 上的符号化也未做）。
- 发布前检查：release 包里没有 `Crash now (debug)`、`Synthetic test crash`（`unzip -p app-release-unsigned.apk 'classes*.dex' | grep -c …` 应为 0）。

## Baseline Profile（待办）
新增 `:baselineprofile` 模块（需要模拟器），覆盖冷启动、收件箱滚动、打开会话。生成的 `baseline-prof.txt` 提交到仓库。

## F-Droid（ADR 0009、0025）
### 自建源（当前）
- 地址：`https://linusxiong.github.io/DaMail_Android/repo`，指纹见 ADR 0025。在 F-Droid / Droid-ify / Neo Store 里添加。
- 发布工作流的 `fdroid-repo` 与 `pages` 两个任务：正式版标签（不含 `-`）发布 GitHub Release 后，`tools/fdroid/build-repo.sh`
  用同一个 APK、fastlane 元数据和 `fdroidserver` 生成签名索引，部署到 GitHub Pages。源只保留最新版本。
- 索引签名密钥：GitHub Secrets `FDROID_REPO_KEYSTORE_BASE64`、`FDROID_REPO_KEYSTORE_PASSWORD`（PKCS12，别名 `repokey`）。
  本地预览：设置同名环境变量（`FDROID_REPO_KEYSTORE` 指向文件）、`FDROID_REPO_URL`、`ANDROID_HOME`，执行
  `tools/fdroid/build-repo.sh <已签名 apk> <输出目录>`。
- 每版说明来自 `fastlane/metadata/android/<语言>/changelogs/<versionCode>.txt`，图标来自 `en-US/images/icon.png`。

### 官方 F-Droid（满 6 个月公开开发后，约 2027-06）
- 构建配方：`tools/fdroid/app.damail.android.yml`，本地 `fdroid build -l app.damail.android` 已验证通过（产物约 5.9 MB）。
- 提交前：`commit` 改成标签对应的完整提交哈希（fdroiddata 不接受标签名）；合并请求标题 `New app: DaMail`，按 fdroiddata 的
  `Default.md` 模板逐项勾选；fork 必须公开。
- 默认由 F-Droid 自行构建并用它的密钥签名，与 GitHub Release 的安装包签名不同，不能互相覆盖安装；想共用签名需开启可复现构建
  （`Binaries:` 指向 GitHub Release 的 APK，同一提交在干净目录构建两次未签名 APK 应一致）。
- `UpdateCheckMode: Tags` + `AutoUpdateMode: Version`：上架后推送新的 `vX.Y.Z` 标签，F-Droid 自动构建新版本。
- 配方里的 `scandelete: build-logic/build`：F-Droid 先跑 `gradle clean`，会顺带编译 `build-logic` 这个 included build，留下的 class/jar
  被扫描器当成预编译二进制（它只自动清 `buildSrc/build`）。
- IzzyOnDroid 不收由生成式 AI 参与编写或接入 LLM 的应用，不提交。
