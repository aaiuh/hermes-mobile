/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.content.SharedPreferences;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.hermesmobile.core.HermesClient;

import static app.hermesmobile.MainActivity.boolOf;
import static app.hermesmobile.MainActivity.num;
import static app.hermesmobile.MainActivity.str;

/** 启动/切 bot 后打开哪条会话：上次会话 → Bot Chat → 置顶/最近 → 占位新建。 */
final class SessionStartController {

    private final MainActivity host;

    SessionStartController(MainActivity host) {
        this.host = host;
    }

    /** 启动后第一次拿到会话列表：回到上次那个会话（不在列表里就按 id 取详情，都没有才新建）。
     *  关键：列表还没合并过（WS 未就绪 / session.list 失败）时先别下结论 —— 冷启动时侧栏切片
     *  里没有 bot 自身的隐藏会话，这时候"找不到"就新建，会凭空多出一个 gui 会话。 */
    void autoOpenLast() {
        if (host.autoOpened) return;
        if (!host.chatsMerged && !host.wsReady()
                && android.os.SystemClock.elapsedRealtime() - host.startedAtMs < MainActivity.STARTUP_WAIT_MS) {
            host.setStatus("连接中…");
            return;                       // 等 gateway.ready 后的 refreshChatList 再决定
        }
        host.autoOpened = true;
        final String prof = host.profile;
        final String want = rememberedSid(prof);
        if (!want.isEmpty() && !inSessions(want)) {
            // 上次那条不在列表里（隐藏的 bot 会话就是这样）：按 id 直接取详情恢复，别新建
            host.bg(() -> {
                Map<String, Object> meta = null;
                boolean gone = false;
                try {
                    meta = host.client.sessionMeta(want, prof);
                } catch (Exception e) {
                    String why = e.getMessage() == null ? "" : e.getMessage();
                    gone = why.contains("404");   // 只有 404 才算会话没了；网络错误不能清记忆
                    HermesClient.log("恢复上次会话失败: " + why);
                }
                final Map<String, Object> row;
                if (meta != null && meta.get("last_active_at") == null
                        && meta.get("last_activity_at") != null) {
                    Map<String, Object> copy = new LinkedHashMap<>(meta);
                    copy.put("last_active_at", meta.get("last_activity_at"));
                    row = copy;      // 单会话详情不带 last_active_at，补上时间列才不会空着
                } else {
                    row = meta;
                }
                final boolean goneFinal = gone;
                host.ui.post(() -> {
                    if (row != null && !boolOf(row.get("archived")) && prof.equals(host.profile)) {
                        // hidden 会话（Bot Chat）属于 agent 行，不再补进会话列表；普通会话照旧补回（带置顶标记）
                        if (!boolOf(row.get("hidden"))) {
                            host.sessions.add(0, row);
                            host.renderDrawer();
                        }
                        host.openSession(row);
                    } else {
                        if (goneFinal) forgetLastSid(prof);
                        host.openForCurrentProfile();
                    }
                });
            });
            return;
        }
        host.openForCurrentProfile();
    }

    /** 某个 bot 上次打开的会话 id（旧版本只有一份全局 last_sid，按 last_profile 兜底）。 */
    private String rememberedSid(String prof) {
        SharedPreferences sp = host.getSharedPreferences(LoginActivity.PREFS, android.content.Context.MODE_PRIVATE);
        String sid = sp.getString("last_sid_" + prof, "");
        if (sid.isEmpty()) {
            String p = sp.getString("last_profile", "");
            if (prof.equals(p)) sid = sp.getString("last_sid", "");
        }
        return sid;
    }

    private void forgetLastSid(String prof) {
        host.getSharedPreferences(LoginActivity.PREFS, android.content.Context.MODE_PRIVATE).edit()
                .remove("last_sid_" + prof).apply();
    }

    private boolean inSessions(String sid) {
        for (Map<String, Object> r : host.sessions) {
            if (sid.equals(str(r.get("session_id"), str(r.get("id"), "")))) return true;
        }
        return false;
    }

    /** 列表刷新后打开会话：上次打开的那条 → 列表最近一条 → 确认真没有才新建。
     *  列表还没合并过就挂起，等 gateway.ready 的 refreshChatList 再决定（避免盲建会话）。 */
    void openForCurrentProfile() {
        String want = rememberedSid(host.profile);
        if (!want.isEmpty() && inSessions(want)) {
            for (Map<String, Object> r : host.sessions) {
                if (want.equals(str(r.get("session_id"), str(r.get("id"), "")))) {
                    host.openSession(r);
                    return;
                }
            }
        }
        // bot 的规范会话（标题固定 "Bot Chat"，服务端建、默认隐藏）：WebApp 默认就停在它上面
        openBotChatOrFallback();
        return;
    }

    /** agent 行语义：点 bot = 进它的 Bot Chat（切换 bot 后直接走这里）。 */
    void openBotChat() {
        openBotChatOrFallback();
    }

    /** 名册上的 canonical_session：新版 WebApp 用的 Bot Chat 权威入口（REST 不下发）。 */
    private Map<String, Object> canonicalRow(String prof) {
        for (Map<String, Object> p : host.profiles) {
            String pid = str(p.get("name"), str(p.get("id"), ""));
            if (!prof.equals(pid)) continue;
            Object cs = p.get("canonical_session");
            if (!(cs instanceof Map)) return null;
            Map<?, ?> c = (Map<?, ?>) cs;
            String id = str(c.get("resolved_id"), "");
            if (id.isEmpty()) id = str(c.get("id"), "");
            if (id.isEmpty()) return null;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", id);
            row.put("title", str(c.get("title"), "Bot Chat"));
            row.put("preview", str(c.get("preview"), ""));
            row.put("last_active_at", c.containsKey("last_active") ? c.get("last_active") : c.get("last_active_at"));
            row.put("message_count", c.get("message_count"));
            row.put("hidden", true);
            row.put("source", "local");
            return row;
        }
        return null;
    }

    /** 先按「名册 canonical_session」或标题查 bot 的规范会话（Bot Chat），找不到再按 置顶 → 最近 → 占位新建 退化。
     *  Bot Chat 属于 agent 行，不再塞进会话列表（新版 WebApp 同样把 hidden 行过滤掉）。 */
    private void openBotChatOrFallback() {
        final String prof = host.profile;
        if (!host.wsReady()) {
            // 查 Bot Chat 需要 WS；没连上就先挂着，等 gateway.ready 后再决定
            if (android.os.SystemClock.elapsedRealtime() - host.startedAtMs < MainActivity.PLACEHOLDER_WAIT_MS) {
                host.pendingProfileOpen = host.profile;
                host.setStatus("连接中…");
                return;
            }
        }
        final Map<String, Object> canonical = canonicalRow(prof);   // 在 UI 线程读 profiles，避免后台线程读列表
        host.bg(() -> {
            Map<String, Object> found = canonical;
            if (found == null) {
                try {
                    List<Map<String, Object>> rows = host.client.sessionByTitle("Bot Chat", prof);
                    if (!rows.isEmpty()) {
                        found = rows.get(0);
                        // session.list 的行不带 pinned/archived；不查详情就拿不到归档态
                        String id = str(found.get("id"), str(found.get("session_id"), ""));
                        try {
                            Map<String, Object> meta = host.client.sessionMeta(id, prof);
                            for (String k : new String[]{"pinned", "archived", "hidden", "last_read_at", "last_activity_at"}) {
                                if (meta.get(k) != null) found.put(k, meta.get(k));
                            }
                        } catch (Exception metaError) {
                            HermesClient.log("补 Bot Chat 详情失败: " + metaError.getMessage());
                        }
                    }
                } catch (Exception e) {
                    HermesClient.log("查找 Bot Chat 失败: " + e.getMessage());
                }
            }
            final Map<String, Object> botChat = found;
            host.ui.post(() -> {
                if (!prof.equals(host.profile)) return;      // 期间切了 bot，放弃这次结果
                if (botChat != null && !boolOf(botChat.get("archived"))) {
                    Map<String, Object> row = new LinkedHashMap<>(botChat);
                    if (row.get("last_active_at") == null && row.get("last_activity_at") != null) {
                        row.put("last_active_at", row.get("last_activity_at"));
                    }
                    host.openSession(row);
                    return;
                }
                fallbackOpen();
            });
        });
    }

    /** Bot Chat 不存在时的退化：置顶 → 最近一条 → 等合并 → 占位新建。 */
    private void fallbackOpen() {
        for (Map<String, Object> r : host.sessions) {
            if (boolOf(r.get("pinned"))) {
                host.openSession(r);
                return;
            }
        }
        // 优先有内容的会话：空的（之前误建的空会话）不该被当成"最近一条"打开
        for (Map<String, Object> r : host.sessions) {
            if (num(r.get("message_count")) > 0) {
                host.openSession(r);
                return;
            }
        }
        if (!host.sessions.isEmpty()) {
            host.openSession(host.sessions.get(0));
            return;
        }
        // 列表还没合并（拿不到 hidden 会话）就先别建：等 gateway.ready 后的合并结果
        if (!host.chatsMerged
                && android.os.SystemClock.elapsedRealtime() - host.startedAtMs < MainActivity.PLACEHOLDER_WAIT_MS) {
            host.pendingProfileOpen = host.profile;
            host.setStatus("连接中…");
            return;
        }
        newChatAsPlaceholder();
    }

    /** 列表没到位时先占位新建：合并完成后会换成真正的会话来打开。 */
    private void newChatAsPlaceholder() {
        host.openedPlaceholder = true;
        // 冷启动占位不能弹「选 bot / 选模型」：直接用当前 bot 建，合并完成后再换成真正的会话
        host.createNewChat(host.profile, null, null);
    }


}
