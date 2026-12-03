/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
 */
import app.hermesmobile.core.HermesClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 端到端验证「非 default profile 的图片附件」：
 * 登录 → 建会话(profile) → HTTP 上传图片(带 ?profile=) → prompt.submit 带 attachments。
 * 断言：submit 不抛 4001，且上传返回的 path 落在该 profile 的 cache/images 下。
 *
 * 用法：java ImageAttachProbe <base> <user> <pass> <profile>
 */
public final class ImageAttachProbe {

    public static void main(String[] args) throws Exception {
        String base = args[0], user = args[1], pass = args[2], profile = args[3];
        HermesClient c = new HermesClient(base);
        c.login(user, pass);
        System.out.println("[login] ok -> " + base);

        final Object done = new Object();
        final StringBuilder reply = new StringBuilder();
        c.connect(new HermesClient.Events() {
            @Override
            public void onEvent(String type, Map<String, Object> payload) {
                if ("message.delta".equals(type)) {
                    Object t = payload.get("text");
                    if (t != null) reply.append(t);
                } else if ("message.complete".equals(type)) {
                    synchronized (done) { done.notifyAll(); }
                }
            }
        });
        if (!c.awaitReady(20000)) throw new IllegalStateException("ws not ready");

        Map<String, Object> created = c.createSession(profile, null);
        String sid = String.valueOf(created.get("session_id"));
        System.out.println("[session] " + sid + " profile=" + profile);

        Map<String, Object> up = c.uploadImage(ProbeFixtures.PNG, "probe.png", "image/png", profile);
        String path = String.valueOf(up.get("path"));
        System.out.println("[upload] path=" + path);
        if (!path.contains("/profiles/" + profile + "/")) {
            System.out.println("[FAIL] 上传落点不在 " + profile + " 的目录下");
            System.exit(2);
        }

        List<Map<String, Object>> atts = new ArrayList<>();
        Map<String, Object> att = new LinkedHashMap<>();
        att.put("path", path);
        att.put("mime", "image/png");
        atts.add(att);

        try {
            Map<String, Object> receipt = c.submit(sid, "回一个字：好", profile, atts);
            System.out.println("[submit] ok receipt=" + receipt);
        } catch (Exception e) {
            System.out.println("[FAIL] submit 被拒: " + e.getMessage());
            c.disconnect();
            System.exit(3);
        }
        System.out.println("[degraded] " + c.lastSubmitDegraded);
        synchronized (done) { done.wait(120000); }
        System.out.println("[reply] " + reply);
        c.disconnect();
        System.out.println("[PASS] 非 default profile 的图片附件走通了");
        System.exit(0);
    }
}
