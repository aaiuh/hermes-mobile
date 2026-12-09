/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 带 cookie 罐的最小 HTTP 客户端（HttpURLConnection，无第三方依赖）。
 *
 * 2.1 修的三处边界：
 *  1. cookie 带属性：Domain / Path / Expires / Max-Age / Secure 都记，按请求 URL 匹配后再发；
 *  2. 跟随重定向：301/302/303/307/308 最多 5 跳，跨主机也跟（反代把 /hermes-agent 301 走很常见）；
 *  3. chunked 响应按**字节**切分后再解码，中文不会错位。
 */
public final class Http {

    private static final int MAX_REDIRECTS = 5;
    private static final int MAX_BYTES = 64 * 1024 * 1024;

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
        public String toString() {
            return code + " " + (body == null ? "" : body.substring(0, Math.min(300, body.length())));
        }
    }

    /** cookie 的完整属性。 */
    private static final class Cookie {
        String name;
        String value;
        String domain;     // 小写，无前导点
        String path = "/";
        long expiresAt;    // 毫秒；0 = 会话 cookie
        boolean secure;
        boolean hostOnly = true;
    }

    /** 兼容旧代码：name → value（快照/恢复用它）。 */
    public final Map<String, String> cookies = new LinkedHashMap<>();

    private final Map<String, Cookie> jar = new LinkedHashMap<>();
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

    /** PATCH 用 JSON 体；HttpURLConnection 不保证支持，405/ProtocolException 时退回裸 socket。 */
    public Resp patchJson(String path, String json) throws IOException {
        String url = absolute(path);
        try {
            Resp r = request("PATCH", url, json, "application/json");
            if (r.code != 405) return r;
        } catch (java.net.ProtocolException ignored) {
            // 落到下面的裸 socket 实现
        }
        return rawJson(url, "PATCH", json);
    }

    // ------------------------------------------------------------------ 请求

    public Resp request(String method, String path, String body, String contentType) throws IOException {
        return requestInternal(method, path, body, contentType, null, false);
    }

    /**
     * 发二进制 body（multipart 上传用）。
     *
     * 不走重定向：上传请求带一次性 boundary，跟随 302 后 body 语义已变；
     * 而且上传失败应该直接报错，而不是悄悄跟到登录页。
     */
    public Resp postBytes(String path, byte[] body, String contentType) throws IOException {
        String url = absolute(path);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("Accept-Encoding", "identity");
            c.setRequestProperty("User-Agent", "HermesNative/2.0");
            String cookie = cookieHeader(url);
            if (!cookie.isEmpty()) c.setRequestProperty("Cookie", cookie);
            if (contentType != null) c.setRequestProperty("Content-Type", contentType);
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = c.getOutputStream()) {
                out.write(body);
            }
            int code = c.getResponseCode();
            Map<String, String> headers = new LinkedHashMap<>();
            for (Map.Entry<String, List<String>> e : c.getHeaderFields().entrySet()) {
                if (e.getKey() == null || e.getValue() == null || e.getValue().isEmpty()) continue;
                String key = e.getKey().toLowerCase(Locale.US);
                headers.put(key, e.getValue().get(0));
                if ("set-cookie".equals(key)) {
                    for (String raw : e.getValue()) storeCookie(url, raw);
                }
            }
            return new Resp(code, read(c, code), headers);
        } finally {
            c.disconnect();
        }
    }

    /** finalUrlOut 由调用者提供，只接收本次请求的最终 URL，避免共享可变字段带来串扰。 */
    private Resp requestInternal(String method, String path, String body, String contentType,
                                 String[] finalUrlOut) throws IOException {
        return requestInternal(method, path, body, contentType, finalUrlOut, false);
    }

    private Resp requestInternal(String method, String path, String body, String contentType,
                                 String[] finalUrlOut, boolean sameOriginOnly) throws IOException {
        String url = absolute(path);
        String m = method;
        String b = body;
        String ct = contentType;

        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            Resp r = once(m, url, b, ct);
            if (finalUrlOut != null) finalUrlOut[0] = url;
            if (!isRedirect(r.code)) return r;

            String location = r.headers.get("location");
            if (location == null || location.isEmpty()) return r;
            String next = resolve(url, location);
            if (sameOriginOnly && !sameOrigin(url, next)) return r;   // 探测 baseUrl 时绝不跨源，尤其不能跟到 localhost

            // 303（以及 301/302 的 POST）语义上改成 GET；307/308 保留方法与 body
            boolean toGet = r.code == 303 || r.code == 302 || r.code == 301;
            if (toGet && !"GET".equals(m) && !"HEAD".equals(m)) {
                m = "GET";
                b = null;
                ct = null;
            }
            url = next;
        }
        throw new IOException("重定向次数过多（>" + MAX_REDIRECTS + "）: " + url);
    }

    private static boolean sameOrigin(String a, String b) {
        try {
            URL ua = new URL(a);
            URL ub = new URL(b);
            int pa = ua.getPort() >= 0 ? ua.getPort() : ua.getDefaultPort();
            int pb = ub.getPort() >= 0 ? ub.getPort() : ub.getDefaultPort();
            return ua.getProtocol().equalsIgnoreCase(ub.getProtocol())
                    && ua.getHost().equalsIgnoreCase(ub.getHost())
                    && pa == pb;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 登录后/建连前探测一次根路径，把同源重定向后的最终地址写回 baseUrl。
     * 跨协议 / 跨主机 / 跨端口一律不认，避免 CF Access、SSO、管理页把 baseUrl 带到错误站点。
     */
    public String normalizeBaseUrl() throws IOException {
        // 用户填的是多段路径（如 /apps/hermes）：以用户输入为准，不再探测。
        // 单段路径仍走探测，兼容「根地址 302 到 /hermes-agent」的反代。
        try {
            String givenPath = new URL(baseUrl).getPath();
            int segs = 0;
            if (givenPath != null) {
                for (String seg : givenPath.split("/")) if (!seg.isEmpty()) segs++;
            }
            if (segs > 1) return baseUrl;
        } catch (Exception ignored) {
            return baseUrl;
        }
        String[] finalUrl = new String[1];
        Resp r = requestInternal("GET", "", null, null, finalUrl, true);
        if (!r.ok() || finalUrl[0] == null || finalUrl[0].isEmpty()) return baseUrl;

        URL fin;
        URL org;
        try {
            fin = new URL(finalUrl[0]);
            org = new URL(baseUrl);
        } catch (Exception e) {
            return baseUrl;
        }
        int finPort = fin.getPort() >= 0 ? fin.getPort() : fin.getDefaultPort();
        int orgPort = org.getPort() >= 0 ? org.getPort() : org.getDefaultPort();
        if (!fin.getProtocol().equalsIgnoreCase(org.getProtocol())
                || !fin.getHost().equalsIgnoreCase(org.getHost())
                || finPort != orgPort) {
            return baseUrl;   // 跨源不认
        }

        // 只接受“基础路径”，不能把登录页/页面地址当成 baseUrl：
        // 生产网关 GET / 会 302 到 /login?next=/，跟到底后 path=/login，
        // 若接受就会把所有 API 拼成 /login/api/...，表现为“WS 失败”。
        String path = fin.getPath();
        if (!isPlausibleBasePath(path)) return baseUrl;
        if (path == null || path.isEmpty() || "/".equals(path)) path = "";
        while (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
        String next = new URL(fin.getProtocol(), fin.getHost(), fin.getPort(), path).toExternalForm();
        while (next.endsWith("/")) next = next.substring(0, next.length() - 1);
        if (!next.equals(baseUrl)) baseUrl = next;
        return baseUrl;
    }

    /** 基础路径只接受单段目录（如 /hermes-agent），拒绝登录/SSO/页面地址与多段深路径。 */
    private static boolean isPlausibleBasePath(String path) {
        if (path == null || path.isEmpty() || "/".equals(path)) return true;
        String lower = path.toLowerCase(Locale.US);
        if (lower.contains("login") || lower.contains("signin") || lower.contains("sign-in")
                || lower.contains("logout") || lower.contains("sso") || lower.contains("oauth")
                || lower.contains("/auth") || lower.contains("callback")
                || lower.endsWith(".html") || lower.endsWith(".htm")
                || lower.endsWith(".php") || lower.endsWith(".aspx")) {
            return false;
        }
        int segments = 0;
        for (String seg : lower.split("/")) {
            if (!seg.isEmpty()) segments++;
        }
        return segments <= 1;   // /hermes-agent 可以；/app/hermes-agent/webapp 不接受
    }

    private static boolean isRedirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    /** Location 可能是相对路径，按 RFC 3986 简单解析成绝对 URL。 */
    private static String resolve(String baseUrl, String location) throws IOException {
        URL base = new URL(baseUrl);
        if (location.startsWith("http://") || location.startsWith("https://")) return location;
        if (location.startsWith("//")) return base.getProtocol() + ":" + location;
        if (location.startsWith("/")) {
            StringBuilder sb = new StringBuilder();
            sb.append(base.getProtocol()).append("://").append(base.getHost());
            if (base.getPort() > 0) sb.append(':').append(base.getPort());
            sb.append(location);
            return sb.toString();
        }
        String path = base.getPath();
        int slash = path == null ? -1 : path.lastIndexOf('/');
        String dir = slash >= 0 ? path.substring(0, slash + 1) : "/";
        StringBuilder sb = new StringBuilder();
        sb.append(base.getProtocol()).append("://").append(base.getHost());
        if (base.getPort() > 0) sb.append(':').append(base.getPort());
        sb.append(dir).append(location);
        return sb.toString();
    }

    private Resp once(String method, String url, String body, String contentType) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(false);   // 自己跟，才能跨主机并带上 cookie
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("Accept-Encoding", "identity");
            c.setRequestProperty("User-Agent", "HermesNative/2.0");
            String cookie = cookieHeader(url);
            if (!cookie.isEmpty()) c.setRequestProperty("Cookie", cookie);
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
                String key = e.getKey().toLowerCase(Locale.US);
                headers.put(key, e.getValue().get(0));
                if ("set-cookie".equals(key)) {
                    for (String raw : e.getValue()) storeCookie(url, raw);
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
            while ((n = stream.read(chunk)) > 0) {
                if (buf.size() + n > MAX_BYTES) throw new IOException("响应过大（>" + MAX_BYTES + " 字节）");
                buf.write(chunk, 0, n);
            }
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    // ------------------------------------------------------------------ 裸 socket（PATCH 兜底）

    private Resp rawJson(String url, String method, String json) throws IOException {
        URL u = new URL(url);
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
            head.append("Accept-Encoding: identity\r\nUser-Agent: HermesNative/2.0\r\n");
            String cookie = cookieHeader(url);
            if (!cookie.isEmpty()) head.append("Cookie: ").append(cookie).append("\r\n");
            if (body != null) {
                head.append("Content-Type: application/json\r\nContent-Length: ").append(body.length).append("\r\n");
            }
            head.append("\r\n");
            OutputStream out = s.getOutputStream();
            out.write(head.toString().getBytes(StandardCharsets.US_ASCII));
            if (body != null) out.write(body);
            out.flush();

            InputStream in = s.getInputStream();
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) > 0) {
                if (raw.size() + n > MAX_BYTES) throw new IOException("响应过大（>" + MAX_BYTES + " 字节）");
                raw.write(chunk, 0, n);
            }
            return parseRaw(url, raw.toByteArray());
        } finally {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** 按字节拆响应头 / body，chunked 也在字节层面还原，最后才解码 UTF-8。 */
    private Resp parseRaw(String url, byte[] raw) {
        int split = -1;
        for (int i = 0; i + 3 < raw.length; i++) {
            if (raw[i] == '\r' && raw[i + 1] == '\n' && raw[i + 2] == '\r' && raw[i + 3] == '\n') {
                split = i;
                break;
            }
        }
        int headerEnd = split < 0 ? raw.length : split;
        byte[] bodyBytes = split < 0 ? new byte[0] : java.util.Arrays.copyOfRange(raw, split + 4, raw.length);

        String headerText = new String(raw, 0, headerEnd, StandardCharsets.ISO_8859_1);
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
            if ("set-cookie".equals(k)) storeCookie(url, v);
            if ("transfer-encoding".equals(k) && v.toLowerCase(Locale.US).contains("chunked")) chunked = true;
        }
        if (chunked) bodyBytes = dechunk(bodyBytes);
        return new Resp(code, new String(bodyBytes, StandardCharsets.UTF_8), headers);
    }

    /** chunked 解码：长度是字节数，必须按字节走，不能先转字符串（否则中文会错位）。 */
    static byte[] dechunk(byte[] raw) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int i = 0;
        while (i < raw.length) {
            int eol = indexOf(raw, i, new byte[]{'\r', '\n'});
            if (eol < 0) break;
            String sizeLine = new String(raw, i, eol - i, StandardCharsets.ISO_8859_1).trim();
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
            int end = Math.min(raw.length, start + size);
            out.write(raw, start, end - start);
            i = end + 2;   // 跳过 chunk 末尾的 CRLF
        }
        return out.toByteArray();
    }

    private static int indexOf(byte[] data, int from, byte[] needle) {
        for (int i = from; i + needle.length <= data.length; i++) {
            boolean hit = true;
            for (int k = 0; k < needle.length; k++) {
                if (data[i + k] != needle[k]) {
                    hit = false;
                    break;
                }
            }
            if (hit) return i;
        }
        return -1;
    }

    // ------------------------------------------------------------------ cookie 罐

    /** 导出 name→value 供加密持久化；属性不落盘，恢复时按当前 baseUrl 重新绑定。 */
    public Map<String, String> exportCookies() {
        return new LinkedHashMap<>(cookies);
    }

    /**
     * 从加密存储恢复 cookie。旧格式只有 name→value，必须重新绑定到当前 baseUrl 的 host，
     * 否则跨主机重定向会把会话凭据带到别的站点。HTTPS 恢复的 cookie 同时标记 Secure。
     */
    public void importCookies(Map<String, String> saved) {
        cookies.clear();
        jar.clear();
        if (saved == null || saved.isEmpty()) return;
        URL u;
        try {
            u = new URL(baseUrl);
        } catch (Exception e) {
            return;
        }
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.US);
        if (host.isEmpty()) return;
        String path = u.getPath();
        if (path == null || path.isEmpty() || "/".equals(path)) path = "/";
        while (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
        boolean secure = "https".equalsIgnoreCase(u.getProtocol());
        for (Map.Entry<String, String> e : saved.entrySet()) {
            if (e.getKey() == null || e.getValue() == null) continue;
            Cookie ck = new Cookie();
            ck.name = e.getKey();
            ck.value = e.getValue();
            ck.domain = host;
            ck.path = path;
            ck.hostOnly = true;
            ck.secure = secure;
            jar.put(ck.name, ck);
            cookies.put(ck.name, ck.value);
        }
    }

    private void storeCookie(String url, String raw) {
        if (raw == null) return;
        Cookie ck = parseCookie(url, raw);
        if (ck == null) return;
        if (ck.expiresAt > 0 && ck.expiresAt <= System.currentTimeMillis()) {
            jar.remove(ck.name);
            cookies.remove(ck.name);
            return;
        }
        jar.put(ck.name, ck);
        cookies.put(ck.name, ck.value);
    }

    private Cookie parseCookie(String url, String raw) {
        String[] parts = raw.split(";");
        if (parts.length == 0) return null;
        int eq = parts[0].indexOf('=');
        if (eq <= 0) return null;
        Cookie ck = new Cookie();
        ck.name = parts[0].substring(0, eq).trim();
        ck.value = parts[0].substring(eq + 1).trim();

        URL u;
        try {
            u = new URL(url);
        } catch (Exception e) {
            return null;
        }
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.US);
        ck.domain = host;
        ck.hostOnly = true;

        for (int i = 1; i < parts.length; i++) {
            String p = parts[i].trim();
            if (p.isEmpty()) continue;
            int e = p.indexOf('=');
            String k = (e < 0 ? p : p.substring(0, e)).trim().toLowerCase(Locale.US);
            String v = e < 0 ? "" : p.substring(e + 1).trim();
            switch (k) {
                case "domain":
                    if (!v.isEmpty()) {
                        String d = v.startsWith(".") ? v.substring(1) : v;
                        ck.domain = d.toLowerCase(Locale.US);
                        ck.hostOnly = false;
                    }
                    break;
                case "path":
                    ck.path = v.isEmpty() ? "/" : v;
                    break;
                case "max-age": {
                    try {
                        ck.expiresAt = System.currentTimeMillis() + Long.parseLong(v) * 1000L;
                    } catch (NumberFormatException ignored) {
                    }
                    break;
                }
                case "expires": {
                    try {
                        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(
                                "EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
                        f.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
                        ck.expiresAt = f.parse(v).getTime();
                    } catch (Exception ignored) {
                    }
                    break;
                }
                case "secure":
                    ck.secure = true;
                    break;
                default:
                    break;
            }
        }
        return ck;
    }

    /** 按 URL 匹配后拼 Cookie 头（Domain/Path/Secure/过期都算）。 */
    public String cookieHeader(String url) {
        if (jar.isEmpty() && cookies.isEmpty()) return "";
        URL u = null;
        try {
            u = new URL(url);
        } catch (Exception ignored) {
        }
        String host = u == null || u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.US);
        String path = u == null || u.getPath() == null || u.getPath().isEmpty() ? "/" : u.getPath();
        boolean tls = u != null && "https".equalsIgnoreCase(u.getProtocol());
        long now = System.currentTimeMillis();

        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cookies.entrySet()) {
            String name = e.getKey();
            Cookie ck = jar.get(name);
            if (ck == null) {
                // jar 与 cookies 不同步时失败关闭：宁可这条 cookie 不发，也不能无域校验发出去。
                continue;
            }
            if (ck.expiresAt > 0 && ck.expiresAt <= now) continue;
            if (ck.secure && !tls) continue;
            if (!domainMatch(host, ck)) continue;
            if (!pathMatch(path, ck.path)) continue;
            if (sb.length() > 0) sb.append("; ");
            sb.append(name).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    /** 兼容旧调用：不带 URL 时按「全部未过期」发送。 */
    public String cookieHeader() {
        return cookieHeader(baseUrl);
    }

    private static boolean domainMatch(String host, Cookie ck) {
        if (ck.hostOnly) return host.equals(ck.domain);
        return host.equals(ck.domain) || host.endsWith("." + ck.domain);
    }

    private static boolean pathMatch(String reqPath, String cookiePath) {
        if (cookiePath == null || cookiePath.isEmpty() || "/".equals(cookiePath)) return true;
        if (reqPath.equals(cookiePath)) return true;
        if (reqPath.startsWith(cookiePath)) {
            return cookiePath.endsWith("/") || reqPath.charAt(cookiePath.length()) == '/';
        }
        return false;
    }

    /** 只读快照：调试用。 */
    public List<String> cookieNames() {
        return new ArrayList<>(cookies.keySet());
    }

    private String absolute(String path) {
        return path.startsWith("http://") || path.startsWith("https://") ? path : baseUrl + path;
    }
}
