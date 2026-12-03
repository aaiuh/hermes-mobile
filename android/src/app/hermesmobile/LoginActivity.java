/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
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

    static final int BG = Color.parseColor("#0E1013");
    static final int CARD = Color.parseColor("#171A1F");
    static final int TEXT = Color.parseColor("#E7E9ED");
    static final int MUTED = Color.parseColor("#8B919C");
    static final int ACCENT = Color.parseColor("#6E8BFF");

    private EditText urlInput;
    private EditText userInput;
    private EditText passInput;
    private Button goBtn;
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
        title.setTextSize(30);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        box.addView(title);

        TextView sub = new TextView(this);
        sub.setText("连接到你的 Hermes 服务");
        sub.setTextColor(MUTED);
        sub.setTextSize(14);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(6);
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
        errorView.setTextColor(Color.parseColor("#FF6B6B"));
        errorView.setTextSize(13);
        errorView.setVisibility(View.GONE);
        box.addView(errorView);

        goBtn = new Button(this);
        goBtn.setText("连接");
        goBtn.setTextColor(Color.WHITE);
        goBtn.setTextSize(16);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ACCENT);
        bg.setCornerRadius(dp(14));
        goBtn.setBackground(bg);
        LinearLayout.LayoutParams goLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        goLp.topMargin = dp(20);
        box.addView(goBtn, goLp);

        TextView hint = new TextView(this);
        hint.setText("地址可写根（https://host）或带路径（https://host/hermes-agent），\n"
                + "必须填面板的账号密码（服务器上没设就先用 hermes dashboard password 设一个）。\n"
                + "登录态保存在本机，下次打开直接进会话列表。");
        hint.setTextColor(MUTED);
        hint.setTextSize(12);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(18);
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
                    if (ok) MainActivity.share(c);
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
                    MainActivity.share(c);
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
        e.setHintTextColor(Color.parseColor("#5C626D"));
        e.setTextColor(TEXT);
        e.setTextSize(16);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), Color.parseColor("#262A31"));
        e.setBackground(bg);
        return e;
    }

    private View field(String label, EditText input) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(MUTED);
        l.setTextSize(12);
        wrap.addView(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        wrap.addView(input, lp);
        LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wrapLp.bottomMargin = dp(14);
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
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://" + url;
        goBtn.setEnabled(false);
        goBtn.setText("登录中…");
        final String fUrl = url, fUser = user, fPass = pass;
        new Thread(() -> {
            try {
                HermesClient c = new HermesClient(fUrl);
                c.login(fUser, fPass);
                MainActivity.share(c);
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString(KEY_URL, fUrl)
                        .putString(KEY_USER, fUser)
                        .remove(KEY_PASS)
                        .apply();
                SecureStore.saveCookies(this, c.exportCookies());   // 加密保存登录态，下次启动免解密口令
                final boolean saved = SecureStore.savePassword(this, fPass);   // Keystore 加密后落盘，失败不降级明文
                runOnUiThread(() -> {
                    if (!saved) {
                        Toast.makeText(this,
                                "登录成功，但凭据无法安全保存，下次需要重新输入密码",
                                Toast.LENGTH_LONG).show();
                    }
                    startActivity(new Intent(this, MainActivity.class));
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    goBtn.setEnabled(true);
                    goBtn.setText("连接");
                    showError(e.getMessage() == null ? "连接失败" : e.getMessage());
                });
            }
        }).start();
    }


    /** 真正的隐私风险提示：明文 HTTP、口令明文存储、凭据保存/校验失败。 */
    private void showRiskNotices(SharedPreferences p) {
        StringBuilder sb = new StringBuilder();
        String url = p.getString(KEY_URL, "");
        if (isCleartextToPublic(url)) {
            sb.append("⚠ 当前用 http:// 连接非私网地址：账号与会话内容在网络上明文传输，"
                    + "同一网络的设备可能嗅探。建议改用 https:// 或 Tailscale。\n");
        }
        if (SecureStore.plaintextWarning(this)) {
            sb.append("⚠ 本机为 Android 5.x 或留有旧版凭据：口令只能以明文保存于应用私有目录。"
                    + "建议升级系统或改用一次性密码。\n");
        }
        if (SecureStore.encryptFailed(this)) {
            sb.append("⚠ 上次登录时凭据加密失败，密码没有被保存。\n");
        }
        if (SecureStore.decryptFailed(this)) {
            sb.append("⚠ 已保存的凭据校验失败（可能被篡改），已清除，请重新登录。\n");
        }
        if (sb.length() > 0) {
            errorView.setText(sb.toString().trim());
            errorView.setTextColor(android.graphics.Color.parseColor("#E8A13A"));   // 警告色，区别于错误红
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
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
