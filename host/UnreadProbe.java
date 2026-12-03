/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
 */
import app.hermesmobile.core.HermesClient;

import java.util.List;
import java.util.Map;

/** 未读水位自测：建会话 → markRead(false) → 复查 last_read_at 是否落库。 */
public final class UnreadProbe {

    public static void main(String[] args) throws Exception {
        String base = args.length > 0 ? args[0] : "http://127.0.0.1:9209";
        String user = args.length > 1 ? args[1] : "test";
        String pass = args.length > 2 ? args[2] : System.getenv().getOrDefault("PROBE_PASS", "");

        HermesClient c = new HermesClient(base);
        c.login(user, pass);
        System.out.println("[login] ok");

        c.connect(new HermesClient.Events() {});
        if (!c.awaitReady(20000)) throw new IllegalStateException("ws not ready");
        System.out.println("[ws] ready");

        Map<String, Object> created = c.createSession("default", null);
        String sid = String.valueOf(created.get("session_id"));
        System.out.println("[session] " + sid);

        List<Map<String, Object>> before = c.sessions("default", 5, 0);
        for (Map<String, Object> r : before) {
            if (sid.equals(String.valueOf(r.get("id")))) {
                System.out.println("[before] last_read_at=" + r.get("last_read_at")
                        + " last_active=" + r.get("last_active"));
            }
        }

        c.markRead(sid, false, "default");
        System.out.println("[markRead] ok");

        List<Map<String, Object>> after = c.sessions("default", 5, 0);
        for (Map<String, Object> r : after) {
            if (sid.equals(String.valueOf(r.get("id")))) {
                Object lr = r.get("last_read_at");
                System.out.println("[after]  last_read_at=" + lr + " last_active=" + r.get("last_active"));
                System.out.println(lr == null ? "[FAIL] 没有写入 last_read_at" : "[PASS] last_read_at 已写入");
            }
        }
        System.exit(0);
    }
}
