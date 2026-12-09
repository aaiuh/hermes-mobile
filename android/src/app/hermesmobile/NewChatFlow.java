/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import app.hermesmobile.core.HermesClient;

import static app.hermesmobile.MainActivity.str;

/** 新建会话流程：选 bot → 选模型 → 选推理强度 → 建会话并切过去。 */
final class NewChatFlow {

    private final MainActivity host;

    NewChatFlow(MainActivity host) {
        this.host = host;
    }

    void newChat() {
        host.autoOpened = true;   // 用户已明确要一个新会话，别再被启动恢复拽走
        if (!host.ws.isReady()) {
            host.setStatus("连接中，稍后再试");
            TdToast.show(host, "还没连上网关，等状态栏显示「已连接」再试");
            return;
        }
        pickBotForNewChat();
    }

    /** 第一步：选 bot。列表没拉到就退回当前 bot。 */
    private void pickBotForNewChat() {
        final List<String> names = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        for (Map<String, Object> p : host.profiles) {
            String n = str(p.get("name"), "");
            if (n.isEmpty()) continue;
            String disp = str(p.get("display_name"), "");
            if (disp.isEmpty()) disp = str(p.get("bot_title"), "");
            if (disp.isEmpty()) disp = n;
            names.add(n);
            labels.add(n.equals(host.profile) ? disp + "（当前）" : disp);
        }
        if (names.isEmpty()) {
            pickModelForNewChat(host.profile);
            return;
        }
        Dialogs.list(host, "新建会话 · 选择 bot", labels.toArray(new String[0]), idx -> {
            if (idx < 0 || idx >= names.size()) return;
            pickModelForNewChat(names.get(idx));
        });
    }

    /** 第二步：选模型（含「跟随 bot 默认」）。 */
    private void pickModelForNewChat(final String targetProfile) {
        host.setStatus("读取模型列表…");
        host.bg(() -> {
            try {
                final Map<String, Object> opt = host.client.modelOptions(false, targetProfile);
                final List<String[]> rows = new ArrayList<>();
                final List<String> labels = new ArrayList<>();
                labels.add("跟随 bot 默认模型");
                final String cur = str(opt.get("model"), "");
                final String curProv = str(opt.get("provider"), "");
                for (Object po : MainActivity.JsonList.of(opt.get("providers"))) {
                    if (!(po instanceof Map)) continue;
                    Map<?, ?> pm = (Map<?, ?>) po;
                    String slug = str(pm.get("slug"), str(pm.get("name"), ""));
                    for (Object mo : MainActivity.JsonList.of(pm.get("models"))) {
                        String mid = mo == null ? "" : String.valueOf(mo);
                        if (mid.isEmpty()) continue;
                        rows.add(new String[]{slug, mid});
                        labels.add((mid.equals(cur) && slug.equals(curProv) ? mid + "（当前）" : mid)
                                + (slug.isEmpty() ? "" : "  ·  " + slug));
                    }
                }
                host.ui.post(() -> {
                    host.setStatus(host.ws.isReady() ? "已连接" : host.lastStatus);
                    Dialogs.list(host, "选择模型 · " + targetProfile, labels.toArray(new String[0]), idx -> {
                        String prov = null, mdl = null;
                        if (idx > 0 && idx - 1 < rows.size()) {
                            String[] r = rows.get(idx - 1);
                            prov = r[0];
                            mdl = r[1];
                        }
                        pickReasoningForNewChat(targetProfile, prov, mdl);
                    });
                });
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "未知错误" : e.getMessage();
                host.ui.post(() -> {
                    host.setStatus("读取模型列表失败：" + msg);
                    TdToast.longShow(host, "读取模型列表失败：" + msg);
                });
            }
        });
    }

    /** 第三步：选推理强度（内核 VALID_REASONING_EFFORTS，首项跟随 bot 配置）。 */
    private void pickReasoningForNewChat(final String targetProfile, final String provider, final String model) {
        final String[] levels = {"minimal", "low", "medium", "high", "xhigh", "max", "ultra"};
        final String[] labels = new String[levels.length + 1];
        labels[0] = "跟随 bot 默认推理强度";
        for (int i = 0; i < levels.length; i++) labels[i + 1] = levels[i];
        Dialogs.list(host, "选择推理强度", labels, idx -> {
            String effort = (idx <= 0 || idx > levels.length) ? null : levels[idx - 1];
            createNewChat(targetProfile, provider, model, effort);
        });
    }

    /** 第四步：按选中的 bot + 模型 + 推理强度建会话并切过去。 */
    void createNewChat(final String targetProfile, final String provider, final String model) {
        createNewChat(targetProfile, provider, model, null);
    }

    private void createNewChat(final String targetProfile, final String provider, final String model,
                               final String reasoningEffort) {
        host.setStatus("新建会话…");
        host.bg(() -> {
            try {
                Map<String, Object> created = host.client.createSession(targetProfile, null, provider, model, reasoningEffort);
                final String sid = str(created.get("session_id"), "");
                host.ui.post(() -> {
                    host.profile = targetProfile;
                    host.session.sid = sid;
                    host.session.row = null;
                    host.paintProfileChip();
                    host.profileView.setText("Hermes");
                    host.chatBox.removeAllViews();
                    host.cards.approvals().clearApprovals();
                    host.turns.reset();
                    host.cards.thinking().clearLive();
                    host.cards.outbox().clear();
                    host.session.running = false;
                    host.paintSendButton();
                    host.cards.outbox().render();
                    host.cards.resetTodo();
                    host.emptyState.setVisibility(View.VISIBLE);
                    if (model != null && !model.isEmpty()) {
                        host.currentModel = model;
                        host.currentProvider = provider;
                        host.refreshEffortCell();
                    }
                    host.setStatus("已连接");
                    host.loadSessions();
                });
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "未知错误" : e.getMessage();
                HermesClient.log("host.session.create 失败: " + msg);
                host.ui.post(() -> {
                    host.setStatus("新建失败：" + msg);
                    TdToast.longShow(host, "新建会话失败：" + msg);
                });
            }
        });
    }


}
