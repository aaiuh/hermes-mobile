/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.view.View;
import android.widget.ScrollView;

/**
 * 聊天区的滚动与「贴底跟随」判断（原散在 MainActivity 里的 4 个小方法）。
 *
 * 这些逻辑只跟 ScrollView 有关，不需要 Activity 的生命周期，抽出来后：
 *  - MainActivity 少背一段滚动细节
 *  - 「是否贴底」的容差只有一个来源，不会两处各写一个数
 */
final class ChatScroller {

    /**
     * 判定「已经贴底」的容差（dp）。
     *
     * 不能设太小：底部卡片一次变高可能超过这个值，会把「用户没动」误判成「用户上翻了」，
     * 于是停止跟随，最后一条消息被卡片压住半截。
     */
    private static final int BOTTOM_TOLERANCE_DP = 80;

    private final ScrollView scroll;
    private final int tolerancePx;

    ChatScroller(ScrollView scroll, int toleranceDp) {
        this.scroll = scroll;
        this.tolerancePx = Math.max(1, toleranceDp);
    }

    /** 当前是否已经贴在底部。没有内容时视为贴底。 */
    boolean isAtBottom() {
        if (scroll == null) return true;
        View child = scroll.getChildAt(0);
        if (child == null) return true;
        int distance = child.getBottom() - (scroll.getScrollY() + scroll.getHeight());
        return distance < tolerancePx;
    }

    /** 立刻滚到底（不抢输入焦点）。 */
    void scrollToBottomNoFocus() {
        if (scroll == null) return;
        View child = scroll.getChildAt(0);
        if (child == null) return;
        int y = Math.max(0, child.getBottom() - scroll.getHeight());
        scroll.scrollTo(0, y);
    }

    /** 下一帧滚到底（布局还没跑完时用）。 */
    void scrollBottom() {
        if (scroll == null) return;
        scroll.post(this::scrollToBottomNoFocus);
    }

    /** 用户本来就在底部才跟随新内容；往上翻了就别抢他的阅读位置。 */
    void scrollIfFollowing() {
        if (isAtBottom()) scrollBottom();
    }

    static int tolerance() {
        return BOTTOM_TOLERANCE_DP;
    }
}
