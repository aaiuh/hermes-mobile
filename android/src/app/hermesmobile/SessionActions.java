/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.content.Intent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static app.hermesmobile.MainActivity.boolOf;
import static app.hermesmobile.MainActivity.str;

/** 会话长按菜单与 Markdown 导出；只做动作，不参与列表渲染。 */
final class SessionActions {

    private final MainActivity host;

    SessionActions(MainActivity host) {
        this.host = host;
    }

    /** 把会话导出成 Markdown 并通过系统分享（不写存储权限）。 */
    private void export(final String sid, final String title) {
        TdToast.show(host, "正在整理会话…");
        host.bg(() -> {
            try {
                // 单次最多 100 条（网关限制），够导出普通会话
                List<Map<String, Object>> got0 = host.client.messages(sid, host.profile, 100);
                final List<Map<String, Object>> all = got0 == null
                        ? new ArrayList<Map<String, Object>>() : got0;
                StringBuilder sb = new StringBuilder();
                sb.append("# ").append(title == null || title.isEmpty() ? "会话" : title).append("\n\n");
                for (Map<String, Object> m : all) {
                    String role = str(m.get("role"), "");
                    String text = str(m.get("content"), str(m.get("text"), ""));
                    if (text == null || text.trim().isEmpty()) continue;
                    sb.append("user".equals(role) ? "**我：**\n" : "**Hermes：**\n")
                            .append(text.trim()).append("\n\n");
                }
                final String md = sb.toString();
                final String fname = (title == null || title.isEmpty() ? "hermes-session" : title)
                        .replaceAll("[\\\\/:*?\"<>|]", "_") + ".md";
                java.io.File dir = new java.io.File(host.getExternalFilesDir(null), "exports");
                if (!dir.exists()) dir.mkdirs();
                java.io.File out = new java.io.File(dir, fname);
                java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
                fos.write(md.getBytes("UTF-8"));
                fos.close();
                host.ui.post(() -> {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("text/plain");
                    share.putExtra(Intent.EXTRA_SUBJECT, fname);
                    share.putExtra(Intent.EXTRA_TEXT, md);
                    host.startActivity(Intent.createChooser(share, "分享会话 Markdown"));
                    TdToast.longShow(host,"已导出 " + all.size() + " 条，另存 " + out.getAbsolutePath());
                });
            } catch (Exception e) {
                host.ui.post(() -> host.fail("导出失败", e));
            }
        });
    }

    /** 长按消息：复制 / 引用回复 / 朗读。 */
    void messageMenu(final String text) {
        if (text == null || text.trim().isEmpty()) return;
        Dialogs.list(host, "消息", new String[]{"复制", "引用回复", "朗读"}, which -> {
            if (which == 0) {
                host.copyText(text);
            } else if (which == 1) {
                String one = text.trim().replaceAll("\\s+", " ");
                if (one.length() > 120) one = one.substring(0, 120) + "…";
                String quoted = "> " + one + "\n\n";
                if (host.input == null) return;
                String cur = host.input.getText().toString();
                host.input.setText(quoted + cur);
                host.input.setSelection(host.input.getText().length());
                host.paintSendButton();
            } else if (which == 2) {
                speak(text);
            }
        });
    }

    private android.speech.tts.TextToSpeech tts;

    private void speak(final String text) {
        try {
            if (tts == null) {
                tts = new android.speech.tts.TextToSpeech(host, status -> {
                });
                tts.setLanguage(java.util.Locale.CHINA);
            }
            tts.stop();
            tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "hermes-msg");
        } catch (Exception e) {
            TdToast.show(host, "朗读不可用：" + e.getMessage());
        }
    }

    /** 长按会话行：重命名 / 置顶 / 归档 / 导出 / 删除。 */
    void sessionMenu(final Map<String, Object> row) {
        final String id = str(row.get("session_id"), str(row.get("id"), ""));
        if (id.isEmpty()) return;
        final String title = str(row.get("title"), "");
        final boolean pinned = boolOf(row.get("pinned"));
        final boolean archived = boolOf(row.get("archived"));
        Dialogs.list(host, title.isEmpty() ? "会话操作" : title, new String[]{
                "重命名",
                pinned ? "取消置顶" : "置顶",
                archived ? "取消归档" : "归档",
                "导出 / 分享 Markdown",
                "删除"
        }, which -> {
            if (which == 0) {
                Dialogs.input(host, "重命名会话", title, text -> {
                    String v = text == null ? "" : text.trim();
                    if (v.isEmpty()) return;
                    host.bg(() -> {
                        try {
                            Map<String, Object> f = new LinkedHashMap<>();
                            f.put("title", v);
                            host.client.patchSession(id, f, host.profile);
                            host.ui.post(() -> {
                                host.loadSessions();
                                if (id.equals(host.session.sid)) host.profileView.setText(v);
                            });
                        } catch (Exception e) {
                            host.fail("重命名失败", e);
                        }
                    });
                });
            } else if (which == 1) {
                host.bg(() -> {
                    try {
                        Map<String, Object> f = new LinkedHashMap<>();
                        f.put("pinned", !pinned);
                        host.client.patchSession(id, f, host.profile);
                        host.ui.post(() -> {
                            // 立刻反映到界面上（hidden 会话在切片里查不到置顶状态，等刷新会看不到变化）
                            row.put("pinned", !pinned);
                            host.pinOverrides.put(id, !pinned);
                            host.pinOverrideUntil.put(id, System.currentTimeMillis() + 60000L);
                            host.renderDrawer();
                            host.ui.postDelayed(host::refreshChatList, 600);
                        });
                    } catch (Exception e) {
                        host.fail("置顶失败", e);
                    }
                });
            } else if (which == 2) {
                host.bg(() -> {
                    try {
                        Map<String, Object> f = new LinkedHashMap<>();
                        f.put("archived", !archived);
                        if (!archived) f.put("pinned", false);   // 置顶的会话归档后仍会留在列表，顺手取消置顶
                        host.client.patchSession(id, f, host.profile);
                        host.ui.post(() -> {
                            if (!archived) host.sessions.remove(row);   // 归档：列表里立刻拿掉，别等服务端刷新
                            host.renderDrawer();
                            host.ui.postDelayed(host::loadSessions, 500);
                            TdToast.show(host, archived ? "已取消归档" : "已归档");
                        });
                    } catch (Exception e) {
                        host.fail("归档失败", e);
                    }
                });
            } else if (which == 3) {
                export(id, title);
            } else if (which == 4) {
                Dialogs.message(host, "删除会话", "「" + (title.isEmpty() ? id : title) + "」将从列表中移除，不可恢复。",
                        new String[]{"删除", "取消"}, new Runnable[]{
                                () -> host.bg(() -> {
                                    try {
                                        host.client.deleteSession(id, host.profile);
                                        host.ui.post(() -> {
                                            if (id.equals(host.session.sid)) {
                                                host.session.sid = null;
                                                host.chatBox.removeAllViews();
                                                host.profileView.setText("Hermes");
                                                host.cards.outbox().clear();
                                                host.cards.outbox().render();
                                            }
                                            host.sessions.remove(row);
                                            host.renderDrawer();
                                            host.loadSessions();
                                            TdToast.show(host, "已删除");
                                        });
                                    } catch (Exception e) {
                                        host.fail("删除失败", e);
                                    }
                                }),
                                null
                        });
            }
        });
    }


}
