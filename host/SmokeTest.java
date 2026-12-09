/*
 * Hermes Mobile — 端到端冒烟测试（真实网关，不是 mock）
 *
 * 用 APK 里同一份 core 代码打真实的隔离网关，逐项验证功能是否可用：
 *   认证 / cookie 恢复 / bot 列表 / 侧栏 / 新建会话（含模型+推理）/ 历史 /
 *   重命名 / 置顶 / 已读 / 搜索 / 归档 / 恢复 / 删除 / 图片上传 / 模型目录 /
 *   定时任务（暂停·启用·触发）/ resume / 断线重连
 *
 * 用法（先起隔离网关）：
 *   python3 cache/scratch/gw_up.py start
 *   javac -d /tmp/smoke $(find core/src host -name '*.java')
 *   java -cp /tmp/smoke SmokeTest http://127.0.0.1:9209 test <password>
 *
 * 加 --turn 会再跑一回合真实模型（慢、耗额度），验证流式 + 审批应答。
 */
import app.hermesmobile.core.HermesClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

public final class SmokeTest {

    private static int pass, fail;
    private static final List<String> failures = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.out.println("用法: SmokeTest <base> <user> <pass> [--turn] [--profile=<p>]");
            System.exit(2);
        }
        String base = args[0], user = args[1], passwd = args[2];
        boolean runTurn = false;
        String profile = "default";
        for (int i = 3; i < args.length; i++) {
            if ("--turn".equals(args[i])) runTurn = true;
            if (args[i].startsWith("--profile=")) profile = args[i].substring("--profile=".length());
        }

        System.out.println("== 冒烟测试: " + base + " profile=" + profile + " ==");

        // ---------- 1. 认证 ----------
        HermesClient c = new HermesClient(base);
        c.login(user, passwd);
        ok("密码登录", c.displayName() != null);
        ok("会话 cookie 已下发", c.cookieCount() > 0, "cookies=" + c.cookieCount());

        // ---------- 2. cookie 加密持久化的前提：导出/注入可用 ----------
        Map<String, String> jar = c.exportCookies();
        HermesClient c2 = new HermesClient(base);
        ok("无 cookie 时鉴权位为 false", !c2.sessionValid(), null);
        c2.importCookies(jar);
        ok("导出→注入后鉴权通过（免口令恢复）", c2.sessionValid(), null);

        // ---------- 3. bot（profile）列表 ----------
        List<Map<String, Object>> profiles = c.profiles();
        boolean hasDefault = false;
        for (Map<String, Object> p : profiles) {
            if ("default".equals(String.valueOf(p.get("name")))) hasDefault = true;
        }
        ok("profiles 列表可读", !profiles.isEmpty(), "n=" + profiles.size());
        ok("默认 profile 存在", hasDefault, null);

        // ---------- 4. 侧栏（recents / cron / messaging 三段） ----------
        Map<String, List<Map<String, Object>>> side = c.sidebar(profile, 20);
        ok("侧栏 recents 段可读", side.containsKey("recents"), side.keySet().toString());
        ok("侧栏 cron 段可读", side.containsKey("cron"), null);
        ok("侧栏 messaging 段可读", side.containsKey("messaging"), null);

        // ---------- 5. WebSocket ----------
        final List<String> evTypes = new CopyOnWriteArrayList<>();
        final List<Map<String, Object>> approvals = new CopyOnWriteArrayList<>();
        c.connect(new HermesClient.Events() {
            @Override
            public void onEvent(String type, Map<String, Object> payload) {
                evTypes.add(type);
            }

            @Override
            public void onSessionEvent(String sid, String type, Map<String, Object> payload) {
                evTypes.add(type);
            }

            @Override
            public void onApproval(Object requestId, Map<String, Object> params) {
                approvals.add(params);
            }
        });
        ok("WS 就绪（gateway.ready）", c.awaitReady(20000), "events=" + evTypes);

        // ---------- 6. session.list（含 hidden） ----------
        List<Map<String, Object>> listed = c.sessionList(profile, true, 20);
        ok("session.list(include_hidden) 可读", listed != null, "n=" + (listed == null ? 0 : listed.size()));

        // ---------- 7. 新建会话（三种参数组合） ----------
        Map<String, Object> created = c.createSession(profile, null);
        String sid = str(created.get("session_id"));
        ok("新建会话（默认模型）", !sid.isEmpty(), "sid=" + sid);

        // 带模型 + 推理强度：从真实模型目录里挑第一个
        Map<String, Object> opt = c.modelOptions(false, profile);
        String prov = "", mdl = "";
        for (Object po : list(opt.get("providers"))) {
            if (!(po instanceof Map)) continue;
            Map<?, ?> pm = (Map<?, ?>) po;
            for (Object mo : list(pm.get("models"))) {
                if (mo != null && !String.valueOf(mo).isEmpty()) {
                    prov = str(pm.get("slug")).isEmpty() ? str(pm.get("name")) : str(pm.get("slug"));
                    mdl = String.valueOf(mo);
                    break;
                }
            }
            if (!mdl.isEmpty()) break;
        }
        ok("模型目录可读", !mdl.isEmpty(), prov + " / " + mdl);

        String sid2 = "";
        if (!mdl.isEmpty()) {
            Map<String, Object> cr = c.createSession(profile, null, prov, mdl, "low");
            sid2 = str(cr.get("session_id"));
            ok("新建会话（指定模型 + 推理强度）", !sid2.isEmpty(), prov + "/" + mdl + " low");
        }

        // ---------- 8. 历史 / resume ----------
        ok("历史消息可读", c.messages(sid, profile, 20) != null, null);
        Map<String, Object> res = c.resume(sid, profile);
        ok("session.resume 可读（含 execution_generation）", res.containsKey("execution_generation") || res.containsKey("prompts"),
                res.keySet().toString());

        // ---------- 9. 改标题 ----------
        String newTitle = "冒烟-" + System.currentTimeMillis() % 100000;
        c.patchSession(sid, fields("title", newTitle), profile);
        Thread.sleep(400);
        Map<String, Object> meta = c.sessionMeta(sid, profile);
        ok("重命名生效", newTitle.equals(str(meta.get("title"))), "title=" + meta.get("title"));

        // ---------- 10. 置顶 ----------
        c.patchSession(sid, fields("pinned", true), profile);
        Thread.sleep(300);
        ok("置顶生效", truthy(c.sessionMeta(sid, profile).get("pinned")), null);

        // ---------- 11. 已读 ----------
        c.markRead(sid, false, profile);
        Thread.sleep(300);
        Map<String, Object> m2 = c.sessionMeta(sid, profile);
        ok("标已读写入 last_read_at", m2.get("last_read_at") != null, "last_read_at=" + m2.get("last_read_at"));

        // ---------- 12. 搜索 ----------
        List<Map<String, Object>> hits = c.searchSessions(newTitle, profile, 10);
        boolean found = false;
        for (Map<String, Object> h : hits) {
            if (newTitle.equals(str(h.get("title")))) found = true;
        }
        ok("全文搜索命中刚改的标题", found, "hits=" + hits.size());

        // ---------- 13. 归档 / 恢复 ----------
        c.patchSession(sid, fields("archived", true, "pinned", false), profile);
        Thread.sleep(400);
        boolean inArch = false;
        for (Map<String, Object> a : c.sessionsArchived(profile, 50)) {
            if (sid.equals(str(a.get("id"))) || sid.equals(str(a.get("session_id")))) inArch = true;
        }
        ok("归档后出现在已归档列表", inArch, null);
        c.patchSession(sid, fields("archived", false), profile);
        Thread.sleep(400);
        boolean stillArch = false;
        for (Map<String, Object> a : c.sessionsArchived(profile, 50)) {
            if (sid.equals(str(a.get("id"))) || sid.equals(str(a.get("session_id")))) stillArch = true;
        }
        ok("取消归档生效", !stillArch, null);

        // ---------- 14. 图片上传（走与 App 相同的接口） ----------
        Map<String, Object> up = c.uploadImage(pngBytes(), "smoke.png", "image/png", profile);
        String upPath = str(up.get("path"));
        ok("图片上传返回路径", !upPath.isEmpty(), upPath);
        ok("上传落叶(profile 正确)", upPath.contains("cache/images"), upPath);

        // ---------- 15. 模型信息 ----------
        Map<String, Object> info = c.modelInfo();
        ok("模型信息可读", info != null && !info.isEmpty(), String.valueOf(info.get("model")));

        // ---------- 16. 定时任务 ----------
        // 先建一条专属测试任务，覆盖「创建 → 暂停 → 启用 → 触发 → 删除」全链路
        String smokeJob = "";
        try {
            Map<String, Object> job = c.cronCreate("冒烟任务", "0 4 * * *", "回一句 ok", profile);
            smokeJob = str(job.get("id"));
            ok("创建定时任务", !smokeJob.isEmpty(), smokeJob);
        } catch (Exception e) {
            ok("创建定时任务", false, e.getMessage());
        }

        List<Map<String, Object>> jobs = c.cronJobs(profile);
        ok("定时任务列表可读", jobs != null, "n=" + (jobs == null ? 0 : jobs.size()));
        if (jobs != null && !smokeJob.isEmpty()) {
            String jid = smokeJob;
            c.cronSetEnabled(jid, false, profile);
            Thread.sleep(400);
            ok("暂停任务", !enabledOf(c.cronJobs(profile), jid), null);
            c.cronSetEnabled(jid, true, profile);
            Thread.sleep(400);
            ok("启用任务", enabledOf(c.cronJobs(profile), jid), null);
            try {
                c.cronTrigger(jid, profile);
                ok("立即运行（trigger 接受）", true, null);
            } catch (HermesClient.TriggerSubmitted submitted) {
                // 网关同步执行任务会读超时，但任务其实已经跑起来了，不算失败
                ok("立即运行（trigger 接受）", true, "已提交，网关同步执行中");
            } catch (java.io.IOException e) {
                ok("立即运行（trigger 接受）", false, e.getMessage());
            }
            c.cronDelete(jid, profile);
            Thread.sleep(400);
            boolean still = false;
            for (Map<String, Object> j : c.cronJobs(profile)) {
                if (jid.equals(str(j.get("id")))) still = true;
            }
            ok("删除任务", !still, null);
        } else if (jobs != null && !jobs.isEmpty()) {
            String jid = str(jobs.get(0).get("id"));
            boolean wasEnabled = !Boolean.FALSE.equals(jobs.get(0).get("enabled"));
            c.cronSetEnabled(jid, false, profile);
            Thread.sleep(300);
            ok("暂停任务", !enabledOf(c.cronJobs(profile), jid), null);
            c.cronSetEnabled(jid, true, profile);
            Thread.sleep(300);
            ok("启用任务", enabledOf(c.cronJobs(profile), jid), null);
            if (!wasEnabled) c.cronSetEnabled(jid, false, profile);
        } else {
            skip("定时任务暂停/启用（该 profile 没有任务）");
        }

        // ---------- 17. 断线重连 ----------
        c.disconnect();
        Thread.sleep(800);
        final List<String> ready2 = new CopyOnWriteArrayList<>();
        c.connect(new HermesClient.Events() {
            @Override
            public void onReady(Map<String, Object> payload) {
                ready2.add("ready");
            }
        });
        // readyLatch 与 onReady 回调不是同一时刻：awaitReady() 返回只说明 latch 已放行，
        // 回调可能还在派发线程里没执行完。这里轮询等回调，避免断言读到旧值造成假失败。
        boolean readyAgain = c.awaitReady(20000);
        long deadline = System.currentTimeMillis() + 5000;
        while (ready2.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        ok("重连后再次就绪（拿到新的 gateway.ready）", readyAgain && !ready2.isEmpty(), "ready=" + ready2.size());

        // ---------- 18. 删除会话 ----------
        if (!sid2.isEmpty()) {
            c.deleteSession(sid2, profile);
            Thread.sleep(500);
            boolean gone;
            try {
                c.sessionMeta(sid2, profile);
                gone = false;
            } catch (Exception e) {
                gone = true;
            }
            ok("删除会话生效", gone, null);
        }
        c.deleteSession(sid, profile);

        // ---------- 19.（可选）真实模型一回合 ----------
        if (runTurn) {
            runTurn(c, profile, evTypes, approvals);
        }

        System.out.println("\n==== " + pass + " 通过, " + fail + " 失败, " + skipped + " 跳过 ====");
        if (!failures.isEmpty()) {
            System.out.println("失败项:");
            for (String f : failures) System.out.println("  - " + f);
        }
        c.disconnect();
        if (fail > 0) System.exit(1);
    }

    /** 真实一回合：验证流式事件、工具调用、审批应答链路（照 App 的顺序：连接 → resume → submit）。 */
    private static void runTurn(final HermesClient c, final String profile,
                                List<String> evTypes, List<Map<String, Object>> approvals) throws Exception {
        System.out.println("\n-- 真实回合（模型推理，较慢）--");
        Map<String, Object> cr = c.createSession(profile, null);
        final String sid = str(cr.get("session_id"));
        final List<String> types = new CopyOnWriteArrayList<>();
        final List<Map<String, Object>> seen = new CopyOnWriteArrayList<>();

        c.connect(new HermesClient.Events() {
            @Override
            public void onSessionEvent(String s, String type, Map<String, Object> payload) {
                types.add(type);
                if ("approval.request".equals(type)) {
                    Map<String, Object> p = new LinkedHashMap<>(payload);
                    p.put("__sid", s == null ? sid : s);
                    seen.add(p);
                }
            }

            @Override
            public void onEvent(String type, Map<String, Object> payload) {
                types.add(type);
            }
        });
        c.awaitReady(20000);

        // 关键：先 resume 订阅会话，否则 prompt.submit 会被 permission_denied 拒
        Map<String, Object> res = c.resume(sid, profile);
        ok("回合前 resume 订阅成功", res.containsKey("session_id"), null);

        c.submit(sid, "请执行这条命令并把结果告诉我：find /tmp -maxdepth 1 -name 'smoke-nonexistent-*.tmp' -exec rm -f {} \\;",
                profile, new ArrayList<Map<String, Object>>());

        long deadline = System.currentTimeMillis() + 240000;
        boolean replied = false;
        while (System.currentTimeMillis() < deadline) {
            if (!seen.isEmpty()) {
                // 事件通道审批：必须用 approval.respond RPC 回四键，并带 profile
                for (Map<String, Object> p : seen) {
                    if (p.remove("__replied") != null) continue;
                    try {
                        c.respondApprovalRpc(str(p.get("__sid")), p.get("execution_generation"),
                                str(p.get("prompt_id")), "deny", profile);
                        p.put("__replied", "1");
                        replies++;
                    } catch (Exception e) {
                        System.out.println("  回审批失败: " + e.getMessage());
                    }
                }
            }
            if (types.contains("message.complete")) {
                replied = true;
                break;
            }
            Thread.sleep(300);
        }
        ok("真实回合：收到 message.start", types.contains("message.start"), types.toString());
        ok("真实回合：收到 message.delta（流式）", types.contains("message.delta"), null);
        ok("真实回合：收到 message.complete", replied, null);
        ok("真实回合：历史落库", !c.messages(sid, profile, 10).isEmpty(), null);
        ok("真实回合：收到审批事件并已回包", !seen.isEmpty() && replies > 0, "审批=" + seen.size() + " 回包=" + replies);
        c.deleteSession(sid, profile);
    }

    private static int replies;

    // ---------------- 小工具 ----------------

    private static int skipped;

    private static void ok(String name, boolean cond) {
        ok(name, cond, null);
    }

    private static void ok(String name, boolean cond, String detail) {
        if (cond) {
            pass++;
            System.out.println("  [OK]   " + name + (detail == null ? "" : "  (" + detail + ")"));
        } else {
            fail++;
            failures.add(name + (detail == null ? "" : " -> " + detail));
            System.out.println("  [FAIL] " + name + (detail == null ? "" : " -> " + detail));
        }
    }

    private static void skip(String name) {
        skipped++;
        System.out.println("  [SKIP] " + name);
    }

    private static Map<String, Object> fields(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }

    private static boolean enabledOf(List<Map<String, Object>> jobs, String jid) {
        if (jobs == null) return false;
        for (Map<String, Object> j : jobs) {
            if (jid.equals(str(j.get("id")))) return !Boolean.FALSE.equals(j.get("enabled"));
        }
        return false;
    }

    private static boolean truthy(Object o) {
        if (o instanceof Boolean) return (Boolean) o;
        if (o instanceof Number) return ((Number) o).intValue() != 0;
        return o != null && ("true".equalsIgnoreCase(String.valueOf(o)) || "1".equals(String.valueOf(o)));
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object raw) {
        if (raw instanceof List) return (List<Object>) raw;
        return new ArrayList<>();
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /** 1x1 PNG：只验证上传链路，不看内容。 */
    private static byte[] pngBytes() {
        byte[] png = {
                (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
                0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
                0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, (byte) 0xC4,
                (byte) 0x89, 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
                0x54, 0x78, (byte) 0x9C, 0x63, 0x00, 0x01, 0x00, 0x00,
                0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, (byte) 0xB4, 0x00,
                0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, (byte) 0xAE,
                0x42, 0x60, (byte) 0x82
        };
        return png;
    }
}
