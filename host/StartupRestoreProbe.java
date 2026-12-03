/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
 */
import app.hermesmobile.core.HermesClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 启动恢复自测：验证「上次会话不在侧栏列表里时，客户端仍能按 id 直接恢复」。
 * 造一条 hidden + pinned 的会话（模拟 bot 自身的隐藏会话），逐条核对服务端行为。
 * 用法：java StartupRestoreProbe <baseUrl> <user> <password>
 */
public class StartupRestoreProbe {

    static final List<String> FAILS = new ArrayList<>();

    static void ok(String n, String detail) {
        System.out.println("PASS  " + n + (detail == null ? "" : " :: " + detail));
    }

    static void bad(String n, String why) {
        FAILS.add(n + " :: " + why);
        System.out.println("FAIL  " + n + " :: " + why);
    }

    static String sid(Map<String, Object> row) {
        Object a = row.get("session_id");
        if (a == null || String.valueOf(a).isEmpty()) a = row.get("id");
        return a == null ? "" : String.valueOf(a);
    }

    public static void main(String[] args) throws Exception {
        String base = args[0], user = args[1], pass = args[2];
        HermesClient c = new HermesClient(base);
        String profile = "";
        String created = "";
        try {
            c.login(user, pass);
            ok("login", "cookies=" + c.cookieCount());

            c.connect(new HermesClient.Events() {
            });
            if (!c.awaitReady(20000)) {
                bad("ws.ready", "timeout");
                return;
            }
            ok("ws.ready", "");

            Map<String, Object> made = c.createSession(profile, null);
            created = sid(made);
            if (created.isEmpty()) {
                bad("session.create", "no id in " + made);
                return;
            }
            ok("session.create", created);

            // 变成 bot 自身隐藏会话的样子：hidden + pinned
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("title", "Bot Chat");
            f.put("pinned", true);
            f.put("hidden", true);
            c.patchSession(created, f, profile);
            ok("patch hidden+pinned", "");

            // 1) 侧栏切片：不该出现（模拟冷启动时 App 拿到的 recents）
            boolean inRecents = false;
            Map<String, List<Map<String, Object>>> sl = c.sidebar(profile, 80);
            for (Map<String, Object> r : sl.get("recents")) {
                if (created.equals(sid(r))) inRecents = true;
            }
            if (inRecents) bad("recents 不含隐藏会话", "still listed");
            else ok("recents 不含隐藏会话", "正如冷启动时看到的那样");

            // 2) REST 列表也不该出现（旧逻辑的退化来源）
            boolean inList = false;
            for (Map<String, Object> r : c.sessions(profile, 50, 0)) {
                if (created.equals(sid(r))) inList = true;
            }
            if (inList) bad("REST 列表不含隐藏会话", "still listed");
            else ok("REST 列表不含隐藏会话", "");

            // 3) 模拟旧逻辑：want 不在列表里时退化成"列表最近一条"（会打开别的会话/直接新建）
            String second = "";
            Map<String, Object> v = c.createSession(profile, null);
            second = sid(v);
            if (!second.isEmpty()) {
                Map<String, Object> vf = new LinkedHashMap<>();
                vf.put("title", "可见会话");
                c.patchSession(second, vf, profile);
            }
            String oldPick = "";
            List<Map<String, Object>> recents2 = c.sidebar(profile, 80).get("recents");
            for (Map<String, Object> r : recents2) {
                if (created.equals(sid(r))) {
                    oldPick = created;
                    break;
                }
            }
            if (oldPick.isEmpty() && !recents2.isEmpty()) oldPick = sid(recents2.get(0));
            if (created.equals(oldPick)) {
                bad("旧逻辑会误判", "居然在列表里找到了隐藏会话");
            } else {
                ok("旧逻辑会误判（复现）", "want=" + created.substring(0, 12) + "… 实际会打开 "
                        + (oldPick.isEmpty() ? "新建会话" : oldPick.substring(0, 12) + "…"));
            }

            // 4) 新逻辑：按 id 取详情 —— 必须能拿到（修法的关键一步）
            Map<String, Object> meta = c.sessionMeta(created, profile);
            if (!created.equals(sid(meta))) {
                bad("sessionMeta 按 id 恢复", "id mismatch: " + sid(meta));
            } else {
                Object pin = meta.get("pinned"), hid = meta.get("hidden");
                boolean pinned = Boolean.TRUE.equals(pin) || "1".equals(String.valueOf(pin));
                boolean hidden = Boolean.TRUE.equals(hid) || "1".equals(String.valueOf(hid));
                if (pinned && hidden) ok("sessionMeta 按 id 恢复", "pinned+hidden 都读到了");
                else bad("sessionMeta 按 id 恢复", "pinned=" + pin + " hidden=" + hid);
            }

            // 5) 恢复会话要能读历史、能 resume（打开它之后就是正常会话）
            int msgs = c.messages(created, profile, 20).size();
            ok("messages(hidden)", "条数=" + msgs);
            Map<String, Object> res = c.resume(created, profile);
            if (res == null) bad("resume(hidden)", "null");
            else ok("resume(hidden)", "keys=" + res.keySet());
            if (!second.isEmpty()) {
                try {
                    c.deleteSession(second, profile);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception e) {
            bad("probe", e.toString());
        } finally {
            // 清理：还原标志并删掉这条测试会话
            if (!created.isEmpty()) {
                try {
                    Map<String, Object> f = new LinkedHashMap<>();
                    f.put("hidden", false);
                    f.put("pinned", false);
                    c.patchSession(created, f, profile);
                } catch (Exception ignored) {
                }
                try {
                    c.deleteSession(created, profile);
                } catch (Exception ignored) {
                }
            }
            try {
                c.disconnect();
            } catch (Exception ignored) {
            }
        }
        System.out.println("==== " + (FAILS.isEmpty() ? "全部通过" : FAILS.size() + " 项失败") + " ====");
        for (String f : FAILS) System.out.println("  - " + f);
        System.exit(FAILS.isEmpty() ? 0 : 1);
    }
}
