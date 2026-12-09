/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import app.hermesmobile.core.HermesClient;
import app.hermesmobile.core.Json;

/** 审批、clarify、补拉与跨会话审批队列；不参与卡片容器与任务卡渲染。 */
final class ApprovalController {

    private final CardHost.ThemeHost theme;
    private final CardHost.ClientHost session;
    private final CardHost.ChatStateHost state;
    private final CardHost.UiActions actions;
    private final ApprovalCard.Host cardHost;
    private final LinearLayout approvalBox;
    private final ClarifyController clarify;
    private final CrossApprovalQueue cross;

    private final java.util.Set<String> shownApprovals = new java.util.HashSet<>();
    private String lastApprovalId;
    private java.util.List<String> shownPromptIds = new java.util.ArrayList<>();
    private boolean approvalPolling;
    private boolean stopped;
    private final Runnable approvalPoll = new Runnable() {
        @Override
        public void run() {
            if (stopped) return;
            if (approvalBox == null) { approvalPolling = false; return; }
            if (approvalBox.getChildCount() == 0) { approvalPolling = false; return; }
            pullPendingApprovals();
            theme.ui().postDelayed(this, 10000);
        }
    };

    ApprovalController(CardHost.ThemeHost theme, CardHost.ClientHost session,
                       CardHost.ChatStateHost state, CardHost.UiActions actions) {
        this.theme = theme;
        this.session = session;
        this.state = state;
        this.actions = actions;
        this.approvalBox = new LinearLayout(theme.context());
        this.approvalBox.setOrientation(LinearLayout.VERTICAL);
        this.cardHost = new ApprovalCard.Host() {
            public Activity activity() { return theme.activity(); }
            public int dp(int v) { return theme.dp(v); }
            public int colorSurface() { return theme.colorSurface(); }
            public int colorLine() { return theme.colorLine(); }
            public int colorText() { return theme.colorText(); }
            public int colorMuted() { return theme.colorMuted(); }
            public int colorRaised() { return theme.colorRaised(); }
            public int maxBodyHeightPx() {
                return (int) (theme.context().getResources().getDisplayMetrics().heightPixels * 0.28f);
            }
        };
        this.clarify = new ClarifyController(theme, session, state, actions, cardHost, approvalBox,
                this::pullPendingApprovals);
        this.cross = new CrossApprovalQueue(theme, session, actions, this::pullPendingApprovals);
    }

    LinearLayout approvalBox() { return approvalBox; }
    ClarifyController clarify() { return clarify; }
    CrossApprovalQueue cross() { return cross; }
    void stop() { stopped = true; theme.ui().removeCallbacks(approvalPoll); }
    void clearApprovals() {
        approvalBox.removeAllViews();
        shownApprovals.clear();
        shownPromptIds = new java.util.ArrayList<>();
        approvalPolling = false;
        clarify.clear();
    }
    boolean hasApprovals() { return approvalBox.getChildCount() > 0; }
    void removeApprovalCard(View card) { if (card != null) approvalBox.removeView(card); }

    private static String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> listOf(Object raw) {
        return raw instanceof List ? (List<Object>) raw : new ArrayList<>();
    }


    // ================= 任务卡 / 审批卡 / clarify 卡 / 跨会话审批 =================

    /** 审批提示音：同一条审批只响一次（事件通道和服务端请求通道可能都会来一遍）。 */
    void ringApproval(Object promptId) {
        String id = promptId == null ? "" : String.valueOf(promptId);
        if (!id.isEmpty() && id.equals(lastApprovalId)) return;
        lastApprovalId = id;
        actions.playDoneSound();
    }


    void addApprovalCard(final Object requestId, final Map<String, Object> params) {
        final String rid = str(params.get("request_id"), "");
        if (!rid.isEmpty() && !shownApprovals.add(rid)) return;   // 事件 + 补拉可能重复投递
        View card = ApprovalCard.build(cardHost, rid, params,
                (ignoredRid, choice, p) -> respondApproval(requestId, choice, p));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = theme.dp(8);
        approvalBox.addView(card, clp);
        if (approvalBox.getChildCount() > 3) approvalBox.removeViewAt(0);
        // 有卡挂着就每 10s 和服务端对一次：别处处理掉的卡会自己消失
        if (!approvalPolling) {
            approvalPolling = true;
            theme.ui().postDelayed(approvalPoll, 10000);
        }
    }


    /** 补拉未处理审批：WS 刚就绪 / 回前台 / 打开会话时调。用 resume 拿 prompts（带 execution_generation，
     *  事件通道回包必须要它），避免"后台漏了事件 → 卡片永不出现"。 */
    void pullPendingApprovals() {
        final String sid = session.currentSid();
        if (sid == null || !state.wsReady()) return;
        actions.bg(() -> {
            try {
                Map<String, Object> r = session.client().resume(sid, session.profile());
                final Object gen = r == null ? null : r.get("execution_generation");
                final List<Object> prompts = listOf(r == null ? null : r.get("prompts"));
                HermesClient.log("resume prompts = " + prompts.size());
                theme.ui().post(() -> {
                    java.util.List<String> ids = new java.util.ArrayList<>();
                    for (Object o : prompts) {
                        if (!(o instanceof Map)) continue;
                        Map<?, ?> pr = (Map<?, ?>) o;
                        String kind = str(pr.get("kind"), "approval");
                        if (!"approval".equals(kind) && !"clarify".equals(kind)) continue;
                        Object pid = pr.get("prompt_id");
                        if (pid != null) ids.add(kind + ":" + pid);
                    }
                    // 服务端状态没变化就不重画（轮询别打断用户的手指）
                    if (ids.equals(shownPromptIds)) return;
                    final java.util.List<String> prevIds = shownPromptIds;
                    shownPromptIds = ids;
                    // 以服务端为准：先清空再重建，别处处理掉的卡会自动消失
                    approvalBox.removeAllViews();
                    shownApprovals.clear();
                    clarify.clear();
                    for (Object o : prompts) {
                        if (!(o instanceof Map)) continue;
                        @SuppressWarnings("unchecked")
                        Map<String, Object> pr = (Map<String, Object>) o;
                        if (!"approval".equals(str(pr.get("kind"), "approval"))) continue;
                        Object pid = pr.get("prompt_id");
                        if (pid == null) continue;
                        Map<String, Object> p = new java.util.LinkedHashMap<>();
                        p.put("request_id", pid);
                        p.put("prompt_id", pid);
                        p.put("execution_generation", pr.containsKey("execution_generation") ? pr.get("execution_generation") : gen);
                        p.put("kind", "command");
                        p.put("command", pr.get("command"));
                        p.put("description", pr.get("description"));
                        p.put("choices", pr.get("choices"));
                        addApprovalCard(pid, p);
                        // 补拉时才第一次看到这条审批（事件通道漏了/断线期间来的）→ 响一声
                        String key = "approval:" + pid;
                        if (prevIds != null && !prevIds.isEmpty() && !prevIds.contains(key)) ringApproval(pid);
                    }
                    // 问题卡与审批同一个补拉入口：别的设备答过、或事件漏了，都能靠这里对齐
                    for (Object o : prompts) {
                        if (!(o instanceof Map)) continue;
                        @SuppressWarnings("unchecked")
                        Map<String, Object> pr = (Map<String, Object>) o;
                        if (!"clarify".equals(str(pr.get("kind"), ""))) continue;
                        clarify.add(pr);
                    }
                });
            } catch (Exception e) {
                HermesClient.log("补拉审批失败: " + e.getMessage());
            }
        });
    }


    /** 从 resume 的 prompts 里找指定 prompt 的 execution_generation。 */
    Object generationOfPrompt(String sid, String prof, String pid) {
        try {
            Map<String, Object> r = session.client().resume(sid, prof);
            for (Object o : listOf(r == null ? null : r.get("prompts"))) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> p = (Map<?, ?>) o;
                if (!pid.equals(String.valueOf(p.get("prompt_id")))) continue;
                return p.get("execution_generation");
            }
        } catch (Exception e) {
            HermesClient.log("取 prompt 世代失败: " + e.getMessage());
        }
        return null;
    }

    void respondApproval(final Object requestId, final String choice, final Map<String, Object> params) {
        final String sid = session.currentSid();
        final String prof = session.profile();
        actions.bg(() -> {
            try {
                Object promptId = params == null ? null : params.get("prompt_id");
                Object generation = params == null ? null : params.get("execution_generation");
                if (promptId != null && !String.valueOf(promptId).isEmpty() && sid != null) {
                    final String pid = String.valueOf(promptId);
                    // 世代必须是真的：恢复出来的卡片常常没有，先 resume 补一次
                    if (generation == null) {
                        generation = generationOfPrompt(sid, prof, pid);
                        if (generation == null) throw new Exception("审批已失效（拿不到执行世代）");
                    }
                    try {
                        session.client().respondApprovalRpc(sid, generation, pid, choice, prof);
                    } catch (HermesClient.RpcException first) {
                        String reason = first.getMessage() == null ? "" : first.getMessage();
                        if (!"stale_generation".equals(reason) && !"not_found".equals(reason)) throw first;
                        // 世代变了 / 会话不在本 authority：用 resume 拿当前行重试一次
                        HermesClient.log("approval.respond " + reason + "，resume 后重试");
                        Map<String, Object> r = session.client().resume(sid, prof);
                        Object gen = r == null ? null : r.get("execution_generation");
                        boolean retried = false;
                        for (Object o : listOf(r == null ? null : r.get("prompts"))) {
                            if (!(o instanceof Map)) continue;
                            Map<?, ?> p = (Map<?, ?>) o;
                            if (!pid.equals(String.valueOf(p.get("prompt_id")))) continue;
                            Object g = p.containsKey("execution_generation") ? p.get("execution_generation") : gen;
                            session.client().respondApprovalRpc(sid, g, pid, choice, prof);
                            retried = true;
                            break;
                        }
                        if (!retried) throw new Exception("already_resolved");
                    }
                } else {
                    session.client().respondApproval(requestId, choice, null);
                }
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "" : e.getMessage();
                HermesClient.log("approval.respond 失败: " + msg);
                final boolean alreadyDone = msg.toLowerCase(Locale.US).contains("not_found")
                        || msg.toLowerCase(Locale.US).contains("already_resolved")
                        || msg.toLowerCase(Locale.US).contains("stale_generation");
                theme.ui().post(() -> {
                    if (alreadyDone) {
                        // 另一端（电脑/别的客户端）先答过了，或这条审批已过期：不是故障，别吓人
                        actions.setStatus(state.wsReady() ? "已连接" : state.lastStatus());
                        actions.toast("这条审批已失效或已在别处处理");
                        pullPendingApprovals();
                    } else {
                        actions.setStatus("回审批失败：" + msg);
                        actions.toastLong("回审批失败：" + msg);
                    }
                });
            }
        });
    }



}
