/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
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
    }

    private final Host host;

    SidebarRenderer(Host host) {
        this.host = host;
    }

    void render() {
        LinearLayout list = host.container();
        if (list == null) return;
        list.removeAllViews();
        host.renderBotsSection();

        // 搜索结果单独成段（服务端全文搜索）
        if (!host.searchHits().isEmpty()) {
            list.addView(sectionLabel("搜索结果"));
            renderSessionRows(host.searchHits(), false);
        }

        // 定时任务的 job 列表由宿主在调用 render() 之前 setJobs 好，这里只负责画
        CronSection cron = host.cronSection();
        boolean allEmpty = host.sessions().isEmpty() && cron.isEmpty()
                && host.msgSessions().isEmpty() && host.archivedSessions().isEmpty();

        list.addView(sectionLabelRow("会话", "全部已读", host::markAllRead));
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
            TextView toggle = new TextView(host.activity());
            toggle.setText((host.showArchived() ? "▾ 已归档 (" : "▸ 已归档 (") + host.archivedSessions().size() + ")");
            toggle.setTextColor(host.colorAccent());
            toggle.setTextSize(12);
            toggle.setPadding(host.dp(10), host.dp(12), host.dp(10), host.dp(6));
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

    private TextView emptyHint(String text) {
        TextView none = new TextView(host.activity());
        none.setText(text);
        none.setTextColor(host.colorMuted());
        none.setTextSize(14);
        none.setPadding(host.dp(12), host.dp(10), host.dp(12), host.dp(12));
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
            shown++;
            if (grouped) {
                String group = host.groupLabel(row);
                if (!group.equals(lastGroup)) {
                    TextView h = new TextView(host.activity());
                    h.setText(group);
                    h.setTextColor(host.colorMuted());
                    h.setTextSize(11);
                    h.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                    h.setPadding(host.dp(10), host.dp(14), host.dp(10), host.dp(6));
                    host.container().addView(h);
                    lastGroup = group;
                }
            }
            host.container().addView(drawerRow(row));
        }
        return shown;
    }

    /** 单条会话行：标题（含 📌）+ 未读圆点 + 时间 · 来源。 */
    private View drawerRow(final Map<String, Object> row) {
        Activity act = host.activity();
        LinearLayout item = new LinearLayout(act);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(host.dp(10), host.dp(10), host.dp(10), host.dp(10));
        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.TRANSPARENT);
        bg.setCornerRadius(host.dp(12));
        item.setBackground(bg);

        String id = host.str(row.get("session_id"), host.str(row.get("id"), ""));
        if (id.equals(host.currentSid())) bg.setColor(host.colorHighlight());

        TextView t = new TextView(act);
        String title = host.str(row.get("title"), "");
        if (title.isEmpty()) title = host.str(row.get("preview"), "未命名会话");
        if (host.boolOf(row.get("pinned"))) title = "📌 " + title;
        t.setText(title);
        t.setTextColor(host.colorText());
        t.setTextSize(15);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);

        // 标题行：标题 + 未读圆点（当前会话不算未读）
        LinearLayout titleRow = new LinearLayout(act);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (host.isUnread(row) && !id.equals(host.currentSid())) {
            View dot = new View(act);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(host.colorAccent());
            dot.setBackground(dg);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(host.dp(8), host.dp(8));
            dlp.leftMargin = host.dp(8);
            titleRow.addView(dot, dlp);
        }
        item.addView(titleRow);

        TextView meta = new TextView(act);
        String time = host.timeLabel(row.containsKey("last_active_at") ? row.get("last_active_at") : row.get("last_active"));
        String src = host.str(row.get("source"), "");
        meta.setText(host.join(" · ", time, host.sourceLabel(src)));
        meta.setTextColor(host.colorMuted());
        meta.setTextSize(11);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = host.dp(2);
        item.addView(meta, mlp);

        item.setOnClickListener(v -> {
            host.closeDrawer();
            host.openSession(row);
        });
        item.setOnLongClickListener(v -> {
            host.sessionMenu(row);
            return true;
        });
        return item;
    }

    /** 带右侧动作按钮的分组标题（例如「会话 … 全部已读」）。 */
    private View sectionLabelRow(String text, String action, Runnable onClick) {
        Activity act = host.activity();
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(host.dp(10), host.dp(14), host.dp(10), host.dp(6));

        TextView h = new TextView(act);
        h.setText(text);
        h.setTextColor(host.colorMuted());
        h.setTextSize(11);
        h.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        row.addView(h, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView a = new TextView(act);
        a.setText(action);
        a.setTextColor(host.colorAccent());
        a.setTextSize(11);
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
        h.setTextSize(11);
        h.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        h.setPadding(host.dp(10), host.dp(14), host.dp(10), host.dp(6));
        return h;
    }
}
