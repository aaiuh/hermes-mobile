/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 聊天区的视图骨架：滚动容器 + 空状态 + 底部停靠区。
 *
 * 从 MainActivity.buildUi()（174 行）里拆出来的一块。这个类只负责「把视图搭出来」，
 * 不持有业务状态、不碰网络；需要宿主配合的地方通过 [Host] 回调。
 */
final class ChatArea {

    /** 搭视图时需要宿主参与的几个决定。 */
    interface Host {
        /** 当前是否贴着底部（只由用户自己的滚动改变）。 */
        boolean isFollowing();

        /** 用户滚动后回报新的贴底状态。 */
        void setFollowing(boolean following);

        /** 底部停靠区高度变化后，重算聊天区留白。 */
        void applyBottomPadding();

        /** 滚到底。 */
        void scrollToBottomInstant();
    }

    private final Activity a;
    private final Host host;

    final FrameLayout layer;
    final ScrollView scroll;
    final LinearLayout box;
    final LinearLayout emptyState;
    final LinearLayout bottom;

    private int lastBottomH;

    ChatArea(Activity a, Host host, int bottomPaddingDp) {
        this.a = a;
        this.host = host;

        layer = new FrameLayout(a);

        scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);

        box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(76), dp(16), dp(bottomPaddingDp));

        scroll.addView(box, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 用户手指滚动才改变「是否跟随底部」的意图
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> host.setFollowing(host.isFollowing()));
        }
        // 内容变化都可能把最后一条挤到输入栏下面：贴底时每次布局结束再压一次到底
        box.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            if (!host.isFollowing()) return;
            scroll.post(() -> {
                if (host.isFollowing()) host.scrollToBottomInstant();
            });
        });
        layer.addView(scroll, match());

        emptyState = buildEmptyState();
        FrameLayout.LayoutParams emptyLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        emptyLp.gravity = Gravity.CENTER;
        emptyLp.bottomMargin = dp(60);
        layer.addView(emptyState, emptyLp);

        bottom = new LinearLayout(a);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(8), 0, dp(8), dp(8));
        bottom.setBackgroundColor(TdUi.BG_PAGE);   // 不透明：避免消息文字透出
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM;
        layer.addView(bottom, blp);
    }

    /** TDesign 空状态：大图标 + 主说明 + 次说明 + 主按钮。 */
    private LinearLayout buildEmptyState() {
        LinearLayout empty = new LinearLayout(a);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER_HORIZONTAL);

        empty.addView(TdIcon.view(a, TdIcon.MODEL, 40, TdUi.alpha(TdUi.BRAND, 0.7f)),
                new LinearLayout.LayoutParams(dp(40), dp(40)));

        TextView title = TdUi.text(a, "需要我做什么？", TdUi.FONT_M, TdUi.TEXT_PRIMARY);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = dp(TdUi.SP_M);
        empty.addView(title, tl);

        TextView sub = TdUi.text(a, "直接说需求，或新建一个会话", TdUi.FONT_XS, TdUi.TEXT_SECONDARY);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = dp(TdUi.SP_XS);
        empty.addView(sub, sl);
        return empty;
    }

    /** 空状态底部按钮由宿主补上（它需要业务回调）。 */
    void attachEmptyAction(View action) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(TdUi.SP_L);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        emptyState.addView(action, lp);
    }

    /**
     * 底部停靠区变高时把聊天区留白同步抬高，否则内容会被卡片挡住。
     *
     * 用 host.isFollowing() 而不是重新判「是否贴底」：卡片一次变高可能超过容差，
     * 会把「用户没动」误判成「用户上翻了」从而停止跟随，最后一条被压住半截。
     */
    void watchBottomHeight() {
        bottom.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int h = v.getHeight();
            if (h == lastBottomH) return;
            boolean wasFollowing = host.isFollowing();
            lastBottomH = h;
            host.applyBottomPadding();
            if (wasFollowing) {
                host.scrollToBottomInstant();
                scroll.post(() -> {
                    if (host.isFollowing()) host.scrollToBottomInstant();
                });
            }
        });
    }

    /**
     * 底部停靠区变高时同步抬高聊天区留白，否则内容会被卡片挡住。
     *
     * 只由 [Host.isFollowing]（用户自己的滚动意图）决定是否跟随：
     * 卡片一次变高可能超过容差，重新判「是否贴底」会把「用户没动」误判成「用户上翻了」，
     * 于是停止跟随、最后一条被压住半截。
     *
     * @param beforeApply 每次高度变化时先执行的回调（例如卡片高度钳制）
     */
    void watchBottomHeight(Runnable beforeApply) {
        bottom.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (beforeApply != null) beforeApply.run();
            int h = v.getHeight();
            if (h == lastBottomH) return;
            boolean wasFollowing = host.isFollowing();
            lastBottomH = h;
            host.applyBottomPadding();
            if (wasFollowing) {
                host.scrollToBottomInstant();
                // 新 padding 可能这一帧还没参与布局，再补一次
                scroll.post(() -> {
                    if (host.isFollowing()) host.scrollToBottomInstant();
                });
            }
        });
    }

    /** 底部停靠区里依次挂上：卡片区 / 输入区 / 统计栏。 */
    void attachBottomParts(View cardsView, View composerView, View statsView) {
        bottom.addView(cardsView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bottom.addView(composerView);
        bottom.addView(statsView);
    }

    void showEmpty(boolean show) {
        emptyState.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private int dp(int v) {
        return TdUi.dp(a, v);
    }
}
