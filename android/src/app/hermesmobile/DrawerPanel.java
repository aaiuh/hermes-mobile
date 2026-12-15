/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import app.hermesmobile.core.HermesClient;

import static app.hermesmobile.MainActivity.boolOf;
import static app.hermesmobile.MainActivity.join;
import static app.hermesmobile.MainActivity.str;

/**
 * 侧栏（抽屉）视图控制器：构建、开合动画、机器人分区、搜索与全部已读。
 *
 * 2.1 重构第 ① 步：从 MainActivity 迁出（原 793–1121 行区块）。
 * 与宿主的耦合面收敛成「同包、读写宿主字段」——它本质上是 MainActivity 的一层视图，
 * 用 Fragment 式的紧耦合换掉 25 个方法的 Host 接口，代价是必须在同包内使用。
 */
final class DrawerPanel {

    private final MainActivity host;

    private View drawer;
    private View scrim;
    private LinearLayout list;
    private ScrollView scroll;
    private boolean open;

    SidebarRenderer sidebar;
    CronSection cronSection;

    private int searchToken;
    private EditText searchField;
    private View filterButton;
    private boolean agentsExpanded = true;
    private boolean onlyUnread;

    DrawerPanel(MainActivity host) {
        this.host = host;
    }

    // ---- WebApp 侧栏配色（深色蓝紫 / 浅色沿用 TDesign 浅色） ----
    private int dBg() { return host.lightTheme ? host.PANEL : Color.parseColor("#0B1020"); }
    private int dCard() { return host.lightTheme ? Color.parseColor("#F5F7FC") : Color.parseColor("#141B2E"); }
    private int dCardSelected() { return host.lightTheme ? Color.parseColor("#E7ECFF") : Color.parseColor("#2A3B84"); }
    private int dBorder() { return host.lightTheme ? host.LINE : Color.parseColor("#283553"); }
    private int dBorderSelected() { return host.lightTheme ? TdUi.BRAND : Color.parseColor("#6577FF"); }
    private int dText() { return host.lightTheme ? host.FG : Color.parseColor("#F2F5FF"); }
    private int dMuted() { return host.lightTheme ? host.MUTED : Color.parseColor("#8F97B2"); }
    private int dAccent() { return host.lightTheme ? host.ACCENT : Color.parseColor("#7383FF"); }
    private int dHighlight() { return host.lightTheme ? host.RAISED : Color.parseColor("#1A2542"); }
    private int dGreen() { return host.lightTheme ? TdUi.SUCCESS : Color.parseColor("#3DDC97"); }
    private int dToolBg() { return host.lightTheme ? TdUi.BG_COMPONENT : Color.parseColor("#1A2238"); }

    private String currentProfileLabel() {
        String label = host.profiles.isEmpty() ? "" : ContentFormat.profileDisplayName(host.profiles, host.profile);
        if (label == null || label.trim().isEmpty()) label = host.profile == null ? "" : host.profile;
        return label;
    }

    private String initialOf(String label) {
        if (label == null) return "H";
        String t = label.trim();
        return t.isEmpty() ? "H" : t.substring(0, 1).toUpperCase();
    }

    private int avatarColor(String key) {
        int[] colors = {
                Color.parseColor("#D8674F"), Color.parseColor("#4776E6"),
                Color.parseColor("#2BA471"), Color.parseColor("#8B5CF6"),
                Color.parseColor("#D99A3D"), Color.parseColor("#2FA6B8")
        };
        if (key != null && key.toLowerCase().contains("hermes mobile")) return colors[0];
        return colors[Math.abs((key == null ? "" : key).hashCode()) % colors.length];
    }

    private FrameLayout iconButton(String icon, Runnable click) {
        FrameLayout btn = new FrameLayout(host);
        btn.setBackground(TdUi.box(dToolBg(), TdUi.RADIUS_MD, host));
        int size = host.dp(40);
        btn.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        View ic = TdIcon.view(host, icon, 18, dMuted());
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(host.dp(18), host.dp(18));
        ilp.gravity = Gravity.CENTER;
        btn.addView(ic, ilp);
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setOnClickListener(v -> click.run());
        return btn;
    }

    boolean isOpen() {
        return open;
    }

    LinearLayout list() {
        return list;
    }

    /** 把侧栏列表滚到底：键盘弹起、可用高度变矮时用，避免用户以为下面的分区没了。 */
    void scrollToBottom() {
        if (scroll == null) return;
        scroll.post(() -> {
            if (list != null) scroll.smoothScrollTo(0, Math.max(0, list.getHeight() - scroll.getHeight()));
        });
    }

    // ------------------------------------------------------------------ 构建

    /** 构建抽屉视图；返回后由宿主塞进根 FrameLayout（带 -宽度 的初始位移）。 */
    View build() {
        LinearLayout pane = new LinearLayout(host);
        pane.setOrientation(LinearLayout.VERTICAL);
        pane.setBackgroundColor(dBg());
        pane.setPadding(0, host.dp(40), 0, 0);
        pane.setElevation(0);   // 抽屉靠更深一层的色阶分层，不用阴影

        LinearLayout head = new LinearLayout(host);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(host.dp(20), host.dp(8), host.dp(14), host.dp(6));

        TextView title = new TextView(host);
        title.setText("对话");
        title.setTextColor(dText());
        title.setTextSize(TdUi.FONT_XL);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout tools = new LinearLayout(host);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout checkBtn = iconButton(TdIcon.CHECK, this::markAllRead);
        tools.addView(checkBtn);
        filterButton = iconButton(TdIcon.FILTER, () -> {
            onlyUnread = !onlyUnread;
            filterButton.setAlpha(onlyUnread ? 1f : 0.62f);
            host.renderDrawer();
        });
        filterButton.setAlpha(0.62f);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(host.dp(40), host.dp(40));
        flp.leftMargin = host.dp(6);
        tools.addView(filterButton, flp);
        FrameLayout searchBtn = iconButton(TdIcon.SEARCH, () -> {
            boolean show = searchField != null && searchField.getVisibility() != View.VISIBLE;
            if (searchField != null) {
                searchField.setVisibility(show ? View.VISIBLE : View.GONE);
                if (show) searchField.requestFocus();
                else {
                    searchField.setText("");
                    host.sessionFilter = "";
                    host.renderDrawer();
                }
            }
        });
        LinearLayout.LayoutParams slp3 = new LinearLayout.LayoutParams(host.dp(40), host.dp(40));
        slp3.leftMargin = host.dp(6);
        tools.addView(searchBtn, slp3);
        head.addView(tools);
        pane.addView(head);

        // 搜索框默认收起，点右上放大镜展开（和 WebApp 一致）
        EditText search = new EditText(host);
        searchField = search;
        search.setHint("搜索会话");
        search.setTextColor(dText());
        search.setHintTextColor(dMuted());
        search.setTextSize(TdUi.FONT_S);
        search.setSingleLine(true);
        search.setPadding(host.dp(TdUi.SP_M), host.dp(TdUi.SP_S), host.dp(TdUi.SP_M), host.dp(TdUi.SP_S));
        search.setMinHeight(host.dp(TdUi.BTN_MEDIUM));
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(dCard());
        sbg.setCornerRadius(host.dp(TdUi.RADIUS_MD));
        sbg.setStroke(host.dp(1), dBorder());
        search.setBackground(sbg);
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(android.text.Editable s) {
                host.sessionFilter = s == null ? "" : s.toString().trim();
                host.renderDrawer();
                if (host.sessionFilter.length() >= 2) serverSearch(host.sessionFilter);
                else if (!host.searchHits.isEmpty()) {
                    host.searchHits.clear();
                    host.renderDrawer();
                }
            }
        });
        LinearLayout.LayoutParams slp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp2.leftMargin = host.dp(16);
        slp2.rightMargin = host.dp(16);
        slp2.topMargin = host.dp(4);
        slp2.bottomMargin = host.dp(8);
        search.setVisibility(View.GONE);
        pane.addView(search, slp2);

        // 新建对话：宽按钮 + 左侧气泡图标 + 右侧当前头像/下拉箭头
        LinearLayout newBtn = new LinearLayout(host);
        newBtn.setOrientation(LinearLayout.HORIZONTAL);
        newBtn.setGravity(Gravity.CENTER_VERTICAL);
        newBtn.setMinimumHeight(host.dp(52));
        newBtn.setPadding(host.dp(16), 0, host.dp(12), 0);
        newBtn.setBackground(TdUi.boxStroke(dCard(), 14, dBorder(), host));
        View chatIcon = TdIcon.view(host, TdIcon.CHAT, 18, dText());
        LinearLayout.LayoutParams cilp = new LinearLayout.LayoutParams(host.dp(18), host.dp(18));
        cilp.rightMargin = host.dp(10);
        newBtn.addView(chatIcon, cilp);
        TextView newLabel = TdUi.text(host, "新建对话", TdUi.FONT_S, dText());
        newLabel.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        newBtn.addView(newLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View sep = new View(host);
        sep.setBackgroundColor(dBorder());
        LinearLayout.LayoutParams seplp = new LinearLayout.LayoutParams(host.dp(1), host.dp(22));
        seplp.leftMargin = host.dp(8);
        seplp.rightMargin = host.dp(10);
        newBtn.addView(sep, seplp);
        String curName = currentProfileLabel();
        TextView avatar = TdUi.avatar(host, initialOf(curName), 28, avatarColor(curName));
        newBtn.addView(avatar);
        View chev = TdIcon.view(host, TdIcon.CHEVRON_DOWN, 14, dMuted());
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(host.dp(14), host.dp(14));
        chlp.leftMargin = host.dp(6);
        newBtn.addView(chev, chlp);
        newBtn.setOnClickListener(v -> {
            close();
            host.newChat();
        });
        LinearLayout.LayoutParams nblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nblp.leftMargin = host.dp(16);
        nblp.rightMargin = host.dp(16);
        nblp.topMargin = host.dp(6);
        nblp.bottomMargin = host.dp(8);
        pane.addView(newBtn, nblp);

        // 思考过程 / Markdown / 换服务器：都收进右上角的齿轮设置里（openSettings）

        ScrollView ds = new ScrollView(host);
        scroll = ds;
        ds.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(host);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(host.dp(8), 0, host.dp(8), host.dp(TdUi.SP_XL));

        cronSection = new CronSection(new CronSection.Host() {
            public Activity activity() { return host; }
            public LinearLayout container() { return list; }
            public HermesClient client() { return host.client; }
            public String profile() { return host.profile; }
            public int dp(int v) { return host.dp(v); }
            public int colorText() { return host.FG; }
            public int colorMuted() { return host.MUTED; }
            public int colorAccent() { return host.ACCENT; }
            public java.util.concurrent.Executor net() { return host.net; }
            public void post(Runnable r) { host.ui.post(r); }
            public void toast(String text) { TdToast.show(host, text); }
            public void setStatus(String text) { host.setStatus(text); }
            public void refresh() { host.refreshChatList(); }
            public void openRun(Map<String, Object> row) { host.openSession(row); }
            public void closeDrawer() { DrawerPanel.this.close(); }
        });

        sidebar = new SidebarRenderer(new SidebarRenderer.Host() {
            public Activity activity() { return host; }
            public LinearLayout container() { return list; }
            public int dp(int v) { return host.dp(v); }
            public int colorText() { return dText(); }
            public int colorMuted() { return dMuted(); }
            public int colorAccent() { return dAccent(); }
            public int colorHighlight() { return dHighlight(); }
            public String currentSid() { return host.session.sid; }
            public String str(Object o, String def) { return MainActivity.str(o, def); }
            public boolean boolOf(Object o) { return MainActivity.boolOf(o); }
            public boolean isUnread(Map<String, Object> row) { return host.isUnread(row); }
            public String timeLabel(Object v) { return host.timeLabel(v); }
            public String sourceLabel(String src) { return MainActivity.sourceLabel(src); }
            public String join(String sep, String a, String b) { return MainActivity.join(sep, a, b); }
            public String groupLabel(Map<String, Object> row) { return host.groupLabel(row); }
            public void openSession(Map<String, Object> row) { host.openSession(row); }
            public void sessionMenu(Map<String, Object> row) { host.sessionMenu(row); }
            public void closeDrawer() { DrawerPanel.this.close(); }
            public void markAllRead() { DrawerPanel.this.markAllRead(); }
            public List<Map<String, Object>> pinnedGlobal() { return host.pinnedGlobal; }
            public void openPinned(Map<String, Object> row) { host.openPinned(row); }
            public void renderBotsSection() { DrawerPanel.this.renderBotsSection(); }
            public CronSection cronSection() { return cronSection; }
            public List<Map<String, Object>> sessions() { return host.sessions; }
            public List<Map<String, Object>> searchHits() { return host.searchHits; }
            public List<Map<String, Object>> msgSessions() { return host.msgSessions; }
            public List<Map<String, Object>> archivedSessions() { return host.archivedSessions; }
            public String filter() { return host.sessionFilter; }
            public boolean showArchived() { return host.showArchived; }
            public void setShowArchived(boolean v) { host.showArchived = v; }
            public boolean onlyUnread() { return onlyUnread; }
        });

        ds.addView(list, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        pane.addView(ds, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        drawer = pane;
        return pane;
    }

    /** 遮罩：宿主建好后交给这里管理显隐与点击关闭。 */
    void attachScrim(View scrim) {
        this.scrim = scrim;
        scrim.setOnClickListener(v -> close());
    }

    // ------------------------------------------------------------------ 开合

    void open() {
        if (open || drawer == null || scrim == null) return;
        open = true;
        scrim.setVisibility(View.VISIBLE);
        android.animation.ObjectAnimator sa = android.animation.ObjectAnimator.ofFloat(scrim, "alpha", 0f, 1f);
        sa.setDuration(200);
        sa.start();
        android.animation.ObjectAnimator da = android.animation.ObjectAnimator.ofFloat(
                drawer, "translationX", drawer.getTranslationX(), 0f);
        da.setDuration(240);
        da.setInterpolator(new DecelerateInterpolator(1.6f));
        da.start();
    }

    void close() {
        if (!open || drawer == null || scrim == null) return;
        open = false;
        int dw = drawer.getWidth() > 0 ? drawer.getWidth()
                : (int) (host.getResources().getDisplayMetrics().widthPixels * 0.84f);
        android.animation.ObjectAnimator da = android.animation.ObjectAnimator.ofFloat(
                drawer, "translationX", drawer.getTranslationX(), -dw);
        da.setDuration(200);
        da.start();
        android.animation.ObjectAnimator sa = android.animation.ObjectAnimator.ofFloat(
                scrim, "alpha", scrim.getAlpha(), 0f);
        sa.setDuration(200);
        sa.start();
        host.ui.postDelayed(() -> {
            if (!open && scrim != null) scrim.setVisibility(View.GONE);
        }, 220);
    }

    void render() {
        if (list == null) return;
        if (cronSection != null) cronSection.setJobs(host.cronJobs);
        if (sidebar != null) sidebar.render();
    }

    // ------------------------------------------------------------------ 搜索 / 已读

    /** 服务端搜索（防抖 350ms，丢弃过期结果）。 */
    void serverSearch(final String q) {
        final int token = ++searchToken;
        host.ui.postDelayed(() -> host.bg(() -> {
            if (token != searchToken) return;
            try {
                final List<Map<String, Object>> hits = host.client.searchSessions(q, host.profile, 20);
                host.ui.post(() -> {
                    if (token != searchToken) return;
                    host.searchHits.clear();
                    host.searchHits.addAll(hits);
                    host.renderDrawer();
                });
            } catch (Exception ignored) {
                // 搜索失败就退回本地过滤，不打扰用户
            }
        }), 350);
    }

    /** 把当前列表里所有未读会话标为已读（服务端写 last_read_at，多端一致）。 */
    void markAllRead() {
        host.bg(() -> {
            int n = 0;
            for (Map<String, Object> row : new ArrayList<>(host.sessions)) {
                if (!boolOf(row.get("unread"))) continue;
                String id = str(row.get("session_id"), str(row.get("id"), ""));
                if (id.isEmpty()) continue;
                try {
                    host.client.markRead(id, false, host.profile);
                    row.put("unread", false);
                    n++;
                } catch (Exception ignored) {
                }
            }
            final int cnt = n;
            host.ui.post(() -> {
                host.renderDrawer();
                TdToast.show(host, cnt == 0 ? "没有未读会话" : "已全部标为已读（" + cnt + "）");
            });
        });
    }

    // ------------------------------------------------------------------ 机器人分区

    /** 分组小标题（机器人 / 会话）。 */
    TextView sectionLabel(String text) {
        TextView h = new TextView(host);
        h.setText(text);
        h.setTextColor(host.MUTED);
        h.setTextSize(TdUi.FONT_XS);
        h.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);   // TDesign 分区标题用常规字重
        h.setPadding(host.dp(12), host.dp(16), host.dp(12), host.dp(4));
        return h;
    }

    /** 智能体分区：WebApp 同款标题 + 数量徽标 + 连接状态 + 头像卡片。 */
    void renderBotsSection() {
        if (list == null) return;
        LinearLayout head = new LinearLayout(host);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(host.dp(12), host.dp(16), host.dp(8), host.dp(4));
        TextView title = TdUi.text(host, "智能体", TdUi.FONT_XS, dMuted());
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int count = host.profiles.isEmpty() ? 1 : host.profiles.size();
        TextView badge = TdUi.text(host, String.valueOf(count), TdUi.FONT_XS, dAccent());
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(host.dp(7), host.dp(1), host.dp(7), host.dp(1));
        GradientDrawable bbg = new GradientDrawable();
        bbg.setColor(TdUi.alpha(dAccent(), 0.20f));
        bbg.setCornerRadius(host.dp(8));
        badge.setBackground(bbg);
        head.addView(badge);
        View add = TdIcon.view(host, TdIcon.CHAT, 16, dMuted());
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(host.dp(16), host.dp(16));
        alp.leftMargin = host.dp(8);
        head.addView(add, alp);
        add.setOnClickListener(v -> TdToast.show(host, "智能体管理请在 WebApp 里操作"));
        list.addView(head);

        if (host.profiles.isEmpty()) {
            LinearLayout only = new LinearLayout(host);
            only.setPadding(host.dp(16), host.dp(8), host.dp(16), host.dp(8));
            TextView one = TdUi.text(host, host.profile.isEmpty() ? "default" : host.profile, TdUi.FONT_S, dText());
            only.addView(one);
            list.addView(only);
            return;
        }

        boolean connected = host.wsReady();
        LinearLayout status = new LinearLayout(host);
        status.setOrientation(LinearLayout.HORIZONTAL);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setMinimumHeight(host.dp(44));
        status.setPadding(host.dp(12), host.dp(6), host.dp(8), host.dp(6));
        View dot = new View(host);
        GradientDrawable dbg = new GradientDrawable();
        dbg.setShape(GradientDrawable.OVAL);
        dbg.setColor(connected ? dGreen() : TdUi.WARNING);
        dot.setBackground(dbg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(host.dp(6), host.dp(6));
        dlp.rightMargin = host.dp(8);
        status.addView(dot, dlp);
        TextView name = TdUi.text(host, currentProfileLabel(), TdUi.FONT_S, dText());
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        status.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView conn = TdUi.text(host, connected ? "已连接" : "连接中", TdUi.FONT_XS,
                connected ? dGreen() : TdUi.WARNING);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = host.dp(8);
        status.addView(conn, clp);
        View plus = TdIcon.view(host, TdIcon.PLUS, 16, dMuted());
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(host.dp(16), host.dp(16));
        plp.leftMargin = host.dp(10);
        status.addView(plus, plp);
        plus.setOnClickListener(v -> TdToast.show(host, "智能体管理请在 WebApp 里操作"));
        android.widget.FrameLayout chevBtn = TdIcon.button(host,
                agentsExpanded ? TdIcon.CHEVRON_UP : TdIcon.CHEVRON_DOWN,
                14, dMuted(), () -> {
                    agentsExpanded = !agentsExpanded;
                    render();
                });
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(host.dp(44), host.dp(44));
        vp.leftMargin = host.dp(0);
        status.addView(chevBtn, vp);
        status.setOnClickListener(v -> {
            agentsExpanded = !agentsExpanded;
            render();
        });
        list.addView(status);

        if (!agentsExpanded) return;
        for (Map<String, Object> p : host.profiles) list.addView(botCard(p));
    }

    private View botCard(final Map<String, Object> p) {
        final String name = str(p.get("name"), "default");
        boolean active = name.equals(host.profile);
        String label = ContentFormat.botMetaTitle(p);
        if (label == null || label.isEmpty()) label = str(p.get("bot_title"), str(p.get("title"), ""));
        if (label.isEmpty()) label = str(p.get("display_name"), "");
        if (label.isEmpty()) label = name;

        LinearLayout item = new LinearLayout(host);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setMinimumHeight(host.dp(64));
        item.setPadding(host.dp(12), host.dp(10), host.dp(12), host.dp(10));
        item.setBackground(TdUi.boxStroke(active ? dCardSelected() : dCard(), 14,
                active ? dBorderSelected() : dBorder(), host));

        TextView avatar = TdUi.avatar(host, initialOf(label), 40, avatarColor(name));
        LinearLayout.LayoutParams avlp = new LinearLayout.LayoutParams(host.dp(40), host.dp(40));
        avlp.rightMargin = host.dp(12);
        item.addView(avatar, avlp);

        LinearLayout col = new LinearLayout(host);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = TdUi.text(host, label, TdUi.FONT_S, dText());
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(t);
        String sub = str(p.get("description"), "");
        if (sub.isEmpty()) sub = active ? "当前会话" : "暂无描述";
        TextView d = TdUi.text(host, sub, TdUi.FONT_XS, dMuted());
        d.setSingleLine(true);
        d.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = host.dp(3);
        col.addView(d, dlp);
        item.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        item.setOnClickListener(v -> host.switchProfile(name));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = host.dp(4);
        lp.rightMargin = host.dp(4);
        lp.topMargin = host.dp(4);
        lp.bottomMargin = host.dp(4);
        item.setLayoutParams(lp);
        return item;
    }

}
