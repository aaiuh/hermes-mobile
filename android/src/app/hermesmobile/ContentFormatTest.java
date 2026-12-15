/*
 * Hermes Mobile — ContentFormat 行为测试（纯 JVM，不需要设备）
 * Copyright (c) 2026 aaiuh
 */
package app.hermesmobile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 覆盖「刷新后变一大串字符」的修复逻辑：data URI 与降级路径必须被剥掉。 */
public final class ContentFormatTest {

    private static int pass, fail;

    public static void main(String[] args) {
        String[][] cases = {
                {"data:image/png;base64,iVBORw0KGgoAAAANSUhEUg==", ""},
                {"看图：data:image/jpeg;base64,/9j/4AAQSkZJRg==", "看图："},
                {"[用户附图: /vol1/x.png]", ""},
                {"请看这里\n\n[用户附图: /vol1/a.jpg]", "请看这里"},
                {"正常消息", "正常消息"},
                {"", ""},
                // 真实网关报文：模型不支持视觉时内核回写的说明 + 路径
                {"[The user sent an image but I couldn't quite see it this time (>_<) "
                        + "You can try looking at it yourself with vision_analyze using image_url: "
                        + "/data/hermes/cache/images/upload_x.png]"
                        + "\n\n图片测试：这是配图", "图片测试：这是配图"},
                {"[The user sent an image but I couldn't quite see it this time (>_<) You can try "
                        + "looking at it yourself with vision_analyze using image_url: /a/b.png]", ""},
                {"看这张 image_url: /a/b.png 好不好", "看这张  好不好"},
        };
        for (String[] c : cases) {
            String got = ContentFormat.textOf(c[0]);
            ok("textOf(" + abbrev(c[0]) + ") == " + abbrev(c[1]), got.equals(c[1]), got);
        }

        // 网关布尔字段是 0/1 整数，必须认出 1
        ok("boolOf(1) == true", ContentFormat.boolOf(1), null);
        ok("boolOf(0) == false", !ContentFormat.boolOf(0), null);
        ok("boolOf(Boolean.TRUE) == true", ContentFormat.boolOf(Boolean.TRUE), null);
        ok("boolOf(\"false\") == false", !ContentFormat.boolOf("false"), null);

        // bot_title 常是空串，要往下取 display_name
        List<Map<String, Object>> profs = new ArrayList<>();
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("name", "default");
        p.put("bot_title", "");
        p.put("display_name", "FN Assistant");
        p.put("title", "");
        profs.add(p);
        ok("profileDisplayName 跳过空串", "FN Assistant".equals(
                ContentFormat.profileDisplayName(profs, "default")), null);

        // 新版 WebApp 的 agent 行：ui_meta['hermes-bots'].title 优先于 bot_title / display_name
        Map<String, Object> p2 = new LinkedHashMap<>();
        p2.put("name", "mini");
        p2.put("bot_title", "旧标题");
        p2.put("display_name", "Hermes Mobile");
        Map<String, Object> bots = new LinkedHashMap<>();
        bots.put("title", "Hermes Mobile Bot");
        Map<String, Object> uiMeta = new LinkedHashMap<>();
        uiMeta.put("hermes-bots", bots);
        p2.put("ui_meta", uiMeta);
        List<Map<String, Object>> profs2 = new ArrayList<>();
        profs2.add(p2);
        ok("profileDisplayName 优先 ui_meta 标题", "Hermes Mobile Bot".equals(
                ContentFormat.profileDisplayName(profs2, "mini")), null);

        // ui_meta 里没有 title 时继续往下取 display_name
        Map<String, Object> p3 = new LinkedHashMap<>();
        p3.put("name", "mini");
        p3.put("display_name", "Hermes Mobile");
        Map<String, Object> emptyBots = new LinkedHashMap<>();
        emptyBots.put("title", "");
        Map<String, Object> uiMeta3 = new LinkedHashMap<>();
        uiMeta3.put("hermes-bots", emptyBots);
        p3.put("ui_meta", uiMeta3);
        List<Map<String, Object>> profs3 = new ArrayList<>();
        profs3.add(p3);
        ok("ui_meta 空标题回退 display_name", "Hermes Mobile".equals(
                ContentFormat.profileDisplayName(profs3, "mini")), null);

        // 时间：秒与毫秒都要认
        ok("timeLabel(0) == 空", ContentFormat.timeLabel(0).isEmpty(), ContentFormat.timeLabel(0));

        // longOf：网关可能发数字 / 字符串 / "1.0"（JSON 浮点）
        ok("longOf(数字)", Long.valueOf(5L).equals(ContentFormat.longOf(5)), null);
        ok("longOf(\"7\")", Long.valueOf(7L).equals(ContentFormat.longOf("7")), null);
        ok("longOf(\"9.0\") 兼容浮点字符串",
                Long.valueOf(9L).equals(ContentFormat.longOf("9.0")), String.valueOf(ContentFormat.longOf("9.0")));
        ok("longOf(null) == null", ContentFormat.longOf(null) == null, null);
        ok("longOf(\"abc\") == null", ContentFormat.longOf("abc") == null, null);

        // reasoningOf：两个字段名都要认，Map 形式要取 text
        java.util.Map<String, Object> r1 = new java.util.LinkedHashMap<>();
        r1.put("reasoning", "想了一下");
        ok("reasoningOf(reasoning)", "想了一下".equals(ContentFormat.reasoningOf(r1)), null);
        java.util.Map<String, Object> r2 = new java.util.LinkedHashMap<>();
        r2.put("reasoning_content", " 另一处 ");
        ok("reasoningOf(reasoning_content) 且去空白",
                "另一处".equals(ContentFormat.reasoningOf(r2)), null);
        java.util.Map<String, Object> inner = new java.util.LinkedHashMap<>();
        inner.put("text", "嵌套文本");
        java.util.Map<String, Object> r3 = new java.util.LinkedHashMap<>();
        r3.put("reasoning", inner);
        ok("reasoningOf(Map 形式取 text)", "嵌套文本".equals(ContentFormat.reasoningOf(r3)), null);
        ok("reasoningOf(空) == \"\"", "".equals(ContentFormat.reasoningOf(new java.util.LinkedHashMap<>())), null);

        // 外部分享并入输入框：已有内容不能被打字覆盖
        ok("分享-空输入框直接填",
                "分享内容".equals(ContentFormat.mergeSharedText("", "分享内容")), null);
        ok("分享-已有内容用空格衔接",
                "我打的 分享内容".equals(ContentFormat.mergeSharedText("我打的", "分享内容")), null);
        ok("分享-已打空格不重复加",
                "我打的 分享内容".equals(ContentFormat.mergeSharedText("我打的 ", "  分享内容  ")), null);
        ok("分享-null 分享保持原样",
                "我打的".equals(ContentFormat.mergeSharedText("我打的", null)), null);
        ok("分享-blank 分享保持原样",
                "我打的".equals(ContentFormat.mergeSharedText("我打的", "   ")), null);

        // 服务端路径不该当成本机图片去加载（手机访问不到，只会刷 FileNotFoundException）
        String serverNotice = "[The user sent an image but I couldn't quite see it this time (>_<) "
                + "You can try looking at it yourself with vision_analyze using image_url: "
                + "/data/hermes/cache/images/upload_y.png]\n\n正文";
        ok("attachPathsOf 不收服务端不存在的路径",
                ContentFormat.attachPathsOf(serverNotice).isEmpty(),
                String.valueOf(ContentFormat.attachPathsOf(serverNotice)));

        System.out.println("\n==== " + pass + " 通过, " + fail + " 失败 ====");
        if (fail > 0) System.exit(1);
    }

    private static void ok(String label, boolean cond, String actual) {
        if (cond) {
            pass++;
            System.out.println("  [OK]   " + label);
        } else {
            fail++;
            System.out.println("  [FAIL] " + label + (actual == null ? "" : "  实际=" + actual));
        }
    }

    private static String abbrev(String s) {
        if (s == null) return "null";
        return s.length() > 26 ? s.substring(0, 26) + "…" : s;
    }
}
