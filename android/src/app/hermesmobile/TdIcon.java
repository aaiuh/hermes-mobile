package app.hermesmobile;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

/**
 * TDesign 线性图标层。
 *
 * 全站图标统一从这里取，保证：同一套 2dp 描边、圆头圆角、24 视口、同一色板。
 * 不再用 emoji/杂牌字符（字体不同粗细不一，观感不统一）。
 *
 * 用法：{@code TdIcon.view(this, TdIcon.MENU, 24, TdUi.TEXT_PRIMARY)}
 */
public final class TdIcon {

    // 图标名
    public static final String MENU = "menu";
    public static final String CLOSE = "close";
    public static final String PLUS = "plus";
    public static final String SEND = "send";
    public static final String STOP = "stop";
    public static final String GEAR = "gear";
    public static final String SEARCH = "search";
    public static final String FILTER = "filter";
    public static final String CHAT = "chat";
    public static final String BELL = "bell";
    public static final String SIDEBAR_LEFT = "sidebar_left";
    public static final String SIDEBAR_RIGHT = "sidebar_right";
    public static final String CHEVRON_DOWN = "chevron_down";
    public static final String CHEVRON_UP = "chevron_up";
    public static final String CHEVRON_RIGHT = "chevron_right";
    public static final String CHECK = "check";
    public static final String ALERT = "alert";
    public static final String LIST = "list";
    public static final String CHART = "chart";
    public static final String CLOCK = "clock";
    public static final String MODEL = "model";
    public static final String PIN = "pin";
    public static final String ARCHIVE = "archive";
    public static final String TRASH = "trash";
    public static final String EDIT = "edit";
    public static final String COPY = "copy";
    public static final String REFRESH = "refresh";
    public static final String SIGNAL = "signal";      // 推理强度：三根渐高竖条
    public static final String SQUARE = "square";           // 多选框未选
    public static final String SQUARE_CHECK = "square_check"; // 多选框已选
    public static final String QUESTION = "question";        // 提问卡标题
    public static final String CIRCLE = "circle";
    public static final String CIRCLE_HALF = "circle_half";

    private TdIcon() {
    }

    /** 画成 Drawable（给 TextView 的 compound drawable 用，避免额外包一层 View）。 */
    public static android.graphics.drawable.Drawable drawable(Context c, String name, int sizeDp, int color) {
        int px = dp(c, sizeDp);
        IconView v = new IconView(c, name, color, 2f);
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(px, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(px, android.view.View.MeasureSpec.EXACTLY));
        v.layout(0, 0, px, px);
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(px, px,
                android.graphics.Bitmap.Config.ARGB_8888);
        v.draw(new android.graphics.Canvas(bmp));
        return new android.graphics.drawable.BitmapDrawable(c.getResources(), bmp);
    }

    public static View view(Context c, String name, int sizeDp, int color) {
        return view(c, name, sizeDp, color, 2f);
    }

    /** strokeDp 可单独加粗（视觉重量补偿用，例如发送/停止键）。 */
    public static View view(Context c, String name, int sizeDp, int color, float strokeDp) {
        IconView v = new IconView(c, name, color, strokeDp);
        int px = dp(c, sizeDp);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px, px);
        v.setLayoutParams(lp);
        return v;
    }

    /** 可点击图标按钮：视觉 24dp，触控区 44dp（TDesign 最小触控尺寸）。 */
    public static FrameLayout button(Context c, String name, int sizeDp, int color, Runnable onClick) {
        return button(c, name, sizeDp, color, onClick, 2f);
    }

    public static FrameLayout button(Context c, String name, int sizeDp, int color,
                                     Runnable onClick, float strokeDp) {
        FrameLayout wrap = new FrameLayout(c);
        int touch = dp(c, TdUi.BTN_MEDIUM);
        wrap.setLayoutParams(new FrameLayout.LayoutParams(touch, touch));
        View icon = view(c, name, sizeDp, color, strokeDp);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp));
        ilp.gravity = Gravity.CENTER;
        wrap.addView(icon, ilp);
        if (onClick != null) {
            wrap.setClickable(true);
            wrap.setFocusable(true);
            wrap.setOnClickListener(v -> onClick.run());
        }
        return wrap;
    }

    static int dp(Context c, int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    static float dpf(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics());
    }

    /** 24 视口里画线性图标：stroke 2dp、round cap/join。 */
    private static final class IconView extends View {
        private final String name;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float stroke;

        IconView(Context c, String name, int color, float strokeDp) {
            super(c);
            this.name = name;
            stroke = dpf(c, strokeDp);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float pad = stroke;                 // 描边不出界
            float x0 = pad, y0 = pad, x1 = w - pad, y1 = h - pad;
            float cx = w / 2f, cy = h / 2f;
            float s = Math.min(w, h) - stroke;  // 可用边长

            switch (name) {
                case MENU: {
                    float yA = cy - s * 0.26f, yB = cy, yC = cy + s * 0.26f;
                    c.drawLine(cx - s * 0.34f, yA, cx + s * 0.34f, yA, paint);
                    c.drawLine(cx - s * 0.34f, yB, cx + s * 0.34f, yB, paint);
                    c.drawLine(cx - s * 0.34f, yC, cx + s * 0.34f, yC, paint);
                    break;
                }
                case CLOSE: {
                    float d = s * 0.26f;
                    c.drawLine(cx - d, cy - d, cx + d, cy + d, paint);
                    c.drawLine(cx + d, cy - d, cx - d, cy + d, paint);
                    break;
                }
                case PLUS: {
                    float d = s * 0.34f;
                    c.drawLine(cx - d, cy, cx + d, cy, paint);
                    c.drawLine(cx, cy - d, cx, cy + d, paint);
                    break;
                }
                case SEND: {
                    float d = s * 0.30f;
                    c.drawLine(cx, cy + d, cx, cy - d, paint);
                    Path p = new Path();
                    p.moveTo(cx - d * 0.75f, cy - d + d * 0.45f);
                    p.lineTo(cx, cy - d);
                    p.lineTo(cx + d * 0.75f, cy - d + d * 0.45f);
                    c.drawPath(p, paint);
                    break;
                }
                case STOP: {
                    float d = s * 0.40f;   // 方块实测 ≈ 14dp，占 40dp 圆钮 35%（与箭头 15dp 高视觉相当）
                    paint.setStyle(Paint.Style.FILL);
                    c.drawRect(cx - d, cy - d, cx + d, cy + d, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                }
                case GEAR: {
                    float r = s * 0.22f;
                    c.drawCircle(cx, cy, r, paint);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.PI / 4 * i;
                        float sx = (float) (cx + Math.cos(a) * r * 1.55f);
                        float sy = (float) (cy + Math.sin(a) * r * 1.55f);
                        float ex = (float) (cx + Math.cos(a) * r * 1.95f);
                        float ey = (float) (cy + Math.sin(a) * r * 1.95f);
                        c.drawLine(sx, sy, ex, ey, paint);
                    }
                    break;
                }
                case SEARCH: {
                    float r = s * 0.26f;
                    c.drawCircle(cx - s * 0.06f, cy - s * 0.06f, r, paint);
                    c.drawLine(cx + r * 0.55f, cy + r * 0.55f, x1 - s * 0.06f, y1 - s * 0.06f, paint);
                    break;
                }
                case FILTER: {
                    Path p = new Path();
                    p.moveTo(x0 + s * 0.12f, y0 + s * 0.18f);
                    p.lineTo(x1 - s * 0.12f, y0 + s * 0.18f);
                    p.lineTo(cx + s * 0.10f, cy + s * 0.02f);
                    p.lineTo(cx + s * 0.10f, y1 - s * 0.18f);
                    p.lineTo(cx - s * 0.10f, y1 - s * 0.06f);
                    p.lineTo(cx - s * 0.10f, cy + s * 0.02f);
                    p.close();
                    c.drawPath(p, paint);
                    break;
                }
                case CHAT: {
                    float l = x0 + s * 0.10f, t = y0 + s * 0.14f, r = x1 - s * 0.10f, b = y1 - s * 0.22f;
                    RectF box = new RectF(l, t, r, b);
                    c.drawRoundRect(box, s * 0.16f, s * 0.16f, paint);
                    Path tail = new Path();
                    tail.moveTo(l + s * 0.22f, b);
                    tail.lineTo(l + s * 0.22f, b + s * 0.16f);
                    tail.lineTo(l + s * 0.42f, b);
                    c.drawPath(tail, paint);
                    break;
                }
                case SIDEBAR_LEFT:
                case SIDEBAR_RIGHT: {
                    float l = x0 + s * 0.18f, t = y0 + s * 0.11f, r = x1 - s * 0.18f, b = y1 - s * 0.11f;
                    RectF box = new RectF(l, t, r, b);
                    c.drawRoundRect(box, s * 0.06f, s * 0.06f, paint);
                    float dividerX = SIDEBAR_LEFT.equals(name) ? l + (r - l) * 0.36f : l + (r - l) * 0.64f;
                    c.drawLine(dividerX, t, dividerX, b, paint);
                    break;
                }
                case BELL: {
                    Path bell = new Path();
                    bell.moveTo(cx - s * 0.22f, y1 - s * 0.18f);
                    bell.lineTo(cx - s * 0.22f, cy);
                    bell.quadTo(cx - s * 0.22f, y0 + s * 0.14f, cx, y0 + s * 0.14f);
                    bell.quadTo(cx + s * 0.22f, y0 + s * 0.14f, cx + s * 0.22f, cy);
                    bell.lineTo(cx + s * 0.22f, y1 - s * 0.18f);
                    c.drawPath(bell, paint);
                    c.drawLine(cx - s * 0.30f, y1 - s * 0.18f, cx + s * 0.30f, y1 - s * 0.18f, paint);
                    c.drawLine(cx, y1 - s * 0.18f, cx, y1 - s * 0.08f, paint);
                    break;
                }
                case CHEVRON_DOWN: {
                    float d = s * 0.20f;
                    Path p = new Path();
                    p.moveTo(cx - d, cy - d * 0.5f);
                    p.lineTo(cx, cy + d * 0.5f);
                    p.lineTo(cx + d, cy - d * 0.5f);
                    c.drawPath(p, paint);
                    break;
                }
                case CHEVRON_UP: {
                    float d = s * 0.20f;
                    Path p = new Path();
                    p.moveTo(cx - d, cy + d * 0.5f);
                    p.lineTo(cx, cy - d * 0.5f);
                    p.lineTo(cx + d, cy + d * 0.5f);
                    c.drawPath(p, paint);
                    break;
                }
                case CHEVRON_RIGHT: {
                    float d = s * 0.20f;
                    Path p = new Path();
                    p.moveTo(cx - d * 0.5f, cy - d);
                    p.lineTo(cx + d * 0.5f, cy);
                    p.lineTo(cx - d * 0.5f, cy + d);
                    c.drawPath(p, paint);
                    break;
                }
                case CHECK: {
                    Path p = new Path();
                    p.moveTo(x0 + s * 0.18f, cy);
                    p.lineTo(cx - s * 0.02f, cy + s * 0.18f);
                    p.lineTo(x1 - s * 0.16f, cy - s * 0.20f);
                    c.drawPath(p, paint);
                    break;
                }
                case ALERT: {
                    Path p = new Path();
                    p.moveTo(cx, y0 + s * 0.10f);
                    p.lineTo(x1 - s * 0.06f, y1 - s * 0.12f);
                    p.lineTo(x0 + s * 0.06f, y1 - s * 0.12f);
                    p.close();
                    c.drawPath(p, paint);
                    c.drawLine(cx, cy - s * 0.02f, cx, cy + s * 0.12f, paint);
                    break;
                }
                case LIST: {
                    for (int i = -1; i <= 1; i++) {
                        float y = cy + i * s * 0.24f;
                        c.drawCircle(x0 + s * 0.10f, y, stroke * 0.9f, paint);
                        c.drawLine(x0 + s * 0.26f, y, x1 - s * 0.06f, y, paint);
                    }
                    break;
                }
                case CHART: {
                    c.drawLine(x0 + s * 0.10f, y1 - s * 0.10f, x1 - s * 0.10f, y1 - s * 0.10f, paint);
                    float bw = s * 0.14f;
                    c.drawRect(x0 + s * 0.22f, cy, x0 + s * 0.22f + bw, y1 - s * 0.14f, paint);
                    c.drawRect(cx - bw / 2f, cy - s * 0.20f, cx + bw / 2f, y1 - s * 0.14f, paint);
                    c.drawRect(x1 - s * 0.36f, cy - s * 0.02f, x1 - s * 0.36f + bw, y1 - s * 0.14f, paint);
                    break;
                }
                case CLOCK: {
                    float r = s * 0.34f;
                    c.drawCircle(cx, cy, r, paint);
                    c.drawLine(cx, cy, cx, cy - r * 0.55f, paint);
                    c.drawLine(cx, cy, cx + r * 0.42f, cy + r * 0.18f, paint);
                    break;
                }
                case MODEL: {
                    float d = s * 0.30f;
                    Path p = new Path();
                    p.moveTo(cx, cy - d);
                    p.lineTo(cx + d, cy);
                    p.lineTo(cx, cy + d);
                    p.lineTo(cx - d, cy);
                    p.close();
                    c.drawPath(p, paint);
                    break;
                }
                case PIN: {
                    c.drawCircle(cx, y0 + s * 0.30f, s * 0.16f, paint);
                    c.drawLine(cx, y0 + s * 0.46f, cx, y1 - s * 0.06f, paint);
                    break;
                }
                case ARCHIVE: {
                    c.drawRect(x0 + s * 0.12f, y0 + s * 0.12f, x1 - s * 0.12f, y0 + s * 0.30f, paint);
                    c.drawRect(x0 + s * 0.18f, y0 + s * 0.30f, x1 - s * 0.18f, y1 - s * 0.12f, paint);
                    break;
                }
                case TRASH: {
                    c.drawLine(x0 + s * 0.12f, y0 + s * 0.24f, x1 - s * 0.12f, y0 + s * 0.24f, paint);
                    c.drawLine(cx - s * 0.14f, y0 + s * 0.10f, cx + s * 0.14f, y0 + s * 0.10f, paint);
                    c.drawRect(x0 + s * 0.22f, y0 + s * 0.24f, x1 - s * 0.22f, y1 - s * 0.10f, paint);
                    break;
                }
                case EDIT: {
                    Path p = new Path();
                    p.moveTo(x0 + s * 0.16f, y1 - s * 0.14f);
                    p.lineTo(x1 - s * 0.14f, y0 + s * 0.24f);
                    c.drawPath(p, paint);
                    c.drawLine(x0 + s * 0.16f, y1 - s * 0.14f, x0 + s * 0.40f, y1 - s * 0.14f, paint);
                    break;
                }
                case COPY: {
                    c.drawRect(x0 + s * 0.12f, y0 + s * 0.12f, x1 - s * 0.34f, y1 - s * 0.34f, paint);
                    c.drawRect(x0 + s * 0.34f, y0 + s * 0.34f, x1 - s * 0.12f, y1 - s * 0.12f, paint);
                    break;
                }
                case SQUARE: {
                    float h2 = s * 0.30f;
                    c.drawRect(cx - h2, cy - h2, cx + h2, cy + h2, paint);
                    break;
                }
                case SQUARE_CHECK: {
                    float h3 = s * 0.30f;
                    c.drawRect(cx - h3, cy - h3, cx + h3, cy + h3, paint);
                    c.drawLine(cx - h3 * 0.55f, cy, cx - h3 * 0.10f, cy + h3 * 0.45f, paint);
                    c.drawLine(cx - h3 * 0.10f, cy + h3 * 0.45f, cx + h3 * 0.60f, cy - h3 * 0.45f, paint);
                    break;
                }
                case QUESTION: {
                    float r2 = s * 0.30f;
                    RectF box3 = new RectF(cx - r2, cy - r2, cx + r2, cy + r2);
                    c.drawOval(box3, paint);
                    c.drawLine(cx, cy + r2 * 0.35f, cx, cy + r2 * 0.55f, paint);   // 问号下方的点
                    c.drawLine(cx - r2 * 0.30f, cy - r2 * 0.20f, cx, cy - r2 * 0.55f, paint);
                    c.drawLine(cx, cy - r2 * 0.55f, cx + r2 * 0.30f, cy - r2 * 0.20f, paint);
                    break;
                }
                case SIGNAL: {
                    float bw = s * 0.10f, bg2 = s * 0.14f;
                    float[] hs2 = {s * 0.26f, s * 0.40f, s * 0.54f};
                    float sx0 = cx - (bw * 3 + bg2 * 2) / 2f;
                    for (int i = 0; i < 3; i++) {
                        float bx = sx0 + i * (bw + bg2);
                        c.drawLine(bx + bw / 2f, cy + s * 0.27f,
                                bx + bw / 2f, cy + s * 0.27f - hs2[i], paint);
                    }
                    break;
                }
                case CIRCLE: {
                    c.drawCircle(cx, cy, s * 0.28f, paint);
                    break;
                }
                case CIRCLE_HALF: {
                    float r = s * 0.28f;
                    RectF box2 = new RectF(cx - r, cy - r, cx + r, cy + r);
                    c.drawArc(box2, 90f, 180f, false, paint);   // 半环表示进行中
                    c.drawCircle(cx, cy, r, paint);
                    break;
                }
                case REFRESH: {
                    float r = s * 0.32f;
                    RectF box = new RectF(cx - r, cy - r, cx + r, cy + r);
                    c.drawArc(box, -50f, 280f, false, paint);
                    float ax = cx + r * 0.66f, ay = cy - r * 0.66f;
                    Path p = new Path();
                    p.moveTo(ax - s * 0.12f, ay - s * 0.10f);
                    p.lineTo(ax, ay);
                    p.lineTo(ax - s * 0.14f, ay + s * 0.10f);
                    c.drawPath(p, paint);
                    break;
                }
                default:
                    c.drawCircle(cx, cy, s * 0.3f, paint);
                    break;
            }
        }
    }
}
