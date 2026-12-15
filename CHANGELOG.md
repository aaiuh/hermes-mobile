# 更新记录

版本号规则：`versionName` 主.次；`versionCode = 主版本 × 100 + 次版本`（0.1 → 1）。

## 0.38 — 2026-12-15

放宽顶栏标题空间。

- 中间区域左右边距 96dp → 56dp，圆点两侧间距 8dp → 6dp
- 标题字号 FONT_M → FONT_S（14sp）
- 保留左右各半权重和固定圆点，Profile 名不再被轻易省略

## 0.37 — 2026-12-15

分隔圆点固定在标题栏正中。

- 中间标题拆成三段：左 Profile 名（右对齐）、正中 5dp 圆点、右会话名（左对齐）
- 左右文本各占一半权重，圆点永远在标题栏水平正中，不随文字长短移动
- 圆点和两侧文字共用状态色
- 点击整个标题区域仍弹出连接详情

## 0.36 — 2026-12-15

标题分隔圆点垂直居中。

- 新增 `CenteredDotSpan`：按字体 ascent/descent 的中心画圆点，不依赖「·」字符字形基线
- 圆点颜色跟随标题文字颜色（状态色）
- 标题整体继续在左右图标之间水平居中

## 0.35 — 2026-12-15

顶栏标题严格居中。

- 标题 TextView 占满中间可用宽度、Gravity.CENTER，左右留白对称
- Profile 名 · 会话名过长时末尾省略，不挤偏中心

## 0.34 — 2026-12-15

顶栏标题改为「Profile 显示名 · 会话名」。

- 统一由 `paintProfileChip()` 生成标题，打开/新建/重命名/删除会话都走它
- 新会话显示「新会话」占位，仍保留状态文字颜色和点击连接详情

## 0.33 — 2026-12-15

去掉顶栏小圆点，状态收进会话名文字。

- 不再渲染 statusDot 小圆点
- 会话名称文字按连接状态变色（绿/橙/红，强调态用强调色）
- 点会话名称文字弹出连接详情浮窗，锚点改为标题文字
- 连接详情内容保持不变：状态/服务器/Profile/会话/模型/WebSocket

## 0.32 — 2026-12-15

修复顶栏长按穿透。

- 顶栏是叠在聊天层上的 View，空白区域原先不消费触摸，长按会落到下方消息触发复制/引用菜单
- 顶栏 wrap 和内部 bar 都设为 clickable 并消费点击/长按；子按钮（左栏、圆点、右栏）仍正常响应

## 0.31 — 2026-12-15

状态圆点改到会话名正下方。

- 顶栏中间改回纵向：会话名在上，状态圆点居中在下方
- 不显示状态文字；点圆点仍弹连接详情，浮窗仍屏幕水平居中

## 0.30 — 2026-12-15

修复圆点位置与浮窗居中。

- 根因：27dp 热区 `FrameLayout` 用了 `LinearLayout.LayoutParams`，`gravity=CENTER` 被丢弃，圆点落到热区左上角
- 改 `FrameLayout.LayoutParams(Gravity.CENTER)`，圆点真正居中在会话名右侧
- 连接详情浮窗改用 `showAtLocation(..., Gravity.CENTER_HORIZONTAL, ...)`，在屏幕左右居中显示

## 0.29 — 2026-12-15

修正顶栏状态圆点位置。

- 会话名与状态圆点改成一个横向 LinearLayout 直接排布
- 圆点垂直居中在名称右侧的 28dp 点击热区内

## 0.28 — 2026-12-15

顶栏连接状态改为圆点 + 详情浮窗。

- 隐去状态文字「已连接 / 活动中…」
- 状态圆点移到会话名称后面（同排），28dp 点击热区
- 点圆点弹出连接详情：状态、服务器、Profile、会话、模型、WebSocket 就绪状态
- 点浮窗外自动关闭；圆点颜色随状态同步

## 0.27 — 2026-12-15

顶栏中间标题改为当前会话名称。

- profile 显示名不再占顶栏中间
- 打开、新建、重命名、删除会话时同步更新会话名
- 未命名/新会话显示「新会话」

## 0.26 — 2026-12-15

顶栏左侧只保留侧栏图标。

- 去掉左侧会话名称文字，只显示左侧栏图标
- 点击区域和打开左抽屉逻辑不变

## 0.25 — 2026-12-15

弹窗统一美化 + 修复模型弹窗当前模型不匹配。

- `Dialogs.list` 改为圆角分组卡片，行内箭头/当前项强调色打勾；字号、推理强度传入当前项
- `Dialogs.input` / `Dialogs.message` 统一标题加粗、圆角输入框/正文卡片
- 模型弹窗：provider 分组、当前项打勾、卡片列表、搜索框/当前模型卡片
- 修复 `ModelPanel.loadModelInfo()` 未带 profile 读到 default 的模型（kilo）而列表是当前 profile 模型的问题
- 模型弹窗顶部“当前模型”随模型目录刷新动态更新，不再停留在打开时的旧快照

## 0.24 — 2026-12-15

删除主题切换，只保留浅色。

- 设置里删除「主题」行，外观组只剩「字号」
- 启动强制浅色主题、浅色状态栏/导航栏
- 清理旧版本保存的 `theme` 偏好

## 0.23 — 2026-12-15

删除语音输入功能。

- 删除 `VoiceInput.java` 及录音 → 网关转写调用
- 输入框去掉“按住说话”的长按/触摸监听
- 删除 `RECORD_AUDIO` 权限、`MIC` 图标和 `voiceHost` 接线
- 保留消息菜单里的朗读（TTS）功能

## 0.22 — 2026-12-15

顶栏中间手势迁到输入框下方统计栏。

- 顶栏中间去掉单击回最新/双击刷新手势，标题和状态只做展示
- 输入框下方统计栏（轮次/缓存/上下文/强度那一行）单击回最新消息，双击刷新当前会话
- 第四格强度入口点击模型选择、长按模型提示保持不变

## 0.21 — 2026-12-15

右侧设置抽屉打开动效对齐左栏。

- 设置抽屉改为全屏透明 Dialog 自绘遮罩，不再使用系统窗口默认入场
- 遮罩 200ms 淡入，面板 240ms 缓动从右滑入（与左栏相同参数）
- 点击遮罩关闭；取消时立即收起

## 0.20 — 2026-12-15

侧栏图标继续对齐 DSH 标题栏。

- 外框再收窄、竖向略长，圆角缩到更小
- 描边 1.2dp，颜色用次要灰，无底座/填充
- 左栏竖线 36% / 右栏竖线 64%

## 0.19 — 2026-12-15

侧栏图标改成方正细线版。

- `SIDEBAR_LEFT` / `SIDEBAR_RIGHT` 外框圆角缩小，竖分割线比例微调
- 顶栏图标 22dp、1.5dp 描边、次要灰色，去掉圆滚滚的卡片感

## 0.18 — 2026-12-15

顶栏侧栏图标更新。

- 左上会话标题前加「左侧栏」图标（窄左栏），点击打开左侧抽屉
- 右上三横换成「右侧栏」图标（窄右栏），点击打开右侧设置抽屉
- 新增 `SIDEBAR_LEFT` / `SIDEBAR_RIGHT` 线性图标

## 0.17 — 2026-12-15

设置改为右侧全高抽屉。

- 设置不再用底部全宽弹窗，改为宽度 84% 的右侧抽屉（与左侧栏同宽）
- 从右侧往左侧滑入，内容区可滚动
- 面板为左圆角卡片，浅色/深色自适应

## 0.16 — 2026-12-15

设置弹层改为胶囊开关 + 成组卡片。

- 思考过程 / Markdown 渲染 / 完成提示音改为 TDesign 胶囊开关，点击整行也可切换
- 主题 / 字号 / 后台通知右侧显示当前值 + 箭头
- 常用语 / 退出登录行加图标和说明
- 使用自定义 `TdSwitch`（46×26dp 轨道 + 22dp 滑块），浅色/深色自适应

## 0.15 — 2026-12-15

修复折叠箭头点不了。

- 「已置顶」标题行改为可点击，点文字或箭头都能展开/收起置顶列表，箭头随状态切换
- 「智能体」连接状态行整行可点，右侧箭头改用 44dp `TdIcon.button` 触控区
- 正常会话行/置顶行长按不变

## 0.14 — 2026-12-15

修复「已置顶」紧凑行长按没反应。

- `SidebarRenderer.pinnedRow()` 补 `setOnLongClickListener` 调 `sessionMenu(row)`，恢复长按重命名/置顶/归档/删除入口
- 普通会话行长按逻辑不变

## 0.13 — 2026-12-15

修复跨 bot 置顶会话删不掉的问题。

- 长按「已置顶」跨 bot 行后，改名/置顶/归档/删除改用该行自带的 `profile`，不再错用当前 bot 的 profile
- 删除/归档/取消置顶成功后同步从 `pinnedGlobal` 移除该行，不再等下次启动才消失
- 任务卡测试已清空（本版无改动）

## 0.12 — 2026-12-15

左侧抽屉按 WebApp 样式重做。

- 顶部「对话」标题 + 勾选/筛选/搜索方形按钮，搜索框默认收起
- 宽版「新建对话」按钮，含气泡图标、当前头像和下拉箭头
- 「智能体」区：数量徽标、添加按钮、连接状态行、圆形头像卡片、当前项高亮
- 「已置顶」标题与紧凑置顶行；会话区不再重复显示「全部已读」
- 深色抽屉采用 WebApp 的深蓝紫配色，浅色模式保留浅色适配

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
