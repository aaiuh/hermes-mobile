/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile.core;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** Hermes 网关客户端：登录 → REST（会话/历史/profile）→ WS（JSON-RPC + 事件流）。 */
public final class HermesClient {

    public interface Events {
        /** 连接就绪（收到 gateway.ready）。 */
        default void onReady(Map<String, Object> payload) {}

        /** 任意事件：type + payload（message.start / message.delta / message.complete / ...）。 */
        default void onEvent(String type, Map<String, Object> payload) {}

        /** 带会话标识的事件：sid 为 null 表示与具体会话无关（gateway.ready 等）。 */
        default void onSessionEvent(String sessionId, String type, Map<String, Object> payload) {
            onEvent(type, payload);
        }

        /**
         * 服务端反向请求：审批卡。必须用 {@link #respondApproval} 回同一个 requestId，
         * 未回复前不要自动应答，否则工具会被误批准/误拒绝。
         */
        default void onApproval(Object requestId, Map<String, Object> params) {}

        default void onClosed(int code, String reason) {}

        default void onError(Throwable error) {}
    }

    public static final class RpcException extends Exception {
        private static final long serialVersionUID = 1L;

        public final int code;
        public final Map<String, Object> data;

        RpcException(int code, String message, Map<String, Object> data) {
            super(message);
            this.code = code;
            this.data = data == null ? new HashMap<>() : data;
        }
    }

    private final Http http;
    private String baseUrl;
    private final AtomicLong seq = new AtomicLong(1);
    private final Map<Long, Pending> pending = new ConcurrentHashMap<>();
    private volatile CountDownLatch readyLatch = new CountDownLatch(1);
    private Ws ws;
    /** WS 连接代际：每次 connect 自增，旧代际的回调（含迟到帧）全部失效。 */
    private volatile long wsGeneration = 0L;
    private volatile Events events;
    private String user = "";
    private String password = "";

    /** 诊断用环形日志（登录/票据/握手/事件），界面弹窗直接展示。 */
    public static final java.util.List<String> LOG =
            java.util.Collections.synchronizedList(new java.util.ArrayList<String>());

    public static void log(String line) {
        try {
            LOG.add(new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date())
                    + " " + line);
            while (LOG.size() > 40) LOG.remove(0);
        } catch (Throwable ignored) {
        }
    }

    public HermesClient(String baseUrl) {
        this.baseUrl = baseUrl;
        this.http = new Http(baseUrl);
    }

    public String baseUrl() { return baseUrl; }

    /** 诊断用：当前 cookie 数。 */
    public int cookieCount() {
        return http.cookies.size();
    }

    // ---------------- 登录 ----------------

    /** 登录成功后 cookie 留在 client 内。失败抛 IOException，消息可直接给用户看。 */
    /** 导出 cookie 罐（用于加密持久化；cookie 就是登录凭据，落盘必须加密）。 */
    public Map<String, String> exportCookies() {
        return http.exportCookies();
    }

    /** 注入上次保存的 cookie 罐，免口令恢复登录态；恢复时重新绑定当前 baseUrl 的 host。 */
    public void importCookies(Map<String, String> saved) {
        http.importCookies(saved);
    }

    /** cookie 是否仍然有效：任意一条需要鉴权的 REST 返回 200 即算有效。 */
    public boolean sessionValid() {
        try {
            Http.Resp r = http.get("/api/sessions?limit=1");
            return r.ok();
        } catch (Exception e) {
            return false;
        }
    }

    public void login(String user, String password) throws IOException {
        Http.Resp providers = http.get("/api/auth/providers");
        if (!providers.ok()) throw new IOException("服务器不可达: " + providers.code);
        String provider = "basic";
        Map<String, Object> pj = Json.obj(providers.body);
        for (Object o : Json.getList(pj, "providers")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> p = (Map<String, Object>) o;
            if (Boolean.TRUE.equals(p.get("supports_password"))) {
                provider = Json.getString(p, "name", "basic");
                break;
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("provider", provider);
        body.put("username", user);
        body.put("password", password);
        body.put("next", "/");
        Http.Resp r = http.postJson("/auth/password-login", Json.str(body));
        log("login(" + provider + ") -> " + r.code);
        // 只绑 127.0.0.1 的部署不用 cookie 登录，走的是本机私有启动链接，手机没法用
        if (r.code == 403 && r.body != null && r.body.contains("private launch link")) {
            throw new IOException("这台服务器只在本机(127.0.0.1)开放，手机上连不了。"
                    + "请先在服务器执行 hermes dashboard password 设好账号密码，再重启网关");
        }
        if (r.code == 401) throw new IOException("用户名或密码不对");
        if (r.code == 429) throw new IOException("尝试过多，稍后再试");
        if (!r.ok()) throw new IOException("登录失败: " + r.code + " " + snippet(r.body));
        this.user = user;
        this.password = password;
        // 反代可能把 http://host 301 到 https://host/hermes-agent；登录成功后把最终路径写回，
        // 否则 REST 能用而 WebSocket 还连旧地址。
        try {
            baseUrl = http.normalizeBaseUrl();
            log("base url -> " + baseUrl);
        } catch (Exception e) {
            log("base url 探测失败（继续用原地址）: " + e.getMessage());
        }
        log("login ok, cookies=" + http.cookies.size());
    }



    public Map<String, Object> me() throws IOException {
        return Json.obj(http.get("/api/auth/me").body);
    }

    public String displayName() {
        return user.isEmpty() ? "Hermes" : user;
    }

    // ---------------- REST ----------------

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> profiles() throws IOException {
        Http.Resp r = http.get("/api/profiles");
        if (!r.ok()) throw new IOException("取 profile 失败: " + r.code);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : Json.getList(Json.obj(r.body), "profiles")) out.add((Map<String, Object>) o);
        return out;
    }

    /** 机器人名册（WS RPC profiles.list）：每行带 canonical_session / last_session / ui_meta。
     *  新版 WebApp 的 agent 行就用这份数据：canonical_session 是该 bot 的「Bot Chat」权威入口
     *  （REST /api/profiles 不下发这几个字段）。 */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> profilesRoster() throws Exception {
        Map<String, Object> res = rpc("profiles.list", new LinkedHashMap<String, Object>(), 20000);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : Json.getList(res, "profiles")) out.add((Map<String, Object>) o);
        return out;
    }

    /** WebApp 侧栏的同一份数据：最近会话 / 定时任务 / 消息平台 三个切片。
     *  参数与 desktop 端 SIDEBAR_EXCLUDED_SOURCES、MESSAGING_EXCLUDED_SOURCES 保持一致，
     *  否则两边列表会不一样（App 里冒出 cron、oneshot，或者漏掉微信会话）。 */
    private static final String SIDEBAR_EXCLUDED =
            "acp,cron,kanban,oneshot,subagent,tool,telegram,discord,slack,mattermost,matrix,signal,"
            + "whatsapp,bluebubbles,photon,homeassistant,email,sms,webhook,api_server,weixin,wecom,"
            + "qqbot,yuanbao,dingtalk,feishu";
    private static final String MESSAGING_EXCLUDED =
            "cron,acp,cli,codex,desktop,gateway,kanban,local,oneshot,tui";

    @SuppressWarnings("unchecked")
    public Map<String, List<Map<String, Object>>> sidebar(String profile, int recentsLimit) throws IOException {
        int lim = Math.max(1, Math.min(recentsLimit, 100));
        String path = "/api/profiles/sessions/sidebar?recents_profile=" + encode(profile)
                + "&recents_limit=" + lim
                + "&recents_exclude=" + SIDEBAR_EXCLUDED
                + "&cron_limit=50&messaging_limit=100"
                + "&messaging_exclude=" + MESSAGING_EXCLUDED;
        Http.Resp r = http.get(path);
        if (!r.ok()) throw new IOException("取侧边栏失败: " + r.code);
        Map<String, Object> root = Json.obj(r.body);
        Map<String, List<Map<String, Object>>> out = new LinkedHashMap<>();
        for (String key : new String[]{"recents", "cron", "messaging"}) {
            List<Map<String, Object>> rows = new ArrayList<>();
            Object slice = root.get(key);
            if (slice instanceof Map) {
                for (Object o : Json.getList((Map<String, Object>) slice, "sessions")) {
                    rows.add((Map<String, Object>) o);
                }
            }
            out.put(key, rows);
        }
        return out;
    }

    /** 单个会话的完整行（含 pinned/unread/hidden）。侧栏切片只返回非隐藏会话，
     *  hidden 的 bot 当前会话得靠这个接口补出置顶/未读状态。 */
    /** 定时任务列表（job 级，不是执行历史）。侧栏只列任务本身，和 WebApp 的 cron 段一致。 */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> cronJobs(String profile) throws IOException {
        String q = (profile != null && !profile.isEmpty()) ? "?profile=" + encode(profile) : "?profile=all";
        Http.Resp r = http.get("/api/cron/jobs" + q);
        if (!r.ok()) throw new IOException("取定时任务失败: " + r.code);
        List<Map<String, Object>> out = new ArrayList<>();
        Object parsed = Json.parse(r.body);
        if (parsed instanceof List) {
            for (Object o : (List<Object>) parsed) if (o instanceof Map) out.add((Map<String, Object>) o);
        } else if (parsed instanceof Map) {
            for (Object o : Json.getList((Map<String, Object>) parsed, "jobs")) {
                if (o instanceof Map) out.add((Map<String, Object>) o);
            }
        }
        return out;
    }

    /** 暂停 / 启用一个定时任务（服务端 pause / resume 两个端点）。 */
    /** 新建定时任务（POST /api/cron/jobs）。客户端目前只在自测里用，界面没有创建入口。 */
    public Map<String, Object> cronCreate(String name, String schedule, String prompt, String profile) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name == null ? "" : name);
        body.put("schedule", schedule);
        body.put("prompt", prompt == null ? "" : prompt);
        body.put("deliver", "local");
        String q = (profile != null && !profile.isEmpty() && !"default".equals(profile))
                ? "?profile=" + encode(profile) : "";
        Http.Resp r = http.postJson("/api/cron/jobs" + q, Json.str(body));
        if (!r.ok()) throw new IOException("创建定时任务失败: " + r.code + " " + snippet(r.body));
        return Json.obj(r.body);
    }

    public void cronSetEnabled(String jobId, boolean enabled, String profile) throws IOException {
        String q = (profile != null && !profile.isEmpty()) ? "?profile=" + encode(profile) : "";
        Http.Resp r = http.postJson("/api/cron/jobs/" + encode(jobId) + (enabled ? "/resume" : "/pause") + q, "{}");
        if (!r.ok()) {
            throw new IOException((enabled ? "启用" : "暂停") + "失败: " + r.code + " " + snippet(r.body));
        }
        log("cron " + (enabled ? "resume " : "pause ") + jobId);
    }

    /** 删除一个定时任务。 */
    public void cronDelete(String jobId, String profile) throws IOException {
        String q = (profile != null && !profile.isEmpty()) ? "?profile=" + encode(profile) : "";
        Http.Resp r = http.delete("/api/cron/jobs/" + encode(jobId) + q);
        if (!r.ok()) throw new IOException("删除任务失败: " + r.code + " " + snippet(r.body));
        log("cron delete " + jobId);
    }

    /** 立即运行一次定时任务。 */
    public void cronTrigger(String jobId, String profile) throws IOException {
        String q = (profile != null && !profile.isEmpty()) ? "?profile=" + encode(profile) : "";
        Http.Resp r;
        try {
            r = http.postJson("/api/cron/jobs/" + encode(jobId) + "/trigger" + q, "{}");
        } catch (java.net.SocketTimeoutException timeout) {
            // 网关会在请求里同步把任务跑起来，执行久一点就会读超时。
            // 这种情况下任务其实已经接单成功（重试会返回 409 "already running"），
            // 当成已提交告诉用户，别误报成失败。
            log("cron trigger " + jobId + " 提交后读超时，按已提交处理");
            throw new TriggerSubmitted(timeout);
        }
        if (r.code == 409) {
            // 任务已在运行/已被别的调度器领走：对「立即运行」来说同样算已触发
            log("cron trigger " + jobId + " -> 409 已在运行");
            return;
        }
        if (!r.ok()) throw new IOException("触发失败: " + r.code + " " + snippet(r.body));
        log("cron trigger " + jobId);
    }

    /** 触发请求已送达网关，但网关同步执行导致读超时：任务实际上已经跑起来了。 */
    public static final class TriggerSubmitted extends IOException {
        TriggerSubmitted(Throwable cause) {
            super("任务已提交，网关正在执行", cause);
        }
    }

    /** 某个定时任务最近一次执行（用于点开看结果）。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> cronLatestRun(String jobId, String profile) throws IOException {
        String q = "?limit=1" + (profile != null && !profile.isEmpty()
                ? "&profile=" + encode(profile) : "");
        Http.Resp r = http.get("/api/cron/jobs/" + encode(jobId) + "/runs" + q);
        if (!r.ok()) return null;
        Object parsed = Json.parse(r.body);
        if (!(parsed instanceof Map)) return null;
        List<Object> runs = Json.getList((Map<String, Object>) parsed, "runs");
        if (runs.isEmpty()) return null;
        Object first = runs.get(0);
        return first instanceof Map ? (Map<String, Object>) first : null;
    }

    /** 单个会话的完整行（含 pinned/unread/hidden）。侧栏切片只返回非隐藏会话，
     *  hidden 的 bot 当前会话得靠这个接口补出置顶/未读状态。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> sessionMeta(String sessionId, String profile) throws IOException {
        String q = (profile != null && !profile.isEmpty() && !"default".equals(profile))
                ? "?profile=" + encode(profile) : "";
        Http.Resp r = http.get("/api/sessions/" + encode(sessionId) + q);
        if (!r.ok()) throw new IOException("取会话详情失败: " + r.code);
        return Json.obj(r.body);
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> sessions(String profile, int limit, int offset) throws IOException {
        int lim = Math.max(1, Math.min(limit, 100));   // 服务端 le=100，超了直接 422
        StringBuilder path = new StringBuilder("/api/sessions?limit=" + lim + "&offset=" + offset
                + "&order=recent&archived=exclude");
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) {
            path.append("&profile=").append(encode(profile));
        }
        Http.Resp r = http.get(path.toString());
        if (!r.ok()) throw new IOException("取会话列表失败: " + r.code);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : Json.getList(Json.obj(r.body), "sessions")) out.add((Map<String, Object>) o);
        return out;
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> messages(String sessionId, String profile, int limit) throws IOException {
        StringBuilder path = new StringBuilder("/api/sessions/" + encode(sessionId)
                + "/messages?limit=" + limit + "&order=latest&include_compacted=true");
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) {
            path.append("&profile=").append(encode(profile));
        }
        Http.Resp r = http.get(path.toString());
        if (!r.ok()) throw new IOException("取历史失败: " + r.code);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : Json.getList(Json.obj(r.body), "messages")) out.add((Map<String, Object>) o);
        return out;
    }

    // ---------------- WebSocket ----------------

    /** 当前 WS 是否仍处于打开状态（Activity 重建时用来避免无谓重连）。 */
    public boolean isConnected() {
        return ws != null && ws.isOpen();
    }

    /** 仅替换事件回调，不重建连接；用于 Activity 配置变更后的重新接线。 */
    public void setEvents(Events events) {
        this.events = events;
    }

    /**
     * 建立连接；**已连接时只挂回调、不重新握手**。
     *
     * 「切后台回来不该重连」就靠这条短路：界面重建时会再调一次 connect()，
     * 如果这里无条件 closePrevious() + 重新取 ticket，用户每次切回来都会看到重连。
     * 真正需要重建时由调用方先 disconnect()（例如断线重连、换服务器）。
     */
    public void connect(Events events) throws IOException {
        if (isConnected()) {
            this.events = events;
            log("connect(): 连接仍在，复用现有 socket");
            return;
        }
        // 上一代连接必须先收掉：否则旧 Ws 的读线程仍在跑，它的帧会串进新一代连接
        // （污染 readyLatch / pending RPC / 事件流），且 socket 与线程泄漏。
        closePrevious();

        this.events = events;
        // 冷启动恢复 cookie 也走这里：先归一化反代路径，再取 ticket / 连 WS。
        baseUrl = http.normalizeBaseUrl();
        // 重连时重置就绪闸门：否则 awaitReady() 会把上一次连接的成功当成这次的（假阳性）
        readyLatch = new CountDownLatch(1);
        Http.Resp t = http.postJson("/api/auth/ws-ticket", "{}");
        log("ws-ticket -> " + t.code);
        if (!t.ok()) throw new IOException("取 ws-ticket 失败: " + t.code + " " + snippet(t.body));
        String ticket = Json.getString(Json.obj(t.body), "ticket", "");
        if (ticket.isEmpty()) throw new IOException("ws-ticket 为空");

        String wsUrl = wsUrl();
        Map<String, String> headers = new LinkedHashMap<>();
        String wsCookie = http.cookieHeader(wsUrl);
        if (!wsCookie.isEmpty()) headers.put("Cookie", wsCookie);
        headers.put("Origin", originHeader());
        log("ws 连接到 " + wsUrl.replaceAll("ticket=[^&]*", "ticket=***")
                    + " cookies=" + http.cookies.size());
        final long gen = ++wsGeneration;
        ws = new Ws();
        ws.connect(wsUrl, headers, new String[]{"hermes-gateway-v1", "hermes-gateway-ticket." + ticket}, new Ws.Listener() {
            @Override
            public void onOpen() {
                if (gen != wsGeneration) return;
                log("ws 握手成功");
            }

            @Override
            public void onText(String text) {
                // 换代之后旧连接的迟到帧一律丢弃，避免污染新连接的就绪/RPC/事件状态
                if (gen != wsGeneration) return;
                handleFrame(text);
            }

            @Override
            public void onClosed(int code, String reason) {
                if (gen != wsGeneration) return;
                failAll(new IOException("连接已关闭: " + code + " " + reason));
                if (HermesClient.this.events != null) HermesClient.this.events.onClosed(code, reason);
            }

            @Override
            public void onError(Throwable error) {
                if (gen != wsGeneration) return;
                failAll(error);
                if (HermesClient.this.events != null) HermesClient.this.events.onError(error);
            }
        });
    }

    /**
     * 关闭上一代 WS 并作废其回调。
     * 必须在 connect() 开头调用：不关闭就覆盖 ws 引用会让旧 socket 与读线程一直活着，
     * 旧连接的帧还会继续进入 handleFrame()。
     */
    private void closePrevious() {
        Ws old = ws;
        wsGeneration++;             // 先作废旧连接的所有回调
        ws = null;
        if (old != null) {
            try {
                old.close();
            } catch (RuntimeException ignored) {
                // 关闭失败不影响新建连接
            }
        }
    }

    public boolean awaitReady(long millis) {
        try {
            return readyLatch.await(millis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    

    public void disconnect() {
        if (ws != null) ws.close();
        ws = null;
        // 连接没了，挂着的 RPC 不能干等超时：立刻失败，让调用方尽快走重连/提示分支
        failAll(new IOException("连接已断开"));
    }

    private String originHeader() {
        String scheme = baseUrl.startsWith("https") ? "https" : "http";
        String rest = baseUrl.substring(baseUrl.indexOf("://") + 3);
        int slash = rest.indexOf('/');
        String hostPart = slash < 0 ? rest : rest.substring(0, slash);
        return scheme + "://" + hostPart;
    }

    private String wsUrl() {
        String base = baseUrl;
        String scheme = base.startsWith("https") ? "wss" : "ws";
        String rest = base.substring(base.indexOf("://") + 3);
        int slash = rest.indexOf('/');
        String hostPart = slash < 0 ? rest : rest.substring(0, slash);
        String prefix = slash < 0 ? "" : rest.substring(slash);
        while (prefix.endsWith("/")) prefix = prefix.substring(0, prefix.length() - 1);
        return scheme + "://" + hostPart + prefix + "/api/ws";
    }

    @SuppressWarnings("unchecked")
    private void handleFrame(String text) {
        Map<String, Object> frame;
        try {
            frame = Json.obj(text);
        } catch (RuntimeException e) {
            return;
        }
        Object idObj = frame.get("id");
        // 注意括号：只处理「带 id 且是 result/error」的应答帧；没有 id 的 error 字段是事件负载，不是应答
        if (idObj != null && (frame.containsKey("result") || frame.containsKey("error"))) {
            Long id = idObj instanceof Number ? ((Number) idObj).longValue() : null;
            if (id != null) {
                Pending p = pending.remove(id);
                if (p != null) {
                    if (frame.containsKey("error")) {
                        Map<String, Object> err = Json.getObj(frame, "error");
                        int code = err != null && err.get("code") instanceof Number
                                ? ((Number) err.get("code")).intValue() : 0;
                        String msg = err == null ? "unknown" : Json.getString(err, "message", "unknown");
                        p.error = new RpcException(code, msg, err == null ? null : Json.getObj(err, "data"));
                    } else {
                        p.result = Json.getObj(frame, "result");
                        if (p.result == null) p.result = new HashMap<>();
                    }
                    p.latch.countDown();
                }
            }
            return;
        }
        // 服务端反向请求：审批必须等用户选择，其它（心跳等）直接回 ok
        if (frame.containsKey("method") && idObj != null) {
            String method = String.valueOf(frame.get("method"));
            Map<String, Object> rparams = Json.getObj(frame, "params");
            if ("approval".equals(method)) {
                log("approval request " + Json.getString(rparams, "request_id", "?"));
                if (events != null) events.onApproval(idObj, rparams == null ? new HashMap<String, Object>() : rparams);
                return;
            }
            Map<String, Object> reply = new LinkedHashMap<>();
            reply.put("jsonrpc", "2.0");
            reply.put("id", idObj);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            reply.put("result", result);
            try {
                if (ws != null) ws.send(Json.str(reply));
            } catch (IOException ignored) {
            }
            return;
        }
        if ("event".equals(frame.get("method"))) {
            Map<String, Object> params = Json.getObj(frame, "params");
            String type = Json.getString(params, "type", "");
            Map<String, Object> payload = Json.getObj(params, "payload");
            if (payload == null) payload = new HashMap<>();
            String sid = Json.getString(params, "session_id", null);
            if (!"message.delta".equals(type)) log("event " + type);
            if ("gateway.ready".equals(type)) {
                readyLatch.countDown();
                if (events != null) events.onReady(payload);
            }
            if (events != null) events.onSessionEvent(sid, type, payload);
        }
    }

    public Map<String, Object> rpc(String method, Map<String, Object> params, long timeoutMs) throws Exception {
        if (ws == null || !ws.isOpen()) throw new IOException("未连接");
        long id = seq.getAndIncrement();
        Pending p = new Pending();
        pending.put(id, p);
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("jsonrpc", "2.0");
        frame.put("id", id);
        frame.put("method", method);
        frame.put("params", params == null ? new HashMap<String, Object>() : params);
        ws.send(Json.str(frame));
        if (!p.latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
            pending.remove(id);
            throw new IOException("等待 " + method + " 超时");
        }
        if (p.error != null) throw p.error;
        return p.result;
    }

    private void failAll(Throwable t) {
        for (Long id : new ArrayList<>(pending.keySet())) {
            Pending p = pending.remove(id);
            if (p != null) {
                p.error = new RpcException(-1, t.getMessage() == null ? "连接断开" : t.getMessage(), null);
                p.latch.countDown();
            }
        }
    }

    // ---------------- 业务 ----------------

    /** 机器人面板的会话列表：与 WebApp Bots 面板同源（WS session.list + include_hidden=true）。
     *  不加 include_hidden 会把 bot 自己的当前会话（hidden=1）漏掉，条数就和 WebApp 对不上。 */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> sessionList(String profile, boolean includeHidden, int limit) throws Exception {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("profile", profile);
        params.put("include_hidden", includeHidden);
        params.put("limit", limit);
        Map<String, Object> res = rpc("session.list", params, 20000);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : Json.getList(res, "sessions")) out.add((Map<String, Object>) o);
        return out;
    }

    /** 按标题精确查找会话（隐藏的也会返回）。bot 的规范会话标题固定为 "Bot Chat"。 */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> sessionByTitle(String title, String profile) throws Exception {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("title", title);
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) params.put("profile", profile);
        Map<String, Object> res = rpc("session.list", params, 20000);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : Json.getList(res, "sessions")) out.add((Map<String, Object>) o);
        return out;
    }

    /** 已归档会话（侧栏「已归档」段用）。 */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> sessionsArchived(String profile, int limit) throws IOException {
        int lim = Math.max(1, Math.min(limit, 100));
        StringBuilder path = new StringBuilder("/api/sessions?limit=" + lim
                + "&offset=0&order=recent&archived=only");
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) {
            path.append("&profile=").append(encode(profile));
        }
        Http.Resp r = http.get(path.toString());
        if (!r.ok()) throw new IOException("取归档会话失败: " + r.code);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : Json.getList(Json.obj(r.body), "sessions")) {
            Map<String, Object> row = (Map<String, Object>) o;
            // 服务端 archived=only 偶尔会把 hidden 的当前会话也带出来，这里只留真正归档的
            Object arch = row.get("archived");
            if (arch instanceof Boolean && !((Boolean) arch)) continue;
            out.add(row);
        }
        return out;
    }

    /** 会话搜索：服务端 FTS，跨全部历史（不只已加载的那一页）。 */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> searchSessions(String q, String profile, int limit) throws IOException {
        int lim = Math.max(1, Math.min(limit, 50));
        StringBuilder path = new StringBuilder("/api/sessions/search?q=" + encode(q) + "&limit=" + lim);
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) {
            path.append("&profile=").append(encode(profile));
        }
        Http.Resp r = http.get(path.toString());
        if (!r.ok()) throw new IOException("搜索失败: " + r.code);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : Json.getList(Json.obj(r.body), "results")) out.add((Map<String, Object>) o);
        return out;
    }

    /** 会话已读水位：unread=false 表示「现在已读」，服务端写 last_read_at，多设备一致。
     *  写操作带围栏：先取 mutation-snapshot 的 runtime_revision/generation，409（版本冲突）重读重试一次。 */
    public void markRead(String sessionId, boolean unread, String profile) throws Exception {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("unread", unread);
        patchSession(sessionId, f, profile);
    }

    /** 通用会话改动：title / archived / pinned / hidden / unread（带围栏，409 重读围栏再试一次）。 */
    public void patchSession(String sessionId, Map<String, Object> fields, String profile) throws Exception {
        String q = (profile != null && !profile.isEmpty() && !"default".equals(profile))
                ? "?profile=" + encode(profile) : "";
        for (int attempt = 0; attempt < 2; attempt++) {
            Map<String, Object> snap = Json.obj(http.get(
                    "/api/sessions/" + encode(sessionId) + "/mutation-snapshot" + q).body);
            Map<String, Object> body = new LinkedHashMap<>(fields);
            body.put("request_id", java.util.UUID.randomUUID().toString());
            body.put("expected_revision", snap.get("runtime_revision"));
            if (snap.get("runtime_generation") != null) {
                body.put("expected_generation", snap.get("runtime_generation"));
            }
            if (profile != null && !profile.isEmpty() && !"default".equals(profile)) {
                body.put("profile", profile);
            }
            Http.Resp r = http.patchJson("/api/sessions/" + encode(sessionId) + q, Json.str(body));
            if (r.ok()) {
                log("patchSession " + fields.keySet() + " " + sessionId);
                return;
            }
            if (r.code != 409 || attempt == 1) {
                throw new IOException("会话更新失败: " + r.code + " " + snippet(r.body));
            }
        }
    }

    /** 删除会话：先走 REST（带围栏 + 收据）。若被 unknown_execution 挡住
     *  （网关重启时正在跑的回合丢了、admission 停在 unknown，任何 REST 变更都会被拒），
     *  退回 WS 的 session.delete —— 它会直接清理未完成会话，不需要那条 admission。 */
    public void deleteSession(String sessionId, String profile) throws Exception {
        try {
            deleteViaRest(sessionId, profile);
        } catch (IOException e) {
            String msg = e.getMessage() == null ? "" : e.getMessage();
            if (!msg.contains("unknown_execution")) throw e;
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("session_id", sessionId);
            if (profile != null && !profile.isEmpty() && !"default".equals(profile)) {
                p.put("profile", profile);
            }
            rpc("session.delete", p, 30000);
            log("deleteSession via WS (unknown_execution bypass) " + sessionId);
        }
    }

    private void deleteViaRest(String sessionId, String profile) throws Exception {
        for (int attempt = 0; attempt < 2; attempt++) {
            String q = (profile != null && !profile.isEmpty() && !"default".equals(profile))
                    ? "?profile=" + encode(profile) : "?";
            Map<String, Object> snap = Json.obj(http.get(
                    "/api/sessions/" + encode(sessionId) + "/mutation-snapshot" + q).body);
            StringBuilder url = new StringBuilder("/api/sessions/").append(encode(sessionId))
                    .append("?request_id=").append(java.util.UUID.randomUUID())
                    .append("&expected_revision=").append(snap.get("runtime_revision"));
            if (snap.get("runtime_generation") != null) {
                url.append("&expected_generation=").append(snap.get("runtime_generation"));
            }
            if (profile != null && !profile.isEmpty() && !"default".equals(profile)) {
                url.append("&profile=").append(encode(profile));
            }
            Http.Resp r = http.delete(url.toString());
            if (r.ok()) {
                log("deleteSession " + sessionId);
                return;
            }
            if (r.code == 404) return;
            if (r.code == 409 && snippet(r.body).contains("session_busy")) {
                throw new IOException("会话正在运行，先停止再删除");
            }
            if (r.code != 409 || attempt == 1) {
                throw new IOException("删除失败: " + r.code + " " + snippet(r.body));
            }
        }
    }

    /** 停止当前回合：必须带该回合的 execution_generation，否则服务端回 stale_generation。 */
    public Map<String, Object> interrupt(String sessionId, Long generation, String profile) throws Exception {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("session_id", sessionId);
        if (generation != null) params.put("execution_generation", generation);
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) params.put("profile", profile);
        return rpc("session.interrupt", params, 20000);
    }

    /** 会话统计（token / 上下文 / TPS），点按钮时现取。 */
    /** 当前模型信息（GET /api/model/info，含上下文长度）。 */
    public Map<String, Object> modelInfo() throws IOException {
        Http.Resp r = http.get("/api/model/info");
        if (!r.ok()) throw new IOException("取模型信息失败: " + r.code);
        return Json.obj(r.body);
    }

    /** 模型目录（GET /api/model/options）；refresh=true 会刷新服务端的模型缓存。 */
    public Map<String, Object> modelOptions(boolean refresh, String profile) throws IOException {
        StringBuilder p = new StringBuilder("/api/model/options?include_unconfigured=false");
        if (refresh) p.append("&refresh=true");
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) {
            p.append("&profile=").append(encode(profile));
        }
        Http.Resp r = http.get(p.toString());
        if (!r.ok()) throw new IOException("取模型列表失败: " + r.code);
        return Json.obj(r.body);
    }

    /** 切换主模型（POST /api/model/set，写到该 profile 的配置里）。 */
    public void setModel(String provider, String model, String profile) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("scope", "main");
        body.put("provider", provider == null ? "" : provider);
        body.put("model", model == null ? "" : model);
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) body.put("profile", profile);
        Http.Resp r = http.postJson("/api/model/set", Json.str(body));
        if (!r.ok()) throw new IOException("切换模型失败: " + r.code + " " + snippet(r.body));
    }

    public Map<String, Object> stats(String sessionId, String profile) throws Exception {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("session_id", sessionId);
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) params.put("profile", profile);
        return rpc("session.stats", params, 20000);
    }

    public Map<String, Object> createSession(String profile, String cwd) throws Exception {
        return createSession(profile, cwd, null, null, null);
    }

    /** 建会话并可指定该会话使用的模型（provider+model 同时给才生效）。 */
    public Map<String, Object> createSession(String profile, String cwd, String provider, String model) throws Exception {
        return createSession(profile, cwd, provider, model, null);
    }

    /** 建会话：可指定模型与推理强度（reasoningEffort 取内核 VALID_REASONING_EFFORTS 之一）。 */
    public Map<String, Object> createSession(String profile, String cwd, String provider, String model,
                                             String reasoningEffort) throws Exception {
        Map<String, Object> params = new LinkedHashMap<>();
        // source 必须是 canonical 契约里的枚举（cli/tui/gui/acp/tool/oneshot）：
        // 该契约是「封闭键集 + 封闭取值」，写 webapp 会被 4001 invalid_params 拒。
        // 侧栏显示不受影响：客户端把 gui 映射成「App」。
        params.put("source", "gui");
        if (profile != null && !profile.isEmpty()) params.put("profile", profile);
        if (cwd != null && !cwd.isEmpty()) {
            params.put("cwd", cwd);
            params.put("cwd_explicit", false);
        }
        // 键名以 canonical 契约（CanonicalCreateParams，封闭键集）为准。
        if (model != null && !model.isEmpty()) {
            params.put("model", model);
            if (provider != null && !provider.isEmpty()) params.put("provider", provider);
        }
        // canonical 契约里的键名是 reasoning（不是 reasoning_effort）
        if (reasoningEffort != null && !reasoningEffort.isEmpty()) params.put("reasoning", reasoningEffort);
        // canonical 契约里的幂等键是 request_id（不是 idempotency_key）
        params.put("request_id", java.util.UUID.randomUUID().toString());
        return rpc("session.create", params, 60000);
    }

    public Map<String, Object> resume(String sessionId, String profile) throws Exception {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("session_id", sessionId);
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) params.put("profile", profile);
        return rpc("session.resume", params, 60000);
    }

    /** 上一次 submit 是否因 4001 退回了「文本 + 附件路径」（界面据此标注降级）。 */
    public volatile boolean lastSubmitDegraded = false;

    /** 可选的每回合模型覆盖：{model, provider, reasoning}；reasoning 即推理强度。 */
    public Map<String, Object> modelOverride;

    public Map<String, Object> submit(String sessionId, String text, String profile) throws Exception {
        return submit(sessionId, text, profile, null);
    }

    /** 带附件提交：attachments 里每项 {path, mime}（image.attach_bytes 返回的 path 直接用）。 */
    public Map<String, Object> submit(String sessionId, String text, String profile,
                                     List<Map<String, Object>> attachments) throws Exception {
        lastSubmitDegraded = false;
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("session_id", sessionId);
        params.put("text", text);
        params.put("submission_id", java.util.UUID.randomUUID().toString());
        // 不声明 clarify_batch：批量面板走 server→client 反向请求 + clarify.lock，本客户端不实现；
        // 不声明时内核按「一张卡一个问题」推 clarify.request 事件，答 clarify.respond，和审批同构。
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) params.put("profile", profile);
        if (modelOverride != null && !modelOverride.isEmpty()) params.put("model_override", modelOverride);
        if (attachments != null && !attachments.isEmpty()) {
            params.put("attachments", attachments);
            try {
                return rpc("prompt.submit", params, 60000);
            } catch (RpcException e) {
                // 有的部署/会话类型不认 attachments（4001 invalid_params）：退回纯文本并把路径写进消息，
                // 至少让消息发出去、agent 能按路径自己看图。
                if (e.code != 4001) throw e;
                lastSubmitDegraded = true;
                log("submit 带 attachments 被拒(" + e.getMessage() + ")，退回文本+路径");
                StringBuilder sb = new StringBuilder(text);
                for (Map<String, Object> a : attachments) {
                    Object p = a.get("path");
                    if (p != null) sb.append("\n\n[用户附图: ").append(p).append("]");
                }
                params.put("text", sb.toString());
                params.remove("attachments");
            }
        }
        return rpc("prompt.submit", params, 60000);
    }

    // ---------------- 附件 / 审批 ----------------

    /** 图片走 HTTP 上传（/api/chat/image-upload，官方 WebApp 粘贴图片用的同一条路）：不受 WS 附件订阅限制。
     *  profile 必须带上：网关只接受「服务该会话的 profile」的 cache/images 下的附件，否则提交时报 4001 invalid_params。 */
    public Map<String, Object> uploadImage(byte[] bytes, String filename, String mime) throws IOException {
        return uploadImage(bytes, filename, mime, null);
    }

    public Map<String, Object> uploadImage(byte[] bytes, String filename, String mime, String profile) throws IOException {
        String m = mime == null || mime.isEmpty() ? "image/png" : mime;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("data_url", "data:" + m + ";base64," + B64.encode(bytes));
        body.put("filename", filename == null ? "image.png" : filename);
        String uploadPath = "/api/chat/image-upload";
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) {
            uploadPath += "?profile=" + java.net.URLEncoder.encode(profile, "UTF-8");
        }
        Http.Resp r = http.postJson(uploadPath, Json.str(body));
        log("image-upload -> " + r.code);
        if (!r.ok()) throw new IOException("图片上传失败: " + r.code + " " + snippet(r.body));
        Map<String, Object> out = Json.obj(r.body);
        if (!out.containsKey("path")) out.put("path", "");
        if (!out.containsKey("mime_type")) out.put("mime_type", m);
        return out;
    }

    /**
     * 非图片文件上传（/api/chat/file-upload）。
     *
     * 该接口只接受 multipart/form-data 的 `file` 字段（JSON 会 422），
     * 所以这里手拼 multipart，body 是原始字节、不走 UTF-8 编码。
     *
     * 返回里带 path，提交时把它放进 attachments 即可。
     */
    public Map<String, Object> uploadFile(byte[] bytes, String filename, String mime, String profile)
            throws IOException {
        String name = (filename == null || filename.isEmpty()) ? "file.bin" : filename;
        String m = (mime == null || mime.isEmpty()) ? guessMime(name) : mime;
        String boundary = "----HermesMobile" + Long.toHexString(System.nanoTime());
        ByteArrayOutputStream buf = new ByteArrayOutputStream();

        // 字段 1：file
        write(buf, "--" + boundary + "\r\n");
        write(buf, "Content-Disposition: form-data; name=\"file\"; filename=\"" + escapeName(name) + "\"\r\n");
        write(buf, "Content-Type: " + m + "\r\n\r\n");
        buf.write(bytes);
        write(buf, "\r\n--" + boundary + "--\r\n");

        String path = "/api/chat/file-upload";
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) {
            path += "?profile=" + encode(profile);
        }
        Http.Resp r = http.postBytes(path, buf.toByteArray(),
                "multipart/form-data; boundary=" + boundary);
        log("file-upload -> " + r.code);
        if (!r.ok()) throw new IOException("文件上传失败: " + r.code + " " + snippet(r.body));
        Map<String, Object> out = Json.obj(r.body);
        if (!out.containsKey("path")) out.put("path", "");
        if (!out.containsKey("mime_type")) out.put("mime_type", m);
        return out;
    }

    private static void write(ByteArrayOutputStream buf, String s) throws IOException {
        buf.write(s.getBytes(StandardCharsets.UTF_8));
    }

    /** 文件名里的引号与换行会破坏 multipart 头，替换掉。 */
    private static String escapeName(String name) {
        return name.replace("\"", "'").replace("\r", " ").replace("\n", " ");
    }

    /** 按扩展名猜 MIME；猜不到用 application/octet-stream。 */
    static String guessMime(String name) {
        String n = name.toLowerCase(Locale.US);
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".txt") || n.endsWith(".log") || n.endsWith(".md")) return "text/plain";
        if (n.endsWith(".json")) return "application/json";
        if (n.endsWith(".csv")) return "text/csv";
        if (n.endsWith(".zip")) return "application/zip";
        if (n.endsWith(".apk")) return "application/vnd.android.package-archive";
        return "application/octet-stream";
    }

    /**
     * 语音转文字（/api/audio/transcribe）。
     *
     * 注意：需要网关 config.yaml 里 `stt.enabled: true`，否则返回 400 并说明原因。
     * 客户端把这段原因原样抛给界面，让用户知道该去改哪儿，而不是笼统的"识别失败"。
     */
    public String transcribe(byte[] audio, String mime) throws IOException {
        String m = (mime == null || mime.isEmpty()) ? "audio/wav" : mime;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("data_url", "data:" + m + ";base64," + B64.encode(audio));
        body.put("mime_type", m);
        Http.Resp r = http.postJson("/api/audio/transcribe", Json.str(body));
        log("transcribe -> " + r.code);
        if (!r.ok()) {
            // 网关把原因放在 detail 里。它常常是一长串「可以装哪些 provider」的建议，
            // 整条弹出来会占满半屏，所以只留第一句（真正的原因），细节看日志。
            String why = brief(r.body);
            int dot = why.indexOf("。");
            int dot2 = why.indexOf(". ");
            int cut = dot > 0 ? dot : dot2;
            String head = cut > 20 ? why.substring(0, cut) : (why.length() > 120 ? why.substring(0, 120) + "…" : why);
            log("transcribe 失败详情: " + why);
            throw new IOException("语音识别不可用：" + head);
        }
        Map<String, Object> out = Json.obj(r.body);
        String text = strOf(out.get("text"));
        if (text.isEmpty()) text = strOf(out.get("transcript"));
        return text;
    }

    /**
     * 语音合成（/api/audio/speak）：返回可直接播放的音频 URL 与 MIME。
     * 网关返回 data_url（base64 内联），解码后交给播放器。
     */
    public byte[] speak(String text) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("text", text);
        Http.Resp r = http.postJson("/api/audio/speak", Json.str(body));
        log("speak -> " + r.code);
        if (!r.ok()) throw new IOException("语音合成失败: " + r.code + " " + brief(r.body));
        Map<String, Object> out = Json.obj(r.body);
        String dataUrl = strOf(out.get("data_url"));
        int comma = dataUrl.indexOf(',');
        if (comma < 0) throw new IOException("语音合成没有返回音频数据");
        return B64.decode(dataUrl.substring(comma + 1));
    }

    private static String strOf(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String brief(String s) {
        if (s == null) return "";
        try {
            Map<String, Object> m = Json.obj(s);
            Object d = m.get("detail");
            if (d != null) return String.valueOf(d);
        } catch (Exception ignored) {
        }
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    // ---------------- 手机连接器（推送通知） ----------------
    // 网关 1.0 的 hermes-mobile-app-connector 插件：设备配对 + 中继 + 待办队列。
    // 未安装该插件时这些接口返回 404，调用方应视为「不支持」而不是错误。

    private static final String CONNECTOR = "/api/plugins/hermes-mobile-app-connector";

    /** 连接器是否可用（插件已安装且就绪）。 */
    public boolean connectorReady() {
        try {
            Http.Resp r = http.get(CONNECTOR + "/setup");
            if (!r.ok()) return false;
            Map<String, Object> m = Json.obj(r.body);
            return "ready".equals(String.valueOf(m.get("state")));
        } catch (Exception e) {
            return false;
        }
    }

    /** 当前配对状态；未配对时 paired=false。 */
    public Map<String, Object> connectorPairState() throws IOException {
        Http.Resp r = http.get(CONNECTOR + "/pair");
        if (!r.ok()) throw new IOException("连接器不可用: " + r.code);
        return Json.obj(r.body);
    }

    /**
     * 配对到中继（relay_url 由门户提供，默认 Nous 官方门户）。
     * 返回 install_id / install_key 等凭证，后续注册设备要用。
     */
    public Map<String, Object> connectorPair(String relayUrl) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("relay_url", relayUrl);
        Http.Resp r = http.postJson(CONNECTOR + "/pair", Json.str(body));
        log("connector pair -> " + r.code);
        if (!r.ok()) throw new IOException("配对失败: " + r.code + " " + brief(r.body));
        return Json.obj(r.body);
    }

    /** 解除配对。 */
    public void connectorUnpair() throws IOException {
        Http.Resp r = http.delete(CONNECTOR + "/pair");
        if (!r.ok()) throw new IOException("解除配对失败: " + r.code);
    }

    /**
     * 注册设备（PUT /devices/{id}）。
     *
     * @param token 配对返回的 install_key；网关要求至少 32 字符
     */
    public void connectorRegisterDevice(String deviceId, String name, String token,
                                        List<String> grants, Map<String, Object> scope)
            throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("token", token);
        body.put("grants", grants == null ? new ArrayList<>() : grants);
        body.put("scope", scope == null ? new LinkedHashMap<String, Object>() : scope);
        Http.Resp r = http.request("PUT", CONNECTOR + "/devices/" + encode(deviceId),
                Json.str(body), "application/json");
        log("connector register -> " + r.code);
        if (!r.ok()) throw new IOException("设备注册失败: " + r.code + " " + brief(r.body));
    }

    /** 拉取待处理的通知（POST，可能带长轮询语义）。 */
    public Map<String, Object> connectorPending(String deviceId) throws IOException {
        Http.Resp r = http.postJson(CONNECTOR + "/devices/" + encode(deviceId) + "/pending", "{}");
        if (!r.ok()) throw new IOException("拉取通知失败: " + r.code);
        return Json.obj(r.body);
    }

    /** 回报一条通知已处理（避免重复提醒）。 */
    public void connectorComplete(String deviceId, String requestId, String status) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status == null ? "ok" : status);
        Http.Resp r = http.postJson(
                CONNECTOR + "/devices/" + encode(deviceId) + "/results/" + encode(requestId),
                Json.str(body));
        if (!r.ok()) log("connector complete -> " + r.code);
    }

    /** 取一条请求的详情（request_id）。 */
    public Map<String, Object> connectorRequest(String requestId) throws IOException {
        Http.Resp r = http.get(CONNECTOR + "/requests/" + encode(requestId));
        if (!r.ok()) throw new IOException("查询请求失败: " + r.code);
        return Json.obj(r.body);
    }

    /** 附件：图片走 image.attach_bytes（挂在会话上，随后 prompt.submit 一起发）。 */
    public Map<String, Object> attachImage(String sessionId, byte[] bytes, String filename, String ext) throws Exception {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("session_id", sessionId);
        params.put("content_base64", B64.encode(bytes));
        params.put("filename", filename == null ? "" : filename);
        if (ext != null && !ext.isEmpty()) params.put("ext", ext);
        return rpc("image.attach_bytes", params, 60000);
    }

    /** 附件：非图片文件走 file.attach（data_url 形式把字节直接带上去）。 */
    public Map<String, Object> attachFile(String sessionId, byte[] bytes, String name, String mime) throws Exception {
        String m = mime == null || mime.isEmpty() ? "application/octet-stream" : mime;
        String dataUrl = "data:" + m + ";base64," + B64.encode(bytes);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("session_id", sessionId);
        params.put("data_url", dataUrl);
        params.put("name", name == null ? "upload.bin" : name);
        return rpc("file.attach", params, 120000);
    }

    /** 回审批：choice = once / session / always / deny（按服务端给的 choices）。 */
    public void respondApproval(Object requestId, String choice, String reason) throws IOException {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("choice", choice);
        if (reason != null && !reason.isEmpty()) result.put("reason", reason);
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("jsonrpc", "2.0");
        frame.put("id", requestId);
        frame.put("result", result);
        if (ws == null) throw new IOException("未连接");
        ws.send(Json.str(frame));
        log("approval -> " + choice);
    }

    /** 新的事件通道（approval.request）回包：服务端要求这四个键，多一个少一个都算 invalid_params。 */
    public void respondApprovalRpc(String sessionId, Object executionGeneration, String promptId, String choice) throws Exception {
        respondApprovalRpc(sessionId, executionGeneration, promptId, choice, null);
    }

    /**
     * 事件通道回审批。*profile* 必须与建/恢复会话时用的一致：多 profile 网关按
     * ``params.profile`` 路由到对应的 sibling authority，不带就会落在 socket 自己的 profile 上，
     * 于是会话在那边不存在 → ``not_found``（手机上表现为「回审批失败：not_found」）。
     * 同 home 时服务端会把这个键剥掉，多传不会 invalid_params（实测）。
     */
    public void respondApprovalRpc(String sessionId, Object executionGeneration, String promptId,
                                   String choice, String profile) throws Exception {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("session_id", sessionId);
        params.put("execution_generation", executionGeneration);
        params.put("prompt_id", promptId);
        params.put("choice", choice);
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) params.put("profile", profile);
        rpc("approval.respond", params, 20000);
        log("approval.respond -> " + choice);
    }

    /**
     * 回一个问题卡（clarify 事件通道）。*answer*：
     *  - 单选：选项原文（内核会剥掉 "(Recommended)" 这类展示修饰）
     *  - 多选：JSON 数组字符串，例如 ["A","B"]
     *  - 空串 = 跳过
     * *profile* 与 respondApprovalRpc 同理：多 profile 网关靠它路由到会话所属 authority。
     */
    public void respondClarifyRpc(String sessionId, Object executionGeneration, String promptId,
                                  String answer, String profile) throws Exception {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("session_id", sessionId);
        params.put("execution_generation", executionGeneration);
        params.put("prompt_id", promptId);
        params.put("answer", answer == null ? "" : answer);
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) params.put("profile", profile);
        rpc("clarify.respond", params, 20000);
        log("clarify.respond -> " + (answer == null ? "" : answer));
    }

    /** 重连/接管时补拉还没处理的审批。 */
    public Map<String, Object> pendingApprovals(String sessionId) throws Exception {
        return pendingApprovals(sessionId, null);
    }

    public Map<String, Object> pendingApprovals(String sessionId, String profile) throws Exception {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("session_id", sessionId);
        if (profile != null && !profile.isEmpty() && !"default".equals(profile)) params.put("profile", profile);
        return rpc("approval.pending", params, 20000);
    }

    private static String encode(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return s;
        }
    }

    private static String snippet(String s) {
        if (s == null) return "";
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    private static final class Pending {
        final CountDownLatch latch = new CountDownLatch(1);
        Map<String, Object> result;
        RpcException error;
    }
}
