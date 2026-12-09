/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/**
 * 等间距横排（自适应）：子项按内容宽排列，相邻两项空隙完全相等并排满整行。
 *
 * 为什么不用 LinearLayout + weight：weight 分的是「剩余空间」，各项宽度不同时
 * 视觉上会有的近有的远。这里在布局阶段直接算同一个 gap，并且：
 *
 *  1. 先按内容宽量一遍，剩余空间均分当间距 → 宽屏时间距自然变大；
 *  2. 屏幕变窄或字号放大时，间距不缩到 8dp 以下；
 *  3. 8dp 仍放不下，就按「均分可用宽度」重新量，让每项内部文字走自己的省略号，
 *     而不是把最后一项顶出屏幕。所有尺寸都从实测宽度/密度来，换分辨率不会塌。
 */
public final class EvenGapRow extends ViewGroup {

    private static final int MIN_GAP_DP = 8;

    private int measuredGap;

    public EvenGapRow(Context c) {
        super(c);
    }

    public EvenGapRow(Context c, AttributeSet a) {
        super(c, a);
    }

    private int minGapPx() {
        return (int) (MIN_GAP_DP * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int avail = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        int count = getChildCount();

        int totalW = 0;
        int maxH = 0;
        for (int i = 0; i < count; i++) {
            View ch = getChildAt(i);
            if (ch.getVisibility() == GONE) continue;
            measureChild(ch, MeasureSpec.makeMeasureSpec(avail, MeasureSpec.AT_MOST), heightSpec);
            totalW += ch.getMeasuredWidth();
            maxH = Math.max(maxH, ch.getMeasuredHeight());
        }

        int gap = minGapPx();
        if (count > 1) {
            gap = Math.max(minGapPx(), (avail - totalW) / (count - 1));
            if (totalW + minGapPx() * (count - 1) > avail) {
                // 放不下：均分可用宽度重新量，让文字自己省略，绝不把末项挤出屏幕
                gap = minGapPx();
                int per = Math.max(0, (avail - gap * (count - 1)) / count);
                totalW = 0;
                maxH = 0;
                for (int i = 0; i < count; i++) {
                    View ch = getChildAt(i);
                    ch.measure(MeasureSpec.makeMeasureSpec(per, MeasureSpec.AT_MOST), heightSpec);
                    totalW += ch.getMeasuredWidth();
                    maxH = Math.max(maxH, ch.getMeasuredHeight());
                }
            }
        }

        int h = maxH + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(width, resolveSize(h, heightSpec));
        measuredGap = gap;
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int count = getChildCount();
        if (count == 0) return;
        int avail = getWidth() - getPaddingLeft() - getPaddingRight();
        int totalW = 0;
        for (int i = 0; i < count; i++) totalW += getChildAt(i).getMeasuredWidth();
        int gap = count > 1
                ? Math.max(minGapPx(), (avail - totalW) / (count - 1))
                : 0;
        int contentH = getHeight() - getPaddingTop() - getPaddingBottom();
        int x = getPaddingLeft();
        for (int i = 0; i < count; i++) {
            View ch = getChildAt(i);
            int w = ch.getMeasuredWidth();
            int h = ch.getMeasuredHeight();
            int top = getPaddingTop() + Math.max(0, (contentH - h) / 2);
            ch.layout(x, top, x + w, top + h);
            x += w + gap;
        }
    }
}
