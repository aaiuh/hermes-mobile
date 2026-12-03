# 安全策略

## 报告安全问题

请**不要**公开提交 Issue。用以下任一方式私下联系：

- GitHub Security Advisories（仓库 Security 标签页 → Report a vulnerability）
- 或发邮件给维护者（见 GitHub 个人主页）

请在报告中说明：影响版本、复现步骤、影响范围（例如「可在同网段嗅探口令」）。收到后会尽快确认与修复，并在 Release 说明中致谢（如果愿意具名）。

## 支持的版本

只对**当前发布版本**提供安全修复。旧版本不再维护安装包，请升级到最新版。

## 安全设计说明

### 凭据存储

- Android 8.0+（minSdk 26）：登录口令用系统 Keystore 内的 AES-GCM 密钥加密后保存，密钥不出 TEE
- 加密失败**不会降级为明文**：本次拒绝保存并提示用户重新输入
- 登录态 cookie 视为凭据，与口令同级加密；解密失败/校验失败即丢弃并要求重新登录
- 启动优先用 cookie 免口令恢复；cookie 过期则回到登录页（不会静默失败）
- 密文校验失败（GCM 认证失败，可能被篡改）与密钥失效分开处理，前者会清空凭据并提示

### 传输

- 允许明文 HTTP，用于直连局域网网关
- 应用会对「`http://` + 非私网地址」提示风险；公网访问请使用 HTTPS 或隧道（Tailscale/WireGuard）
- 本应用不内置任何服务器地址、令牌或证书

### 组件暴露

- `LoginActivity`（启动入口）与 `MainActivity`（`text/plain` 分享入口）必须导出
- 两者都不读取外部传入的服务器地址或凭据：前者完全不读 Intent，后者只取 `EXTRA_TEXT` 作为待发文本

### 数据

- 仅申请 `INTERNET`、`ACCESS_NETWORK_STATE`、`ACCESS_LOCAL_NETWORK`
- `allowBackup=false`，应用数据不参与系统备份
- 会话内容与草稿只保存在应用私有目录，不上传
