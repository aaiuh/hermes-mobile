/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile.core;

import java.util.Locale;

/** URL 规整：没写协议时，私网地址默认 http，公网域名默认 https。 */
public final class Urls {

    private Urls() {
    }

    public static String withScheme(String raw) {
        String url = raw == null ? "" : raw.trim();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        String lower = url.toLowerCase(Locale.US);
        if (lower.startsWith("http://") || lower.startsWith("https://")) return url;
        return (isPrivateHost(url) ? "http://" : "https://") + url;
    }

    /** true = 私网 IP / localhost / .local / .lan / .internal，默认应走 http。 */
    static boolean isPrivateHost(String raw) {
        String u = raw == null ? "" : raw.trim().toLowerCase(Locale.US);
        int cut = u.indexOf('/');
        if (cut >= 0) u = u.substring(0, cut);
        int colon = u.lastIndexOf(':');
        if (colon > 0 && u.indexOf(':') == colon) u = u.substring(0, colon);   // 去端口
        if (u.startsWith("[")) {   // IPv6 字面量
            return u.startsWith("[::1]") || u.startsWith("[fc") || u.startsWith("[fd")
                    || u.startsWith("[fe80");
        }
        if (u.equals("localhost") || u.endsWith(".local") || u.endsWith(".lan")
                || u.endsWith(".internal")) {
            return true;
        }
        String[] p = u.split("\\.");
        if (p.length != 4) return false;
        int a;
        int b;
        try {
            a = Integer.parseInt(p[0]);
            b = Integer.parseInt(p[1]);
        } catch (NumberFormatException e) {
            return false;
        }
        return a == 10
                || (a == 192 && b == 168)
                || (a == 172 && b >= 16 && b <= 31)
                || (a == 169 && b == 254)
                || (a == 100 && b >= 64 && b <= 127);
    }
}
