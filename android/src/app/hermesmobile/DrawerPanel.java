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

    DrawerPanel(MainActivity host) {
        this.host = host;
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
        pane.setBackgroundColor(host.PANEL);
        pane.setPadding(0, host.dp(40), 0, 0);
        pane.setElevation(0);   // 抽屉靠更深一层的色阶分层，不用阴影

        LinearLayout head = new LinearLayout(host);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(host.dp(16), host.dp(8), host.dp(12), host.dp(8));

        TextView title = new TextView(host);
        title.setText("Hermes");
        title.setTextColor(host.FG);
        title.setTextSize(TdUi.FONT_M);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pane.addView(head);

        // 会话搜索（本地即时过滤 + 防抖的服端搜索）
        EditText search = new EditText(host);
        search.setHint("搜索会话");
        search.setTextColor(TdUi.TEXT_PRIMARY);
        search.setHintTextColor(TdUi.TEXT_PLACEHOLDER);
        search.setTextSize(TdUi.FONT_S);
        search.setSingleLine(true);
        search.setPadding(host.dp(TdUi.SP_M), host.dp(TdUi.SP_S), host.dp(TdUi.SP_M), host.dp(TdUi.SP_S));
        search.setMinHeight(host.dp(TdUi.BTN_MEDIUM));
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(TdUi.BG_ELEVATED);
        sbg.setCornerRadius(host.dp(TdUi.RADIUS_MD));
        sbg.setStroke(host.dp(1), host.LINE);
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
        slp2.bottomMargin = host.dp(8);
        pane.addView(search, slp2);

        LinearLayout newRowWrap = new LinearLayout(host);
        newRowWrap.setOrientation(LinearLayout.HORIZONTAL);
        newRowWrap.setGravity(Gravity.CENTER_VERTICAL);
        newRowWrap.addView(TdIcon.view(host, TdIcon.PLUS, 16, TdUi.BRAND_HOVER));
        LinearLayout.LayoutParams nrIconLp = new LinearLayout.LayoutParams(host.dp(16), host.dp(16));
        nrIconLp.rightMargin = host.dp(TdUi.SP_S);
        newRowWrap.getChildAt(0).setLayoutParams(nrIconLp);
        TextView newRow = new TextView(host);
        newRow.setText("新建会话");
        newRow.setTextColor(TdUi.BRAND_HOVER);
        newRow.setTextSize(TdUi.FONT_S);
        newRow.setGravity(Gravity.CENTER_VERTICAL);
        newRowWrap.addView(newRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        newRowWrap.setMinimumHeight(host.dp(TdUi.CELL_HEIGHT));
        newRowWrap.setPadding(host.dp(TdUi.SP_L), 0, host.dp(TdUi.SP_L), 0);
        newRowWrap.setOnClickListener(v -> {
            close();
            host.newChat();
        });
        LinearLayout.LayoutParams nrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nrLp.topMargin = host.dp(TdUi.SP_XS);
        pane.addView(newRowWrap, nrLp);

        // 思考过程 / Markdown / 换服务器：都收进右上角的齿轮设置里（openSettings）
        pane.addView(TdUi.divider(host, TdUi.SP_L));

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
            public int colorText() { return host.FG; }
            public int colorMuted() { return host.MUTED; }
            public int colorAccent() { return host.ACCENT; }
            public int colorHighlight() { return host.RAISED; }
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

    /** 机器人列表：每个 profile 一行，当前的在用项高亮；点一行即切到该 profile 并重拉会话。 */
    void renderBotsSection() {
        if (list == null) return;
        list.addView(sectionLabel("机器人"));
        if (host.profiles.isEmpty()) {
            TextView one = new TextView(host);
            one.setText(host.profile.isEmpty() ? "default" : host.profile);
            one.setTextColor(host.ACCENT);
            one.setTextSize(TdUi.FONT_S);
            one.setPadding(host.dp(8), host.dp(8), host.dp(8), host.dp(8));
            list.addView(one);
            return;
        }
        for (Map<String, Object> p : host.profiles) {
            list.addView(botRow(p));
        }
    }

    private View botRow(final Map<String, Object> p) {
        final String name = str(p.get("name"), "default");
        boolean active = name.equals(host.profile);
        LinearLayout item = new LinearLayout(host);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(host.dp(8), host.dp(8), host.dp(8), host.dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(active ? host.RAISED : Color.TRANSPARENT);
        bg.setCornerRadius(host.dp(12));
        item.setBackground(bg);

        TextView t = new TextView(host);
        // 与新版 WebApp 的 agent 行取名顺序一致：ui_meta['hermes-bots'].title → bot_title → display_name → profile id
        String label = ContentFormat.botMetaTitle(p);
        if (label.isEmpty()) label = str(p.get("bot_title"), str(p.get("title"), ""));
        if (label.isEmpty()) label = str(p.get("display_name"), "");
        if (label.isEmpty()) label = name;
        t.setText(label);
        t.setTextColor(active ? host.ACCENT : host.FG);
        t.setTextSize(TdUi.FONT_S);
        t.setTypeface(Typeface.DEFAULT, active ? Typeface.BOLD : Typeface.NORMAL);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);

        LinearLayout labelRow = new LinearLayout(host);
        labelRow.setOrientation(LinearLayout.HORIZONTAL);
        labelRow.setGravity(Gravity.CENTER_VERTICAL);
        labelRow.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (active) {
            // 「当前」用弱化标签：品牌色文字 + 16% 品牌底，不抢标题视线
            TextView cur = TdUi.text(host, "当前", TdUi.FONT_XS, TdUi.BRAND_HOVER);
            GradientDrawable cbg = new GradientDrawable();
            cbg.setColor(TdUi.alpha(TdUi.BRAND, 0.16f));
            cbg.setCornerRadius(host.dp(TdUi.RADIUS_SM));
            cur.setBackground(cbg);
            cur.setPadding(host.dp(TdUi.SP_S), 0, host.dp(TdUi.SP_S), 0);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.leftMargin = host.dp(8);
            labelRow.addView(cur, clp);
        }
        item.addView(labelRow);

        // 第二行：当前 bot 显示真实模型名，其他 bot 显示描述
        String sub;
        if (active) {
            String m = host.currentModel == null || host.currentModel.isEmpty() ? "" : MainActivity.fullModel(host.currentModel);
            sub = m.isEmpty() ? "当前会话" : m;
        } else {
            sub = str(p.get("description"), "");
        }
        if (!sub.isEmpty()) {
            TextView d = new TextView(host);
            d.setText(sub);
            d.setTextColor(host.MUTED);
            d.setTextSize(TdUi.FONT_XS);
            d.setSingleLine(true);
            d.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = host.dp(2);
            item.addView(d, dlp);
        }

        item.setOnClickListener(v -> host.switchProfile(name));
        return item;
    }
}
