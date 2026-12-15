/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;

/** 推理强度：七格信号条、档位短标签与强度选择。 */
final class EffortPanel {

    private final MainActivity host;
    private final Runnable refreshModel;

    EffortPanel(MainActivity host, Runnable refreshModel) {
        this.host = host;
        this.refreshModel = refreshModel;
    }

    /** 信号格式的推理强度图标：格数 = 强度，默认强度全暗。 */
    void buildBars() {
        if (host.effortBars == null) return;
        host.effortBars.removeAllViews();
        final int level = effortLevel(host.reasoningEffort);
        final int[] hs = {4, 6, 8, 10, 12, 14, 16};
        // 未指定（默认）时：整排半透明紫，表示「跟随模型」而不是「没有这个功能」
        final boolean auto = level == 0;
        final int onColor = auto ? adjustAlpha(host.ACCENT, 0.35f) : host.ACCENT;
        for (int i = 0; i < hs.length; i++) {
            View bar = new View(host);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(host.dp(2));
            g.setColor((!auto && i < level) || auto ? onColor : host.LINE);
            bar.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(host.dp(3), host.dp(hs[i]));
            lp.rightMargin = host.dp(2);
            lp.gravity = Gravity.BOTTOM;
            host.effortBars.addView(bar, lp);
        }
    }

    private static int adjustAlpha(int color, float factor) {
        int a = Math.round(android.graphics.Color.alpha(color) * factor);
        return android.graphics.Color.argb(a,
                android.graphics.Color.red(color),
                android.graphics.Color.green(color),
                android.graphics.Color.blue(color));
    }

    /** 7 档强度对应 7 条杠：极简 1 … 极限 7；默认返回 0（整排半透明）。 */
    /** 底栏用的短标签：默认 / 极简 / 低 / 中 / 高 / 很高 / 最高 / 极限。 */
    String shortLabel() {
        switch (effortLevel(host.reasoningEffort)) {
            case 1: return "极简";
            case 2: return "低";
            case 3: return "中";
            case 4: return "高";
            case 5: return "很高";
            case 6: return "最高";
            case 7: return "极限";
            default: return "默认";
        }
    }

    /** 切模型/改强度后刷新底栏这一格（不再写模型名，避免溢出）。 */
    void refreshCell() {
        if (host.statModelView != null) host.statModelView.setText(shortLabel());
        buildBottomMeter();
    }

    /** 底栏七格强度条：格数＝当前档位；默认（跟随模型）整排半透明。 */
    void buildBottomMeter() {
        if (host.effortMeter == null) return;
        host.effortMeter.removeAllViews();
        int level = effortLevel(host.reasoningEffort);
        boolean auto = level == 0;
        int on = auto ? adjustAlpha(host.ACCENT, 0.40f) : host.ACCENT;
        int[] hs = {4, 5, 6, 8, 9, 10, 12};      // 7 档，逐档抬高
        for (int i = 0; i < hs.length; i++) {
            View bar = new View(host);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(host.dp(1));
            g.setColor((auto || i < level) ? on : host.LINE);
            bar.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(host.dp(2), host.dp(hs[i]));
            lp.rightMargin = host.dp(1);
            lp.gravity = Gravity.BOTTOM;
            host.effortMeter.addView(bar, lp);
        }
    }

    private static int effortLevel(String e) {
        if (e == null || e.isEmpty()) return 0;
        switch (e) {
            case "minimal": return 1;
            case "low": return 2;
            case "medium": return 3;
            case "high": return 4;
            case "xhigh": return 5;
            case "max": return 6;
            case "ultra": return 7;
            default: return 0;
        }
    }

    void showPicker() {
        // 显示中文，下发时仍是内核认的英文值
        final String[] labels = {"默认", "极简", "低", "中", "高", "很高", "最高", "极限"};
        final String[] values = {"", "minimal", "low", "medium", "high", "xhigh", "max", "ultra"};
        int curEffort = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(host.reasoningEffort == null ? "" : host.reasoningEffort)) curEffort = i;
        }
        Dialogs.list(host, "推理强度", labels, curEffort, which -> {
            host.reasoningEffort = values[which];
            host.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE).edit()
                    .putString("reasoning_effort", host.reasoningEffort).apply();
            refreshModel.run();
            buildBars();
            refreshCell();
            TdToast.show(host, "推理强度：" + labels[which]);
        });
    }


}
