/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.widget.TextView;

import app.hermesmobile.core.DeltaMerger;

/** 一个回合的流式正文与收尾：正文合并、思考追加、结束副作用。 */
final class TurnController {

    interface Host {
        SessionState session();
        CardHost cards();
        void clearTodoSuppression();
        TextView addAssistantMessage(String text);
        void applyAssistant(TextView view, String text);
        void scrollIfFollowing();
        boolean showReasoning();
        void paintSendButton();
        void playDoneSound();
        void loadSessions();
        void refreshStats();
        void markReadCurrent();
        void startStatsTicker();
        void stopStatsTicker();
    }

    private final Host host;
    private final DeltaMerger merger = new DeltaMerger();
    private TextView bubble;
    private final StringBuilder text = new StringBuilder();
    private long lastRender;

    TurnController(Host host) {
        this.host = host;
    }

    TextView bubble() { return bubble; }

    void reset() {
        bubble = null;
        text.setLength(0);
        merger.reset();
    }

    void begin(Object generation) {
        host.clearTodoSuppression();
        reset();
        host.cards().thinking().clearLive();
        host.session().generation = MainActivity.longOf(generation);
        host.session().running = true;
        host.paintSendButton();
        host.startStatsTicker();
    }

    void delta(String delta) {
        if (delta == null || delta.isEmpty()) return;
        if (bubble == null) {
            text.setLength(0);
            merger.reset();
            bubble = host.addAssistantMessage("");
        }
        String merged = merger.apply(delta);
        text.setLength(0);
        text.append(merged);
        long now = System.currentTimeMillis();
        if (now - lastRender >= 80) {
            lastRender = now;
            host.applyAssistant(bubble, text.toString());
            host.scrollIfFollowing();
        }
    }

    void thinking(String chunk) {
        if (!host.showReasoning() || chunk == null || chunk.isEmpty()) return;
        host.cards().thinking().append(chunk);
    }

    void finish(String full) {
        if (full != null && !full.isEmpty() && bubble != null) {
            String cur = text.toString();
            if (!cur.isEmpty() && full.startsWith(cur) && full.length() >= cur.length()) {
                text.setLength(0);
                text.append(full);
            }
        }
        if (bubble != null) host.applyAssistant(bubble, text.toString());
        bubble = null;
        host.cards().thinking().finish();
        host.playDoneSound();
        host.loadSessions();
        host.session().running = false;
        host.paintSendButton();
        host.stopStatsTicker();
        host.cards().outbox().flush();
        host.refreshStats();
        host.markReadCurrent();
    }
}
