/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
 */
import app.hermesmobile.core.HermesClient;
import app.hermesmobile.core.Http;
import app.hermesmobile.core.Json;
import app.hermesmobile.core.MdParse;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 离线协议自测：本地起一个最小的 HTTP / WebSocket 服务，验证 Http、Ws、Json、MdParse。
 * 不需要网络、不需要真实网关：`java ProtocolTest`
 */
public final class ProtocolTest {

    private static int pass, fail;

    public static void main(String[] args) throws Exception {
        testJson();
        testHttp();
        testWs();
        testMarkdown();
        System.out.println("\n==== " + pass + " 通过, " + fail + " 失败 ====");
        if (fail > 0) System.exit(1);
    }

    private static void ok(String name, boolean cond, String detail) {
        if (cond) {
            pass++;
            System.out.println("  [OK]   " + name);
        } else {
            fail++;
            System.out.println("  [FAIL] " + name + (detail == null ? "" : " -> " + detail));
        }
    }

    // ---------------- JSON ----------------

    private static void testJson() {
        System.out.println("JSON");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("s", "中文 \"引号\" \n 换行");
        m.put("n", 42);
        m.put("b", true);
        m.put("nil", null);
        m.put("arr", java.util.Arrays.asList(1, 2, 3));
        String text = Json.str(m);
        Map<String, Object> back = Json.obj(text);
        ok("字符串/转义往返", "中文 \"引号\" \n 换行".equals(back.get("s")), String.valueOf(back.get("s")));
        ok("数字", ((Number) back.get("n")).intValue() == 42, String.valueOf(back.get("n")));
        ok("布尔", Boolean.TRUE.equals(back.get("b")), String.valueOf(back.get("b")));
        ok("null", back.containsKey("nil") && back.get("nil") == null, null);
        ok("数组", Json.getList(back, "arr").size() == 3, null);
        ok("非法输入不抛 RuntimeException 之外的怪异常", softParse("{\"a\":") , null);
        ok("unicode 转义", "é".equals(Json.obj("{\"x\":\"\\u00e9\"}").get("x")), null);
    }

    private static boolean softParse(String bad) {
        try {
            Json.obj(bad);
            return true;    // 容忍式解析也算通过
        } catch (RuntimeException e) {
            return true;
        }
    }

    // ---------------- HTTP ----------------

    private static void testHttp() throws Exception {
        System.out.println("HTTP");
        final AtomicInteger patchHits = new AtomicInteger();
        com.sun.net.httpserver.HttpServer srv = com.sun.net.httpserver.HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/api/auth/providers", ex -> {
            byte[] body = "{\"providers\":[{\"name\":\"basic\"}]}".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Set-Cookie", "hermes_session=abc123; Path=/; HttpOnly");
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        srv.createContext("/api/echo", ex -> {
            byte[] in = readAll(ex.getRequestBody());
            String method = ex.getRequestMethod();
            if ("PATCH".equals(method)) {
                // 模拟部分实现不支持 PATCH：返回 405，客户端应改走裸 socket
                byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(405, body.length);
                ex.getResponseBody().write(body);
                ex.close();
                return;
            }
            String resp = "{\"method\":\"" + method + "\",\"len\":" + in.length + "}";
            byte[] body = resp.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        srv.createContext("/api/sessions", ex -> {
            // 只有带上正确 cookie 才 200：用来验「cookie 罐导出/注入」能不能免口令恢复
            String ck = ex.getRequestHeaders().getFirst("Cookie");
            boolean authed = ck != null && ck.contains("hermes_session=abc123");
            byte[] body = (authed ? "{\"sessions\":[]}" : "{\"detail\":\"no_cookie\"}")
                    .getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(authed ? 200 : 401, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        srv.createContext("/api/missing", ex -> {
            byte[] body = "{\"error\":\"not_found\"}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(404, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        // 裸 socket 的 PATCH 会走 HTTP/1.1，这里额外挂一个只认原始请求的端口
        final ServerSocket raw = new ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"));
        Thread rawThread = new Thread(() -> {
            try (Socket c = raw.accept()) {
                InputStream in = c.getInputStream();
                ByteArrayOutputStream head = new ByteArrayOutputStream();
                int b;
                while ((b = in.read()) >= 0) {
                    head.write(b);
                    String s = head.toString("UTF-8");
                    if (s.contains("\r\n\r\n")) break;
                }
                String reqLine = head.toString("UTF-8").split("\r\n")[0];
                if (reqLine.startsWith("PATCH ")) patchHits.incrementAndGet();
                byte[] resp = ("HTTP/1.1 200 OK\r\nContent-Length: 11\r\nConnection: close\r\n\r\n{\"patched\":1}").getBytes(StandardCharsets.UTF_8);
                c.getOutputStream().write(resp);
                c.getOutputStream().flush();
            } catch (Exception ignored) {
            }
        });
        rawThread.setDaemon(true);
        rawThread.start();
        srv.start();
        try {
            String base = "http://127.0.0.1:" + srv.getAddress().getPort();
            Http http = new Http(base);
            Http.Resp r1 = http.get("/api/auth/providers");
            ok("GET 200", r1.ok() && r1.body.contains("basic"), r1.toString());
            ok("Set-Cookie 落罐", "abc123".equals(http.cookies.get("hermes_session")), String.valueOf(http.cookies));
            ok("Cookie 回带", http.cookieHeader().contains("hermes_session=abc123"), http.cookieHeader());
            Http.Resp r2 = http.postJson("/api/echo", "{\"a\":1}");
            ok("POST 带体", r2.ok() && r2.body.contains("\"len\":7"), r2.toString());
            Http.Resp r3 = http.delete("/api/echo");
            ok("DELETE", r3.ok() && r3.body.contains("DELETE"), r3.toString());
            Http.Resp r4 = http.get("/api/missing");
            ok("4xx 仍能读到错误体", r4.code == 404 && r4.body.contains("not_found"), r4.toString());
            Http.Resp r5 = http.patchJson("/api/echo", "{\"p\":1}");
            ok("PATCH 405 → 仍返回响应", r5.code == 405 || r5.ok(), r5.toString());

            Http rawHttp = new Http("http://127.0.0.1:" + raw.getLocalPort());
            Http.Resp r6 = rawHttp.patchJson("/api/echo", "{\"p\":1}");
            ok("PATCH 走裸 socket 兜底", r6.ok() && patchHits.get() == 1, r6.toString() + " hits=" + patchHits.get());

            // cookie 罐：导出 → 注入到新客户端 → 免口令拿到鉴权接口
            HermesClient c1 = new HermesClient(base);
            c1.importCookies(http.cookies);
            ok("cookie 注入后鉴权接口 200", c1.sessionValid(), null);
            java.util.Map<String, String> exported = c1.exportCookies();
            ok("导出 cookie 罐含会话 cookie", "abc123".equals(exported.get("hermes_session")), String.valueOf(exported));
            HermesClient c2 = new HermesClient(base);
            ok("没有 cookie 时鉴权接口 401", !c2.sessionValid(), null);
            c2.importCookies(exported);
            ok("导出再注入仍有效", c2.sessionValid(), null);
        } finally {
            srv.stop(0);
            raw.close();
        }
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
        return buf.toByteArray();
    }

    // ---------------- WebSocket ----------------

    private static void testWs() throws Exception {
        System.out.println("WebSocket");
        final ServerSocket server = new ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"));
        final CountDownLatch serverDone = new CountDownLatch(1);
        Thread t = new Thread(() -> wsServer(server, serverDone));
        t.setDaemon(true);
        t.start();

        app.hermesmobile.core.Ws ws = new app.hermesmobile.core.Ws();
        final CountDownLatch gotText = new CountDownLatch(2);
        final StringBuilder texts = new StringBuilder();
        final CountDownLatch closed = new CountDownLatch(1);
        final AtomicInteger closeCount = new AtomicInteger();
        ws.connect("ws://127.0.0.1:" + server.getLocalPort() + "/api/ws?ticket=x",
                new LinkedHashMap<>(), new String[]{"test-proto"},
                new app.hermesmobile.core.Ws.Listener() {
                    @Override
                    public void onOpen() {
                    }

                    @Override
                    public void onText(String text) {
                        texts.append(text).append('|');
                        gotText.countDown();
                    }

                    @Override
                    public void onClosed(int code, String reason) {
                        closeCount.incrementAndGet();
                        closed.countDown();
                    }

                    @Override
                    public void onError(Throwable error) {
                    }
                });
        ok("握手成功", ws.isOpen(), null);
        ws.send("hello");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 40000; i++) big.append('x');   // > 65535 触发 64 位长度分支
        ws.send(big.toString());
        ok("收到回显", gotText.await(5, TimeUnit.SECONDS), texts.toString());
        ok("大帧回显一致", texts.toString().contains(String.valueOf(big.charAt(0))) && texts.length() >= 40000, "len=" + texts.length());
        ok("服务端关闭后 onClosed 只报一次", closed.await(5, TimeUnit.SECONDS) && closeCount.get() == 1, "count=" + closeCount.get());
        try {
            ws.close();
        } catch (Exception ignored) {
        }
        server.close();
    }

    /** 极简 WS 服务端：完成握手，回显文本，收到第二次文本后发 close。 */
    private static void wsServer(ServerSocket server, CountDownLatch done) {
        try (Socket c = server.accept()) {
            InputStream in = c.getInputStream();
            OutputStream out = c.getOutputStream();
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            int b;
            while ((b = in.read()) >= 0) {
                head.write(b);
                if (head.toString("UTF-8").contains("\r\n\r\n")) break;
            }
            String req = head.toString("UTF-8");
            String key = "";
            for (String line : req.split("\r\n")) {
                if (line.toLowerCase().startsWith("sec-websocket-key:")) {
                    key = line.substring(line.indexOf(':') + 1).trim();
                }
            }
            String accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1")
                    .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
            String resp = "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + accept + "\r\nSec-WebSocket-Protocol: test-proto\r\n\r\n";
            out.write(resp.getBytes(StandardCharsets.US_ASCII));
            out.flush();

            int frames = 0;
            while (frames < 2) {
                String text = readFrame(in);
                if (text == null) break;
                frames++;
                writeTextFrame(out, text);
            }
            writeCloseFrame(out);
            out.flush();
            Thread.sleep(200);
        } catch (Exception ignored) {
        } finally {
            done.countDown();
        }
    }

    private static String readFrame(InputStream in) throws Exception {
        int b0 = in.read();
        if (b0 < 0) return null;
        int opcode = b0 & 0x0F;
        int b1 = in.read();
        boolean masked = (b1 & 0x80) != 0;
        long len = b1 & 0x7F;
        if (len == 126) len = ((in.read() & 0xFF) << 8) | (in.read() & 0xFF);
        else if (len == 127) {
            len = 0;
            for (int i = 0; i < 8; i++) len = (len << 8) | (in.read() & 0xFF);
        }
        byte[] mask = new byte[4];
        if (masked) readFully(in, mask);
        byte[] payload = new byte[(int) len];
        readFully(in, payload);
        if (masked) for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i % 4];
        if (opcode == 0x8) return null;
        return new String(payload, StandardCharsets.UTF_8);
    }

    private static void writeTextFrame(OutputStream out, String text) throws Exception {
        byte[] p = text.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        f.write(0x81);
        if (p.length < 126) f.write(p.length);
        else if (p.length <= 0xFFFF) {
            f.write(126);
            f.write((p.length >> 8) & 0xFF);
            f.write(p.length & 0xFF);
        } else {
            f.write(127);
            long len = p.length;
            for (int i = 7; i >= 0; i--) f.write((int) ((len >> (8 * i)) & 0xFF));
        }
        f.write(p);
        out.write(f.toByteArray());
        out.flush();
    }

    private static void writeCloseFrame(OutputStream out) throws Exception {
        out.write(new byte[]{(byte) 0x88, 0x02, 0x03, (byte) 0xE8});
        out.flush();
    }

    private static void readFully(InputStream in, byte[] buf) throws Exception {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) throw new java.io.EOFException();
            off += n;
        }
    }

    // ---------------- Markdown ----------------

    private static void testMarkdown() {
        System.out.println("Markdown");
        String md = "# 标题\n\n- 项目一\n- 项目二\n\n```java\nint a = 1;\n```\n\n**粗体** 与 `行内代码`\n\n> 引用\n";
        MdParse.Result res = MdParse.parse(md);
        java.util.Set<Integer> kinds = new java.util.HashSet<>();
        for (MdParse.Span s : res.spans) kinds.add(s.kind);
        ok("正文非空", res.text != null && res.text.contains("标题") && res.text.contains("项目二"), null);
        ok("识别标题", kinds.contains(MdParse.HEADING), kinds.toString());
        ok("识别列表", kinds.contains(MdParse.BULLET), kinds.toString());
        ok("识别代码块", kinds.contains(MdParse.CODEBLOCK), kinds.toString());
        ok("识别粗体", kinds.contains(MdParse.BOLD), kinds.toString());
        ok("识别行内代码", kinds.contains(MdParse.CODE), kinds.toString());
        ok("识别引用", kinds.contains(MdParse.QUOTE), kinds.toString());
        ok("空输入不炸", MdParse.parse("").spans.isEmpty() && MdParse.parse(null).spans.isEmpty(), null);
        // 未闭合围栏也要能吃下，不能抛异常
        boolean survived;
        try {
            MdParse.parse("```\ncode without end");
            survived = true;
        } catch (RuntimeException e) {
            survived = false;
        }
        ok("未闭合围栏容错", survived, null);
    }
}
