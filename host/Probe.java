/*
 * 冒烟辅助探针：给 UI 测试造数据用（不属于 App，只在自测时跑）。
 *
 *   Probe cron-create <base> <user> <pass> <profile> <name> <schedule>
 *   Probe submit      <base> <user> <pass> <profile> <sessionId> <text...>
 */
import app.hermesmobile.core.HermesClient;

import java.util.ArrayList;
import java.util.Map;

public final class Probe {

    public static void main(String[] args) throws Exception {
        if (args.length < 5) {
            System.out.println("cron-create <base> <user> <pass> <profile> <name> <schedule>");
            System.out.println("submit <base> <user> <pass> <profile> <sid> <text>");
            System.exit(2);
        }
        String cmd = args[0], base = args[1], user = args[2], pass = args[3], profile = args[4];
        HermesClient c = new HermesClient(base);
        c.login(user, pass);

        if ("cron-create".equals(cmd)) {
            Map<String, Object> job = c.cronCreate(args[5], args[6], "回一句 ok", profile);
            System.out.println("job=" + job);
            return;
        }
        if ("title".equals(cmd)) {
            c.connect(new HermesClient.Events() { });
            if (!c.awaitReady(20000)) throw new IllegalStateException("ws 未就绪");
            java.util.List<java.util.Map<String, Object>> rows = c.sessionByTitle(args[5], profile);
            System.out.println("按标题 '" + args[5] + "' 命中 " + rows.size() + " 行");
            for (java.util.Map<String, Object> r : rows) System.out.println("   " + r);
            c.disconnect();
            return;
        }
        if ("list".equals(cmd)) {
            c.connect(new HermesClient.Events() { });
            if (!c.awaitReady(20000)) throw new IllegalStateException("ws 未就绪");
            java.util.List<java.util.Map<String, Object>> rows = c.sessionList(profile, true, 200);
            System.out.println("session.list 行数=" + rows.size());
            for (java.util.Map<String, Object> r : rows) {
                System.out.println("   hidden=" + r.get("hidden") + " pinned=" + r.get("pinned")
                        + " title=" + r.get("title") + " id=" + r.get("id"));
            }
            c.disconnect();
            return;
        }
        if ("submit".equals(cmd)) {
            final String sid = args[5];
            StringBuilder sb = new StringBuilder();
            for (int i = 6; i < args.length; i++) sb.append(i == 6 ? "" : " ").append(args[i]);
            c.connect(new HermesClient.Events() { });
            if (!c.awaitReady(20000)) throw new IllegalStateException("ws 未就绪");
            c.resume(sid, profile);
            c.submit(sid, sb.toString(), profile, new ArrayList<Map<String, Object>>());
            System.out.println("submitted sid=" + sid);
            // 等事件推完再退出，避免连接提前断掉把消息丢了
            Thread.sleep(1500);
            c.disconnect();
            return;
        }
        System.out.println("未知子命令: " + cmd);
        System.exit(2);
    }
}
