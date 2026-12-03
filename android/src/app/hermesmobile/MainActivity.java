/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
 */
package app.hermesmobile;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.text.method.ScrollingMovementMethod;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import app.hermesmobile.core.HermesClient;
import app.hermesmobile.core.Json;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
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
    int BG = Color.parseColor("#111214");
    int SURFACE = Color.parseColor("#1B1D22");
    int PANEL = Color.parseColor("#17181C");
    int RAISED = Color.parseColor("#2A2C32");
    int FG = Color.parseColor("#ECECF1");
    int MUTED = Color.parseColor("#8E919C");
    int LINE = Color.parseColor("#2A2C33");
    int ACCENT = Color.parseColor("#8A7CFF");
    int USER_BG = Color.parseColor("#4B3FC4");
    int CODE_BG = Color.parseColor("#24262C");

    boolean lightTheme = false;
    float msgFontScale = 1f;

    /** 读取主题 / 字号设置并覆盖颜色（必须在 buildUi 之前调用）。 */
    private void applyTheme() {
        android.content.SharedPreferences sp = getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE);
        lightTheme = "light".equals(sp.getString("theme", "dark"));
        msgFontScale = sp.getFloat("font_scale", 1f);
        Dialogs.setTheme(lightTheme);   // 所有弹窗共用一套调色板
        if (!lightTheme) return;
        BG = Color.parseColor("#F3F4F7");
        SURFACE = Color.parseColor("#FFFFFF");
        PANEL = Color.parseColor("#FFFFFF");
        RAISED = Color.parseColor("#E9EBF0");
        FG = Color.parseColor("#16181D");
        MUTED = Color.parseColor("#6A6E7A");
        LINE = Color.parseColor("#DFE1E8");
        ACCENT = Color.parseColor("#6C5CE7");
        USER_BG = Color.parseColor("#6C5CE7");
        CODE_BG = Color.parseColor("#EFF0F4");
    }

    private static final int REQ_IMAGE = 1001;
    private static final int REQ_FILE = 1002;

    private static HermesClient shared;

    public static void share(HermesClient client) {
        shared = client;
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();

    private HermesClient client;
    private String profile = "default";
    /** profile → 最近一条会话的「标题 · 时间」，用于机器人行的进度显示。 */
    private final Map<String, String> profileActivity = new LinkedHashMap<>();
    private final List<Map<String, Object>> sessions = new ArrayList<>();
    /** 侧栏「定时任务」段（已抽到 CronSection，见 1.12 重构）。 */
    private CronSection cronSection;
    /** 侧栏会话列表渲染（已抽到 SidebarRenderer，见 1.14 重构）。 */
    private SidebarRenderer sidebar;
    /** 审批卡的样式/尺寸来源（卡片本体已抽到 ApprovalCard，见 1.15 重构）。 */
    private ApprovalCard.Host cardHost;
    /** 侧栏刷新去抖：别的会话有动静时只排一次，避免一阵事件把列表刷爆。 */
    private boolean sidebarRefreshQueued;
    /** 侧栏"定时任务"段：job 级列表（不是执行历史）。执行历史太多会把侧栏刷爆。 */
    private final List<Map<String, Object>> cronJobs = new ArrayList<>();
    /** 已归档会话（默认收起，点「已归档 (N)」展开）。 */
    private final List<Map<String, Object>> archivedSessions = new ArrayList<>();
    private boolean showArchived = false;
    /** 服务端搜索结果（跨全部历史，不只已加载那一页）。 */
    private final List<Map<String, Object>> searchHits = new ArrayList<>();
    private int searchToken = 0;
    private final List<Map<String, Object>> msgSessions = new ArrayList<>();
    private final List<Map<String, Object>> profiles = new ArrayList<>();
    private final List<String> attachedImages = new ArrayList<>();
    private final List<Map<String, Object>> pendingAttachments = new ArrayList<>();
    /** 已上传图片的 path → 本地 Uri，发送时用它画缩略图。 */
    private final Map<String, Uri> attUriByPath = new java.util.LinkedHashMap<>();
    /** 最近一条自己发的气泡：发送结果回来时要在它上面标降级提示。 */
    private TextView lastUserBubble = null;
    /** 任务卡：todo.updated 事件与 resume 的 todo_state 都喂给它。 */
    private LinearLayout todoBox;
    /** 任务卡渲染（已抽到 TodoCard，见 1.13 重构）。 */
    private TodoCard todoCard;
    /** 挂在界面上的问题卡：prompt_id -> 卡片 View（clarify.settled / 别的设备答过时按 id 移除）。 */
    private final java.util.LinkedHashMap<String, View> clarifyCards = new java.util.LinkedHashMap<>();
    /** 已经渲染过的审批卡，避免事件与补拉重复画。 */
    private final java.util.Set<String> shownApprovals = new java.util.HashSet<>();

    private FrameLayout root;
    private FrameLayout chatLayer;
    private ScrollView chatScroll;
    private LinearLayout chatBox;
    private LinearLayout chipRow;
    private LinearLayout approvalBox;
    private TextView emptyState;
    private TextView nameView;
    private TextView statusView;
    private EditText input;
    private View drawer;
    private View scrim;
    private LinearLayout drawerList;

    private boolean drawerOpen;
    private boolean wsReady;
    private volatile boolean connecting;
    private boolean retryScheduled;
    private long reconnectDelayMs = 4000L;   // 重连退避起点，连上后归位
    private String lastStatus = "连接中…";

    private String currentSid;
    private TextView streamingBubble;
    private final StringBuilder streamingText = new StringBuilder();

    // ---- 思考过程（reasoning.delta / thinking.delta）----
    /** 一张思考卡的独立状态：历史卡与实时卡各一份，展开状态互不干扰。 */
    private static final class Think {
        LinearLayout card;
        TextView head;
        TextView body;
        final StringBuilder text = new StringBuilder();
        long startedAt;
        long lastRender;
        long seconds;
        int frames;
        boolean expanded;
        boolean live;
    }

    private boolean showReasoning = true;
    private boolean markdownOn = true;
    /** 回合结束时播提示音（WebApp 也有），设置里可关。 */
    private boolean doneSound = true;
    private String lastApprovalId;   // 同一条审批只响一次
    private long lastStreamRender;
    private Think think;            // 本轮正在写的思考卡；null 表示本轮还没有/已收尾
    private TextView reasoningRow;  // 抽屉里的开关行
    private TextView markdownRow;
    private TextView profileView;    // 顶栏右侧：当前 profile 名
    private LinearLayout thinkBox;   // 实时思考卡停靠区（输入栏上方）

    // ---- 发送队列：回合进行中再发就排队，回合结束后自动发下一条 ----
    private LinearLayout outboxBox;
    private final List<String> outbox = new ArrayList<>();
    private boolean turnRunning;
    private TextView sendBtn;
    private String sessionFilter = "";
    private int msgLimit = 60;                       // 历史分页：一次加载多少条
    private Map<String, Object> currentRow;          // 当前会话行（加载更早时要用）
    private boolean wantTop;                         // 重载后停在顶部
    private Long currentGeneration;                   // 当前回合的 execution_generation（停止要用）
    private int lastBottomH;                          // 底部停靠区（思考/队列/任务/审批）实际高度
    private boolean autoOpened;                       // 启动时自动回到上次会话，只做一次
    private volatile boolean chatsMerged;            // 会话列表已成功合并 session.list(include_hidden)
    private final long startedAtMs = android.os.SystemClock.elapsedRealtime();
    private static final long STARTUP_WAIT_MS = 5000L;
    private static final long PLACEHOLDER_WAIT_MS = 20000L;   // 等列表合并（含 hidden）最多这么久再占位新建
    private String pendingProfileOpen;                // 切 bot 时会话列表还没合并：等合并后再决定打开
    private boolean openedPlaceholder;                // 当前会话是"列表还没到就占位新建"的空会话，合并后要换掉
    private boolean followBottom = true;              // 用户是否贴在底部（贴底时新内容自动跟着滚）

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        client = shared;
        if (client == null) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        showReasoning = getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE)
                .getBoolean("show_reasoning", true);
        markdownOn = getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE)
                .getBoolean("markdown", true);
        doneSound = getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE)
                .getBoolean("done_sound", true);
        applyTheme();
        reasoningEffort = getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE)
                .getString("reasoning_effort", "");
        buildUi();
        takeSharedText(getIntent());
        connectWs();
        loadProfiles();
        loadModelInfo();
        // WS 一直连不上时别让界面停着不动：等够 STARTUP_WAIT_MS 就按现有列表退化
        ui.postDelayed(this::autoOpenLast, STARTUP_WAIT_MS);
    }

    // ================= 界面 =================

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        chatLayer = new FrameLayout(this);
        root.addView(chatLayer, match());

        chatScroll = new ScrollView(this);
        chatScroll.setVerticalScrollBarEnabled(false);
        chatScroll.setClipToPadding(false);
        chatBox = new LinearLayout(this);
        chatBox.setOrientation(LinearLayout.VERTICAL);
        applyChatBottomPadding();
        chatScroll.addView(chatBox, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (android.os.Build.VERSION.SDK_INT >= 23) {   // setOnScrollChangeListener 是 23 才有的
            chatScroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
                followBottom = isAtBottom();
            });
        }
        // 内容变化（新气泡、思考卡变高、字体放大、键盘收起）都可能把最后一条挤到输入栏下面，
        // 只要用户原来贴着底部，每次布局结束后再压一次到底。
        chatBox.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            if (!followBottom) return;
            chatScroll.post(() -> {
                if (followBottom) scrollToBottomNoFocus();
            });
        });
        chatLayer.addView(chatScroll, match());

        emptyState = new TextView(this);
        emptyState.setText("需要我做什么？");
        emptyState.setTextColor(FG);
        emptyState.setTextSize(23);
        emptyState.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        emptyState.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams emptyLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        emptyLp.gravity = Gravity.CENTER;
        emptyLp.bottomMargin = dp(60);
        chatLayer.addView(emptyState, emptyLp);

        // 底部：审批卡 + 附件条 + 输入胶囊
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(10), 0, dp(10), dp(10));
        bottom.setBackgroundColor(BG);   // 不透明：避免消息文字从输入栏上下缝隙里透出来

        // 任务卡（进度）——放最上面，跟着审批卡一起贴在输入框上方
        todoBox = new LinearLayout(this);
        todoBox.setOrientation(LinearLayout.VERTICAL);
        todoBox.setVisibility(View.GONE);
        bottom.addView(todoBox);

        todoCard = new TodoCard(new TodoCard.Host() {
            public Activity activity() { return MainActivity.this; }
            public LinearLayout container() { return todoBox; }
            public int dp(int v) { return MainActivity.this.dp(v); }
            public int colorText() { return FG; }
            public int colorMuted() { return MUTED; }
            public int colorAccent() { return ACCENT; }
            public int colorSurface() { return SURFACE; }
            public int colorLine() { return LINE; }
            public void onCardLayoutChanged() {
                applyChatBottomPadding();
                if (followBottom) scrollBottom();
            }
        });

        cardHost = new ApprovalCard.Host() {
            public Activity activity() { return MainActivity.this; }
            public int dp(int v) { return MainActivity.this.dp(v); }
            public int colorSurface() { return SURFACE; }
            public int colorLine() { return LINE; }
            public int colorText() { return FG; }
            public int colorMuted() { return MUTED; }
            public int colorRaised() { return RAISED; }
            public int maxBodyHeightPx() {
                return (int) (getResources().getDisplayMetrics().heightPixels * 0.28f);
            }
        };

        // 实时思考卡：停靠在输入栏上方，不进聊天流（回合结束才收进消息里）
        thinkBox = new LinearLayout(this);
        thinkBox.setOrientation(LinearLayout.VERTICAL);
        thinkBox.setVisibility(View.GONE);
        // 别紧贴输入胶囊，留一口气
        thinkBox.setPadding(0, 0, 0, dp(10));
        bottom.addView(thinkBox);

        // 发送队列（回合进行中排队的消息）
        outboxBox = new LinearLayout(this);
        outboxBox.setOrientation(LinearLayout.VERTICAL);
        outboxBox.setVisibility(View.GONE);
        outboxBox.setPadding(0, 0, 0, dp(10));
        bottom.addView(outboxBox);

        approvalBox = new LinearLayout(this);
        approvalBox.setOrientation(LinearLayout.VERTICAL);
        bottom.addView(approvalBox);

        chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(dp(4), 0, dp(4), dp(6));
        chipRow.setVisibility(View.GONE);
        bottom.addView(chipRow);

        bottom.addView(buildComposer());
        bottom.addView(buildStatsRow());

        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM;
        chatLayer.addView(bottom, blp);

        // 底部停靠区（任务卡/思考卡/队列卡/审批卡）变高时，把聊天区留白同步抬高，
        // 否则内容会被这些卡挡住看不到。
        // 注意：不能只用 isAtBottom() 判断"用户是不是跟在底部"——卡片一次变高可能超过
        // 80dp 的容差，会误判成"用户往上翻了"从而不跟随，最后一条就半截被卡片压住。
        // 用 followBottom（只由用户自己的滚动改变）作为意图来源。
        bottom.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int h = v.getHeight();
            if (h == lastBottomH) return;
            boolean wasFollowing = followBottom || isAtBottom();
            lastBottomH = h;
            applyChatBottomPadding();
            if (wasFollowing) {
                followBottom = true;
                scrollBottom();
                // 新的 padding 可能这一帧还没参与布局，再补一次到底
                chatScroll.post(() -> {
                    if (followBottom) scrollToBottomNoFocus();
                });
            }
        });

        chatLayer.addView(buildTopBar(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scrim = new View(this);
        scrim.setBackgroundColor(Color.parseColor("#8C000000"));
        scrim.setAlpha(0f);
        scrim.setVisibility(View.GONE);
        scrim.setOnClickListener(v -> closeDrawer());
        root.addView(scrim, match());

        drawer = buildDrawer();
        int dw = (int) (getResources().getDisplayMetrics().widthPixels * 0.84f);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dw, ViewGroup.LayoutParams.MATCH_PARENT);
        dlp.gravity = Gravity.START;
        drawer.setTranslationX(-dw);
        root.addView(drawer, dlp);

        setContentView(root);
    }

    private View buildTopBar() {
        // 贴顶、不透明：内容滚到后面不会透出来
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(12), dp(12), dp(8));
        wrap.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        // 左：侧栏
        TextView menu = new TextView(this);
        menu.setText("☰");
        menu.setTextSize(18);
        menu.setTextColor(FG);
        menu.setGravity(Gravity.CENTER);
        GradientDrawable mb = new GradientDrawable();
        mb.setColor(SURFACE);
        mb.setCornerRadius(dp(22));
        menu.setBackground(mb);
        menu.setOnClickListener(v -> openDrawer());
        bar.addView(menu, new LinearLayout.LayoutParams(dp(44), dp(44)));

        // 中：当前会话标题 +（下面一行小字）连接状态
        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER_HORIZONTAL);

        nameView = new TextView(this);
        nameView.setText("Hermes");
        nameView.setTextColor(FG);
        nameView.setTextSize(16);
        nameView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        nameView.setSingleLine(true);
        nameView.setGravity(Gravity.CENTER);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        center.addView(nameView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        statusView = new TextView(this);
        statusView.setText(lastStatus);
        statusView.setTextColor(MUTED);
        statusView.setTextSize(11);
        statusView.setSingleLine(true);
        statusView.setGravity(Gravity.CENTER);
        statusView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(1);
        center.addView(statusView, slp);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(10);
        clp.rightMargin = dp(10);
        bar.addView(center, clp);

        // 标题区手势：单击回到最新，双击刷新会话
        final android.view.GestureDetector tap = new android.view.GestureDetector(this,
                new android.view.GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onSingleTapConfirmed(android.view.MotionEvent e) {
                        if (currentSid == null) return true;
                        followBottom = true;
                        scrollBottom();
                        return true;
                    }

                    @Override
                    public boolean onDoubleTap(android.view.MotionEvent e) {
                        refreshCurrentSession();
                        return true;
                    }
                });
        center.setClickable(true);
        center.setOnTouchListener((v, ev) -> tap.onTouchEvent(ev));

        // 右：当前 profile 名 + ⓘ
        profileView = new TextView(this);
        profileView.setText(profile);
        profileView.setTextColor(ACCENT);
        profileView.setTextSize(11);
        profileView.setSingleLine(true);
        profileView.setMaxWidth(dp(96));
        profileView.setEllipsize(TextUtils.TruncateAt.END);
        profileView.setPadding(dp(9), dp(4), dp(9), dp(4));
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(SURFACE);
        pbg.setCornerRadius(dp(12));
        profileView.setBackground(pbg);
        profileView.setOnClickListener(v -> openDrawer());
        bar.addView(profileView);

        // 底部分隔线，和内容分开
        View hairline = new View(this);
        hairline.setBackgroundColor(LINE);
        wrap.addView(hairline, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        return wrap;
    }

    private View buildComposer() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(6), dp(6), dp(6), dp(6));
        GradientDrawable rb = new GradientDrawable();
        rb.setColor(SURFACE);
        rb.setCornerRadius(dp(24));
        row.setBackground(rb);
        row.setElevation(dp(10));

        // ＋ 附件
        TextView plus = new TextView(this);
        plus.setText("＋");
        plus.setTextSize(20);
        plus.setTextColor(Color.parseColor("#C9CBD3"));
        plus.setGravity(Gravity.CENTER);
        plus.setIncludeFontPadding(false);
        plus.setOnClickListener(v -> pickAttachment());
        row.addView(plus, new LinearLayout.LayoutParams(dp(38), dp(38)));

        input = new EditText(this);
        input.setHint("发消息…");
        input.setHintTextColor(Color.parseColor("#6B6E78"));
        input.setTextColor(FG);
        input.setTextSize(15);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setMaxLines(6);
        input.setMinHeight(dp(38));
        input.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        input.setIncludeFontPadding(false);
        input.setPadding(dp(8), dp(4), dp(8), dp(4));
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN && !event.isShiftPressed())) {
                send();
                return true;
            }
            return false;
        });
        row.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sendBtn = new TextView(this);
        sendBtn.setText("↑");
        sendBtn.setTextSize(18);
        sendBtn.setGravity(Gravity.CENTER);
        sendBtn.setIncludeFontPadding(false);
        sendBtn.setTextColor(Color.WHITE);
        GradientDrawable sb = new GradientDrawable();
        sb.setShape(GradientDrawable.OVAL);
        sb.setColor(ACCENT);
        sendBtn.setBackground(sb);
        sendBtn.setOnClickListener(v -> {
            boolean hasText = input.getText().length() > 0 || !pendingAttachments.isEmpty();
            if (turnRunning && !hasText) stopTurn(); else send();   // send() 在回合中会自己排队
        });
        // 输入框有字没字，按钮外观不一样（回合中：空=停止，有字=排队发送）
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(android.text.Editable s) {
                paintSendButton();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(38), dp(38));
        slp.leftMargin = dp(2);
        row.addView(sendBtn, slp);
        return row;
    }

    private View buildDrawer() {
        LinearLayout pane = new LinearLayout(this);
        pane.setOrientation(LinearLayout.VERTICAL);
        pane.setBackgroundColor(PANEL);
        pane.setPadding(0, dp(40), 0, 0);
        pane.setElevation(dp(16));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(18), dp(6), dp(12), dp(10));

        TextView title = new TextView(this);
        title.setText("Hermes");
        title.setTextColor(FG);
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 齿轮：设置（思考过程 / Markdown / 换服务器）
        TextView gear = new TextView(this);
        gear.setText("⚙");
        gear.setTextSize(19);
        gear.setTextColor(MUTED);
        gear.setGravity(Gravity.CENTER);
        gear.setPadding(dp(10), dp(4), dp(6), dp(4));
        gear.setOnClickListener(v -> openSettings());
        head.addView(gear);

        pane.addView(head);

        // 会话搜索（只过滤已加载的列表，本地即时匹配）
        EditText search = new EditText(this);
        search.setHint("搜索会话");
        search.setTextColor(FG);
        search.setHintTextColor(MUTED);
        search.setTextSize(14);
        search.setSingleLine(true);
        search.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(SURFACE);
        sbg.setCornerRadius(dp(12));
        sbg.setStroke(dp(1), LINE);
        search.setBackground(sbg);
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(android.text.Editable s) {
                sessionFilter = s == null ? "" : s.toString().trim();
                renderDrawer();
                if (sessionFilter.length() >= 2) serverSearch(sessionFilter);
                else if (!searchHits.isEmpty()) {
                    searchHits.clear();
                    renderDrawer();
                }
            }
        });
        LinearLayout.LayoutParams slp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp2.leftMargin = dp(16);
        slp2.rightMargin = dp(16);
        slp2.bottomMargin = dp(6);
        pane.addView(search, slp2);

        TextView newRow = new TextView(this);
        newRow.setText("＋  新建会话");
        newRow.setTextColor(FG);
        newRow.setTextSize(15);
        newRow.setPadding(dp(18), dp(12), dp(18), dp(12));
        newRow.setOnClickListener(v -> {
            closeDrawer();
            newChat();
        });
        pane.addView(newRow);

        // 思考过程 / Markdown / 换服务器：都收进右上角的齿轮设置里（openSettings）

        View divider = new View(this);
        divider.setBackgroundColor(LINE);
        LinearLayout.LayoutParams dvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dvLp.leftMargin = dp(18);
        dvLp.rightMargin = dp(18);
        dvLp.topMargin = dp(6);
        pane.addView(divider, dvLp);

        ScrollView ds = new ScrollView(this);
        ds.setVerticalScrollBarEnabled(false);
        drawerList = new LinearLayout(this);
        drawerList.setOrientation(LinearLayout.VERTICAL);
        drawerList.setPadding(dp(10), dp(8), dp(10), dp(24));

        cronSection = new CronSection(new CronSection.Host() {
            public Activity activity() { return MainActivity.this; }
            public LinearLayout container() { return drawerList; }
            public HermesClient client() { return MainActivity.this.client; }
            public String profile() { return MainActivity.this.profile; }
            public int dp(int v) { return MainActivity.this.dp(v); }
            public int colorText() { return FG; }
            public int colorMuted() { return MUTED; }
            public int colorAccent() { return ACCENT; }
            public java.util.concurrent.Executor net() { return net; }
            public void post(Runnable r) { ui.post(r); }
            public void toast(String text) { Toast.makeText(MainActivity.this, text, Toast.LENGTH_SHORT).show(); }
            public void setStatus(String text) { MainActivity.this.setStatus(text); }
            public void refresh() { refreshChatList(); }
            public void openRun(java.util.Map<String, Object> row) { openSession(row); }
            public void closeDrawer() { MainActivity.this.closeDrawer(); }
        });

        sidebar = new SidebarRenderer(new SidebarRenderer.Host() {
            public Activity activity() { return MainActivity.this; }
            public LinearLayout container() { return drawerList; }
            public int dp(int v) { return MainActivity.this.dp(v); }
            public int colorText() { return FG; }
            public int colorMuted() { return MUTED; }
            public int colorAccent() { return ACCENT; }
            public int colorHighlight() { return RAISED; }
            public String currentSid() { return currentSid; }
            public String str(Object o, String def) { return MainActivity.str(o, def); }
            public boolean boolOf(Object o) { return MainActivity.boolOf(o); }
            public boolean isUnread(java.util.Map<String, Object> row) { return MainActivity.this.isUnread(row); }
            public String timeLabel(Object v) { return MainActivity.this.timeLabel(v); }
            public String sourceLabel(String src) { return MainActivity.sourceLabel(src); }
            public String join(String sep, String a, String b) { return MainActivity.join(sep, a, b); }
            public String groupLabel(java.util.Map<String, Object> row) { return MainActivity.this.groupLabel(row); }
            public void openSession(java.util.Map<String, Object> row) { MainActivity.this.openSession(row); }
            public void sessionMenu(java.util.Map<String, Object> row) { MainActivity.this.sessionMenu(row); }
            public void closeDrawer() { MainActivity.this.closeDrawer(); }
            public void markAllRead() { MainActivity.this.markAllRead(); }
            public void renderBotsSection() { MainActivity.this.renderBotsSection(); }
            public CronSection cronSection() { return cronSection; }
            public java.util.List<java.util.Map<String, Object>> sessions() { return sessions; }
            public java.util.List<java.util.Map<String, Object>> searchHits() { return searchHits; }
            public java.util.List<java.util.Map<String, Object>> msgSessions() { return msgSessions; }
            public java.util.List<java.util.Map<String, Object>> archivedSessions() { return archivedSessions; }
            public String filter() { return sessionFilter; }
            public boolean showArchived() { return showArchived; }
            public void setShowArchived(boolean v) { showArchived = v; }
        });
        ds.addView(drawerList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        pane.addView(ds, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return pane;
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
    }

    // ================= 抽屉 =================

    private void openDrawer() {
        if (drawerOpen) return;
        drawerOpen = true;
        scrim.setVisibility(View.VISIBLE);
        ObjectAnimator sa = ObjectAnimator.ofFloat(scrim, "alpha", 0f, 1f);
        sa.setDuration(200);
        sa.start();
        ObjectAnimator da = ObjectAnimator.ofFloat(drawer, "translationX", drawer.getTranslationX(), 0f);
        da.setDuration(240);
        da.setInterpolator(new DecelerateInterpolator(1.6f));
        da.start();
    }

    private void closeDrawer() {
        if (!drawerOpen) return;
        drawerOpen = false;
        int dw = drawer.getWidth() > 0 ? drawer.getWidth()
                : (int) (getResources().getDisplayMetrics().widthPixels * 0.84f);
        ObjectAnimator da = ObjectAnimator.ofFloat(drawer, "translationX", drawer.getTranslationX(), -dw);
        da.setDuration(200);
        da.start();
        ObjectAnimator sa = ObjectAnimator.ofFloat(scrim, "alpha", scrim.getAlpha(), 0f);
        sa.setDuration(200);
        sa.start();
        ui.postDelayed(() -> {
            if (!drawerOpen) scrim.setVisibility(View.GONE);
        }, 220);
    }

    private void renderDrawer() {
        if (drawerList == null) return;
        paintProfileChip();
        cronSection.setJobs(cronJobs);
        sidebar.render();
    }

    /** 服务端搜索（防抖 350ms，丢弃过期结果）。 */
    private void serverSearch(final String q) {
        final int token = ++searchToken;
        ui.postDelayed(() -> bg(() -> {
            if (token != searchToken) return;
            try {
                final List<Map<String, Object>> hits = client.searchSessions(q, profile, 20);
                ui.post(() -> {
                    if (token != searchToken) return;
                    searchHits.clear();
                    searchHits.addAll(hits);
                    renderDrawer();
                });
            } catch (Exception ignored) {
                // 搜索失败就退回本地过滤，不打扰用户
            }
        }), 350);
    }

    /** 把当前列表里所有未读会话标为已读（服务端写 last_read_at，多端一致）。 */
    private void markAllRead() {
        bg(() -> {
            int n = 0;
            for (Map<String, Object> row : new ArrayList<>(sessions)) {
                if (!boolOf(row.get("unread"))) continue;
                String id = str(row.get("session_id"), str(row.get("id"), ""));
                if (id.isEmpty()) continue;
                try {
                    client.markRead(id, false, profile);
                    row.put("unread", false);
                    n++;
                } catch (Exception ignored) {
                }
            }
            final int cnt = n;
            ui.post(() -> {
                renderDrawer();
                Toast.makeText(this, cnt == 0 ? "没有未读会话" : "已全部标为已读（" + cnt + "）",
                        Toast.LENGTH_SHORT).show();
            });
        });
    }

    /** 分组小标题（机器人 / 会话）。 */
    private TextView sectionLabel(String text) {
        TextView h = new TextView(this);
        h.setText(text);
        h.setTextColor(MUTED);
        h.setTextSize(11);
        h.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        h.setPadding(dp(10), dp(14), dp(10), dp(6));
        return h;
    }

    /** 机器人列表：每个 profile 一行，当前的在用项高亮；点一行即切到该 profile 并重拉会话。 */
    private void renderBotsSection() {
        drawerList.addView(sectionLabel("机器人"));
        if (profiles.isEmpty()) {
            TextView one = new TextView(this);
            one.setText(profile.isEmpty() ? "default" : profile);
            one.setTextColor(ACCENT);
            one.setTextSize(15);
            one.setPadding(dp(10), dp(10), dp(10), dp(10));
            drawerList.addView(one);
            return;
        }
        for (Map<String, Object> p : profiles) {
            drawerList.addView(botRow(p));
        }
    }

    private View botRow(final Map<String, Object> p) {
        final String name = str(p.get("name"), "default");
        boolean active = name.equals(profile);
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(dp(10), dp(9), dp(10), dp(9));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(active ? RAISED : Color.TRANSPARENT);
        bg.setCornerRadius(dp(12));
        item.setBackground(bg);

        TextView t = new TextView(this);
        String label = str(p.get("bot_title"), str(p.get("title"), ""));
        if (label.isEmpty()) label = str(p.get("display_name"), "");
        if (label.isEmpty()) label = name;   // 侧栏只展示显示名，不再拼 profile id
        t.setText(label);
        t.setTextColor(active ? ACCENT : FG);
        t.setTextSize(15);
        t.setTypeface(Typeface.DEFAULT, active ? Typeface.BOLD : Typeface.NORMAL);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);

        LinearLayout labelRow = new LinearLayout(this);
        labelRow.setOrientation(LinearLayout.HORIZONTAL);
        labelRow.setGravity(Gravity.CENTER_VERTICAL);
        labelRow.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (active) {
            TextView cur = new TextView(this);
            cur.setText("当前");
            cur.setTextColor(Color.WHITE);
            cur.setTextSize(10);
            GradientDrawable cbg = new GradientDrawable();
            cbg.setColor(ACCENT);
            cbg.setCornerRadius(dp(9));
            cur.setBackground(cbg);
            cur.setPadding(dp(7), dp(2), dp(7), dp(2));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.leftMargin = dp(6);
            labelRow.addView(cur, clp);
        }
        item.addView(labelRow);

        // 第二行：优先显示"最近进度"（和 WebApp 机器人卡片一致），没有才退回描述
        String act = profileActivity.get(name);
        String sub = (act != null && !act.isEmpty()) ? act : str(p.get("description"), "");
        if (!sub.isEmpty()) {
            TextView d = new TextView(this);
            d.setText(sub);
            d.setTextColor(MUTED);
            d.setTextSize(11);
            d.setSingleLine(true);
            d.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = dp(2);
            item.addView(d, dlp);
        }

        item.setOnClickListener(v -> switchProfile(name));
        return item;
    }

    /** 切机器人：换 profile、高亮立刻跟上、拉该 bot 的会话并直接打开最近一个（没有就新建）。
     *  必须换掉 currentSid，否则还会往上一个 profile 的会话里发消息。 */
    private void switchProfile(String name) {
        if (name == null || name.isEmpty() || name.equals(profile)) return;
        profile = name;
        currentSid = null;
        renderDrawer();
        setStatus("切换到 " + name + "…");
        bg(() -> {
            try {
                Map<String, List<Map<String, Object>>> sl = client.sidebar(profile, 80);
                final List<Map<String, Object>> recents = fetchChats(sl.get("recents"));
                final List<Map<String, Object>> crons = loadCronJobs();
                final List<Map<String, Object>> arch = loadArchived();
                final List<Map<String, Object>> msgs = sl.get("messaging");
                ui.post(() -> {
                    sessions.clear();
                    sessions.addAll(recents);
                    cronJobs.clear();
                    cronJobs.addAll(crons);
                    archivedSessions.clear();
                    archivedSessions.addAll(arch);
                    msgSessions.clear();
                    msgSessions.addAll(msgs);
                    renderDrawer();
                    openForCurrentProfile();      // 上次打开的那条 → 最近一条 → 确认真没有才新建
                });
            } catch (Exception e) {
                ui.post(() -> {
                    setStatus("会话加载失败：" + e.getMessage());
                    renderDrawer();
                });
            }
        });
    }

    /** 把会话导出成 Markdown 并通过系统分享（不写存储权限）。 */
    private void exportSession(final String sid, final String title) {
        Toast.makeText(this, "正在整理会话…", Toast.LENGTH_SHORT).show();
        bg(() -> {
            try {
                // 单次最多 100 条（网关限制），够导出普通会话
                List<Map<String, Object>> got0 = client.messages(sid, profile, 100);
                final List<Map<String, Object>> all = got0 == null
                        ? new ArrayList<Map<String, Object>>() : got0;
                StringBuilder sb = new StringBuilder();
                sb.append("# ").append(title == null || title.isEmpty() ? "会话" : title).append("\n\n");
                for (Map<String, Object> m : all) {
                    String role = str(m.get("role"), "");
                    String text = str(m.get("content"), str(m.get("text"), ""));
                    if (text == null || text.trim().isEmpty()) continue;
                    sb.append("user".equals(role) ? "**我：**\n" : "**Hermes：**\n")
                            .append(text.trim()).append("\n\n");
                }
                final String md = sb.toString();
                final String fname = (title == null || title.isEmpty() ? "hermes-session" : title)
                        .replaceAll("[\\\\/:*?\"<>|]", "_") + ".md";
                java.io.File dir = new java.io.File(getExternalFilesDir(null), "exports");
                if (!dir.exists()) dir.mkdirs();
                java.io.File out = new java.io.File(dir, fname);
                java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
                fos.write(md.getBytes("UTF-8"));
                fos.close();
                ui.post(() -> {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("text/plain");
                    share.putExtra(Intent.EXTRA_SUBJECT, fname);
                    share.putExtra(Intent.EXTRA_TEXT, md);
                    startActivity(Intent.createChooser(share, "分享会话 Markdown"));
                    Toast.makeText(this, "已导出 " + all.size() + " 条，另存 " + out.getAbsolutePath(),
                            Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                ui.post(() -> fail("导出失败", e));
            }
        });
    }

    /** 长按消息：复制 / 引用回复 / 朗读。 */
    private void messageMenu(final String text) {
        if (text == null || text.trim().isEmpty()) return;
        Dialogs.list(this, "消息", new String[]{"复制", "引用回复", "朗读"}, which -> {
            if (which == 0) {
                copyText(text);
            } else if (which == 1) {
                String one = text.trim().replaceAll("\\s+", " ");
                if (one.length() > 120) one = one.substring(0, 120) + "…";
                String quoted = "> " + one + "\n\n";
                if (input == null) return;
                String cur = input.getText().toString();
                input.setText(quoted + cur);
                input.setSelection(input.getText().length());
                paintSendButton();
            } else if (which == 2) {
                speak(text);
            }
        });
    }

    private android.speech.tts.TextToSpeech tts;

    private void speak(final String text) {
        try {
            if (tts == null) {
                tts = new android.speech.tts.TextToSpeech(this, status -> {
                });
                tts.setLanguage(java.util.Locale.CHINA);
            }
            tts.stop();
            tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "hermes-msg");
        } catch (Exception e) {
            Toast.makeText(this, "朗读不可用：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    /** 长按会话行：重命名 / 置顶 / 归档 / 导出 / 删除。 */
    private void sessionMenu(final Map<String, Object> row) {
        final String id = str(row.get("session_id"), str(row.get("id"), ""));
        if (id.isEmpty()) return;
        final String title = str(row.get("title"), "");
        final boolean pinned = boolOf(row.get("pinned"));
        final boolean archived = boolOf(row.get("archived"));
        Dialogs.list(this, title.isEmpty() ? "会话操作" : title, new String[]{
                "重命名",
                pinned ? "取消置顶" : "置顶",
                archived ? "取消归档" : "归档",
                "导出 / 分享 Markdown",
                "删除"
        }, which -> {
            if (which == 0) {
                Dialogs.input(this, "重命名会话", title, text -> {
                    String v = text == null ? "" : text.trim();
                    if (v.isEmpty()) return;
                    bg(() -> {
                        try {
                            Map<String, Object> f = new LinkedHashMap<>();
                            f.put("title", v);
                            client.patchSession(id, f, profile);
                            ui.post(() -> {
                                loadSessions();
                                if (id.equals(currentSid)) nameView.setText(v);
                            });
                        } catch (Exception e) {
                            fail("重命名失败", e);
                        }
                    });
                });
            } else if (which == 1) {
                bg(() -> {
                    try {
                        Map<String, Object> f = new LinkedHashMap<>();
                        f.put("pinned", !pinned);
                        client.patchSession(id, f, profile);
                        ui.post(() -> {
                            // 立刻反映到界面上（hidden 会话在切片里查不到置顶状态，等刷新会看不到变化）
                            row.put("pinned", !pinned);
                            renderDrawer();
                            ui.postDelayed(this::refreshChatList, 600);
                        });
                    } catch (Exception e) {
                        fail("置顶失败", e);
                    }
                });
            } else if (which == 2) {
                bg(() -> {
                    try {
                        Map<String, Object> f = new LinkedHashMap<>();
                        f.put("archived", !archived);
                        if (!archived) f.put("pinned", false);   // 置顶的会话归档后仍会留在列表，顺手取消置顶
                        client.patchSession(id, f, profile);
                        ui.post(() -> {
                            if (!archived) sessions.remove(row);   // 归档：列表里立刻拿掉，别等服务端刷新
                            renderDrawer();
                            ui.postDelayed(this::loadSessions, 500);
                            Toast.makeText(this, archived ? "已取消归档" : "已归档", Toast.LENGTH_SHORT).show();
                        });
                    } catch (Exception e) {
                        fail("归档失败", e);
                    }
                });
            } else if (which == 3) {
                exportSession(id, title);
            } else if (which == 4) {
                Dialogs.message(this, "删除会话", "「" + (title.isEmpty() ? id : title) + "」将从列表中移除，不可恢复。",
                        new String[]{"删除", "取消"}, new Runnable[]{
                                () -> bg(() -> {
                                    try {
                                        client.deleteSession(id, profile);
                                        ui.post(() -> {
                                            if (id.equals(currentSid)) {
                                                currentSid = null;
                                                chatBox.removeAllViews();
                                                nameView.setText("Hermes");
                                                outbox.clear();
                                                renderOutbox();
                                            }
                                            sessions.remove(row);
                                            renderDrawer();
                                            loadSessions();
                                            Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show();
                                        });
                                    } catch (Exception e) {
                                        fail("删除失败", e);
                                    }
                                }),
                                null
                        });
            }
        });
    }

    private static boolean boolOf(Object o) {
        if (o instanceof Boolean) return (Boolean) o;
        if (o instanceof Number) return ((Number) o).intValue() != 0;
        return "true".equalsIgnoreCase(String.valueOf(o));
    }

    /** 统一的失败提示（后台线程里调用）。 */
    private void fail(String what, Exception e) {
        final String m = e.getMessage() == null ? "未知错误" : e.getMessage();
        ui.post(() -> {
            setStatus(what);
            Toast.makeText(this, what + "：" + m, Toast.LENGTH_LONG).show();
        });
    }

    /** 未读 = 最后活动晚于最后已读水位；last_read_at 为空表示从没读过，按口径不算未读。 */
    private boolean isUnread(Map<String, Object> row) {
        Object lr = row.get("last_read_at");
        if (lr == null) return false;
        double lrNum = num(lr);
        if (lrNum <= 0) return false;
        // 行里 last_activity_at 常为 null，真正的时间戳在 last_active / last_active_at
        double la = Math.max(num(row.get("last_activity_at")),
                Math.max(num(row.get("last_active_at")), num(row.get("last_active"))));
        return la > lrNum;
    }

    private String groupLabel(Map<String, Object> row) {
        double ts = num(row.containsKey("last_active_at") ? row.get("last_active_at") : row.get("last_active"));
        if (ts <= 0) return "更早";
        long ms = (long) (ts * 1000);
        if (ms < 1_000_000_000_000L) ms *= 1000;
        Calendar a = Calendar.getInstance();
        Calendar b = Calendar.getInstance();
        b.setTimeInMillis(ms);
        if (sameDay(a, b)) return "今天";
        a.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(a, b)) return "昨天";
        return "更早";
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    // ================= 数据 =================

    private void setStatus(String text) {
        lastStatus = text;
        if (statusView != null) statusView.setText(text);
    }

    private boolean everReady = false;

    /** 手动刷新：重新拉当前会话的历史，并把视图拉到最后一条。 */
    private void refreshCurrentSession() {
        if (currentSid == null) {
            Toast.makeText(this, "还没有打开的会话", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean found = false;
        for (Map<String, Object> row : sessions) {
            if (currentSid.equals(str(row.get("id"), ""))) {
                found = true;
                break;
            }
        }
        if (!found) {
            loadSessions();
            Toast.makeText(this, "会话列表已刷新", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, "正在刷新会话…", Toast.LENGTH_SHORT).show();
        followBottom = true;          // 手动刷新按「看最新」处理
        reloadCurrentSession();
    }

    /** 重连后重载当前会话，补齐断线期间的消息。 */
    private void reloadCurrentSession() {
        if (currentSid == null) return;
        for (Map<String, Object> row : sessions) {
            if (currentSid.equals(str(row.get("id"), ""))) {
                openSession(row);
                return;
            }
        }
    }

    /** 统一的网络线程入口：Activity 销毁后 net 已 shutdown，晚到的回调直接丢弃而不是抛异常。 */
    private void bg(Runnable task) {
        try {
            net.execute(task);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // 已经销毁，任务不再需要
        }
    }

    private void connectWs() {
        if (connecting || wsReady) return;
        connecting = true;
        bg(() -> {
            try {
                client.connect(new HermesClient.Events() {
                    @Override
                    public void onReady(Map<String, Object> payload) {
                        wsReady = true;
                        connecting = false;
                        retryScheduled = false;
                        reconnectDelayMs = 4000L;   // 连上了就把退避归零
                        HermesClient.log("gateway.ready");
                        // 连接会续期 cookie：顺手把最新的一罐加密存下来，下次启动不必再解口令
                        bg(() -> SecureStore.saveCookies(MainActivity.this, client.exportCookies()));
                        ui.post(() -> {
                            connState = CONN_READY;
                            refreshStatus();
                            // 连上后才调得了 session.list(include_hidden)，补一次列表让条数与 WebApp 对齐
                            refreshChatList();
                            // 断线时攒下的队列，重连后接着发
                            if (!turnRunning) flushOutbox();
                            // 断线补偿：重连后把断线期间的新消息补上（回合进行中不打断）
                            if (everReady && currentSid != null && !turnRunning) {
                                Toast.makeText(MainActivity.this, "连接已恢复，正在同步…", Toast.LENGTH_SHORT).show();
                                reloadCurrentSession();
                            }
                            everReady = true;
                        });
                        pullPendingApprovals();
                        syncTurnState();   // 重连后把「停止」按钮校正回来
                    }

                    @Override
                    public void onSessionEvent(String sid, String type, Map<String, Object> payload) {
                        // 串台防护：别的会话的思考 / 流式 / 审批事件不能画到当前会话上
                        boolean global = "gateway.ready".equals(type)
                                || "sessions.changed".equals(type)
                                || "platforms.changed".equals(type);
                        if (global && "sessions.changed".equals(type)) {
                            ui.post(MainActivity.this::scheduleSidebarRefresh);
                        }
                        if (!global) {
                            boolean otherSession = (currentSid == null)
                                    || (sid != null && !sid.equals(currentSid));
                            if (otherSession) {
                                // 审批不在当前会话：不画卡片，改用弹窗提醒（弹窗里能直接点选项）
                                if ("approval.request".equals(type) && sid != null) {
                                    final String fsid = sid;
                                    final Map<String, Object> fp = payload;
                                    // 事件在 WS 读线程上，弹窗必须切回 UI 线程
                                    ui.post(() -> queueCrossApproval(fsid, fp));
                                }
                                // 别的会话有回合活动 → 侧栏（未读红点 / 排序 / 标题）得跟着更新
                                if ("message.start".equals(type) || "message.complete".equals(type)
                                        || "session.info".equals(type)) {
                                    ui.post(MainActivity.this::scheduleSidebarRefresh);
                                }
                                return;
                            }
                        }
                        onEvent(type, payload);
                    }

                    @Override
                    public void onEvent(String type, Map<String, Object> payload) {
                        ui.post(() -> handleEvent(type, payload));
                    }

                    @Override
                    public void onApproval(Object requestId, Map<String, Object> params) {
                        ui.post(() -> {
                            addApprovalCard(requestId, params);
                            ringApproval(requestId);
                        });
                    }

                    @Override
                    public void onClosed(int code, String reason) {
                        wsReady = false;
                        ui.post(() -> {
                            connState = CONN_DOWN;
                            turnRunning = false;
                            paintSendButton();
                        });
                        scheduleReconnect();
                    }

                    @Override
                    public void onError(Throwable error) {
                        wsReady = false;
                        ui.post(() -> {
                            connState = CONN_DOWN;
                            turnRunning = false;
                            paintSendButton();
                        });
                        scheduleReconnect();
                    }
                });
                if (!client.awaitReady(20000)) {
                    connecting = false;
                    ui.post(() -> setStatus("等不到网关就绪"));
                    scheduleReconnect();
                }
            } catch (Exception e) {
                connecting = false;
                ui.post(() -> setStatus("WS 失败"));
                scheduleReconnect();
            }
        });
    }

    private void scheduleReconnect() {
        connecting = false;
        if (retryScheduled) return;
        retryScheduled = true;
        final long delay = reconnectDelayMs;
        // 退避：连不上时逐步拉长到 30s，避免服务器长时间不可用时空转耗电
        reconnectDelayMs = Math.min(30000L, reconnectDelayMs * 2);
        ui.postDelayed(() -> {
            retryScheduled = false;
            if (!wsReady && !isFinishing()) connectWs();
        }, delay);
    }

    private void loadProfiles() {
        bg(() -> {
            try {
                List<Map<String, Object>> list = client.profiles();
                // 每个 bot 的"最近进度"：最近一条会话标题 + 时间（和 WebApp 的机器人卡片对齐）
                final Map<String, String> activity = new LinkedHashMap<>();
                for (Map<String, Object> p : list) {
                    String n = str(p.get("name"), "default");
                    try {
                        List<Map<String, Object>> latest = client.sessions(n, 1, 0);
                        if (latest.isEmpty()) {
                            activity.put(n, "暂无会话");
                        } else {
                            Map<String, Object> s0 = latest.get(0);
                            String tt = str(s0.get("title"), str(s0.get("preview"), ""));
                            if (tt.isEmpty()) tt = "未命名会话";
                            double ts = num(s0.containsKey("last_active_at")
                                    ? s0.get("last_active_at") : s0.get("last_active"));
                            activity.put(n, join(" · ", tt, timeLabel(ts)));
                        }
                    } catch (Exception e) {
                        activity.put(n, "");
                    }
                }
                ui.post(() -> {
                    profiles.clear();
                    profiles.addAll(list);
                    profileActivity.clear();
                    profileActivity.putAll(activity);
                    // 优先回到上次用的 profile，找不到才退回 default
                    String savedProf = getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE)
                            .getString("last_profile", "");
                    String chosen = null;
                    if (!savedProf.isEmpty()) {
                        for (Map<String, Object> p : profiles) {
                            if (savedProf.equals(str(p.get("name"), ""))) {
                                chosen = savedProf;
                                break;
                            }
                        }
                    }
                    if (chosen == null) {
                        for (Map<String, Object> p : profiles) {
                            if ("default".equals(str(p.get("name"), ""))) {
                                chosen = "default";
                                break;
                            }
                        }
                    }
                    if (chosen == null) {
                        for (Map<String, Object> p : profiles) {
                            if (Boolean.TRUE.equals(p.get("is_default"))) {
                                chosen = str(p.get("name"), "default");
                                break;
                            }
                        }
                    }
                    if (chosen != null) profile = chosen;
                    renderDrawer();
                    loadSessions();
                });
            } catch (Exception e) {
                ui.post(this::loadSessions);
            }
        });
    }

    /** 启动后第一次拿到会话列表：回到上次那个会话（不在列表里就按 id 取详情，都没有才新建）。
     *  关键：列表还没合并过（WS 未就绪 / session.list 失败）时先别下结论 —— 冷启动时侧栏切片
     *  里没有 bot 自身的隐藏会话，这时候"找不到"就新建，会凭空多出一个 gui 会话。 */
    private void autoOpenLast() {
        if (autoOpened) return;
        if (!chatsMerged && !wsReady
                && android.os.SystemClock.elapsedRealtime() - startedAtMs < STARTUP_WAIT_MS) {
            setStatus("连接中…");
            return;                       // 等 gateway.ready 后的 refreshChatList 再决定
        }
        autoOpened = true;
        final String prof = profile;
        final String want = rememberedSid(prof);
        if (!want.isEmpty() && !inSessions(want)) {
            // 上次那条不在列表里（隐藏的 bot 会话就是这样）：按 id 直接取详情恢复，别新建
            bg(() -> {
                Map<String, Object> meta = null;
                boolean gone = false;
                try {
                    meta = client.sessionMeta(want, prof);
                } catch (Exception e) {
                    String why = e.getMessage() == null ? "" : e.getMessage();
                    gone = why.contains("404");   // 只有 404 才算会话没了；网络错误不能清记忆
                    HermesClient.log("恢复上次会话失败: " + why);
                }
                final Map<String, Object> row;
                if (meta != null && meta.get("last_active_at") == null
                        && meta.get("last_activity_at") != null) {
                    Map<String, Object> copy = new LinkedHashMap<>(meta);
                    copy.put("last_active_at", meta.get("last_activity_at"));
                    row = copy;      // 单会话详情不带 last_active_at，补上时间列才不会空着
                } else {
                    row = meta;
                }
                final boolean goneFinal = gone;
                ui.post(() -> {
                    if (row != null && !boolOf(row.get("archived")) && prof.equals(profile)) {
                        sessions.add(0, row);       // 补回列表（带置顶标记），置顶行不再消失
                        renderDrawer();
                        openSession(row);
                    } else {
                        if (goneFinal) forgetLastSid(prof);
                        openForCurrentProfile();
                    }
                });
            });
            return;
        }
        openForCurrentProfile();
    }

    /** 某个 bot 上次打开的会话 id（旧版本只有一份全局 last_sid，按 last_profile 兜底）。 */
    private String rememberedSid(String prof) {
        SharedPreferences sp = getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE);
        String sid = sp.getString("last_sid_" + prof, "");
        if (sid.isEmpty()) {
            String p = sp.getString("last_profile", "");
            if (prof.equals(p)) sid = sp.getString("last_sid", "");
        }
        return sid;
    }

    private void forgetLastSid(String prof) {
        getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE).edit()
                .remove("last_sid_" + prof).apply();
    }

    private boolean inSessions(String sid) {
        for (Map<String, Object> r : sessions) {
            if (sid.equals(str(r.get("session_id"), str(r.get("id"), "")))) return true;
        }
        return false;
    }

    /** 列表刷新后打开会话：上次打开的那条 → 列表最近一条 → 确认真没有才新建。
     *  列表还没合并过就挂起，等 gateway.ready 的 refreshChatList 再决定（避免盲建会话）。 */
    private void openForCurrentProfile() {
        String want = rememberedSid(profile);
        if (!want.isEmpty() && inSessions(want)) {
            for (Map<String, Object> r : sessions) {
                if (want.equals(str(r.get("session_id"), str(r.get("id"), "")))) {
                    openSession(r);
                    return;
                }
            }
        }
        // bot 的规范会话（标题固定 "Bot Chat"，服务端建、默认隐藏）：WebApp 默认就停在它上面
        openBotChatOrFallback();
        return;
    }

    /** 先按标题找 bot 的规范会话（Bot Chat），找不到再按 置顶 → 最近 → 占位新建 退化。 */
    private void openBotChatOrFallback() {
        final String prof = profile;
        if (!wsReady) {
            // 查 Bot Chat 需要 WS；没连上就先挂着，等 gateway.ready 后再决定
            if (android.os.SystemClock.elapsedRealtime() - startedAtMs < PLACEHOLDER_WAIT_MS) {
                pendingProfileOpen = profile;
                setStatus("连接中…");
                return;
            }
        }
        bg(() -> {
            Map<String, Object> found = null;
            try {
                List<Map<String, Object>> rows = client.sessionByTitle("Bot Chat", prof);
                if (!rows.isEmpty()) found = rows.get(0);
            } catch (Exception e) {
                HermesClient.log("查找 Bot Chat 失败: " + e.getMessage());
            }
            final Map<String, Object> botChat = found;
            ui.post(() -> {
                if (!prof.equals(profile)) return;      // 期间切了 bot，放弃这次结果
                if (botChat != null && !boolOf(botChat.get("archived"))) {
                    Map<String, Object> row = new LinkedHashMap<>(botChat);
                    if (row.get("last_active_at") == null && row.get("last_activity_at") != null) {
                        row.put("last_active_at", row.get("last_activity_at"));
                    }
                    String id = str(row.get("id"), str(row.get("session_id"), ""));
                    if (!inSessions(id)) sessions.add(0, row);
                    renderDrawer();
                    openSession(row);
                    return;
                }
                fallbackOpen();
            });
        });
    }

    /** Bot Chat 不存在时的退化：置顶 → 最近一条 → 等合并 → 占位新建。 */
    private void fallbackOpen() {
        for (Map<String, Object> r : sessions) {
            if (boolOf(r.get("pinned"))) {
                openSession(r);
                return;
            }
        }
        // 优先有内容的会话：空的（之前误建的空会话）不该被当成"最近一条"打开
        for (Map<String, Object> r : sessions) {
            if (num(r.get("message_count")) > 0) {
                openSession(r);
                return;
            }
        }
        if (!sessions.isEmpty()) {
            openSession(sessions.get(0));
            return;
        }
        // 列表还没合并（拿不到 hidden 会话）就先别建：等 gateway.ready 后的合并结果
        if (!chatsMerged
                && android.os.SystemClock.elapsedRealtime() - startedAtMs < PLACEHOLDER_WAIT_MS) {
            pendingProfileOpen = profile;
            setStatus("连接中…");
            return;
        }
        newChatAsPlaceholder();
    }

    /** 列表没到位时先占位新建：合并完成后会换成真正的会话来打开。 */
    private void newChatAsPlaceholder() {
        openedPlaceholder = true;
        // 冷启动占位不能弹「选 bot / 选模型」：直接用当前 bot 建，合并完成后再换成真正的会话
        createNewChat(profile, null, null);
    }

    /** 已归档会话（侧栏「已归档 (N)」用）；失败返回空表。 */
    private List<Map<String, Object>> loadArchived() {
        try {
            return client.sessionsArchived(profile, 50);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /** 定时任务段的数据：job 级列表；失败返回空表，不影响其它段。 */
    private List<Map<String, Object>> loadCronJobs() {
        try {
            return client.cronJobs(profile);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /** 当前 bot 的会话列表：侧栏切片（带 last_active/分组）与 session.list(include_hidden) 合并，
     *  条数与 WebApp 的 Bot 面板一致。WS 未就绪或失败时退回切片。 */
    private List<Map<String, Object>> fetchChats(List<Map<String, Object>> recents) {
        if (!wsReady) {
            chatsMerged = false;
            return new ArrayList<>(recents);
        }
        try {
            List<Map<String, Object>> all = client.sessionList(profile, true, 200);
            Map<String, Map<String, Object>> byId = new java.util.HashMap<>();
            for (Map<String, Object> r : recents) byId.put(str(r.get("session_id"), str(r.get("id"), "")), r);
            List<Map<String, Object>> merged = new ArrayList<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (Map<String, Object> r : all) {
                String id = str(r.get("session_id"), str(r.get("id"), ""));
                if (id.isEmpty() || !seen.add(id)) continue;
                Map<String, Object> row = new LinkedHashMap<>(r);
                Map<String, Object> ref = byId.get(id);
                Object ts = (ref != null && ref.get("last_active_at") != null)
                        ? ref.get("last_active_at") : r.get("started_at");
                row.put("last_active_at", ts);
                // 置顶/未读只有侧栏切片带，合并时必须抄过来，否则行上看不出置顶状态
                if (ref != null) {
                    row.put("pinned", boolOf(ref.get("pinned")));
                    if (ref.get("unread") != null) row.put("unread", ref.get("unread"));
                } else if (row.get("pinned") == null) {
                    row.put("pinned", false);
                }
                merged.add(row);
            }
            for (Map<String, Object> r : recents) {   // 切片独有（例如平台来源）补在末尾
                String id = str(r.get("session_id"), str(r.get("id"), ""));
                if (!seen.add(id)) continue;
                merged.add(r);
            }
            // 切片里没有的行（hidden/oneshot）拿单会话详情补 pinned/unread/archived，
            // 并且把已归档的剔掉 —— session.list 的行不带 archived，不过滤就会把归档会话又捞回来
            int missing = 0;
            for (Map<String, Object> r : merged) {
                if (!byId.containsKey(str(r.get("session_id"), str(r.get("id"), "")))) missing++;
            }
            if (missing > 0 && missing <= 20) {
                List<Map<String, Object>> archived = new ArrayList<>();
                for (Map<String, Object> r : merged) {
                    String id = str(r.get("session_id"), str(r.get("id"), ""));
                    if (byId.containsKey(id)) continue;
                    try {
                        Map<String, Object> meta = client.sessionMeta(id, profile);
                        if (meta.get("pinned") != null) r.put("pinned", boolOf(meta.get("pinned")));
                        if (meta.get("unread") != null) r.put("unread", meta.get("unread"));
                        // 未读红点是按 last_read_at 与活跃时间算的；session.list 的行没有这两个字段，
                        // 不补就永远不亮（Bot Chat 这类 hidden 会话只从这里来）。
                        if (meta.get("last_read_at") != null) r.put("last_read_at", meta.get("last_read_at"));
                        if (meta.get("last_activity_at") != null) r.put("last_activity_at", meta.get("last_activity_at"));
                        if (boolOf(meta.get("archived"))) archived.add(r);
                    } catch (Exception ignored) {
                        // 单条失败不影响列表
                    }
                }
                merged.removeAll(archived);
            }
            chatsMerged = true;
            return merged;
        } catch (Exception e) {
            chatsMerged = false;
            return new ArrayList<>(recents);
        }
    }

    /** 只刷新侧栏列表（不动当前打开的会话），用于 WS 就绪后补一次 include_hidden 合并。 */
    private void refreshChatList() {
        bg(() -> {
            try {
                Map<String, List<Map<String, Object>>> sl = client.sidebar(profile, 80);
                final List<Map<String, Object>> recents = fetchChats(sl.get("recents"));
                final List<Map<String, Object>> crons = loadCronJobs();
                final List<Map<String, Object>> arch = loadArchived();
                final List<Map<String, Object>> msgs = sl.get("messaging");
                ui.post(() -> {
                    sessions.clear();
                    sessions.addAll(recents);
                    cronJobs.clear();
                    cronJobs.addAll(crons);
                    archivedSessions.clear();
                    archivedSessions.addAll(arch);
                    msgSessions.clear();
                    msgSessions.addAll(msgs);
                    renderDrawer();
                    if (pendingProfileOpen != null && pendingProfileOpen.equals(profile)) {
                        pendingProfileOpen = null;
                        openForCurrentProfile();      // 切 bot 时挂起的打开，等合并到位再定
                    } else if (openedPlaceholder) {
                        openedPlaceholder = false;
                        openForCurrentProfile();      // 之前是占位的空会话：换成真实的（置顶 / bot chat / 最近）
                    } else {
                        autoOpenLast();               // 启动时会话：合并到位后才决定，避免误建
                    }
                });
            } catch (Exception ignored) {
                // 列表刷新失败不影响聊天
            }
        });
    }

    /**
     * 别的会话有消息 / 服务端结构变化时，把侧栏（含未读红点）刷一遍。
     * 原来这些事件被「防串台」直接丢掉，导致不在当前会话时红点永远不出现。
     */
    private void scheduleSidebarRefresh() {
        if (sidebarRefreshQueued) return;
        sidebarRefreshQueued = true;
        ui.postDelayed(() -> {
            sidebarRefreshQueued = false;
            loadSessions();
        }, 1200);
    }

    private void loadSessions() {
        bg(() -> {
            try {
                Map<String, List<Map<String, Object>>> sl = client.sidebar(profile, 80);
                final List<Map<String, Object>> recents = fetchChats(sl.get("recents"));
                final List<Map<String, Object>> crons = loadCronJobs();
                final List<Map<String, Object>> arch = loadArchived();
                final List<Map<String, Object>> msgs = sl.get("messaging");
                ui.post(() -> {
                    sessions.clear();
                    sessions.addAll(recents);
                    cronJobs.clear();
                    cronJobs.addAll(crons);
                    archivedSessions.clear();
                    archivedSessions.addAll(arch);
                    msgSessions.clear();
                    msgSessions.addAll(msgs);
                    renderDrawer();
                    if (wsReady) setStatus("已连接");
                    autoOpenLast();
                });
            } catch (Exception e) {
                ui.post(() -> setStatus("会话加载失败：" + e.getMessage()));
            }
        });
    }

    private void openSession(final Map<String, Object> row) {
        String sid = str(row.get("session_id"), str(row.get("id"), ""));
        openedPlaceholder = false;
        if (sid.isEmpty()) return;
        boolean sameSession = sid.equals(currentSid);
        currentSid = sid;
        currentRow = row;
        if (!sameSession) {
            msgLimit = 60;
            wantTop = false;
        }
        String title = str(row.get("title"), "");
        nameView.setText(title.isEmpty() ? "Hermes" : title);
        // 记住这次打开的会话：下次启动直接回到它（按 profile 各存一份，切 bot 不互相覆盖）
        getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE).edit()
                .putString("last_profile", profile)
                .putString("last_sid", sid)
                .putString("last_sid_" + profile, sid)
                .apply();
        autoOpened = true;   // 已经明确打开了某个会话，启动恢复不再插手
        paintProfileChip();
        chatBox.removeAllViews();
        approvalBox.removeAllViews();
        streamingBubble = null;
        streamingText.setLength(0);
        clearLiveThinking();
        loadOutbox();
        turnRunning = false;
        paintSendButton();
        renderOutbox();
        emptyState.setVisibility(View.GONE);
        setStatus("加载历史…");
        bg(() -> {
            try {
                List<Map<String, Object>> msgs = client.messages(sid, profile, msgLimit);
                Map<String, Object> resumed = null;
                try {
                    resumed = client.resume(sid, profile);
                } catch (Exception e) {
                    HermesClient.log("resume 失败: " + e.getMessage());
                }
                final Object todoState = resumed == null ? null : resumed.get("todo_state");
                // 会话是否还在跑：切走再切回来要能把「停止」按钮还原，否则打断不了
                final Object runningObj = resumed == null ? null : resumed.get("running");
                final boolean runningNow = Boolean.TRUE.equals(runningObj)
                        || "true".equalsIgnoreCase(String.valueOf(runningObj));
                final Long genNow = resumed == null ? null : longOf(resumed.get("execution_generation"));
                final List<Object> pending = new ArrayList<>();
                final java.util.Set<String> seenIds = new java.util.HashSet<>();
                final java.util.Set<String> seenCmds = new java.util.HashSet<>();
                // resume.prompts 带每个未决 prompt 的 execution_generation，恢复时要一起带上
                final Map<String, Object> promptGen = new java.util.HashMap<>();
                for (Object o : JsonList.of(resumed == null ? null : resumed.get("prompts"))) {
                    if (!(o instanceof Map)) continue;
                    Map<?, ?> pr = (Map<?, ?>) o;
                    String pid = str(pr.get("prompt_id"), "");
                    if (!pid.isEmpty() && pr.get("execution_generation") != null) {
                        promptGen.put(pid, pr.get("execution_generation"));
                    }
                }
                // ① REST：approval.pending 的 request_id 就是事件通道的 prompt_id（必须走 approval.respond）
                try {
                    Map<String, Object> p = client.pendingApprovals(sid, profile);
                    for (Object o : JsonList.of(p.get("approvals"))) {
                        if (!(o instanceof Map)) continue;
                        @SuppressWarnings("unchecked")
                        Map<String, Object> item = new java.util.HashMap<>((Map<String, Object>) o);
                        String rid = str(item.get("request_id"), str(item.get("prompt_id"), ""));
                        if (rid.isEmpty()) continue;
                        item.put("request_id", rid);
                        item.put("prompt_id", rid);   // 关键：走事件通道回包，并带世代重试
                        if (item.get("execution_generation") == null && promptGen.containsKey(rid)) {
                            item.put("execution_generation", promptGen.get(rid));
                        }
                        if (item.get("kind") == null) item.put("kind", "command");
                        pending.add(item);
                        seenIds.add(rid);
                        String cmd = str(item.get("command"), "");
                        if (!cmd.isEmpty()) seenCmds.add(cmd);
                    }
                } catch (Exception ignored) {
                }
                // ② resume.open_requests：srq-* 的服务端反向请求，用 result 帧回；跳过已覆盖的
                for (Object o : JsonList.of(resumed == null ? null : resumed.get("open_requests"))) {
                    if (!(o instanceof Map)) continue;
                    Map<?, ?> e = (Map<?, ?>) o;
                    Object method = e.get("method");
                    if (method == null || !"approval".equals(String.valueOf(method))) continue;
                    String rid = str(e.get("id"), "");
                    if (rid.isEmpty() || seenIds.contains(rid)) continue;
                    Object ps = e.get("params");
                    if (!(ps instanceof Map)) continue;
                    @SuppressWarnings("unchecked")
                    Map<String, Object> item = new java.util.HashMap<>((Map<String, Object>) ps);
                    String pid = str(item.get("prompt_id"), "");
                    if (!pid.isEmpty() && seenIds.contains(pid)) continue;
                    String cmd = str(item.get("command"), "");
                    if (!cmd.isEmpty() && seenCmds.contains(cmd)) continue;   // 同一条审批别出两张卡
                    item.remove("prompt_id");       // srq 回包路径不能带 prompt_id
                    item.put("request_id", rid);
                    if (item.get("kind") == null) item.put("kind", "command");
                    pending.add(item);
                    seenIds.add(rid);
                }
                ui.post(() -> {
                    for (Map<String, Object> mm : msgs) {
                        String role = str(mm.get("role"), "");
                        String text = textOf(mm.get("content"));
                        String reasoning = reasoningOf(mm);
                        if ("user".equals(role)) {
                            List<String> inline = imageUrlsOf(mm.get("content"));
                            boolean hasText = text != null && !text.trim().isEmpty();
                            if (!hasText && inline.isEmpty()) continue;
                            addUserMessage(hasText ? text : "", null, inline,
                                    hasText ? localImagesFor(sid, text) : new ArrayList<>());
                            continue;
                        }
                        if (!"assistant".equals(role)) continue;
                        // 历史里的思考过程：默认收起，点标题展开（和实时卡同款）
                        if (showReasoning && !reasoning.isEmpty()) {
                            buildThinkingCard(reasoning, false);
                        }
                        if (text == null || text.trim().isEmpty()) continue;
                        addAssistantMessage(text);
                    }
                    if (chatBox.getChildCount() > 0) emptyState.setVisibility(View.GONE);
                    // 还有更早的：顶部给一个入口，按页加大拉取条数后重绘
                    if (msgs.size() >= msgLimit) {
                        TextView more = new TextView(this);
                        more.setText("↑ 加载更早的消息");
                        more.setTextColor(ACCENT);
                        more.setTextSize(13);
                        more.setGravity(Gravity.CENTER);
                        more.setPadding(0, dp(6), 0, dp(14));
                        more.setOnClickListener(v -> {
                            msgLimit += 80;
                            wantTop = true;
                            if (currentRow != null) openSession(currentRow);
                        });
                        chatBox.addView(more, 0);
                    }
                    // 任务卡跟随会话：先清空再用 resume 带回来的 todo_state 重建
                    todoCard.reset();
                    if (todoState instanceof Map) {
                        Map<?, ?> ts = (Map<?, ?>) todoState;
                        renderTodos(mapsOf(ts.get("todos")), intOf(ts.get("revision"), 0));
                    }
                    setStatus("已连接");
                    // 统计条：轮数按历史里的用户消息数，其余走 session.stats
                    userTurns = 0;
                    for (Map<String, Object> mm : msgs) {
                        if ("user".equals(str(mm.get("role"), ""))) userTurns++;
                    }
                    lastStats = null;
                    applyStats(null);
                    refreshStats();
                    loadModelInfo();
                    // 切走再回来：如果这个会话还在跑，恢复「停止」按钮
                    turnRunning = runningNow;
                    if (runningNow && genNow != null) currentGeneration = genNow;
                    paintSendButton();
                    if (wantTop) {
                        wantTop = false;
                        chatScroll.post(() -> chatScroll.scrollTo(0, 0));
                    } else {
                        scrollBottom();
                    }
                    renderDrawer();
                    for (Object o : pending) {
                        if (o instanceof Map) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> ap = (Map<String, Object>) o;
                            addApprovalCard(ap.get("request_id"), ap);
                        }
                    }
                });
            } catch (Exception e) {
                ui.post(() -> setStatus("历史加载失败：" + e.getMessage()));
            }
        });

        // 打开即已读：服务端写 last_read_at（跨设备一致），本地顺手把红点消掉
        final String prof0 = profile;
        bg(() -> {
            try {
                client.markRead(sid, false, prof0);
                ui.post(() -> {
                    row.put("last_read_at", System.currentTimeMillis() / 1000.0);
                    renderDrawer();
                });
            } catch (Exception e) {
                HermesClient.log("标记已读失败: " + e.getMessage());
            }
        });
    }

    /**
     * 新建会话（1.19）：先选 bot，再选模型，确定后才开空白会话。
     * 会话归属由选中的 bot 决定，所以这里会顺带把 profile 切过去。
     */
    private void newChat() {
        autoOpened = true;   // 用户已明确要一个新会话，别再被启动恢复拽走
        if (!wsReady) {
            setStatus("连接中，稍后再试");
            Toast.makeText(this, "还没连上网关，等状态栏显示「已连接」再试", Toast.LENGTH_SHORT).show();
            return;
        }
        pickBotForNewChat();
    }

    /** 第一步：选 bot。列表没拉到就退回当前 bot。 */
    private void pickBotForNewChat() {
        final List<String> names = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        for (Map<String, Object> p : profiles) {
            String n = str(p.get("name"), "");
            if (n.isEmpty()) continue;
            String disp = str(p.get("display_name"), "");
            if (disp.isEmpty()) disp = str(p.get("bot_title"), "");
            if (disp.isEmpty()) disp = n;
            names.add(n);
            labels.add(n.equals(profile) ? disp + "（当前）" : disp);
        }
        if (names.isEmpty()) {
            pickModelForNewChat(profile);
            return;
        }
        Dialogs.list(this, "新建会话 · 选择 bot", labels.toArray(new String[0]), idx -> {
            if (idx < 0 || idx >= names.size()) return;
            pickModelForNewChat(names.get(idx));
        });
    }

    /** 第二步：选模型（含「跟随 bot 默认」）。 */
    private void pickModelForNewChat(final String targetProfile) {
        setStatus("读取模型列表…");
        bg(() -> {
            try {
                final Map<String, Object> opt = client.modelOptions(false, targetProfile);
                final List<String[]> rows = new ArrayList<>();
                final List<String> labels = new ArrayList<>();
                labels.add("跟随 bot 默认模型");
                final String cur = str(opt.get("model"), "");
                final String curProv = str(opt.get("provider"), "");
                for (Object po : JsonList.of(opt.get("providers"))) {
                    if (!(po instanceof Map)) continue;
                    Map<?, ?> pm = (Map<?, ?>) po;
                    String slug = str(pm.get("slug"), str(pm.get("name"), ""));
                    for (Object mo : JsonList.of(pm.get("models"))) {
                        String mid = mo == null ? "" : String.valueOf(mo);
                        if (mid.isEmpty()) continue;
                        rows.add(new String[]{slug, mid});
                        labels.add((mid.equals(cur) && slug.equals(curProv) ? mid + "（当前）" : mid)
                                + (slug.isEmpty() ? "" : "  ·  " + slug));
                    }
                }
                ui.post(() -> {
                    setStatus(wsReady ? "已连接" : lastStatus);
                    Dialogs.list(this, "选择模型 · " + targetProfile, labels.toArray(new String[0]), idx -> {
                        String prov = null, mdl = null;
                        if (idx > 0 && idx - 1 < rows.size()) {
                            String[] r = rows.get(idx - 1);
                            prov = r[0];
                            mdl = r[1];
                        }
                        pickReasoningForNewChat(targetProfile, prov, mdl);
                    });
                });
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "未知错误" : e.getMessage();
                ui.post(() -> {
                    setStatus("读取模型列表失败：" + msg);
                    Toast.makeText(this, "读取模型列表失败：" + msg, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    /** 第三步：选推理强度（内核 VALID_REASONING_EFFORTS，首项跟随 bot 配置）。 */
    private void pickReasoningForNewChat(final String targetProfile, final String provider, final String model) {
        final String[] levels = {"minimal", "low", "medium", "high", "xhigh", "max", "ultra"};
        final String[] labels = new String[levels.length + 1];
        labels[0] = "跟随 bot 默认推理强度";
        for (int i = 0; i < levels.length; i++) labels[i + 1] = levels[i];
        Dialogs.list(this, "选择推理强度", labels, idx -> {
            String effort = (idx <= 0 || idx > levels.length) ? null : levels[idx - 1];
            createNewChat(targetProfile, provider, model, effort);
        });
    }

    /** 第四步：按选中的 bot + 模型 + 推理强度建会话并切过去。 */
    private void createNewChat(final String targetProfile, final String provider, final String model) {
        createNewChat(targetProfile, provider, model, null);
    }

    private void createNewChat(final String targetProfile, final String provider, final String model,
                               final String reasoningEffort) {
        setStatus("新建会话…");
        bg(() -> {
            try {
                Map<String, Object> created = client.createSession(targetProfile, null, provider, model, reasoningEffort);
                final String sid = str(created.get("session_id"), "");
                ui.post(() -> {
                    profile = targetProfile;
                    currentSid = sid;
                    currentRow = null;
                    paintProfileChip();
                    nameView.setText("Hermes");
                    chatBox.removeAllViews();
                    approvalBox.removeAllViews();
                    streamingBubble = null;
                    streamingText.setLength(0);
                    clearLiveThinking();
                    outbox.clear();
                    turnRunning = false;
                    paintSendButton();
                    renderOutbox();
                    todoCard.reset();
                    emptyState.setVisibility(View.VISIBLE);
                    if (model != null && !model.isEmpty()) {
                        currentModel = model;
                        currentProvider = provider;
                        if (statModelView != null) statModelView.setText(shortModel(model));
                    }
                    setStatus("已连接");
                    loadSessions();
                });
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "未知错误" : e.getMessage();
                HermesClient.log("session.create 失败: " + msg);
                ui.post(() -> {
                    setStatus("新建失败：" + msg);
                    Toast.makeText(this, "新建会话失败：" + msg, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void send() {
        final String text = input.getText().toString().trim();
        final boolean hasAtts = !pendingAttachments.isEmpty();
        // 只发图片/文件、不写字也要能发出去
        if (text.isEmpty() && !hasAtts) return;
        if (!wsReady) {
            Toast.makeText(this, "还没连上网关，正在重连", Toast.LENGTH_SHORT).show();
            retryScheduled = false;
            connectWs();
            return;
        }
        if (currentSid == null) {
            Toast.makeText(this, "先新建一个会话", Toast.LENGTH_SHORT).show();
            return;
        }
        // 回合还在跑：纯文字先排队；带附件的不能排队（附件没法延后上传），等这轮结束
        if (turnRunning && !hasAtts) {
            outbox.add(text);
            input.setText("");
            renderOutbox();
            Toast.makeText(this, "已排队 · 共 " + outbox.size() + " 条", Toast.LENGTH_SHORT).show();
            return;
        }
        if (turnRunning) {
            Toast.makeText(this, "这一轮还在跑，等结束再发附件", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<Map<String, Object>> atts = new ArrayList<>(pendingAttachments);
        pendingAttachments.clear();
        // 本地缩略图：按 path 找回 URI，发出去的气泡直接显示图
        final List<Uri> localImages = new ArrayList<>();
        for (Map<String, Object> a : atts) {
            Uri u = attUriByPath.remove(str(a.get("path"), ""));
            if (u != null) localImages.add(u);
        }
        String shown = text;
        int imageCount = localImages.size();
        int otherCount = atts.size() - imageCount;
        if (otherCount > 0) shown = text + "\n\n📎 附件 " + otherCount + " 个";
        final TextView bubble = addUserMessage(shown, localImages);
        userTurns++;
        applyStats(lastStats);
        // 服务端 CAS 不回图：本机留副本，重开会话时按文字找回
        final String sidForImg = currentSid;
        if (!localImages.isEmpty()) {
            bg(() -> rememberSentImages(sidForImg, text, localImages));
        }
        input.setText("");
        clearChips();
        emptyState.setVisibility(View.GONE);
        streamingBubble = null;
        streamingText.setLength(0);
        scrollBottom();
        final String sid = currentSid;
        final String prof = profile;
        bg(() -> {
            try {
                client.submit(sid, text, prof, atts);
                final boolean degraded = client.lastSubmitDegraded;
                ui.post(() -> {
                    // 发成功了就必须把上一次的「发送失败」擦掉，否则界面一直在骗人
                    if (degraded && bubble != null) bubble.append("\n⚠ 附件已转为路径发送");
                    setStatus(wsReady ? "已连接" : lastStatus);
                });
            } catch (Exception e) {
                final String why = e.getMessage() == null ? "" : e.getMessage();
                ui.post(() -> {
                    Toast.makeText(this, "发送失败：" + why, Toast.LENGTH_LONG).show();
                    setStatus("发送失败：" + why);
                });
            }
        });
    }

    private void handleEvent(String type, Map<String, Object> payload) {
        String sid = str(payload.get("session_id"), "");
        // 诊断：非流式事件全记一行，手机上一张诊断截图就能看出审批/任务事件到底有没有到
        if (!"message.delta".equals(type) && !"thinking.delta".equals(type) && !"reasoning.delta".equals(type)) {
            HermesClient.log("evt " + type + (sid.isEmpty() ? "" : " @" + (sid.length() > 8 ? sid.substring(0, 8) : sid)));
        }
        if (!sid.isEmpty() && currentSid != null && !sid.equals(currentSid)) return;
        switch (type) {
            case "message.start":
                streamingBubble = null;
                streamingText.setLength(0);
                clearLiveThinking();   // 上一轮若还有残留的实时卡，先收掉
                currentGeneration = longOf(payload.get("execution_generation"));
                turnRunning = true;
                paintSendButton();
                ui.removeCallbacks(statsTicker);
                ui.postDelayed(statsTicker, 3000);   // 回合进行中每 3 秒刷新统计
                break;
            case "message.delta": {
                String delta = str(payload.get("text"), "");
                if (delta.isEmpty()) return;
                if (streamingBubble == null) {
                    streamingText.setLength(0);
                    streamingBubble = addAssistantMessage("");
                }
                streamingText.append(delta);
                long now = System.currentTimeMillis();
                // Markdown 每帧重排代价高：按 80ms 合并一次；最终文本在 message.complete 补渲染
                if (now - lastStreamRender >= 80) {
                    lastStreamRender = now;
                    applyAssistant(streamingBubble, streamingText.toString());
                    scrollIfFollowing();
                }
                break;
            }
            case "reasoning.delta":
            case "thinking.delta": {
                if (!showReasoning) return;
                String chunk = str(payload.get("text"), "");
                if (chunk.isEmpty()) return;
                appendThinking(chunk);
                break;
            }
            case "message.complete":
                if (streamingBubble != null) applyAssistant(streamingBubble, streamingText.toString());
                streamingBubble = null;
                finishThinking();
                playDoneSound();      // 回合结束提示音（WebApp 同款）
                loadSessions();
                turnRunning = false;
                paintSendButton();
                ui.removeCallbacks(statsTicker);
                // 队列里有待发的，接上这一轮结束后继续
                flushOutbox();
                refreshStats();
                // 自己这一轮结束时也把水位推一下，免得别的设备看到「未读」
                {
                    final String sidDone = currentSid;
                    final String profDone = profile;
                    if (sidDone != null) {
                        bg(() -> {
                            try {
                                client.markRead(sidDone, false, profDone);
                            } catch (Exception ignored) {
                            }
                        });
                    }
                }
                break;
            case "todo.updated":
                renderTodos(mapsOf(payload.get("todos")), intOf(payload.get("revision"), todoCard.revision()));
                break;
            case "session.usage":
                applyStats(payload);
                break;
            case "clarify.request": {
                // 事件通道的问题卡：{kind:'clarify', prompt_id, execution_generation, question, choices, multi_select}
                addClarifyCard(payload);
                setStatus("等你回答");
                break;
            }
            case "clarify.settled": {
                String pid = str(payload.get("prompt_id"), "");
                View card = pid.isEmpty() ? null : clarifyCards.remove(pid);
                if (card != null && approvalBox != null) approvalBox.removeView(card);
                break;
            }
            case "approval.request": {
                // 事件通道的审批：payload 是 {kind:'approval', prompt_id, execution_generation, command, description, choices}
                Map<String, Object> p = new java.util.LinkedHashMap<>();
                Object promptId = payload.get("prompt_id");
                p.put("request_id", promptId);
                p.put("prompt_id", promptId);
                p.put("execution_generation", payload.get("execution_generation"));
                p.put("kind", "command");
                p.put("command", payload.get("command"));
                p.put("description", payload.get("description"));
                p.put("choices", payload.get("choices"));
                addApprovalCard(promptId, p);
                ringApproval(promptId);
                setStatus("等你审批 · " + str(payload.get("command"), ""));
                break;
            }
            default:
                break;
        }
    }

    // ================= 附件 =================

    // ================= 输入栏下方的会话统计（轮次 / token / 上下文） =================

    private LinearLayout statsRow;
    private TextView statTurnView, statTokenView, statPctView;
    private RingView statRing;
    private Map<String, Object> lastStats;
    private int userTurns;      // 本会话用户轮数
    private int stepCount;      // 步数 = 模型调用 + 工具调用

    /** 上下文占用小圆环。 */
    private class RingView extends android.view.View {
        private float pct;

        RingView(android.content.Context c) {
            super(c);
        }

        void setPct(float p) {
            pct = Math.max(0f, Math.min(1f, p));
            invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            super.onDraw(c);
            float d = getResources().getDisplayMetrics().density;
            float w = getWidth(), h = getHeight();
            float r = Math.min(w, h) / 2f - 2.5f * d;
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(2.5f * d);
            p.setColor(LINE);
            c.drawCircle(w / 2f, h / 2f, r, p);
            if (pct > 0.001f) {
                p.setColor(pct >= 0.85f ? Color.parseColor("#E0574F") : ACCENT);
                android.graphics.RectF box = new android.graphics.RectF(
                        w / 2f - r, h / 2f - r, w / 2f + r, h / 2f + r);
                c.drawArc(box, -90f, 360f * pct, false, p);
            }
        }
    }

    private View buildStatsRow() {
        statsRow = new LinearLayout(this);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.setGravity(Gravity.CENTER_VERTICAL);
        statsRow.setPadding(dp(10), dp(2), dp(10), dp(2));

        statTurnView = statText("0 轮 0 步");
        LinearLayout c1 = statCell("⏱", statTurnView);
        c1.setOnClickListener(v -> showStatsDialog());
        statsRow.addView(c1);

        statTokenView = statText("0 tok");
        LinearLayout c2 = statCell("▤", statTokenView);
        c2.setOnClickListener(v -> showTokenDialog());
        statsRow.addView(c2);

        LinearLayout c3 = new LinearLayout(this);
        c3.setOrientation(LinearLayout.HORIZONTAL);
        c3.setGravity(Gravity.CENTER_VERTICAL);
        c3.setPadding(dp(4), dp(2), dp(10), dp(2));
        statRing = new RingView(this);
        c3.addView(statRing, new LinearLayout.LayoutParams(dp(13), dp(13)));
        statPctView = statText("0%");
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.leftMargin = dp(4);
        c3.addView(statPctView, plp);
        c3.setOnClickListener(v -> showContextDialog());
        statsRow.addView(c3);

        // 右侧：当前模型（点击切换）
        LinearLayout spacer = new LinearLayout(this);
        statsRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        statModelView = statText("—");
        LinearLayout c4 = statCell("◆", statModelView);
        c4.setOnClickListener(v -> showModelPicker());
        statsRow.addView(c4);

        return statsRow;
    }

    // ---------- 模型切换 ----------

    private TextView statModelView;
    private String currentModel = "";
    private String currentProvider = "";
    private List<String[]> modelRows = new ArrayList<>();   // {provider, model}
    private String reasoningEffort = "";                     // 空 = 用模型默认

    private LinearLayout effortBars;

    /** 信号格式的推理强度图标：格数 = 强度，默认强度全暗。 */
    private void buildEffortBars() {
        if (effortBars == null) return;
        effortBars.removeAllViews();
        final int level = effortLevel(reasoningEffort);
        final int[] hs = {4, 6, 8, 10, 12, 14, 16};
        // 未指定（默认）时：整排半透明紫，表示「跟随模型」而不是「没有这个功能」
        final boolean auto = level == 0;
        final int onColor = auto ? adjustAlpha(ACCENT, 0.35f) : ACCENT;
        for (int i = 0; i < hs.length; i++) {
            View bar = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(2));
            g.setColor((!auto && i < level) || auto ? onColor : LINE);
            bar.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(3), dp(hs[i]));
            lp.rightMargin = dp(2);
            lp.gravity = Gravity.BOTTOM;
            effortBars.addView(bar, lp);
        }
    }

    private static int adjustAlpha(int color, float factor) {
        int a = Math.round(android.graphics.Color.alpha(color) * factor);
        return android.graphics.Color.argb(a,
                android.graphics.Color.red(color),
                android.graphics.Color.green(color),
                android.graphics.Color.blue(color));
    }

    /** 7 档强度对应 7 条杠：极简 1 … 极限 7；默认返回 0（整排半透明）。 */
    private static int effortLevel(String e) {
        if (e == null || e.isEmpty()) return 0;
        switch (e) {
            case "minimal": return 1;
            case "low": return 2;
            case "medium": return 3;
            case "high": return 4;
            case "xhigh": return 5;
            case "max": return 6;
            case "ultra": return 7;
            default: return 0;
        }
    }

    private void showEffortPicker() {
        // 显示中文，下发时仍是内核认的英文值
        final String[] labels = {"默认", "极简", "低", "中", "高", "很高", "最高", "极限"};
        final String[] values = {"", "minimal", "low", "medium", "high", "xhigh", "max", "ultra"};
        Dialogs.list(this, "推理强度", labels, which -> {
            reasoningEffort = values[which];
            getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE).edit()
                    .putString("reasoning_effort", reasoningEffort).apply();
            refreshModelOverride();
            buildEffortBars();
            Toast.makeText(this, "推理强度：" + labels[which], Toast.LENGTH_SHORT).show();
        });
    }

    private void refreshModelOverride() {
        if (client == null) return;
        if (reasoningEffort.isEmpty() || currentModel.isEmpty()) {
            client.modelOverride = null;
            return;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("model", currentModel);
        if (!currentProvider.isEmpty()) m.put("provider", currentProvider);
        m.put("reasoning", reasoningEffort);
        client.modelOverride = m;
    }

    private static String shortModel(String full) {
        if (full == null || full.isEmpty()) return "—";
        int i = full.lastIndexOf('/');
        String m = i >= 0 ? full.substring(i + 1) : full;
        return m.length() > 18 ? m.substring(0, 18) + "…" : m;
    }

    private void loadModelInfo() {
        bg(() -> {
            try {
                final Map<String, Object> info = client.modelInfo();
                final String m = str(info.get("model"), "");
                final String prov = str(info.get("provider"), "");
                ui.post(() -> {
                    if (!m.isEmpty()) {
                        currentModel = m;
                        currentProvider = prov;
                        statModelView.setText(shortModel(m));
                        refreshModelOverride();
                    }
                });
            } catch (Exception e) {
                HermesClient.log("model info 失败: " + e.getMessage());
            }
        });
    }

    private void loadModelOptions(boolean refresh, final Runnable after) {
        bg(() -> {
            try {
                final Map<String, Object> opt = client.modelOptions(refresh, profile);
                final List<String[]> rows = new ArrayList<>();
                for (Object po : JsonList.of(opt.get("providers"))) {
                    if (!(po instanceof Map)) continue;
                    Map<?, ?> p = (Map<?, ?>) po;
                    String slug = str(p.get("slug"), str(p.get("name"), ""));
                    for (Object mo : JsonList.of(p.get("models"))) {
                        String mid = mo == null ? "" : String.valueOf(mo);
                        if (!mid.isEmpty()) rows.add(new String[]{slug, mid});
                    }
                }
                final String cur = str(opt.get("model"), currentModel);
                final String curProv = str(opt.get("provider"), currentProvider);
                ui.post(() -> {
                    modelRows = rows;
                    if (!cur.isEmpty()) {
                        currentModel = cur;
                        currentProvider = curProv;
                        if (statModelView != null) statModelView.setText(shortModel(cur));
                    }
                    if (after != null) after.run();
                });
            } catch (Exception e) {
                ui.post(() -> fail("取模型列表失败", e));
            }
        });
    }

    private void switchModel(String provider, String model) {
        bg(() -> {
            try {
                client.setModel(provider, model, profile);
                ui.post(() -> {
                    currentModel = model;
                    currentProvider = provider;
                    statModelView.setText(shortModel(model));
                    refreshModelOverride();
                    Toast.makeText(this, "已切到 " + shortModel(model), Toast.LENGTH_SHORT).show();
                    refreshStats();
                });
            } catch (Exception e) {
                ui.post(() -> fail("切换模型失败", e));
            }
        });
    }

    private void showModelPicker() {
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PANEL);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), LINE);
        box.setBackground(bg);
        box.setPadding(dp(14), dp(14), dp(14), dp(10));

        LinearLayout headRow = new LinearLayout(this);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("选择模型");
        title.setTextColor(FG);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        headRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 右上角：推理强度（信号格，格数=强度），点一下选
        effortBars = new LinearLayout(this);
        effortBars.setOrientation(LinearLayout.HORIZONTAL);
        effortBars.setGravity(Gravity.BOTTOM);
        effortBars.setPadding(dp(6), dp(4), dp(2), dp(4));
        buildEffortBars();
        effortBars.setOnClickListener(v -> showEffortPicker());
        headRow.addView(effortBars);
        box.addView(headRow);

        TextView cur = new TextView(this);
        cur.setText("当前：" + (currentModel.isEmpty() ? "—" : currentModel)
                + (currentProvider.isEmpty() ? "" : "（" + currentProvider + "）"));
        cur.setTextColor(MUTED);
        cur.setTextSize(11);
        cur.setPadding(0, dp(4), 0, dp(6));
        box.addView(cur);

        final EditText search = new EditText(this);
        search.setHint("搜索模型");
        search.setTextColor(FG);
        search.setHintTextColor(MUTED);
        search.setTextSize(14);
        search.setSingleLine(true);
        search.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(SURFACE);
        sbg.setCornerRadius(dp(10));
        sbg.setStroke(dp(1), LINE);
        search.setBackground(sbg);
        box.addView(search);

        final LinearLayout listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(0, dp(6), 0, 0);
        ScrollView sc = new ScrollView(this);
        sc.addView(listBox, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.min(dp(360),
                (int) (getResources().getDisplayMetrics().heightPixels * 0.45f)));
        box.addView(sc, slp);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        TextView refresh = new TextView(this);
        refresh.setText("刷新模型");
        refresh.setTextColor(MUTED);
        refresh.setTextSize(13);
        refresh.setPadding(dp(10), dp(10), dp(14), dp(10));
        btns.addView(refresh);
        TextView close = new TextView(this);
        close.setText("关闭");
        close.setTextColor(ACCENT);
        close.setTextSize(13);
        close.setPadding(dp(10), dp(10), dp(6), dp(10));
        close.setOnClickListener(v -> d.dismiss());
        btns.addView(close);
        box.addView(btns);

        d.setContentView(box);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.6f;
            lp.width = (int) (getResources().getDisplayMetrics().widthPixels * 0.92f);
            w.setAttributes(lp);
        }
        d.setCanceledOnTouchOutside(true);
        d.show();

        final Runnable render = () -> renderModelRows(listBox, search.getText().toString(), d);
        refresh.setOnClickListener(v -> loadModelOptions(true, render));
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(android.text.Editable s) {
                renderModelRows(listBox, s == null ? "" : s.toString(), d);
            }
        });
        if (modelRows.isEmpty()) loadModelOptions(false, render);
        else render.run();
    }

    private void renderModelRows(LinearLayout container, String filter, final android.app.Dialog d) {
        container.removeAllViews();
        String f = filter == null ? "" : filter.trim().toLowerCase(Locale.US);
        int shown = 0;
        for (final String[] row : modelRows) {
            String label = row[1] + " · " + row[0];
            if (!f.isEmpty() && !label.toLowerCase(Locale.US).contains(f)) continue;
            shown++;
            boolean isCur = row[1].equals(currentModel) || currentModel.endsWith("/" + row[1]);
            TextView t = new TextView(this);
            t.setText((isCur ? "✓ " : "") + row[1] + "  " + row[0]);
            t.setTextColor(isCur ? ACCENT : FG);
            t.setTextSize(14);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(dp(10), dp(11), dp(10), dp(11));
            t.setOnClickListener(v -> {
                d.dismiss();
                if (!isCur) switchModel(row[0], row[1]);
            });
            container.addView(t);
        }
        if (shown == 0) {
            TextView none = new TextView(this);
            none.setText(modelRows.isEmpty() ? "加载中…（或没有可用模型）" : "没有匹配的模型");
            none.setTextColor(MUTED);
            none.setTextSize(13);
            none.setPadding(dp(10), dp(14), dp(10), dp(14));
            container.addView(none);
        }
    }

    private TextView statText(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(MUTED);
        t.setTextSize(11);
        t.setTypeface(Typeface.MONOSPACE);
        t.setSingleLine(true);
        return t;
    }

    private LinearLayout statCell(String icon, TextView label) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.HORIZONTAL);
        cell.setGravity(Gravity.CENTER_VERTICAL);
        cell.setPadding(dp(6), dp(2), dp(14), dp(2));
        TextView ic = new TextView(this);
        ic.setText(icon);
        ic.setTextColor(MUTED);
        ic.setTextSize(11);
        cell.addView(ic);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(4);
        cell.addView(label, lp);
        return cell;
    }

    /** 拉一次 session.stats（切会话、回合结束、点按钮时）。 */
    private void refreshStats() {
        final String sid = currentSid;
        final String prof = profile;
        if (sid == null) {
            applyStats(null);
            return;
        }
        bg(() -> {
            try {
                final Map<String, Object> s = client.stats(sid, prof);
                ui.post(() -> applyStats(s));
            } catch (Exception e) {
                HermesClient.log("stats 失败: " + e.getMessage());
            }
        });
    }

    private void applyStats(Map<String, Object> s) {
        if (s != null) s = carryUsage(s);
        lastStats = s;
        if (s == null) {
            statTurnView.setText(userTurns + " 轮 0 步");
            statTokenView.setText("0 tok");
            statPctView.setText("0%");
            statRing.setPct(0f);
            return;
        }
        long apiCalls = lng(s.get("api_calls"));
        long toolCalls = currentRow == null ? 0 : lng(currentRow.get("tool_call_count"));
        stepCount = (int) (apiCalls + toolCalls);
        statTurnView.setText(userTurns + " 轮 " + stepCount + " 步");

        long total = lng(s.get("total_tokens"));
        long in = lng(s.get("input_tokens"));
        long cr = lng(s.get("cache_read_tokens"));
        long cw = lng(s.get("cache_write_tokens"));
        if (total <= 0) total = in + lng(s.get("output_tokens"));
        long promptTotal = in + cr + cw;
        int hit = promptTotal > 0 ? (int) Math.round(cr * 100.0 / promptTotal) : 0;
        statTokenView.setText(fmtTokens(total) + (hit > 0 ? " · 缓存 " + hit + "%" : ""));

        long ctx = lng(s.get("context_tokens"));
        long len = lng(s.get("context_length"));
        float pct = len > 0 ? (float) ctx / (float) len : 0f;
        statRing.setPct(pct);
        statPctView.setText(Math.round(pct * 100) + "%");
    }

    /** 点开统计弹窗：先现拉一次最新数据，再渲染。 */
    private void fetchStatsThen(final Runnable render) {
        final String sid = currentSid;
        final String prof = profile;
        if (sid == null) {
            render.run();
            return;
        }
        bg(() -> {
            try {
                final Map<String, Object> s = client.stats(sid, prof);
                ui.post(() -> {
                    applyStats(s);
                    render.run();
                });
            } catch (Exception e) {
                ui.post(render);
            }
        });
    }

    private void showStatsDialog() {
        fetchStatsThen(this::renderStatsDialog);
    }

    private void showTokenDialog() {
        fetchStatsThen(this::renderTokenDialog);
    }

    private void showContextDialog() {
        fetchStatsThen(this::renderContextDialog);
    }

    /** 回合进行中每 3 秒刷新一次统计条。 */
    private final Runnable statsTicker = new Runnable() {
        @Override
        public void run() {
            if (!turnRunning || currentSid == null) return;
            refreshStats();
            ui.postDelayed(this, 3000);
        }
    };

    private void renderStatsDialog() {
        StringBuilder b = new StringBuilder();
        b.append("轮次：").append(userTurns).append(" 轮\n");
        b.append("步数：").append(stepCount).append("（模型调用 + 工具调用）\n\n");
        double lat = lastStats == null ? 0 : num(lastStats.get("avg_latency_s"));
        double tps = lastStats == null ? 0 : num(lastStats.get("tokens_per_s"));
        long calls = lastStats == null ? 0 : lng(lastStats.get("api_calls"));
        long comp = lastStats == null ? 0 : lng(lastStats.get("compression_count"));
        b.append("模型用时（每次调用平均）：").append(lat > 0 ? String.format(Locale.US, "%.1f 秒", lat) : "—").append("\n");
        b.append("输出速度：").append(tps > 0 ? String.format(Locale.US, "%.0f tok/s", tps) : "—").append("\n");
        b.append("API 调用：").append(calls).append(" 次\n");
        b.append("上下文压缩：").append(comp).append(" 次\n\n");
        b.append("TTFT、工具调用耗时：网关未提供");
        Dialogs.message(this, "会话统计", b.toString(), new String[]{"知道了"}, new Runnable[]{null});
    }

    /** 内核的 token 计数只在内存里，换模型 / 会话重建 / 网关重启都会归零。
     *  这里把每次读数落盘：一旦发现比上次小（说明服务端重置了），就把上次读数并进本机累计。 */
    private Map<String, Object> carryUsage(Map<String, Object> s) {
        final String sid = currentSid;
        if (sid == null) return s;
        long[] st = readUsageCarry(sid);
        long in = lng(s.get("input_tokens"));
        long out = lng(s.get("output_tokens"));
        long cr = lng(s.get("cache_read_tokens"));
        long cw = lng(s.get("cache_write_tokens"));
        long total = lng(s.get("total_tokens"));
        if (total <= 0) total = in + out;
        if (st[9] > 0 && total < st[9]) {                 // 服务端归零 → 把上次读数并进累计
            st[0] += st[5];
            st[1] += st[6];
            st[2] += st[7];
            st[3] += st[8];
            st[4] += st[9];
        }
        st[5] = in;
        st[6] = out;
        st[7] = cr;
        st[8] = cw;
        st[9] = total;
        saveUsageCarry(sid, st);
        boolean carried = st[0] + st[1] + st[2] + st[3] + st[4] > 0;
        Map<String, Object> m = new LinkedHashMap<>(s);
        m.put("input_tokens", in + st[0]);
        m.put("output_tokens", out + st[1]);
        m.put("cache_read_tokens", cr + st[2]);
        m.put("cache_write_tokens", cw + st[3]);
        m.put("total_tokens", total + st[4]);
        m.put("usage_carried", carried);
        return m;
    }

    private long[] readUsageCarry(String sid) {
        String raw = getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE)
                .getString("usage_" + sid, "");
        long[] st = new long[10];
        if (raw == null || raw.isEmpty()) return st;
        String[] parts = raw.split(",");
        for (int i = 0; i < st.length && i < parts.length; i++) {
            try {
                st[i] = Long.parseLong(parts[i].trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return st;
    }

    private void saveUsageCarry(String sid, long[] st) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < st.length; i++) {
            if (i > 0) b.append(',');
            b.append(st[i]);
        }
        android.content.SharedPreferences sp =
                getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE);
        android.content.SharedPreferences.Editor ed = sp.edit();
        ed.putString("usage_" + sid, b.toString());
        // 会话多了会积累大量 usage_* key，超过 50 个就砍掉一半最旧的
        java.util.List<String> keys = new ArrayList<>();
        for (String k : sp.getAll().keySet()) if (k.startsWith("usage_")) keys.add(k);
        if (keys.size() > 50) {
            for (int i = 0; i < keys.size() - 25; i++) {
                if (!keys.get(i).equals("usage_" + sid)) ed.remove(keys.get(i));
            }
        }
        ed.apply();
    }

    private void renderTokenDialog() {
        StringBuilder b = new StringBuilder();
        long in = lng(lastStats == null ? null : lastStats.get("input_tokens"));
        long out = lng(lastStats == null ? null : lastStats.get("output_tokens"));
        long cr = lng(lastStats == null ? null : lastStats.get("cache_read_tokens"));
        long cw = lng(lastStats == null ? null : lastStats.get("cache_write_tokens"));
        long total = lng(lastStats == null ? null : lastStats.get("total_tokens"));
        if (total <= 0) total = in + out;
        long promptTotal = in + cr + cw;
        int hit = promptTotal > 0 ? (int) Math.round(cr * 100.0 / promptTotal) : 0;
        b.append("总量：").append(String.format(Locale.US, "%,d", total)).append("\n\n");
        b.append("未缓存输入：").append(String.format(Locale.US, "%,d", in)).append("\n");
        b.append("缓存读取：").append(String.format(Locale.US, "%,d", cr)).append("\n");
        if (cw > 0) b.append("缓存写入：").append(String.format(Locale.US, "%,d", cw)).append("\n");
        b.append("输出：").append(String.format(Locale.US, "%,d", out)).append("\n\n");
        b.append("缓存命中率：").append(hit).append("%");
        if (lastStats != null && Boolean.TRUE.equals(lastStats.get("usage_carried"))) {
            b.append("\n\n注：含之前连接/换模型前的本机累计（内核计数只在内存里，归零时由本机补上），为估算值。");
        }
        if (total == 0 && in == 0 && out == 0 && cr == 0) {
            b.append("\n\n说明：这些计数由内核在内存里维护，切换模型或重建会话后会从零重新累计；")
                    .append("本轮跑完一轮就会重新有数。轮数/步数来自会话记录，不受影响。");
        }
        Dialogs.message(this, "Token 用量", b.toString(), new String[]{"知道了"}, new Runnable[]{null});
    }

    private void renderContextDialog() {
        long ctx = lng(lastStats == null ? null : lastStats.get("context_tokens"));
        long len = lng(lastStats == null ? null : lastStats.get("context_length"));
        long comp = lng(lastStats == null ? null : lastStats.get("compression_count"));
        String src = lastStats == null ? "" : str(lastStats.get("context_source"), "");
        int pct = len > 0 ? (int) Math.round(ctx * 100.0 / len) : 0;
        StringBuilder b = new StringBuilder();
        b.append("已用：").append(fmtTokens(ctx)).append(" / ").append(len > 0 ? fmtTokens(len) : "未知");
        b.append("（").append(pct).append("%）\n\n");
        b.append("上下文压缩：").append(comp).append(" 次\n");
        if (!src.isEmpty()) b.append("来源：").append(src).append("\n");
        b.append("\n系统提示 / 工具定义 / 聊天消息明细：网关未提供");
        Dialogs.message(this, "上下文已用 " + pct + "%", b.toString(), new String[]{"知道了"}, new Runnable[]{null});
    }

    /** 数字取 long；无法解析按 0 处理（longOf 的 0 值版本，避免两份解析逻辑）。 */
    private static long lng(Object v) {
        Long n = longOf(v);
        return n == null ? 0L : n;
    }

    private static String fmtTokens(long n) {
        if (n >= 1_000_000) return String.format(Locale.US, "%.1fM", n / 1_000_000.0);
        if (n >= 1_000) return Math.round(n / 1000.0) + "K";
        return String.valueOf(n);
    }

    // ================= 顶栏状态字（按会话状态自动切换） =================

    private static final int CONN_CONNECTING = 0;
    private static final int CONN_READY = 1;
    private static final int CONN_DOWN = 2;
    private int connState = CONN_CONNECTING;
    private long stoppedAt;          // 刚停止的时刻（「已停止」显示 5 秒）

    /**
     * 状态优先级（高 → 低）：
     * 连接中 / 未连接 > 待审批 > 待回答 > 活动中 > 已停止（5 秒）> 空闲 / 未选择会话
     */
    private void refreshStatus() {
        String text;
        int color = MUTED;
        if (connState == CONN_CONNECTING) {
            text = "连接中…";
        } else if (connState == CONN_DOWN) {
            text = "未连接 · 重连中";
        } else if (currentSid == null) {
            text = "未选择会话";
        } else if (approvalBox != null && approvalBox.getChildCount() > 0) {
            text = "待审批";
            color = ACCENT;
        } else if (!clarifyCards.isEmpty()) {
            text = "待回答";
            color = ACCENT;
        } else if (turnRunning) {
            text = "活动中";
            color = ACCENT;
        } else if (stoppedAt > 0 && System.currentTimeMillis() - stoppedAt < 5000) {
            text = "已停止";
        } else {
            text = "空闲";
        }
        statusView.setText(text);
        statusView.setTextColor(color);
    }

    /** 审批提示音：同一条审批只响一次（事件通道和服务端请求通道可能都会来一遍）。 */
    private void ringApproval(Object promptId) {
        String id = promptId == null ? "" : String.valueOf(promptId);
        if (!id.isEmpty() && id.equals(lastApprovalId)) return;
        lastApprovalId = id;
        playDoneSound();
    }

    /** 回合结束提示音：走系统通知铃（受静音/勿扰控制），设置里可关。 */
    private void playDoneSound() {
        if (!doneSound) return;
        try {
            android.net.Uri uri = android.media.RingtoneManager
                    .getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION);
            android.media.Ringtone r = android.media.RingtoneManager
                    .getRingtone(getApplicationContext(), uri);
            if (r == null) return;
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                r.setAudioAttributes(new android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
            }
            r.play();
        } catch (Exception ignored) {
            // 铃声不可用就算了，别影响消息显示
        }
    }

    private void applyChatBottomPadding() {
        if (chatBox == null) return;
        int base = lastBottomH > 0 ? lastBottomH : dp(110);
        chatBox.setPadding(dp(18), dp(76), dp(18), base + dp(12));
    }

    private void pickAttachment() {
        if (currentSid == null) {
            Toast.makeText(this, "先新建一个会话再发附件", Toast.LENGTH_SHORT).show();
            return;
        }
        Dialogs.list(this, "添加附件", new String[]{
                "图片（相册 / 相机）",
                "文件",
                "粘贴剪贴板图片",
                "附加 URL",
                "引用服务器路径",
                "提示词片段"
        }, which -> {
            if (which == 0) {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.setType("image/*");
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);   // 相册里一次挑多张
                startActivityForResult(i, REQ_IMAGE);
            } else if (which == 1) {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.setType("*/*");
                i.addCategory(Intent.CATEGORY_OPENABLE);
                startActivityForResult(i, REQ_FILE);
            } else if (which == 2) {
                pasteClipboardImage();
            } else if (which == 3) {
                Dialogs.input(this, "附加 URL（Hermes 会抓取该页面当上下文）", "https://", text -> {
                    String u = text == null ? "" : text.trim();
                    if (u.isEmpty()) return;
                    if (!u.startsWith("http://") && !u.startsWith("https://")) {
                        Toast.makeText(this, "URL 要带 http:// 或 https://", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    insertText("@url:" + u);
                });
            } else if (which == 4) {
                Dialogs.list(this, "引用服务器上的路径", new String[]{
                        "引用文件  @file:",
                        "引用文件夹  @folder:"
                }, kind -> {
                    final String prefix = kind == 0 ? "@file:" : "@folder:";
                    Dialogs.input(this, "填服务器上的绝对路径（例 /home/user/docs）", "/", text -> {
                        String path = text == null ? "" : text.trim();
                        if (path.isEmpty()) return;
                        insertText(prefix + path);
                    });
                });
            } else if (which == 5) {
                Dialogs.list(this, "提示词片段", new String[]{
                        "继续",
                        "详细解释这段代码",
                        "总结上面的内容",
                        "用中文回答",
                        "给出可执行的步骤"
                }, idx -> {
                    String[] snips = {
                            "继续",
                            "详细解释这段代码，逐段说明它在做什么",
                            "总结上面的内容，用要点列出",
                            "用中文回答",
                            "给出可执行的步骤，每步写清楚命令"
                    };
                    insertText(snips[idx]);
                });
            }
        });
    }

    /** 把文字插到输入框末尾（URL / 路径引用 / 片段共用）。 */
    private void insertText(String s) {
        if (s == null || input == null) return;
        String cur = input.getText().toString();
        if (!cur.isEmpty() && !cur.endsWith(" ") && !cur.endsWith("\n")) cur += " ";
        input.setText(cur + s);
        input.setSelection(input.getText().length());
    }

    /** 读系统剪贴板里的图片，走和相册一样的上传路径。 */
    private void pasteClipboardImage() {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm == null || cm.getPrimaryClip() == null || cm.getPrimaryClip().getItemCount() == 0) {
                Toast.makeText(this, "剪贴板是空的", Toast.LENGTH_SHORT).show();
                return;
            }
            android.content.ClipData.Item item = cm.getPrimaryClip().getItemAt(0);
            Uri uri = item.getUri();
            if (uri == null && item.getIntent() != null) uri = item.getIntent().getData();
            if (uri == null) {
                Toast.makeText(this, "剪贴板里没有图片（先在相册里复制一张）", Toast.LENGTH_SHORT).show();
                return;
            }
            uploadAttachment(uri, true);
        } catch (Exception e) {
            Toast.makeText(this, "读剪贴板失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onNewIntent(Intent it) {
        super.onNewIntent(it);
        setIntent(it);
        takeSharedText(it);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        final boolean image = req == REQ_IMAGE;

        // 只要带了 EXTRA_ALLOW_MULTIPLE，很多相册/文件选择器即使只选一张也把结果放在
        // ClipData 里，getData() 直接是 null —— 所以先读 ClipData，数量 1 也走这条。
        List<Uri> picked = new ArrayList<>();
        if (data.getClipData() != null) {
            android.content.ClipData cd = data.getClipData();
            for (int k = 0; k < cd.getItemCount(); k++) {
                Uri u = null;
                try {
                    u = cd.getItemAt(k).getUri();
                } catch (Exception ignored) {
                }
                if (u != null) picked.add(u);
            }
        }
        if (picked.isEmpty() && data.getData() != null) picked.add(data.getData());
        if (picked.isEmpty()) {
            Toast.makeText(this, "选择器没返回文件，再试一次", Toast.LENGTH_LONG).show();
            return;
        }
        if (picked.size() == 1) {
            uploadAttachment(picked.get(0), image);
            return;
        }
        Toast.makeText(this, "上传 " + picked.size() + " 个附件…", Toast.LENGTH_SHORT).show();
        batchUploading = picked.size();
        for (Uri u : picked) uploadAttachment(u, image);
        ui.postDelayed(() -> batchUploading = 0, 30000);   // 兜底复位
    }

    /** 别的应用「分享到 Hermes」进来的文字：填进输入框，没会话就先建一个。 */
    private void takeSharedText(Intent it) {
        if (it == null) return;
        String t = null;
        if (Intent.ACTION_SEND.equals(it.getAction())) {
            t = it.getStringExtra(Intent.EXTRA_TEXT);
            if (t == null && it.getClipData() != null && it.getClipData().getItemCount() > 0) {
                CharSequence cs = it.getClipData().getItemAt(0).coerceToText(this);
                t = cs == null ? null : cs.toString();
            }
        }
        if (t == null || t.trim().isEmpty()) return;
        final String text = t.trim();
        ui.post(() -> {
            if (input != null) {
                String cur = input.getText().toString();
                input.setText(cur.isEmpty() ? text : cur + " " + text);
                input.setSelection(input.getText().length());
                paintSendButton();
                Toast.makeText(this, "已填入输入框", Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** 上传一个附件（图片 / 文件）；相册、相机、剪贴板共用这一条路。 */
    private int batchUploading = 0;   // 批量上传时不再逐张提示

    private void uploadAttachment(final Uri uri, final boolean image) {
        final String sid = currentSid;
        if (sid == null) return;
        if (batchUploading == 0) Toast.makeText(this, "上传中…", Toast.LENGTH_SHORT).show();
        bg(() -> {
            try {
                byte[] bytes = readAll(uri);
                String name = displayName(uri);
                String mime = getContentResolver().getType(uri);
                if (image) {
                    String ext = "";
                    int dot = name.lastIndexOf('.');
                    if (dot >= 0) ext = name.substring(dot).toLowerCase(Locale.US);
                    // 手机原图常有 3–8MB，公网反代默认 body 上限 1MB 会直接 413 → 先在本地压到 ~千 KB 内
                    byte[] imgBytes = bytes;
                    String imgName = name;
                    String imgMime = mime == null ? "image/png" : mime;
                    byte[] smaller = compressImage(bytes, 1600, 85);
                    if (smaller != null && smaller.length > 0 && smaller.length < bytes.length) {
                        imgBytes = smaller;
                        imgName = stripExt(name) + ".jpg";
                        imgMime = "image/jpeg";
                    }
                    Map<String, Object> out = null;
                    String httpErr = null;
                    try {
                        out = client.uploadImage(imgBytes, imgName, imgMime, profile);
                    } catch (Exception e) {
                        httpErr = e.getMessage();
                        HermesClient.log("HTTP 上传失败: " + httpErr + "，回退 WS attach");
                    }
                    if (out == null || str(out.get("path"), "").isEmpty()) {
                        try {
                            out = client.attachImage(sid, imgBytes, imgName, ext);
                        } catch (Exception first) {
                            HermesClient.log("attach 失败(" + first.getMessage() + ")，resume 后重试");
                            try {
                                client.resume(sid, profile);
                                out = client.attachImage(sid, imgBytes, imgName, ext);
                            } catch (Exception second) {
                                throw new Exception("HTTP: " + httpErr + " / WS: " + second.getMessage());
                            }
                        }
                    }
                    final String path = str(out.get("path"), "");
                    final String mimeOut = str(out.get("mime_type"),
                            str(out.get("mime"), imgMime));
                    final String chipName = imgName;
                    final Map<String, Object> att = new java.util.LinkedHashMap<>();
                    if (!path.isEmpty()) {
                        att.put("path", path);
                        att.put("mime", mimeOut);
                    }
                    ui.post(() -> {
                        if (!att.isEmpty()) {
                            pendingAttachments.add(att);
                            String p0 = str(att.get("path"), "");
                            if (!p0.isEmpty()) attUriByPath.put(p0, uri);
                        }
                        addChip(chipName, true, uri, att.isEmpty() ? null : att);
                    });
                } else {
                    Map<String, Object> out;
                    try {
                        out = client.attachFile(sid, bytes, name, mime);
                    } catch (Exception first) {
                        HermesClient.log("file.attach 失败(" + first.getMessage() + ")，resume 后重试");
                        client.resume(sid, profile);
                        out = client.attachFile(sid, bytes, name, mime);
                    }
                    final String ref = str(out.get("ref_text"), "");
                    ui.post(() -> {
                        addChip(name, false, null, null);
                        if (!ref.isEmpty()) {
                            String cur = input.getText().toString();
                            input.setText(cur.isEmpty() ? ref : cur + " " + ref);
                            input.setSelection(input.getText().length());
                        }
                    });
                }
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "附件失败" : e.getMessage();
                ui.post(() -> {
                    addSystemMessage("附件失败：" + msg, true);
                    Toast.makeText(this, "附件失败：" + msg, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private byte[] readAll(Uri uri) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Exception("读不到文件");
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(chunk)) > 0) {
                total += n;
                if (total > 24 * 1024 * 1024) throw new Exception("文件超过 24MB");
                buf.write(chunk, 0, n);
            }
            return buf.toByteArray();
        }
    }

    /** 压缩成 JPEG：长边 ≤ maxDim；失败返回 null（调用方保留原图）。 */
    private byte[] compressImage(byte[] src, int maxDim, int quality) {
        try {
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(src, 0, src.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            while (Math.max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDim * 2) sample *= 2;
            android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
            opts.inSampleSize = sample;
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeByteArray(src, 0, src.length, opts);
            if (bmp == null) return null;
            int w = bmp.getWidth(), h = bmp.getHeight();
            float scale = Math.min(1f, (float) maxDim / Math.max(w, h));
            if (scale < 1f) {
                android.graphics.Bitmap scaled = android.graphics.Bitmap.createScaledBitmap(
                        bmp, Math.max(1, (int) (w * scale)), Math.max(1, (int) (h * scale)), true);
                if (scaled != bmp) bmp.recycle();
                bmp = scaled;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, out);
            bmp.recycle();
            return out.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }

    private static String stripExt(String name) {
        if (name == null) return "image";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private String displayName(Uri uri) {
        String name = null;
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = c.getString(idx);
            }
        } catch (Exception ignored) {
        }
        if (name == null || name.isEmpty()) {
            String p = uri.getLastPathSegment();
            name = p == null ? "upload.bin" : p.substring(p.lastIndexOf('/') + 1);
        }
        return name;
    }

    private void addChip(String name, boolean image, Uri uri, Map<String, Object> att) {
        attachedImages.add(name);
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(6), dp(4), dp(10), dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(RAISED);
        bg.setCornerRadius(dp(12));
        chip.setBackground(bg);

        if (image && uri != null) {
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            GradientDrawable ib = new GradientDrawable();
            ib.setColor(Color.parseColor("#2E323A"));
            ib.setCornerRadius(dp(8));
            iv.setBackground(ib);
            chip.addView(iv, new LinearLayout.LayoutParams(dp(40), dp(40)));
            loadThumb(uri, iv);
            final Uri previewUri = uri;
            final String previewName = name;
            iv.setOnClickListener(v -> showImagePreview(previewUri, previewName));
        }

        TextView label = new TextView(this);
        label.setText((image && uri != null ? "" : (image ? "🖼 " : "📎 ")) + name);
        label.setTextColor(FG);
        label.setTextSize(12);
        label.setMaxWidth(dp(170));
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        label.setPadding(dp(8), 0, dp(8), 0);
        chip.addView(label);

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(MUTED);
        close.setTextSize(12);
        close.setPadding(dp(4), dp(4), dp(4), dp(4));
        close.setOnClickListener(v -> {
            chipRow.removeView(chip);
            if (att != null) pendingAttachments.remove(att);
            attachedImages.remove(name);
            if (chipRow.getChildCount() == 0) chipRow.setVisibility(View.GONE);
        });
        chip.addView(close);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        chipRow.addView(chip, lp);
        chipRow.setVisibility(View.VISIBLE);
    }

    /** 全屏看图（缩略图预览、已发图片、历史图都走这一个）。 */
    private interface BitmapLoader {
        android.graphics.Bitmap load();
    }

    private void showImageViewer(String title, final BitmapLoader loader) {
        final android.app.Dialog dlg = new android.app.Dialog(this,
                android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        FrameLayout box = new FrameLayout(this);
        box.setBackgroundColor(Color.parseColor("#F0000000"));

        final android.widget.ImageView big = new android.widget.ImageView(this);
        big.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        box.addView(big, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final TextView hint = new TextView(this);
        final String head = title == null || title.isEmpty() ? "" : title + "\n";
        hint.setText(head + "加载中…　点任意处关闭");
        hint.setTextColor(Color.parseColor("#B9BCC6"));
        hint.setTextSize(12);
        hint.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.gravity = Gravity.BOTTOM;
        hlp.bottomMargin = dp(36);
        box.addView(hint, hlp);

        box.setOnClickListener(v -> dlg.dismiss());
        dlg.setOnShowListener(x -> big.setOnClickListener(v -> dlg.dismiss()));
        dlg.setContentView(box);
        dlg.show();

        bg(() -> {
            android.graphics.Bitmap bmp = null;
            try {
                bmp = loader.load();
            } catch (Throwable ignored) {
            }
            final android.graphics.Bitmap out = bmp;
            ui.post(() -> {
                if (out != null) {
                    big.setImageBitmap(out);
                    hint.setText(head + "点任意处关闭");
                } else {
                    hint.setText(head + "图片打开失败　点任意处关闭");
                }
            });
        });
    }

    private void showImagePreview(final Uri uri, final String name) {
        showImageViewer(name, () -> decodeUri(uri, 1600));
    }

    /** 后台解码缩略图（长边 200），避免大图拽在主线程。 */
    private void loadThumb(final Uri uri, final android.widget.ImageView iv) {
        loadImage(uri, iv, 200);
    }

    /** 按目标最大边解码（缩略图 200、大图 1600），避免原图 8MP 直接 OOM。 */
    private void loadImage(final Uri uri, final android.widget.ImageView iv, final int maxDim) {
        bg(() -> {
            final android.graphics.Bitmap out = decodeUri(uri, maxDim);
            if (out != null) ui.post(() -> iv.setImageBitmap(out));
        });
    }

    /** 按目标长边解码相册/文件的 Uri（同步版，调用方自己丢到后台线程）。 */
    private android.graphics.Bitmap decodeUri(final Uri uri, final int maxDim) {
        try {
            android.graphics.BitmapFactory.Options b = new android.graphics.BitmapFactory.Options();
            b.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                android.graphics.BitmapFactory.decodeStream(in, null, b);
            }
            int sample = 1;
            while (Math.max(b.outWidth / sample, b.outHeight / sample) > maxDim) sample *= 2;
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = sample;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                return android.graphics.BitmapFactory.decodeStream(in, null, o);
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** 点缩略图：全屏看大图，点任意处或返回键关闭。 */
    private void showImageFull(final Uri uri) {
        if (uri == null) return;
        showImageViewer(null, () -> decodeUri(uri, 1600));
    }

    private void clearChips() {
        chipRow.removeAllViews();
        chipRow.setVisibility(View.GONE);
        attachedImages.clear();
        attUriByPath.clear();
    }

    // ================= 审批 =================

    // ================= 任务卡（todo_list 进度）=================

    /**
     * 渲染/刷新任务卡。todo.updated 事件与 resume 的 todo_state 都走这里；
     * revision 单调递增，旧帧不覆盖新状态（重连补帧时有用）。
     */
    /** 任务卡渲染委托给 TodoCard（1.13 起）。 */
    private void renderTodos(List<Map<String, Object>> todos, int revision) {
        todoCard.render(todos, revision);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> mapsOf(Object raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (raw instanceof List) {
            for (Object o : (List<Object>) raw) {
                if (o instanceof Map) out.add((Map<String, Object>) o);
            }
        }
        return out;
    }

    private static int intOf(Object raw, int fallback) {
        return raw instanceof Number ? ((Number) raw).intValue() : fallback;
    }

    private void addApprovalCard(final Object requestId, final Map<String, Object> params) {
        final String rid = str(params.get("request_id"), "");
        if (!rid.isEmpty() && !shownApprovals.add(rid)) return;   // 事件 + 补拉可能重复投递
        View card = ApprovalCard.build(cardHost, rid, params,
                (ignoredRid, choice, p) -> respondApproval(requestId, choice, p));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(8);
        approvalBox.addView(card, clp);
        if (approvalBox.getChildCount() > 3) approvalBox.removeViewAt(0);
        // 有卡挂着就每 10s 和服务端对一次：别处处理掉的卡会自己消失
        if (!approvalPolling) {
            approvalPolling = true;
            ui.postDelayed(approvalPoll, 10000);
        }
    }

    /** 选项展示用：去掉内核加的推荐标记，回包仍发原文。 */
    private static String cleanChoice(String c) {
        return c.replace("（推荐）", "").replace("(Recommended)", "").trim();
    }

    private TextView choiceRow(String text, boolean accent) {
        TextView row = new TextView(this);
        row.setText(text);
        row.setTextColor(accent ? ACCENT : FG);
        row.setTextSize(14);
        row.setPadding(dp(10), dp(9), dp(10), dp(9));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(RAISED);
        bg.setCornerRadius(dp(12));
        row.setBackground(bg);
        return row;
    }

    /** 问题卡（clarify 事件通道）：单选点一下即答；多选勾完点「提交」；随时可「跳过」。 */
    private void addClarifyCard(final Map<String, Object> pr) {
        final String pid = str(pr.get("prompt_id"), "");
        if (pid.isEmpty() || clarifyCards.containsKey(pid)) return;
        final Object generation = pr.get("execution_generation");
        final String question = str(pr.get("question"), "");
        final boolean multi = "true".equalsIgnoreCase(str(pr.get("multi_select"), "false"));
        final List<String> choices = new ArrayList<>();
        for (Object o : JsonList.of(pr.get("choices"))) choices.add(String.valueOf(o));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(SURFACE);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), LINE);
        card.setBackground(bg);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(8);

        TextView head = new TextView(this);
        head.setText(multi ? "❓ 想确认一下 · 可多选" : "❓ 想确认一下");
        head.setTextColor(ACCENT);
        head.setTextSize(13);
        head.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        card.addView(head);

        TextView body = new TextView(this);
        body.setText(question);
        body.setTextColor(FG);
        body.setTextSize(14);
        body.setLineSpacing(dp(3), 1f);
        body.setTextIsSelectable(true);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(6);
        card.addView(body, blp);

        LinearLayout opts = new LinearLayout(this);
        opts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = dp(8);
        card.addView(opts, olp);

        if (multi) {
            final java.util.LinkedHashSet<String> picked = new java.util.LinkedHashSet<>();
            final java.util.LinkedHashMap<String, TextView> rows = new java.util.LinkedHashMap<>();
            for (final String choice : choices) {
                final String label = cleanChoice(choice);
                final TextView row = choiceRow("☐  " + label, false);
                row.setOnClickListener(v -> {
                    if (!picked.remove(choice)) picked.add(choice);
                    boolean on = picked.contains(choice);
                    row.setText((on ? "☑  " : "☐  ") + label);
                    row.setTextColor(on ? ACCENT : FG);
                });
                rows.put(choice, row);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = dp(6);
                opts.addView(row, rlp);
            }
            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            btns.setGravity(Gravity.END);
            LinearLayout.LayoutParams btnsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            btnsLp.topMargin = dp(10);
            card.addView(btns, btnsLp);

            TextView submit = approvalButton("提交", false);
            submit.setOnClickListener(v -> {
                // 多选回包：JSON 数组字符串（内核 _clean_answer 按 list 解析）
                respondClarify(pid, generation, Json.str(new ArrayList<>(picked)));
            });
            btns.addView(submit);

            TextView skip = approvalButton("跳过", true);
            skip.setOnClickListener(v -> respondClarify(pid, generation, ""));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.leftMargin = dp(6);
            btns.addView(skip, slp);
        } else {
            for (final String choice : choices) {
                TextView row = choiceRow(cleanChoice(choice), false);
                row.setOnClickListener(v -> respondClarify(pid, generation, choice));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = dp(6);
                opts.addView(row, rlp);
            }
            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            btns.setGravity(Gravity.END);
            LinearLayout.LayoutParams btnsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            btnsLp.topMargin = dp(10);
            card.addView(btns, btnsLp);
            TextView skip = approvalButton("跳过", true);
            skip.setOnClickListener(v -> respondClarify(pid, generation, ""));
            btns.addView(skip);
        }

        clarifyCards.put(pid, card);
        approvalBox.addView(card, clp);
    }

    /** 回一张问题卡：先摘卡再发（发失败由补拉把它找回来）。 */
    private void respondClarify(final String pid, final Object generation, final String answer) {
        final String sid = currentSid;
        final String prof = profile;
        View card = clarifyCards.remove(pid);
        if (card != null && approvalBox != null) approvalBox.removeView(card);
        setStatus("提交回答…");
        bg(() -> {
            try {
                client.respondClarifyRpc(sid, generation, pid, answer, prof);
                ui.post(() -> setStatus(wsReady ? "已连接" : lastStatus));
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "" : e.getMessage();
                HermesClient.log("clarify.respond 失败: " + msg);
                ui.post(() -> {
                    Toast.makeText(this, "回答失败：" + msg, Toast.LENGTH_LONG).show();
                    pullPendingApprovals();
                });
            }
        });
    }

    /** 上一次补拉看到的待处理卡（审批+问题），用于判断"服务端状态没变"。 */
    private java.util.List<String> shownPromptIds = new java.util.ArrayList<>();

    private boolean approvalPolling = false;
    private final Runnable approvalPoll = new Runnable() {
        @Override
        public void run() {
            if (approvalBox == null) { approvalPolling = false; return; }
            if (approvalBox.getChildCount() == 0) { approvalPolling = false; return; }
            pullPendingApprovals();
            ui.postDelayed(this, 10000);
        }
    };

    private TextView approvalButton(String label, boolean danger) {
        return ApprovalCard.button(cardHost, label, danger);
    }

    /** 补拉未处理审批：WS 刚就绪 / 回前台 / 打开会话时调。用 resume 拿 prompts（带 execution_generation，
     *  事件通道回包必须要它），避免"后台漏了事件 → 卡片永不出现"。 */
    private void pullPendingApprovals() {
        final String sid = currentSid;
        if (sid == null || !wsReady) return;
        bg(() -> {
            try {
                Map<String, Object> r = client.resume(sid, profile);
                final Object gen = r == null ? null : r.get("execution_generation");
                final List<Object> prompts = JsonList.of(r == null ? null : r.get("prompts"));
                HermesClient.log("resume prompts = " + prompts.size());
                ui.post(() -> {
                    java.util.List<String> ids = new java.util.ArrayList<>();
                    for (Object o : prompts) {
                        if (!(o instanceof Map)) continue;
                        Map<?, ?> pr = (Map<?, ?>) o;
                        String kind = str(pr.get("kind"), "approval");
                        if (!"approval".equals(kind) && !"clarify".equals(kind)) continue;
                        Object pid = pr.get("prompt_id");
                        if (pid != null) ids.add(kind + ":" + pid);
                    }
                    // 服务端状态没变化就不重画（轮询别打断用户的手指）
                    if (ids.equals(shownPromptIds)) return;
                    final java.util.List<String> prevIds = shownPromptIds;
                    shownPromptIds = ids;
                    // 以服务端为准：先清空再重建，别处处理掉的卡会自动消失
                    approvalBox.removeAllViews();
                    shownApprovals.clear();
                    clarifyCards.clear();
                    for (Object o : prompts) {
                        if (!(o instanceof Map)) continue;
                        @SuppressWarnings("unchecked")
                        Map<String, Object> pr = (Map<String, Object>) o;
                        if (!"approval".equals(str(pr.get("kind"), "approval"))) continue;
                        Object pid = pr.get("prompt_id");
                        if (pid == null) continue;
                        Map<String, Object> p = new java.util.LinkedHashMap<>();
                        p.put("request_id", pid);
                        p.put("prompt_id", pid);
                        p.put("execution_generation", pr.containsKey("execution_generation") ? pr.get("execution_generation") : gen);
                        p.put("kind", "command");
                        p.put("command", pr.get("command"));
                        p.put("description", pr.get("description"));
                        p.put("choices", pr.get("choices"));
                        addApprovalCard(pid, p);
                        // 补拉时才第一次看到这条审批（事件通道漏了/断线期间来的）→ 响一声
                        String key = "approval:" + pid;
                        if (prevIds != null && !prevIds.isEmpty() && !prevIds.contains(key)) ringApproval(pid);
                    }
                    // 问题卡与审批同一个补拉入口：别的设备答过、或事件漏了，都能靠这里对齐
                    for (Object o : prompts) {
                        if (!(o instanceof Map)) continue;
                        @SuppressWarnings("unchecked")
                        Map<String, Object> pr = (Map<String, Object>) o;
                        if (!"clarify".equals(str(pr.get("kind"), ""))) continue;
                        addClarifyCard(pr);
                    }
                });
            } catch (Exception e) {
                HermesClient.log("补拉审批失败: " + e.getMessage());
            }
        });
    }

    /** App 回到前台：补拉审批 + 校正回合状态（后台时 WS 可能被系统掐断，按钮会退化成发送）。 */
    @Override
    protected void onResume() {
        super.onResume();
        pullPendingApprovals();
        syncTurnState();
        refreshStats();
    }

    /** 按 resume 的真实状态校正「停止 / 发送」按钮与世代。 */
    private void syncTurnState() {
        final String sid = currentSid;
        final String prof = profile;
        if (sid == null) return;
        bg(() -> {
            try {
                Map<String, Object> r = client.resume(sid, prof);
                final Object runObj = r == null ? null : r.get("running");
                final boolean running = Boolean.TRUE.equals(runObj)
                        || "true".equalsIgnoreCase(String.valueOf(runObj));
                final Long gen = r == null ? null : longOf(r.get("execution_generation"));
                ui.post(() -> {
                    turnRunning = running;
                    if (gen != null) currentGeneration = gen;
                    paintSendButton();
                });
            } catch (Exception e) {
                HermesClient.log("回合状态同步失败: " + e.getMessage());
            }
        });
    }

    // ---- 别的会话的审批：弹窗提醒，弹窗里直接选 ----

    private final java.util.ArrayDeque<Map<String, Object>> crossApprovals = new java.util.ArrayDeque<>();
    private boolean crossDialogOpen;

    private void queueCrossApproval(String sid, Map<String, Object> payload) {
        if (sid == null || payload == null) return;
        Map<String, Object> item = new java.util.HashMap<>(payload);
        item.put("__sid", sid);
        crossApprovals.add(item);
        showNextCrossApproval();
    }

    private void showNextCrossApproval() {
        if (crossDialogOpen) return;
        final Map<String, Object> it = crossApprovals.poll();
        if (it == null) return;
        crossDialogOpen = true;

        String cmd = str(it.get("command"), "");
        String desc = str(it.get("description"), "");
        StringBuilder body = new StringBuilder();
        if (!desc.isEmpty()) body.append(desc).append("\n\n");
        if (!cmd.isEmpty()) body.append(cmd);
        if (body.length() == 0) body.append("（没有命令内容）");

        final android.app.Dialog d = Dialogs.message(this, "另一个会话在等你审批", body.toString(),
                new String[]{"允许一次", "拒绝", "稍后"}, new Runnable[]{
                        () -> crossAnswer(it, "once"),
                        () -> crossAnswer(it, "deny"),
                        null
                });
        d.setOnDismissListener(x -> {
            crossDialogOpen = false;
            showNextCrossApproval();
        });
    }

    /** 回应跨会话审批：profile 未知就挨个试（多 profile 网关按 profile 路由）。 */
    private void crossAnswer(final Map<String, Object> item, final String choice) {
        final String sid = str(item.get("__sid"), "");
        final Object gen = item.get("execution_generation");
        final String pid = str(item.get("prompt_id"), "");
        if (sid.isEmpty() || pid.isEmpty()) return;
        bg(() -> {
            String okProf = null;
            String lastErr = "";
            for (String cand : profileCandidates()) {
                try {
                    client.respondApprovalRpc(sid, gen, pid, choice, cand);
                    okProf = cand;
                    break;
                } catch (Exception e) {
                    lastErr = e.getMessage() == null ? "未知错误" : e.getMessage();
                    if (!lastErr.toLowerCase(Locale.US).contains("not_found")) break;
                }
            }
            final boolean ok = okProf != null;
            final String err = lastErr;
            ui.post(() -> {
                Toast.makeText(this, ok ? "已回复审批" : "审批回复失败：" + err, Toast.LENGTH_SHORT).show();
                if (ok) pullPendingApprovals();
            });
        });
    }

    private List<String> profileCandidates() {
        List<String> out = new ArrayList<>();
        if (profile != null && !profile.isEmpty()) out.add(profile);
        for (Map<String, Object> p : profiles) {
            String n = str(p.get("name"), "");
            if (!n.isEmpty() && !out.contains(n)) out.add(n);
        }
        if (!out.contains("default")) out.add("default");
        return out;
    }

    /** 从 resume 的 prompts 里找指定 prompt 的 execution_generation。 */
    private Object generationOfPrompt(String sid, String prof, String pid) {
        try {
            Map<String, Object> r = client.resume(sid, prof);
            for (Object o : JsonList.of(r == null ? null : r.get("prompts"))) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> p = (Map<?, ?>) o;
                if (!pid.equals(String.valueOf(p.get("prompt_id")))) continue;
                return p.get("execution_generation");
            }
        } catch (Exception e) {
            HermesClient.log("取 prompt 世代失败: " + e.getMessage());
        }
        return null;
    }

    private void respondApproval(final Object requestId, final String choice, final Map<String, Object> params) {
        final String sid = currentSid;
        final String prof = profile;
        bg(() -> {
            try {
                Object promptId = params == null ? null : params.get("prompt_id");
                Object generation = params == null ? null : params.get("execution_generation");
                if (promptId != null && !String.valueOf(promptId).isEmpty() && sid != null) {
                    final String pid = String.valueOf(promptId);
                    // 世代必须是真的：恢复出来的卡片常常没有，先 resume 补一次
                    if (generation == null) {
                        generation = generationOfPrompt(sid, prof, pid);
                        if (generation == null) throw new Exception("审批已失效（拿不到执行世代）");
                    }
                    try {
                        client.respondApprovalRpc(sid, generation, pid, choice, prof);
                    } catch (HermesClient.RpcException first) {
                        String reason = first.getMessage() == null ? "" : first.getMessage();
                        if (!"stale_generation".equals(reason) && !"not_found".equals(reason)) throw first;
                        // 世代变了 / 会话不在本 authority：用 resume 拿当前行重试一次
                        HermesClient.log("approval.respond " + reason + "，resume 后重试");
                        Map<String, Object> r = client.resume(sid, prof);
                        Object gen = r == null ? null : r.get("execution_generation");
                        boolean retried = false;
                        for (Object o : JsonList.of(r == null ? null : r.get("prompts"))) {
                            if (!(o instanceof Map)) continue;
                            Map<?, ?> p = (Map<?, ?>) o;
                            if (!pid.equals(String.valueOf(p.get("prompt_id")))) continue;
                            Object g = p.containsKey("execution_generation") ? p.get("execution_generation") : gen;
                            client.respondApprovalRpc(sid, g, pid, choice, prof);
                            retried = true;
                            break;
                        }
                        if (!retried) throw new Exception("already_resolved");
                    }
                } else {
                    client.respondApproval(requestId, choice, null);
                }
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "" : e.getMessage();
                HermesClient.log("approval.respond 失败: " + msg);
                final boolean alreadyDone = msg.toLowerCase(Locale.US).contains("not_found")
                        || msg.toLowerCase(Locale.US).contains("already_resolved")
                        || msg.toLowerCase(Locale.US).contains("stale_generation");
                ui.post(() -> {
                    if (alreadyDone) {
                        // 另一端（电脑/别的客户端）先答过了，或这条审批已过期：不是故障，别吓人
                        setStatus(wsReady ? "已连接" : lastStatus);
                        Toast.makeText(this, "这条审批已失效或已在别处处理", Toast.LENGTH_SHORT).show();
                        pullPendingApprovals();
                    } else {
                        setStatus("回审批失败：" + msg);
                        Toast.makeText(this, "回审批失败：" + msg, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    // ================= 消息渲染（Mini 版式）=================

    private TextView addUserMessage(String text) {
        return addUserMessage(text, null);
    }

    /** 用户气泡；*images* 非空时在气泡上方铺缩略图（发出的图不再只写「附图 N 张」）。 */
    private TextView addUserMessage(String text, List<Uri> images) {
        return addUserMessage(text, images, null);
    }

    /** *dataUris*：历史消息里的内联图片；*localPaths*：本机发图时缓存的副本（服务端不回图）。 */
    private TextView addUserMessage(String text, List<Uri> images, List<String> dataUris) {
        return addUserMessage(text, images, dataUris, null);
    }

    private TextView addUserMessage(String text, List<Uri> images, List<String> dataUris,
                                    List<String> localPaths) {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setGravity(Gravity.END);

        if (images != null && !images.isEmpty()) {
            LinearLayout strip = new LinearLayout(this);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setGravity(Gravity.END);
            for (Uri u : images) {
                android.widget.ImageView iv = new android.widget.ImageView(this);
                iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                GradientDrawable ib = new GradientDrawable();
                ib.setColor(Color.parseColor("#2E323A"));
                ib.setCornerRadius(dp(14));
                iv.setBackground(ib);
                iv.setClipToOutline(true);
                iv.setOnClickListener(v -> showImageFull(u));
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(120), dp(120));
                ilp.leftMargin = dp(6);
                strip.addView(iv, ilp);
                loadThumb(u, iv);
            }
            outer.addView(strip);
        }

        if (dataUris != null && !dataUris.isEmpty()) {
            LinearLayout strip = new LinearLayout(this);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setGravity(Gravity.END);
            for (String du : dataUris) {
                android.widget.ImageView iv = new android.widget.ImageView(this);
                iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                GradientDrawable ib = new GradientDrawable();
                ib.setColor(Color.parseColor("#2E323A"));
                ib.setCornerRadius(dp(14));
                iv.setBackground(ib);
                iv.setClipToOutline(true);
                iv.setOnClickListener(v -> showDataUriFull(du));
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(120), dp(120));
                ilp.leftMargin = dp(6);
                strip.addView(iv, ilp);
                loadDataUriThumb(du, iv);
            }
            outer.addView(strip);
        }

        // 本机缓存的历史图片（服务端不回图，靠发送时留的副本）
        if (localPaths != null && !localPaths.isEmpty()) {
            LinearLayout strip = new LinearLayout(this);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setGravity(Gravity.END);
            for (String path : localPaths) {
                android.widget.ImageView iv = new android.widget.ImageView(this);
                iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                GradientDrawable ib = new GradientDrawable();
                ib.setColor(Color.parseColor("#2E323A"));
                ib.setCornerRadius(dp(14));
                iv.setBackground(ib);
                iv.setClipToOutline(true);
                iv.setOnClickListener(v -> showLocalImageFull(path));
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(120), dp(120));
                ilp.leftMargin = dp(6);
                strip.addView(iv, ilp);
                loadLocalThumb(path, iv);
            }
            outer.addView(strip);
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);

        TextView b = new TextView(this);
        b.setText(text == null ? "" : text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15f * msgFontScale);
        b.setLineSpacing(dp(3), 1f);
        b.setTextIsSelectable(true);
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(USER_BG);
        bg.setCornerRadii(new float[]{dp(20), dp(20), dp(20), dp(20), dp(6), dp(6), dp(20), dp(20)});
        b.setBackground(bg);
        b.setElevation(dp(4));
        b.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.85f));
        b.setOnLongClickListener(v -> {
            messageMenu(text);
            return true;
        });
        row.addView(b);
        if (text != null && !text.trim().isEmpty()) outer.addView(row);

        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(10);
        chatBox.addView(outer, rlp);
        lastUserBubble = b;
        return b;
    }

    /** 长按复制。 */
    private void copyText(String text) {
        if (text == null || text.isEmpty()) return;
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("hermes", text));
                Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception ignored) {
        }
    }

    /** 从消息内容里挖出内联图片（data URI 或 http(s) URL）。 */
    private List<String> imageUrlsOf(Object content) {
        List<String> out = new ArrayList<>();
        if (!(content instanceof List)) return out;
        for (Object o : (List<?>) content) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> part = (Map<?, ?>) o;
            Object type = part.get("type");
            if (!(type instanceof String)) continue;
            String ty = (String) type;
            if (!"image_url".equals(ty) && !"input_image".equals(ty) && !"image".equals(ty)) continue;
            Object iu = part.get("image_url");
            String url = null;
            if (iu instanceof Map) url = str(((Map<?, ?>) iu).get("url"), "");
            else if (iu instanceof String) url = (String) iu;
            if (url == null || url.isEmpty()) continue;
            if (url.startsWith("data:image/") || url.startsWith("http://") || url.startsWith("https://")) {
                out.add(url);
            }
        }
        return out;
    }

    /** 内联图片解码成位图（按最长边缩放，避免大图撑爆内存）。 */
    private android.graphics.Bitmap decodeDataUri(String dataUri, int maxDim) {
        try {
            int comma = dataUri.indexOf(',');
            if (comma < 0) return null;
            byte[] bytes = android.util.Base64.decode(
                    dataUri.substring(comma + 1), android.util.Base64.DEFAULT);
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            while (Math.max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDim * 2) sample *= 2;
            android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
            opts.inSampleSize = sample;
            return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        } catch (Exception e) {
            return null;
        }
    }

    private void loadDataUriThumb(final String dataUri, final android.widget.ImageView iv) {
        bg(() -> {
            final android.graphics.Bitmap bmp = decodeDataUri(dataUri, 320);
            if (bmp != null) ui.post(() -> iv.setImageBitmap(bmp));
        });
    }

    private void showDataUriFull(final String dataUri) {
        showImageViewer(null, () -> decodeDataUri(dataUri, 1600));
    }

    // ---- 本机图片缓存：服务端不回图，发送时留一份副本，重开会话还能看到 ----

    private final Map<String, Map<String, List<String>>> sentImgCache = new java.util.HashMap<>();

    private java.io.File sentImgDir() {
        java.io.File d = new java.io.File(getFilesDir(), "sent_img");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** 发送图片时留副本，并按「会话 + 文字」建索引（历史行只有文字，服务端不带图）。 */
    private void rememberSentImages(String sid, String text, List<Uri> uris) {
        if (sid == null || uris == null || uris.isEmpty()) return;
        try {
            List<String> paths = new ArrayList<>();
            for (Uri u : uris) {
                byte[] bytes = readAll(u);
                java.io.File f = new java.io.File(sentImgDir(),
                        java.util.UUID.randomUUID().toString().replace("-", "") + ".jpg");
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                    out.write(bytes);
                }
                paths.add(f.getAbsolutePath());
            }
            String key = text == null ? "" : text.replace('\t', ' ').replace('\n', ' ');
            StringBuilder line = new StringBuilder(key).append('\t');
            for (int i = 0; i < paths.size(); i++) {
                if (i > 0) line.append(';');
                line.append(paths.get(i));
            }
            java.io.File idx = new java.io.File(sentImgDir(), sid + ".tsv");
            try (java.io.FileWriter w = new java.io.FileWriter(idx, true)) {
                w.write(line + "\n");
            }
            sentImgCache.remove(sid);
        } catch (Exception e) {
            HermesClient.log("图片缓存失败: " + e.getMessage());
        }
    }

    private List<String> localImagesFor(String sid, String text) {
        List<String> none = new ArrayList<>();
        if (sid == null || text == null) return none;
        Map<String, List<String>> idx = sentImgCache.get(sid);
        if (idx == null) {
            idx = new java.util.HashMap<>();
            try {
                java.io.File f = new java.io.File(sentImgDir(), sid + ".tsv");
                if (f.exists()) {
                    for (String line : java.nio.file.Files.readAllLines(f.toPath())) {
                        int t = line.indexOf('\t');
                        if (t < 0) continue;
                        String k = line.substring(0, t).trim();
                        List<String> ps = new ArrayList<>();
                        for (String p : line.substring(t + 1).split(";")) {
                            if (!p.isEmpty() && new java.io.File(p).exists()) ps.add(p);
                        }
                        if (!ps.isEmpty()) idx.put(k, ps);
                    }
                }
            } catch (Exception ignored) {
            }
            sentImgCache.put(sid, idx);
        }
        List<String> hit = idx.get(text.trim());
        return hit == null ? none : hit;
    }

    private android.graphics.Bitmap decodeLocal(String path, int maxDim) {
        try {
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(path, bounds);
            int sample = 1;
            if (bounds.outWidth > 0) {
                while (Math.max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDim * 2) sample *= 2;
            }
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = sample;
            return android.graphics.BitmapFactory.decodeFile(path, o);
        } catch (Exception e) {
            return null;
        }
    }

    private void loadLocalThumb(final String path, final android.widget.ImageView iv) {
        bg(() -> {
            final android.graphics.Bitmap bmp = decodeLocal(path, 320);
            if (bmp != null) ui.post(() -> iv.setImageBitmap(bmp));
        });
    }

    private void showLocalImageFull(final String path) {
        showImageViewer(null, () -> decodeLocal(path, 1600));
    }

    private void addSystemMessage(String text, boolean error) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(error ? Color.parseColor("#FF8B8B") : MUTED);
        t.setTextSize(12);
        t.setTextIsSelectable(true);
        t.setPadding(dp(10), dp(7), dp(10), dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1B1D22"));
        bg.setCornerRadius(dp(10));
        t.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        lp.bottomMargin = dp(6);
        chatBox.addView(t, lp);
        scrollBottom();
    }

    // ================= 思考过程（可折叠卡片）=================

    /** 建一张思考卡贴进聊天流；live=true 表示还在追加，false 是定稿（历史/已结束）。 */
    private Think buildThinkingCard(String initial, boolean live) {
        final Think t = new Think();
        t.text.append(initial == null ? "" : initial);
        t.live = live;
        t.startedAt = System.currentTimeMillis();

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(9), dp(12), dp(9));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(SURFACE);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), LINE);
        card.setBackground(bg);

        TextView head = new TextView(this);
        head.setText("思考中…");
        head.setTextColor(MUTED);
        head.setTextSize(12);
        head.setTypeface(Typeface.MONOSPACE);
        head.setPadding(0, 0, 0, 0);
        head.setOnClickListener(v -> {
            t.expanded = !t.expanded;
            paintThinking(t);
        });
        card.addView(head);

        TextView body = new TextView(this);
        body.setTextColor(Color.parseColor("#A9ACB6"));
        body.setTextSize(12);
        body.setLineSpacing(dp(3), 1.05f);
        body.setTextIsSelectable(true);
        // 停靠在输入栏上方时更矮（别把输入区挤没了），进聊天流后放宽
        body.setMaxHeight(dp(live ? 150 : 240));
        body.setMovementMethod(new ScrollingMovementMethod());
        // 外层 chatScroll 会抢走竖向手势，展开的思考正文滚不动：手指在正文上时禁止祖先拦截
        body.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case android.view.MotionEvent.ACTION_DOWN:
                case android.view.MotionEvent.ACTION_MOVE: {
                    android.view.ViewParent p = v.getParent();
                    while (p != null) {
                        p.requestDisallowInterceptTouchEvent(true);
                        p = p.getParent();
                    }
                    break;
                }
                default: {
                    android.view.ViewParent p = v.getParent();
                    while (p != null) {
                        p.requestDisallowInterceptTouchEvent(false);
                        p = p.getParent();
                    }
                    break;
                }
            }
            return false;
        });
        body.setVisibility(View.GONE);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(6);
        card.addView(body, blp);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(6);
        if (live) {
            thinkBox.setVisibility(View.VISIBLE);
            thinkBox.addView(card, clp);
        } else {
            chatBox.addView(card, clp);
        }

        t.card = card;
        t.head = head;
        t.body = body;
        paintThinking(t);
        return t;
    }

    /** 刷新标题与（展开时的）正文。 */
    private void paintThinking(Think t) {
        if (t == null || t.head == null) return;
        String arrow = t.expanded ? "   ▾" : "   ▸";
        if (t.live) {
            t.head.setText("◔ 思考中… · " + t.text.length() + " 字" + arrow);
        } else if (t.seconds > 0) {
            t.head.setText("◔ 思考了 " + t.seconds + " 秒 · " + t.text.length() + " 字" + arrow);
        } else {
            t.head.setText("◔ 思考过程 · " + t.text.length() + " 字" + arrow);
        }
        if (t.body != null) {
            if (t.expanded) {
                t.body.setText(t.text.toString());
                t.body.setVisibility(View.VISIBLE);
            } else {
                t.body.setVisibility(View.GONE);
            }
        }
    }

    /** 实时追加一帧思考文本（100ms 节流：模型一秒几十帧，逐帧重排会卡）。
     *  思考卡停在输入栏上方，不碰聊天流，因此这里**不做任何滚动**——不能让推理把用户的输入顶走。 */
    private void appendThinking(String chunk) {
        if (think == null) {
            think = buildThinkingCard("", true);
        }
        think.text.append(chunk);
        think.frames++;
        long now = System.currentTimeMillis();
        if (think.frames > 1 && now - think.lastRender < 120) return;
        think.lastRender = now;
        paintThinking(think);
    }

    /** 收尾：标题定格成「思考了 N 秒」，并把卡片从输入栏上方收进聊天流（回复气泡之上）。 */
    private void finishThinking() {
        if (think == null) return;
        think.live = false;
        think.seconds = Math.max(1, (System.currentTimeMillis() - think.startedAt) / 1000);
        paintThinking(think);
        final Think done = think;
        think = null;
        thinkBox.removeView(done.card);
        if (thinkBox.getChildCount() == 0) thinkBox.setVisibility(View.GONE);
        // 插到正在流式的回复气泡前面，视觉顺序 = 思考 → 回复
        int idx = chatBox.getChildCount();
        for (int i = 0; i < chatBox.getChildCount(); i++) {
            if (chatBox.getChildAt(i) == streamingBubble) {
                idx = i;
                break;
            }
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        chatBox.addView(done.card, idx, lp);
    }

    /** 清掉还挂在输入栏上方的实时思考卡（换会话/新建时用）。 */
    private void clearLiveThinking() {
        think = null;
        if (thinkBox != null) {
            thinkBox.removeAllViews();
            thinkBox.setVisibility(View.GONE);
        }
    }

    // ================= 发送队列（回合进行中排队的消息）=================

    /** 发送按钮外观：
     *  空闲 → 紫色 ↑；回合中 + 输入框空 → 红色 ■（停止）；回合中 + 有文字 → 橙色 ↑（排队发送）。 */
    private void paintSendButton() {
        if (sendBtn == null) return;
        boolean hasText = (input != null && input.getText().length() > 0) || !pendingAttachments.isEmpty();
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        if (turnRunning && !hasText) {
            sendBtn.setText("■");
            bg.setColor(Color.parseColor("#C0392B"));
        } else if (turnRunning) {
            sendBtn.setText("↑");
            bg.setColor(Color.parseColor("#E8A13A"));
        } else {
            sendBtn.setText("↑");
            bg.setColor(ACCENT);
        }
        sendBtn.setBackground(bg);
        sendBtn.setTextColor(Color.WHITE);
        refreshStatus();
    }

    /** 叫停当前回合。interrupt 必须带该回合的 execution_generation；过期就 resume 取新的再试一次。 */
    private void stopTurn() {
        final String sid = currentSid;
        final String prof = profile;
        if (sid == null) return;
        setStatus("正在停止…");
        bg(() -> {
            try {
                Long gen = currentGeneration;
                if (gen == null) gen = generationOf(sid, prof);
                try {
                    client.interrupt(sid, gen, prof);
                } catch (HermesClient.RpcException re) {
                    String reason = String.valueOf(re.data.get("reason"));
                    if (!"stale_generation".equals(reason)) throw re;
                    client.interrupt(sid, generationOf(sid, prof), prof);
                }
                ui.post(() -> setStatus("已请求停止"));
            } catch (Exception e) {
                final String m = e.getMessage() == null ? "停止失败" : e.getMessage();
                ui.post(() -> {
                    setStatus("停止失败");
                    Toast.makeText(this, "停止失败：" + m, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    /** 从 resume 结果里读当前回合的世代（不同内核版本字段名不同）。 */
    private Long generationOf(String sid, String prof) {
        try {
            Map<String, Object> r = client.resume(sid, prof);
            Long g = longOf(r.get("execution_generation"));
            if (g == null) g = longOf(r.get("runtime_generation"));
            return g;
        } catch (Exception e) {
            return null;
        }
    }

    private static Long longOf(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try {
                return Long.parseLong((String) v);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    /** 把等待发送的消息画成一张卡（贴在输入栏上方），每条可编辑、可单删。 */
    private void renderOutbox() {
        if (outboxBox == null) return;
        outboxBox.removeAllViews();
        if (outbox.isEmpty()) {
            outboxBox.setVisibility(View.GONE);
            saveOutbox();
            return;
        }
        outboxBox.setVisibility(View.VISIBLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(9), dp(12), dp(9));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(SURFACE);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), LINE);
        card.setBackground(bg);

        TextView head = new TextView(this);
        head.setText("🕘 排队中 · " + outbox.size() + " 条（这一轮结束后自动发）");
        head.setTextColor(MUTED);
        head.setTextSize(11);
        head.setTypeface(Typeface.MONOSPACE);
        card.addView(head);

        for (int i = 0; i < outbox.size(); i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(4);

            TextView t = new TextView(this);
            t.setText((i + 1) + ". " + outbox.get(i));
            t.setTextColor(FG);
            t.setTextSize(12);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            // 弹窗期间队列可能被自动续发，改之前按内容重新定位，别用旧下标
            final String editing = outbox.get(i);
            t.setOnClickListener(v -> Dialogs.input(this, "编辑排队消息", editing, text -> {
                int pos = outbox.indexOf(editing);
                if (pos < 0) return;
                String val = text == null ? "" : text.trim();
                if (val.isEmpty()) outbox.remove(pos); else outbox.set(pos, val);
                renderOutbox();
                saveOutbox();
            }));
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            // 每条只有一个动作钮：不在队首是「↑ 上移」，到了队首变「⚡ 立即发出」
            TextView act = new TextView(this);
            if (i == 0) {
                act.setText("⚡");
                act.setTextSize(13);
                act.setPadding(dp(10), dp(2), dp(4), dp(2));
                act.setOnClickListener(v -> sendQueueItemNow(0));
            } else {
                act.setText("↑");
                act.setTextSize(12);
                act.setPadding(dp(10), dp(2), dp(4), dp(2));
                act.setOnClickListener(v -> {
                    if (idx <= 0 || idx >= outbox.size()) return;
                    String moved = outbox.remove(idx);
                    outbox.add(idx - 1, moved);
                    renderOutbox();
                });
            }
            act.setTextColor(ACCENT);
            row.addView(act);

            TextView x = new TextView(this);
            x.setText("✕");
            x.setTextColor(MUTED);
            x.setTextSize(12);
            x.setPadding(dp(8), dp(2), dp(2), dp(2));
            x.setOnClickListener(v -> {
                if (idx < outbox.size()) outbox.remove(idx);
                renderOutbox();
            });
            row.addView(x);

            card.addView(row, rlp);
        }
        outboxBox.addView(card);
        saveOutbox();
    }

    /** 队列落盘：App 被杀/切走再回来，排队的消息还在。 */
    private void saveOutbox() {
        try {
            if (currentSid == null) return;
            StringBuilder sb = new StringBuilder();
            for (String s : outbox) {
                if (sb.length() > 0) sb.append('\u0001');
                sb.append(s.replace("\u0001", ""));
            }
            android.content.SharedPreferences.Editor ed =
                    getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE).edit();
            if (sb.length() == 0) ed.remove("outbox_" + currentSid);
            else ed.putString("outbox_" + currentSid, sb.toString());
            ed.apply();
        } catch (Exception ignored) {
        }
    }

    private void loadOutbox() {
        outbox.clear();
        try {
            if (currentSid == null) return;
            String raw = getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE)
                    .getString("outbox_" + currentSid, "");
            if (raw != null && !raw.isEmpty()) {
                for (String s : raw.split("\u0001", -1)) {
                    if (!s.isEmpty()) outbox.add(s);
                }
            }
        } catch (Exception ignored) {
        }
    }

    /** 队列里某条「立刻发」：正在跑就先问一句要不要打断，打断后把它顶到队首发出去。 */
    private void sendQueueItemNow(final int idx) {
        if (idx < 0 || idx >= outbox.size()) return;
        if (!turnRunning) {
            String text = outbox.remove(idx);
            renderOutbox();
            input.setText(text);
            send();
            return;
        }
        final String target = outbox.get(idx);
        String preview = target;
        if (preview.length() > 60) preview = preview.substring(0, 60) + "…";
        Dialogs.message(this, "立刻发送",
                "会先打断当前这一轮，然后马上发这条消息：\n\n" + preview,
                new String[]{"打断并发送", "再等等"}, new Runnable[]{
                        () -> {
                            // 弹窗期间队列可能被自动续发过，按内容重新定位，别用旧下标
                            int pos = outbox.indexOf(target);
                            if (pos < 0) return;
                            outbox.remove(pos);
                            outbox.add(0, target);     // 顶到队首，回合一停就发它
                            renderOutbox();
                            saveOutbox();
                            stopTurn();
                            waitThenFlush(12);
                        },
                        null
                });
    }

    /** 打断后等回合真正停下再发，最多等 N 秒。 */
    private void waitThenFlush(final int attempts) {
        if (outbox.isEmpty()) return;
        if (!turnRunning) {
            flushOutbox();
            return;
        }
        if (attempts <= 0) {
            Toast.makeText(this, "当前回合还没停下来，这条仍在队列里", Toast.LENGTH_LONG).show();
            return;
        }
        ui.postDelayed(() -> waitThenFlush(attempts - 1), 1000);
    }

    /** 回合结束：队列里还有就自动发下一条。 */
    private void flushOutbox() {
        if (turnRunning || outbox.isEmpty()) return;
        String next = outbox.remove(0);
        renderOutbox();
        input.setText(next);
        send();
    }

    /** 历史消息里的 reasoning 字段抽成纯文本；没有就返回空串。 */
    private String reasoningOf(Map<String, Object> row) {
        if (row == null) return "";
        Object v = row.get("reasoning");
        if (v == null) v = row.get("reasoning_content");
        if (v == null) return "";
        if (v instanceof Map) v = ((Map<?, ?>) v).get("text");
        String s = textOf(v);
        return s == null ? "" : s.trim();
    }

    /** 助手气泡统一走这里：开 Markdown 就渲染 span，关掉/渲染异常就退回纯文本。 */
    private void applyAssistant(TextView t, String text) {
        if (t == null) return;
        String src = text == null ? "" : text;
        t.setTextSize(15f * msgFontScale);
        if (!markdownOn) {
            t.setText(src);
            return;
        }
        try {
            t.setText(Md.render(prettify(src), MUTED, CODE_BG, getResources().getDisplayMetrics().density,
                    (copied, what) -> {
                        copyText(copied);
                        Toast.makeText(this, what, Toast.LENGTH_SHORT).show();
                    }));
            t.setMovementMethod(LinkTouch.get(this::copyText));   // 链接点击打开、长按复制
        } catch (Exception e) {
            HermesClient.log("md 渲染失败: " + e.getMessage());
            t.setText(src);
        }
    }

    /** 渲染前的轻量规整：任务列表转成勾选符号，表格转成对齐的等宽块（MdParse 不认表格语法）。 */
    private static String prettify(String md) {
        if (md == null || md.isEmpty()) return "";
        String s = md
                .replaceAll("(?m)^(\\s*)[-*+]\\s+\\[ \\]\\s+", "$1☐ ")
                .replaceAll("(?m)^(\\s*)[-*+]\\s+\\[([xX])\\]\\s+", "$1☑ ");
        if (s.indexOf('|') < 0) return s;

        String[] lines = s.split("\n", -1);
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < lines.length) {
            String line = lines[i];
            if (line.trim().startsWith("|") && line.indexOf('|', line.indexOf('|') + 1) > 0) {
                // 收集整张表
                java.util.List<String> rows = new ArrayList<>();
                while (i < lines.length && lines[i].trim().startsWith("|")) {
                    rows.add(lines[i].trim());
                    i++;
                }
                java.util.List<String[]> cells = new ArrayList<>();
                for (String r : rows) {
                    String body = r;
                    if (body.startsWith("|")) body = body.substring(1);
                    if (body.endsWith("|")) body = body.substring(0, body.length() - 1);
                    String[] cols = body.split("\\|", -1);
                    boolean sep = true;
                    for (String c : cols) {
                        if (!c.trim().matches(":?-{2,}:?")) {
                            sep = false;
                            break;
                        }
                    }
                    if (sep) continue;   // 分隔行不要
                    for (int k = 0; k < cols.length; k++) cols[k] = cols[k].trim();
                    cells.add(cols);
                }
                if (!cells.isEmpty()) {
                    int n = 0;
                    for (String[] c : cells) n = Math.max(n, c.length);
                    int[] w = new int[n];
                    for (String[] c : cells) {
                        for (int k = 0; k < c.length; k++) w[k] = Math.max(w[k], c[k].length());
                    }
                    out.append("```\n");
                    for (String[] c : cells) {
                        StringBuilder row = new StringBuilder();
                        for (int k = 0; k < n; k++) {
                            String cell = k < c.length ? c[k] : "";
                            row.append(cell);
                            int pad = w[k] - cell.length();
                            for (int p = 0; p < pad; p++) row.append(' ');
                            if (k < n - 1) row.append(" │ ");
                        }
                        out.append(row.toString().trim()).append('\n');
                    }
                    out.append("```\n");
                }
                continue;
            }
            out.append(line).append('\n');
            i++;
        }
        return out.toString();
    }

    private TextView addAssistantMessage(String text) {
        TextView t = new TextView(this);
        applyAssistant(t, text == null ? "" : text);
        t.setTextColor(FG);
        t.setTextSize(15);
        t.setLineSpacing(dp(4), 1.05f);
        t.setTextIsSelectable(true);
        t.setPadding(0, dp(4), 0, 0);
        t.setOnLongClickListener(v -> {
            messageMenu(text);
            return true;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        chatBox.addView(t, lp);
        return t;
    }

    /** 滚到底，但不调用 fullScroll —— 它内部会 focusSearch + requestFocus，
     *  正在输入时光标会被抢走，表现为「打一半突然打不进去」。 */
    private void scrollToBottomNoFocus() {
        if (chatScroll == null) return;
        View child = chatScroll.getChildAt(0);
        if (child == null) return;
        int y = Math.max(0, child.getBottom() - chatScroll.getHeight());
        chatScroll.scrollTo(0, y);
    }

    private void scrollBottom() {
        chatScroll.post(this::scrollToBottomNoFocus);
    }

    /** 用户本来就在底部才跟随新内容；往上翻了就别抢他的阅读/输入位置。 */
    private void scrollIfFollowing() {
        if (isAtBottom()) scrollBottom();
    }

    private boolean isAtBottom() {
        View child = chatScroll.getChildAt(0);
        if (child == null) return true;
        int distance = child.getBottom() - (chatScroll.getScrollY() + chatScroll.getHeight());
        return distance < dp(80);
    }

    // ================= 其它 =================

    private void paintProfileChip() {
        if (profileView == null) return;
        String id = profile == null || profile.isEmpty() ? "default" : profile;
        String label = id;
        for (Map<String, Object> p : profiles) {
            if (!id.equals(str(p.get("name"), ""))) continue;
            // bot_title 可能是空串（不是 null），所以逐级判空，最后才退回 profile id
            String bot = str(p.get("bot_title"), "");
            String disp = str(p.get("display_name"), "");
            if (!bot.isEmpty()) label = bot;
            else if (!disp.isEmpty()) label = disp;
            break;
        }
        profileView.setText(label);
    }

    private List<String> loadPhrases() {
        String raw = getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE).getString("phrases", "");
        List<String> out = new ArrayList<>();
        for (String one : raw.split("\n")) if (!one.trim().isEmpty()) out.add(one);
        return out;
    }

    private void savePhrases(List<String> list) {
        getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE).edit()
                .putString("phrases", TextUtils.join("\n", list)).apply();
    }

    /** 常用语：点一条填进输入框，可新增 / 删除。 */
    private void openPhrases() {
        final List<String> list = loadPhrases();
        List<String> items = new ArrayList<>(list);
        items.add("＋  新增");
        items.add("－  删除");
        Dialogs.list(this, "常用语", items.toArray(new String[0]), which -> {
            if (which == list.size()) {
                Dialogs.input(this, "新增常用语", "", text -> {
                    if (text == null || text.trim().isEmpty()) return;
                    List<String> l = loadPhrases();
                    l.add(text.trim());
                    savePhrases(l);
                    openPhrases();
                });
            } else if (which == list.size() + 1) {
                if (list.isEmpty()) {
                    Toast.makeText(this, "还没有常用语", Toast.LENGTH_SHORT).show();
                    return;
                }
                Dialogs.list(this, "删哪一条", list.toArray(new String[0]), w2 -> {
                    List<String> l = loadPhrases();
                    if (w2 >= 0 && w2 < l.size()) l.remove(w2);
                    savePhrases(l);
                    openPhrases();
                });
            } else {
                String ph = list.get(which);
                if (input != null) {
                    String cur = input.getText().toString();
                    input.setText(cur.isEmpty() ? ph : cur + ph);
                    input.setSelection(input.getText().length());
                    paintSendButton();
                }
            }
        });
    }

    /** 齿轮设置：思考过程 / Markdown / 主题 / 字号 / 常用语 / 换服务器。 */
    private void openSettings() {
        String themeLabel = lightTheme ? "◑  主题：浅色" : "◐  主题：深色";
        String fontLabel = msgFontScale < 0.95f ? "A  字号：小"
                : msgFontScale > 1.05f ? "A  字号：大" : "A  字号：标准";
        String soundLabel = doneSound ? "♪  完成提示音：开" : "♪  完成提示音：关";
        String[] items = {
                showReasoning ? "◔  思考过程：显示" : "◔  思考过程：隐藏",
                markdownOn ? "¶  Markdown 渲染：开" : "¶  Markdown 渲染：关",
                themeLabel,
                fontLabel,
                soundLabel,
                "★  常用语",
                "⇄  退出登录 / 换服务器"
        };
        Dialogs.list(this, "设置", items, which -> {
            if (which == 0) {
                toggleReasoning();
                openSettings();      // 重新打开，让状态立刻反映在列表里
            } else if (which == 1) {
                toggleMarkdown();
                openSettings();
            } else if (which == 2) {
                getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE).edit()
                        .putString("theme", lightTheme ? "dark" : "light").apply();
                recreate();
            } else if (which == 3) {
                Dialogs.list(this, "字号", new String[]{"小", "标准", "大"}, w2 -> {
                    float f = w2 == 0 ? 0.88f : w2 == 2 ? 1.15f : 1f;
                    getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE).edit()
                            .putFloat("font_scale", f).apply();
                    recreate();
                });
            } else if (which == 4) {
                doneSound = !doneSound;
                getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE).edit()
                        .putBoolean("done_sound", doneSound).apply();
                openSettings();
            } else if (which == 5) {
                openPhrases();
            } else if (which == 6) {
                Dialogs.message(this, "退出登录", "将清掉本机保存的登录信息并回到登录页，可以重新填服务器地址。",
                        new String[]{"退出", "取消"}, new Runnable[]{
                                () -> {
                                    getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE).edit().clear().apply();
                                    share(null);
                                    startActivity(new Intent(this, LoginActivity.class));
                                    finish();
                                },
                                null
                        });
            }
        });
    }

    private void paintReasoningRow() {
        if (reasoningRow == null) return;
        reasoningRow.setText(showReasoning ? "◔  思考过程：显示" : "◔  思考过程：隐藏");
        reasoningRow.setTextColor(showReasoning ? FG : MUTED);
    }

    private void paintMarkdownRow() {
        if (markdownRow == null) return;
        markdownRow.setText(markdownOn ? "¶  Markdown 渲染：开" : "¶  Markdown 渲染：关");
        markdownRow.setTextColor(markdownOn ? FG : MUTED);
    }

    private void toggleMarkdown() {
        markdownOn = !markdownOn;
        getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE).edit()
                .putBoolean("markdown", markdownOn).apply();
        paintMarkdownRow();
        Toast.makeText(this, markdownOn ? "已开启 Markdown（重开会话生效）" : "已关闭 Markdown（重开会话生效）",
                Toast.LENGTH_SHORT).show();
    }

    private void toggleReasoning() {
        showReasoning = !showReasoning;
        getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE).edit()
                .putBoolean("show_reasoning", showReasoning).apply();
        paintReasoningRow();
        Toast.makeText(this, showReasoning ? "已显示思考过程" : "已隐藏思考过程（下一条生效）",
                Toast.LENGTH_SHORT).show();
    }

    @SuppressWarnings("deprecation")   // minSdk 21 环境无 AndroidX dispatcher
    @Override
    public void onBackPressed() {
        if (drawerOpen) closeDrawer();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);   // 去掉还在排队的上报/刷新任务
        net.shutdownNow();
        // 关掉 WS：否则读线程和 socket 会跟着旧 Activity 一起挂着，回来时还可能重复连接
        if (client != null) {
            try {
                client.disconnect();
            } catch (Exception ignored) {
            }
        }
    }

    // ================= 工具 =================

    private String textOf(Object content) {
        if (content == null) return "";
        if (content instanceof String) return (String) content;
        if (content instanceof List) {
            StringBuilder sb = new StringBuilder();
            for (Object part : (List<?>) content) {
                if (part instanceof Map) {
                    Object t = ((Map<?, ?>) part).get("text");
                    if (t != null) sb.append(t);
                } else if (part instanceof String) {
                    sb.append(part);
                }
            }
            return sb.toString();
        }
        return String.valueOf(content);
    }

    private static String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }

    private static double num(Object o) {
        return o instanceof Number ? ((Number) o).doubleValue() : 0;
    }

    private static String join(String sep, String a, String b) {
        if (a == null || a.isEmpty()) return b == null ? "" : b;
        if (b == null || b.isEmpty()) return a;
        return a + sep + b;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private String timeLabel(Object ts) {
        double d = num(ts);
        if (d <= 0) return "";
        long ms = (long) (d * 1000);
        if (ms < 1_000_000_000_000L) ms *= 1000;
        long delta = System.currentTimeMillis() - ms;
        if (delta < 60_000) return "刚刚";
        if (delta < 3_600_000) return (delta / 60_000) + " 分钟前";
        if (delta < 86_400_000L) return (delta / 3_600_000) + " 小时前";
        return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(ms));
    }

    /** 会话来源的显示名：侧栏里不要露出 weixin / tui 这种原始 source。 */
    private static String sourceLabel(String src) {
        if (src == null) return "";
        switch (src) {
            case "weixin": return "微信";
            case "telegram": return "Telegram";
            case "discord": return "Discord";
            case "slack": return "Slack";
            case "matrix": return "Matrix";
            case "feishu": return "飞书";
            case "webapp": return "网页";
            case "gui": return "App";
            case "desktop": return "桌面";
            case "acp": return "ACP";
            case "gateway": return "网关";
            case "local": return "本机";
            case "tui": return "终端";
            case "cli": return "CLI";
            case "oneshot": return "单次";
            case "cron": return "定时";
            case "tool": return "工具";
            case "kanban": return "看板";
            case "subagent": return "子代理";
            default: return src;
        }
    }

    /** 小工具：把 Object 当 List<Object> 用，避免到处强转。 */
    static final class JsonList {
        static List<Object> of(Object o) {
            if (o instanceof List) {
                List<Object> out = new ArrayList<>();
                for (Object v : (List<?>) o) out.add(v);
                return out;
            }
            return new ArrayList<>();
        }
    }
}
