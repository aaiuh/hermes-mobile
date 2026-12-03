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
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Map;

/**
 * 任务进度卡：todo.updated 事件与 resume 的 todo_state 都喂给它。
 *
 * 从 MainActivity 抽出的第二个功能域（1.13）。只负责把卡片画进容器并维护展开状态，
 * 底部留白 / 滚动跟随这些宿主行为由 {@link Host} 提供。
 */
final class TodoCard {

    interface Host {
        Activity activity();

        LinearLayout container();

        int dp(int v);

        int colorText();

        int colorMuted();

        int colorAccent();

        int colorSurface();

        int colorLine();

        /** 卡片高度变化后重算聊天区底部留白，并按需滚到底。 */
        void onCardLayoutChanged();
    }

    private final Host host;
    private int revision = -1;
    private boolean expanded = true;

    TodoCard(Host host) {
        this.host = host;
    }

    /** 当前 revision（供宿主在缺省时回填）。 */
    int revision() {
        return revision;
    }

    /** 切换会话时清空状态。 */
    void reset() {
        revision = -1;
        host.container().removeAllViews();
        host.container().setVisibility(View.GONE);
    }

    void render(List<Map<String, Object>> todos, int newRevision) {
        LinearLayout todoBox = host.container();
        if (todos == null || todos.isEmpty()) {
            revision = newRevision;
            todoBox.removeAllViews();
            todoBox.setVisibility(View.GONE);
            host.onCardLayoutChanged();
            return;
        }
        if (newRevision >= 0 && newRevision < revision) return;
        revision = newRevision;

        int total = todos.size(), done = 0, running = 0, cancelled = 0;
        for (Map<String, Object> t : todos) {
            String st = Local.str(t.get("status"), "pending");
            if ("completed".equals(st)) done++;
            else if ("in_progress".equals(st)) running++;
            else if ("cancelled".equals(st)) cancelled++;
        }

        // 全部完成/取消后不再常驻：卡片收起来，把屏幕还给消息
        if (done + cancelled >= total) {
            todoBox.removeAllViews();
            todoBox.setVisibility(View.GONE);
            host.onCardLayoutChanged();
            return;
        }

        todoBox.removeAllViews();
        final Activity act = host.activity();
        int dp = host.dp(1);

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(host.dp(14), host.dp(10), host.dp(14), host.dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(host.colorSurface());
        bg.setCornerRadius(host.dp(16));
        bg.setStroke(dp, host.colorLine());
        card.setBackground(bg);

        TextView head = new TextView(act);
        head.setText("▤ 任务 " + done + "/" + total
                + (running > 0 ? "  · 进行中 " + running : "")
                + (expanded ? "    ⌃" : "    ⌄"));
        head.setTextColor(done == total ? Color.parseColor("#5BD39B") : host.colorText());
        head.setTextSize(13);
        head.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        head.setPadding(0, 0, 0, expanded ? host.dp(6) : 0);
        head.setOnClickListener(v -> {
            expanded = !expanded;
            render(todos, revision);
        });
        card.addView(head);

        if (expanded) {
            int shown = 0;
            for (Map<String, Object> t : todos) {
                if (shown >= 8) {
                    TextView more = new TextView(act);
                    more.setText("… 还有 " + (todos.size() - shown) + " 项");
                    more.setTextColor(host.colorMuted());
                    more.setTextSize(11);
                    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    mlp.topMargin = host.dp(5);
                    card.addView(more, mlp);
                    break;
                }
                String content = Local.str(t.get("content"), "");
                if (content.isEmpty()) continue;
                String st = Local.str(t.get("status"), "pending");
                boolean isDone = "completed".equals(st);
                boolean isCancelled = "cancelled".equals(st);
                boolean isRunning = "in_progress".equals(st);
                String mark = isDone ? "✓ " : isCancelled ? "✕ " : isRunning ? "◐ " : "○ ";

                TextView row = new TextView(act);
                row.setText(mark + content);
                row.setTextSize(12);
                row.setTextColor(isRunning ? host.colorAccent()
                        : (isDone || isCancelled ? host.colorMuted() : host.colorText()));
                row.setLineSpacing(host.dp(2), 1f);
                if (isDone || isCancelled) {
                    row.setPaintFlags(row.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
                }
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = host.dp(4);
                card.addView(row, rlp);
                shown++;
            }
        }

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = host.dp(6);
        todoBox.addView(card, clp);
        todoBox.setVisibility(View.VISIBLE);
        // 卡片贴着输入框：留白统一由宿主按底栏真实高度重算（不要写死固定值）
        todoBox.post(host::onCardLayoutChanged);
    }

    /** 小工具，和 MainActivity 的 str() 行为一致。 */
    private static final class Local {
        static String str(Object o, String def) {
            if (o == null) return def;
            String s = String.valueOf(o);
            return s.isEmpty() ? def : s;
        }
    }
}
