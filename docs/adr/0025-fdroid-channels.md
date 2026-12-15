# 0025 开源商店渠道：自建 F-Droid 源 + Obtainium，满足条件后再上官方 F-Droid

- 状态：Accepted
- 日期：2026-12-14

## 背景
ADR 0009 计划首发即上官方 F-Droid。上架前核对收录政策：
- 官方 F-Droid 要求应用公开开发满 6 个月（例外：已有用户、作者已在 F-Droid 维护其他应用、活动专用）。本仓库 2026-12 才公开。
- IzzyOnDroid 明确拒绝由生成式 AI 参与编写的应用，以及接入 LLM 服务的应用（本 App 有 AI 助手）。

## 决策
- **自建 F-Droid 源**，托管在 GitHub Pages：`https://linusxiong.github.io/DaMail_Android/repo`。
  - 发布工作流在每个正式版标签（不含 `-`）上，用 `tools/fdroid/build-repo.sh` 把同一个已签名 APK 与 fastlane 元数据生成为签名索引并部署。
  - 源里的 APK 就是 GitHub Release 的 APK，签名相同，两个渠道可以互相覆盖升级。源只保留最新版本。
  - 索引签名密钥与发版密钥分开：`repokey`，RSA 4096；指纹 `cc22c5297dcb4f582981e379476f2c96eaa120f028cfc00dcfe65142e6c0d3ed`。
    换密钥等于换源，用户要重新添加，所以和发版密钥一样离线备份。
- **Obtainium**：直接跟踪 GitHub Releases，README 提供一键添加链接。
- **官方 F-Droid**：配方 `tools/fdroid/app.damail.android.yml` 已在本地 `fdroid build` 验证通过，满 6 个月（约 2027-06）后提交合并请求。
- 不提交 IzzyOnDroid（政策不允许）。

## 放弃的方案
- **现在就提官方 F-Droid**：大概率被搁置到满 6 个月，期间合并请求要跟着每个版本更新。
- **只放 Obtainium**：F-Droid 系客户端（F-Droid、Droid-ify、Neo Store）的用户没法用熟悉的方式安装和自动更新。

## 影响
- 新增 GitHub Secrets：`FDROID_REPO_KEYSTORE_BASE64`、`FDROID_REPO_KEYSTORE_PASSWORD`。
- Pages 环境 `github-pages` 放行 `v*` 标签部署。
- ADR 0009 中「F-Droid 走可复现构建」留到提交官方 F-Droid 时再做。
