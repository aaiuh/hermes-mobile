/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

/** 主题与字号：读取偏好、刷新 TdUi token、同步系统状态栏。 */
final class ThemeController {

    private final MainActivity host;

    ThemeController(MainActivity host) {
        this.host = host;
    }

    @SuppressWarnings("deprecation")
    void apply() {
        android.content.SharedPreferences sp = host.getSharedPreferences(LoginActivity.PREFS, android.content.Context.MODE_PRIVATE);
        host.lightTheme = "light".equals(sp.getString("theme", "dark"));
        host.msgFontScale = sp.getFloat("font_scale", 1f);
        Dialogs.setTheme(host.lightTheme);   // 所有弹窗共用一套调色板
        // 组件层 token 与全站字号：浅色主题与字号缩放都从这里统一生效
        TdUi.setTheme(host.lightTheme);
        TdUi.setFontScale(host.msgFontScale);
        // 注意：深色分支以前在这里 return，导致「浅色 → 深色」时字段仍留着浅色值，界面色彩错乱。
        host.BG = TdUi.BG_PAGE;
        host.SURFACE = TdUi.BG_CONTAINER;
        host.PANEL = TdUi.BG_PANEL;
        host.RAISED = TdUi.BG_RAISED;
        host.FG = TdUi.TEXT_PRIMARY;
        host.MUTED = TdUi.TEXT_SECONDARY;
        host.LINE = TdUi.BORDER;            // 以前错赋成文字主色（浅色下变近黑分割线）
        host.ACCENT = TdUi.BRAND;
        host.USER_BG = TdUi.BRAND;
        host.CODE_BG = TdUi.BG_CODE;

        // 系统状态栏/导航栏也跟着主题走：浅色下顶部不再是黑条，图标转深色
        // 必须先开启 FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS，否则 setStatusBarColor 不生效
        host.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        host.getWindow().setStatusBarColor(host.BG);
        host.getWindow().setNavigationBarColor(host.BG);
        android.view.View decor = host.getWindow().getDecorView();
        int vis = decor.getSystemUiVisibility();
        if (host.lightTheme) {
            vis |= android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            vis &= ~(android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        decor.setSystemUiVisibility(vis);
    }


}
