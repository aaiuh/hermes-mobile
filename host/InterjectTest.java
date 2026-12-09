/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，保留全部权利。
 */
import app.hermesmobile.core.HermesClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 插话发送的网关行为测试（真实网关，不是 mock）。
 *
 * 验证「插话发送」依赖的那个前提：**回合进行中提交新消息不会打断当前轮**，
 * 网关会把它排队（status=queued），这一轮结束后立刻执行。
 *
 * 用法：java InterjectTest <base> <user> <pass>
 *
 * 注意：会真的跑一个模型回合（耗额度），所以独立成一个测试，不并入 SmokeTest 的默认路径。
 */
public final class InterjectTest {

    private static int pass, fail;

    private static void ok(String label, boolean cond, String detail) {
        if (cond) {
            pass++;
            System.out.println("  [OK]   " + label + (detail == null ? "" : "  (" + detail + ")"));
        } else {
            fail++;
            System.out.println("  [FAIL] " + label + (detail == null ? "" : "  (" + detail + ")"));
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.out.println("用法: InterjectTest <base> <user> <pass>");
            System.exit(2);
        }
        String base = args[0], user = args[1], passwd = args[2];
        System.out.println("== 插话测试: " + base + " ==");

        HermesClient c = new HermesClient(base);
        c.login(user, passwd);
        c.connect(new HermesClient.Events() {
        });
        if (!c.awaitReady(20000)) {
            System.out.println("  [FAIL] WS 未就绪");
            System.exit(1);
        }
        ok("WS 就绪", true, null);

        String sid = null;
        try {
            Map<String, Object> created = c.createSession("default", null);
            sid = String.valueOf(created.get("session_id"));
            ok("新建会话", sid != null && !sid.isEmpty(), "sid=" + brief(sid));
            Thread.sleep(600);

            // 第一条：让模型跑久一点，便于观察「回合进行中」
            c.submit(sid, "请从 1 慢慢数到 15，每行只写一个数字，不要加任何说明。", "default");
            Thread.sleep(1500);

            // 插话：回合进行中再提交
            long t0 = System.currentTimeMillis();
            Map<String, Object> r = c.submit(sid, "插话：数到 3 就停下，然后只回一句「收到」。", "default");
            long elapsed = System.currentTimeMillis() - t0;
            String status = r == null ? "" : String.valueOf(r.get("status"));
            ok("回合进行中提交被接受", r != null, "用时 " + elapsed + "ms");
            ok("返回 status=queued（排队而非报错）", "queued".equals(status), "status=" + status);
            ok("插话不触发打断（未返回 error）", r != null && r.get("outcome") == null,
                    "outcome=" + (r == null ? "null" : r.get("outcome")));

            // 等两条都执行完。
            // 不能写死 sleep：模型快慢差别很大，18 秒在慢的时候不够，会造成假失败。
            // 这里轮询 resume 直到 running=false，最多等 60 秒。
            boolean stillRunning = true;
            long deadline = System.currentTimeMillis() + 120000;   // 插话会让这一轮多做工作，实测可到 60s+
            while (System.currentTimeMillis() < deadline) {
                Map<String, Object> rs = c.resume(sid, "default");
                Object rv = rs == null ? null : rs.get("running");
                stillRunning = Boolean.TRUE.equals(rv) || "true".equalsIgnoreCase(String.valueOf(rv));
                if (!stillRunning) break;
                Thread.sleep(2000);
            }

            List<Map<String, Object>> msgs = c.messages(sid, "default", 40);
            int userCount = 0;
            for (Map<String, Object> m : msgs) {
                if ("user".equals(String.valueOf(m.get("role")))) userCount++;
            }
            // 两条 user 消息都进了历史，说明插话没有被丢弃
            ok("两条用户消息都在历史里（插话未丢）", userCount >= 2, "user 消息数=" + userCount);

            ok("回合已结束（轮询至 running=false）", !stillRunning, "running=" + stillRunning);

        } finally {
            if (sid != null) {
                try {
                    c.deleteSession(sid, "default");
                    System.out.println("  [OK]   清理测试会话");
                } catch (Exception ignored) {
                }
            }
        }

        System.out.println("\n==== " + pass + " 通过, " + fail + " 失败 ====");
        System.exit(fail > 0 ? 1 : 0);
    }

    private static String brief(String s) {
        if (s == null) return "null";
        return s.length() > 18 ? s.substring(0, 18) + "…" : s;
    }
}
