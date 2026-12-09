/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import app.hermesmobile.core.HermesClient;

/**
 * 底部卡片宿主：任务卡、审批/提问卡、思考卡、发送队列与附件条。
 *
 * 2.6 起通过 Host 接口依赖宿主，不再直接持有 MainActivity 或导入其静态工具。
 */
final class CardHost {

    /** CardHost 需要的最小宿主能力；MainActivity 用匿名实现接入。 */
    interface ThemeHost {
        Activity activity();
        Context context();
        Handler ui();
        int dp(int v);
        int colorText();
        int colorMuted();
        int colorAccent();
        int colorRaised();
        int colorSurface();
        int colorLine();
    }

    interface ClientHost {
        HermesClient client();
        String profile();
        String currentSid();
        List<Map<String, Object>> profiles();
    }

    interface ChatStateHost {
        boolean todoSuppressed();
        boolean turnRunning();
        boolean wsReady();
        String lastStatus();
        boolean followBottom();
    }

    interface PanelHost {
        LinearLayout chatBox();
        FrameLayout chatLayer();
        View composer();
        EditText input();
        ViewGroup statsRow();
        TextView streamingBubble();
    }

    interface UiActions {
        void bg(Runnable task);
        void setStatus(String text);
        void addSystemMessage(String text, boolean error);
        void applyChatBottomPadding();
        void scrollBottom();
        void send();
        void stopTurn();
        void playDoneSound();
        void toast(String text);
        void toastLong(String text);
    }

    /** 仅用于 MainActivity 一次性接线；CardHost 内部只持有上面 5 个窄接口。 */
    interface Host extends ThemeHost, ClientHost, ChatStateHost, PanelHost, UiActions {
    }

    private final ThemeHost theme;
    private final ClientHost session;
    private final ChatStateHost state;
    private final PanelHost panel;
    private final UiActions actions;
    private boolean stopped;

    private final AttachmentPicker attachments;
    private final ApprovalController approvals;
    private final ThinkingController thinking;
    private final OutboxController outbox;

    private ScrollView cardsScroll;
    private LinearLayout cardsBox;
    private LinearLayout todoBox;
    private TodoCard todoCard;

    CardHost(Host host) {
        this(host, host, host, host, host);
    }

    CardHost(ThemeHost theme, ClientHost session, ChatStateHost state,
             PanelHost panel, UiActions actions) {
        this.theme = theme;
        this.session = session;
        this.state = state;
        this.panel = panel;
        this.actions = actions;
        this.attachments = new AttachmentPicker(theme, session, panel, actions);
        this.approvals = new ApprovalController(theme, session, state, actions);
        this.thinking = new ThinkingController(theme, panel);
        this.outbox = new OutboxController(theme, session, state, panel, actions);
    }

    /** Activity 销毁时显式停止自循环；重复调用安全。 */
    void stop() {
        if (stopped) return;
        stopped = true;
        approvals.stop();
        thinking.stop();
    }

    /** 构建底部停靠卡片区；返回的 ScrollView 由宿主放进输入栏上方。 */
    View build() {
        cardsScroll = new ScrollView(theme.context());
        cardsScroll.setVerticalScrollBarEnabled(false);
        cardsScroll.setClipToPadding(false);
        cardsScroll.setFillViewport(false);
        cardsBox = new LinearLayout(theme.context());
        cardsBox.setOrientation(LinearLayout.VERTICAL);
        cardsScroll.addView(cardsBox, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 任务卡（进度）——放最上面，跟着审批卡一起贴在输入框上方
        todoBox = new LinearLayout(theme.context());
        todoBox.setOrientation(LinearLayout.VERTICAL);
        todoBox.setVisibility(View.GONE);
        cardsBox.addView(todoBox);

        todoCard = new TodoCard(new TodoCard.Host() {
            public Activity activity() { return theme.activity(); }
            public LinearLayout container() { return todoBox; }
            public int dp(int v) { return theme.dp(v); }
            public int colorText() { return theme.colorText(); }
            public int colorMuted() { return theme.colorMuted(); }
            public int colorAccent() { return theme.colorAccent(); }
            public int colorSurface() { return theme.colorSurface(); }
            public int colorLine() { return theme.colorLine(); }
            public void onCardLayoutChanged() {
                actions.applyChatBottomPadding();
                if (state.followBottom()) actions.scrollBottom();
            }
        });

        // 实时思考卡：停靠在输入栏上方，不进聊天流（回合结束才收进消息里）
        cardsBox.addView(thinking.buildBox());

        // 发送队列（回合进行中排队的消息）
        cardsBox.addView(outbox.buildBox());

        cardsBox.addView(approvals.approvalBox());

        cardsBox.addView(attachments.buildChipRow());
        return cardsScroll;
    }

    /** 卡片区限高：可视高度减去输入栏/统计行，超出就自己滚，输入栏永不被键盘压住。 */
    void resetTodo() {
        if (todoCard != null) todoCard.reset();
    }

    int todoRevision() {
        return todoCard == null ? 0 : todoCard.revision();
    }

    void clampCardsHeight() {
        if (cardsScroll == null || cardsBox == null || panel.chatLayer() == null) return;
        int composerH = panel.composer() == null ? theme.dp(56) : panel.composer().getHeight();
        int statsH = panel.statsRow() == null ? theme.dp(24) : panel.statsRow().getHeight();
        int avail = panel.chatLayer().getHeight() - composerH - statsH - theme.dp(12);
        if (avail < theme.dp(80)) avail = theme.dp(80);
        int content = cardsBox.getHeight();
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) cardsScroll.getLayoutParams();
        int want = content > avail ? avail : ViewGroup.LayoutParams.WRAP_CONTENT;
        if (lp.height != want) {
            lp.height = want;
            cardsScroll.setLayoutParams(lp);
        }
    }

    AttachmentPicker attachments() {
        return attachments;
    }

    ApprovalController approvals() {
        return approvals;
    }

    ThinkingController thinking() {
        return thinking;
    }

    OutboxController outbox() {
        return outbox;
    }

    /** Activity 的 onActivityResult 委托给附件模块。 */
    void onActivityResult(int req, int res, Intent data) {
        attachments.onActivityResult(req, res, data);
    }

    /**
     * 渲染/刷新任务卡。todo.updated 事件与 resume 的 todo_state 都走这里；
     * revision 单调递增，旧帧不覆盖新状态（重连补帧时有用）。
     */
    /** 任务卡渲染委托给 TodoCard（1.13 起）。 */
    void renderTodos(List<Map<String, Object>> todos, int revision) {
        if (state.todoSuppressed() && todos != null && !todos.isEmpty()) return;   // 打断后的旧任务不再回显
        todoCard.render(todos, revision);
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> mapsOf(Object raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (raw instanceof List) {
            for (Object o : (List<Object>) raw) {
                if (o instanceof Map) out.add((Map<String, Object>) o);
            }
        }
        return out;
    }

    static int intOf(Object raw, int fallback) {
        return raw instanceof Number ? ((Number) raw).intValue() : fallback;
    }


}
