/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.EditText;
import android.widget.TextView;

/** 自绘深色弹窗（跟 Mini 主题一致），替代系统白底 AlertDialog。 */
final class Dialogs {

    interface OnPick {
        void picked(int index);
    }

    // 主题调色板：默认深色，浅色由 MainActivity.applyTheme() 覆盖
    static int CARD = TdUi.BG_CONTAINER;
    static int BORDER = TdUi.BORDER;
    static int TEXT = TdUi.TEXT_PRIMARY;
    static int SUBTEXT = TdUi.TEXT_SECONDARY;
    static int MUTED = TdUi.TEXT_SECONDARY;
    static int ACCENT = TdUi.BRAND;
    static int INPUT = TdUi.BG_ELEVATED;
    static int HINT = TdUi.TEXT_PLACEHOLDER;

    static void setTheme(boolean light) {
        TdUi.setTheme(light);
        CARD = TdUi.BG_CONTAINER;
        BORDER = TdUi.BORDER;
        TEXT = TdUi.TEXT_PRIMARY;
        SUBTEXT = TdUi.TEXT_SECONDARY;
        MUTED = TdUi.TEXT_SECONDARY;
        ACCENT = TdUi.BRAND;
        INPUT = TdUi.BG_ELEVATED;
        HINT = TdUi.TEXT_PLACEHOLDER;
    }

    private Dialogs() {}

    static int dp(Activity a, int v) {
        return (int) (v * a.getResources().getDisplayMetrics().density);
    }

    private static GradientDrawable card(Activity a) {
        // TDesign 底部弹层：顶部两角 16，底部贴屏幕不留角
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        float r = dp(a, 20);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        bg.setStroke(dp(a, 1), BORDER);
        return bg;
    }

    /** 给弹层容器加「向下拖动关闭」手势（TDesign Popup 的下拉关闭）。 */
    static void attachDragToDismiss(final Dialog d, final Activity a, final View sheet) {
        sheet.setOnTouchListener(new android.view.View.OnTouchListener() {
            private float startY;
            private boolean dragging;

            @Override
            public boolean onTouch(View v, android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        startY = e.getRawY();
                        dragging = false;
                        return false;            // 不吞点击
                    case android.view.MotionEvent.ACTION_MOVE: {
                        float dy = e.getRawY() - startY;
                        if (dy > 0) {
                            dragging = true;
                            sheet.setTranslationY(dy);
                            return true;
                        }
                        return false;
                    }
                    case android.view.MotionEvent.ACTION_UP:
                    case android.view.MotionEvent.ACTION_CANCEL: {
                        if (!dragging) return false;
                        float dy = sheet.getTranslationY();
                        sheet.animate().translationY(0f).setDuration(120).start();
                        if (dy > dp(a, 80)) d.dismiss();
                        return true;
                    }
                }
                return false;
            }
        });
    }

    /** 入场动画：自底部上移 24dp + 淡入。 */
    static void slideIn(final Activity a, final View sheet) {
        sheet.setTranslationY(dp(a, 24));
        sheet.setAlpha(0f);
        sheet.animate().translationY(0f).alpha(1f).setDuration(180)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }

    /** 底部弹层顶部的拖拽把手（36x4）。 */
    static View handle(Activity a) {
        View h = new View(a);
        GradientDrawable d = new GradientDrawable();
        d.setColor(TdUi.TEXT_DISABLED);
        d.setCornerRadius(dp(a, 2));
        h.setBackground(d);
        LinearLayout wrap = new LinearLayout(a);
        wrap.setGravity(Gravity.CENTER_HORIZONTAL);
        wrap.setPadding(0, dp(a, TdUi.SP_S), 0, dp(a, 2));
        wrap.addView(h, new LinearLayout.LayoutParams(dp(a, 36), dp(a, 4)));
        return wrap;
    }

    /** 三个弹窗共用的窗口参数：透明底 + 变暗 + 指定宽度占比。 */
    private static void window(Dialog d, Activity a, float widthRatio, boolean showKeyboard) {
        Window w = d.getWindow();
        if (w == null) return;
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.dimAmount = 0.5f;
        // 底部弹层：满宽贴底（widthRatio 仅用于顶部留白感知，不再缩窄）
        lp.width = WindowManager.LayoutParams.MATCH_PARENT;
        lp.gravity = Gravity.BOTTOM;
        w.setAttributes(lp);
        if (showKeyboard) {
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
    }

    /** 列表选择弹窗（默认不带选中标记）。 */
    static Dialog list(final Activity a, String title, String[] items, final OnPick onPick) {
        return list(a, title, items, -1, onPick);
    }

    /** 列表选择弹窗：成组卡片、每行图标/箭头，当前项用强调色打勾。 */
    static Dialog list(final Activity a, String title, String[] items, int selected,
                       final OnPick onPick) {
        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(card(a));
        box.addView(handle(a));
        box.setPadding(dp(a, 20), dp(a, 12), dp(a, 20), dp(a, 12));

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(TEXT);
        t.setTextSize(TdUi.FONT_L);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setPadding(dp(a, 4), dp(a, 6), dp(a, 4), dp(a, 12));
        box.addView(t);

        final LinearLayout group = new LinearLayout(a);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackground(TdUi.boxStroke(INPUT, 16, BORDER, a));
        group.setPadding(0, dp(a, 4), 0, dp(a, 4));
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            final boolean sel = i == selected;
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(a, 50));
            row.setPadding(dp(a, 14), dp(a, 10), dp(a, 12), dp(a, 10));
            row.setBackground(TdUi.pressed(a, Color.TRANSPARENT, 12));

            TextView label = new TextView(a);
            label.setText(items[i]);
            label.setTextColor(sel ? ACCENT : TEXT);
            label.setTextSize(TdUi.FONT_S);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(label, llp);

            View mark = TdIcon.view(a, sel ? TdIcon.CHECK : TdIcon.CHEVRON_RIGHT, 16,
                    sel ? ACCENT : MUTED);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(a, 16), dp(a, 16));
            mlp.leftMargin = dp(a, 8);
            row.addView(mark, mlp);

            row.setOnClickListener(v -> {
                d.dismiss();
                onPick.picked(idx);
            });
            group.addView(row);
            if (i < items.length - 1) {
                View line = new View(a);
                line.setBackgroundColor(BORDER);
                LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 1));
                divLp.leftMargin = dp(a, 14);
                divLp.rightMargin = dp(a, 14);
                group.addView(line, divLp);
            }
        }

        final ScrollView sv = new ScrollView(a);
        sv.setFillViewport(false);
        sv.setVerticalScrollBarEnabled(true);
        sv.addView(group, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(a, 2);
        box.addView(sv, glp);

        TextView cancel = TdUi.button(a, "取消", "text", TdUi.BTN_MEDIUM, d::dismiss);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(a, 8);
        cancel.setOnClickListener(v -> d.dismiss());
        box.addView(cancel, clp);

        d.setContentView(box);
        window(d, a, 0.86f, false);
        d.setCanceledOnTouchOutside(true);
        d.show();
        attachDragToDismiss(d, a, box);
        slideIn(a, box);
        final int maxH = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.62f);
        sv.post(() -> {
            if (sv.getHeight() > maxH) {
                ViewGroup.LayoutParams lp = sv.getLayoutParams();
                lp.height = maxH;
                sv.setLayoutParams(lp);
            }
        });
        return d;
    }

    /** 文本弹窗（诊断、确认），buttons 与 actions 一一对应。 */
    static Dialog message(final Activity a, String title, String body,
                          String[] buttons, final Runnable[] actions) {
        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(card(a));
        box.addView(handle(a));
        box.setPadding(dp(a, 20), dp(a, 12), dp(a, 20), dp(a, 12));

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(TEXT);
        t.setTextSize(TdUi.FONT_L);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setPadding(dp(a, 4), dp(a, 6), dp(a, 4), dp(a, 12));
        box.addView(t);

        ScrollView sc = new ScrollView(a);
        TextView b = new TextView(a);
        b.setText(body);
        b.setTextColor(SUBTEXT);
        b.setTextSize(TdUi.FONT_XS);
        b.setTypeface(Typeface.MONOSPACE);
        b.setTextIsSelectable(true);
        b.setPadding(dp(a, 14), dp(a, 12), dp(a, 14), dp(a, 12));
        b.setBackground(TdUi.boxStroke(INPUT, 14, BORDER, a));
        sc.setPadding(0, 0, 0, dp(a, 12));
        sc.addView(b);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        box.addView(sc, slp);

        LinearLayout btns = new LinearLayout(a);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        for (int i = 0; i < buttons.length; i++) {
            final int idx = i;
            // 统一按钮样式：第一个为主按钮（实心），其余为文字按钮
            TextView btn = TdUi.button(a, buttons[i], i == 0 ? "primary" : "text", TdUi.BTN_MEDIUM, null);
            btn.setOnClickListener(v -> {
                d.dismiss();
                if (actions != null && idx < actions.length && actions[idx] != null) actions[idx].run();
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.leftMargin = dp(a, TdUi.SP_S);
            btns.addView(btn, blp);
        }
        box.addView(btns);

        d.setContentView(box);
        window(d, a, 0.9f, false);
        d.setCanceledOnTouchOutside(true);
        d.show();
        attachDragToDismiss(d, a, box);
        slideIn(a, box);
        return d;
    }

    /** 单行/多行文本输入弹窗（编辑排队消息等）。 */
    interface OnText { void onText(String text); }

    static Dialog input(final Activity a, String title, String initial, final OnText onOk) {
        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(card(a));
        box.addView(handle(a));
        box.setPadding(dp(a, 20), dp(a, 12), dp(a, 20), dp(a, 12));

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(TEXT);
        t.setTextSize(TdUi.FONT_L);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setPadding(dp(a, 4), dp(a, 6), dp(a, 4), dp(a, 12));
        box.addView(t);

        final EditText in = new EditText(a);
        in.setText(initial == null ? "" : initial);
        in.setTextColor(TEXT);
        in.setHintTextColor(HINT);
        in.setTextSize(TdUi.FONT_S);
        in.setMaxLines(6);
        in.setPadding(dp(a, 14), dp(a, 12), dp(a, 14), dp(a, 12));
        in.setMinHeight(dp(a, 50));
        in.setBackground(TdUi.boxStroke(INPUT, 14, BORDER, a));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = dp(a, 2);
        box.addView(in, ilp);

        LinearLayout btns = new LinearLayout(a);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(a, 10);

        TextView cancel = TdUi.button(a, "取消", "text", TdUi.BTN_MEDIUM, d::dismiss);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = dp(a, TdUi.SP_S);
        btns.addView(cancel, clp);

        TextView ok = TdUi.button(a, "保存", "primary", TdUi.BTN_MEDIUM, () -> {
            d.dismiss();
            if (onOk != null) onOk.onText(in.getText().toString());
        });
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.leftMargin = dp(a, TdUi.SP_S);
        btns.addView(ok, olp);
        box.addView(btns, blp);

        d.setContentView(box);
        window(d, a, 0.9f, true);
        d.setCanceledOnTouchOutside(true);
        d.show();
        attachDragToDismiss(d, a, box);
        slideIn(a, box);
        return d;
    }

    /** 右侧抽屉：全屏透明 Dialog 自己做遮罩，和左栏用同一套开合动效。 */
    static Dialog sheet(final Activity a, View content) {
        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final int slide = (int) (a.getResources().getDisplayMetrics().widthPixels * 0.84f);

        FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(Color.TRANSPARENT);
        View scrim = new View(a);
        scrim.setBackgroundColor(TdUi.alpha(0x000000, 0.55f));
        scrim.setAlpha(0f);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        float r = dp(a, TdUi.RADIUS_XL);
        bg.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
        bg.setStroke(dp(a, 1), BORDER);
        panel.setBackground(bg);
        panel.setPadding(0, 0, 0, dp(a, 8));
        panel.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                slide, ViewGroup.LayoutParams.MATCH_PARENT);
        plp.gravity = Gravity.END;
        root.addView(panel, plp);
        d.setContentView(root);

        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setWindowAnimations(0);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.MATCH_PARENT;
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.dimAmount = 0f;
            w.setAttributes(lp);
        }
        d.setCanceledOnTouchOutside(false);
        scrim.setOnClickListener(v -> d.dismiss());
        panel.setTranslationX(slide);
        d.show();
        scrim.animate().alpha(1f).setDuration(200).start();
        panel.animate().translationX(0f).setDuration(240)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
        return d;
    }
}
