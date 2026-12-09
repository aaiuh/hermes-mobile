/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile.core;

/** 最小 Base64 编码（Android 21 没有 java.util.Base64，桌面又要能编译，自己实现）。 */
public final class B64 {

    private static final char[] T =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    private B64() {}

    public static String encode(byte[] data) {
        if (data == null) return "";
        StringBuilder sb = new StringBuilder((data.length + 2) / 3 * 4);
        int i = 0;
        while (i + 2 < data.length) {
            int n = ((data[i] & 0xFF) << 16) | ((data[i + 1] & 0xFF) << 8) | (data[i + 2] & 0xFF);
            sb.append(T[(n >> 18) & 63]).append(T[(n >> 12) & 63]).append(T[(n >> 6) & 63]).append(T[n & 63]);
            i += 3;
        }
        int rest = data.length - i;
        if (rest == 1) {
            int n = (data[i] & 0xFF) << 16;
            sb.append(T[(n >> 18) & 63]).append(T[(n >> 12) & 63]).append("==");
        } else if (rest == 2) {
            int n = ((data[i] & 0xFF) << 16) | ((data[i + 1] & 0xFF) << 8);
            sb.append(T[(n >> 18) & 63]).append(T[(n >> 12) & 63]).append(T[(n >> 6) & 63]).append('=');
        }
        return sb.toString();
    }
}
