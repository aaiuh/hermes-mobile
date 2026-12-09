/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import app.hermesmobile.core.HermesClient;
import app.hermesmobile.core.Json;

/** 提问卡：单选/多选/自由回答，独立于命令审批。 */
final class ClarifyController {

    private final CardHost.ThemeHost theme;
    private final CardHost.ClientHost session;
    private final CardHost.ChatStateHost state;
    private final CardHost.UiActions actions;
    private final ApprovalCard.Host cardHost;
    private final LinearLayout approvalBox;
    private final Runnable refresh;
    private final java.util.LinkedHashMap<String, View> cards = new java.util.LinkedHashMap<>();

    ClarifyController(CardHost.ThemeHost theme, CardHost.ClientHost session,
                      CardHost.ChatStateHost state, CardHost.UiActions actions,
                      ApprovalCard.Host cardHost, LinearLayout approvalBox, Runnable refresh) {
        this.theme = theme;
        this.session = session;
        this.state = state;
        this.actions = actions;
        this.cardHost = cardHost;
        this.approvalBox = approvalBox;
        this.refresh = refresh;
    }

    void clear() { cards.clear(); }
    boolean has() { return !cards.isEmpty(); }
    void remove(String pid) {
        View card = cards.remove(pid);
        if (card != null) approvalBox.removeView(card);
    }

    private static String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> listOf(Object raw) {
        return raw instanceof List ? (List<Object>) raw : new ArrayList<>();
    }

    /** 选项展示用：去掉内核加的推荐标记，回包仍发原文。 */
    private static String cleanChoice(String c) {
        return c.replace("（推荐）", "").replace("(Recommended)", "").trim();
    }

    /** 提问卡选项行：左图标（单选空心圆 / 多选方框）+ 文本，整行可点，最小 44dp。 */
    private TextView optionRow(String text, boolean multi) {
        TextView row = new TextView(theme.context());
        row.setText((multi ? "    " : "    ") + text);   // 左侧留出图标位
        row.setTextColor(theme.colorText());
        row.setTextSize(TdUi.FONT_S);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinHeight(theme.dp(TdUi.TOUCH_MIN));
        row.setPadding(theme.dp(12), theme.dp(8), theme.dp(12), theme.dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.colorRaised());
        bg.setCornerRadius(theme.dp(TdUi.RADIUS_SM));
        row.setBackground(bg);
        row.setCompoundDrawablePadding(theme.dp(8));
        row.setCompoundDrawablesWithIntrinsicBounds(
                iconDrawable(multi ? TdIcon.SQUARE : TdIcon.CIRCLE, 16, theme.colorMuted()), null, null, null);
        return row;
    }

    /** 「其他答案…」行：和选项同样的形状，但带铅笔图标，提示可以自由输入。 */
    private TextView otherAnswerRow() {
        TextView row = new TextView(theme.context());
        row.setText("点这里写自己的回答");
        row.setTextColor(theme.colorAccent());
        row.setTextSize(TdUi.FONT_S);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinHeight(theme.dp(TdUi.TOUCH_MIN));
        row.setPadding(theme.dp(12), theme.dp(8), theme.dp(12), theme.dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x00000000);
        bg.setStroke(theme.dp(1), theme.colorLine());
        bg.setCornerRadius(theme.dp(TdUi.RADIUS_SM));
        row.setBackground(bg);
        row.setCompoundDrawablePadding(theme.dp(8));
        row.setCompoundDrawablesWithIntrinsicBounds(iconDrawable(TdIcon.EDIT, 16, theme.colorAccent()), null, null, null);
        return row;
    }

    private void styleOptionRow(TextView row, String text, boolean on, boolean multi) {
        row.setTextColor(on ? theme.colorAccent() : theme.colorText());
        row.setCompoundDrawablesWithIntrinsicBounds(
                iconDrawable(multi ? (on ? TdIcon.SQUARE_CHECK : TdIcon.SQUARE) : TdIcon.CIRCLE,
                        16, on ? theme.colorAccent() : theme.colorMuted()), null, null, null);
    }

    /** 把 TdIcon 画成 drawable（用于 TextView 左侧图标位）。 */
    private android.graphics.drawable.Drawable iconDrawable(String name, int sizeDp, int color) {
        return TdIcon.drawable(theme.context(), name, sizeDp, color);
    }



    /** 问题卡（clarify 事件通道）：单选点一下即答；多选勾完点「提交」；随时可「跳过」。 */
    void add(final Map<String, Object> pr) {
        final String pid = str(pr.get("prompt_id"), "");
        if (pid.isEmpty() || cards.containsKey(pid)) return;
        final Object generation = pr.get("execution_generation");
        final String question = str(pr.get("question"), "");
        final boolean multi = "true".equalsIgnoreCase(str(pr.get("multi_select"), "false"));
        final List<String> choices = new ArrayList<>();
        for (Object o : listOf(pr.get("choices"))) choices.add(String.valueOf(o));

        LinearLayout card = new LinearLayout(theme.context());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.colorSurface());
        bg.setCornerRadius(theme.dp(16));
        bg.setStroke(theme.dp(1), theme.colorLine());
        card.setBackground(bg);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = theme.dp(8);

        LinearLayout headRow = new LinearLayout(theme.context());
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        View qIcon = TdIcon.view(theme.context(), TdIcon.QUESTION, 14, theme.colorAccent());
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(theme.dp(14), theme.dp(14));
        qlp.rightMargin = theme.dp(TdUi.SP_XS);
        headRow.addView(qIcon, qlp);
        TextView head = new TextView(theme.context());
        head.setText("想确认一下");
        head.setTextColor(theme.colorText());
        head.setTextSize(TdUi.FONT_S);
        headRow.addView(head, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView tag = new TextView(theme.context());
        tag.setText(multi ? "多选" : "单选");
        tag.setTextColor(theme.colorAccent());
        tag.setTextSize(TdUi.FONT_XS);
        tag.setPadding(theme.dp(8), theme.dp(2), theme.dp(8), theme.dp(2));
        GradientDrawable tagBg = new GradientDrawable();
        tagBg.setColor(TdUi.alpha(theme.colorAccent(), 0.12f));
        tagBg.setCornerRadius(theme.dp(TdUi.RADIUS_SM));
        tag.setBackground(tagBg);
        headRow.addView(tag);
        card.addView(headRow);

        TextView body = new TextView(theme.context());
        body.setText(question);
        body.setTextColor(theme.colorText());
        body.setTextSize(TdUi.FONT_S);
        body.setLineSpacing(theme.dp(3), 1f);
        body.setTextIsSelectable(true);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = theme.dp(8);
        card.addView(body, blp);

        LinearLayout opts = new LinearLayout(theme.context());
        opts.setOrientation(LinearLayout.VERTICAL);
        ScrollView optsScroll = new ScrollView(theme.context());
        optsScroll.setVerticalScrollBarEnabled(false);
        optsScroll.addView(opts);
        int optMax = Math.min(theme.dp(240), Math.max(theme.dp(88), (int) (theme.context().getResources().getDisplayMetrics().heightPixels * 0.28f)));
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.min(optMax, ViewGroup.LayoutParams.WRAP_CONTENT));
        olp.topMargin = theme.dp(8);
        card.addView(optsScroll, olp);

        if (multi) {
            final java.util.LinkedHashSet<String> picked = new java.util.LinkedHashSet<>();
            final java.util.LinkedHashMap<String, TextView> rows = new java.util.LinkedHashMap<>();
            for (final String choice : choices) {
                final String label = cleanChoice(choice);
                final TextView row = optionRow(label, false);
                row.setOnClickListener(v -> {
                    if (!picked.remove(choice)) picked.add(choice);
                    boolean on = picked.contains(choice);
                    styleOptionRow(row, label, on, true);
                });
                rows.put(choice, row);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = theme.dp(8);
                opts.addView(row, rlp);
            }
            LinearLayout btns = new LinearLayout(theme.context());
            btns.setOrientation(LinearLayout.HORIZONTAL);
            btns.setGravity(Gravity.END);
            LinearLayout.LayoutParams btnsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            btnsLp.topMargin = theme.dp(12);
            card.addView(btns, btnsLp);

            final String[] custom = {""};
            TextView other = otherAnswerRow();
            other.setOnClickListener(v -> Dialogs.input(theme.activity(), "补充你的想法", custom[0], text -> {
                custom[0] = text == null ? "" : text.trim();
                other.setText("补充：" + (custom[0].isEmpty() ? "点这里写" : custom[0]));
            }));
            LinearLayout.LayoutParams oalp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            oalp2.topMargin = theme.dp(8);
            opts.addView(other, oalp2);

            TextView submit = approvalButton("提交", false);
            submit.setOnClickListener(v -> {
                // 多选回包：JSON 数组字符串（内核 _clean_answer 按 list 解析）；自由回答一并带上
                java.util.List<String> all = new ArrayList<>(picked);
                if (!custom[0].isEmpty()) all.add(custom[0]);
                respond(pid, generation, Json.str(all));
            });
            btns.addView(submit);

            TextView skip = approvalButton("跳过", true);
            skip.setOnClickListener(v -> respond(pid, generation, ""));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.leftMargin = theme.dp(8);
            btns.addView(skip, slp);
        } else {
            for (final String choice : choices) {
                TextView row = optionRow(cleanChoice(choice), false);
                row.setOnClickListener(v -> respond(pid, generation, choice));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = theme.dp(8);
                opts.addView(row, rlp);
            }
            // 给定答案之外，允许自己写（自由回答）
            TextView other = otherAnswerRow();
            other.setOnClickListener(v -> Dialogs.input(theme.activity(), "你的回答", "", text -> {
                String val = text == null ? "" : text.trim();
                if (!val.isEmpty()) respond(pid, generation, val);
            }));
            LinearLayout.LayoutParams oalp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            oalp.topMargin = theme.dp(8);
            opts.addView(other, oalp);

            LinearLayout btns = new LinearLayout(theme.context());
            btns.setOrientation(LinearLayout.HORIZONTAL);
            btns.setGravity(Gravity.END);
            LinearLayout.LayoutParams btnsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            btnsLp.topMargin = theme.dp(12);
            card.addView(btns, btnsLp);
            TextView skip = approvalButton("跳过", true);
            skip.setOnClickListener(v -> respond(pid, generation, ""));
            btns.addView(skip);
        }

        cards.put(pid, card);
        approvalBox.addView(card, clp);
    }


    /** 回一张问题卡：先摘卡再发（发失败由补拉把它找回来）。 */
    void respond(final String pid, final Object generation, final String answer) {
        final String sid = session.currentSid();
        final String prof = session.profile();
        View card = cards.remove(pid);
        if (card != null && approvalBox != null) approvalBox.removeView(card);
        actions.setStatus("提交回答…");
        actions.bg(() -> {
            try {
                session.client().respondClarifyRpc(sid, generation, pid, answer, prof);
                theme.ui().post(() -> actions.setStatus(state.wsReady() ? "已连接" : state.lastStatus()));
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "" : e.getMessage();
                HermesClient.log("clarify.respond 失败: " + msg);
                theme.ui().post(() -> {
                    actions.toastLong("回答失败：" + msg);
                    refresh.run();
                });
            }
        });
    }


    private TextView approvalButton(String label, boolean danger) {
        return ApprovalCard.button(cardHost, label, danger);
    }



}
