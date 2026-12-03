/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
 */
import app.hermesmobile.core.HermesClient;

import java.util.Map;

/** 验证 todo 进度事件：登录 → 建会话 → 让 agent 用 todo_list → 抓 todo.updated 帧 → 再看 resume 的 todo_state。 */
public final class TodoProbe {

    public static void main(String[] args) throws Exception {
        String base = args[0], user = args[1], pass = args[2];
        HermesClient c = new HermesClient(base);
        c.login(user, pass);

        final Object done = new Object();
        final int[] todoFrames = {0};
        final int[] deltaChars = {0};
        c.connect(new HermesClient.Events() {
            @Override
            public void onEvent(String type, Map<String, Object> payload) {
                if ("todo.updated".equals(type)) {
                    todoFrames[0]++;
                    Object todos = payload.get("todos");
                    int n = (todos instanceof java.util.List) ? ((java.util.List<?>) todos).size() : -1;
                    System.out.println("[EVENT todo.updated] revision=" + payload.get("revision")
                            + " count=" + n + " keys=" + payload.keySet());
                    if (todos instanceof java.util.List) {
                        for (Object o : (java.util.List<?>) todos) {
                            if (o instanceof Map) {
                                Map<?, ?> m = (Map<?, ?>) o;
                                System.out.println("    - " + m.get("status") + " | " + m.get("content"));
                            }
                        }
                    }
                } else if ("message.delta".equals(type)) {
                    deltaChars[0]++;
                } else if ("message.complete".equals(type)) {
                    synchronized (done) { done.notifyAll(); }
                }
            }
        });
        if (!c.awaitReady(20000)) throw new IllegalStateException("ws not ready");

        Map<String, Object> created = c.createSession("default", null);
        String sid = String.valueOf(created.get("session_id"));
        System.out.println("[session] " + sid);

        c.submit(sid, "请调用 todo_list 工具：建两条待办 A 和 B，然后把 A 标记成 completed。最后只回一个字：好。", "default");
        synchronized (done) { done.wait(150000); }
        Thread.sleep(4000);

        System.out.println("[frames] todo.updated × " + todoFrames[0] + "  (message.delta × " + deltaChars[0] + ")");
        Map<String, Object> resumed = c.resume(sid, "default");
        Object state = resumed == null ? null : resumed.get("todo_state");
        System.out.println("[resume.todo_state] " + state);
        c.disconnect();
        System.out.println(todoFrames[0] > 0 ? "[PASS] 收到 todo.updated" : "[WARN] 没收到 todo.updated（模型可能没调 todo_list）");
        System.exit(0);
    }
}
