# 0027 应用内更新：读自建 F-Droid 源，交给系统安装器

- 状态：Accepted
- 日期：2026-12-15

## 背景
从 GitHub Releases 直接下载 APK 安装的用户收不到更新提醒，只能自己回去看。F-Droid 客户端和 Obtainium 的用户已经有自己的更新渠道，
应用内更新不能和它们冲突。

## 决策
- **来源：自建 F-Droid 源的 `index-v2.json`**（ADR 0025），也就是 F-Droid 客户端读的那个文件，APK 从源里下载。
  索引里每个版本都有 `versionCode`、文件名、SHA-256、大小、最低 SDK、签名证书指纹，还有来自 fastlane 的中英文简短更新说明。
  源里的 APK 就是 GitHub Release 的那个，签名相同，所以应用内更新、F-Droid 客户端、Obtainium、手动下载可以互相覆盖升级。
- **信任根在签名，不在索引**：构建时写入发版证书的 SHA-256（`BuildConfig.UPDATE_SIGNER`，默认是正式发版密钥的指纹
  `564338bd…3004`）。
  - 只有已安装的应用本身用这个证书签名（`PackageManager.hasSigningCertificate`）时才启用更新；调试版、官方 F-Droid 构建（F-Droid 的密钥）、
    别人用自己密钥构建的版本都不显示。
  - 索引里只取签名指纹相同、`minSdkVersion` 不高于本机的版本。文件名只能是 `[A-Za-z0-9._-]+.apk`，按索引地址解析，必须同协议、同主机、同端口。
  - 下载后先核对大小和 SHA-256，再用 `getPackageArchiveInfo` 核对包名、`versionCode` 和签名证书，任何一项不符就删除文件。
  - 最后由系统安装器再检查一次签名（覆盖安装必须同签名），所以即使索引被篡改，也装不上别的签名的 APK。
- **安装：`PackageInstaller` 会话**，不走已弃用的 `ACTION_INSTALL_PACKAGE`，也不用 FileProvider。
  - 需要 `REQUEST_INSTALL_PACKAGES` 权限。首次安装时，系统的确认界面会自己引导用户打开「安装未知应用」。
  - 每次更新都由用户在系统界面确认，不申请 `UPDATE_PACKAGES_WITHOUT_USER_ACTION`：静默更新会让应用突然退出，用户看不出发生了什么。
  - 会话结果发给一个不导出的接收器（显式的可变 `PendingIntent`）。系统要求确认时，接收器启动系统给的确认界面；启动前确认这个嵌套 Intent
    不指向本应用、不带 URI 授权、没有 selector（android/skills intent-security）。
- **自动检查**：应用回到前台时检查，成功检查后 24 小时内不再检查，失败后 1 小时内不重试。发现新版本时弹一次对话框，每个版本只弹一次；
  关于页一直显示可以更新，设置页「关于」一行显示新版本号。
  - 开关默认值看安装来源：由非系统应用（F-Droid 客户端、Droid-ify、Neo Store、Obtainium 等）安装的，默认关闭，因为那个应用已经在管更新；
    从浏览器或文件管理器侧载（系统安装器）、adb、或者本应用自己更新过的，默认打开。用户拨过开关后以用户的选择为准。
  - 「安装来源」用 `getInstallSourceInfo().installingPackageName`，再看它是否带 `FLAG_SYSTEM`；安装本应用的那个应用总是可见，不需要 `<queries>`。
- **请求**：专用的 OkHttp 客户端，不带会话 Cookie、服务令牌头、实例地址改写；索引最多读 1 MB。下载放在应用缓存 `cache/updates/`，只保留一个文件，
  启动时删除已经装上的版本。
- **官方 F-Droid 构建**：构建配方传 `-Pdamail.updateIndex=`（空），整个功能关闭；它用 F-Droid 的密钥签名，本来也不会启用。
  F-Droid 的收录政策要求自更新必须是用户主动开启并说明会绕过 F-Droid 的检查；关闭最简单。

## 放弃的方案
- **GitHub Releases API（`/releases/latest`）**：未认证每个 IP 每小时 60 次（共享出口的网络会撞上），更新说明是 CHANGELOG 的 Markdown 且只有中文，
  也和 F-Droid 客户端不是同一个来源。资源里虽有 `digest` 字段，但签名指纹要自己再算。
- **校验索引的 JAR 签名（`entry.jar`）**：要实现 F-Droid 的索引签名校验，代码量大；APK 签名已经固定，篡改索引得不到任何东西。
- **`DownloadManager`**：进度、重定向、校验都不好控制，还会在通知栏留下记录；6 MB 的文件在应用作用域里下载足够。
- **WorkManager 每日后台检查并发通知**：需要额外的通知渠道和权限文案；应用每天都会被打开，前台检查已经够及时。
- **镜像或国内加速**：没有可信的镜像，先不做。GitHub Pages 访问不了时自动检查静默失败，一小时后再试。

## 影响
- `feature:settings` 的 `update` 包：`AppUpdater`（状态机）、`UpdateNetwork`、`UpdateIndex`、`AndroidUpdatePlatform`、`UpdateInstallReceiver`、
  `UpdateStore`（DataStore 文件 `updates`）、`UpdatePrompt`（`MainScreen`）、关于页的 `AppUpdateCard`。
- `app/build.gradle.kts`：`damail.updateIndex`、`damail.updateSigner` 两个 Gradle 属性，写进 `BuildConfig`；`DamailApplication` 在图里登记 `UpdateConfig`。
- 清单多了 `REQUEST_INSTALL_PACKAGES`。官方 F-Droid 构建也带着这个权限（功能是关的），F-Droid 页面上会显示「安装应用」权限。
- 发布流程不变：GitHub Pages 的源更新后，应用内就能看到新版本。Pages 部署失败时应用内也看不到新版本，这和 F-Droid 客户端一致。
- 换发版密钥时：新 APK 用 v3 轮换（旧证书留在签名历史里），旧版本的应用照样认它；只改指纹不轮换，旧版本将无法应用内更新。
