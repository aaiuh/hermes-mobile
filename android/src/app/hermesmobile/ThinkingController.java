/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.graphics.drawable.GradientDrawable;
import android.text.method.ScrollingMovementMethod;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 实时/历史思考卡，含 500ms 秒表与折叠交互；不参与其他卡片。 */
final class ThinkingController {

    private final CardHost.ThemeHost theme;
    private final CardHost.PanelHost panel;
    private final LinearLayout thinkBox;
    private final app.hermesmobile.core.DeltaMerger thinkMerger = new app.hermesmobile.core.DeltaMerger();
    private Think think;
    private boolean stopped;
    private final Runnable thinkTick = new Runnable() {
        @Override
        public void run() {
            if (stopped || think == null || !think.live) return;
            paintThinking(think);
            theme.ui().postDelayed(this, 500);
        }
    };

    ThinkingController(CardHost.ThemeHost theme, CardHost.PanelHost panel) {
        this.theme = theme;
        this.panel = panel;
        this.thinkBox = new LinearLayout(theme.context());
        this.thinkBox.setOrientation(LinearLayout.VERTICAL);
        this.thinkBox.setVisibility(View.GONE);
        this.thinkBox.setPadding(0, 0, 0, theme.dp(8));
    }

    LinearLayout buildBox() { return thinkBox; }

    void renderHistory(String text) { buildThinkingCard(text, false); }

    void append(String chunk) { appendThinking(chunk); }
    void finish() { finishThinking(); }
    void clearLive() { clearLiveThinking(); }

    void stop() {
        stopped = true;
        theme.ui().removeCallbacks(thinkTick);
    }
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
        View chevDown;
        View chevUp;
    }


    // ================= 思考过程（可折叠卡片）=================

    /** 建一张思考卡贴进聊天流；live=true 表示还在追加，false 是定稿（历史/已结束）。 */
    Think buildThinkingCard(String initial, boolean live) {
        final Think t = new Think();
        t.text.append(initial == null ? "" : initial);
        t.live = live;
        t.startedAt = System.currentTimeMillis();

        LinearLayout card = new LinearLayout(theme.context());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(theme.dp(TdUi.SP_M), theme.dp(TdUi.SP_S), theme.dp(TdUi.SP_M), theme.dp(TdUi.SP_S));
        card.setBackground(TdUi.boxStroke(TdUi.BG_CONTAINER, TdUi.RADIUS_MD, TdUi.BORDER, theme.context()));

        LinearLayout headRow = new LinearLayout(theme.context());
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);

        headRow.addView(TdIcon.view(theme.context(), TdIcon.CLOCK, 14, TdUi.TEXT_SECONDARY));
        LinearLayout.LayoutParams hIconLp = new LinearLayout.LayoutParams(theme.dp(14), theme.dp(14));
        hIconLp.rightMargin = theme.dp(TdUi.SP_XS);
        headRow.getChildAt(0).setLayoutParams(hIconLp);

        TextView head = new TextView(theme.context());
        head.setText("思考中…");
        head.setTextColor(TdUi.TEXT_SECONDARY);
        head.setTextSize(TdUi.FONT_XS);
        head.setPadding(0, 0, 0, 0);
        headRow.addView(head, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View chevDown = TdIcon.view(theme.context(), TdIcon.CHEVRON_DOWN, 14, TdUi.TEXT_SECONDARY);
        View chevUp = TdIcon.view(theme.context(), TdIcon.CHEVRON_UP, 14, TdUi.TEXT_SECONDARY);
        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(theme.dp(14), theme.dp(14));
        chLp.leftMargin = theme.dp(TdUi.SP_XS);
        headRow.addView(chevDown, chLp);
        LinearLayout.LayoutParams chLp2 = new LinearLayout.LayoutParams(theme.dp(14), theme.dp(14));
        chLp2.leftMargin = theme.dp(TdUi.SP_XS);
        chevUp.setVisibility(View.GONE);
        headRow.addView(chevUp, chLp2);

        headRow.setOnClickListener(v -> {
            t.expanded = !t.expanded;
            paintThinking(t);
        });
        card.addView(headRow);
        t.chevDown = chevDown;
        t.chevUp = chevUp;

        TextView body = new TextView(theme.context());
        body.setTextColor(TdUi.TEXT_SECONDARY);
        body.setTextSize(TdUi.FONT_XS);
        body.setLineSpacing(theme.dp(3), 1.05f);
        body.setTextIsSelectable(true);
        // 停靠在输入栏上方时更矮（别把输入区挤没了），进聊天流后放宽
        body.setMaxHeight(theme.dp(live ? 150 : 240));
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
        blp.topMargin = theme.dp(8);
        card.addView(body, blp);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = theme.dp(8);
        if (live) {
            thinkBox.setVisibility(View.VISIBLE);
            thinkBox.addView(card, clp);
        } else {
            panel.chatBox().addView(card, clp);
        }

        t.card = card;
        t.head = head;
        t.body = body;
        paintThinking(t);
        if (live) {                       // 实时秒表：500ms 一跳，finishThinking 时自然停
            theme.ui().removeCallbacks(thinkTick);
            theme.ui().postDelayed(thinkTick, 500);
        }
        return t;
    }

    /** 刷新标题与（展开时的）正文。 */
    void paintThinking(Think t) {
        if (t == null || t.head == null) return;
        if (t.live) {
            long secs = Math.max(0, (System.currentTimeMillis() - t.startedAt) / 1000);
            t.head.setText("思考中… " + secs + " 秒 · " + t.text.length() + " 字");
        } else if (t.seconds > 0) {
            t.head.setText("思考了 " + t.seconds + " 秒 · " + t.text.length() + " 字");
        } else {
            t.head.setText("思考过程 · " + t.text.length() + " 字");
        }
        if (t.chevDown != null) t.chevDown.setVisibility(t.expanded ? View.GONE : View.VISIBLE);
        if (t.chevUp != null) t.chevUp.setVisibility(t.expanded ? View.VISIBLE : View.GONE);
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
    void appendThinking(String chunk) {
        if (think == null) {
            thinkMerger.reset();
            think = buildThinkingCard("", true);
        }
        // 网关可能发累计快照或重放整段，一律归一化，避免思考内容重复三遍
        String merged = thinkMerger.apply(chunk);
        think.text.setLength(0);
        think.text.append(merged);
        think.frames++;
        long now = System.currentTimeMillis();
        if (think.frames > 1 && now - think.lastRender < 120) return;
        think.lastRender = now;
        paintThinking(think);
    }

    /** 收尾：标题定格成「思考了 N 秒」，并把卡片从输入栏上方收进聊天流（回复气泡之上）。 */
    void finishThinking() {
        if (think == null) return;
        think.live = false;
        think.seconds = Math.max(1, (System.currentTimeMillis() - think.startedAt) / 1000);
        theme.ui().removeCallbacks(thinkTick);
        paintThinking(think);
        final Think done = think;
        think = null;
        thinkBox.removeView(done.card);
        if (thinkBox.getChildCount() == 0) thinkBox.setVisibility(View.GONE);
        // 插到正在流式的回复气泡前面，视觉顺序 = 思考 → 回复
        int idx = panel.chatBox().getChildCount();
        for (int i = 0; i < panel.chatBox().getChildCount(); i++) {
            if (panel.chatBox().getChildAt(i) == panel.streamingBubble()) {
                idx = i;
                break;
            }
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = theme.dp(8);
        panel.chatBox().addView(done.card, idx, lp);
    }

    /** 清掉还挂在输入栏上方的实时思考卡（换会话/新建时用）。 */
    void clearLiveThinking() {
        theme.ui().removeCallbacks(thinkTick);
        think = null;
        if (thinkBox != null) {
            thinkBox.removeAllViews();
            thinkBox.setVisibility(View.GONE);
        }
    }



}
