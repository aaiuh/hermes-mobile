/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 设置页：思考过程 / Markdown / 字号 / 完成提示音 / 常用语 / 退出登录。
 *
 * 2.2 重构第 ③ 步：从 MainActivity 迁出。与 DrawerPanel 一样属于宿主的视图层，
 * 同包直接读写宿主字段，避免为十几个开关造一套 Host 接口。
 */
final class SettingsView {

    private final MainActivity host;

    SettingsView(MainActivity host) {
        this.host = host;
    }

    private List<String> loadPhrases() {
        String raw = host.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE)
                .getString("phrases", "");
        List<String> out = new ArrayList<>();
        for (String one : raw.split("\n")) if (!one.trim().isEmpty()) out.add(one);
        return out;
    }

    private void savePhrases(List<String> list) {
        host.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE).edit()
                .putString("phrases", TextUtils.join("\n", list)).apply();
    }

    /** 常用语：点一条填进输入框，可新增 / 删除。 */
    private void openPhrases() {
        final List<String> list = loadPhrases();
        List<String> items = new ArrayList<>(list);
        items.add("新增");
        items.add("－  删除");
        Dialogs.list(host, "常用语", items.toArray(new String[0]), which -> {
            if (which == list.size()) {
                Dialogs.input(host, "新增常用语", "", text -> {
                    if (text == null || text.trim().isEmpty()) return;
                    List<String> l = loadPhrases();
                    l.add(text.trim());
                    savePhrases(l);
                    openPhrases();
                });
            } else if (which == list.size() + 1) {
                if (list.isEmpty()) {
                    TdToast.show(host, "还没有常用语");
                    return;
                }
                Dialogs.list(host, "删哪一条", list.toArray(new String[0]), w2 -> {
                    List<String> l = loadPhrases();
                    if (w2 >= 0 && w2 < l.size()) l.remove(w2);
                    savePhrases(l);
                    openPhrases();
                });
            } else {
                String ph = list.get(which);
                if (host.input != null) {
                    String cur = host.input.getText().toString();
                    host.input.setText(cur.isEmpty() ? ph : cur + ph);
                    host.input.setSelection(host.input.getText().length());
                    host.paintSendButton();
                }
            }
        });
    }

    private TextView sectionTitle(String text) {
        TextView t = TdUi.text(host, text, TdUi.FONT_XS, Dialogs.MUTED);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setPadding(host.dp(20), host.dp(14), host.dp(20), host.dp(6));
        return t;
    }

    private LinearLayout settingsGroup() {
        LinearLayout g = new LinearLayout(host);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setBackground(TdUi.boxStroke(Dialogs.INPUT, 16, Dialogs.BORDER, host));
        return g;
    }

    private View rightValue(String value) {
        LinearLayout r = new LinearLayout(host);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView v = TdUi.text(host, value, TdUi.FONT_XS, Dialogs.SUBTEXT);
        r.addView(v);
        View ch = TdIcon.view(host, TdIcon.CHEVRON_RIGHT, 14, Dialogs.MUTED);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(host.dp(14), host.dp(14));
        lp.leftMargin = host.dp(4);
        r.addView(ch, lp);
        return r;
    }

    private View settingRow(String icon, String title, String subtitle, View right,
                            Runnable onClick, boolean last) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(host.dp(68));
        row.setPadding(host.dp(12), host.dp(8), host.dp(12), host.dp(8));
        row.setBackground(TdUi.pressed(host, android.graphics.Color.TRANSPARENT, TdUi.RADIUS_LG));

        FrameLayout ic = new FrameLayout(host);
        ic.setBackground(TdUi.box(TdUi.alpha(Dialogs.ACCENT, 0.12f), 18, host));
        LinearLayout.LayoutParams iclp = new LinearLayout.LayoutParams(host.dp(36), host.dp(36));
        iclp.rightMargin = host.dp(12);
        View iconView = TdIcon.view(host, icon, 17, Dialogs.ACCENT);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(host.dp(17), host.dp(17));
        ilp.gravity = Gravity.CENTER;
        ic.addView(iconView, ilp);
        row.addView(ic, iclp);

        LinearLayout col = new LinearLayout(host);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = TdUi.text(host, title, TdUi.FONT_S, Dialogs.TEXT);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        col.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = TdUi.text(host, subtitle, TdUi.FONT_XS, Dialogs.SUBTEXT);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = host.dp(3);
            col.addView(sub, slp);
        }
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (right != null) {
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.leftMargin = host.dp(8);
            row.addView(right, rlp);
        }
        row.setOnClickListener(v -> {
            if (onClick != null) onClick.run();
        });

        LinearLayout wrap = new LinearLayout(host);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(row);
        if (!last) wrap.addView(TdUi.divider(host, 60));
        return wrap;
    }

    private void addGroup(LinearLayout body, LinearLayout group) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = host.dp(16);
        lp.rightMargin = host.dp(16);
        lp.bottomMargin = host.dp(12);
        body.addView(group, lp);
    }

    /** 齿轮设置：成组卡片 + 胶囊开关 + 右侧当前值。 */
    void open() {
        final PushManager pm = host.hosts.pushManager();
        final Dialog[] dref = new Dialog[1];

        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, host.dp(32), 0, 0);
        TextView head = TdUi.text(host, "设置", TdUi.FONT_L, Dialogs.TEXT);
        head.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        head.setPadding(host.dp(20), host.dp(4), host.dp(20), host.dp(8));
        root.addView(head);

        ScrollView sv = new ScrollView(host);
        sv.setFillViewport(false);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, host.dp(4));

        body.addView(sectionTitle("对话"));
        LinearLayout g1 = settingsGroup();
        final TdSwitch swReason = new TdSwitch(host);
        swReason.setChecked(host.showReasoning);
        swReason.setOnChangedListener(v -> {
            if (v != host.showReasoning) toggleReasoning();
        });
        g1.addView(settingRow(TdIcon.QUESTION, "思考过程", "显示模型的思考卡", swReason, swReason::toggle, false));
        final TdSwitch swMd = new TdSwitch(host);
        swMd.setChecked(host.markdownOn);
        swMd.setOnChangedListener(v -> {
            if (v != host.markdownOn) toggleMarkdown();
        });
        g1.addView(settingRow(TdIcon.EDIT, "Markdown 渲染", "消息中的 Markdown 样式", swMd, swMd::toggle, false));
        final TdSwitch swSound = new TdSwitch(host);
        swSound.setChecked(host.doneSound);
        swSound.setOnChangedListener(v -> {
            if (v == host.doneSound) return;
            host.doneSound = v;
            host.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean("done_sound", v).apply();
            TdToast.show(host, v ? "已完成提示音开启" : "已完成提示音关闭");
        });
        g1.addView(settingRow(TdIcon.SIGNAL, "完成提示音", "回合结束和审批提醒", swSound, swSound::toggle, true));
        addGroup(body, g1);

        body.addView(sectionTitle("外观"));
        LinearLayout g2 = settingsGroup();
        final String fontValue = host.msgFontScale < 0.95f ? "小"
                : host.msgFontScale > 1.05f ? "大" : "标准";
        g2.addView(settingRow(TdIcon.LIST, "字号", "聊天文字大小",
                rightValue(fontValue), () -> {
                    if (dref[0] != null) dref[0].dismiss();
                    int curFont = host.msgFontScale < 0.95f ? 0 : host.msgFontScale > 1.05f ? 2 : 1;
                    Dialogs.list(host, "字号", new String[]{"小", "标准", "大"}, curFont, w2 -> {
                        float f = w2 == 0 ? 0.88f : w2 == 2 ? 1.15f : 1f;
                        host.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE).edit()
                                .putFloat("font_scale", f).apply();
                        host.recreateKeepingConnection();
                    });
                }, true));
        addGroup(body, g2);

        body.addView(sectionTitle("通知"));
        LinearLayout g3 = settingsGroup();
        final String pushStatus = pm.isPaired()
                ? (pm.isEnabled() ? "已开启" : "已关闭") : "未配对";
        g3.addView(settingRow(TdIcon.BELL, "后台通知", "回合完成和审批请求提醒",
                rightValue(pushStatus), () -> {
                    if (dref[0] != null) dref[0].dismiss();
                    openPushSettings();
                }, true));
        addGroup(body, g3);

        body.addView(sectionTitle("其他"));
        LinearLayout g4 = settingsGroup();
        g4.addView(settingRow(TdIcon.CHAT, "常用语", "管理快捷输入短语",
                rightValue(""), () -> {
                    if (dref[0] != null) dref[0].dismiss();
                    openPhrases();
                }, false));
        g4.addView(settingRow(TdIcon.CLOSE, "退出登录 / 换服务器", "清除本机登录信息",
                rightValue(""), () -> {
                    if (dref[0] != null) dref[0].dismiss();
                    Dialogs.message(host, "退出登录", "将清掉本机保存的登录信息并回到登录页，可以重新填服务器地址。",
                            new String[]{"退出", "取消"}, new Runnable[]{
                                    () -> {
                                        host.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE)
                                                .edit().clear().apply();
                                        ((HermesApp) host.getApplication()).setClient(null);
                                        host.startActivity(new Intent(host, LoginActivity.class));
                                        host.finish();
                                    },
                                    null
                            });
                }, true));
        addGroup(body, g4);

        sv.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView cancel = TdUi.button(host, "取消", "text", TdUi.BTN_MEDIUM,
                () -> { if (dref[0] != null) dref[0].dismiss(); });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = host.dp(16);
        clp.rightMargin = host.dp(16);
        clp.topMargin = host.dp(4);
        clp.bottomMargin = host.dp(4);
        root.addView(cancel, clp);

        Dialog d = Dialogs.sheet(host, root);
        dref[0] = d;
    }

    private void toggleMarkdown() {
        host.markdownOn = !host.markdownOn;
        host.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("markdown", host.markdownOn).apply();
        TdToast.show(host, host.markdownOn ? "已开启 Markdown（重开会话生效）" : "已关闭 Markdown（重开会话生效）");
    }

    private void toggleReasoning() {
        host.showReasoning = !host.showReasoning;
        host.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("show_reasoning", host.showReasoning).apply();
        TdToast.show(host, host.showReasoning ? "已显示思考过程" : "已隐藏思考过程（下一条生效）");
    }

    /**
     * 后台通知设置。
     *
     * 配对要连 Nous 官方门户做中继（推送消息会经过它），
     * 所以这里把地址和影响都写在界面文案里，让用户明确知道自己在同意什么。
     */
    private void openPushSettings() {
        PushManager pm = host.hosts.pushManager();
        if (!pm.isPaired()) {
            Dialogs.message(host, "开启后台通知",
                    "开启后，回合完成和审批请求会在手机通知栏提醒。\n\n"
                            + "实现方式：网关 1.0 的手机连接器插件会把事件交给 Nous 官方门户中继\n"
                            + "（portal.nousresearch.com），消息内容会经过该服务。\n\n"
                            + "注意：拉取通知所需的设备级鉴权协议尚未公开，实测被网关拒绝（401）。\n"
                            + "配对能成功，但通知目前收不到；App 会自动停止重试，不影响其他功能。",
                    new String[]{"同意并配对", "取消"}, new Runnable[]{
                            () -> {
                                host.bg(() -> {
                                    String err = pm.pair(null);
                                    host.ui.post(() -> {
                                        if (err == null) {
                                            TdToast.show(host, "已配对，退到后台就能收到提醒");
                                        } else {
                                            TdToast.longShow(host, "配对失败：" + err);
                                        }
                                        open();
                                    });
                                });
                            },
                            null
                    });
            return;
        }
        Dialogs.list(host, "后台通知", new String[]{
                pm.isEnabled() ? "关闭通知" : "开启通知",
                "查看配对状态",
                "解除配对"
        }, w -> {
            if (w == 0) {
                pm.setEnabled(!pm.isEnabled());
                open();
            } else if (w == 1) {
                host.bg(() -> {
                    String msg;
                    try {
                        java.util.Map<String, Object> st = host.client.connectorPairState();
                        msg = "已配对\ninstall_id: "
                                + host.textOf(st.get("install_id")) + "\nrelay: "
                                + host.textOf(st.get("relay_url")) + "\n通知就绪: "
                                + host.textOf(st.get("notifications_ready"));
                    } catch (Exception e) {
                        msg = "查询失败：" + e.getMessage();
                    }
                    final String m = msg;
                    host.ui.post(() -> Dialogs.message(host, "配对状态", m,
                            new String[]{"知道了"}, new Runnable[]{null}));
                });
            } else if (w == 2) {
                Dialogs.message(host, "解除配对", "解除后不再接收后台通知，可以随时重新配对。",
                        new String[]{"解除", "取消"}, new Runnable[]{
                                () -> {
                                    pm.unpair();
                                    TdToast.show(host, "已解除配对");
                                    open();
                                },
                                null
                        });
            }
        });
    }
}
