/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import java.util.Map;

/**
 * 回合状态同步：用 session.resume 的真实结果校正「停止 / 发送」按钮与执行世代。
 *
 * 从 MainActivity 抽出来的原因：这段是纯状态校正逻辑（远程调用 + 写回 session），
 * 和界面没有直接关系，搬走后 MainActivity 少一段异步回调嵌套。
 *
 * 后台回来时 WS 可能刚断，第一次 resume 会失败；这里带一次延迟重试，
 * 否则「停止」按钮会错误地退化成「发送」。
 */
final class TurnSyncController {

    interface Host {
        /** 后台线程执行。 */
        void bg(Runnable task);

        /** 主线程执行。 */
        void ui(Runnable task);

        /** 延迟执行（主线程）。 */
        void uiDelayed(Runnable task, long delayMs);

        app.hermesmobile.core.HermesClient client();

        String currentSid();

        String profile();

        /** 写回解析出的运行状态与世代。 */
        void applyTurnState(boolean running, Long generation);

        /** 重绘发送/停止按钮。 */
        void paintSendButton();

        /** 界面是否已结束。 */
        boolean isFinishing();
    }

    private final Host host;
    private boolean retried;

    TurnSyncController(Host host) {
        this.host = host;
    }

    void sync() {
        final String sid = host.currentSid();
        final String prof = host.profile();
        if (sid == null) return;

        host.bg(() -> {
            try {
                Map<String, Object> r = host.client().resume(sid, prof);
                boolean running = ContentFormat.boolOf(r == null ? null : r.get("running"));
                Long gen = r == null ? null : ContentFormat.longOf(r.get("execution_generation"));
                host.ui(() -> {
                    retried = false;
                    host.applyTurnState(running, gen);
                    host.paintSendButton();
                });
            } catch (Exception e) {
                app.hermesmobile.core.HermesClient.log("回合状态同步失败: " + e.getMessage());
                // 只重试一次，避免网络一直不通时无限循环
                if (!retried && !host.isFinishing()) {
                    retried = true;
                    host.uiDelayed(this::sync, 2000);
                }
            }
        });
    }

    /**
     * 读当前回合的世代（不同内核版本字段名不同：execution_generation / runtime_generation）。
     * 中断时要带上它，否则会 stale_generation。
     */
    static Long generationOf(app.hermesmobile.core.HermesClient client, String sid, String prof) {
        if (client == null || sid == null) return null;
        try {
            java.util.Map<String, Object> r = client.resume(sid, prof);
            Long g = ContentFormat.longOf(r.get("execution_generation"));
            if (g == null) g = ContentFormat.longOf(r.get("runtime_generation"));
            return g;
        } catch (Exception e) {
            return null;
        }
    }
}
