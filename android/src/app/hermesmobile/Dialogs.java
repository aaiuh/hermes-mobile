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
    static int CARD = Color.parseColor("#1B1D22");
    static int BORDER = Color.parseColor("#2A2C33");
    static int TEXT = Color.parseColor("#ECECF1");
    static int SUBTEXT = Color.parseColor("#C9CBD3");
    static int MUTED = Color.parseColor("#8E919C");
    static int ACCENT = Color.parseColor("#8A7CFF");
    static int INPUT = Color.parseColor("#22242A");
    static int HINT = Color.parseColor("#6B6E78");

    static void setTheme(boolean light) {
        if (!light) {
            CARD = Color.parseColor("#1B1D22");
            BORDER = Color.parseColor("#2A2C33");
            TEXT = Color.parseColor("#ECECF1");
            SUBTEXT = Color.parseColor("#C9CBD3");
            MUTED = Color.parseColor("#8E919C");
            ACCENT = Color.parseColor("#8A7CFF");
            INPUT = Color.parseColor("#22242A");
            HINT = Color.parseColor("#6B6E78");
        } else {
            CARD = Color.parseColor("#FFFFFF");
            BORDER = Color.parseColor("#DFE1E8");
            TEXT = Color.parseColor("#16181D");
            SUBTEXT = Color.parseColor("#3A3D45");
            MUTED = Color.parseColor("#6A6E7A");
            ACCENT = Color.parseColor("#6C5CE7");
            INPUT = Color.parseColor("#F0F1F5");
            HINT = Color.parseColor("#9AA0AB");
        }
    }

    private Dialogs() {}

    static int dp(Activity a, int v) {
        return (int) (v * a.getResources().getDisplayMetrics().density);
    }

    private static GradientDrawable card(Activity a) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(dp(a, 18));
        bg.setStroke(dp(a, 1), BORDER);
        return bg;
    }

    /** 三个弹窗共用的窗口参数：透明底 + 变暗 + 指定宽度占比。 */
    private static void window(Dialog d, Activity a, float widthRatio, boolean showKeyboard) {
        Window w = d.getWindow();
        if (w == null) return;
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.dimAmount = 0.6f;
        lp.width = (int) (a.getResources().getDisplayMetrics().widthPixels * widthRatio);
        w.setAttributes(lp);
        if (showKeyboard) {
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
    }

    /** 列表选择弹窗。 */
    static Dialog list(final Activity a, String title, String[] items, final OnPick onPick) {
        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(card(a));
        box.setPadding(dp(a, 6), dp(a, 14), dp(a, 6), dp(a, 6));

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(TEXT);
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setPadding(dp(a, 14), 0, dp(a, 14), dp(a, 8));
        box.addView(t);

        // 选项放滚动区：模型列表动辄几十条，直接铺开会顶出屏幕且没法滑
        final LinearLayout itemsBox = new LinearLayout(a);
        itemsBox.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView row = new TextView(a);
            row.setText(items[i]);
            row.setTextColor(TEXT);
            row.setTextSize(15);
            row.setPadding(dp(a, 14), dp(a, 13), dp(a, 14), dp(a, 13));
            GradientDrawable rb = new GradientDrawable();
            rb.setColor(Color.TRANSPARENT);
            rb.setCornerRadius(dp(a, 12));
            row.setBackground(rb);
            row.setOnClickListener(v -> {
                d.dismiss();
                onPick.picked(idx);
            });
            itemsBox.addView(row);
        }

        final android.widget.ScrollView sv = new android.widget.ScrollView(a);
        sv.setFillViewport(false);
        sv.setVerticalScrollBarEnabled(true);
        sv.addView(itemsBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView cancel = new TextView(a);
        cancel.setText("取消");
        cancel.setTextColor(MUTED);
        cancel.setTextSize(15);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(dp(a, 14), dp(a, 13), dp(a, 14), dp(a, 13));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(a, 4);
        cancel.setOnClickListener(v -> d.dismiss());
        box.addView(cancel, clp);

        d.setContentView(box);
        window(d, a, 0.86f, false);
        d.setCanceledOnTouchOutside(true);
        d.show();
        // 内容超过屏幕高度的一半就锁高，交给滚动
        final int maxH = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.5f);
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
        box.setPadding(dp(a, 16), dp(a, 16), dp(a, 16), dp(a, 10));

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(TEXT);
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        box.addView(t);

        ScrollView sc = new ScrollView(a);
        TextView b = new TextView(a);
        b.setText(body);
        b.setTextColor(SUBTEXT);
        b.setTextSize(12);
        b.setTypeface(Typeface.MONOSPACE);
        b.setTextIsSelectable(true);
        b.setPadding(0, dp(a, 10), 0, dp(a, 10));
        sc.addView(b);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        box.addView(sc, slp);

        LinearLayout btns = new LinearLayout(a);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        for (int i = 0; i < buttons.length; i++) {
            final int idx = i;
            TextView btn = new TextView(a);
            btn.setText(buttons[i]);
            btn.setTextColor(i == 0 ? ACCENT : MUTED);
            btn.setTextSize(14);
            btn.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
            btn.setOnClickListener(v -> {
                d.dismiss();
                if (actions != null && idx < actions.length && actions[idx] != null) actions[idx].run();
            });
            btns.addView(btn);
        }
        box.addView(btns);

        d.setContentView(box);
        window(d, a, 0.9f, false);
        d.setCanceledOnTouchOutside(true);
        d.show();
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
        box.setPadding(dp(a, 16), dp(a, 16), dp(a, 16), dp(a, 10));

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(TEXT);
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        box.addView(t);

        final EditText in = new EditText(a);
        in.setText(initial == null ? "" : initial);
        in.setTextColor(TEXT);
        in.setHintTextColor(HINT);
        in.setTextSize(14);
        in.setMaxLines(6);
        in.setPadding(dp(a, 8), dp(a, 8), dp(a, 8), dp(a, 8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(INPUT);
        bg.setCornerRadius(dp(a, 10));
        in.setBackground(bg);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = dp(a, 10);
        box.addView(in, ilp);

        LinearLayout btns = new LinearLayout(a);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(a, 10);

        TextView cancel = new TextView(a);
        cancel.setText("取消");
        cancel.setTextColor(MUTED);
        cancel.setTextSize(14);
        cancel.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
        cancel.setOnClickListener(v -> d.dismiss());
        btns.addView(cancel);

        TextView ok = new TextView(a);
        ok.setText("保存");
        ok.setTextColor(ACCENT);
        ok.setTextSize(14);
        ok.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
        ok.setOnClickListener(v -> {
            d.dismiss();
            if (onOk != null) onOk.onText(in.getText().toString());
        });
        btns.addView(ok);
        box.addView(btns, blp);

        d.setContentView(box);
        window(d, a, 0.9f, true);
        d.setCanceledOnTouchOutside(true);
        d.show();
        return d;
    }
}
