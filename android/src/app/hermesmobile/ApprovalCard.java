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
        card.setPadding(host.dp(16), host.dp(12), host.dp(16), host.dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(host.colorSurface());
        bg.setCornerRadius(host.dp(TdUi.RADIUS_MD));
        bg.setStroke(host.dp(1), host.colorLine());
        card.setBackground(bg);

        String kind = Local.str(params.get("kind"), "command");
        String label = "command".equals(kind) ? "需要审批的命令"
                : ("access".equals(kind) ? "需要访问文件夹" : "需要访问网络");

        // TDesign 卡片标题行：图标 + 标题 + 右侧状态 Tag
        LinearLayout headRow = new LinearLayout(act);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        headRow.addView(TdIcon.view(act, TdIcon.ALERT, 14, TdUi.WARNING));
        TextView head = new TextView(act);
        head.setText(" " + label);
        head.setTextColor(TdUi.WARNING);   // TDesign Orange5
        head.setTextSize(TdUi.FONT_XS);
        head.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        headRow.addView(head, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        headRow.addView(TdUi.tag(act, "待处理", TdUi.WARNING));
        card.addView(headRow);

        String bodyText = "command".equals(kind)
                ? Local.str(params.get("command"), Local.str(params.get("description"), ""))
                : Local.str(params.get("path"), Local.str(params.get("host"), ""));
        if (bodyText.isEmpty()) bodyText = Local.str(params.get("description"), "");

        TextView body = new TextView(act);
        body.setText(bodyText);
        body.setTextColor(host.colorText());
        body.setTextSize(TdUi.FONT_XS);
        body.setTypeface(Typeface.MONOSPACE);
        body.setTextIsSelectable(true);
        // 代码块样式（TDesign）：深一档底色 + 8 圆角 + 内边距，超长自动换行，纵向限高可滚
        body.setBackground(TdUi.box(TdUi.BG_CODE, TdUi.RADIUS_SM, act));
        body.setPadding(host.dp(8), host.dp(8), host.dp(8), host.dp(8));
        body.setHorizontallyScrolling(false);
        body.setMaxHeight(host.maxBodyHeightPx());
        body.setVerticalScrollBarEnabled(true);
        body.setMovementMethod(new ScrollingMovementMethod());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = host.dp(8);
        card.addView(body, blp);

        String desc = Local.str(params.get("description"), "");
        if (!desc.isEmpty() && !desc.equals(bodyText)) {
            TextView d = new TextView(act);
            d.setText(desc);
            d.setTextColor(host.colorMuted());
            d.setTextSize(TdUi.FONT_XS);
            d.setMaxLines(4);
            d.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = host.dp(4);
            card.addView(d, dlp);
        }

        card.addView(TdUi.divider(act, 0));   // 内容与操作区分隔

        List<String> choices = new ArrayList<>();
        for (Object o : MainActivity.JsonList.of(params.get("choices"))) choices.add(String.valueOf(o));
        if (choices.isEmpty()) {
            choices.add("once");
            choices.add("deny");
        }

        // 全部选项排成一行的小号按钮（36dp 高、12sp、左右 12dp）：
        // 四个中文标签在 360dp 里放得下，既完整也不用两行。
        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        LinearLayout.LayoutParams btnsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnsLp.topMargin = host.dp(8);
        card.addView(btns, btnsLp);

        List<String> ordered = new ArrayList<>();
        for (String c : choices) if ("deny".equals(c)) ordered.add(c);      // 危险项靠左
        for (String c : choices) if (!"deny".equals(c)) ordered.add(c);
        for (final String choice : ordered) {
            boolean primary = "once".equals(choice);
            TextView b = smallButton(host, choiceLabel(choice), primary, "deny".equals(choice));
            b.setOnClickListener(v -> {
                if (card.getParent() instanceof ViewGroup) {
                    ((ViewGroup) card.getParent()).removeView(card);
                }
                onChoice.onChoice(requestId, choice, params);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = host.dp(8);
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

    /** 卡内小号按钮：36dp 高、12sp、左右 12dp，四个并排放得下。 */
    static TextView smallButton(Host host, String label, boolean primary, boolean danger) {
        TextView b = new TextView(host.activity());
        b.setText(label);
        b.setTextSize(TdUi.FONT_XS);
        b.setSingleLine(true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(host.dp(12), 0, host.dp(12), 0);
        b.setMinHeight(host.dp(36));
        GradientDrawable bg = new GradientDrawable();
        if (primary) {
            bg.setColor(TdUi.BRAND);
            b.setTextColor(TdUi.TEXT_ON_BRAND);
        } else {
            bg.setColor(Color.TRANSPARENT);
            bg.setStroke(host.dp(1), danger ? TdUi.ERROR : TdUi.BORDER);
            b.setTextColor(danger ? TdUi.ERROR : TdUi.BRAND_HOVER);
        }
        bg.setCornerRadius(host.dp(TdUi.RADIUS_SM));
        b.setBackground(bg);
        return b;
    }

    /** 次要操作：纯文字按钮（无底色、44dp 热区），规范里用于同一操作区的低优先动作。 */
    static TextView textAction(Host host, String label) {
        TextView b = new TextView(host.activity());
        b.setText(label);
        b.setTextColor(TdUi.BRAND_HOVER);
        b.setTextSize(TdUi.FONT_S);
        b.setSingleLine(true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(host.dp(12), 0, host.dp(12), 0);
        b.setMinHeight(host.dp(TdUi.TOUCH_MIN));
        return b;
    }

    /** 卡片按钮：统一走 TdUi.button（44 高、8 圆角、两档视觉），危险操作用 error 描边。 */
    static TextView button(Host host, String label, boolean danger) {
        TextView b = TdUi.button(host.activity(), label,
                danger ? "outline" : "secondary", TdUi.BTN_MEDIUM, null);
        if (danger) b.setTextColor(TdUi.ERROR);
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
