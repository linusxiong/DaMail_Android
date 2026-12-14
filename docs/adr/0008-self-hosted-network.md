# 0008 自托管网络：允许 http，信任用户证书

- 状态：Accepted
- 日期：2026-12-14

## 决策
- 允许明文 http：不少实例部署在局域网或 VPN（如 Tailscale）内。登录页对 http 地址显示「未加密」标记。
- 信任系统证书和**用户安装的证书**，支持私有 CA。
- 地址规范化：用户只输入主机名时补 `https://`，去掉查询和片段，保留路径前缀（反向代理子路径）。
- Retrofit 使用占位 baseUrl `http://damail.invalid/`，由拦截器改写为当前实例地址，因此切换实例不需要重建客户端。

## 影响
见 `app/src/main/res/xml/network_security_config.xml` 与 `core/network/.../ServerUrl.kt`。
