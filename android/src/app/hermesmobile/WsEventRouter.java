/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import java.util.Map;

import app.hermesmobile.core.HermesClient;

/**
 * WS 事件路由：决定「当前会话 / 别的会话 / 全局」怎么分流，再把单条事件交给
 * 对应的处理器。流式文本、会话列表、统计仍由宿主实现，路由本身不做布局。
 */
final class WsEventRouter {

    interface Host {
        String currentSid();
        void beginRound(Object generation);
        void appendDelta(String delta);
        void appendThinking(String chunk);
        void finishRound(String full);
        boolean showReasoning();
        void setTurnRunning(boolean running);
        void paintSendButton();
        void loadSessions();
        void refreshStats();
        void applyStats(Map<String, Object> stats);
        void markReadCurrent();
        void setStatus(String text);
        void scheduleSidebarRefresh();
    }

    private final CardHost cards;
    private final Host host;

    WsEventRouter(CardHost cards, Host host) {
        this.cards = cards;
        this.host = host;
    }

    /** 会话事件：先做串台过滤，再按类型分发。调用方保证在 UI 线程。 */
    void onSessionEvent(String sid, String type, Map<String, Object> payload) {
        boolean global = "gateway.ready".equals(type)
                || "sessions.changed".equals(type)
                || "platforms.changed".equals(type);
        if ("sessions.changed".equals(type)) host.scheduleSidebarRefresh();
        if (!global) {
            boolean otherSession = host.currentSid() == null
                    || (sid != null && !sid.equals(host.currentSid()));
            if (otherSession) {
                // 别的会话的审批不画卡片，改走跨会话弹窗；其余活动只刷侧栏
                if ("approval.request".equals(type) && sid != null) {
                    cards.approvals().cross().enqueue(sid, payload);
                }
                if ("message.start".equals(type) || "message.complete".equals(type)
                        || "session.info".equals(type)) {
                    host.scheduleSidebarRefresh();
                }
                return;
            }
        }
        handle(type, payload);
    }

    /** 不带会话标识的全局事件（兼容老探针的 onEvent 通道）。 */
    void handle(String type, Map<String, Object> payload) {
        String sid = str(payload.get("session_id"), "");
        if (!"message.delta".equals(type) && !"thinking.delta".equals(type)
                && !"reasoning.delta".equals(type)) {
            HermesClient.log("evt " + type + (sid.isEmpty() ? "" : " @" + (sid.length() > 8 ? sid.substring(0, 8) : sid)));
        }
        if (!sid.isEmpty() && host.currentSid() != null && !sid.equals(host.currentSid())) return;

        switch (type) {
            case "message.start":
                host.beginRound(payload.get("execution_generation"));
                break;
            case "message.delta":
                host.appendDelta(str(payload.get("text"), ""));
                break;
            case "reasoning.delta":
            case "thinking.delta":
                if (host.showReasoning()) host.appendThinking(str(payload.get("text"), ""));
                break;
            case "message.complete":
                host.finishRound(str(payload.get("text"), ""));
                break;
            case "todo.updated":
                cards.renderTodos(CardHost.mapsOf(payload.get("todos")),
                        CardHost.intOf(payload.get("revision"), cards.todoRevision()));
                break;
            case "session.usage":
                host.applyStats(payload);
                break;
            case "clarify.request":
                cards.approvals().clarify().add(payload);
                host.setStatus("等你回答");
                break;
            case "clarify.settled": {
                String pid = str(payload.get("prompt_id"), "");
                if (!pid.isEmpty()) cards.approvals().clarify().remove(pid);
                break;
            }
            case "approval.request": {
                Map<String, Object> p = new java.util.LinkedHashMap<>();
                Object promptId = payload.get("prompt_id");
                p.put("request_id", promptId);
                p.put("prompt_id", promptId);
                p.put("execution_generation", payload.get("execution_generation"));
                p.put("kind", "command");
                p.put("command", payload.get("command"));
                p.put("description", payload.get("description"));
                p.put("choices", payload.get("choices"));
                cards.approvals().addApprovalCard(promptId, p);
                cards.approvals().ringApproval(promptId);
                host.setStatus("等你审批 · " + str(payload.get("command"), ""));
                break;
            }
            default:
                break;
        }
    }

    private static String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }
}
