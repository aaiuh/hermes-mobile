/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

/** 顶栏：左开可抽屉 / 中间会话名与连接状态 / 右开设置。 */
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
        // 顶栏是浮在聊天层上的：整个顶栏要吃掉触摸，未命中子按钮时也不穿透到下面的消息
        wrap.setClickable(true);
        wrap.setOnClickListener(v -> {});
        wrap.setOnLongClickListener(v -> true);

        // 用 FrameLayout：中间块相对「整条栏」居中（LinearLayout 里左右宽度不等时会偏）
        FrameLayout bar = new FrameLayout(host);
        bar.setPadding(host.dp(TdUi.SP_M), 0, host.dp(TdUi.SP_M), 0);
        bar.setClickable(true);
        bar.setOnClickListener(v -> {});
        bar.setOnLongClickListener(v -> true);
        wrap.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(56)));   // TDesign 导航栏高度 56dp

        // 左：当前会话标题（点击开侧栏）；中间才是 profile 名
        LinearLayout leftBox = new LinearLayout(host);
        leftBox.setOrientation(LinearLayout.HORIZONTAL);
        leftBox.setGravity(Gravity.CENTER_VERTICAL);
        View leftSidebar = TdIcon.view(host, TdIcon.SIDEBAR_LEFT, 22, TdUi.TEXT_SECONDARY, 1.2f);
        LinearLayout.LayoutParams lslp = new LinearLayout.LayoutParams(host.dp(22), host.dp(22));
        leftBox.addView(leftSidebar, lslp);
        leftBox.setPadding(host.dp(10), host.dp(8), host.dp(10), host.dp(8));
        leftBox.setContentDescription("打开左侧栏");
        leftBox.setOnClickListener(v -> host.openDrawer());
        FrameLayout.LayoutParams leftLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        leftLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        bar.addView(leftBox, leftLp);

        // 中：Profile 名（右对齐）· 固定正中圆点 · 会话名（左对齐）
        LinearLayout center = new LinearLayout(host);
        center.setOrientation(LinearLayout.HORIZONTAL);
        center.setGravity(Gravity.CENTER_VERTICAL);
        center.setClickable(true);
        center.setContentDescription("查看连接详情");
        center.setOnClickListener(this::showConnectionDetails);

        host.nameView = new TextView(host);
        host.nameView.setText(host.profileDisplayName(host.profile));
        host.nameView.setTextColor(TdUi.TEXT_PRIMARY);
        host.nameView.setTextSize(TdUi.FONT_S);
        host.nameView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        host.nameView.setSingleLine(true);
        host.nameView.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        host.nameView.setEllipsize(TextUtils.TruncateAt.END);
        center.addView(host.nameView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        host.statusDot = new View(host);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setColor(TdUi.SUCCESS);
        dotBg.setShape(GradientDrawable.OVAL);
        host.statusDot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(host.dp(5), host.dp(5));
        dotLp.leftMargin = host.dp(6);
        dotLp.rightMargin = host.dp(6);
        dotLp.gravity = Gravity.CENTER_VERTICAL;
        center.addView(host.statusDot, dotLp);

        host.sessionNameView = new TextView(host);
        host.sessionNameView.setText("新会话");
        host.sessionNameView.setTextColor(TdUi.TEXT_PRIMARY);
        host.sessionNameView.setTextSize(TdUi.FONT_S);
        host.sessionNameView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        host.sessionNameView.setSingleLine(true);
        host.sessionNameView.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        host.sessionNameView.setEllipsize(TextUtils.TruncateAt.END);
        center.addView(host.sessionNameView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        host.statusView = new TextView(host);   // 仅存状态文字，不再显示
        host.statusView.setText(host.lastStatus);

        host.profileView = host.nameView;   // 兼容旧引用：顶栏中间现在显示会话名
        host.paintProfileChip();

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL;
        clp.leftMargin = host.dp(56);
        clp.rightMargin = host.dp(56);
        bar.addView(center, clp);

        // 右：右侧栏图标 → 设置抽屉
        FrameLayout menu = TdIcon.button(host, TdIcon.SIDEBAR_RIGHT, 22, TdUi.TEXT_SECONDARY, host::openSettings, 1.2f);
        menu.setBackground(TdUi.pressed(host, Color.TRANSPARENT, TdUi.RADIUS_MD));
        FrameLayout.LayoutParams menuLp = new FrameLayout.LayoutParams(host.dp(44), host.dp(44));
        menuLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        bar.addView(menu, menuLp);

        View hairline = new View(host);
        hairline.setBackgroundColor(host.LINE);
        wrap.addView(hairline, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, host.dp(1)));
        return wrap;
    }


    /** 点状态圆点：下拉连接详情浮窗。 */
    private void showConnectionDetails(View anchor) {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(host.dp(16), host.dp(14), host.dp(16), host.dp(14));
        card.setBackground(TdUi.boxStroke(TdUi.BG_CONTAINER, 16, TdUi.BORDER, host));

        TextView title = new TextView(host);
        title.setText("连接详情");
        title.setTextColor(TdUi.TEXT_PRIMARY);
        title.setTextSize(TdUi.FONT_M);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setPadding(0, 0, 0, host.dp(8));
        card.addView(title);

        String st = host.statusView == null || host.statusView.getText() == null
                ? host.lastStatus : host.statusView.getText().toString();
        if (st == null || st.isEmpty()) st = host.lastStatus;
        String server = host.getSharedPreferences(LoginActivity.PREFS,
                android.content.Context.MODE_PRIVATE).getString(LoginActivity.KEY_URL, "—");
        String sid = host.session.sid == null || host.session.sid.isEmpty()
                ? "未选择" : host.session.sid;
        String model = host.currentModel == null || host.currentModel.isEmpty()
                ? "—" : host.currentModel
                + (host.currentProvider == null || host.currentProvider.isEmpty()
                ? "" : "  ·  " + host.currentProvider);
        boolean wsReady = host.ws != null && host.ws.isReady();

        addDetail(card, "状态", st);
        addDetail(card, "服务器", server);
        addDetail(card, "Profile", host.profile == null || host.profile.isEmpty() ? "default" : host.profile);
        addDetail(card, "会话", sid);
        addDetail(card, "模型", model);
        addDetail(card, "WebSocket", wsReady ? "已就绪" : "未就绪");

        PopupWindow pw = new PopupWindow(host);
        pw.setContentView(card);
        int width = Math.min(host.dp(286),
                host.getResources().getDisplayMetrics().widthPixels - host.dp(32));
        pw.setWidth(width);
        pw.setHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setOutsideTouchable(true);
        pw.setFocusable(true);
        pw.setElevation(host.dp(8));
        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        int y = loc[1] + anchor.getHeight() + host.dp(4);
        pw.showAtLocation(anchor, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, y);
    }

    private void addDetail(LinearLayout card, String key, String value) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, host.dp(5), 0, host.dp(5));
        TextView k = new TextView(host);
        k.setText(key);
        k.setTextColor(TdUi.TEXT_SECONDARY);
        k.setTextSize(TdUi.FONT_XS);
        k.setLayoutParams(new LinearLayout.LayoutParams(host.dp(78), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(k);
        TextView v = new TextView(host);
        v.setText(value);
        v.setTextColor(TdUi.TEXT_PRIMARY);
        v.setTextSize(TdUi.FONT_XS);
        v.setSingleLine(false);
        v.setLongClickable(true);
        v.setTextIsSelectable(true);
        row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row);
    }

}
