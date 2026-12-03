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

/** 桌面端协议自测：登录 → 列会话 → 连 WS → 新建会话 → 发消息 → 打印流式回复。 */
public final class CoreProbe {

    public static void main(String[] args) throws Exception {
        String base = args.length > 0 ? args[0] : "http://127.0.0.1:9203";
        String user = args.length > 1 ? args[1] : "test";
        String pass = args.length > 2 ? args[2] : System.getenv().getOrDefault("PROBE_PASS", "");
        String text = args.length > 3 ? args[3] : "只回复两个字：收到";

        HermesClient c = new HermesClient(base);
        c.login(user, pass);
        System.out.println("[login] ok, me=" + c.me());

        List<Map<String, Object>> profiles = c.profiles();
        System.out.println("[profiles] " + profiles.size());
        for (Map<String, Object> p : profiles) System.out.println("   - " + p.get("name") + " " + p.get("is_default"));

        System.out.println("[sessions] " + c.sessions("default", 5, 0).size());

        final StringBuilder reply = new StringBuilder();
        final StringBuilder thinking = new StringBuilder();
        final Object done = new Object();
        final boolean[] closed = {false};

        c.connect(new HermesClient.Events() {
            @Override
            public void onReady(Map<String, Object> payload) {
                System.out.println("[ws] gateway.ready");
            }

            @Override
            public void onEvent(String type, Map<String, Object> payload) {
                if ("message.start".equals(type)) {
                    reply.setLength(0);
                    System.out.println("[event] message.start");
                } else if ("message.delta".equals(type)) {
                    Object t = payload.get("text");
                    if (t != null) reply.append(t);
                } else if ("thinking.delta".equals(type)) {
                    Object t = payload.get("text");
                    if (t != null) thinking.append(t);
                } else if ("message.complete".equals(type)) {
                    System.out.println("[event] message.complete");
                    synchronized (done) { done.notifyAll(); }
                } else if ("gateway.ready".equals(type)) {
                    return;
                } else {
                    System.out.println("[event] " + type);
                }
            }

            @Override
            public void onClosed(int code, String reason) {
                System.out.println("[ws] closed " + code + " " + reason);
                synchronized (closed) { closed[0] = true; }
            }

            @Override
            public void onError(Throwable error) {
                System.out.println("[ws] error " + error);
            }
        });

        if (!c.awaitReady(20000)) throw new IllegalStateException("等不到 gateway.ready");

        Map<String, Object> created = c.createSession("default", null);
        String sid = String.valueOf(created.get("session_id"));
        System.out.println("[create] " + sid);

        c.submit(sid, text, "default");
        synchronized (done) {
            done.wait(120000);
        }
        System.out.println("=== 回复 ===");
        System.out.println(reply);
        System.out.println("=== thinking 长度 " + thinking.length() + " ===");
        System.out.println("[sessions after] " + c.sessions("default", 3, 0).size());
        c.disconnect();
        System.exit(0);
    }
}
