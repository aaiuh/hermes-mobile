/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
 */
import app.hermesmobile.core.HermesClient;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 3.19 端到端自测：直接用客户端 core 层跑真实网关（隔离实例）。
 * 用法：java SelftestProbe <baseUrl> <user> <password>
 */
public class SelftestProbe {

    static final List<String> PASSES = new ArrayList<>();
    static final List<String> FAILS = new ArrayList<>();
    static final List<String> NOTES = new ArrayList<>();
    static final ConcurrentLinkedQueue<String> EVENTS = new ConcurrentLinkedQueue<>();

    static void ok(String n) {
        PASSES.add(n);
        System.out.println("PASS  " + n);
    }

    static void bad(String n, String why) {
        FAILS.add(n + " :: " + why);
        System.out.println("FAIL  " + n + " :: " + why);
    }

    static void note(String n) {
        NOTES.add(n);
        System.out.println("NOTE  " + n);
    }

    public static void main(String[] args) throws Exception {
        HermesClient c = new HermesClient(args[0]);
        try {
            c.login(args[1], args[2]);
            ok("login cookies=" + c.cookieCount());
        } catch (Exception e) {
            bad("login", e.toString());
            return;
        }

        String profile = "";
        try {
            List<Map<String, Object>> ps = c.profiles();
            if (!ps.isEmpty()) profile = String.valueOf(ps.get(0).get("name"));
            if ("default".equals(profile)) profile = "";
            ok("profiles=" + ps.size());
        } catch (Exception e) {
            bad("profiles", e.toString());
        }

        try {
            c.connect(new HermesClient.Events() {
                public void onEvent(String type, Map<String, Object> p) {
                    if (type.endsWith(".delta")) return;
                    EVENTS.add(type);
                }
            });
            if (c.awaitReady(25000)) ok("ws"); else bad("ws", "no gateway.ready");
        } catch (Exception e) {
            bad("ws", e.toString());
        }

        String sid;
        try {
            Map<String, Object> r = c.createSession(profile, null);
            sid = String.valueOf(r.get("session_id"));
            ok("createSession");
        } catch (Exception e) {
            bad("createSession", e.toString());
            return;
        }

        // ---- 停止生成（世代必须从 resume 取）----
        try {
            c.submit(sid, "请执行命令：sleep 50 && echo SS_9209，然后告诉我输出", profile, null);
            if (!waitFor("message.start", 90000)) {
                bad("interrupt", "等不到 message.start");
            } else {
                Map<String, Object> res = c.resume(sid, profile);
                Long gen = asLong(res.get("execution_generation"));
                System.out.println("      resume gen=" + gen + " running=" + res.get("running"));
                long t0 = System.currentTimeMillis();
                Map<String, Object> ir = c.interrupt(sid, gen, profile);
                long dt = System.currentTimeMillis() - t0;
                System.out.println("      interrupt -> " + ir.get("execution_state") + " (" + dt + "ms)");
                ok("interrupt 成功 (" + dt + "ms, gen=" + gen + ")");
                if (waitFor("message.complete", 60000)) ok("interrupt 后回合收尾");
                else bad("interrupt 收尾", "60s 无 message.complete");
            }
        } catch (Exception e) {
            bad("interrupt", e.toString());
        }

        // ---- 改名 / 置顶 ----
        String title = "自测-" + (System.currentTimeMillis() % 100000);
        try {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("title", title);
            c.patchSession(sid, f, profile);
            Map<String, Object> f2 = new LinkedHashMap<>();
            f2.put("pinned", true);
            c.patchSession(sid, f2, profile);
            ok("patchSession title+pinned");
        } catch (Exception e) {
            bad("patchSession", e.toString());
        }

        try {
            Map<String, Object> row = find(c.sessions(profile, 100, 0), sid);
            if (row == null) {
                bad("校验改名/置顶", "列表里找不到");
            } else {
                String t = str(row.get("title"), "");
                Object pin = row.get("pinned");
                if (t.equals(title)) ok("改名生效"); else bad("改名", "title=" + t);
                if (Boolean.TRUE.equals(pin)) ok("置顶生效"); else bad("置顶", "pinned=" + pin);
            }
        } catch (Exception e) {
            bad("校验改名/置顶", e.toString());
        }

        // ---- 归档 / 取消归档 ----
        try {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("archived", true);
            f.put("pinned", false);   // 置顶的会话即使归档也留在列表（内核行为），归档时一起取消置顶
            c.patchSession(sid, f, profile);
            Thread.sleep(600);   // 服务端写入是异步的，立刻重读会拿到旧行
            if (find(c.sessions(profile, 100, 0), sid) == null) ok("归档后从默认列表消失");
            else bad("归档", "还在列表里");
            Map<String, Object> f2 = new LinkedHashMap<>();
            f2.put("archived", false);
            c.patchSession(sid, f2, profile);
            if (find(c.sessions(profile, 100, 0), sid) != null) ok("取消归档后回到列表");
            else bad("取消归档", "回不来");
        } catch (Exception e) {
            bad("归档", e.toString());
        }

        // ---- 已读水位 ----
        try {
            c.markRead(sid, false, profile);
            Map<String, Object> row = find(c.sessions(profile, 100, 0), sid);
            if (row == null) bad("已读水位", "找不到会话行");
            else if (row.get("last_read_at") == null) bad("已读水位", "last_read_at 仍为 null");
            else ok("已读水位写入 (" + row.get("last_read_at") + ")");
        } catch (Exception e) {
            bad("已读水位", e.toString());
        }

        // ---- 附件：上传可验证；历史是否回图要实测 ----
        try {
            Map<String, Object> up = c.attachImage(sid, tinyPng(), "t.png", "png");
            if (Boolean.TRUE.equals(up.get("attached"))) ok("attachImage 上传成功");
            else bad("attachImage", String.valueOf(up));
            c.submit(sid, "一句话回答：这张图是什么颜色", profile, null);
            waitFor("message.complete", 120000);
            Thread.sleep(800);
            List<Map<String, Object>> msgs = c.messages(sid, profile, 30);
            int imgParts = 0;
            for (Map<String, Object> m : msgs) {
                Object content = m.get("content");
                if (!(content instanceof List)) continue;
                for (Object o : (List<?>) content) {
                    if (!(o instanceof Map)) continue;
                    Object ty = ((Map<?, ?>) o).get("type");
                    String t = ty == null ? "" : String.valueOf(ty);
                    if ("image_url".equals(t) || "input_image".equals(t) || "image".equals(t)) imgParts++;
                }
            }
            if (imgParts == 0) note("历史消息里没有图片 part（" + msgs.size() + " 条）→ 只能靠客户端本地缓存");
            else ok("服务端回图（" + imgParts + " 个 image part）");
        } catch (Exception e) {
            bad("附件链路", e.toString());
        }

        // ---- 分页 ----
        try {
            int total = c.messages(sid, profile, 50).size();
            List<Map<String, Object>> one = c.messages(sid, profile, 1);
            if (one.size() == 1) ok("messages(limit=1) 生效（总会话 " + total + " 条）");
            else bad("messages(limit=1)", "回 " + one.size() + " 条");
        } catch (Exception e) {
            bad("消息分页", e.toString());
        }

        // ---- 删除 ----
        try {
            c.deleteSession(sid, profile);
            if (find(c.sessions(profile, 100, 0), sid) == null) ok("deleteSession 生效");
            else bad("deleteSession", "列表里还在");
        } catch (Exception e) {
            bad("deleteSession", e.toString());
        }

        c.disconnect();
        summary();
    }

    /** 列表行的 id 在 id 字段（session_id 为 null），与客户端一致做兜底。 */
    static Map<String, Object> find(List<Map<String, Object>> rows, String sid) {
        for (Map<String, Object> r : rows) {
            String id = str(r.get("session_id"), str(r.get("id"), ""));
            if (sid.equals(id)) return r;
        }
        return null;
    }

    static boolean waitFor(String evt, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (EVENTS.remove(evt)) return true;
            Thread.sleep(150);
        }
        return false;
    }

    static Long asLong(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try {
                return Long.parseLong((String) v);
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    static String str(Object v, String def) {
        return v == null ? def : String.valueOf(v);
    }

    static byte[] tinyPng() {
        try {
            java.awt.image.BufferedImage img =
                    new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 8; x++) img.setRGB(x, y, 0x8A7CFF);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (Exception e) {
            return new byte[0];
        }
    }

    static void summary() {
        System.out.println();
        System.out.println("==== " + PASSES.size() + " 通过 / " + FAILS.size() + " 失败 / "
                + NOTES.size() + " 说明 ====");
        for (String p : PASSES) System.out.println("  ✓ " + p);
        for (String f : FAILS) System.out.println("  ✗ " + f);
        for (String n : NOTES) System.out.println("  · " + n);
        System.out.println(FAILS.isEmpty() ? "结论：全部通过" : "结论：有失败项");
    }
}
