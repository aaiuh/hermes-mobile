/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.hermesmobile.core.HermesClient;

/**
 * 打开会话前的数据准备：历史消息、resume 状态、待处理审批/服务端反向请求。
 * 只做网络与协议整理，不碰界面；渲染与「打开哪一条」仍由宿主决定。
 */
final class SessionLoader {

    static final class Loaded {
        final List<Map<String, Object>> msgs;
        final Map<String, Object> resumed;
        final List<Map<String, Object>> pending;
        final boolean runningNow;
        final Long generation;
        final Object todoState;

        Loaded(List<Map<String, Object>> msgs, Map<String, Object> resumed,
               List<Map<String, Object>> pending, boolean runningNow,
               Long generation, Object todoState) {
            this.msgs = msgs;
            this.resumed = resumed;
            this.pending = pending;
            this.runningNow = runningNow;
            this.generation = generation;
            this.todoState = todoState;
        }

        boolean resumeOk() { return resumed != null; }
    }

    private final HermesClient client;

    SessionLoader(HermesClient client) {
        this.client = client;
    }

    Loaded load(String sid, String profile, int limit) throws Exception {
        List<Map<String, Object>> msgs = client.messages(sid, profile, limit);
        Map<String, Object> resumed = null;
        try {
            resumed = client.resume(sid, profile);
        } catch (Exception e) {
            HermesClient.log("resume 失败: " + e.getMessage());
        }
        final boolean resumeOk = resumed != null;
        final Object todoState = resumeOk ? resumed.get("todo_state") : null;
        final Object runningObj = resumeOk ? resumed.get("running") : null;
        final boolean runningNow = Boolean.TRUE.equals(runningObj)
                || "true".equalsIgnoreCase(String.valueOf(runningObj));
        final Long generation = resumeOk ? longOf(resumed.get("execution_generation")) : null;

        final List<Map<String, Object>> pending = new ArrayList<>();
        final Set<String> seenIds = new HashSet<>();
        final Set<String> seenCmds = new HashSet<>();
        final Map<String, Object> promptGen = new HashMap<>();
        for (Object o : MainActivity.JsonList.of(resumeOk ? resumed.get("prompts") : null)) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> pr = (Map<?, ?>) o;
            String pid = str(pr.get("prompt_id"), "");
            if (!pid.isEmpty() && pr.get("execution_generation") != null) {
                promptGen.put(pid, pr.get("execution_generation"));
            }
        }
        // ① REST：approval.pending 的 request_id 就是事件通道的 prompt_id
        try {
            Map<String, Object> p = client.pendingApprovals(sid, profile);
            for (Object o : MainActivity.JsonList.of(p.get("approvals"))) {
                if (!(o instanceof Map)) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> item = new HashMap<>((Map<String, Object>) o);
                String rid = str(item.get("request_id"), str(item.get("prompt_id"), ""));
                if (rid.isEmpty()) continue;
                item.put("request_id", rid);
                item.put("prompt_id", rid);
                if (item.get("execution_generation") == null && promptGen.containsKey(rid)) {
                    item.put("execution_generation", promptGen.get(rid));
                }
                if (item.get("kind") == null) item.put("kind", "command");
                pending.add(item);
                seenIds.add(rid);
                String cmd = str(item.get("command"), "");
                if (!cmd.isEmpty()) seenCmds.add(cmd);
            }
        } catch (Exception ignored) {
        }
        // ② resume.open_requests：srq-* 的服务端反向请求，用 result 帧回
        for (Object o : MainActivity.JsonList.of(resumeOk ? resumed.get("open_requests") : null)) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> e = (Map<?, ?>) o;
            Object method = e.get("method");
            if (method == null || !"approval".equals(String.valueOf(method))) continue;
            String rid = str(e.get("id"), "");
            if (rid.isEmpty() || seenIds.contains(rid)) continue;
            Object ps = e.get("params");
            if (!(ps instanceof Map)) continue;
            @SuppressWarnings("unchecked")
            Map<String, Object> item = new HashMap<>((Map<String, Object>) ps);
            String pid = str(item.get("prompt_id"), "");
            if (!pid.isEmpty() && seenIds.contains(pid)) continue;
            String cmd = str(item.get("command"), "");
            if (!cmd.isEmpty() && seenCmds.contains(cmd)) continue;
            item.remove("prompt_id");
            item.put("request_id", rid);
            if (item.get("kind") == null) item.put("kind", "command");
            pending.add(item);
            seenIds.add(rid);
        }
        return new Loaded(msgs, resumed, pending, runningNow, generation, todoState);
    }

    private static String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }

    private static Long longOf(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try {
                return Long.parseLong((String) v);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
