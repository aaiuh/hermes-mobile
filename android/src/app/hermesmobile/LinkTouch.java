/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
 */
package app.hermesmobile;

import android.os.Handler;
import android.os.Looper;
import android.text.Layout;
import android.text.Spannable;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.method.MovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.URLSpan;
import android.view.MotionEvent;
import android.widget.TextView;

/**
 * 链接：点击用浏览器打开，长按复制 URL。
 * 代码块（Md 里的 CodeSpan）：点击直接复制。
 *
 * LinkMovementMethod 本身不处理长按，所以在它基础上加一层「按下计时」，
 * 超时就当作长按，阻止后面那次点击。
 */
public final class LinkTouch extends LinkMovementMethod {

    public interface Copy {
        void copy(String text);
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Copy copySink;
    private boolean longFired;

    /** 每次渲染给一个新的实例：sink 不可变，不会把 Activity 挂在静态字段上。 */
    public static MovementMethod get(Copy sink) {
        return new LinkTouch(sink);
    }

    private LinkTouch(Copy sink) {
        this.copySink = sink;
    }

    @Override
    public boolean onTouchEvent(TextView widget, Spannable buffer, MotionEvent event) {
        final int action = event.getActionMasked();
        final int x = (int) event.getX();
        final int y = (int) event.getY();

        if (action == MotionEvent.ACTION_DOWN) {
            final ClickableSpan span = findSpan(widget, buffer, x, y);
            longFired = false;
            if (span != null) {
                final String text = span instanceof URLSpan
                        ? ((URLSpan) span).getURL()
                        : buffer.subSequence(buffer.getSpanStart(span),
                        buffer.getSpanEnd(span)).toString();
                handler.postDelayed(() -> {
                    longFired = true;
                    if (copySink != null) copySink.copy(text);
                }, 420);
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            handler.removeCallbacksAndMessages(null);
            if (longFired) {
                // 长按已经复制过，别再把这次抬手当成点击（避免又开一次浏览器）
                longFired = false;
                return true;
            }
        }
        return super.onTouchEvent(widget, buffer, event);
    }

    private static ClickableSpan findSpan(TextView widget, Spannable buffer, int x, int y) {
        Layout layout = widget.getLayout();
        if (layout == null) return null;
        int line = layout.getLineForVertical(y - widget.getTotalPaddingTop() + widget.getScrollY());
        int offset = layout.getOffsetForHorizontal(line, x - widget.getTotalPaddingLeft() + widget.getScrollX());
        ClickableSpan[] spans = buffer.getSpans(offset, offset, ClickableSpan.class);
        return spans.length == 0 ? null : spans[0];
    }
}
