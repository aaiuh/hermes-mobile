/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
 */
import app.hermesmobile.core.HermesClient;

import java.util.LinkedHashMap;
import java.util.Map;

/** 验证附件链路：登录 → WS → 建会话 → image.attach_bytes → prompt.submit → 等回复。 */
public final class AttachProbe {

    public static void main(String[] args) throws Exception {
        String base = args.length > 0 ? args[0] : "http://127.0.0.1:9203";
        HermesClient c = new HermesClient(base);
        c.login(args.length > 1 ? args[1] : "test", args.length > 2 ? args[2] : System.getenv().getOrDefault("PROBE_PASS", ""));

        final Object done = new Object();
        final StringBuilder reply = new StringBuilder();
        c.connect(new HermesClient.Events() {
            @Override
            public void onEvent(String type, Map<String, Object> payload) {
                if ("message.delta".equals(type)) {
                    Object t = payload.get("text");
                    if (t != null) reply.append(t);
                } else if ("message.complete".equals(type)) {
                    synchronized (done) { done.notifyAll(); }
                }
            }
        });
        if (!c.awaitReady(20000)) throw new IllegalStateException("ws not ready");

        Map<String, Object> created = c.createSession("default", null);
        String sid = String.valueOf(created.get("session_id"));
        System.out.println("[session] " + sid);

        Map<String, Object> attached = c.attachImage(sid, ProbeFixtures.PNG, "probe.png", ".png");
        System.out.println("[attach] " + attached);

        c.submit(sid, "这张图是什么颜色？只回颜色名。", "default");
        synchronized (done) { done.wait(120000); }
        System.out.println("[reply] " + reply);
        c.disconnect();
        System.exit(0);
    }
}
