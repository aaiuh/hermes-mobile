package app.hermesmobile;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * TDesign Message 提示条：底部居中浮层，圆角 8、容器色底、2 秒自动消失、淡入淡出。
 *
 * 替代系统 Toast：观感统一、位置固定、可带图标、不受系统版本影响。
 * 用法：{@code TdToast.show(this, "已保存")} / {@code TdToast.warn(this, "发送失败")}
 */
public final class TdToast {

    private static final Handler UI = new Handler(Looper.getMainLooper());

    private TdToast() {
    }

    public static void show(Activity a, String text) {
        show(a, text, false, false);
    }

    public static void warn(Activity a, String text) {
        show(a, text, true, false);
    }

    public static void longShow(Activity a, String text) {
        show(a, text, false, true);
    }

    public static void show(final Activity a, final String text, final boolean warn, final boolean longer) {
        if (a == null || text == null || text.isEmpty() || a.isFinishing()) return;
        a.runOnUiThread(() -> {
            ViewGroup root = a.findViewById(android.R.id.content);
            if (root == null) return;

            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.HORIZONTAL);
            box.setGravity(Gravity.CENTER_VERTICAL);
            box.setPadding(TdUi.dp(a, TdUi.SP_M), TdUi.dp(a, TdUi.SP_S),
                    TdUi.dp(a, TdUi.SP_M), TdUi.dp(a, TdUi.SP_S));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(TdUi.BG_COMPONENT);
            bg.setCornerRadius(TdUi.dp(a, TdUi.RADIUS_MD));
            box.setBackground(bg);
            box.setElevation(TdUi.dp(a, 6));

            View ic = TdIcon.view(a, warn ? TdIcon.ALERT : TdIcon.CHECK, 14,
                    warn ? TdUi.WARNING : TdUi.SUCCESS);
            LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(
                    TdUi.dp(a, 14), TdUi.dp(a, 14));
            icLp.rightMargin = TdUi.dp(a, TdUi.SP_S);
            box.addView(ic, icLp);

            TextView t = TdUi.text(a, text, TdUi.FONT_XS, TdUi.TEXT_PRIMARY);
            t.setMaxLines(3);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            box.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.bottomMargin = TdUi.dp(a, 120);   // 浮在输入区之上，不挡输入框
            lp.leftMargin = TdUi.dp(a, TdUi.SP_XL);
            lp.rightMargin = TdUi.dp(a, TdUi.SP_XL);

            box.setAlpha(0f);
            box.setTranslationY(TdUi.dp(a, 12));
            root.addView(box, lp);
            box.animate().alpha(1f).translationY(0f).setDuration(160)
                    .setInterpolator(new AccelerateDecelerateInterpolator()).start();

            final Runnable dismiss = () -> box.animate().alpha(0f).translationY(TdUi.dp(a, 8))
                    .setDuration(140).withEndAction(() -> {
                        if (box.getParent() != null) root.removeView(box);
                    }).start();
            UI.postDelayed(dismiss, longer ? 3200 : 2000);
        });
    }
}
