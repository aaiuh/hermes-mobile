/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile.core;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * 最小 RFC6455 WebSocket 客户端（wss 支持 SNI），只做 Hermes 网关需要的事：
 * 文本帧、分片重组、ping/pong、close。无第三方依赖。
 */
public final class Ws {

    public interface Listener {
        void onOpen();

        void onText(String text);

        void onClosed(int code, String reason);

        void onError(Throwable error);
    }

    private final Object writeLock = new Object();
    private static final SecureRandom RNG = new SecureRandom();
    /** 单帧上限 16MB、单条消息（可能分片）上限 32MB：超过就直接断开，避免恶意/异常服务端把内存打爆。 */
    private static final int MAX_FRAME = 16 * 1024 * 1024;
    private static final int MAX_MESSAGE = 32 * 1024 * 1024;
    private Socket socket;
    private InputStream in;
    private OutputStream out;
    private Thread reader;
    private volatile long lastInboundAt = System.currentTimeMillis();
    private static final long PING_INTERVAL_MS = 25000L;   // 空转 25 秒发一次 ping
    private static final long PING_TIMEOUT_MS = 60000L;    // 60 秒没有任何入站帧就判死
    private volatile boolean open;
    private volatile boolean notifiedClose;
    private Listener listener;

    public boolean isOpen() { return open; }

    /** 阻塞连接；返回后 reader 线程已在跑。 */
    public void connect(String url, Map<String, String> headers, String[] subprotocols, Listener listener) throws IOException {
        this.listener = listener;
        this.notifiedClose = false;
        URI uri = URI.create(url);
        boolean tls = "wss".equalsIgnoreCase(uri.getScheme());
        String host = uri.getHost();
        int port = uri.getPort() > 0 ? uri.getPort() : (tls ? 443 : 80);
        String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();

        Socket raw = new Socket();
        raw.connect(new InetSocketAddress(host, port), 15000);
        raw.setTcpNoDelay(true);
        if (tls) {
            SSLSocketFactory f = (SSLSocketFactory) SSLSocketFactory.getDefault();
            SSLSocket ssl = (SSLSocket) f.createSocket(raw, host, port, true);
            try {
                SSLParameters params = ssl.getSSLParameters();
                params.setServerNames(java.util.Collections.singletonList(new javax.net.ssl.SNIHostName(host)));
                ssl.setSSLParameters(params);
            } catch (Throwable ignored) {
                // SNIHostName 在 Android 24 以下不存在：退化为不显式设 SNI
            }
            ssl.startHandshake();
            socket = ssl;
        } else {
            socket = raw;
        }
        in = new DataInputStream(socket.getInputStream());
        out = socket.getOutputStream();

        byte[] nonce = new byte[16];
        RNG.nextBytes(nonce);
        String key = Base64.getEncoder().encodeToString(nonce);
        StringBuilder req = new StringBuilder();
        req.append("GET ").append(path).append(" HTTP/1.1\r\n");
        req.append("Host: ").append(host).append(port == (tls ? 443 : 80) ? "" : ":" + port).append("\r\n");
        req.append("Upgrade: websocket\r\n");
        req.append("Connection: Upgrade\r\n");
        req.append("Sec-WebSocket-Key: ").append(key).append("\r\n");
        req.append("Sec-WebSocket-Version: 13\r\n");
        req.append("User-Agent: HermesNative/1.0\r\n");
        if (subprotocols != null && subprotocols.length > 0) {
            req.append("Sec-WebSocket-Protocol: ").append(String.join(", ", subprotocols)).append("\r\n");
        }
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                req.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
            }
        }
        req.append("\r\n");
        out.write(req.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();

        Map<String, String> resp = readHandshake(in);
        String status = resp.get(":status");
        if (status == null || !status.contains("101")) {
            closeQuietly();
            String body = "";
            try {
                StringBuilder sb = new StringBuilder();
                int b;
                int guard = 0;
                while ((b = in.read()) >= 0 && guard++ < 600) sb.append((char) b);
                body = sb.toString().replace("\r", " ").replace("\n", " ").trim();
            } catch (IOException ignored) {
            }
            throw new IOException("握手被拒: " + status + " " + (body.isEmpty() ? resp.toString() : body));
        }
        open = true;
        if (listener != null) listener.onOpen();
        reader = new Thread(this::readLoop, "ws-reader");
        reader.setDaemon(true);
        reader.start();
        startHeartbeat();
    }

    private Map<String, String> readHandshake(InputStream is) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int state = 0;
        while (state < 4) {
            int b = is.read();
            if (b < 0) throw new EOFException("握手连接断开");
            head.write(b);
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if ((state == 1 || state == 3) && b == '\n') state++;
            else state = b == '\r' ? 1 : 0;
            if (head.size() > 65536) throw new IOException("握手响应过大");
        }
        String text = new String(head.toByteArray(), StandardCharsets.ISO_8859_1);
        Map<String, String> headers = new LinkedHashMap<>();
        String[] lines = text.split("\r\n");
        headers.put(":status", lines.length > 0 ? lines[0] : "");
        for (int i = 1; i < lines.length; i++) {
            int idx = lines[i].indexOf(':');
            if (idx > 0) {
                headers.put(lines[i].substring(0, idx).trim().toLowerCase(),
                        lines[i].substring(idx + 1).trim());
                if (lines[i].toLowerCase().startsWith("sec-websocket-protocol")) {
                    headers.put(":protocol", lines[i].substring(idx + 1).trim());
                }
            }
        }
        return headers;
    }

    // ---------------- 读 ----------------

    private void readLoop() {
        ByteArrayOutputStream fragments = null;
        int fragmentOpcode = -1;
        try {
            while (open) {
                int b0 = in.read();
                if (b0 < 0) throw new EOFException("连接被关闭");
                boolean fin = (b0 & 0x80) != 0;
                int opcode = b0 & 0x0F;
                int b1 = in.read();
                if (b1 < 0) throw new EOFException("连接被关闭");
                boolean masked = (b1 & 0x80) != 0;
                long len = b1 & 0x7F;
                if (len == 126) {
                    len = ((in.read() & 0xFF) << 8) | (in.read() & 0xFF);
                } else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) len = (len << 8) | (in.read() & 0xFF);
                }
                byte[] mask = null;
                if (masked) {
                    mask = new byte[4];
                    readFully(mask, 0, 4);
                }
                if (len < 0 || len > MAX_FRAME) throw new IOException("帧长度非法: " + len);
                byte[] payload = new byte[(int) len];
                readFully(payload, 0, payload.length);
                if (mask != null) {
                    for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i % 4];
                }
                lastInboundAt = System.currentTimeMillis();   // 任何帧（含 pong/ping）都说明链路活着
                switch (opcode) {
                    case 0x0: { // continuation
                        if (fragments == null) continue;
                        fragments.write(payload);
                        if (fragments.size() > MAX_MESSAGE) throw new IOException("消息体过大");
                        if (fin) {
                            emit(fragmentOpcode, fragments.toByteArray());
                            fragments = null;
                            fragmentOpcode = -1;
                        }
                        break;
                    }
                    case 0x1:
                    case 0x2: {
                        if (!fin) {
                            fragments = new ByteArrayOutputStream();
                            fragments.write(payload);
                            fragmentOpcode = opcode;
                        } else {
                            emit(opcode, payload);
                        }
                        break;
                    }
                    case 0x8: { // close
                        int code = 1005;
                        String reason = "";
                        if (payload.length >= 2) {
                            code = ((payload[0] & 0xFF) << 8) | (payload[1] & 0xFF);
                            reason = new String(payload, 2, payload.length - 2, StandardCharsets.UTF_8);
                        }
                        sendFrame(0x8, payload);
                        shutdown(code, reason);
                        return;
                    }
                    case 0x9: { // ping
                        sendFrame(0xA, payload);
                        break;
                    }
                    case 0xA:
                        break;
                    default:
                        break;
                }
            }
        } catch (Throwable t) {
            if (open) {
                shutdown(-1, t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                if (listener != null) listener.onError(t);
            }
        }
    }

    /** 客户端主动心跳：空转 25 秒发一次 ping，60 秒没有任何入站帧就判链路已死。 */
    private void startHeartbeat() {
        Thread t = new Thread(() -> {
            while (open) {
                try {
                    Thread.sleep(PING_INTERVAL_MS);
                } catch (InterruptedException e) {
                    return;
                }
                if (!open) return;
                long idle = System.currentTimeMillis() - lastInboundAt;
                if (idle > PING_TIMEOUT_MS) {
                    shutdown(-1, "心跳超时（" + idle / 1000 + " 秒无入站帧）");
                    if (listener != null) listener.onError(new IOException("心跳超时"));
                    return;
                }
                if (idle >= PING_INTERVAL_MS) {
                    try {
                        sendFrame(0x9, new byte[]{'h', 'b'});
                    } catch (IOException e) {
                        shutdown(-1, "心跳发送失败: " + e.getMessage());
                        if (listener != null) listener.onError(e);
                        return;
                    }
                }
            }
        }, "ws-heartbeat");
        t.setDaemon(true);
        t.start();
    }

    private void emit(int opcode, byte[] payload) {
        if (opcode != 0x1 || listener == null) return;
        listener.onText(new String(payload, StandardCharsets.UTF_8));
    }

    private void readFully(byte[] buf, int off, int len) throws IOException {
        int read = 0;
        while (read < len) {
            int n = in.read(buf, off + read, len - read);
            if (n < 0) throw new EOFException("连接被关闭");
            read += n;
        }
    }

    // ---------------- 写 ----------------

    public void send(String text) throws IOException {
        sendFrame(0x1, text.getBytes(StandardCharsets.UTF_8));
    }

    private void sendFrame(int opcode, byte[] payload) throws IOException {
        if (!open) throw new IOException("WebSocket 未连接");
        byte[] mask = new byte[4];
        RNG.nextBytes(mask);
        synchronized (writeLock) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream(payload.length + 14);
            buf.write(0x80 | opcode);
            if (payload.length < 126) {
                buf.write(0x80 | payload.length);
            } else if (payload.length <= 0xFFFF) {
                buf.write(0x80 | 126);
                buf.write((payload.length >> 8) & 0xFF);
                buf.write(payload.length & 0xFF);
            } else {
                buf.write(0x80 | 127);
                long len = payload.length;
                for (int i = 7; i >= 0; i--) buf.write((int) ((len >> (8 * i)) & 0xFF));
            }
            buf.write(mask, 0, 4);
            byte[] masked = new byte[payload.length];
            for (int i = 0; i < payload.length; i++) masked[i] = (byte) (payload[i] ^ mask[i % 4]);
            buf.write(masked, 0, masked.length);
            out.write(buf.toByteArray());
            out.flush();
        }
    }

    public void close() {
        if (!open) return;
        try {
            sendFrame(0x8, new byte[]{0x03, (byte) 0xE8});
        } catch (IOException ignored) {
        }
        shutdown(1000, "bye");
    }

    private void shutdown(int code, String reason) {
        open = false;
        closeQuietly();
        if (notifiedClose) return;   // close() 与读线程可能同时收尾，onClosed 只报一次
        notifiedClose = true;
        if (listener != null) listener.onClosed(code, reason);
    }

    private void closeQuietly() {
        Socket s = socket;
        socket = null;
        if (s == null) return;
        try {
            s.close();
        } catch (IOException ignored) {
        }
    }
}
