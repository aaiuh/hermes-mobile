/*
 * Hermes Mobile — SentImageIndex 索引解析测试（纯 JVM，不需要设备）
 * Copyright (c) 2026 aaiuh
 */
package app.hermesmobile;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 覆盖「本机图片副本找不回来」的两类问题：
 *  1. 同一正文键出现多次会被覆盖（连发几条纯图消息，正文都是空串）
 *  2. 已删除的副本不该算进结果
 */
public final class SentImageIndexTest {

    private static int pass, fail;

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("imgidx").toFile();
        File a = new File(dir, "a.jpg");
        File b = new File(dir, "b.jpg");
        File c = new File(dir, "c.jpg");
        a.createNewFile();
        b.createNewFile();
        c.createNewFile();

        // 1) 同一个键多次出现：必须累加而不是覆盖
        List<String> lines = new ArrayList<>(Arrays.asList(
                "\t" + a.getAbsolutePath(),                      // 空正文（纯图）
                "\t" + b.getAbsolutePath(),                      // 又一个纯图
                "带文字的消息\t" + c.getAbsolutePath()
        ));
        Map<String, List<String>> idx = new HashMap<>();
        SentImageIndex.parse(lines, idx);

        List<String> emptyKey = idx.get("");
        ok("同键多次出现会累加（不覆盖）",
                emptyKey != null && emptyKey.size() == 2, String.valueOf(emptyKey));
        ok("带文字的消息单独成键",
                idx.containsKey("带文字的消息") && idx.get("带文字的消息").size() == 1, null);

        // 2) 文件不存在的不该收
        Map<String, List<String>> idx2 = new HashMap<>();
        SentImageIndex.parse(Arrays.asList("x\t" + dir.getAbsolutePath() + "/not-exist.jpg"), idx2);
        ok("不存在的副本被过滤", !idx2.containsKey("x"), String.valueOf(idx2.keySet()));

        // 3) 坏行（没有 TAB）不炸
        Map<String, List<String>> idx3 = new HashMap<>();
        SentImageIndex.parse(Arrays.asList("没有制表符的行", null, "\t"), idx3);
        ok("坏行安全跳过", idx3.isEmpty(), String.valueOf(idx3.keySet()));

        System.out.println("\n==== " + pass + " 通过, " + fail + " 失败 ====");
        if (fail > 0) System.exit(1);
    }

    private static void ok(String label, boolean cond, String actual) {
        if (cond) { pass++; System.out.println("  [OK]   " + label); }
        else { fail++; System.out.println("  [FAIL] " + label + (actual == null ? "" : "  实际=" + actual)); }
    }
}
