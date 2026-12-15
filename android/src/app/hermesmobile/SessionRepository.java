/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.hermesmobile.core.HermesClient;

/**
 * 会话列表数据源：侧栏切片 + session.list(include_hidden) 合并，补齐置顶/未读/归档字段。
 * 只负责取数与合并，不碰界面和「打开哪一条」的决策。
 */
final class SessionRepository {

    static final class Data {
        final List<Map<String, Object>> recents;
        final List<Map<String, Object>> cron;
        final List<Map<String, Object>> archived;
        final List<Map<String, Object>> messaging;
        final boolean merged;

        Data(List<Map<String, Object>> recents, List<Map<String, Object>> cron,
             List<Map<String, Object>> archived, List<Map<String, Object>> messaging,
             boolean merged) {
            this.recents = recents;
            this.cron = cron;
            this.archived = archived;
            this.messaging = messaging;
            this.merged = merged;
        }
    }

    private final HermesClient client;

    SessionRepository(HermesClient client) {
        this.client = client;
    }

    Data load(String profile, boolean wsReady) throws java.io.IOException {
        Map<String, List<Map<String, Object>>> sl = client.sidebar(profile, 80);
        List<Map<String, Object>> recents = fetchChats(profile, wsReady, sl.get("recents"));
        return new Data(recents, loadCronJobs(profile), loadArchived(profile),
                sl.get("messaging"), chatsMerged);
    }

    private boolean chatsMerged;

    private List<Map<String, Object>> fetchChats(String profile, boolean wsReady,
                                                  List<Map<String, Object>> recents) {
        List<Map<String, Object>> base = recents == null ? new ArrayList<>() : recents;
        if (!wsReady) {
            chatsMerged = false;
            return new ArrayList<>(base);
        }
        try {
            // 新版 WebApp 的会话列表过滤 hidden：Bot Chat 这类 hidden 会话属于 agent 行、
            // 不再作为普通会话出现，所以这里也不合并 hidden 行（之前 include_hidden=true
            // 会把 Bot Chat 当成一条普通会话塞进侧栏）。
            List<Map<String, Object>> all = client.sessionList(profile, false, 200);
            Map<String, Map<String, Object>> byId = new java.util.HashMap<>();
            for (Map<String, Object> r : base) byId.put(str(r.get("session_id"), str(r.get("id"), "")), r);
            List<Map<String, Object>> merged = new ArrayList<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (Map<String, Object> r : all) {
                String id = str(r.get("session_id"), str(r.get("id"), ""));
                if (id.isEmpty() || !seen.add(id)) continue;
                Map<String, Object> row = new LinkedHashMap<>(r);
                Map<String, Object> ref = byId.get(id);
                Object ts = (ref != null && ref.get("last_active_at") != null)
                        ? ref.get("last_active_at") : r.get("started_at");
                row.put("last_active_at", ts);
                if (ref != null) {
                    row.put("pinned", boolOf(ref.get("pinned")));
                    if (ref.get("unread") != null) row.put("unread", ref.get("unread"));
                }
                // 注意：不要在这里把 pinned 缺省成 false。session.list 的行不带 pinned，
                // 而侧栏 recents 常常是空的（例如只有 hidden 会话或刚清过列表），
                // 一旦提前写成 false，下面 sessionMeta 补 pinned 的判断就会被绕过，
                // 表现为「置顶了但侧栏不显示图钉、也不排到最前」。
                merged.add(row);
            }
            for (Map<String, Object> r : base) {
                String id = str(r.get("session_id"), str(r.get("id"), ""));
                if (!seen.add(id)) continue;
                merged.add(r);
            }
            int missing = 0;
            for (Map<String, Object> r : merged) {
                if (!byId.containsKey(str(r.get("session_id"), str(r.get("id"), "")))) missing++;
            }
            if (missing > 0 && missing <= 20) {
                List<Map<String, Object>> archived = new ArrayList<>();
                for (Map<String, Object> r : merged) {
                    String id = str(r.get("session_id"), str(r.get("id"), ""));
                    if (byId.containsKey(id)) continue;
                    try {
                        Map<String, Object> meta = client.sessionMeta(id, profile);
                        if (meta.get("pinned") != null) r.put("pinned", boolOf(meta.get("pinned")));
                        if (meta.get("unread") != null) r.put("unread", meta.get("unread"));
                        if (meta.get("last_read_at") != null) r.put("last_read_at", meta.get("last_read_at"));
                        if (meta.get("last_activity_at") != null) r.put("last_activity_at", meta.get("last_activity_at"));
                        if (boolOf(meta.get("archived"))) archived.add(r);
                    } catch (Exception ignored) {
                        // 单条详情失败不影响整份列表
                    }
                }
                merged.removeAll(archived);
            }
            // 兜底：补齐后仍然没有 pinned 的行（会话数超过 20 条没走 meta，或详情请求失败）
            // 统一当作未置顶，避免渲染层拿到 null。
            for (Map<String, Object> r : merged) {
                if (r.get("pinned") == null) r.put("pinned", false);
            }
            chatsMerged = true;
            return merged;
        } catch (Exception e) {
            chatsMerged = false;
            return new ArrayList<>(base);
        }
    }

    private List<Map<String, Object>> loadArchived(String profile) {
        try {
            return client.sessionsArchived(profile, 50);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private List<Map<String, Object>> loadCronJobs(String profile) {
        try {
            return client.cronJobs(profile);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }

    private static boolean boolOf(Object o) {
        // 网关的 pinned/archived/hidden/unread 是 0/1 的整数（JSON 里解析成 Long），
        // 不是布尔也不是字符串 "true"。只认 Boolean/"true" 会把「已置顶」判成未置顶，
        // 表现为侧栏不显示图钉、也不排到最前。
        if (o instanceof Boolean) return (Boolean) o;
        if (o instanceof Number) return ((Number) o).intValue() != 0;
        return "true".equalsIgnoreCase(String.valueOf(o));
    }
}
