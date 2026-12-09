/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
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
        card.setPadding(host.dp(16), host.dp(8), host.dp(16), host.dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(host.colorSurface());
        bg.setCornerRadius(host.dp(TdUi.RADIUS_MD));
        bg.setStroke(dp, host.colorLine());
        card.setBackground(bg);

        // TDesign 卡片标题行：图标+标题 / 右侧进度 Tag / 展开箭头
        LinearLayout headRow = new LinearLayout(act);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);

        headRow.addView(TdIcon.view(act, TdIcon.LIST, 14, host.colorMuted()));
        TextView head = new TextView(act);
        head.setText(" 任务" + (running > 0 ? " · 进行中 " + running : ""));
        head.setTextColor(done == total ? TdUi.SUCCESS : host.colorText());
        head.setTextSize(TdUi.FONT_XS);
        head.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        headRow.addView(head, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        headRow.addView(TdUi.tag(act, done + "/" + total, done == total ? TdUi.SUCCESS : TdUi.BRAND_HOVER));
        View arrow = TdIcon.view(act, expanded ? TdIcon.CHEVRON_UP : TdIcon.CHEVRON_DOWN,
                14, host.colorMuted());
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(host.dp(14), host.dp(14));
        alp.leftMargin = host.dp(TdUi.SP_S);
        headRow.addView(arrow, alp);

        headRow.setOnClickListener(v -> {
            expanded = !expanded;
            render(todos, revision);
        });
        card.addView(headRow);
        if (expanded) card.addView(TdUi.divider(act, 0));

        if (expanded) {
            // 任务多时可滚动：限高 240dp 的滚动容器，父级 chatScroll 不拦手势
            android.widget.ScrollView sc = new android.widget.ScrollView(act);
            sc.setVerticalScrollBarEnabled(true);
            LinearLayout list = new LinearLayout(act);
            list.setOrientation(LinearLayout.VERTICAL);

            for (Map<String, Object> t : todos) {
                String content = Local.str(t.get("content"), "");
                if (content.isEmpty()) continue;
                String st = Local.str(t.get("status"), "pending");
                boolean isDone = "completed".equals(st);
                boolean isCancelled = "cancelled".equals(st);
                boolean isRunning = "in_progress".equals(st);
                // 状态用线性图标（与全站图标同套），不再用字符
                String iconName = isDone ? TdIcon.CHECK
                        : isCancelled ? TdIcon.CLOSE
                        : isRunning ? TdIcon.CIRCLE_HALF : TdIcon.CIRCLE;
                int iconColor = isRunning ? host.colorAccent()
                        : (isDone || isCancelled ? host.colorMuted() : host.colorMuted());

                LinearLayout itemRow = new LinearLayout(act);
                itemRow.setOrientation(LinearLayout.HORIZONTAL);
                itemRow.setGravity(Gravity.CENTER_VERTICAL);
                itemRow.addView(TdIcon.view(act, iconName, 12, iconColor));
                LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(host.dp(12), host.dp(12));
                icLp.rightMargin = host.dp(8);
                itemRow.getChildAt(0).setLayoutParams(icLp);

                TextView row = new TextView(act);
                row.setText(content);
                row.setTextSize(TdUi.FONT_XS);
                row.setTextColor(isRunning ? host.colorAccent()
                        : (isDone || isCancelled ? host.colorMuted() : host.colorText()));
                row.setLineSpacing(host.dp(2), 1f);
                if (isDone || isCancelled) {
                    row.setPaintFlags(row.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
                }
                itemRow.addView(row, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = host.dp(4);
                list.addView(itemRow, rlp);
            }

            sc.addView(list);
            // 手指在列表上滚动时，禁止外层聊天滚动抢手势（和思考卡同一处理）
            sc.setOnTouchListener((v, e) -> {
                v.getParent().requestDisallowInterceptTouchEvent(true);
                return false;
            });
            // 高度自适应：内容少时按内容高（原来写死 160dp，3 条任务下面会空一大片）；
            // 超过 240dp 才固定下来并交给滚动。
            final int maxH = host.dp(240);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = host.dp(4);
            card.addView(sc, slp);
            // 用布局回调而不是 post：post 只跑一次，且常常在 list 完成测量之前执行，
            // getHeight() 拿到 0 就直接返回，高度就永远停在默认值。
            list.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                int contentH = b - t;
                if (contentH <= 0) return;
                LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) sc.getLayoutParams();
                int want = Math.min(contentH, maxH);
                if (p.height != want) {
                    p.height = want;
                    sc.setLayoutParams(p);
                    host.onCardLayoutChanged();
                }
            });
        }

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = host.dp(8);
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
