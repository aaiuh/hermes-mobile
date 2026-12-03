/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
 */
package app.hermesmobile.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 带 cookie 罐的最小 HTTP 客户端（HttpURLConnection，无第三方依赖）。 */
public final class Http {

    /** 一次响应。 */
    public static final class Resp {
        public final int code;
        public final String body;
        public final Map<String, String> headers;

        Resp(int code, String body, Map<String, String> headers) {
            this.code = code;
            this.body = body;
            this.headers = headers;
        }

        public boolean ok() { return code >= 200 && code < 300; }

        @Override
        public String toString() { return code + " " + (body == null ? "" : body.substring(0, Math.min(300, body.length()))); }
    }

    public final Map<String, String> cookies = new LinkedHashMap<>();
    public String baseUrl;
    public int timeoutMs = 20000;

    public Http(String baseUrl) {
        String b = baseUrl == null ? "" : baseUrl.trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        this.baseUrl = b;
    }

    public Resp get(String path) throws IOException {
        return request("GET", path, null, null);
    }

    public Resp postJson(String path, String json) throws IOException {
        return request("POST", path, json, "application/json");
    }

    public Resp delete(String path) throws IOException {
        return request("DELETE", path, null, null);
    }

    /** PATCH 用 JSON 体；JDK/部分实现的 method 白名单不含 PATCH（要么抛 ProtocolException、要么被降级成 POST → 405），
     *  这两种情况都退回裸 socket 的 HTTP/1.1 请求，保证真的发出去。 */
    public Resp patchJson(String path, String json) throws IOException {
        String url = path.startsWith("http://") || path.startsWith("https://") ? path : baseUrl + path;
        try {
            Resp r = request("PATCH", path, json, "application/json");
            if (r.code != 405) return r;
        } catch (java.net.ProtocolException ignored) {
            // 落到下面的裸 socket 实现
        }
        return rawJson(url, "PATCH", json);
    }

    /** 裸 socket 的 HTTP/1.1 请求（只给 PATCH 这类被 HttpURLConnection 拒的方法用）。 */
    private Resp rawJson(String url, String method, String json) throws IOException {
        java.net.URL u = new java.net.URL(url);
        boolean tls = "https".equalsIgnoreCase(u.getProtocol());
        int port = u.getPort() > 0 ? u.getPort() : (tls ? 443 : 80);
        String host = u.getHost();
        String file = u.getFile();
        if (file == null || file.isEmpty()) file = "/";

        java.net.Socket sock = new java.net.Socket();
        sock.connect(new java.net.InetSocketAddress(host, port), timeoutMs);
        java.net.Socket s = sock;
        try {
            if (tls) {
                javax.net.ssl.SSLSocket ssl;
                try {
                    ssl = (javax.net.ssl.SSLSocket) javax.net.ssl.SSLContext.getDefault()
                            .getSocketFactory().createSocket(sock, host, port, true);
                } catch (java.security.NoSuchAlgorithmException e) {
                    throw new IOException("TLS 不可用: " + e.getMessage());
                }
                javax.net.ssl.SSLParameters p = ssl.getSSLParameters();
                p.setEndpointIdentificationAlgorithm("HTTPS");
                ssl.setSSLParameters(p);
                ssl.startHandshake();
                s = ssl;
            }
            s.setSoTimeout(timeoutMs);
            byte[] body = json == null ? null : json.getBytes(StandardCharsets.UTF_8);
            StringBuilder head = new StringBuilder();
            head.append(method).append(' ').append(file).append(" HTTP/1.1\r\n");
            head.append("Host: ").append(host);
            if (port != (tls ? 443 : 80)) head.append(':').append(port);
            head.append("\r\nConnection: close\r\nAccept: application/json\r\n");
            head.append("Accept-Encoding: identity\r\nUser-Agent: HermesNative/1.0\r\n");
            if (!cookies.isEmpty()) head.append("Cookie: ").append(cookieHeader()).append("\r\n");
            if (body != null) {
                head.append("Content-Type: application/json\r\nContent-Length: ").append(body.length).append("\r\n");
            }
            head.append("\r\n");
            java.io.OutputStream out = s.getOutputStream();
            out.write(head.toString().getBytes(StandardCharsets.US_ASCII));
            if (body != null) out.write(body);
            out.flush();

            java.io.InputStream in = s.getInputStream();
            java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
            String all = new String(buf.toByteArray(), StandardCharsets.UTF_8);

            int split = all.indexOf("\r\n\r\n");
            String headerText = split < 0 ? all : all.substring(0, split);
            String bodyText = split < 0 ? "" : all.substring(split + 4);
            String[] lines = headerText.split("\r\n");
            int code = 0;
            if (lines.length > 0) {
                String[] parts = lines[0].split(" ");
                if (parts.length >= 2) {
                    try {
                        code = Integer.parseInt(parts[1]);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            Map<String, String> headers = new LinkedHashMap<>();
            boolean chunked = false;
            for (int i = 1; i < lines.length; i++) {
                int c = lines[i].indexOf(':');
                if (c <= 0) continue;
                String k = lines[i].substring(0, c).trim().toLowerCase(Locale.US);
                String v = lines[i].substring(c + 1).trim();
                headers.put(k, v);
                if ("set-cookie".equals(k)) storeCookie(v);
                if ("transfer-encoding".equals(k) && v.toLowerCase(Locale.US).contains("chunked")) chunked = true;
            }
            if (chunked) bodyText = dechunk(bodyText);
            return new Resp(code, bodyText, headers);
        } finally {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static String dechunk(String raw) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < raw.length()) {
            int eol = raw.indexOf("\r\n", i);
            if (eol < 0) break;
            String sizeLine = raw.substring(i, eol).trim();
            int semi = sizeLine.indexOf(';');
            if (semi >= 0) sizeLine = sizeLine.substring(0, semi);
            int size;
            try {
                size = Integer.parseInt(sizeLine, 16);
            } catch (NumberFormatException e) {
                break;
            }
            if (size == 0) break;
            int start = eol + 2;
            int end = Math.min(raw.length(), start + size);
            sb.append(raw, start, end);
            i = end + 2;
        }
        return sb.toString();
    }

    public Resp request(String method, String path, String body, String contentType) throws IOException {
        String url = path.startsWith("http://") || path.startsWith("https://") ? path : baseUrl + path;
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("Accept-Encoding", "identity");
            c.setRequestProperty("User-Agent", "HermesNative/1.0");
            if (!cookies.isEmpty()) c.setRequestProperty("Cookie", cookieHeader());
            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", contentType == null ? "application/json" : contentType);
                c.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(bytes);
                }
            }
            int code = c.getResponseCode();
            Map<String, String> headers = new LinkedHashMap<>();
            for (Map.Entry<String, List<String>> e : c.getHeaderFields().entrySet()) {
                if (e.getKey() == null || e.getValue() == null || e.getValue().isEmpty()) continue;
                headers.put(e.getKey().toLowerCase(), e.getValue().get(0));
                if ("set-cookie".equalsIgnoreCase(e.getKey())) {
                    for (String raw : e.getValue()) storeCookie(raw);
                }
            }
            return new Resp(code, read(c, code), headers);
        } finally {
            c.disconnect();   // 及时归还连接，避免长会话累积 socket
        }
    }

    private String read(HttpURLConnection c, int code) throws IOException {
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        if (in == null) return "";
        try (InputStream stream = in) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = stream.read(chunk)) > 0) buf.write(chunk, 0, n);
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void storeCookie(String raw) {
        String[] parts = raw.split(";");
        if (parts.length == 0) return;
        int eq = parts[0].indexOf('=');
        if (eq <= 0) return;
        String name = parts[0].substring(0, eq).trim();
        String value = parts[0].substring(eq + 1).trim();
        if (value.isEmpty() || "deleted".equalsIgnoreCase(value)) {
            cookies.remove(name);
        } else {
            cookies.put(name, value);
        }
    }

    public String cookieHeader() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cookies.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }
}
