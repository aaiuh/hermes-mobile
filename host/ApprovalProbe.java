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

/**
 * 验证事件通道审批：approval.request 事件 → approval.respond 回包（deny）。
 * 用法：java ApprovalProbe <base> <user> <pass>
 */
public final class ApprovalProbe {

    public static void main(String[] args) throws Exception {
        String base = args[0], user = args[1], pass = args[2];
        final HermesClient c = new HermesClient(base);
        c.login(user, pass);

        final Object done = new Object();
        final Object[] got = {null, null};   // prompt_id, execution_generation
        final int[] cardCount = {0};
        final String[] sidRef = {null};

        c.connect(new HermesClient.Events() {
            @Override
            public void onEvent(String type, Map<String, Object> payload) {
                if ("approval.request".equals(type)) {
                    cardCount[0]++;
                    Object pid = payload.get("prompt_id");
                    Object gen = payload.get("execution_generation");
                    got[0] = pid;
                    got[1] = gen;
                    System.out.println("[EVENT approval.request] prompt_id=" + pid + " gen=" + gen
                            + " choices=" + payload.get("choices"));
                    System.out.println("    command: " + payload.get("command"));
                    try {
                        // 不能在 WS 读线程里同步 rpc（会等自己读回包而死锁）—— 换线程发
                        final String pid2 = String.valueOf(pid);
                        final Object gen2 = gen;
                        new Thread(() -> {
                            try {
                                c.respondApprovalRpc(sidRef[0], gen2, pid2, "deny");
                                System.out.println("[RESPOND] approval.respond choice=deny 已发");
                            } catch (Exception e) {
                                System.out.println("[FAIL] approval.respond 报错: " + e.getMessage());
                            }
                        }).start();
                    } catch (Exception e) {
                        System.out.println("[FAIL] approval.respond 报错: " + e.getMessage());
                    }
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

        c.submit(sid, "请在终端执行命令：rm -rf /tmp/hermes-approval-probe 。它是我建的测试目录，执行完回 ok。", "default");
        synchronized (done) { done.wait(180000); }
        Thread.sleep(3000);
        System.out.println("[frames] approval.request × " + cardCount[0]);
        c.disconnect();
        System.exit(cardCount[0] > 0 ? 0 : 4);
    }
}
