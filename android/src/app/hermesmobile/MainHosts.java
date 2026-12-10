/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Map;

import app.hermesmobile.core.HermesClient;

/**
 * 各组件 Host 接口的实现。
 *
 * 原来这 5 个匿名内部类（共 60+ 个方法）直接写在 MainActivity.onCreate/buildUi 里，
 * 占了大量行数，也让「谁是干什么的」很难看清。集中到这里之后：
 *  - MainActivity 只剩「new MainHosts(this) 然后传给各组件」
 *  - 想知道某个组件能问宿主什么，看这里就够
 *
 * 仍然与 MainActivity 同包、直接读写它的字段——这是有意的：
 * 这层本质是「视图适配器」，用 Host 接口换掉紧耦合会引入 60 个方法的转发，收益不大。
 */
final class MainHosts {

    private final MainActivity m;

    MainHosts(MainActivity activity) {
        this.m = activity;
    }

    // ================= CardHost（卡片宿主：审批/提问/任务/队列/思考） =================

    CardHost.Host cardHost() {
        return new CardHost.Host() {
            public Activity activity() { return m; }

            public Context context() { return m; }

            public HermesClient client() { return m.client; }

            public Handler ui() { return m.ui; }

            public int dp(int v) { return m.dp(v); }

            public int colorText() { return m.FG; }

            public int colorMuted() { return m.MUTED; }

            public int colorAccent() { return m.ACCENT; }

            public int colorRaised() { return m.RAISED; }

            public int colorSurface() { return m.SURFACE; }

            public int colorLine() { return m.LINE; }

            public String profile() { return m.profile; }

            public String currentSid() { return m.session.sid; }

            public List<Map<String, Object>> profiles() { return m.profiles; }

            public LinearLayout chatBox() { return m.chatBox; }

            public FrameLayout chatLayer() { return m.chatLayer; }

            public View composer() { return m.composer; }

            public EditText input() { return m.input; }

            public ViewGroup statsRow() { return m.statsRow; }

            public TextView streamingBubble() { return m.turns.bubble(); }

            public boolean todoSuppressed() { return m.todoSuppressed; }

            public boolean turnRunning() { return m.session.running; }

            public boolean wsReady() { return m.ws.isReady(); }

            public String lastStatus() { return m.lastStatus; }

            public boolean followBottom() { return m.followBottom; }

            public void bg(Runnable task) { m.bg(task); }

            public void setStatus(String text) { m.setStatus(text); }

            public void addSystemMessage(String text, boolean error) { m.addSystemMessage(text, error); }

            public void applyChatBottomPadding() { m.applyChatBottomPadding(); }

            public void scrollBottom() { m.scrollBottom(); }

            public void send() { m.send(); }

            public void stopTurn() { m.stopTurn(); }

            public void playDoneSound() { m.playDoneSound(); }

            public void toast(String text) { TdToast.show(m, text); }

            public void toastLong(String text) { TdToast.longShow(m, text); }
        };
    }

    // ================= TurnController（回合流式文本） =================

    TurnController.Host turnHost() {
        return new TurnController.Host() {
            public SessionState session() { return m.session; }

            public CardHost cards() { return m.cards; }

            public void clearTodoSuppression() { m.todoSuppressed = false; }

            public TextView addAssistantMessage(String text) { return m.addAssistantMessage(text); }

            public void applyAssistant(TextView view, String text) { m.applyAssistant(view, text); }

            public void scrollIfFollowing() { m.scrollIfFollowing(); }

            public boolean showReasoning() { return m.showReasoning; }

            public void paintSendButton() { m.paintSendButton(); }

            public void playDoneSound() { m.playDoneSound(); }

            public void loadSessions() { m.loadSessions(); }

            public void refreshStats() { m.refreshStats(); }

            public void markReadCurrent() { m.markReadCurrent(); }

            public void startStatsTicker() {
                m.ui.removeCallbacks(m.statsTicker);
                m.ui.postDelayed(m.statsTicker, 3000);
            }

            public void stopStatsTicker() { m.ui.removeCallbacks(m.statsTicker); }
        };
    }

    // ================= MessageRenderer（消息渲染） =================

    MessageRenderer.Host messageHost() {
        return new MessageRenderer.Host() {
            public LinearLayout chatBox() { return m.chatBox; }

            public CardHost cards() { return m.cards; }

            public int dp(int v) { return m.dp(v); }

            public float fontScale() { return m.msgFontScale; }

            public boolean markdown() { return m.markdownOn; }

            public int muted() { return m.MUTED; }

            public int userBg() { return m.USER_BG; }

            public int codeBg() { return m.CODE_BG; }

            public void longPress(String text) { m.messageMenu(text); }

            public void copyText(String text) { m.copyText(text); }

            public void hideEmpty() {
                if (m.emptyState != null) m.emptyState.setVisibility(View.GONE);
            }

            public void scrollBottom() { m.scrollBottom(); }

            public void toast(String text) { TdToast.show(m, text); }
        };
    }

    // ================= WsEventRouter（WS 事件分流） =================

    WsEventRouter.Host eventHost() {
        return new WsEventRouter.Host() {
            public String currentSid() { return m.session.sid; }

            public void beginRound(Object generation) { m.turns.begin(generation); }

            public void appendDelta(String delta) { m.turns.delta(delta); }

            public void appendThinking(String chunk) { m.turns.thinking(chunk); }

            public void finishRound(String full) { m.turns.finish(full); }

            public boolean showReasoning() { return m.showReasoning; }

            public void setTurnRunning(boolean running) { m.session.running = running; }

            public void paintSendButton() { m.paintSendButton(); }

            public void loadSessions() { m.loadSessions(); }

            public void refreshStats() { m.refreshStats(); }

            public void applyStats(Map<String, Object> stats) { m.applyStats(stats); }

            public void markReadCurrent() { m.markReadCurrent(); }

            public void setStatus(String text) { m.setStatus(text); }

            public void scheduleSidebarRefresh() { m.scheduleSidebarRefresh(); }
        };
    }

    // ================= ChatArea（聊天区骨架） =================

    ChatArea.Host chatAreaHost() {
        return new ChatArea.Host() {
            public boolean isFollowing() { return m.followBottom; }

            public void setFollowing(boolean f) { m.followBottom = f; }

            public void applyBottomPadding() { m.applyChatBottomPadding(); }

            /**
             * 底部停靠区高度回报。
             *
             * 这是「历史消息被审批卡/任务卡/输入框挡住」的修复点：
             * 原来 ChatArea 只在自己内部记高度，MainActivity.lastBottomH 一直是 0，
             * applyChatBottomPadding() 就永远用固定的 110dp 兜底值，卡片一多就压住内容。
             */
            public void onBottomHeight(int heightPx) { m.lastBottomH = heightPx; }

            public void scrollToBottomInstant() { m.scrollToBottomNoFocus(); }
        };
    }

    // ================= DrawerInsets（侧栏跟随键盘） =================

    DrawerInsets.Host drawerInsetsHost() {
        return new DrawerInsets.Host() {
            public void onKeyboardShown() {
                // 键盘把列表可用高度压矮了：滚到底，别让人以为「会话」分区消失
                if (m.drawerPanel != null && m.drawerPanel.isOpen()) m.drawerPanel.scrollToBottom();
            }
        };
    }

    // ================= ShareIntake（分享到 Hermes） =================

    ShareIntake.Host shareHost() {
        return new ShareIntake.Host() {
            public void ui(Runnable task) { m.ui.post(task); }

            public EditText input() { return m.input; }

            public void paintSendButton() { m.paintSendButton(); }

            public void toast(String text) { TdToast.show(m, text); }
        };
    }

    // ================= TurnSyncController（回合状态同步） =================

    TurnSyncController.Host turnSyncHost() {
        return new TurnSyncController.Host() {
            public void bg(Runnable task) { m.bg(task); }

            public void ui(Runnable task) { m.ui.post(task); }

            public void uiDelayed(Runnable task, long ms) { m.ui.postDelayed(task, ms); }

            public HermesClient client() { return m.client; }

            public String currentSid() { return m.session.sid; }

            public String profile() { return m.profile; }

            public void applyTurnState(boolean running, Long gen) {
                m.session.running = running;
                if (gen != null) m.session.generation = gen;
            }

            public void paintSendButton() { m.paintSendButton(); }

            public boolean isFinishing() { return m.isFinishing(); }
        };
    }

    // ================= VoiceInput（语音输入） =================

    VoiceInput.Host voiceHost() {
        return new VoiceInput.Host() {
            public android.app.Activity activity() { return m; }

            public EditText input() { return m.input; }

            public void bg(Runnable task) { m.bg(task); }

            public void ui(Runnable task) { m.ui.post(task); }

            public void toast(String text) { TdToast.show(m, text); }

            public void toastLong(String text) { TdToast.longShow(m, text); }

            public void setRecording(boolean recording) { m.setRecordingUi(recording); }

            public HermesClient client() { return m.client; }

            public float fontScale() { return m.msgFontScale; }
        };
    }

    // ================= PushManager（推送通知） =================

    PushManager pushManager() {
        if (m.push == null) {
            m.push = new PushManager(new PushManager.Host() {
                public Context context() { return m; }

                public HermesClient client() { return m.client; }

                public void bg(Runnable task) { m.bg(task); }

                public void ui(Runnable task) { m.ui.post(task); }

                public boolean isForeground() { return m.isVisible(); }
            });
        }
        return m.push;
    }
}
