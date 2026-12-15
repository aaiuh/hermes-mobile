# 更新记录

版本号规则：`versionName` 主.次；`versionCode = 主版本 × 100 + 次版本`（0.1 → 1）。

## 0.11 — 2026-12-15

对齐新版 Hermes WebApp 的 agent 侧栏。

- **机器人行即 agent 行**：点击直接进入该 bot 的 Bot Chat（切换 bot 后统一进 Bot Chat，与 WebApp 的 agent 行一致）
- **Bot Chat 不再占会话列表**：`session.list` 改为不合并 hidden 行，与 WebApp 过滤 hidden 的口径一致
- **新增「置顶」段**：跨 bot 汇总置顶会话（预览行标注所属 bot），点击先切到该 bot 再打开
- **机器人名**优先取 `ui_meta['hermes-bots'].title`，与 WebApp 的 agent 行取名一致
- **Bot Chat 入口**优先用 WS `profiles.list` 名册的 `canonical_session`（含 resolved_id / 预览），拿不到再按标题回退
- 侧栏手动刷新 / 重连补拉对 hidden 会话不再依赖它在列表里（用当前会话自己的行）
- 离线自测：ProtocolTest 32/32、HttpTest 18/18、DeltaMergerTest 11/11、UrlsTest 9/9、ContentFormatTest 32/32、OutboxStoreTest 10/10、SentImageIndexTest 4/4、StatusTextTest 26/26

## 0.10 — 2026-12-10

切主题时同步重绘历史，消除聊天区空白。

- 上一版虽然复用了缓存，但仍走 `host.bg()` 后台线程：主线程先清空 chatBox → 后台取缓存 → 主线程再填充，中间那段空白被消除
- 缓存命中时在主线程直接 `renderLoaded`，不再清空-等待-回填

## 0.9 — 2026-12-10

切主题/字号时复用已加载的历史，不再重新拉取。

- 上次加载的完整历史（消息 + resume + 待处理卡）存在 Application 里，recreate 后直接重绘，跳过网络请求
- 修复切换深色/浅色主题时会话列表刷新、当前会话丢失；语音失败提示压缩成一句话

## 0.8 — 2026-12-07

修复置顶后约 1 秒又掉回原位的问题。

- 置顶/取消置顶后，侧栏快照可能晚一拍；`SessionListController` 在 60 秒内保留本地置顶值，服务端确认后自动解除
- 仍保留 0.7 的 hidden `Bot Chat` 详情合并
- 单测与 UI 回归同 0.7

## 0.7 — 2026-12-07

修复 hidden 会话置顶不显示的问题。

- `Bot Chat` 等 hidden 会话由 `sessionByTitle` 补进列表时，行里没有 `pinned` 字段；现在用 `sessionMeta` 合并 `pinned / archived / hidden / last_read_at / last_activity_at`
- 置顶后刷新、重启 App 仍保持图钉和顶部排序
- `HttpTest` 18/18、`ProtocolTest` 32/32、`DeltaMergerTest` 11/11、`UrlsTest` 9/9；UI 9/9

## 0.6 — 2026-12-07

继续按功能块收口，无用户可见行为变化。

- 新增 `TurnController`：流式正文合并、思考追加、回合开始/结束副作用从 MainActivity 独立
- 新增 `SessionListController`：侧栏取数、列表应用、回前台/事件去抖刷新独立
- `MainActivity` 1,177 → 1,076 行；`TurnController` 104 行、`SessionListController` 84 行
- 全仓审计清理 7 个死私有成员（`sentImgCache`、`CardHost.listOf`、未用 `cronSection/sidebar/searchToken` 等）
- `HttpTest` 18/18、`ProtocolTest` 32/32、`DeltaMergerTest` 11/11、`UrlsTest` 9/9；清数据登录 UI 9/9
- 全功能日常路径：真实模型回合、3 条排队续发、后台回前台停止态、主题往返、新建会话、纯图附件、审批卡拒绝

## 0.5 — 2026-12-07

按功能块继续收口，无用户可见行为变化。

- 新增 `SessionState`：当前会话/回合代际/分页状态从 MainActivity 收成一个对象
- 新增 `WsConnection`：握手、ready、断线退避、事件接线独立，不再散落在 Activity
- 新增 `NewChatFlow`：选 bot → 选模型 → 选推理强度 → 建会话独立
- 新增 `ThemeController`：主题/字号偏好、TdUi token、系统状态栏统一处理
- `MainActivity` 1,467 → 1,177 行；`ChromeView` 保持 87 行
- `HttpTest` 18/18、`ProtocolTest` 32/32、`DeltaMergerTest` 11/11、`UrlsTest` 9/9；清数据后从登录跑 UI 9/9

## 0.4 — 2026-12-07

继续拆视图壳与会话编排，无用户可见行为变化。

- `ChromeView` 789 → 87 行：`TopBarView` 148、`StatsPanel` 318、`ModelPanel` 296、`EffortPanel` 129
- `MainActivity` 2,203 → 1,467 行：`ComposerController` 268、`SessionOpenController` 172、`SessionStartController` 194、`ProfileController` 95、`SessionActions` 201
- 启动恢复 / 上次会话 / Bot Chat / 占位新建 / 会话菜单导出全部从 MainActivity 迁出
- 新增模块均低于 350 行；CardHost 仍 264 行
- `HttpTest` 18/18、`ProtocolTest` 32/32、`DeltaMergerTest` 11/11、`UrlsTest` 9/9；UI 自动化 9/9

## 0.3 — 2026-12-07

继续拆上帝类，无用户可见行为变化。

- `ApprovalController` 588 → 274 行：提问卡独立成 `ClarifyController`，跨会话审批队列独立成 `CrossApprovalQueue`
- 新增 `WsEventRouter`：WS 事件分流（当前会话 / 别的会话 / 全局）与 `switch` 分发从 MainActivity 迁出
- 新增 `SessionRepository`：侧栏 + `session.list` 合并、置顶/未读/归档补齐独立
- 新增 `SessionLoader`：打开会话的历史、resume、待审批/反向请求整理独立
- 新增 `MessageRenderer`：用户/助手/系统消息、历史图片、Markdown 定稿独立；`prettify` 并入 `Md`
- `MainActivity` 2,654 → 2,208 行；CardHost 清理 13 个废弃 import
- `HttpTest` 18/18、`ProtocolTest` 32/32、`DeltaMergerTest` 11/11、`UrlsTest` 9/9；UI 自动化 9/9

## 0.2 — 2026-12-07

架构重构 + 两处体验修复。

- `CardHost` 从 1,837 行/84.5 KB 收口到 264 行/9 KB，只保留卡片容器、Todo 与装配
- Host 拆成 5 个窄接口：`ThemeHost` / `ClientHost` / `ChatStateHost` / `PanelHost` / `UiActions`
- 新增 `AttachmentPicker`（选择/上传/剪贴板/chip）、`ImagePreviewer`、`SentImageStore`
- 新增 `ApprovalController`（审批/clarify/补拉/跨会话队列）
- 新增 `ThinkingController`、`OutboxController`
- 主题 / 字号切换改为保留 WS 连接，不再重连服务端或重新拉会话
- 后台返回时保留运行态，resume 失败会重试，避免「停止」按钮退化成「发送」
- 移除 release 里的调试预览入口；UI 自动化改为 9 步
- `HttpTest` 18/18、`ProtocolTest` 32/32、`DeltaMergerTest` 11/11、`UrlsTest` 9/9

## 0.1 — 2026-12-07

首个公开发布版。

- 连接任意 Hermes 网关：服务器地址 + 账号密码（局域网 HTTP 或 HTTPS 反向代理），登录态加密保存，启动自动恢复
- 会话：多 bot（profile）切换、最近会话 / 定时任务 / 消息平台、置顶、重命名、归档、删除、服务端搜索、未读圆点
- 对话：流式回复、思考过程折叠、Markdown、停止生成、发送队列、断线重连
- 卡片：任务进度卡、命令审批卡（本次 / 本会话 / 永久 / 拒绝）、提问卡（支持自由回答）
- 附件：图片与文件上传、预览、大图查看
- 定时任务：列表、暂停 / 启用 / 立即运行 / 删除
- 模型与推理强度切换，底部用量统计
- 深色 / 浅色主题、字号、提示音、常用语
- 安全：Android Keystore + AES-GCM 保存口令与登录态 cookie；不申请存储、相机、麦克风、定位权限
- 工程：零第三方依赖（aapt2 + javac + d8 手工打包），CI 构建 / 离线自测 / 出包验签，MIT License
