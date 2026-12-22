# 发布

## 版本号
- `app/build.gradle.kts` 里的 `versionName`（语义化版本）和 `versionCode`（整数，单调递增）写成字面量（F-Droid 读取）。
- `versionCode = 主版本 × 10000 + 次版本 × 100 + 修订号`（1.0.0 → 10000，1.2.3 → 10203），保证单调递增且一眼能对上版本号。
- 发版：改这两个值 → 在 `CHANGELOG.md`（英文，GitHub Release 的说明取自它）和 `CHANGELOG.zh-CN.md`（中文）写本版说明 → 在 `fastlane/metadata/android/*/changelogs/<versionCode>.txt` 写简短说明 → 提交 → 打 tag `vX.Y.Z`。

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

界面有变化时重拍截图：模拟器（1216×2640）、release 包、`seed_showcase.py` 的合成邮件、演示模式状态栏，中英文各 6 张，放进 `fastlane/metadata/android/*/images/phoneScreenshots/`（README 也用它们）。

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

## Baseline Profile 与 Startup Profile
- 两个文本文件，提交到仓库：`app/src/main/baselineProfiles/baseline-prof.txt`（系统提前编译的方法）和 `startup-prof.txt`（冷启动用到的代码，R8 把它们排进第一个 dex）。
  AGP 在每次构建里自己合并、按 R8 的混淆结果改名、打进 `assets/dexopt/`；不需要插件、测试模块或新依赖，也不影响 F-Droid 构建：同一份输入重复构建，
  APK 逐字节相同（2026-12-21 用占位规则验证）。库自带的规则本来就在里面，这两个文件补上应用自己的代码和实际走到的库代码。
- 生成（Android 13+ 的设备，不用 root，本地测试实例）：`tools/perf/baseline-profile.py`。它构建不混淆的 `perf` 包（`-Pdamail.unminified=true`）覆盖安装，
  录冷启动，再录一遍操作：命令行给步骤（语法同 `frames.py`），或者不给步骤、手动操作完按回车。至少走到：收件箱滚动、分类切换、打开和关闭会话、上一封和下一封、
  四个标签页及其滚动、写信页、助手对话、搜索、底部弹层。录完重新装回普通 `perf` 包。
- 什么时候重录：每个次版本发布前，或界面有大改动之后。规则过时不会出错，只是失效的那几行不起作用。
- 什么时候生效：从 F-Droid 源、GitHub 或应用内更新安装时，系统不会当场编译；`profileinstaller` 在首次启动后写入配置文件，等系统下一次空闲优化（通常是当晚充电时）才编译。
  Startup Profile 的 dex 排列从第一次启动就有效。

## 应用内更新（ADR 0027）
- 正式版读自建 F-Droid 源的 `index-v2.json`，所以**新版本在 GitHub Pages 部署完成后才会出现在应用里**；Pages 部署失败要重跑 `fdroid-repo`/`pages` 两个任务。
- 每版的 `fastlane/metadata/android/<语言>/changelogs/<versionCode>.txt` 就是应用里「新版本」对话框和关于页显示的说明：写短、写给用户看。
- Gradle 属性：`damail.updateIndex`（索引地址，空值关闭功能）、`damail.updateSigner`（发版证书 SHA-256）。换发版密钥要用 v3 密钥轮换，否则旧版本无法应用内更新。
- 端到端验证（不碰正式密钥）：用一次性测试密钥签两个 release 包（版本号临时加一的那个用 Edit 改、构建后改回，不要用 `git checkout` 还原——文件里可能有未提交的改动），
  `-Pdamail.updateIndex=http://127.0.0.1:18990/repo/index-v2.json -Pdamail.updateSigner=<测试证书指纹>`；在电脑上放一个手写的 `index-v2.json` 和新包，
  `python3 -m http.server 18990`，设备上 `adb reverse tcp:18990 tcp:18990`。装旧包、登录测试实例，等自动检查弹窗。Pixel 上 Play Protect 对没见过的包要求扫描，
  「不扫描直接安装」要指纹验证（需要机主操作）；不要选「扫描」，那会把测试包上传给 Google。测完卸载测试包（它的签名会挡住以后安装正式版）。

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
- 配方里的 `gradleprops: damail.updateIndex=` 关闭应用内更新（ADR 0027）：F-Droid 构建由 F-Droid 签名，更新交给 F-Droid 客户端；收录政策要求自更新必须是用户主动开启。
- 配方里的 `scandelete: build-logic/build`：F-Droid 先跑 `gradle clean`，会顺带编译 `build-logic` 这个 included build，留下的 class/jar
  被扫描器当成预编译二进制（它只自动清 `buildSrc/build`）。
- IzzyOnDroid 不收由生成式 AI 参与编写或接入 LLM 的应用，不提交。
