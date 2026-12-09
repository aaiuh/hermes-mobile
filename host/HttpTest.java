package app.hermesmobile.core;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/**
 * Http 的三处边界回归测试（真实起一个本地 HTTP 服务器）：
 *  1) cookie 的 Domain/Path/Secure/Expires 是否按请求 URL 匹配；
 *  2) 301/302 重定向是否跟随、且带上前一跳种下的 cookie；
 *  3) chunked 的中文响应是否按字节还原（以前在字符串上按字节切会错位）。
 */
public class HttpTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            pass++;
            System.out.println("PASS " + name);
        } else {
            fail++;
            System.out.println("FAIL " + name + "  " + detail);
        }
    }

    public static void main(String[] args) throws Exception {
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = srv.getAddress().getPort();

        // 1) 种 cookie：Path=/hermes-agent，另一个 Path=/only-secure 且 Secure
        srv.createContext("/seed", ex -> {
            ex.getResponseHeaders().add("Set-Cookie", "sid=abc123; Path=/hermes-agent; Max-Age=3600");
            ex.getResponseHeaders().add("Set-Cookie", "sec=1; Path=/; Secure");
            reply(ex, 200, "seeded");
        });

        // 2) /hermes-agent/api 回显收到的 Cookie 头
        srv.createContext("/hermes-agent/api", ex -> {
            String ck = ex.getRequestHeaders().getFirst("Cookie");
            reply(ex, 200, "cookie=" + (ck == null ? "" : ck));
        });

        // 3) /other 看不到 Path 限定的 sid
        srv.createContext("/other", ex -> {
            String ck = ex.getRequestHeaders().getFirst("Cookie");
            reply(ex, 200, "cookie=" + (ck == null ? "" : ck));
        });

        // 4) 重定向：/old 301 → /hermes-agent/api
        srv.createContext("/old", ex -> {
            ex.getResponseHeaders().add("Location", "/hermes-agent/api");
            ex.sendResponseHeaders(301, -1);
            ex.close();
        });

        // 5) chunked 中文：交给 JDK 分帧，客户端应还原成原文
        srv.createContext("/chunked", ex -> {
            ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
            ex.sendResponseHeaders(200, 0);   // 0 = chunked，JDK 自己分帧
            OutputStream out = ex.getResponseBody();
            out.write("{\"text\":\"你好，世界\"}".getBytes(StandardCharsets.UTF_8));
            out.write("，还有第二段中文".getBytes(StandardCharsets.UTF_8));
            out.flush();
            ex.close();
        });

        // 6) 跨主机重定向：用于验证恢复的 cookie 不会泄漏到别的 host
        srv.createContext("/cross-redir", ex -> {
            ex.getResponseHeaders().add("Location", "http://localhost:" + port + "/other");
            ex.sendResponseHeaders(302, -1);
            ex.close();
        });

        // 7) 根路径重定向：用于验证 baseUrl 归一化
        srv.createContext("/root", ex -> {
            ex.getResponseHeaders().add("Location", "/hermes-agent/");
            ex.sendResponseHeaders(301, -1);
            ex.close();
        });
        srv.createContext("/hermes-agent/", ex -> reply(ex, 200, "ok"));
        srv.createContext("/cross-root", ex -> {
            ex.getResponseHeaders().add("Location", "http://localhost:1/hermes-agent/");
            ex.sendResponseHeaders(302, -1);
            ex.close();
        });
        srv.createContext("/query-root", ex -> {
            ex.getResponseHeaders().add("Location", "/hermes-agent/?x=1#frag");
            ex.sendResponseHeaders(302, -1);
            ex.close();
        });
        // 生产网关的真实行为：GET / -> /login?next=/ -> 200 登录页
        srv.createContext("/login-root", ex -> {
            ex.getResponseHeaders().add("Location", "/login?next=%2F");
            ex.sendResponseHeaders(302, -1);
            ex.close();
        });
        srv.createContext("/login", ex -> reply(ex, 200, "login page"));
        srv.createContext("/deep-root", ex -> {
            ex.getResponseHeaders().add("Location", "/app/hermes-agent/webapp/");
            ex.sendResponseHeaders(302, -1);
            ex.close();
        });

        srv.start();
        String base = "http://127.0.0.1:" + port;
        Http http = new Http(base);

        // --- cookie 属性 ---
        http.get("/seed");
        String withSid = http.get("/hermes-agent/api").body;
        check("cookie Path 命中时发送", withSid.contains("sid=abc123"), withSid);

        String other = http.get("/other").body;
        check("cookie Path 不命中时不发送", !other.contains("sid=abc123"), other);

        String secure = http.cookieHeader(base + "/x");
        check("Secure cookie 不在 http 上发送", !secure.contains("sec=1"), secure);
        String secureTls = http.cookieHeader("https://127.0.0.1/x");
        check("Secure cookie 在 https 上发送", secureTls.contains("sec=1"), secureTls);

        // --- 过期 ---
        srv.createContext("/expire", ex -> {
            ex.getResponseHeaders().add("Set-Cookie", "gone=1; Path=/; Max-Age=0");
            reply(ex, 200, "bye");
        });
        http.get("/expire");
        check("Max-Age=0 即删除 cookie", !http.cookies.containsKey("gone"), http.cookies.keySet().toString());

        // --- 重定向 ---
        Http.Resp redirected = http.get("/old");
        check("跟随 301 重定向", redirected.code == 200 && redirected.body.startsWith("cookie="), redirected.toString());
        check("重定向后仍带 cookie", redirected.body.contains("sid=abc123"), redirected.body);

        // --- chunked 中文 ---
        Http.Resp chunked = http.get("/chunked");
        String expect = "{\"text\":\"你好，世界\"}，还有第二段中文";
        check("chunked 中文按字节还原", chunked.body.equals(expect),
                "got=" + chunked.body + " len=" + chunked.body.length() + " expect=" + expect);

        // --- dechunk 直接按字节（以前在字符串上按字节切，中文会错位） ---
        String zh = "中文分块测试";
        byte[] payload = zh.getBytes(StandardCharsets.UTF_8);
        java.io.ByteArrayOutputStream framed = new java.io.ByteArrayOutputStream();
        int cut = payload.length / 2;
        framed.write((Integer.toHexString(cut) + "\r\n").getBytes(StandardCharsets.US_ASCII));
        framed.write(payload, 0, cut);
        framed.write("\r\n".getBytes(StandardCharsets.US_ASCII));
        framed.write((Integer.toHexString(payload.length - cut) + "\r\n").getBytes(StandardCharsets.US_ASCII));
        framed.write(payload, cut, payload.length - cut);
        framed.write("\r\n0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        String dechunked = new String(Http.dechunk(framed.toByteArray()), StandardCharsets.UTF_8);
        check("dechunk 按字节还原中文", dechunked.equals(zh), "got=" + dechunked);

        // --- 恢复 cookie 必须重新绑定 host，跨主机重定向不能泄漏 ---
        java.util.Map<String, String> saved = new java.util.LinkedHashMap<>();
        saved.put("sid", "restored");
        Http restored = new Http(base);
        restored.importCookies(saved);
        String sameHost = restored.get("/hermes-agent/api").body;
        check("恢复 cookie 同 host 可用", sameHost.contains("sid=restored"), sameHost);
        String crossHost = restored.get("/cross-redir").body;
        check("恢复 cookie 不随跨 host 重定向外发", !crossHost.contains("sid=restored"), crossHost);

        // --- jar 与 cookies 不同步时必须失败关闭，不能把无属性 cookie 发到任意域 ---
        Http orphan = new Http(base);
        orphan.cookies.put("orphan", "leak");
        String orphanHeader = orphan.cookieHeader("http://evil.example/x");
        check("jar 不同步的 cookie 不发送", !orphanHeader.contains("orphan"), orphanHeader);

        // --- baseUrl 归一化：REST 与 WS 最终使用同一个重定向后路径 ---
        Http norm = new Http(base + "/root");
        String normalized = norm.normalizeBaseUrl();
        check("baseUrl 归一化到重定向后路径", normalized.equals(base + "/hermes-agent"),
                "got=" + normalized);

        // --- 跨源 30x 不改写 baseUrl；query / fragment 必须截掉 ---
        Http crossRoot = new Http(base + "/cross-root");
        String crossBefore = crossRoot.baseUrl;
        String crossAfter = crossRoot.normalizeBaseUrl();
        check("跨源重定向不改写 baseUrl", crossAfter.equals(crossBefore),
                "before=" + crossBefore + " after=" + crossAfter);

        Http queryRoot = new Http(base + "/query-root");
        String queryAfter = queryRoot.normalizeBaseUrl();
        check("baseUrl 归一化去掉 query/fragment", queryAfter.equals(base + "/hermes-agent"),
                "got=" + queryAfter);

        // --- 生产网关根路径会 302 到登录页：不能把 /login 当 baseUrl ---
        Http loginRoot = new Http(base + "/login-root");
        String loginBefore = loginRoot.baseUrl;
        String loginAfter = loginRoot.normalizeBaseUrl();
        check("登录页重定向不改写 baseUrl", loginAfter.equals(loginBefore),
                "before=" + loginBefore + " after=" + loginAfter);

        Http deepRoot = new Http(base + "/deep-root");
        String deepBefore = deepRoot.baseUrl;
        String deepAfter = deepRoot.normalizeBaseUrl();
        check("多段页面路径不改写 baseUrl", deepAfter.equals(deepBefore),
                "before=" + deepBefore + " after=" + deepAfter);

        // --- 用户显式填的多段部署路径（/apps/hermes）原样保留，不再探测 ---
        Http multi = new Http(base + "/apps/hermes");
        String multiBefore = multi.baseUrl;
        String multiAfter = multi.normalizeBaseUrl();
        check("多段部署路径不被探测改写", multiAfter.equals(multiBefore),
                "before=" + multiBefore + " after=" + multiAfter);

        srv.stop(0);
        System.out.println();
        System.out.println("通过 " + pass + " 项，失败 " + fail + " 项");
        if (fail > 0) System.exit(1);
    }

    private static void reply(HttpExchange ex, int code, String body) throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
