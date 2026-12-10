/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.os.Handler;

import app.hermesmobile.core.HermesClient;

/**
 * Activity 销毁时的清理决策（原写在 MainActivity.onDestroy 里）。
 *
 * 关键点：连接**不随界面销毁而断开**。
 * 原来只要不是主题重建就 disconnect，导致切后台被系统回收时 socket 被掐掉，
 * 回前台必须重新握手——用户看到的是「切一下就要重连」。
 *
 * 现在的规则：只有真正结束页面（isFinishing）才断；其余情况只摘掉事件回调，
 * 让连接继续跟着进程活着，界面重建时直接复用。
 */
final class Teardown {

    private Teardown() {}

    /**
     * @param stopCards   停掉卡片自循环（思考/审批）；可为 null
     * @param ui          Handler，用于清空排队任务；可为 null
     * @param net         网络线程池，用于 shutdown；可为 null
     * @param client      网关客户端；可为 null
     * @param finishing   是否真正结束页面
     * @param changingConfigurations 是否因配置变化（主题/字号/系统设置）重建
     */
    static void run(Runnable stopCards, Handler ui,
                    java.util.concurrent.ExecutorService net,
                    HermesClient client, boolean finishing, boolean changingConfigurations) {
        if (stopCards != null) stopCards.run();
        if (ui != null) ui.removeCallbacksAndMessages(null);
        if (net != null) net.shutdownNow();
        if (client == null) return;
        try {
            // recreate() 时 isFinishing() 也是 true，但那是配置变化引起的重建，
            // 连接必须保留——否则切主题就会重新握手，用户看到的就是「刷新重连」。
            boolean keepConnection = changingConfigurations || !finishing;
            android.util.Log.i("HermesTheme", "teardown finishing=" + finishing
                    + " changingConfig=" + changingConfigurations + " keep=" + keepConnection);
            if (!keepConnection) {
                client.disconnect();
            } else {
                // 界面没了但连接留着：摘掉回调，避免向已销毁的 Activity 派发
                client.setEvents(null);
            }
        } catch (Exception ignored) {
            // 清理失败不影响进程退出
        }
    }
}
