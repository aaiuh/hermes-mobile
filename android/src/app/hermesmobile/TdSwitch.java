/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** TDesign 胶囊开关：44×26dp 轨道 + 22dp 滑块，点击整行也可切换。 */
final class TdSwitch extends View {

    interface OnChanged {
        void changed(boolean checked);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean checked;
    private boolean down;
    private OnChanged listener;
    private final int trackOn;
    private final int trackOff;
    private final int thumbColor;

    TdSwitch(Context c) {
        super(c);
        trackOn = TdUi.BRAND;
        trackOff = TdUi.alpha(TdUi.TEXT_PLACEHOLDER, 0.45f);
        thumbColor = 0xFFFFFFFF;
        setClickable(true);
        setFocusable(true);
        setContentDescription("开关");
    }

    void setChecked(boolean value) {
        if (checked == value) return;
        checked = value;
        invalidate();
    }

    boolean isChecked() {
        return checked;
    }

    void toggle() {
        checked = !checked;
        invalidate();
        if (listener != null) listener.changed(checked);
    }

    void setOnChangedListener(OnChanged l) {
        listener = l;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                down = true;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                down = false;
                invalidate();
                if (isEnabled()) {
                    performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                down = false;
                invalidate();
                return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        toggle();
        return true;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = TdUi.dp(getContext(), 46);
        int h = TdUi.dp(getContext(), 44);
        setMeasuredDimension(resolveSize(w, wSpec), resolveSize(h, hSpec));
    }

    @Override
    protected void onDraw(Canvas c) {
        float trackW = TdUi.dp(getContext(), 46);
        float trackH = TdUi.dp(getContext(), 26);
        float left = (getWidth() - trackW) / 2f;
        float top = (getHeight() - trackH) / 2f;
        float radius = trackH / 2f;
        paint.setColor(checked ? trackOn : trackOff);
        if (down) paint.setAlpha(220); else paint.setAlpha(255);
        c.drawRoundRect(left, top, left + trackW, top + trackH, radius, radius, paint);
        paint.setAlpha(255);
        paint.setColor(thumbColor);
        float thumbR = TdUi.dp(getContext(), 11);
        float cx = checked ? left + trackW - radius : left + radius;
        c.drawCircle(cx, getHeight() / 2f, thumbR, paint);
    }
}
