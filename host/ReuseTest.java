/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
import app.hermesmobile.core.HermesClient;

import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 连接复用测试（真实网关）。
 *
 * 验证「切后台回来不该重新握手」依赖的前提：
 *  1. 连接活着时，重复 connect() 不会重新握手（socket 复用）
 *  2. setEvents(null) 后重新挂回调，无需重连也能收到事件
 *  3. 空闲连接不会被服务端主动断开（不能靠「反正会断」来解释重连）
 *
 * 用法：java ReuseTest <base> <user> <pass>
 */
public final class ReuseTest {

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
            System.out.println("用法: ReuseTest <base> <user> <pass>");
            System.exit(2);
        }
        String base = args[0], user = args[1], passwd = args[2];
        System.out.println("== 连接复用测试: " + base + " ==");

        HermesClient c = new HermesClient(base);
        c.login(user, passwd);

        final AtomicInteger readyCount = new AtomicInteger();
        final CopyOnWriteArrayList<String> events = new CopyOnWriteArrayList<>();
        HermesClient.Events ev = new HermesClient.Events() {
            @Override
            public void onReady(Map<String, Object> payload) {
                readyCount.incrementAndGet();
            }

            @Override
            public void onSessionEvent(String sid, String type, Map<String, Object> payload) {
                events.add(type);
            }
        };

        c.connect(ev);
        ok("首次就绪", c.awaitReady(20000), null);
        ok("首次 ready 回调触发一次", readyCount.get() == 1, "count=" + readyCount.get());

        // 1) 连接活着时重复 connect —— 这是「切后台回来」会走到的路径
        int before = readyCount.get();
        c.connect(ev);
        Thread.sleep(500);
        ok("连接活着时重复 connect 不重新握手",
                c.isConnected() && readyCount.get() == before,
                "ready 回调次数 " + before + " -> " + readyCount.get());

        // 2) setEvents(null) 后回挂 —— 界面重建时的真实路径
        c.setEvents(null);
        Thread.sleep(300);
        ok("摘掉回调后连接仍在", c.isConnected(), null);
        c.setEvents(ev);
        ok("重新挂回调后仍就绪（无需重连）", c.awaitReady(2000), null);

        // 3) 空闲不被服务端断开（否则重连就是网关逼的，而不是客户端）
        Thread.sleep(8000);
        ok("空闲 8 秒后连接仍在", c.isConnected(), null);

        System.out.println("\n==== " + pass + " 通过, " + fail + " 失败 ====");
        System.exit(fail > 0 ? 1 : 0);
    }
}
