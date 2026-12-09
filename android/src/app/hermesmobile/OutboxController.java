/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** 发送队列：排队、编辑、删除、上移、落盘与回合结束续发。 */
final class OutboxController {

    private final CardHost.ThemeHost theme;
    private final CardHost.ClientHost session;
    private final CardHost.ChatStateHost state;
    private final CardHost.PanelHost panel;
    private final CardHost.UiActions actions;
    private final List<String> messages = new ArrayList<>();
    /** 队列卡是否折叠（只显示卡头）。折叠状态不落盘，属于纯浏览态。 */
    private boolean collapsed;
    private LinearLayout outboxBox;

    OutboxController(CardHost.ThemeHost theme, CardHost.ClientHost session,
                     CardHost.ChatStateHost state, CardHost.PanelHost panel,
                     CardHost.UiActions actions) {
        this.theme = theme;
        this.session = session;
        this.state = state;
        this.panel = panel;
        this.actions = actions;
    }

    LinearLayout buildBox() {
        outboxBox = new LinearLayout(theme.context());
        outboxBox.setOrientation(LinearLayout.VERTICAL);
        outboxBox.setVisibility(View.GONE);
        outboxBox.setPadding(0, 0, 0, theme.dp(8));
        return outboxBox;
    }

    List<String> messages() { return messages; }
    int size() { return messages.size(); }
    boolean isEmpty() { return messages.isEmpty(); }
    void clear() { messages.clear(); }
    void add(String text) { messages.add(text); }
    /** 把等待发送的消息画成一张卡（贴在输入栏上方），每条可编辑、可单删。 */
    void renderOutbox() {
        if (outboxBox == null) return;
        outboxBox.removeAllViews();
        if (messages.isEmpty()) {
            outboxBox.setVisibility(View.GONE);
            saveOutbox();
            return;
        }
        outboxBox.setVisibility(View.VISIBLE);

        LinearLayout card = new LinearLayout(theme.context());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(theme.dp(TdUi.SP_M), theme.dp(TdUi.SP_S), theme.dp(TdUi.SP_M), theme.dp(TdUi.SP_XS));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.colorSurface());
        bg.setCornerRadius(theme.dp(TdUi.RADIUS_MD));
        bg.setStroke(theme.dp(1), theme.colorLine());
        card.setBackground(bg);

        // 卡头：时钟图标 + 文案（TDesign Card 标题行，不再用 emoji）
        LinearLayout headRow = new LinearLayout(theme.context());
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        View clock = TdIcon.view(theme.context(), TdIcon.CLOCK, 14, theme.colorMuted());
        LinearLayout.LayoutParams clkLp = new LinearLayout.LayoutParams(theme.dp(14), theme.dp(14));
        clkLp.rightMargin = theme.dp(TdUi.SP_XS);
        headRow.addView(clock, clkLp);
        TextView head = new TextView(theme.context());
        head.setText("排队中 · " + messages.size() + " 条");
        head.setTextColor(theme.colorText());
        head.setTextSize(TdUi.FONT_S);
        headRow.addView(head);
        TextView tail = new TextView(theme.context());
        tail.setText("本轮结束后自动发送");
        tail.setTextColor(theme.colorMuted());
        tail.setTextSize(TdUi.FONT_XS);
        LinearLayout.LayoutParams tailLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tailLp.leftMargin = theme.dp(TdUi.SP_S);
        headRow.addView(tail, tailLp);

        // 收起/展开：队列多的时候很占地方，默认展开，点一下折叠成一行
        View toggle = TdIcon.view(theme.context(),
                collapsed ? TdIcon.CHEVRON_RIGHT : TdIcon.CHEVRON_DOWN, 16, theme.colorMuted());
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(theme.dp(16), theme.dp(16));
        toggleLp.leftMargin = theme.dp(TdUi.SP_S);
        headRow.addView(toggle, toggleLp);
        headRow.setOnClickListener(v -> {
            collapsed = !collapsed;
            renderOutbox();
        });
        card.addView(headRow);

        // 收起时只留卡头，正文与按钮都不画
        if (collapsed) {
            LinearLayout.LayoutParams clp0 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp0.topMargin = theme.dp(TdUi.SP_XS);
            outboxBox.addView(card, clp0);
            return;
        }

        for (int i = 0; i < messages.size(); i++) {
            final int idx = i;
            // 行分隔线（缩进 12dp），第一条不加
            if (i > 0) {
                View line = new View(theme.context());
                line.setBackgroundColor(theme.colorLine());
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(1));
                llp.leftMargin = theme.dp(TdUi.SP_M);
                llp.topMargin = theme.dp(TdUi.SP_XS);
                card.addView(line, llp);
            }

            // 单行紧凑布局：正文占左侧剩余宽度，右侧是操作按钮。
            // 之前两行布局在 6 条消息时会占满整屏，正文也仍被截断。
            LinearLayout item = new LinearLayout(theme.context());
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setMinimumHeight(theme.dp(44));

            final String editing = messages.get(i);

            TextView t = new TextView(theme.context());
            t.setText((i + 1) + ". " + messages.get(i));
            t.setTextColor(theme.colorText());
            t.setTextSize(TdUi.FONT_S);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setOnClickListener(v -> editItem(editing));   // 点正文编辑
            item.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout row = new LinearLayout(theme.context());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            if (state.turnRunning()) {
                row.addView(smallAction("插话", () -> interjectItem(idx)));
            }
            if (i == 0) {
                // 队首：回合中「打断」（直接打断并发送），空闲时「发送」
                row.addView(smallAction(state.turnRunning() ? "打断" : "发送",
                        () -> sendQueueItemNow(0)));
            } else {
                row.addView(iconAction(TdIcon.CHEVRON_UP, TdUi.BRAND_HOVER,
                        () -> {
                            if (idx <= 0 || idx >= messages.size()) return;
                            String moved = messages.remove(idx);
                            messages.add(idx - 1, moved);
                            renderOutbox();
                            saveOutbox();
                        }));
            }
            row.addView(iconAction(TdIcon.TRASH, theme.colorMuted(), () -> {
                if (idx < messages.size()) messages.remove(idx);
                renderOutbox();
                saveOutbox();
            }));
            item.addView(row);
            card.addView(item);
        }

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = theme.dp(TdUi.SP_XS);
        outboxBox.addView(card, clp);
    }

    /**
     * 落盘。
     *
     * 每条消息按序号单独存（outbox_<sid>_<i>），不再用 \u0001 拼接整串：
     * 拼接一旦混入该字符或被截断，整队就解析成一条；逐条存坏一条不影响其他。
     * 另外所有变更（增/删/改/上移）都要调这里，否则刷新回来会丢。
     */
    void saveOutbox() {
        String sid = session.currentSid();
        if (sid == null || sid.isEmpty()) return;
        new OutboxStore(theme.context()).save(sid, messages);
    }

    void loadOutbox() {
        messages.clear();
        String sid = session.currentSid();
        if (sid == null || sid.isEmpty()) return;
        messages.addAll(new OutboxStore(theme.context()).load(sid));
    }

    /** 行内文字按钮：热区 44dp 高、最小宽 56dp（低于 44dp 点不准）。 */
    TextView textButton(String label, int color, Runnable onClick) {
        TextView b = new TextView(theme.context());
        b.setText(label);
        b.setTextColor(color);
        b.setTextSize(TdUi.FONT_S);
        b.setGravity(Gravity.CENTER);
        b.setPadding(theme.dp(TdUi.SP_S), 0, theme.dp(TdUi.SP_S), 0);
        b.setMinWidth(theme.dp(56));
        b.setMinHeight(theme.dp(TdUi.TOUCH_MIN));
        b.setGravity(Gravity.CENTER);
        b.setBackground(TdUi.pressed(theme.context(), Color.TRANSPARENT, TdUi.RADIUS_SM));
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    /** 行内图标按钮：视觉 16dp，热区 44×44dp（TDesign 图标按钮规范）。 */
    View iconAction(String name, int color, Runnable onClick) {
        FrameLayout holder = new FrameLayout(theme.context());
        holder.setLayoutParams(new LinearLayout.LayoutParams(theme.dp(36), theme.dp(TdUi.TOUCH_MIN)));
        View icon = TdIcon.view(theme.context(), name, 16, color);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(theme.dp(16), theme.dp(16));
        ilp.gravity = Gravity.CENTER;
        holder.addView(icon, ilp);
        holder.setBackground(TdUi.pressed(theme.context(), Color.TRANSPARENT, TdUi.RADIUS_SM));
        holder.setOnClickListener(v -> onClick.run());
        return holder;
    }

    /**
     * 插话发送：**不打断**当前回合，直接把这条交给网关排队。
     *
     * 网关原生支持回合中 prompt.submit（返回 status=queued），这一轮结束后会立刻执行，
     * 相当于给正在跑的一轮做补充或纠偏。这是比「打断并发送」更常用的路径。
     */
    void interjectItem(final int idx) {
        if (idx < 0 || idx >= messages.size()) return;
        final String target = messages.get(idx);
        if (!state.turnRunning()) {
            // 没有在跑的回合，插话等同直接发
            messages.remove(idx);
            renderOutbox();
            saveOutbox();
            panel.input().setText(target);
            actions.send();
            return;
        }
        final String sid = session.currentSid();
        final String prof = session.profile();
        if (sid == null || sid.isEmpty()) return;
        messages.remove(idx);
        renderOutbox();
        saveOutbox();
        actions.bg(() -> {
            try {
                session.client().submit(sid, target, prof);
                theme.ui().post(() -> {
                    actions.toastLong("已插话，本轮结束后立刻执行");
                    actions.setStatus("已插话");
                });
            } catch (Exception e) {
                // 插话失败要把消息放回队列，否则用户这条就丢了
                final String why = e.getMessage() == null ? "" : e.getMessage();
                theme.ui().post(() -> {
                    messages.add(0, target);
                    renderOutbox();
                    saveOutbox();
                    actions.toastLong("插话失败，消息已退回队列：" + why);
                });
            }
        });
    }

    /**
     * 队首「打断」：立刻停掉当前这一轮并发送这条。
     *
     * 不再弹确认框——插话已有独立按钮，点「打断」就是明确要打断，
     * 再问一次反而多一步。回合空闲时等同直接发送。
     */
    void sendQueueItemNow(final int index) {
        final int idx = index;
        if (idx < 0 || idx >= messages.size()) return;
        final String target = messages.get(idx);

        if (!state.turnRunning()) {
            messages.remove(idx);
            renderOutbox();
            saveOutbox();
            panel.input().setText(target);
            actions.send();
            return;
        }

        // 顶到队首，回合一停就发它（弹窗期间可能被自动续发过，按内容重新定位）
        int pos = messages.indexOf(target);
        if (pos < 0) return;
        messages.remove(pos);
        messages.add(0, target);
        renderOutbox();
        saveOutbox();
        actions.stopTurn();
        actions.toast("已打断，正在发送");
        waitThenFlush(12);
    }
    /** 打断后等回合真正停下再发，最多等 N 秒。 */
    void waitThenFlush(final int attempts) {
        if (messages.isEmpty()) return;
        if (!state.turnRunning()) {
            flushOutbox();
            return;
        }
        if (attempts <= 0) {
            actions.toastLong("当前回合还没停下来，这条仍在队列里");
            return;
        }
        theme.ui().postDelayed(() -> waitThenFlush(attempts - 1), 1000);
    }

    void render() { renderOutbox(); }
    void load() { loadOutbox(); }
    void flush() { flushOutbox(); }

    /** 回合结束：队列里还有就自动发下一条。 */
    void flushOutbox() {
        if (state.turnRunning() || messages.isEmpty()) return;
        String next = messages.remove(0);
        renderOutbox();
        saveOutbox();       // 取走后立刻落盘：否则磁盘还留着这条，刷新会「复活」重复发送
        panel.input().setText(next);
        actions.send();
    }


    /**
     * 编辑一条排队消息。
     *
     * 按内容重新定位而不是用旧下标：弹窗打开期间队列可能被自动续发过。
     * 清空内容等于删除这一条。
     */
    private void editItem(final String original) {
        Dialogs.input(theme.activity(), "编辑排队消息", original, text -> {
            int pos = messages.indexOf(original);
            if (pos < 0) {
                actions.toast("这条已被发送或删除");
                return;
            }
            String val = text == null ? "" : text.trim();
            if (val.isEmpty()) messages.remove(pos);
            else messages.set(pos, val);
            renderOutbox();
            saveOutbox();
        });
    }

    /** 紧凑文字按钮：13sp、热区 40dp，比普通按钮窄，用来在单行里塞得下。 */
    private TextView smallAction(String label, Runnable onClick) {
        TextView b = new TextView(theme.context());
        b.setText(label);
        b.setTextColor(TdUi.BRAND_HOVER);
        b.setTextSize(TdUi.FONT_XS);
        b.setGravity(Gravity.CENTER);
        b.setPadding(theme.dp(TdUi.SP_XS), 0, theme.dp(TdUi.SP_XS), 0);
        b.setMinWidth(0);
        b.setMinHeight(theme.dp(40));
        b.setOnClickListener(v -> onClick.run());
        return b;
    }
}
