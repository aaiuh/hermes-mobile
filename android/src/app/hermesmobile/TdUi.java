package app.hermesmobile;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * TDesign（腾讯开源设计体系）组件层。
 *
 * 所有视觉常量取自 TDesign 官方色板与规范；页面只调用这里的构建器，
 * 不再各自写死颜色/圆角/间距，改一处即全站生效。
 *
 * 规范摘要：
 * - 品牌色 #0052D9（Blue7）；深色模式中性色 Gray14/13/12 = #181818/#242424/#2C2C2C
 * - 文字：一级 白90% #E7E7E7，二级 白60% #9A9A9A，占位 白40% #666666
 * - 圆角阶梯 2 / 4 / 8 / 12 / 16；间距 4 / 8 / 12 / 16 / 24
 * - 字号阶梯 12 / 14 / 16 / 20 / 24；按钮高度 48 / 44 / 32，列表行 56
 */
public final class TdUi {

    // ---------- 颜色 ----------
    // 品牌色：TDesign Blue7 / Blue6(Hover) / Blue8(Active)
    public static int BRAND = Color.parseColor("#0052D9");
    public static int BRAND_HOVER = Color.parseColor("#366EF4");
    public static int BRAND_ACTIVE = Color.parseColor("#003CAB");
    public static final int BRAND_LIGHT = Color.parseColor("#D9E1FF");

    // 中性色阶：严格取 TDesign gray-1/2/3/4，深色模式不做自定义偏色。
    // （旧版这里是 #17181C / #2A2C32 / #24262C 一类偏紫的值，观感上像 TDesign 但并不合规。）
    public static int BG_PAGE = Color.parseColor("#181818");       // gray-1
    public static int BG_CONTAINER = Color.parseColor("#242424");  // gray-2
    public static int BG_ELEVATED = Color.parseColor("#2C2C2C");   // gray-3
    public static int BG_COMPONENT = Color.parseColor("#333333");  // gray-4
    public static int BG_PANEL = Color.parseColor("#181818");      // 抽屉：与页面同阶，靠分隔线分层
    public static int BG_RAISED = Color.parseColor("#2C2C2C");     // 卡片内抬升块
    public static int BG_CODE = Color.parseColor("#242424");       // 代码块底色
    public static int BG_HOVER = Color.parseColor("#333333");      // 行按下/悬停

    public static int TEXT_PRIMARY = Color.parseColor("#E7E7E7");
    public static int TEXT_SECONDARY = Color.parseColor("#9A9A9A");
    public static int TEXT_PLACEHOLDER = Color.parseColor("#666666");
    public static final int TEXT_DISABLED = Color.parseColor("#4B4B4B");
    public static final int TEXT_ON_BRAND = Color.WHITE;
    /** 链接色：TDesign 语义里链接用品牌色（Hover 档），不再自造紫色。 */
    public static int LINK = Color.parseColor("#366EF4");

    public static int BORDER = Color.parseColor("#333333");
    public static int DIVIDER = Color.parseColor("#2C2C2C");

    public static final int ERROR = Color.parseColor("#D54941");
    public static final int WARNING = Color.parseColor("#E37318");
    public static final int SUCCESS = Color.parseColor("#2BA471");

    // ---------- 尺寸 ----------
    public static final int RADIUS_SM = 4;
    public static final int RADIUS_MD = 8;
    public static final int RADIUS_LG = 12;
    public static final int RADIUS_XL = 16;

    public static final int SP_XS = 4;
    public static final int SP_S = 8;
    public static final int SP_M = 12;
    public static final int SP_L = 16;
    public static final int SP_XL = 24;

    public static int FONT_XS = 12;
    public static int FONT_S = 14;
    public static int FONT_M = 16;
    public static int FONT_L = 20;
    public static int FONT_XL = 24;

    public static final int BTN_LARGE = 48;
    public static final int BTN_MEDIUM = 44;
    public static final int BTN_SMALL = 32;
    public static final int TOUCH_MIN = 44;    // 规范：可点区域最小 44dp
    public static final int CELL_MIN = 48;      // 规范：单行单元格最小 48dp
    public static final int CELL_HEIGHT = 56;


    // ---------- 主题 ----------
    private static final int DARK_PAGE = Color.parseColor("#181818");
    private static final int DARK_CONTAINER = Color.parseColor("#242424");
    private static final int DARK_ELEVATED = Color.parseColor("#2C2C2C");
    private static final int DARK_COMPONENT = Color.parseColor("#333333");
    private static final int LIGHT_PAGE = Color.parseColor("#ECEEF3");
    private static final int LIGHT_CONTAINER = Color.parseColor("#FFFFFF");
    private static final int LIGHT_ELEVATED = Color.parseColor("#F1F2F6");
    private static final int LIGHT_COMPONENT = Color.parseColor("#E6E9EF");

    private static float fontScale = 1f;

    /** 全站字号缩放（跟随设置里的字号）。 */
    public static void setFontScale(float scale) {
        fontScale = Math.max(0.85f, Math.min(1.35f, scale));
        applyFonts();
    }

    private static void applyFonts() {
        FONT_XS = Math.round(12 * fontScale);
        FONT_S = Math.round(14 * fontScale);
        FONT_M = Math.round(16 * fontScale);
        FONT_L = Math.round(20 * fontScale);
        FONT_XL = Math.round(24 * fontScale);
    }

    /** 浅色/深色切换：只改 token，组件代码不动。 */
    public static void setTheme(boolean light) {
        if (light) {
            BG_PAGE = LIGHT_PAGE;
            BG_CONTAINER = LIGHT_CONTAINER;
            BG_ELEVATED = LIGHT_ELEVATED;
            BG_COMPONENT = LIGHT_COMPONENT;
            TEXT_PRIMARY = Color.parseColor("#16181D");
            TEXT_SECONDARY = Color.parseColor("#5E5E5E");
            TEXT_PLACEHOLDER = Color.parseColor("#8B8B8B");
            BORDER = Color.parseColor("#D5D8DF");
            DIVIDER = Color.parseColor("#E3E6EC");
            BG_PANEL = Color.parseColor("#FFFFFF");
            BG_RAISED = Color.parseColor("#E7EAF1");
            BG_CODE = Color.parseColor("#F0F2F6");
            BG_HOVER = Color.parseColor("#F1F2F6");
            LINK = Color.parseColor("#0052D9");   // 浅色下链接用品牌色本体，蓝底上更清晰
            BRAND = Color.parseColor("#0052D9");
            BRAND_HOVER = Color.parseColor("#366EF4");
            BRAND_ACTIVE = Color.parseColor("#003CAB");
        } else {
            BG_PAGE = DARK_PAGE;
            BG_CONTAINER = DARK_CONTAINER;
            BG_ELEVATED = DARK_ELEVATED;
            BG_COMPONENT = DARK_COMPONENT;
            TEXT_PRIMARY = Color.parseColor("#E7E7E7");
            TEXT_SECONDARY = Color.parseColor("#9A9A9A");
            TEXT_PLACEHOLDER = Color.parseColor("#666666");
            BORDER = Color.parseColor("#333333");
            DIVIDER = Color.parseColor("#2C2C2C");
            BG_PANEL = Color.parseColor("#181818");
            BG_RAISED = Color.parseColor("#2C2C2C");
            BG_CODE = Color.parseColor("#242424");
            BG_HOVER = Color.parseColor("#333333");
            LINK = Color.parseColor("#366EF4");
            BRAND = Color.parseColor("#0052D9");
            BRAND_HOVER = Color.parseColor("#366EF4");
            BRAND_ACTIVE = Color.parseColor("#003CAB");
        }
        applyFonts();
    }

    /** 按钮按压态：按下变暗 12%（StateListDrawable，不改颜色定义）。 */
    public static android.graphics.drawable.Drawable pressable(android.graphics.drawable.Drawable normal) {
        android.graphics.drawable.StateListDrawable sl = new android.graphics.drawable.StateListDrawable();
        android.graphics.drawable.Drawable pressed = normal.getConstantState() == null
                ? normal : normal.getConstantState().newDrawable().mutate();
        pressed.setAlpha(215);
        sl.addState(new int[]{android.R.attr.state_pressed}, pressed);
        sl.addState(new int[]{}, normal);
        return sl;
    }

    private TdUi() {
    }

    // ---------- 基础 ----------
    public static int dp(Context c, int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    /** 按压反馈：水波纹遮罩（不改变控件本身外观）。 */
    public static android.graphics.drawable.Drawable pressed(android.content.Context c, int color, int radiusDp) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(color);
        mask.setCornerRadius(dp(c, radiusDp));
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(alpha(0xFFFFFF, 0.12f)), null, mask);
    }

    public static GradientDrawable box(int color, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, (int) radiusDp));
        return d;
    }

    public static GradientDrawable boxStroke(int color, float radiusDp, int strokeColor, Context c) {
        GradientDrawable d = box(color, radiusDp, c);
        d.setStroke(dp(c, 1), strokeColor);
        return d;
    }

    public static TextView text(Context c, String s, int sizeSp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        return t;
    }

    /** 一级正文（白 90%）。 */
    public static TextView body(Context c, String s) {
        return text(c, s, FONT_S, TEXT_PRIMARY);
    }

    /** 二级说明文字（白 60%）。 */
    public static TextView caption(Context c, String s) {
        return text(c, s, FONT_XS, TEXT_SECONDARY);
    }

    // ---------- 组件 ----------
    /**
     * 按钮。variant: "primary" | "secondary" | "outline" | "text"
     * size: {@link #BTN_LARGE} / {@link #BTN_MEDIUM} / {@link #BTN_SMALL}
     */
    public static TextView button(Context c, String label, String variant, int heightDp, Runnable onClick) {
        return button(c, label, variant, heightDp, onClick, false);
    }

    /** disabled=true 时置灰且不响应点击（TDesign 禁用态）。 */
    public static TextView button(Context c, String label, String variant, int heightDp,
                                  Runnable onClick, boolean disabled) {
        TextView b = new TextView(c);
        b.setText(label);
        b.setTextSize(FONT_S);
        if (disabled) {
            b.setTextColor(TEXT_DISABLED);
            b.setBackground(box(BG_COMPONENT, RADIUS_MD, c));
            b.setAlpha(0.6f);
            return b;
        }
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        b.setMinHeight(dp(c, heightDp));
        b.setPadding(dp(c, SP_L), 0, dp(c, SP_L), 0);
        int radius = RADIUS_MD;
        switch (variant == null ? "primary" : variant) {
            case "secondary":
                b.setTextColor(TEXT_PRIMARY);
                b.setBackground(box(BG_COMPONENT, radius, c));
                break;
            case "outline":
                b.setTextColor(BRAND_HOVER);
                b.setBackground(boxStroke(Color.TRANSPARENT, radius, BRAND, c));
                break;
            case "text":
                b.setTextColor(BRAND_HOVER);
                b.setBackground(null);
                b.setPadding(dp(c, SP_S), 0, dp(c, SP_S), 0);
                break;
            default:
                b.setTextColor(TEXT_ON_BRAND);
                b.setBackground(box(BRAND, radius, c));
                break;
        }
        if (onClick != null) b.setOnClickListener(v -> onClick.run());
        return b;
    }

    /** 卡片容器：容器色 + 1dp 描边 + 8 圆角，内部 16 边距。 */
    public static LinearLayout card(Context c) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(boxStroke(BG_CONTAINER, RADIUS_MD, BORDER, c));
        box.setPadding(dp(c, SP_L), dp(c, SP_M), dp(c, SP_L), dp(c, SP_M));
        return box;
    }

    /** 分区标题：12sp、常规字重、白 60%，上下 16/4。 */
    public static TextView sectionHeader(Context c, String label) {
        TextView h = text(c, label, FONT_XS, TEXT_SECONDARY);
        h.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
        h.setPadding(dp(c, SP_M), dp(c, SP_L), dp(c, SP_M), dp(c, SP_XS));
        return h;
    }

    /** 标签：小圆角浅底。 */
    public static TextView tag(Context c, String label, int color) {
        TextView t = text(c, label, FONT_XS, color);
        t.setPadding(dp(c, SP_S), dp(c, 2), dp(c, SP_S), dp(c, 2));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(alpha(color, 0.16f));
        bg.setCornerRadius(dp(c, RADIUS_SM));
        t.setBackground(bg);
        return t;
    }

    /**
     * 列表单元格：图标 + 主标题 +（可选）副标题 + 右侧内容，统一 56dp 行高、左右 16 边距。
     */
    public static LinearLayout cell(Context c, String icon, String title, String subtitle,
                                    View right, Runnable onClick) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(c, CELL_HEIGHT));
        row.setPadding(dp(c, SP_L), dp(c, SP_S), dp(c, SP_L), dp(c, SP_S));

        if (icon != null && !icon.isEmpty()) {
            TextView ic = text(c, icon, FONT_M, TEXT_SECONDARY);
            ic.setPadding(0, 0, dp(c, SP_M), 0);
            row.addView(ic);
        }

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(c, title == null ? "" : title, FONT_S, TEXT_PRIMARY);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = text(c, subtitle, FONT_XS, TEXT_SECONDARY);
            s.setSingleLine(true);
            s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(c, 2);
            col.addView(s, slp);
        }
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (right != null) {
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.leftMargin = dp(c, SP_S);
            row.addView(right, rlp);
        }
        if (onClick != null) row.setOnClickListener(v -> onClick.run());
        return row;
    }

    /** 分隔线（列表行之间，缩进 16）。 */
    public static View divider(Context c, int leftInsetDp) {
        View v = new View(c);
        // 深色模式用比容器再亮一档的线才看得见（TDesign 用 border-color）
        v.setBackgroundColor(BORDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1));
        lp.leftMargin = dp(c, leftInsetDp);
        v.setLayoutParams(lp);
        return v;
    }

    /** 头像/圆形色块。 */
    public static TextView avatar(Context c, String label, int sizeDp, int bgColor) {
        TextView a = text(c, label, FONT_S, TEXT_ON_BRAND);
        a.setGravity(Gravity.CENTER);
        a.setBackground(box(bgColor, sizeDp / 2f, c));
        a.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return a;
    }

    /** 胶囊输入框（会话列表搜索、聊天输入）。 */
    public static GradientDrawable inputBg(Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(BG_ELEVATED);
        d.setCornerRadius(dp(c, RADIUS_LG));
        return d;
    }


    /** 列表行用的圆形首字头像（TDesign Cell 左侧）。 */
    public static TextView letterAvatar(Context c, String label, int sizeDp) {
        String ch = (label == null || label.trim().isEmpty()) ? "·" : label.trim().substring(0, 1).toUpperCase();
        TextView a = text(c, ch, FONT_S, TEXT_ON_BRAND);
        a.setGravity(Gravity.CENTER);
        a.setBackground(box(BG_COMPONENT, sizeDp / 2f, c));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp));
        a.setLayoutParams(lp);
        return a;
    }

    /** 未读数字气泡（TDesign Badge）：>99 显示 99+。 */
    public static TextView badge(Context c, int count) {
        String label = count > 99 ? "99+" : String.valueOf(Math.max(count, 1));
        TextView b = text(c, label, FONT_XS, TEXT_ON_BRAND);
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(dp(c, 18));
        b.setPadding(dp(c, 5), dp(c, 1), dp(c, 5), dp(c, 1));
        GradientDrawable d = new GradientDrawable();
        d.setColor(BRAND);
        d.setCornerRadius(dp(c, 9));
        b.setBackground(d);
        return b;
    }

    public static int alpha(int color, float a) {
        int al = Math.round(255 * a);
        return Color.argb(al, Color.red(color), Color.green(color), Color.blue(color));
    }

    /** 供旧代码平滑迁移：取宿主 Activity 的 dp。 */
    public static int dp(Activity a, int v) {
        return dp((Context) a, v);
    }
}
