/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import app.hermesmobile.core.HermesClient;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Hermes 原生客户端 —— 界面照 hermes-mini 插件：
 * 浮动顶栏（左圆钮 / 居中头像+名字+状态）、整宽助手正文、紫色圆角用户气泡、
 * 悬浮圆角输入胶囊（＋附件）、左侧 #17181C 抽屉、审批卡片。
 */
public class MainActivity extends Activity {

    // Mini 深色主题（取自插件 style.css 的 :root[data-theme="dark"]）
    // 主题色：默认深色，create 时按设置覆盖（浅色见 applyTheme）
    int BG = TdUi.BG_PAGE;
    int SURFACE = TdUi.BG_CONTAINER;
    int PANEL = TdUi.BG_PANEL;
    int RAISED = TdUi.BG_RAISED;
    int FG = TdUi.TEXT_PRIMARY;
    int MUTED = TdUi.TEXT_SECONDARY;
    int LINE = TdUi.BORDER;
    int ACCENT = TdUi.BRAND;
    int USER_BG = TdUi.BRAND;
    int CODE_BG = TdUi.BG_CODE;

    boolean lightTheme = true;
    float msgFontScale = 1f;

    /** 读取主题 / 字号设置并覆盖颜色（必须在 buildUi 之前调用）。 */
    @SuppressWarnings("deprecation")   // 系统状态栏/导航栏着色：低版本仍需旧 API
    private void applyTheme() { themeController.apply(); }

    final Handler ui = new Handler(Looper.getMainLooper());
    /** 流式文本归一化：区分真增量 / 累计快照 / 重放，避免整段重复。 */
    final ExecutorService net = Executors.newSingleThreadExecutor();

    HermesClient client;
    String profile = "default";
    /** profile → 最近一条会话的「标题 · 时间」，用于机器人行的进度显示。 */
    List<Map<String, Object>> sessions = new ArrayList<>();
    CardHost cards;
    private WsEventRouter events;
    TurnController turns;
    SessionRepository sessionRepo;
    SessionLoader sessionLoader;
    SessionState session = new SessionState();
    MessageRenderer messages;
    private ComposerController composerController;
    private SessionOpenController sessionOpen;
    private SessionStartController sessionStart;
    private ProfileController profileController;
    private SessionActions sessionActions;
    private NewChatFlow newChatFlow;
    private ThemeController themeController;
    SessionListController sessionList;
    /** 侧栏刷新去抖：别的会话有动静时只排一次，避免一阵事件把列表刷爆。 */
    boolean sidebarRefreshQueued;
    /** 侧栏"定时任务"段：job 级列表（不是执行历史）。执行历史太多会把侧栏刷爆。 */
    /** 侧栏三段（定时任务 / 已归档 / 消息平台）+ 搜索命中 + bot 列表。 */
    /** Application 级存储：跨 recreate 保留网关数据，避免切主题时列表清空重拉。 */
    HermesApp app;
    List<Map<String, Object>> cronJobs = new ArrayList<>();
    List<Map<String, Object>> archivedSessions = new ArrayList<>();
    final List<Map<String, Object>> searchHits = new ArrayList<>();
    List<Map<String, Object>> msgSessions = new ArrayList<>();
    List<Map<String, Object>> profiles = new ArrayList<>();
    /** 跨 bot 的置顶会话（新版 WebApp 的 Pinned 段）。 */
    List<Map<String, Object>> pinnedGlobal = new ArrayList<>();
    /** 从跨 bot 置顶点进去：切完 bot 要打开的那条会话。 */
    Map<String, Object> pendingSessionAfterSwitch;
    /** 已归档分区是否展开（默认收起）。 */
    boolean showArchived = false;

    /** 聊天区滚动与贴底判定（原 4 个散落方法，见 ChatScroller）。 */
    private ChatScroller chatScroller;
    /** 聊天区视图骨架（滚动/空状态/底部停靠区，见 ChatArea）。 */
    private ChatArea chatArea;
    /** 各组件 Host 接口的实现（集中在 MainHosts，见那里的说明）。 */
    MainHosts hosts;
    /** 推送通知：配对 + 后台轮询 + 本地通知。 */
    PushManager push;
    /** 界面是否可见（用于决定要不要发通知）。 */
    private boolean visible;
    /**
     * 本次 onCreate 是不是「界面重建」而不是首次进入。
     *
     * 切深/浅色、改字号都会 recreate()：连接与登录态都还在，数据也都在内存里，
     * 这时只需要把界面重新画出来，不能重新拉会话列表/bot 列表/模型信息，
     * 否则用户会看到列表被清空再刷新——那正是「切主题就刷新会话」的来源。
     */
    private boolean uiRebuild;

    private FrameLayout root;
    FrameLayout chatLayer;
    ScrollView chatScroll;
    LinearLayout chatBox;
    /** 用户主动打断后：在下一轮开始前忽略服务端推回来的旧 todo，避免任务卡「复活」。 */
    boolean todoSuppressed;
    View emptyState;
    TextView nameView;
    TextView sessionNameView;
    TextView statusView;
    EditText input;
    DrawerPanel drawerPanel;
    private SettingsView settings;
    private ChromeView chrome;

    WsConnection ws;
    private long pausedAt;   // 退到后台的时间点，回前台据此决定要不要补拉
    String lastStatus = "连接中…";

    // ---- 思考过程（reasoning.delta / thinking.delta）----
    boolean showReasoning = true;
    boolean markdownOn = true;
    /** 回合结束时播提示音（WebApp 也有），设置里可关。 */
    boolean doneSound = true;
    TextView profileView;    // 顶栏中间：当前会话名（与 nameView 同一实例）
    View statusDot;          // 顶栏状态圆点（绿=已连接）

    // ---- 发送队列：回合进行中再发就排队，回合结束后自动发下一条 ----
    /** resume 失败后的单次重试闸门，避免后台回来把停止按钮误判成发送。 */
    private TurnSyncController turnSync;
    /** 主题/字号重建时保留 WS，不让用户看到「重连服务端」。 */
    String sessionFilter = "";
    int lastBottomH;
    View composer;                            // 输入胶囊整行（限高计算用）
    boolean autoOpened;                       // 启动时自动回到上次会话，只做一次
    /** 置顶/取消置顶后，服务端列表快照可能晚一拍；短时保留本地值，避免 600ms 刷新把手势结果盖掉。 */
    final Map<String, Boolean> pinOverrides = new HashMap<>();
    final Map<String, Long> pinOverrideUntil = new HashMap<>();
    volatile boolean chatsMerged;            // 会话列表已成功合并 session.list(include_hidden)
    final long startedAtMs = android.os.SystemClock.elapsedRealtime();
    static final long STARTUP_WAIT_MS = 5000L;
    static final long PLACEHOLDER_WAIT_MS = 20000L;   // 等列表合并（含 hidden）最多这么久再占位新建
    String pendingProfileOpen;                // 切 bot 时会话列表还没合并：等合并后再决定打开
    boolean openedPlaceholder;                // 当前会话是"列表还没到就占位新建"的空会话，合并后要换掉
    boolean followBottom = true;              // 用户是否贴在底部（贴底时新内容自动跟着滚）

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        app = (HermesApp) getApplication();
        // 直接引用 Application 里的列表：recreate 后数据还在，侧栏不用重拉
        session = app.session;
        sessions = app.sessions;
        cronJobs = app.cronJobs;
        archivedSessions = app.archivedSessions;
        msgSessions = app.msgSessions;
        profiles = app.profiles;
        pinnedGlobal = app.pinnedGlobal;
        client = app.client();
        sessionRepo = new SessionRepository(client);
        sessionLoader = new SessionLoader(client);
        themeController = new ThemeController(this);
        sessionList = new SessionListController(this);
        if (client == null) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        // 配置变化触发的重建：连接还活着且有数据，说明不是首次进入
        uiRebuild = client != null && client.isConnected() && app.dataLoaded;
        Prefs prefs = new Prefs(this);
        showReasoning = prefs.showReasoning();
        markdownOn = prefs.markdown();
        doneSound = prefs.doneSound();
        applyTheme();
        reasoningEffort = prefs.reasoningEffort();
        composerController = new ComposerController(this);
        sessionOpen = new SessionOpenController(this);
        sessionStart = new SessionStartController(this);
        profileController = new ProfileController(this);
        sessionActions = new SessionActions(this);
        newChatFlow = new NewChatFlow(this);
        buildUi();
        turns = new TurnController(hosts.turnHost());
        messages = new MessageRenderer(this, cards, hosts.messageHost());
        events = new WsEventRouter(cards, hosts.eventHost());
        ws = new WsConnection(this, events);
        // 连接可能还在（切后台回来/主题重建）：先按「已就绪」预置状态，
        // 免得界面先闪一下「连接中…」再跳回「已连接」
        if (client != null && client.isConnected()) connState = CONN_READY;
        ShareIntake.accept(this, hosts.shareHost(), getIntent());
        connectWs();
        if (!uiRebuild) {
            // 首次进入才拉数据；重建时这些都在内存里，重拉会让列表闪一下
            loadProfiles();
            loadModelInfo();
            // WS 一直连不上时别让界面停着不动：等够 STARTUP_WAIT_MS 就按现有列表退化
            ui.postDelayed(this::autoOpenLast, STARTUP_WAIT_MS);
        } else {
            // 重建：内存里已有会话列表，直接画侧栏（不重拉）
            renderDrawer();
            refreshStatus();
            // 当前会话的聊天记录也要按内存数据重画
            ui.post(this::restoreChatFromMemory);
        }
    }

    // ================= 界面 =================

    private void buildUi() {
        hosts = new MainHosts(this);
        settings = new SettingsView(this);
        chrome = new ChromeView(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        // 聊天区骨架（滚动容器 / 空状态 / 底部停靠区）已抽到 ChatArea
        chatArea = new ChatArea(this, hosts.chatAreaHost(), 12);
        chatLayer = chatArea.layer;
        chatScroll = chatArea.scroll;
        chatBox = chatArea.box;
        chatScroller = new ChatScroller(chatScroll, dp(ChatScroller.tolerance()));
        root.addView(chatLayer, match());

        // 空状态的主按钮需要业务回调，其余骨架在 ChatArea 里
        chatArea.attachEmptyAction(TdUi.button(this, "新建会话", "primary", TdUi.BTN_MEDIUM,
                () -> { closeDrawer(); newChat(); }));
        emptyState = chatArea.emptyState;
        chatArea.showEmpty(false);

        // 底部停靠区（审批卡 + 输入胶囊 + 统计栏），容器与挂载顺序都由 ChatArea 负责
        cards = new CardHost(hosts.cardHost());
        composer = composerController.build();
        statsRow = chrome.buildStatsRow();
        chatArea.attachBottomParts(cards.build(), composer, statsRow);

        // 卡片高度钳制 + 聊天区留白跟随（实现见 ChatArea.watchBottomHeight）
        chatArea.watchBottomHeight(() -> cards.clampCardsHeight());

        chatLayer.addView(chrome.buildTopBar(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        attachDrawer();

        setContentView(root);
    }

    /** 侧栏（抽屉 + 遮罩）挂到根布局，并让抽屉跟随软键盘收缩。 */
    private void attachDrawer() {
        drawerPanel = new DrawerPanel(this);
        View scrimView = new View(this);
        scrimView.setBackgroundColor(TdUi.alpha(0x000000, 0.55f));
        scrimView.setAlpha(0f);
        scrimView.setVisibility(View.GONE);
        root.addView(scrimView, match());
        drawerPanel.attachScrim(scrimView);

        View drawerView = drawerPanel.build();
        int dw = (int) (getResources().getDisplayMetrics().widthPixels * 0.84f);
        final FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dw, ViewGroup.LayoutParams.MATCH_PARENT);
        dlp.gravity = Gravity.START;
        drawerView.setTranslationX(-dw);
        root.addView(drawerView, dlp);
        // 让抽屉跟随软键盘收缩（实现见 DrawerInsets）
        new DrawerInsets(this, drawerView, hosts.drawerInsetsHost(), dp(1)).track();
    }

    /** 当前 profile 的显示名：优先 display_name，其次 bot_title/title，最后退回 id。 */
    String profileDisplayName(String id) {
        return ContentFormat.profileDisplayName(profiles, id);
    }

    void send() { composerController.send(); }

    void refreshComposerHint() { composerController.refreshHint(); }

    void paintSendButton() { composerController.paintSendButton(); }

    void stopTurn() { composerController.stopTurn(); }

    // ================= 抽屉（视图已迁到 DrawerPanel） =================

    void openDrawer() {
        if (drawerPanel != null) drawerPanel.open();
    }

    void closeDrawer() {
        if (drawerPanel != null) drawerPanel.close();
    }

    boolean drawerIsOpen() {
        return drawerPanel != null && drawerPanel.isOpen();
    }

    /** 侧栏重绘：profile 显示名 + 机器人/会话/定时任务/消息平台分区。 */
    void renderDrawer() {
        if (drawerPanel == null) return;
        paintProfileChip();
        drawerPanel.render();
    }

    void renderBotsSection() {
        if (drawerPanel != null) drawerPanel.renderBotsSection();
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /** 切机器人：换 profile、高亮立刻跟上、拉该 bot 的会话并直接打开最近一个（没有就新建）。
     *  必须换掉 currentSid，否则还会往上一个 profile 的会话里发消息。 */
    void switchProfile(String name) { profileController.switchTo(name); }

    void sessionMenu(final Map<String, Object> row) {
        sessionActions.sessionMenu(row);
    }

    void quote(String text) { sessionActions.quote(text); }
    void speak(String text) { sessionActions.readAloud(text); }

    /** 统一的失败提示（后台线程里调用）。 */
    void fail(String what, Exception e) {
        final String m = e.getMessage() == null ? "未知错误" : e.getMessage();
        ui.post(() -> {
            setStatus(what);
            TdToast.longShow(this, what + "：" + m);
        });
    }

    boolean isUnread(Map<String, Object> row) { return ContentFormat.isUnread(row); }

    String groupLabel(Map<String, Object> row) { return ContentFormat.groupLabel(row); }

    // ================= 数据 =================

    void setStatus(String text) {
        lastStatus = text;
        if (statusView != null) statusView.setText(text);
        if (nameView != null) nameView.setTextColor(StatusText.dotColor(text));
        if (sessionNameView != null) sessionNameView.setTextColor(StatusText.dotColor(text));
        if (statusDot != null) {
            GradientDrawable d = new GradientDrawable();
            d.setColor(StatusText.dotColor(text));
            d.setShape(GradientDrawable.OVAL);
            statusDot.setBackground(d);
        }
    }

    /** 手动刷新：重新拉当前会话的历史，并把视图拉到最后一条。 */
    void refreshCurrentSession() { sessionOpen.refreshCurrent(); }

    void reloadCurrentSession() { sessionOpen.reloadCurrent(); }

    /** 统一的网络线程入口：Activity 销毁后 net 已 shutdown，晚到的回调直接丢弃而不是抛异常。 */
    void bg(Runnable task) {
        try {
            net.execute(task);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // 已经销毁，任务不再需要
        }
    }

    /** 统一的事件接线；Activity 重建时只替换回调，不重连 WS。 */
    boolean wsReady() { return ws != null && ws.isReady(); }

    void connectWs() { ws.connect(); }

    private void loadProfiles() { profileController.load(); }

    void autoOpenLast() { sessionStart.autoOpenLast(); }

    /** agent 行语义：打开当前 bot 的 Bot Chat。 */
    void openBotChat() { sessionStart.openBotChat(); }

    /** 跨 bot 置顶行：换到那条会话所属的 bot 再打开它。 */
    void openPinned(final Map<String, Object> row) {
        String prof = str(row.get("profile"), "");
        if (!prof.isEmpty() && !prof.equals(profile)) {
            pendingSessionAfterSwitch = row;
            profileController.switchTo(prof);
            return;
        }
        openSession(row);
    }

    void openForCurrentProfile() { sessionStart.openForCurrentProfile(); }

    /** 只刷新侧栏列表（不动当前打开的会话），用于 WS 就绪后补一次 include_hidden 合并。 */
    void refreshChatList() { sessionList.refresh(); }

    void loadSessions() { sessionList.load(); }

    void scheduleSidebarRefresh() { sessionList.schedule(); }

    void openSession(final Map<String, Object> row) {
        sessionOpen.open(row);
    }

    /**
     * 新建会话（1.19）：先选 bot，再选模型，确定后才开空白会话。
     * 会话归属由选中的 bot 决定，所以这里会顺带把 profile 切过去。
     */
    void newChat() { newChatFlow.newChat(); }

    void createNewChat(final String targetProfile, final String provider, final String model) {
        newChatFlow.createNewChat(targetProfile, provider, model);
    }

    /** 自己这一轮结束时也把水位推一下，免得别的设备看到「未读」。 */
    void markReadCurrent() {
        final String sidDone = session.sid;
        final String profDone = profile;
        if (sidDone == null) return;
        bg(() -> {
            try {
                client.markRead(sidDone, false, profDone);
            } catch (Exception ignored) {
            }
        });
    }

    // ================= 底栏统计 / 模型 =================
    // 这些字段由 StatsPanel / EffortPanel / ModelPanel 通过 host 直接写入（同包共享），
    // 虽然在 MainActivity 内没有显式读写，但它们是活代码，不要当死字段删掉。

    ViewGroup statsRow;                       // 底栏统计行（等间距排布，限高计算用）
    TextView statTurnView, statTokenView, statPctView;
    StatsPanel.RingView statRing;
    Map<String, Object> lastStats;
    int userTurns;      // 本会话用户轮数
    int stepCount;      // 步数 = 模型调用 + 工具调用
    TextView statModelView;
    LinearLayout effortMeter;   // 底栏七格强度条（跟着档位点亮）
    String currentModel = "";
    String currentProvider = "";
    List<String[]> modelRows = new ArrayList<>();   // {provider, model}
    String reasoningEffort = "";                     // 空 = 用模型默认
    LinearLayout effortBars;

    // 渲染已迁到 ChromeView，这里只留转发
    static String fullModel(String full) { return ChromeView.fullModel(full); }
    void loadModelInfo() { chrome.loadModelInfo(); }
    void refreshStats() { chrome.refreshStats(); }
    void applyStats(Map<String, Object> s) { chrome.applyStats(s); }
    void refreshEffortCell() { chrome.refreshEffortCell(); }
    void refreshModelOverride() { chrome.refreshModelOverride(); }

    /** 回合进行中每 3 秒刷新一次统计条。 */
    final Runnable statsTicker = new Runnable() {
        @Override
        public void run() {
            if (!session.running || session.sid == null) return;
            refreshStats();
            ui.postDelayed(this, 3000);
        }
    };

    // ================= 顶栏状态字（按会话状态自动切换） =================

    private static final int CONN_CONNECTING = 0;
    static final int CONN_READY = 1;
    static final int CONN_DOWN = 2;
    int connState = CONN_CONNECTING;
    private long stoppedAt;          // 刚停止的时刻（「已停止」显示 5 秒）

    /**
     * 状态优先级（高 → 低）：
     * 连接中 / 未连接 > 待审批 > 待回答 > 活动中 > 已停止（5 秒）> 空闲 / 未选择会话
     */
    void refreshStatus() {
        if (statusView == null) return;
        boolean hasApproval = cards != null && cards.approvals().approvalBox() != null
                && cards.approvals().approvalBox().getChildCount() > 0;
        boolean hasClarify = cards != null && cards.approvals().clarify().has();
        long stoppedMs = stoppedAt > 0 ? System.currentTimeMillis() - stoppedAt : 0;

        StatusText.Level level = StatusText.resolve(
                connState == CONN_READY, connState == CONN_DOWN, session.sid != null,
                hasApproval, hasClarify, session.running, stoppedMs);

        String label = StatusText.label(level);
        statusView.setText(label);
        statusView.setTextColor(StatusText.isEmphasized(level) ? ACCENT : MUTED);
        int titleColor = StatusText.isEmphasized(level) ? ACCENT : StatusText.dotColor(label);
        if (nameView != null) nameView.setTextColor(titleColor);
        if (sessionNameView != null) sessionNameView.setTextColor(titleColor);
        if (statusDot != null) {
            GradientDrawable d = new GradientDrawable();
            d.setColor(StatusText.dotColor(label));
            d.setShape(GradientDrawable.OVAL);
            statusDot.setBackground(d);
        }
    }

    /** 回合结束提示音：走系统通知铃（受静音/勿扰控制），设置里可关。 */
    void playDoneSound() {
        if (!doneSound) return;     // 设置里关了就静音
        PlatformActions.playDoneSound(this);
    }

    void applyChatBottomPadding() {
        if (chatBox == null) return;
        int base = lastBottomH > 0 ? lastBottomH : dp(110);
        chatBox.setPadding(dp(16), dp(76), dp(16), base + dp(12));
    }

    @Override
    protected void onNewIntent(Intent it) {
        super.onNewIntent(it);
        setIntent(it);
        ShareIntake.accept(this, hosts.shareHost(), it);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        cards.onActivityResult(req, res, data);
    }

    /** App 回到前台：补拉审批 + 校正回合状态（后台时 WS 可能被系统掐断，按钮会退化成发送）。 */
    @Override
    protected void onResume() {
        super.onResume();
        cards.approvals().pullPendingApprovals();
        syncTurnState();
        refreshStats();
        visible = true;
        if (push != null) {
            push.stop();      // 前台不轮询：用户正看着，通知没意义
            push.reconcile(); // 顺便与网关核对配对状态，防止本地残留
        }
        Notifier.cancelAll(this);
        // 没有推送通道：回到前台自动补拉（会话/未读/定时任务），断线则立刻重连
        long backgroundMs = pausedAt > 0 ? System.currentTimeMillis() - pausedAt : 0;
        pausedAt = 0;
        if (!ws.isReady() && !isFinishing()) connectWs();
        if (backgroundMs > 5000 && client != null) refreshChatList();
    }

    @Override
    protected void onPause() {
        super.onPause();
        pausedAt = System.currentTimeMillis();
        visible = false;
        // 退到后台先核对配对状态（异步），再启动轮询；未配对时 start() 会自己跳过
        if (ComposerControllerSafe()) hosts.pushManager().start();
    }

    /** 界面是否可见（推送据此决定发不发通知）。 */
    boolean isVisible() {
        return visible;
    }

    /**
     * 重建后把当前会话的消息重新铺一遍。
     *
     * 消息视图本身属于旧 Activity，会被销毁；但 session.sid 还在，
     * 这里按会话重新拉一次历史（比整份列表重拉轻，也只影响当前会话）。
     */
    private void restoreChatFromMemory() {
        android.util.Log.i("HermesTheme", "restoreChat: sid=" + session.sid
                + " sessions=" + (sessions == null ? -1 : sessions.size())
                + " autoOpened=" + autoOpened);
        if (session.sid == null) return;
        for (Map<String, Object> row : sessions) {
            String rid = ContentFormat.str(row.get("session_id"),
                    ContentFormat.str(row.get("id"), ""));
            if (session.sid.equals(rid)) {
                android.util.Log.i("HermesTheme", "restoreChat: 找到 row，重新加载");
                sessionOpen.open(row);
                return;
            }
        }
        android.util.Log.i("HermesTheme", "restoreChat: 列表里没找到当前会话，回退为直接加载历史");
        reloadCurrentSession();
    }

    /** 本次是不是界面重建（主题/字号变化），而不是首次进入。 */
    boolean isUiRebuild() {
        return uiRebuild;
    }

    private boolean ComposerControllerSafe() {
        return hosts != null && client != null;
    }

    /** 按 resume 的真实状态校正「停止 / 发送」按钮与世代（实现见 TurnSyncController）。 */
    void syncTurnState() {
        if (turnSync == null) turnSync = new TurnSyncController(hosts.turnSyncHost());
        turnSync.sync();
    }

    // ================= 消息渲染（Mini 版式）=================

    TextView addUserMessage(String text, List<Uri> images, List<String> dataUris,
                                    List<String> localPaths) {
        return messages.addUserMessage(text, images, dataUris, localPaths);
    }

    TextView addUserMessage(String text, List<Uri> images) {
        return messages.addUserMessage(text, images);
    }

    TextView addAssistantMessage(String text) { return messages.addAssistantMessage(text); }
    void applyAssistant(TextView t, String text) { messages.applyAssistant(t, text); }
    void addSystemMessage(String text, boolean error) { messages.addSystemMessage(text, error); }

    /** 长按复制。 */
    void copyText(String text) { PlatformActions.copyText(this, text); }

    // ---- 本机图片缓存与发送队列：渲染在 SentImageStore / OutboxController ----

    /** 从 resume 结果里读当前回合的世代（不同内核版本字段名不同）。 */
    Long generationOf(String sid, String prof) { return TurnSyncController.generationOf(client, sid, prof); }


    static Long longOf(Object v) { return ContentFormat.longOf(v); }

    /** 历史消息里的 reasoning 字段抽成纯文本；没有就返回空串。 */
    String reasoningOf(Map<String, Object> row) { return ContentFormat.reasoningOf(row); }

    // 滚动三件套（实现见 ChatScroller：不用 fullScroll，避免抢走输入焦点）
    void scrollToBottomNoFocus() { if (chatScroller != null) chatScroller.scrollToBottomNoFocus(); }
    void scrollBottom() { if (chatScroller != null) chatScroller.scrollBottom(); }
    void scrollIfFollowing() { if (chatScroller != null) chatScroller.scrollIfFollowing(); }
    private boolean isAtBottom() { return chatScroller == null || chatScroller.isAtBottom(); }

    // ================= 其它 =================

    void paintProfileChip() {
        if (nameView == null) return;
        String title = session.row == null ? "" : str(session.row.get("title"), "");
        if (title.isEmpty()) title = "新会话";
        String prof = profileDisplayName(profile);
        if (prof == null || prof.isEmpty()) prof = "Hermes";
        nameView.setText(prof);
        if (sessionNameView != null) {
            sessionNameView.setText(title);
            sessionNameView.setTextColor(nameView.getCurrentTextColor());
        }
        refreshComposerHint();
    }

    /** 设置页已迁到 SettingsView；保留这个委托给顶栏按钮。 */
    void openSettings() {
        if (settings != null) settings.open();
    }

    @SuppressWarnings("deprecation")   // minSdk 21 环境无 AndroidX dispatcher
    @Override
    public void onBackPressed() {
        if (drawerIsOpen()) closeDrawer();
        else super.onBackPressed();
    }

    /** 只重建界面（主题/字号）：配置变化时保留连接，见 Teardown。 */
    void recreateKeepingConnection() { recreate(); }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (sessionActions != null) sessionActions.shutdown();
        Teardown.run(cards == null ? null : cards::stop, ui, net, client,
                isFinishing(), isChangingConfigurations());
    }

    // ================= 工具（转发到 ContentFormat，保持既有调用点不变） =================

    static String str(Object o, String def) { return ContentFormat.str(o, def); }
    static double num(Object o) { return ContentFormat.num(o); }
    static boolean boolOf(Object o) { return ContentFormat.boolOf(o); }
    static String join(String sep, String a, String b) { return ContentFormat.join(sep, a, b); }
    static String sourceLabel(String src) { return ContentFormat.sourceLabel(src); }
    String textOf(Object content) { return ContentFormat.textOf(content); }
    java.util.List<String> attachPathsOf(Object content) { return ContentFormat.attachPathsOf(content); }
    String timeLabel(Object ts) { return ContentFormat.timeLabel(ts); }

    /** 小工具：把 Object 当 List<Object> 用。 */
    static final class JsonList {
        static List<Object> of(Object o) { return ContentFormat.listOf(o); }
    }

    int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

}
