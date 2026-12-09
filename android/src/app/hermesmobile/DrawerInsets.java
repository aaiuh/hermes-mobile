/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Activity;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * 让侧栏跟着软键盘收缩。
 *
 * 搜索框一聚焦，键盘就会盖住侧栏下半截（机器人 / 会话 / 定时任务 / 消息平台全滚不到）。
 *
 * 为什么不能直接读 WindowInsets：本应用的窗口**不会**被键盘压缩（实测 app 高度不变），
 * 而 root 开了 fitsSystemWindows 会把 insets 先吃掉，拿到的 IME bottom 恒为 0。
 * 所以这里改用「窗口可见区」与「视图高度」的差值推算键盘占位。
 */
final class DrawerInsets {

    interface Host {
        /** 键盘弹起、可用高度变矮时调用，让宿主把列表滚到底。 */
        void onKeyboardShown();
    }

    /** 低于这个高度的差值不算键盘（导航栏与测量抖动）。 */
    private static final int MIN_KEYBOARD_DP = 80;
    /** 抽屉收到的最矮高度，避免极窄屏被挤没。 */
    private static final int MIN_DRAWER_DP = 240;

    private final Activity a;
    private final View drawer;
    private final Host host;
    private final int dp;

    DrawerInsets(Activity a, View drawer, Host host, int dpUnit) {
        this.a = a;
        this.drawer = drawer;
        this.host = host;
        this.dp = dpUnit;
    }

    /** 挂上监听：键盘出现/收起时自动调整抽屉高度。 */
    void track() {
        View rootView = a.findViewById(android.R.id.content);
        if (rootView == null) return;
        rootView.getViewTreeObserver().addOnGlobalLayoutListener(this::apply);
    }

    private void apply() {
        View decor = a.getWindow().getDecorView();
        Rect visible = new Rect();
        decor.getWindowVisibleDisplayFrame(visible);
        int screenH = decor.getHeight();
        if (screenH <= 0) return;

        int keyboard = Math.max(0, screenH - visible.bottom);
        if (keyboard < dp * MIN_KEYBOARD_DP) keyboard = 0;

        ViewGroup.LayoutParams lp = drawer.getLayoutParams();
        if (!(lp instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) lp;
        int target = keyboard == 0
                ? ViewGroup.LayoutParams.MATCH_PARENT
                : Math.max(dp * MIN_DRAWER_DP, screenH - keyboard);
        if (p.height == target) return;

        p.height = target;
        drawer.setLayoutParams(p);
        if (keyboard > 0) host.onKeyboardShown();
    }
}
