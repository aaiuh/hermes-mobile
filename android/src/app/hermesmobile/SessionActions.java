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

/** 会话长按菜单；只做动作，不参与列表渲染。 */
final class SessionActions {

    private final MainActivity host;

    SessionActions(MainActivity host) {
        this.host = host;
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

    /** 长按会话行：重命名 / 置顶 / 归档 / 删除。 */
    void sessionMenu(final Map<String, Object> row) {
        final String id = str(row.get("session_id"), str(row.get("id"), ""));
        if (id.isEmpty()) return;
        final String title = str(row.get("title"), "");
        final boolean pinned = boolOf(row.get("pinned"));
        final boolean archived = boolOf(row.get("archived"));
        // 跨 bot 的置顶行带 profile；不能拿当前 bot 去删/改它，否则服务端找不到。
        final String targetProfile = str(row.get("profile"), host.profile);
        Dialogs.list(host, title.isEmpty() ? "会话操作" : title, new String[]{
                "重命名",
                pinned ? "取消置顶" : "置顶",
                archived ? "取消归档" : "归档",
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
                            host.client.patchSession(id, f, targetProfile);
                            host.ui.post(() -> {
                                row.put("title", v);
                                host.loadSessions();
                                if (id.equals(host.session.sid)) host.paintProfileChip();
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
                        host.client.patchSession(id, f, targetProfile);
                        host.ui.post(() -> {
                            // 立刻反映到界面上（hidden 会话在切片里查不到置顶状态，等刷新会看不到变化）
                            row.put("pinned", !pinned);
                            if (pinned) host.pinnedGlobal.remove(row);   // 取消置顶：跨 bot 置顶段立即拿掉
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
                        host.client.patchSession(id, f, targetProfile);
                        host.ui.post(() -> {
                            if (!archived) {
                                host.sessions.remove(row);   // 归档：列表里立刻拿掉，别等服务端刷新
                                host.pinnedGlobal.remove(row);
                            }
                            host.renderDrawer();
                            host.ui.postDelayed(host::loadSessions, 500);
                            TdToast.show(host, archived ? "已取消归档" : "已归档");
                        });
                    } catch (Exception e) {
                        host.fail("归档失败", e);
                    }
                });
            } else if (which == 3) {
                Dialogs.message(host, "删除会话", "「" + (title.isEmpty() ? id : title) + "」将从列表中移除，不可恢复。",
                        new String[]{"删除", "取消"}, new Runnable[]{
                                () -> host.bg(() -> {
                                    try {
                                        host.client.deleteSession(id, targetProfile);
                                        host.ui.post(() -> {
                                            if (id.equals(host.session.sid)) {
                                                host.session.sid = null;
                                                host.session.row = null;
                                                host.chatBox.removeAllViews();
                                                host.paintProfileChip();
                                                host.cards.outbox().clear();
                                                host.cards.outbox().render();
                                            }
                                            host.sessions.remove(row);
                                            host.pinnedGlobal.remove(row);   // 跨 bot 置顶段也立刻拿掉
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
