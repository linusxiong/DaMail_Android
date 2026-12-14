# 0005 账号密码会话登录，退出只清本机

- 状态：Accepted
- 日期：2026-12-14

## 背景
DaMail 有三种凭证：网页会话 Cookie（全部权限，含 `admin`）、API Key（`dm_` 前缀，权限可选，不能访问
`/api/admin`）、MCP OAuth（给第三方 Agent）。App 需要和网页一样的能力，并且能连任意实例。

## 决策
- App 登录：实例地址 + 用户名 + 密码 → `POST /api/auth/login` → 保存 `dm_session` Cookie（30 天）。
- 每个请求带 `x-damail: 1`（服务端的 CSRF 校验，非 GET 必需）和 `x-damail-locale`。
- 收到 401 时回到登录页，保留上次的地址和用户名。
- 实例没有初始化（`needsSetup`）时提示去网页完成初始化，App 不做初始化流程。
- **退出登录只清本机**：清 Cookie、会话和缓存，不调用 `/api/auth/logout`，因为后者会让所有设备（包括网页）一起下线。
- Cookie 存在应用私有 DataStore 里，禁止备份和设备迁移（`data_extraction_rules.xml`）。minSdk 31 的设备都有文件级加密。

## 放弃的方案
- **API Key 登录**：拿不到 `/api/admin` 下的接口（助手、联系人、发件人图标、报告设置等）。
- **服务端退出**：影响其他设备，用户明确要求只退出本机。
