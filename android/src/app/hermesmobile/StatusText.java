/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

/**
 * 顶栏状态文案与圆点颜色的决策逻辑。
 *
 * 原来这段嵌在 MainActivity.refreshStatus() 里，和 View 操作混在一起，
 * 也没法单测。抽成纯函数后，优先级顺序（连接态 > 审批 > 回答 > 活动 > 停止 > 空闲）
 * 有唯一来源，且能离线验证——用户看到的「已连接/空闲」到底是哪一档，由这里决定。
 */
final class StatusText {

    /** 状态档位。 */
    enum Level {
        CONNECTING,
        DISCONNECTED,
        NO_SESSION,
        PENDING_APPROVAL,
        PENDING_CLARIFY,
        RUNNING,
        JUST_STOPPED,
        IDLE,
    }

    private StatusText() {}

    /**
     * 按优先级判定当前档位。高优先级覆盖低优先级：
     * 连接中 / 未连接 > 待审批 > 待回答 > 活动中 > 已停止（5 秒内）> 空闲 / 未选择会话
     *
     * @param connReady     连接是否就绪
     * @param connDown      连接是否断开
     * @param hasSession    是否有当前会话
     * @param pendingApproval 有待审批卡片
     * @param pendingClarify  有待回答的问题
     * @param running       回合是否进行中
     * @param justStoppedMs 距离停止过了多久（毫秒）；<=0 表示没有刚停止
     */
    static Level resolve(boolean connReady, boolean connDown, boolean hasSession,
                         boolean pendingApproval, boolean pendingClarify,
                         boolean running, long justStoppedMs) {
        if (!connReady && !connDown) return Level.CONNECTING;
        if (connDown) return Level.DISCONNECTED;
        if (!hasSession) return Level.NO_SESSION;
        if (pendingApproval) return Level.PENDING_APPROVAL;
        if (pendingClarify) return Level.PENDING_CLARIFY;
        if (running) return Level.RUNNING;
        if (justStoppedMs > 0 && justStoppedMs < 5000) return Level.JUST_STOPPED;
        return Level.IDLE;
    }

    /** 档位对应的文案。 */
    static String label(Level level) {
        switch (level) {
            case CONNECTING: return "连接中…";
            case DISCONNECTED: return "未连接 · 重连中";
            case NO_SESSION: return "未选择会话";
            case PENDING_APPROVAL: return "待审批";
            case PENDING_CLARIFY: return "待回答";
            case RUNNING: return "活动中";
            case JUST_STOPPED: return "已停止";
            case IDLE:
            default: return "空闲";
        }
    }

    /** 是否需要用强调色（提醒用户有事要处理）。 */
    static boolean isEmphasized(Level level) {
        return level == Level.PENDING_APPROVAL
                || level == Level.PENDING_CLARIFY
                || level == Level.RUNNING;
    }

    /**
     * 状态圆点颜色：
     * 已连接 / 空闲 = 绿，连接中 / 重连 / 停止 = 橙，其余（错误、等待）= 红。
     */
    static int dotColor(String statusText) {
        switch (dotTier(statusText)) {
            case "GOOD": return TdUi.SUCCESS;
            case "WARN": return TdUi.WARNING;
            default: return TdUi.ERROR;
        }
    }

    /** 圆点颜色的分档（拆出来便于离线测试，不受 android.graphics.Color 影响）。 */
    static String dotTier(String statusText) {
        if (statusText == null) return "BAD";
        if (statusText.contains("已连接") || statusText.contains("空闲")) return "GOOD";
        if (statusText.contains("连接") || statusText.contains("重连")
                || statusText.contains("停止")) return "WARN";
        return "BAD";
    }
}
