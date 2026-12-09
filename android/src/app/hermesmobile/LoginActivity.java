/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import app.hermesmobile.core.HermesClient;

/** 登录/服务器设置页：地址 + 用户名 + 密码。 */
public class LoginActivity extends Activity {

    static final String PREFS = "hermes_native";
    static final String KEY_URL = "server_url";
    static final String KEY_USER = "username";
    static final String KEY_PASS = "password";
    // 服务器地址由用户填写；仓库里不写死任何域名
    static final String DEFAULT_URL = "";

    static final int BG = TdUi.BG_PAGE;
    static final int CARD = TdUi.BG_PANEL;
    static final int TEXT = TdUi.TEXT_PRIMARY;
    static final int MUTED = TdUi.TEXT_SECONDARY;
    static final int ACCENT = TdUi.BRAND;

    private EditText urlInput;
    private EditText userInput;
    private EditText passInput;
    private TextView goBtn;
    private TextView errorView;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(24);
        box.setPadding(pad, dp(64), pad, pad);
        scroll.addView(box, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText("Hermes");
        title.setTextColor(TEXT);
        title.setTextSize(TdUi.FONT_XL);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        box.addView(title);

        TextView sub = new TextView(this);
        sub.setText("连接到你的 Hermes 服务");
        sub.setTextColor(MUTED);
        sub.setTextSize(TdUi.FONT_S);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(TdUi.SP_S);
        subLp.bottomMargin = dp(28);
        box.addView(sub, subLp);

        urlInput = input("服务器地址", "https://你的服务器/hermes-agent", InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setText(p.getString(KEY_URL, DEFAULT_URL));
        box.addView(field("服务器地址", urlInput));

        userInput = input("用户名", "", InputType.TYPE_CLASS_TEXT);
        userInput.setText(p.getString(KEY_USER, ""));
        box.addView(field("用户名", userInput));

        passInput = input("密码", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passInput.setText(SecureStore.loadPassword(this));
        box.addView(field("密码", passInput));

        errorView = new TextView(this);
        errorView.setTextColor(TdUi.ERROR);
        errorView.setTextSize(TdUi.FONT_XS);
        errorView.setVisibility(View.GONE);
        box.addView(errorView);

        // 连接按钮：走全站统一的 TdUi 大号主按钮（48 高、8 圆角、按压态一致）
        goBtn = TdUi.button(this, "连接", "primary", TdUi.BTN_LARGE, null);
        LinearLayout.LayoutParams goLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(TdUi.BTN_LARGE));
        goLp.topMargin = dp(24);
        box.addView(goBtn, goLp);

        TextView hint = new TextView(this);
        hint.setText("必须填面板的账号密码（服务器上没设就先用 hermes dashboard password 设一个）。\n"
                + "登录态保存在本机，下次打开直接进会话列表。");
        hint.setTextColor(MUTED);
        hint.setTextSize(TdUi.FONT_XS);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(16);
        box.addView(hint, hintLp);

        goBtn.setOnClickListener(v -> doLogin());
        setContentView(scroll);

        // 传输与存储风险提示（不阻塞使用，但必须让用户看见）
        showRiskNotices(p);


        // 已有可用登录态就直接进主页：优先用加密 cookie（免解密口令），失效再退回口令
        final java.util.Map<String, String> savedCookies = SecureStore.loadCookies(this);
        if (!savedCookies.isEmpty() && !p.getString(KEY_URL, "").isEmpty()) {
            goBtn.setEnabled(false);
            goBtn.setText("恢复登录态…");
            final String url = p.getString(KEY_URL, DEFAULT_URL);
            new Thread(() -> {
                boolean ok = false;
                HermesClient c = null;
                try {
                    c = new HermesClient(url);
                    c.importCookies(savedCookies);
                    ok = c.sessionValid();
                    if (ok) ((HermesApp) getApplication()).setClient(c);
                } catch (Exception ignored) {
                }
                final boolean fOk = ok;
                final HermesClient fc = c;
                runOnUiThread(() -> {
                    if (fOk) {
                        if (fc != null) SecureStore.saveCookies(this, fc.exportCookies());
                        startActivity(new Intent(this, MainActivity.class));
                        finish();
                    } else {
                        // cookie 过期/被服务端作废：清掉再走口令流程
                        SecureStore.clearCookies(this);
                        goBtn.setEnabled(true);
                        goBtn.setText("连接");
                    }
                });
            }).start();
            return;
        }

        String savedPass = SecureStore.loadPassword(this);
        if (!savedPass.isEmpty() && !p.getString(KEY_URL, "").isEmpty()) {
            goBtn.setEnabled(false);
            goBtn.setText("检查登录态…");
            final String url = p.getString(KEY_URL, DEFAULT_URL);
            final String u = p.getString(KEY_USER, "");
            new Thread(() -> {
                boolean ok = false;
                try {
                    HermesClient c = new HermesClient(url);
                    c.login(u, savedPass);
                    ((HermesApp) getApplication()).setClient(c);
                    ok = true;
                } catch (Exception ignored) {
                }
                final boolean fOk = ok;
                runOnUiThread(() -> {
                    if (fOk) {
                        startActivity(new Intent(this, MainActivity.class));
                        finish();
                    } else {
                        goBtn.setEnabled(true);
                        goBtn.setText("连接");
                    }
                });
            }).start();
        }
    }

    private EditText input(String hint, String value, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(TdUi.TEXT_PLACEHOLDER);
        e.setTextColor(TEXT);
        e.setTextSize(TdUi.FONT_M);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setPadding(dp(TdUi.SP_L), dp(TdUi.SP_M), dp(TdUi.SP_L), dp(TdUi.SP_M));
        e.setMinHeight(dp(48));                      // TDesign 大号输入框
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(dp(TdUi.RADIUS_MD));
        bg.setStroke(dp(1), TdUi.BORDER);
        e.setBackground(bg);
        return e;
    }

    private View field(String label, EditText input) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(MUTED);
        l.setTextSize(TdUi.FONT_XS);
        wrap.addView(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        wrap.addView(input, lp);
        LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wrapLp.bottomMargin = dp(TdUi.SP_M);
        wrap.setLayoutParams(wrapLp);
        return wrap;
    }

    private void doLogin() {
        String url = urlInput.getText().toString().trim();
        String user = userInput.getText().toString().trim();
        String pass = passInput.getText().toString();
        if (url.isEmpty()) {
            showError("填服务器地址");
            return;
        }
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            // 私网 IP / localhost 走 http，公网域名走 https；避免把 9120 明文端口按 TLS 去连
            url = app.hermesmobile.core.Urls.withScheme(url);
        }
        goBtn.setEnabled(false);
        goBtn.setText("登录中…");
        final String fUrl = url, fUser = user, fPass = pass;
        new Thread(() -> {
            try {
                HermesClient c = new HermesClient(fUrl);
                c.login(fUser, fPass);
                ((HermesApp) getApplication()).setClient(c);
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString(KEY_URL, fUrl)
                        .putString(KEY_USER, fUser)
                        .remove(KEY_PASS)
                        .apply();
                SecureStore.saveCookies(this, c.exportCookies());   // 加密保存登录态，下次启动免解密口令
                final boolean saved = SecureStore.savePassword(this, fPass);   // Keystore 加密后落盘，失败不降级明文
                runOnUiThread(() -> {
                    if (!saved) {
                        TdToast.longShow(this,"登录成功，但凭据无法安全保存，下次需要重新输入密码");
                    }
                    startActivity(new Intent(this, MainActivity.class));
                    finish();
                });
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "连接失败" : e.getMessage();
                if (msg.contains("TLS packet header") || msg.contains("SSLException")
                        || msg.contains("unexpected end of stream")) {
                    msg = "服务器是明文 HTTP，请在地址前加 http://（例如 http://" + fUrl.replace("https://", "") + "）";
                }
                final String shown = msg;
                runOnUiThread(() -> {
                    goBtn.setEnabled(true);
                    goBtn.setText("连接");
                    showError(shown);
                });
            }
        }).start();
    }


    /** 真正的隐私风险提示：明文 HTTP、口令明文存储、凭据保存/校验失败。 */
    private void showRiskNotices(SharedPreferences p) {
        StringBuilder sb = new StringBuilder();
        String url = p.getString(KEY_URL, "");
        if (isCleartextToPublic(url)) {
            sb.append("！当前用 http:// 连接非私网地址：账号与会话内容在网络上明文传输，"
                    + "同一网络的设备可能嗅探。建议改用 https:// 或 Tailscale。\n");
        }
        if (SecureStore.plaintextWarning(this)) {
            sb.append("！本机留有旧版明文凭据或系统密钥库不可用：口令可能以明文保存于应用私有目录。"
                    + "建议重新输入一次口令以迁移到加密存储。\n");
        }
        if (SecureStore.encryptFailed(this)) {
            sb.append("！上次登录时凭据加密失败，密码没有被保存。\n");
        }
        if (SecureStore.decryptFailed(this)) {
            sb.append("！已保存的凭据校验失败（可能被篡改），已清除，请重新登录。\n");
        }
        if (sb.length() > 0) {
            errorView.setText(sb.toString().trim());
            errorView.setTextColor(TdUi.WARNING);   // 警告色，区别于错误红
            errorView.setVisibility(View.VISIBLE);
        }
    }

    /** http:// + 非私网地址才算高危（内网/回环/带 .local 的主机视为可接受）。 */
    static boolean isCleartextToPublic(String url) {
        if (url == null) return false;
        String u = url.trim().toLowerCase(java.util.Locale.US);
        if (!u.startsWith("http://")) return false;
        String host = u.substring("http://".length());
        int cut = host.indexOf('/');
        if (cut > 0) host = host.substring(0, cut);
        int port = host.indexOf(':');
        if (port > 0) host = host.substring(0, port);
        if (host.isEmpty()) return false;
        if ("localhost".equals(host) || "127.0.0.1".equals(host) || "::1".equals(host)) return false;
        if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".internal")) return false;
        // RFC1918 / CGNAT / 链路本地
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").matcher(host);
        if (m.matches()) {
            int a = Integer.parseInt(m.group(1));
            int b = Integer.parseInt(m.group(2));
            if (a == 10) return false;
            if (a == 192 && b == 168) return false;
            if (a == 172 && b >= 16 && b <= 31) return false;
            if (a == 169 && b == 254) return false;
            if (a == 100 && b >= 64 && b <= 127) return false;
            return true;     // 其他 IP（公网）视为明文高危
        }
        return true;         // 域名走明文同样高危
    }

    private void showError(String msg) {
        errorView.setText(msg);
        errorView.setVisibility(View.VISIBLE);
        TdToast.show(this, msg);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
