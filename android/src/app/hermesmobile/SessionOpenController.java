/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import app.hermesmobile.core.HermesClient;

import static app.hermesmobile.MainActivity.str;

/** 打开会话：状态复位、历史/resume 装载、任务卡/审批卡恢复、已读水位。 */
final class SessionOpenController {

    private final MainActivity host;

    SessionOpenController(MainActivity host) {
        this.host = host;
    }

    void open(final Map<String, Object> row) {
        String sid = str(row.get("session_id"), str(row.get("id"), ""));
        host.openedPlaceholder = false;
        if (sid.isEmpty()) return;
        boolean sameSession = sid.equals(host.session.sid);
        host.session.sid = sid;
        host.session.row = row;
        if (!sameSession) {
            host.session.msgLimit = 60;
            host.session.wantTop = false;
        }
        String title = str(row.get("title"), "");
        host.profileView.setText(title.isEmpty() ? "Hermes" : title);
        // 记住这次打开的会话：下次启动直接回到它（按 host.profile 各存一份，切 bot 不互相覆盖）
        host.getSharedPreferences(LoginActivity.PREFS, android.content.Context.MODE_PRIVATE).edit()
                .putString("last_profile", host.profile)
                .putString("last_sid", sid)
                .putString("last_sid_" + host.profile, sid)
                .apply();
        host.autoOpened = true;   // 已经明确打开了某个会话，启动恢复不再插手
        host.paintProfileChip();
        // 界面重建 + 这份历史已在内存里：直接同步重绘，不经过后台线程。
        // 原来的路径是「主线程清空视图 → 后台线程取数据 → 主线程再填充」，
        // 中间那段空窗就是用户看到的「聊天区空白好几秒」。
        SessionLoader.Loaded cachedNow = host.app.lastLoaded;
        if (host.isUiRebuild() && cachedNow != null && sid.equals(host.app.lastLoadedSid)) {
            long t0 = android.os.SystemClock.uptimeMillis();
            final int before = host.chatBox.getChildCount();
            host.chatBox.removeAllViews();
            host.setStatus("已连接");
            renderLoaded(cachedNow, sid);
            android.util.Log.i("HermesTheme", "同步重绘: 清空后空窗=" + (android.os.SystemClock.uptimeMillis()-t0)
                    + "ms, 之前=" + before + " 之后=" + host.chatBox.getChildCount());
            return;
        }

        host.chatBox.removeAllViews();
        host.cards.approvals().clearApprovals();
        host.turns.reset();
        host.cards.thinking().clearLive();
        host.cards.outbox().load();
        // 同一会话重新打开（后台回来/主题重建）先保留原来的运行态，等 resume 结果再校正；
        // 切到别的会话才清掉，避免把上一个会话的「停止」按钮带过来
        if (!sameSession) {
            host.session.running = false;
            host.session.generation = null;
        }
        host.paintSendButton();
        host.cards.outbox().render();
        host.emptyState.setVisibility(View.GONE);
        host.setStatus("加载历史…");
        host.bg(() -> {
            try {
                // 界面重建（切主题/字号）：历史已在内存里，直接用，不再请求网关。
                // 这样重建是瞬时的，用户看不到聊天区空掉再填。
                SessionLoader.Loaded cached = host.app.lastLoaded;
                final SessionLoader.Loaded data;
                android.util.Log.i("HermesTheme", "open: uiRebuild=" + host.isUiRebuild()
                        + " cached=" + (cached != null)
                        + " lastSid=" + host.app.lastLoadedSid
                        + " sid=" + sid);
                if (host.isUiRebuild() && cached != null && sid.equals(host.app.lastLoadedSid)) {
                    data = cached;
                } else {
                    data = host.sessionLoader.load(sid, host.profile, host.session.msgLimit);
                    host.app.lastLoaded = data;
                    host.app.lastLoadedSid = sid;
                }
                final List<Map<String, Object>> msgs = data.msgs;
                final boolean resumeOk = data.resumeOk();
                final Object todoState = data.todoState;
                final boolean runningNow = data.runningNow;
                final Long genNow = data.generation;
                final List<Map<String, Object>> pending = data.pending;
                if (!resumeOk) host.ui.postDelayed(() -> { if (!host.isFinishing()) host.syncTurnState(); }, 2000);
                host.ui.post(() -> renderLoaded(data, sid));
            } catch (Exception e) {
                host.ui.post(() -> host.setStatus("历史加载失败：" + e.getMessage()));
            }
        });

        // 打开即已读：服务端写 last_read_at（跨设备一致），本地顺手把红点消掉
        final String prof0 = host.profile;
        host.bg(() -> {
            try {
                host.client.markRead(sid, false, prof0);
                host.ui.post(() -> {
                    row.put("last_read_at", System.currentTimeMillis() / 1000.0);
                    host.renderDrawer();
                });
            } catch (Exception e) {
                HermesClient.log("标记已读失败: " + e.getMessage());
            }
        });
    }



    /** 手动刷新：重载当前会话，并把视图拉到最后一条。 */
    void refreshCurrent() {
        if (host.session.sid == null) {
            TdToast.show(host, "还没有打开的会话");
            return;
        }
        if (!findRow(host.session.sid) && host.session.row == null) {
            host.loadSessions();
            TdToast.show(host, "会话列表已刷新");
            return;
        }
        TdToast.show(host, "正在刷新会话…");
        host.followBottom = true;      // 手动刷新按「看最新」处理
        reloadCurrent();
    }

    /** 重连后重载当前会话，补齐断线期间的消息。 */
    void reloadCurrent() {
        if (host.session.sid == null) return;
        for (java.util.Map<String, Object> row : host.sessions) {
            if (host.session.sid.equals(sidOf(row))) {
                host.openSession(row);
                return;
            }
        }
        // 不在侧栏列表里（Bot Chat 这类 hidden 会话归 agent 行，列表里没有）：用当前会话自己的行重载
        if (host.session.row != null && host.session.sid.equals(sidOf(host.session.row))) {
            host.openSession(host.session.row);
        }
    }

    /** 会话行 id 统一取值顺序（与 SidebarRenderer / SessionActions 一致）。 */
    private static String sidOf(java.util.Map<String, Object> row) {
        String v = str(row.get("session_id"), str(row.get("id"), ""));
        return v;
    }

    private boolean findRow(String sid) {
        for (java.util.Map<String, Object> row : host.sessions) {
            if (sid.equals(sidOf(row))) return true;
        }
        return false;
    }

    /**
     * 把一份已加载的历史铺到聊天区。
     *
     * 缓存复用（切主题重建）与真实加载共用这一段，保证两条路径渲染完全一致。
     */
    private void renderLoaded(final SessionLoader.Loaded data, final String sid) {
        final List<Map<String, Object>> msgs = data.msgs;
        final boolean resumeOk = data.resumeOk();
        final Object todoState = data.todoState;
        final boolean runningNow = data.runningNow;
        final Long genNow = data.generation;
        final List<Map<String, Object>> pending = data.pending;
                android.util.Log.i("HermesTheme", "render: msgs=" + msgs.size()
                        + " chatBoxChildren=" + host.chatBox.getChildCount()
                        + " chatBoxH=" + host.chatBox.getHeight()
                        + " chatScrollH=" + host.chatScroll.getHeight());
                for (Map<String, Object> mm : msgs) {
                    String role = str(mm.get("role"), "");
                    String text = host.textOf(mm.get("content"));
                    String reasoning = host.reasoningOf(mm);
                    if ("user".equals(role)) {
                        List<String> inline = host.cards.attachments().images().imageUrlsOf(mm.get("content"));
                        // 正文已经剥掉了 data URI 与 [用户附图: 路径]，
                        // 这里单独把降级留下的本机路径收出来当图显示
                        List<String> degraded = host.attachPathsOf(mm.get("content"));
                        boolean hasText = text != null && !text.trim().isEmpty();
                        // 本机副本按「会话 + 正文」找回；正文为空时用空串查（纯图消息）
                        List<String> local = host.cards.attachments().sentImages()
                                .localImagesFor(sid, hasText ? text : "");
                        if (!degraded.isEmpty() && degraded.size() != local.size()) {
                            List<String> merged = new ArrayList<>(local);
                            for (String p : degraded) if (!merged.contains(p)) merged.add(p);
                            local = merged;
                        }
                        // 文字、内联图、本机副本三者都没有才是真的空消息
                        if (!hasText && inline.isEmpty() && local.isEmpty()) continue;
                        host.addUserMessage(hasText ? text : "", null, inline, local);
                        continue;
                    }
                    if (!"assistant".equals(role)) continue;
                    // 历史里的思考过程：默认收起，点标题展开（和实时卡同款）
                    if (host.showReasoning && !reasoning.isEmpty()) {
                        host.cards.thinking().renderHistory(reasoning);
                    }
                    if (text == null || text.trim().isEmpty()) continue;
                    host.addAssistantMessage(text);
                }
                if (host.chatBox.getChildCount() > 0) host.emptyState.setVisibility(View.GONE);
                // 还有更早的：顶部给一个入口，按页加大拉取条数后重绘
                if (msgs.size() >= host.session.msgLimit) {
                    TextView more = new TextView(host);
                    more.setText("加载更早的消息");
                    more.setTextColor(host.ACCENT);
                    more.setTextSize(TdUi.FONT_XS);
                    more.setGravity(Gravity.CENTER);
                    more.setPadding(0, host.dp(8), 0, host.dp(16));
                    more.setOnClickListener(v -> {
                        host.session.msgLimit += 80;
                        host.session.wantTop = true;
                        if (host.session.row != null) host.openSession(host.session.row);
                    });
                    host.chatBox.addView(more, 0);
                }
                // 任务卡跟随会话：先清空再用 resume 带回来的 todo_state 重建
                host.todoSuppressed = false;
                host.cards.resetTodo();
                if (todoState instanceof Map) {
                    Map<?, ?> ts = (Map<?, ?>) todoState;
                    host.cards.renderTodos(CardHost.mapsOf(ts.get("todos")), CardHost.intOf(ts.get("revision"), 0));
                }
                host.setStatus("已连接");
                // 统计条：轮数按历史里的用户消息数，其余走 session.stats
                host.userTurns = 0;
                for (Map<String, Object> mm : msgs) {
                    if ("user".equals(str(mm.get("role"), ""))) host.userTurns++;
                }
                host.lastStats = null;
                host.applyStats(null);
                host.refreshStats();
                host.loadModelInfo();
                // 切走再回来：resume 成功才覆盖运行态；失败时保留旧状态，避免把「停止」误画成「发送」
                if (resumeOk) {
                    host.session.running = runningNow;
                    host.session.generation = genNow;
                }
                host.paintSendButton();
                android.util.Log.i("HermesTheme", "render done: children=" + host.chatBox.getChildCount());
                if (host.session.wantTop) {
                    host.session.wantTop = false;
                    host.chatScroll.post(() -> host.chatScroll.scrollTo(0, 0));
                } else {
                    host.scrollBottom();
                }
                host.renderDrawer();
                for (Object o : pending) {
                    if (o instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> ap = (Map<String, Object>) o;
                        host.cards.approvals().addApprovalCard(ap.get("request_id"), ap);
                    }
                }
    }
}
