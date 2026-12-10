/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import java.util.Map;

import app.hermesmobile.core.HermesClient;

/** WS 连接生命周期：握手、ready、断线退避与事件接线；不直接决定布局。 */
final class WsConnection {

    private final MainActivity host;
    private final WsEventRouter router;
    private boolean ready;
    private boolean connecting;
    private boolean retryScheduled;
    private long reconnectDelayMs = 4000L;
    private boolean everReady;

    WsConnection(MainActivity host, WsEventRouter router) {
        this.host = host;
        this.router = router;
    }

    boolean isReady() { return ready; }

    HermesClient.Events events() {
        return new HermesClient.Events() {
                    @Override
                    public void onReady(Map<String, Object> payload) {
                        ready = true;
                        connecting = false;
                        retryScheduled = false;
                        reconnectDelayMs = 4000L;   // 连上了就把退避归零
                        HermesClient.log("gateway.ready");
                        // 连接会续期 cookie：顺手把最新的一罐加密存下来，下次启动不必再解口令
                        host.bg(() -> SecureStore.saveCookies(host, host.client.exportCookies()));
                        host.ui.post(() -> {
                            host.connState = MainActivity.CONN_READY;
                            host.refreshStatus();
                            // 连上后才调得了 session.list(include_hidden)，补一次列表让条数与 WebApp 对齐
                            host.refreshChatList();
                            // 断线时攒下的队列，重连后接着发
                            if (!host.session.running) host.cards.outbox().flush();
                            // 断线补偿：重连后把断线期间的新消息补上（回合进行中不打断）
                            if (everReady && host.session.sid != null && !host.session.running) {
                                TdToast.show(host, "连接已恢复，正在同步…");
                                host.reloadCurrentSession();
                            }
                            everReady = true;
                        });
                        host.cards.approvals().pullPendingApprovals();
                        host.syncTurnState();   // 重连后把「停止」按钮校正回来
                    }

                    @Override
                    public void onSessionEvent(String sid, String type, Map<String, Object> payload) {
                        host.ui.post(() -> router.onSessionEvent(sid, type, payload));
                    }

                    @Override
                    public void onEvent(String type, Map<String, Object> payload) {
                        host.ui.post(() -> router.handle(type, payload));
                    }

                    @Override
                    public void onApproval(Object requestId, Map<String, Object> params) {
                        host.ui.post(() -> {
                            host.cards.approvals().addApprovalCard(requestId, params);
                            host.cards.approvals().ringApproval(requestId);
                        });
                    }

                    @Override
                    public void onClosed(int code, String reason) {
                        ready = false;
                        host.ui.post(() -> {
                            host.connState = MainActivity.CONN_DOWN;
                            host.session.running = false;
                            host.paintSendButton();
                        });
                        scheduleReconnect();
                    }

                    @Override
                    public void onError(Throwable error) {
                        ready = false;
                        host.ui.post(() -> {
                            host.connState = MainActivity.CONN_DOWN;
                            host.session.running = false;
                            host.paintSendButton();
                        });
                        scheduleReconnect();
                    }
                };
    }

    void connect() {
        if (connecting || ready) return;
        // Activity 因主题/字号重建时 WS 还活着：只换事件回调，不重新握手
        if (host.client != null && host.client.isConnected()) {
            ready = true;
            connecting = false;
            host.connState = MainActivity.CONN_READY;
            everReady = true;
            host.client.setEvents(events());
            host.ui.post(() -> {
                host.refreshStatus();
                // 重建时不要重拉列表：会话数据还在内存里，重拉只会让侧栏闪一下
                if (!host.isUiRebuild()) host.refreshChatList();
                host.cards.approvals().pullPendingApprovals();
                host.syncTurnState();
            });
            return;
        }
        connecting = true;
        host.bg(() -> {
            try {
                host.client.connect(events());
                if (!host.client.awaitReady(20000)) {
                    connecting = false;
                    host.ui.post(() -> host.setStatus("等不到网关就绪"));
                    scheduleReconnect();
                }
            } catch (Exception e) {
                connecting = false;
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                String shortMsg = msg.length() > 80 ? msg.substring(0, 80) : msg;
                host.ui.post(() -> {
                    host.setStatus("WS 失败：" + shortMsg);
                    TdToast.longShow(host, "WS 失败：" + shortMsg);
                });
                scheduleReconnect();
            }
        });
    }

    private void scheduleReconnect() {
        connecting = false;
        if (retryScheduled) return;
        retryScheduled = true;
        final long delay = reconnectDelayMs;
        // 退避：连不上时逐步拉长到 30s，避免服务器长时间不可用时空转耗电
        reconnectDelayMs = Math.min(30000L, reconnectDelayMs * 2);
        host.ui.postDelayed(() -> {
            retryScheduled = false;
            if (!ready && !host.isFinishing()) connect();
        }, delay);
    }


}
