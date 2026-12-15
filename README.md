# Hermes Mobile

Hermes Agent 的安卓原生客户端。一个 APK，连上你自己的 Hermes 网关，就能在手机上收发消息、审批命令、管理会话与定时任务。

界面全部原生绘制，不依赖 WebView；只使用网关公开的 HTTP / WebSocket 接口，**不需要在服务端安装插件，也不修改 Hermes 本体**。

- 包名：`app.hermesmobile`
- 体积：约 300 KB（零第三方依赖，仅用系统 API）
- 最低系统：Android 8.0（API 26）
- 当前版本：**0.11**

---

## 特性

### 会话

- 多机器人（agent）切换：点机器人行即进入它的 Bot Chat（与 WebApp 的 agent 行一致；Bot Chat 不占会话列表）
- 侧栏：置顶（跨 bot）/ 机器人 / 会话 / 定时任务 / 消息平台 / 已归档
- 置顶、重命名、归档、导出 Markdown、删除
- 服务端全文搜索，输入即时本地过滤兜底
- 未读圆点、单条已读、全部已读
- 启动自动回到上次的会话（每个 bot 各自记住）

### 对话

- 流式输出，思考过程可折叠、可关闭
- Markdown：标题、粗体斜体、列表、表格、任务列表、引用、分隔线、代码块
- 代码块点击复制；链接点击打开浏览器，长按复制 URL
- 长按消息：复制 / 引用回复 / 朗读
- 图片附件，发送前可预览
- 发送队列：插话、打断、上移、编辑、删除，落盘保存
- 回合进行中可立即中断；断线自动重连并补齐消息

### 审批与卡片

- 审批卡：本次允许 / 本会话允许 / 永久允许 / 拒绝
- 提问卡、任务进度卡
- 完成提示音、审批提示音（设置里可关）
- 不在当前会话时也会弹出提醒，选项直接可用

### 定时任务

- 按任务列出名称、调度、启用状态
- 点击查看最近一次执行
- 长按：暂停、启用、立即运行、删除

### 模型与统计

- 底部显示当前模型，可搜索、刷新目录、切换模型
- 推理强度八档，按回合生效
- 统计条：轮次、步数、token 用量与缓存命中、上下文占用

### 设置

| 设置项 | 说明 |
|---|---|
| 思考过程 | 显示 / 隐藏 |
| Markdown | 开 / 关 |
| 主题 | 深色 / 浅色 |
| 字号 | 小 / 标准 / 大 |
| 完成提示音 | 开 / 关（同时控制审批提示音） |
| 常用语 | 自定义快捷短语 |

---

## 安装与登录

1. 安装 `dist/` 下的 APK，或自行构建（见下）。
2. 填写 **服务器地址**：
   - 局域网：`http://<网关 IP>:9120`
   - 带路径：`http://<网关 IP>:9120/hermes-agent`
   - 公网：`https://<你的域名>/hermes-agent`
   - 协议要写全；纯 HTTP 必须显式写 `http://`
3. 填写 Hermes 网关的登录账号与密码。

登录态保存在本机，下次打开直接回到上次的 bot 与会话。换服务器或退出登录在侧栏设置里。

> Hermes 本体可以装在 NAS、Linux、Docker、VPS 等任意位置；APK 只负责连接，不包含也不替换 Hermes。
> 如果网关只监听 `127.0.0.1`，需要在 Hermes 侧开放局域网监听，或加一层 HTTPS 反向代理。

---

## 构建

零 Gradle 构建，只用 `aapt2 + javac + d8 + apksigner`。

需要：

- JDK 17
- Android SDK：`build-tools` 与 `platforms/android-34`

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_SDK_ROOT=/path/to/android-sdk
cd android
VERSION=0.1 bash build.sh        # 产物：build/android/Hermes-0.1.apk
```

- `HERMES_DIST=<目录>` 可额外拷一份产物
- 签名口令放在 `android/.keystore.env` 或环境变量 `HERMES_KS_PASS`（已 gitignore，不入库）
- 版本号规则：`versionCode = 主版本 × 100 + 次版本`（0.1 → 1）

### 离线自测

```bash
mkdir -p build/host
javac -d build/host $(find core/src host -name '*.java')
java -cp build/host ProtocolTest
java -cp build/host app.hermesmobile.core.HttpTest
java -cp build/host DeltaMergerTest
java -cp build/host UrlsTest
```

`ProtocolTest` 覆盖协议与本地 HTTP/WS；`HttpTest` 覆盖 cookie 域/路径、重定向、chunked、baseUrl 归一化；
`DeltaMergerTest` 覆盖流式增量的三种形态；`UrlsTest` 覆盖默认协议推断。

UI 层还有一组不依赖设备的测试：

```bash
bash scripts/test-all.sh
```

它会把 `ContentFormatTest`（消息正文与图片剥离）、`OutboxStoreTest`（发送队列落盘）、
`SentImageIndexTest`（图片索引）、`StatusTextTest`（顶栏状态优先级）一起跑完。

### UI 自测

```bash
export HERMES_UI_BASE_URL='http://10.0.0.5:9120'
export HERMES_UI_USER='test'
export HERMES_UI_PASSWORD='<测试密码>'
python3 scripts/ui_smoke.py --apk dist/Hermes-0.1.apk
```

脚本用 `uiautomator dump` 的 `bounds` 点击，失败会保存截图与 XML，并以非零码退出。
完整参数见 [`scripts/README-ui-smoke.md`](scripts/README-ui-smoke.md)。

---

## 目录结构

```
android/   界面层：Activity、侧栏/任务卡/定时任务组件、弹窗、Markdown 渲染、构建脚本与资源
core/      协议层：HTTP / WebSocket / JSON / Markdown 解析，纯 Java
host/      JVM 端到端探针与离线测试
scripts/   test-all.sh、ui_smoke.py、verify-apk.sh、release.sh
.github/   CI（构建 / 自测 / 验签）与 CodeQL
```

界面层按功能域拆分，`MainActivity` 只负责协调（约 600 行），
具体职责落在 `ChatArea`（聊天区骨架）、`ChatScroller`（滚动与贴底）、`SidebarRenderer`（侧栏）、
`CardHost`（审批/提问/任务卡）、`OutboxController`（发送队列）、`StatusText`（状态优先级）等类里。

---

## 接口

| 用途 | 接口 |
|---|---|
| 登录 | `GET /api/auth/providers` → `POST /auth/password-login`（cookie） |
| WebSocket | `POST /api/auth/ws-ticket` → `wss://…/api/ws?ticket=…` |
| 会话 | `session.create` / `session.resume` / `prompt.submit` / `session.interrupt` |
| 事件 | `message.delta`、`reasoning.delta`、`approval.request`、`clarify.request`、`todo.updated` |
| 回包 | `approval.respond`、`clarify.respond`（均带 profile 路由） |
| 侧栏 | `GET /api/profiles/sessions/sidebar`、`session.list` |
| 定时任务 | `GET /api/cron/jobs`、`POST /api/cron/jobs/{id}/pause\|resume\|trigger`、`DELETE /api/cron/jobs/{id}` |
| 模型 | `GET /api/model/info`、`GET /api/model/options`、`POST /api/model/set` |

---

## 安全与隐私

- 仅申请 `INTERNET`、`ACCESS_NETWORK_STATE`、`ACCESS_LOCAL_NETWORK`；不申请存储、相机、麦克风、定位
- 会话内容与草稿只保存在应用私有目录，不上传、不统计
- `allowBackup=false`；仓库不含服务器地址、令牌、签名私钥
- 登录口令与登录态 cookie 均使用 Android Keystore 内的 AES-GCM 密钥加密保存；加密失败不会降级明文
- 允许明文 HTTP 仅用于局域网直连；公网访问请使用 HTTPS 反代或 VPN/隧道
- 不向任何第三方域名发送额外 cookie；只使用你填写的网关地址

更细的安全设计见 [SECURITY.md](SECURITY.md)。

---

## 已知限制

- 会话列表单页 80 条，暂无「加载更多」
- 搜索范围为当前 bot，不跨 profile
- 不支持多网关连接切换与项目分组
- 定时任务暂不支持新建与编辑
- 无推送通道：进程被系统清理后收不到提醒，重新打开才同步
- 历史图片仅本机可见（发送时的副本），换设备或清除数据后不再显示
- 消息中的文件附件仅显示文件名，暂不支持下载
- 模型不支持视觉输入时，网关会在用户消息里回写图片说明；客户端会剥掉这段文字，
  但图片本身仍无法显示（服务端不把图回传给客户端）

---

## 版本记录

| 版本 | 日期 | 摘要 |
|---|---|---|
| 0.11 | 2026-12-15 | 对齐新版 WebApp：机器人行即 agent 行，点击进 Bot Chat；hidden 会话不进会话列表；新增跨 bot「置顶」段；名字取 ui_meta 标题、Bot Chat 取名册 canonical_session |
| 0.10 | 2026-12-10 | 切主题时同步重绘历史，消除聊天区空白 |
| 0.9 | 2026-12-10 | 切主题/字号时复用已加载的历史，不再重新拉取 |

完整变更见 [CHANGELOG.md](CHANGELOG.md)；历史安装包在 [Releases](https://github.com/aaiuh/hermes-mobile/releases)。

---

## 发布

正式包由 GitHub Actions 的 `Release` 工作流构建：

```bash
# 1. 改 android/AndroidManifest.xml 的 versionName / versionCode
# 2. 更新 README，提交并推送
# 3. 打 tag 并推送，CI 构建 + 验签 + 上传 Release
git tag v0.1
git push origin v0.1
```

需要的仓库 Secrets：

| Secret | 内容 |
|---|---|
| `ANDROID_KS_BASE64` | 签名库 `.jks` 的 base64 |
| `ANDROID_KS_PASS` | 签名库口令 |

`workflow_dispatch` 只构建与校验，不发布。

---

## 许可证

本项目以 **MIT License** 发布，详见 [LICENSE](LICENSE)。

Copyright (c) 2026 aaiuh
