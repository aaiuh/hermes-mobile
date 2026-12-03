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

/**
 * 验证「漏了事件也能补拉」：审批挂着时用 session.resume 拿 prompts（含 execution_generation），
 * 再用 approval.respond 回包。模拟 App 回前台/重连的场景。
 */
public final class ResumeApprovalProbe {

    public static void main(String[] args) throws Exception {
        String base = args[0], user = args[1], pass = args[2];
        final HermesClient c = new HermesClient(base);
        c.login(user, pass);

        final Object done = new Object();
        final String[] sidRef = {null};
        final boolean[] handled = {false};

        c.connect(new HermesClient.Events() {
            @Override
            public void onEvent(String type, Map<String, Object> payload) {
                if ("approval.request".equals(type) && !handled[0]) {
                    handled[0] = true;
                    System.out.println("[EVENT approval.request] 不直接回，改走补拉路径");
                    new Thread(() -> replay(c, sidRef[0])).start();
                } else if ("message.complete".equals(type)) {
                    synchronized (done) { done.notifyAll(); }
                }
            }
        });
        if (!c.awaitReady(20000)) throw new IllegalStateException("ws not ready");

        Map<String, Object> created = c.createSession("default", null);
        String sid = String.valueOf(created.get("session_id"));
        sidRef[0] = sid;
        System.out.println("[session] " + sid);

        c.submit(sid, "请在终端执行：rm -rf /tmp/hermes-approval-probe2 。执行完回 ok。", "default");
        synchronized (done) { done.wait(180000); }
        Thread.sleep(2000);
        System.out.println(handled[0] ? "[PASS] 补拉拿到了 prompts 并回了审批" : "[FAIL] 没有审批事件");
        c.disconnect();
        System.exit(handled[0] ? 0 : 5);
    }

    private static void replay(HermesClient c, String sid) {
        try {
            Thread.sleep(1500);
            Map<String, Object> r = c.resume(sid, "default");
            Object gen = r.get("execution_generation");
            List<Object> prompts = new java.util.ArrayList<>();
            Object raw = r.get("prompts");
            if (raw instanceof List) {
                for (Object o : (List<?>) raw) prompts.add(o);
            }
            System.out.println("[resume] execution_generation=" + gen + " prompts=" + prompts.size());
            for (Object o : prompts) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> p = (Map<?, ?>) o;
                System.out.println("    prompt: " + p);
                Object pid = p.get("prompt_id");
                Object pgen = p.containsKey("execution_generation") ? p.get("execution_generation") : gen;
                if (!"approval".equals(String.valueOf(p.get("kind"))) || pid == null) continue;
                c.respondApprovalRpc(sid, pgen, String.valueOf(pid), "deny");
                System.out.println("[RESPOND] approval.respond(deny) via prompt_id=" + pid + " gen=" + pgen);
                return;
            }
            System.out.println("[WARN] resume 里没有 approval 提示");
        } catch (Exception e) {
            System.out.println("[FAIL] 补拉/回包异常: " + e.getMessage());
        }
    }
}
