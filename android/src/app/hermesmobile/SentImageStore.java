/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import app.hermesmobile.core.HermesClient;

/** 已发送图片的本地副本与「会话 + 文字」索引；历史行不带图时用它找回。 */
final class SentImageStore {

    private final CardHost.ThemeHost theme;
    private final Map<String, Map<String, List<String>>> sentImgCache = new java.util.HashMap<>();

    SentImageStore(CardHost.ThemeHost theme) {
        this.theme = theme;
    }

    private byte[] readAll(Uri uri) throws Exception {
        try (InputStream in = theme.context().getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Exception("读不到文件");
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(chunk)) > 0) {
                total += n;
                if (total > 24 * 1024 * 1024) throw new Exception("文件超过 24MB");
                buf.write(chunk, 0, n);
            }
            return buf.toByteArray();
        }
    }
    java.io.File sentImgDir() {
        java.io.File d = new java.io.File(theme.context().getFilesDir(), "sent_img");
        if (!d.exists()) d.mkdirs();
        return d;
    }


    /** 发送图片时留副本，并按「会话 + 文字」建索引（历史行只有文字，服务端不带图）。 */
    void rememberSentImages(String sid, String text, List<Uri> uris) {
        if (sid == null || uris == null || uris.isEmpty()) return;
        try {
            List<String> paths = new ArrayList<>();
            for (Uri u : uris) {
                byte[] bytes = readAll(u);
                java.io.File f = new java.io.File(sentImgDir(),
                        java.util.UUID.randomUUID().toString().replace("-", "") + ".jpg");
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                    out.write(bytes);
                }
                paths.add(f.getAbsolutePath());
            }
            // 索引键必须与查找端一致：历史渲染时用的是 ContentFormat.textOf() 清洗后的正文，
            // 这里若继续用原始 text（可能含 data URI / 附图标记），两边就对不上，图片找不回来。
            String cleaned = ContentFormat.textOf(text);
            String key = cleaned.replace('\t', ' ').replace('\n', ' ');
            StringBuilder line = new StringBuilder(key).append('\t');
            for (int i = 0; i < paths.size(); i++) {
                if (i > 0) line.append(';');
                line.append(paths.get(i));
            }
            java.io.File idx = new java.io.File(sentImgDir(), sid + ".tsv");
            try (java.io.FileWriter w = new java.io.FileWriter(idx, true)) {
                w.write(line + "\n");
            }
            sentImgCache.remove(sid);
        } catch (Exception e) {
            HermesClient.log("图片缓存失败: " + e.getMessage());
        }
    }


    List<String> localImagesFor(String sid, String text) {
        List<String> none = new ArrayList<>();
        if (sid == null || text == null) return none;
        Map<String, List<String>> idx = sentImgCache.get(sid);
        if (idx == null) {
            idx = new java.util.HashMap<>();
            try {
                java.io.File f = new java.io.File(sentImgDir(), sid + ".tsv");
                if (f.exists()) {
                    SentImageIndex.parse(java.nio.file.Files.readAllLines(f.toPath()), idx);
                }
            } catch (Exception ignored) {
            }
            sentImgCache.put(sid, idx);
        }
        List<String> hit = idx.get(text.trim());
        if (hit == null) hit = idx.get(ContentFormat.textOf(text));
        return hit == null ? none : hit;
    }



}
