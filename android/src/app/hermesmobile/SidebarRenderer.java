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
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 侧栏渲染：机器人分组之后的「搜索命中 / 会话（含置顶分区）/ 定时任务 / 消息平台 / 已归档」。
 *
 * 从 MainActivity 抽出的第三个功能域（1.14）。行内文案、置顶分区、归档折叠的判定全部照抄原实现，
 * 数据仍由宿主持有，这里只读数 + 画视图。
 */
final class SidebarRenderer {

    interface Host {
        Activity activity();

        LinearLayout container();

        int dp(int v);

        int colorText();

        int colorMuted();

        int colorAccent();

        /** 当前会话行的高亮底色。 */
        int colorHighlight();

        String currentSid();

        String str(Object o, String def);

        boolean boolOf(Object o);

        boolean isUnread(Map<String, Object> row);

        String timeLabel(Object value);

        String sourceLabel(String source);

        String join(String sep, String a, String b);

        String groupLabel(Map<String, Object> row);

        void openSession(Map<String, Object> row);

        void sessionMenu(Map<String, Object> row);

        void closeDrawer();

        void markAllRead();

        /** 跨 bot 的置顶会话（新版 WebApp 的 Pinned 段）。 */
        List<Map<String, Object>> pinnedGlobal();

        /** 打开跨 bot 置顶的会话（必要时先切到它所属的 bot）。 */
        void openPinned(Map<String, Object> row);

        /** 机器人分组由宿主画（它要读 profiles，不属于会话列表）。 */
        void renderBotsSection();

        CronSection cronSection();

        List<Map<String, Object>> sessions();

        List<Map<String, Object>> searchHits();

        List<Map<String, Object>> msgSessions();

        List<Map<String, Object>> archivedSessions();

        String filter();

        boolean showArchived();

        void setShowArchived(boolean value);

        boolean onlyUnread();
    }

    private final Host host;
    private boolean pinnedExpanded = true;

    SidebarRenderer(Host host) {
        this.host = host;
    }

    void render() {
        LinearLayout list = host.container();
        if (list == null) return;
        list.removeAllViews();
        host.renderBotsSection();

        // 置顶（跨 bot，和 WebApp 的 Pinned 段同一口径：置顶的会话排最前，不属于某个 bot 的列表）
        if (!host.pinnedGlobal().isEmpty() && host.filter().isEmpty()) {
            list.addView(pinnedHeader());
            if (pinnedExpanded) {
                for (Map<String, Object> row : host.pinnedGlobal()) {
                    if (!host.boolOf(row.get("pinned")) || !visible(row)) continue;
                    list.addView(pinnedRow(row));
                }
            }
        }

        // 搜索结果单独成段（服务端全文搜索）
        if (!host.searchHits().isEmpty()) {
            list.addView(sectionLabel("搜索结果"));
            renderSessionRows(host.searchHits(), false);
        }

        // 定时任务的 job 列表由宿主在调用 render() 之前 setJobs 好，这里只负责画
        CronSection cron = host.cronSection();
        boolean allEmpty = host.sessions().isEmpty() && cron.isEmpty()
                && host.msgSessions().isEmpty() && host.archivedSessions().isEmpty();

        list.addView(sectionLabel("会话"));
        if (allEmpty) {
            list.addView(emptyHint("暂无会话"));
            return;
        }

        // 置顶的会话排在最前面（WebApp 同样优先），否则置顶看不出变化
        List<Map<String, Object>> pinnedRows = new ArrayList<>();
        List<Map<String, Object>> rest = new ArrayList<>();
        for (Map<String, Object> row : host.sessions()) {
            if (host.boolOf(row.get("pinned"))) pinnedRows.add(row);
            else rest.add(row);
        }
        int shown = 0;
        if (!pinnedRows.isEmpty()) shown += renderSessionRows(pinnedRows, false);
        shown += renderSessionRows(rest, true);

        cron.render();

        if (!host.msgSessions().isEmpty()) {
            list.addView(sectionLabel("消息平台"));
            renderSessionRows(host.msgSessions(), false);
        }

        // 归档入口：先只显示一行计数，点开再展开
        if (!host.archivedSessions().isEmpty()) {
            LinearLayout toggle = new LinearLayout(host.activity());
            toggle.setOrientation(LinearLayout.HORIZONTAL);
            toggle.setGravity(Gravity.CENTER_VERTICAL);
            toggle.addView(TdIcon.view(host.activity(),
                    host.showArchived() ? TdIcon.CHEVRON_DOWN : TdIcon.CHEVRON_RIGHT,
                    14, host.colorAccent()));
            TextView toggleLabel = new TextView(host.activity());
            toggleLabel.setText("  已归档 (" + host.archivedSessions().size() + ")");
            toggleLabel.setTextColor(host.colorAccent());
            toggleLabel.setTextSize(TdUi.FONT_XS);
            toggle.addView(toggleLabel);
            toggle.setPadding(host.dp(8), host.dp(12), host.dp(8), host.dp(8));
            toggle.setOnClickListener(v -> {
                host.setShowArchived(!host.showArchived());
                render();
            });
            list.addView(toggle);
            if (host.showArchived()) renderSessionRows(host.archivedSessions(), false);
        }

        if (shown == 0 && !host.filter().isEmpty()) {
            list.addView(emptyHint("没有匹配的会话"));
        }
    }

    private boolean visible(Map<String, Object> row) {
        if (!host.onlyUnread()) return true;
        String id = host.str(row.get("session_id"), host.str(row.get("id"), ""));
        return id.equals(host.currentSid()) || host.isUnread(row);
    }

    /** WebApp 同款「已置顶」标题。 */
    private View pinnedHeader() {
        LinearLayout row = new LinearLayout(host.activity());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(host.dp(44));
        row.setPadding(host.dp(12), host.dp(14), host.dp(12), host.dp(4));
        TextView h = TdUi.text(host.activity(), "已置顶", TdUi.FONT_XS, host.colorMuted());
        row.addView(h);
        View ch = TdIcon.view(host.activity(),
                pinnedExpanded ? TdIcon.CHEVRON_DOWN : TdIcon.CHEVRON_RIGHT,
                12, host.colorMuted());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(host.dp(12), host.dp(12));
        lp.leftMargin = host.dp(4);
        row.addView(ch, lp);
        row.setOnClickListener(v -> {
            pinnedExpanded = !pinnedExpanded;
            render();
        });
        return row;
    }

    /** WebApp 置顶行：小圆点 + 标题 + 所属 bot/时间，紧凑一行。 */
    private View pinnedRow(final Map<String, Object> row) {
        Activity act = host.activity();
        String title = host.str(row.get("title"), "");
        if (title.isEmpty()) title = host.str(row.get("preview"), "未命名会话");
        String agent = host.str(row.get("agent_label"), "");
        String time = host.timeLabel(row.containsKey("last_active_at")
                ? row.get("last_active_at") : row.get("last_active"));
        LinearLayout item = new LinearLayout(act);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setMinimumHeight(host.dp(44));
        item.setPadding(host.dp(14), host.dp(6), host.dp(14), host.dp(6));
        GradientDrawable pressed = TdUi.box(TdUi.alpha(TdUi.BG_COMPONENT, 0.5f), TdUi.RADIUS_MD, act);
        GradientDrawable normal = TdUi.box(Color.TRANSPARENT, TdUi.RADIUS_MD, act);
        android.graphics.drawable.StateListDrawable sl = new android.graphics.drawable.StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, pressed);
        sl.addState(new int[]{}, normal);
        item.setBackground(sl);
        View dot = new View(act);
        GradientDrawable dbg = new GradientDrawable();
        dbg.setShape(GradientDrawable.OVAL);
        dbg.setColor(host.colorMuted());
        dot.setBackground(dbg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(host.dp(5), host.dp(5));
        dlp.rightMargin = host.dp(8);
        item.addView(dot, dlp);
        TextView t = TdUi.text(act, title, TdUi.FONT_S, host.colorText());
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        item.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String tail = agent.isEmpty() ? time : host.join(" · ", agent, time);
        TextView rt = TdUi.text(act, tail, TdUi.FONT_XS, host.colorMuted());
        rt.setSingleLine(true);
        rt.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f);
        rlp.leftMargin = host.dp(8);
        item.addView(rt, rlp);
        item.setOnClickListener(v -> {
            host.closeDrawer();
            host.openPinned(row);
        });
        item.setOnLongClickListener(v -> {
            host.sessionMenu(row);
            return true;
        });
        return item;
    }

    private TextView emptyHint(String text) {
        TextView none = new TextView(host.activity());
        none.setText(text);
        none.setTextColor(host.colorMuted());
        none.setTextSize(TdUi.FONT_S);
        none.setPadding(host.dp(12), host.dp(8), host.dp(12), host.dp(12));
        return none;
    }

    /** 画一组会话行；grouped=true 时按「今天 / 昨天 / 更早」插小标题。返回实际画出的行数。 */
    private int renderSessionRows(List<Map<String, Object>> rows, boolean grouped) {
        int shown = 0;
        String lastGroup = null;
        String filter = host.filter();
        for (Map<String, Object> row : rows) {
            if (!filter.isEmpty()) {
                String hay = (host.str(row.get("title"), "") + " " + host.str(row.get("preview"), "")).toLowerCase();
                if (!hay.contains(filter.toLowerCase())) continue;
            }
            if (!visible(row)) continue;
            shown++;
            if (grouped) {
                String group = host.groupLabel(row);
                if (!group.equals(lastGroup)) {
                    host.container().addView(TdUi.sectionHeader(host.activity(), group));
                    lastGroup = group;
                }
            }
            host.container().addView(drawerRow(row));
            host.container().addView(TdUi.divider(host.activity(), TdUi.SP_L));   // Cell 之间分隔线
        }
        return shown;
    }

    /** 单条会话行：TDesign Cell 三段式 —— 40dp 首字头像 / 标题+预览 / 右侧时间+未读 Badge。 */
    private View drawerRow(final Map<String, Object> row) {
        return drawerRow(row, false);
    }

    /** crossProfile=true：跨 bot 置顶行（预览行前标注所属 bot，点击会先切 bot 再打开）。 */
    private View drawerRow(final Map<String, Object> row, final boolean crossProfile) {
        Activity act = host.activity();
        final String id = host.str(row.get("session_id"), host.str(row.get("id"), ""));
        final boolean current = id.equals(host.currentSid());

        LinearLayout item = new LinearLayout(act);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setMinimumHeight(host.dp(72));
        item.setPadding(host.dp(TdUi.SP_L), host.dp(TdUi.SP_M), host.dp(TdUi.SP_L), host.dp(TdUi.SP_M));
        // 按压态：TDesign Cell 有 hover/press 反馈，否则点起来像没反应
        android.graphics.drawable.GradientDrawable normalBg =
                TdUi.box(current ? host.colorHighlight() : Color.TRANSPARENT, TdUi.RADIUS_MD, act);
        android.graphics.drawable.GradientDrawable pressedBg =
                TdUi.box(current ? host.colorHighlight() : TdUi.alpha(TdUi.BG_COMPONENT, 0.55f),
                        TdUi.RADIUS_MD, act);
        android.graphics.drawable.StateListDrawable sl = new android.graphics.drawable.StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, pressedBg);
        sl.addState(new int[]{}, normalBg);
        item.setBackground(sl);

        String title = host.str(row.get("title"), "");
        if (title.isEmpty()) title = host.str(row.get("preview"), "未命名会话");

        // 中：标题 + 预览（不带头像，和旧版一致）
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colLp.leftMargin = 0;

        LinearLayout titleRow = new LinearLayout(act);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        if (host.boolOf(row.get("pinned"))) {
            View pin = TdIcon.view(act, TdIcon.PIN, 12, TdUi.BRAND_HOVER);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(host.dp(12), host.dp(12));
            plp.rightMargin = host.dp(TdUi.SP_XS);
            titleRow.addView(pin, plp);
        }
        TextView t = TdUi.text(act, title, TdUi.FONT_S, host.colorText());
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(titleRow);

        String preview = host.str(row.get("preview"), "");
        if (preview.isEmpty()) preview = host.sourceLabel(host.str(row.get("source"), ""));
        if (crossProfile) {
            String agent = host.str(row.get("agent_label"), "");
            if (!agent.isEmpty()) preview = host.join(" · ", agent, preview);
        }
        TextView sub = TdUi.text(act, preview, TdUi.FONT_XS, TdUi.TEXT_SECONDARY);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = host.dp(2);
        col.addView(sub, slp);
        item.addView(col, colLp);

        // 右：时间 + 未读 Badge（垂直列）
        LinearLayout right = new LinearLayout(act);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = host.dp(TdUi.SP_S);
        TextView time = TdUi.text(act,
                host.timeLabel(row.containsKey("last_active_at") ? row.get("last_active_at") : row.get("last_active")),
                TdUi.FONT_XS, TdUi.TEXT_PLACEHOLDER);
        right.addView(time);
        if (host.isUnread(row) && !current) {
            TextView badge = TdUi.badge(act, 1);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = host.dp(TdUi.SP_XS);
            right.addView(badge, blp);
        }
        item.addView(right, rlp);
        View chev = TdIcon.view(act, TdIcon.CHEVRON_RIGHT, 14, TdUi.TEXT_PLACEHOLDER);
        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(host.dp(14), host.dp(14));
        chLp.leftMargin = host.dp(TdUi.SP_XS);
        item.addView(chev, chLp);

        item.setOnClickListener(v -> {
            host.closeDrawer();
            if (crossProfile) host.openPinned(row);
            else host.openSession(row);
        });
        if (!crossProfile) {
            item.setOnLongClickListener(v -> {
                host.sessionMenu(row);
                return true;
            });
        }
        return item;
    }

    /** 带右侧动作按钮的分组标题（例如「会话 … 全部已读」）。 */
    private View sectionLabelRow(String text, String action, Runnable onClick) {
        Activity act = host.activity();
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(host.dp(TdUi.CELL_HEIGHT));
        row.setPadding(host.dp(TdUi.SP_M), host.dp(TdUi.SP_L), host.dp(TdUi.SP_M), host.dp(TdUi.SP_XS));

        TextView h = new TextView(act);
        h.setText(text);
        h.setTextColor(host.colorMuted());
        h.setTextSize(TdUi.FONT_XS);
        h.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
        row.addView(h, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView a = new TextView(act);
        a.setText(action);
        a.setTextColor(host.colorAccent());
        a.setTextSize(TdUi.FONT_XS);
        a.setPadding(host.dp(8), 0, 0, 0);
        a.setOnClickListener(v -> onClick.run());
        row.addView(a);
        return row;
    }

    /** 分组小标题。 */
    private TextView sectionLabel(String text) {
        TextView h = new TextView(host.activity());
        h.setText(text);
        h.setTextColor(host.colorMuted());
        h.setTextSize(TdUi.FONT_XS);
        h.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        h.setPadding(host.dp(8), host.dp(16), host.dp(8), host.dp(8));
        return h;
    }
}
