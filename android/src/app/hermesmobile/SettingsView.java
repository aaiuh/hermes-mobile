/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 设置页：思考过程 / Markdown / 主题 / 字号 / 完成提示音 / 常用语 / 退出登录。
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

    /** 齿轮设置：思考过程 / Markdown / 主题 / 字号 / 常用语 / 换服务器。 */
    void open() {
        String themeLabel = host.lightTheme ? "主题：浅色" : "主题：深色";
        String fontLabel = host.msgFontScale < 0.95f ? "字号：小"
                : host.msgFontScale > 1.05f ? "字号：大" : "字号：标准";
        String soundLabel = host.doneSound ? "完成提示音：开" : "完成提示音：关";
        String[] items = {
                host.showReasoning ? "思考过程：显示" : "思考过程：隐藏",
                host.markdownOn ? "Markdown 渲染：开" : "Markdown 渲染：关",
                themeLabel,
                fontLabel,
                soundLabel,
                "常用语",
                "退出登录 / 换服务器"
        };
        Dialogs.list(host, "设置", items, which -> {
            if (which == 0) {
                toggleReasoning();
                open();      // 重新打开，让状态立刻反映在列表里
            } else if (which == 1) {
                toggleMarkdown();
                open();
            } else if (which == 2) {
                host.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE).edit()
                        .putString("theme", host.lightTheme ? "dark" : "light").apply();
                host.recreateKeepingConnection();
            } else if (which == 3) {
                Dialogs.list(host, "字号", new String[]{"小", "标准", "大"}, w2 -> {
                    float f = w2 == 0 ? 0.88f : w2 == 2 ? 1.15f : 1f;
                    host.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE).edit()
                            .putFloat("font_scale", f).apply();
                    host.recreateKeepingConnection();
                });
            } else if (which == 4) {
                host.doneSound = !host.doneSound;
                host.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE).edit()
                        .putBoolean("done_sound", host.doneSound).apply();
                open();
            } else if (which == 5) {
                openPhrases();
            } else if (which == 6) {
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
            }
        });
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
}
