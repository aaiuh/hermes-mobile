/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 顶栏：会话标题（开侧栏）/ profile 与连接状态 / 设置入口。 */
final class TopBarView {

    private final MainActivity host;

    TopBarView(MainActivity host) {
        this.host = host;
    }

    View build() {
        // 贴顶、不透明：内容滚到后面不会透出来
        LinearLayout wrap = new LinearLayout(host);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(host.BG);

        // 用 FrameLayout：中间块相对「整条栏」居中（LinearLayout 里左右宽度不等时会偏）
        FrameLayout bar = new FrameLayout(host);
        bar.setPadding(host.dp(TdUi.SP_M), 0, host.dp(TdUi.SP_M), 0);
        wrap.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(56)));   // TDesign 导航栏高度 56dp

        // 左：当前会话标题（点击开侧栏）；中间才是 profile 名
        LinearLayout leftBox = new LinearLayout(host);
        leftBox.setOrientation(LinearLayout.HORIZONTAL);
        leftBox.setGravity(Gravity.CENTER_VERTICAL);
        host.profileView = new TextView(host);
        host.profileView.setText("Hermes");
        host.profileView.setTextColor(TdUi.TEXT_PRIMARY);
        host.profileView.setTextSize(TdUi.FONT_M);
        host.profileView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        host.profileView.setSingleLine(true);
        host.profileView.setMaxWidth(host.dp(150));
        host.profileView.setEllipsize(TextUtils.TruncateAt.END);
        leftBox.addView(host.profileView);
        View leftChev = TdIcon.view(host, TdIcon.CHEVRON_DOWN, 16, TdUi.TEXT_SECONDARY);
        LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(host.dp(16), host.dp(16));
        lclp.leftMargin = host.dp(2);
        leftBox.addView(leftChev, lclp);
        leftBox.setPadding(host.dp(4), host.dp(8), host.dp(4), host.dp(8));
        leftBox.setOnClickListener(v -> host.openDrawer());
        FrameLayout.LayoutParams leftLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        leftLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        bar.addView(leftBox, leftLp);

        // 中：profile 显示名（单击回最新、双击刷新）+ 下面一行连接状态
        LinearLayout center = new LinearLayout(host);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER_HORIZONTAL);

        host.nameView = new TextView(host);
        host.nameView.setText(host.profileDisplayName(host.profile));
        host.nameView.setTextColor(TdUi.TEXT_PRIMARY);
        host.nameView.setTextSize(TdUi.FONT_S);
        host.nameView.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
        host.nameView.setSingleLine(true);
        host.nameView.setGravity(Gravity.CENTER);
        host.nameView.setEllipsize(TextUtils.TruncateAt.END);
        center.addView(host.nameView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout statusRow = new LinearLayout(host);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER);
        host.statusDot = new View(host);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setColor(TdUi.SUCCESS);
        dotBg.setShape(GradientDrawable.OVAL);
        host.statusDot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(host.dp(6), host.dp(6));
        dotLp.rightMargin = host.dp(4);
        statusRow.addView(host.statusDot, dotLp);

        host.statusView = new TextView(host);
        host.statusView.setText(host.lastStatus);
        host.statusView.setTextColor(TdUi.TEXT_SECONDARY);
        host.statusView.setTextSize(TdUi.FONT_XS);
        host.statusView.setSingleLine(true);
        host.statusView.setGravity(Gravity.CENTER);
        host.statusView.setEllipsize(TextUtils.TruncateAt.END);
        statusRow.addView(host.statusView);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = host.dp(1);
        center.addView(statusRow, slp);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL;
        clp.leftMargin = host.dp(96);
        clp.rightMargin = host.dp(96);
        bar.addView(center, clp);

        // 标题区手势：单击回到最新，双击刷新会话
        final android.view.GestureDetector tap = new android.view.GestureDetector(host,
                new android.view.GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onSingleTapConfirmed(android.view.MotionEvent e) {
                        if (host.session.sid == null) return true;
                        host.followBottom = true;
                        host.scrollBottom();
                        return true;
                    }

                    @Override
                    public boolean onDoubleTap(android.view.MotionEvent e) {
                        host.refreshCurrentSession();
                        return true;
                    }
                });
        center.setClickable(true);
        center.setOnTouchListener((v, ev) -> tap.onTouchEvent(ev));

        // 右：三横 → 设置（侧栏不再单独留设置入口）
        FrameLayout menu = TdIcon.button(host, TdIcon.MENU, 20, TdUi.TEXT_PRIMARY, host::openSettings);
        menu.setBackground(TdUi.pressed(host, Color.TRANSPARENT, TdUi.RADIUS_MD));
        FrameLayout.LayoutParams menuLp = new FrameLayout.LayoutParams(host.dp(44), host.dp(44));
        menuLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        bar.addView(menu, menuLp);

        View hairline = new View(host);
        hairline.setBackgroundColor(host.LINE);
        wrap.addView(hairline, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, host.dp(1)));
        return wrap;
    }


}
