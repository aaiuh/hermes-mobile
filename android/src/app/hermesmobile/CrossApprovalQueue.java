/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 别的会话的审批：本地队列 + 弹窗提醒 + 多 profile 路由尝试。 */
final class CrossApprovalQueue {

    private final CardHost.ThemeHost theme;
    private final CardHost.ClientHost session;
    private final CardHost.UiActions actions;
    private final Runnable refresh;
    private final java.util.ArrayDeque<Map<String, Object>> queue = new java.util.ArrayDeque<>();
    private boolean dialogOpen;

    CrossApprovalQueue(CardHost.ThemeHost theme, CardHost.ClientHost session,
                       CardHost.UiActions actions, Runnable refresh) {
        this.theme = theme;
        this.session = session;
        this.actions = actions;
        this.refresh = refresh;
    }

    private static String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }

    // ---- 别的会话的审批：弹窗提醒，弹窗里直接选 ----

    void enqueue(String sid, Map<String, Object> payload) {
        if (sid == null || payload == null) return;
        Map<String, Object> item = new java.util.HashMap<>(payload);
        item.put("__sid", sid);
        queue.add(item);
        showNext();
    }

    private void showNext() {
        if (dialogOpen) return;
        final Map<String, Object> it = queue.poll();
        if (it == null) return;
        dialogOpen = true;

        String cmd = str(it.get("command"), "");
        String desc = str(it.get("description"), "");
        StringBuilder body = new StringBuilder();
        if (!desc.isEmpty()) body.append(desc).append("\n\n");
        if (!cmd.isEmpty()) body.append(cmd);
        if (body.length() == 0) body.append("（没有命令内容）");

        final android.app.Dialog d = Dialogs.message(theme.activity(), "另一个会话在等你审批", body.toString(),
                new String[]{"允许一次", "拒绝", "稍后"}, new Runnable[]{
                        () -> answer(it, "once"),
                        () -> answer(it, "deny"),
                        null
                });
        d.setOnDismissListener(x -> {
            dialogOpen = false;
            showNext();
        });
    }

    /** 回应跨会话审批：session.profile() 未知就挨个试（多 session.profile() 网关按 session.profile() 路由）。 */
    private void answer(final Map<String, Object> item, final String choice) {
        final String sid = str(item.get("__sid"), "");
        final Object gen = item.get("execution_generation");
        final String pid = str(item.get("prompt_id"), "");
        if (sid.isEmpty() || pid.isEmpty()) return;
        actions.bg(() -> {
            String okProf = null;
            String lastErr = "";
            for (String cand : profileCandidates()) {
                try {
                    session.client().respondApprovalRpc(sid, gen, pid, choice, cand);
                    okProf = cand;
                    break;
                } catch (Exception e) {
                    lastErr = e.getMessage() == null ? "未知错误" : e.getMessage();
                    if (!lastErr.toLowerCase(Locale.US).contains("not_found")) break;
                }
            }
            final boolean ok = okProf != null;
            final String err = lastErr;
            theme.ui().post(() -> {
                actions.toast(ok ? "已回复审批" : "审批回复失败：" + err);
                if (ok) refresh.run();
            });
        });
    }

    private List<String> profileCandidates() {
        List<String> out = new ArrayList<>();
        if (session.profile() != null && !session.profile().isEmpty()) out.add(session.profile());
        for (Map<String, Object> p : session.profiles()) {
            String n = str(p.get("name"), "");
            if (!n.isEmpty() && !out.contains(n)) out.add(n);
        }
        if (!out.contains("default")) out.add("default");
        return out;
    }


}
