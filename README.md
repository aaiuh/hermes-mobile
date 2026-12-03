# Hermes Mobile

Hermes Agent 的安卓原生客户端。一个 APK，连上你自己的 Hermes 网关，就能在手机上收发消息、审批命令、管理会话与定时任务。

界面全部原生绘制，不依赖 WebView；只使用网关公开的 HTTP / WebSocket 接口，不需要在服务端安装任何插件。

- 包名：`app.hermesmobile`
- 体积：约 210 KB（零第三方依赖，仅用系统 API）
- 最低系统：Android 8.0（API 26）

---

## 安装与登录

1. 安装 `dist/` 下的 APK（或从 Releases 下载最新版），需要 Android 8.0 及以上。
2. 填写**服务器地址**：
   - 局域网：`http://<网关内网 IP>:9120`
   - 带路径：`http://<网关内网 IP>:9120/hermes-agent`
   - 公网：`https://<你的域名>/hermes-agent`
   - 协议要写全，纯 HTTP 必须显式写 `http://`
3. 填写网关的登录账号与密码，登录后进入会话列表。

登录态保存在本机，下次打开直接回到上次的 bot 与会话。换服务器或退出登录在侧栏齿轮里。

> 网关若只监听本机地址，手机无法直连；需要开放监听或使用 HTTPS 反代。

---

## 功能

### 会话

- 多机器人（profile）切换，每个 bot 有独立会话列表
- 侧栏三段与会话列表同源：**最近会话 / 定时任务 / 消息平台**
- 置顶（固定排在列表最上方）、重命名、归档、导出 Markdown、删除
- 已归档折叠区：可展开查看、恢复、删除
- 服务端全文搜索（覆盖全部历史），输入即时本地过滤兜底
- 未读圆点、单条已读、全部已读
- 启动自动回到上次的会话（每个 bot 各自记住）

### 对话

- 流式输出，思考过程可折叠、可关闭
- Markdown：标题、粗斜体、列表、表格、任务列表、引用、分隔线、代码块
- 代码块点击复制；链接点击打开浏览器，长按复制 URL
- 长按任意消息：复制 / 引用回复 / 朗读
- 图片与文件附件，发送前可全屏预览，已发送的图片点开看大图
- 发送队列：插队、编辑、删除，落盘保存，重开仍在
- 回合进行中可立即中断；断线自动重连并补齐消息

### 审批与卡片

- 审批卡：本次允许 / 本会话允许 / 永久允许 / 拒绝，选项按服务端返回渲染
- 提问卡、任务进度卡
- 完成提示音、审批提示音（设置里可关）
- 不在当前会话时也会弹出提醒，选项直接可用

### 定时任务

- 按任务列出（名称 / 调度 / 启用状态），点击查看最近一次执行
- 长按：暂停、启用、立即运行、删除

### 模型与统计

- 底部显示当前模型，可搜索、刷新目录、切换模型
- 推理强度八档，按回合生效
- 统计条：轮次、步数、token 用量与缓存命中、上下文占用，点击看明细

### 设置与手势

| 设置项 | 说明 |
|---|---|
| 思考过程 | 显示 / 隐藏 |
| Markdown | 开 / 关 |
| 主题 | 深色 / 浅色 |
| 字号 | 小 / 标准 / 大 |
| 完成提示音 | 开 / 关（同时控制审批提示音） |
| 常用语 | 自定义快捷短语 |

| 手势 | 效果 |
|---|---|
| 顶栏标题单击 | 回到最新消息 |
| 顶栏标题双击 | 刷新会话并跳到最新 |
| 左上圆钮 | 打开侧栏 |
| 长按消息 | 复制 / 引用 / 朗读 |
| 长按会话 | 重命名 / 置顶 / 归档 / 导出 / 删除 |
| 长按定时任务 | 暂停 / 启用 / 立即运行 / 删除 |

---

## 构建

零 Gradle 构建，只用 `aapt2 + javac + d8 + apksigner`。

```bash
export ANDROID_HOME=/path/to/android-sdk        # 需要 build-tools 与 platforms
cd android
VERSION=1.0 bash build.sh                       # 产物：build/android/Hermes-1.0.apk
```

- `HERMES_DIST=<目录>` 可额外拷一份产物
- 首次构建若没有签名文件会自动生成，但自签名与已装应用不一致时需要先卸载
- 升级版本：改 `android/AndroidManifest.xml` 的 `versionCode`（递增）与 `versionName`

### 离线自测

`host/ProtocolTest.java` 会在本地起一个最小的 HTTP / WebSocket 服务，验证协议层（JSON 编解码、HTTP 请求与 Cookie、PATCH 兜底、WebSocket 握手/分片/关闭、Markdown 解析），不依赖真实网关：

```bash
javac -d build/host $(find core/src host -name '*.java')
java -cp build/host ProtocolTest
```

---

## 目录结构

```
android/   界面层：Activity、侧栏/任务卡/定时任务组件、弹窗、Markdown 渲染、构建脚本与资源
core/      协议层：HTTP / WebSocket / JSON / Markdown 解析，纯 Java
host/      JVM 端到端探针（含离线协议自测），无需模拟器
scripts/   verify-apk.sh（出包校验）、release.sh（发版+清理旧版本）
.github/   CI（编译 / 自测 / 验签）与 CodeQL 扫描
dist/      发布产物
```

---

## 接口

| 用途 | 接口 |
|---|---|
| 登录 | `POST /api/auth/providers` → `POST /auth/password-login`（cookie） |
| WebSocket | `POST /api/auth/ws-ticket` → `wss://…/api/ws?ticket=…` |
| 会话 | `session.create` / `session.resume` / `prompt.submit` / `session.interrupt` |
| 事件 | `message.delta`、`reasoning.delta`、`approval.request`、`clarify.request`、`todo.updated` |
| 回包 | `approval.respond`、`clarify.respond`（均带 profile 路由） |
| 侧栏 | `GET /api/profiles/sessions/sidebar`、`session.list` |
| 定时任务 | `GET /api/cron/jobs`、`POST /api/cron/jobs/{id}/pause|resume|trigger`、`DELETE /api/cron/jobs/{id}` |
| 模型 | `GET /api/model/info`、`GET /api/model/options`、`POST /api/model/set` |

---

## 安全与隐私

### 权限与数据

- 仅申请 `INTERNET`、`ACCESS_NETWORK_STATE`、`ACCESS_LOCAL_NETWORK`（Android 16+ 局域网直连所需），不申请存储、相机、麦克风、定位
- 会话内容与草稿只保存在应用私有目录，不上传、不统计
- `allowBackup=false`，应用数据不参与系统备份；仓库不含服务器地址、令牌、签名私钥

### 登录凭据

| 系统版本 | 存储方式 |
|---|---|
| Android 8.0+ | 系统 Keystore 内的 AES-GCM 密钥加密（密钥不出 TEE），**不存在明文存储分支**；登录态 cookie 同样加密保存 |

- 加密失败时**不会降级成明文**：本次不保存口令，并在登录页提示下次需要重新输入
- 密文校验失败（GCM 校验不过）与密钥失效分开处理，前者会清空凭据并提示重新登录
- 旧版本残留的明文口令在下次启动时**自动升级为密文**；升级失败则删除明文并要求重新输入
- 启动优先用加密 cookie 恢复登录态（不必解密口令）；cookie 失效才走口令登录，并重新保存新 cookie

### 传输安全

- 应用允许明文 HTTP，用于直连局域网网关（如 `http://<内网IP>:9120`）
- **明文 HTTP 下账号与会话内容在内网中可被同网设备嗅探**。公网或非私网地址请使用 HTTPS（反向代理 + 证书），或通过 Tailscale / WireGuard 等隧道接入
- 登录页会对「http:// + 非私网地址」显示风险提示（私网、回环、`.local`、`.lan`、`.internal` 视为可接受）
- 建议：网关只在内网监听，对外一律走 HTTPS 或隧道

### 组件暴露

- `LoginActivity` 是启动入口、`MainActivity` 挂了 `text/plain` 分享入口，因此必须 `exported="true"`；两者都不读取外部传入的服务器地址或凭据：`LoginActivity` 完全不读 Intent，`MainActivity` 只取 `EXTRA_TEXT` 作为待发文本
- 因此不存在「第三方 App 预填恶意网关地址」的入口

---

## 发布流程

每次发版按顺序做完这几步：

1. 改 `android/AndroidManifest.xml`：`versionName` 递增（1.0 → 1.1 → 1.2…），`versionCode = 主版本 × 100 + 次版本`（1.0 → 100、1.1 → 101）
2. `VERSION=<版本> bash build.sh` 出包，产物放入 `dist/`
3. **更新本 README**：功能有变化就改对应章节，并在「版本记录」加一行；旧版本 APK 只保留在 Release，不堆在仓库
4. 提交并推送
5. 建 Release：`gh release create v<版本> dist/Hermes-<版本>.apk`

---

## 版本记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 1.1 | 2026-12-03 | 修复未读红点：会话列表里由 `session.list` 合并进来的行（含 Bot Chat 这类隐藏会话）缺 `last_read_at`，导致该行永远不显示红点 |
| 1.0 | 2026-12-03 | 首个发布版：连接 Hermes 网关（REST + WebSocket）、会话与 bot 切换、流式对话、Markdown 与思考过程、任务卡、审批卡、问题卡、定时任务、附件与图片、搜索与归档、三步新建会话、未读与提示音 |

> `dist/` 与共享目录只放当前版本；Releases 保留最近几个版本便于回滚。

---

## 已知限制

- 会话列表单页 80 条，暂无「加载更多」
- 搜索范围为当前 bot，不跨 profile
- 不支持多网关连接切换与项目分组
- 定时任务暂不支持新建与编辑
- 无推送通道：应用进程被系统清理后收不到提醒，重新打开才会同步
- 历史图片仅本机可见（发送时的副本），换设备或清除数据后不再显示
- 消息中的文件附件仅显示文件名，暂不支持下载

---

## 许可证

本项目以 **GNU General Public License v3.0** 发布，详见 [LICENSE](LICENSE)。

Copyright (C) 2026 aaiuh

这意味着：你可以自由使用、修改、分发本项目，但如果分发修改后的版本，必须以同样的 GPL-3.0 协议开放源代码，并保留版权声明与许可证文本。本程序不提供任何担保。


