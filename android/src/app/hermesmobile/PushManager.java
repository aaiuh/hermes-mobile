/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 推送通知的客户端侧。
 *
 * 链路：App 配对网关 → 轮询 /pending → 拉取到事件就用 Notifier 发系统通知。
 * 之所以是轮询而不是真正的服务端推送：网关插件把事件放进中继队列，
 * App 端拿到的是「待办」，没有长连接通道；轮询间隔跟着 App 是否在前台变化。
 *
 * 未配对、插件未安装、网关版本不支持时全部静默降级——绝不能因为推送而影响主流程。
 */
final class PushManager {

    interface Host {
        Context context();

        app.hermesmobile.core.HermesClient client();

        void bg(Runnable task);

        void ui(Runnable task);

        boolean isForeground();
    }

    /** 门户地址：网关插件默认指向 Nous 官方中继。 */
    static final String DEFAULT_RELAY = "https://portal.nousresearch.com/agents";

    private final Host host;
    /** 是否在前台：前台时不发通知（用户正看着，没必要再弹）。 */
    private volatile boolean running;
    private String deviceId;
    private String token;
    /**
     * 连续鉴权失败次数。
     *
     * 网关的 /devices/{id}/pending 需要设备级鉴权，协议尚未公开（实测三种头都是 401）。
     * 不支持就干脆停掉轮询：每 25 秒打一次 401 既没意义，又白白消耗网关。
     */
    private int authFailures;

    PushManager(Host host) {
        this.host = host;
    }

    private SharedPreferences prefs() {
        return host.context().getSharedPreferences(PrefKeys.LOGIN_PREFS, Context.MODE_PRIVATE);
    }

    /** 是否已配对（本地有 install_id）。 */
    boolean isPaired() {
        String id = prefs().getString(KEY_INSTALL_ID, "");
        return id != null && !id.isEmpty();
    }

    String installId() {
        return prefs().getString(KEY_INSTALL_ID, "");
    }

    /**
     * 完成配对：调网关 /pair 拿 install_key，再注册本机为设备。
     *
     * @param relayUrl 可为空，默认 Nous 门户
     * @return 失败原因；成功返回 null
     */
    String pair(String relayUrl) {
        try {
            String relay = (relayUrl == null || relayUrl.trim().isEmpty())
                    ? DEFAULT_RELAY : relayUrl.trim();
            Map<String, Object> out = host.client().connectorPair(relay);
            String installId = ContentFormat.str(out.get("install_id"), "");
            String installKey = ContentFormat.str(out.get("install_key"), "");
            if (installId.isEmpty()) return "网关没有返回 install_id";
            // install_key 是设备令牌；它至少在 32 字符以上才符合网关校验
            String tok = installKey.length() >= 32 ? installKey : padToken(installKey, installId);

            // 设备 id 用 install_id，稳定且能跨重装识别同一台
            host.client().connectorRegisterDevice(installId, deviceName(), tok,
                    new ArrayList<>(), new LinkedHashMap<>());
            prefs().edit()
                    .putString(KEY_INSTALL_ID, installId)
                    .putString(KEY_TOKEN, tok)
                    .putString(KEY_RELAY, relay)
                    .putBoolean(KEY_ENABLED, true)
                    .apply();
            deviceId = installId;
            token = tok;
            return null;
        } catch (Exception e) {
            return e.getMessage() == null ? "配对失败" : e.getMessage();
        }
    }

    /** 解除配对并停止轮询。 */
    void unpair() {
        stop();
        try {
            host.client().connectorUnpair();
        } catch (Exception ignored) {
        }
        prefs().edit()
                .remove(KEY_INSTALL_ID).remove(KEY_TOKEN)
                .putBoolean(KEY_ENABLED, false)
                .apply();
        deviceId = null;
        token = null;
    }

    boolean isEnabled() {
        return prefs().getBoolean(KEY_ENABLED, true) && isPaired();
    }

    /**
     * 与网关核对一次配对状态，本地与网关不一致时以网关为准。
     *
     * 场景：网关侧解除配对（换机器、重置），但 App 本地还留着 install_id，
     * 会一直显示「已配对」并反复请求，表现为一轮轮 401。这里做一次纠偏。
     */
    void reconcile() {
        // 必须在后台线程：主线程发网络请求会抛 NetworkOnMainThreadException
        host.bg(this::reconcileSync);
    }

    private void reconcileSync() {
        if (!isPaired()) return;
        try {
            Map<String, Object> st = host.client().connectorPairState();
            boolean paired = ContentFormat.boolOf(st.get("paired"));
            d("reconcile: 网关 paired=" + paired + " 本地 paired=" + isPaired());
            if (!paired) {
                d("网关已解除配对，清理本地状态");
                prefs().edit().remove(KEY_INSTALL_ID).remove(KEY_TOKEN).apply();
                deviceId = null;
                token = null;
                stop();
            }
        } catch (Exception e) {
            d("reconcile 失败: " + e.getClass().getSimpleName() + " / " + e.getMessage());
        }
    }

    void setEnabled(boolean enabled) {
        prefs().edit().putBoolean(KEY_ENABLED, enabled).apply();
        if (!enabled) stop();
    }

    /** 开始轮询（进入后台时调用效果最明显）。 */
    void start() {
        if (running) return;
        if (!isPaired()) {
            d("start: 未配对，跳过");
            return;
        }
        running = true;
        authFailures = 0;
        host.bg(() -> {
            // 先与网关核对一次：本地可能还留着已被解除的配对凭证
            reconcileSync();
            if (running) pollLoop();
        });
        if (deviceId == null) deviceId = prefs().getString(KEY_INSTALL_ID, "");
        if (token == null) token = prefs().getString(KEY_TOKEN, "");
        if (deviceId == null || deviceId.isEmpty()) {
            d("start: 没有 deviceId");
            return;
        }
        running = true;
        authFailures = 0;
        d("开始轮询 device=" + deviceId);
        host.bg(this::pollLoop);
    }

    void stop() {
        running = false;
    }

    /** 轮询循环：间隔跟着前台状态走，前台时拉得更勤（用户在看，要快）。 */
    private static void d(String msg) {
        android.util.Log.i("HermesPush", msg);
    }

    private void pollLoop() {
        while (running) {
            try {
                Map<String, Object> out = host.client().connectorPending(deviceId);
                List<Map<String, Object>> items = pendingItems(out);
                for (Map<String, Object> item : items) {
                    deliver(item);
                }
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "" : e.getMessage();
                d("poll 失败: " + msg);
                // 401/403 是鉴权问题，重试没有意义；连续几次就彻底停下
                if (msg.contains("401") || msg.contains("403")) {
                    if (++authFailures >= 3) {
                        d("鉴权不可用，停止轮询（清理本地配对凭证）");
                        running = false;
                        prefs().edit().remove(KEY_INSTALL_ID).remove(KEY_TOKEN).apply();
                        deviceId = null;
                        token = null;
                        return;
                    }
                } else {
                    authFailures = 0;
                }
            }
            long gap = host.isForeground() ? 8000L : 25000L;
            try {
                Thread.sleep(gap);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** 发一条本地通知，并回报已处理。 */
    private void deliver(final Map<String, Object> item) {
        // 前台不发：用户正盯着界面，只需要界面内的提示
        if (host.isForeground()) {
            complete(item);
            return;
        }
        String[] tt = Notifier.titleAndText(item);
        final String requestId = requestIdOf(item);
        final String sid = ContentFormat.str(item.get("session_id"),
                ContentFormat.str(item.get("sid"), ""));
        host.ui(() -> Notifier.post(host.context(), requestId, tt[0], tt[1], sid));
        complete(item);
    }

    private void complete(Map<String, Object> item) {
        String rid = requestIdOf(item);
        if (rid.isEmpty()) return;
        try {
            host.client().connectorComplete(deviceId, rid, "ok");
        } catch (Exception ignored) {
        }
    }

    /**
     * 从待办响应里取出条目列表。
     *
     * 响应可能直接是数组，也可能包一层（pending / items / requests）。
     * 字段名不确定，所以逐个试，都没有就返回空——宁可漏一条也不抛异常打断轮询。
     */
    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> pendingItems(Map<String, Object> out) {
        List<Map<String, Object>> list = new ArrayList<>();
        if (out == null) return list;
        for (String key : new String[]{"pending", "items", "requests", "events"}) {
            List<Object> raw = app.hermesmobile.core.Json.getList(out, key);
            for (Object o : raw) {
                if (o instanceof Map) list.add((Map<String, Object>) o);
            }
            if (!list.isEmpty()) return list;
        }
        // 也可能是单条事件直接摊平在顶层
        if (out.containsKey("request_id") || out.containsKey("kind") || out.containsKey("type")) {
            list.add(out);
        }
        return list;
    }

    static String requestIdOf(Map<String, Object> item) {
        if (item == null) return "";
        return ContentFormat.str(item.get("request_id"),
                ContentFormat.str(item.get("id"),
                        ContentFormat.str(item.get("requestId"), "")));
    }

    /** 设备展示名：机型 + 系统版本，方便在门户上区分。 */
    private String deviceName() {
        String model = android.os.Build.MODEL == null ? "Android" : android.os.Build.MODEL;
        return (model + " (Android " + android.os.Build.VERSION.RELEASE + ")").trim();
    }

    /** 网关要求 token 至少 32 字符；短的话用 install_id 拼足，保证稳定可复现。 */
    private static String padToken(String base, String installId) {
        StringBuilder sb = new StringBuilder(base == null ? "" : base);
        while (sb.length() < 32) sb.append(installId);
        return sb.substring(0, Math.max(32, sb.length()));
    }

    static final String KEY_INSTALL_ID = "push_install_id";
    static final String KEY_TOKEN = "push_token";
    static final String KEY_RELAY = "push_relay";
    static final String KEY_ENABLED = "push_enabled";
}
