/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 已发送图片索引的解析（`正文<TAB>路径;路径`）。
 *
 * 从 SentImageStore 抽出来，因为它不碰 Android API，可以单独测。
 * 这里有两个容易出错的地方，都是用户真实遇到过的：
 *  1. **同一个正文键会重复出现**：连发几条纯图消息时正文都是空串，
 *     用 put 会让后者覆盖前者，只能找回最后一张
 *  2. **副本可能已被删**：路径不存在的不该算进结果
 */
final class SentImageIndex {

    private SentImageIndex() {}

    /**
     * 解析索引行并累加进 [out]。
     *
     * @param lines 索引文件内容（每行 `正文<TAB>路径;路径`）
     * @param out   正文 → 本机副本路径列表
     */
    static void parse(List<String> lines, Map<String, List<String>> out) {
        if (lines == null || out == null) return;
        for (String line : lines) {
            if (line == null) continue;
            int t = line.indexOf('\t');
            if (t < 0) continue;
            String key = line.substring(0, t).trim();
            List<String> paths = new ArrayList<>();
            for (String p : line.substring(t + 1).split(";")) {
                if (!p.isEmpty() && new File(p).exists()) paths.add(p);
            }
            if (paths.isEmpty()) continue;
            List<String> existed = out.get(key);
            if (existed == null) out.put(key, paths);
            else existed.addAll(paths);
        }
    }
}
