/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Application;

import app.hermesmobile.core.HermesClient;

/** Application 作用域的客户端容器：替代 MainActivity 的静态 shared 单例。 */
public final class HermesApp extends Application {

    private HermesClient client;

    /**
     * 跨 Activity 重建共享的列表数据。
     *
     * 切主题/字号会 recreate()，MainActivity 的实例字段会被清空。
     * 这些列表（会话、定时任务、已归档、消息平台、bot 目录）是网关数据，
     * 重建后没必要重拉——放在 Application 里让新实例直接复用，
     * 侧栏就不会「清空再出现」。
     */
    final java.util.List<java.util.Map<String, Object>> sessions = new java.util.ArrayList<>();
    final java.util.List<java.util.Map<String, Object>> cronJobs = new java.util.ArrayList<>();
    final java.util.List<java.util.Map<String, Object>> archivedSessions = new java.util.ArrayList<>();
    final java.util.List<java.util.Map<String, Object>> msgSessions = new java.util.ArrayList<>();
    final java.util.List<java.util.Map<String, Object>> profiles = new java.util.ArrayList<>();
    /** 跨 bot 的置顶会话（Pinned 段，重建后也不用重拉）。 */
    final java.util.List<java.util.Map<String, Object>> pinnedGlobal = new java.util.ArrayList<>();
    /**
     * 当前会话的身份状态。
     *
     * 也要跨重建保留：recreate 后如果 sid 丢了，界面会退回「未选择会话」，
     * 用户看到的就是「切个主题会话没了」。
     */
    final app.hermesmobile.SessionState session = new app.hermesmobile.SessionState();
    /** 这些数据是否已经从网关拉到过（重建时据此决定要不要重拉）。 */
    boolean dataLoaded;
    /**
     * 上次加载的完整历史（消息 + resume 结果 + 待处理卡）。
     *
     * 切主题只该换颜色，不该重新拉历史。把这份数据留着，
     * 重建后直接重绘，用户就看不到「聊天区空掉再慢慢填」。
     */
    SessionLoader.Loaded lastLoaded;
    /** lastLoaded 属于哪个会话。 */
    String lastLoadedSid;

    public HermesClient client() {
        return client;
    }

    public void setClient(HermesClient client) {
        this.client = client;
    }
}
