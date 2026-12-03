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
import android.text.method.ScrollingMovementMethod;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 审批卡（「⚠ 需要审批的命令」）：纯视图构建 + 三个按钮的回调。
 *
 * 从 MainActivity 抽出的第四个功能域（1.15）。去重、卡片入队、超时轮询、回包仍留在宿主，
 * 这里只负责「把一张卡画出来并在点按钮时摘掉自己」。
 */
final class ApprovalCard {

    interface Host {
        Activity activity();

        int dp(int v);

        int colorSurface();

        int colorLine();

        int colorText();

        int colorMuted();

        int colorRaised();

        /** 正文区最大高度（长命令不能把卡片撑出屏幕，按钮会被挤没）。 */
        int maxBodyHeightPx();
    }

    interface OnChoice {
        void onChoice(String requestId, String choice, Map<String, Object> params);
    }

    private ApprovalCard() {
    }

    /** 画一张审批卡；点任一选项时先把自己从容器摘掉，再回调。 */
    static View build(final Host host, final String requestId,
                      final Map<String, Object> params, final OnChoice onChoice) {
        final Activity act = host.activity();
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(host.dp(14), host.dp(12), host.dp(14), host.dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(host.colorSurface());
        bg.setCornerRadius(host.dp(16));
        bg.setStroke(host.dp(1), host.colorLine());
        card.setBackground(bg);

        TextView head = new TextView(act);
        String kind = Local.str(params.get("kind"), "command");
        String label = "command".equals(kind) ? "需要审批的命令"
                : ("access".equals(kind) ? "需要访问文件夹" : "需要访问网络");
        head.setText("⚠ " + label);
        head.setTextColor(Color.parseColor("#FFC94D"));
        head.setTextSize(13);
        head.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        card.addView(head);

        String bodyText = "command".equals(kind)
                ? Local.str(params.get("command"), Local.str(params.get("description"), ""))
                : Local.str(params.get("path"), Local.str(params.get("host"), ""));
        if (bodyText.isEmpty()) bodyText = Local.str(params.get("description"), "");

        TextView body = new TextView(act);
        body.setText(bodyText);
        body.setTextColor(host.colorText());
        body.setTextSize(13);
        body.setTypeface(Typeface.MONOSPACE);
        body.setTextIsSelectable(true);
        body.setMaxHeight(host.maxBodyHeightPx());
        body.setVerticalScrollBarEnabled(true);
        body.setMovementMethod(new ScrollingMovementMethod());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = host.dp(6);
        card.addView(body, blp);

        String desc = Local.str(params.get("description"), "");
        if (!desc.isEmpty() && !desc.equals(bodyText)) {
            TextView d = new TextView(act);
            d.setText(desc);
            d.setTextColor(host.colorMuted());
            d.setTextSize(12);
            d.setMaxLines(4);
            d.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = host.dp(4);
            card.addView(d, dlp);
        }

        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        LinearLayout.LayoutParams btnsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnsLp.topMargin = host.dp(10);
        card.addView(btns, btnsLp);

        List<String> choices = new ArrayList<>();
        for (Object o : MainActivity.JsonList.of(params.get("choices"))) choices.add(String.valueOf(o));
        if (choices.isEmpty()) {
            choices.add("once");
            choices.add("deny");
        }
        for (final String choice : choices) {
            TextView b = button(host, choiceLabel(choice), "deny".equals(choice));
            b.setOnClickListener(v -> {
                // 先摘卡再回包：回包失败时补拉会把它重新画出来
                if (card.getParent() instanceof ViewGroup) {
                    ((ViewGroup) card.getParent()).removeView(card);
                }
                onChoice.onChoice(requestId, choice, params);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = host.dp(6);
            btns.addView(b, lp);
        }
        return card;
    }

    /** 选项展示用：去掉内核加的推荐标记，回包仍发原文。 */
    static String choiceLabel(String choice) {
        if ("once".equals(choice)) return "允许一次";
        if ("session".equals(choice)) return "本会话允许";
        if ("always".equals(choice)) return "始终允许";
        if ("deny".equals(choice)) return "拒绝";
        return choice;
    }

    /** 卡片上的胶囊按钮（问题卡也复用）。 */
    static TextView button(Host host, String label, boolean danger) {
        TextView b = new TextView(host.activity());
        b.setText(label);
        b.setTextSize(13);
        b.setTextColor(danger ? Color.parseColor("#FF8B8B") : host.colorText());
        b.setPadding(host.dp(12), host.dp(8), host.dp(12), host.dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(host.colorRaised());
        bg.setCornerRadius(host.dp(12));
        b.setBackground(bg);
        return b;
    }

    private static final class Local {
        static String str(Object o, String def) {
            if (o == null) return def;
            String s = String.valueOf(o);
            return s.isEmpty() ? def : s;
        }
    }
}
