/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.graphics.Color;
import android.net.Uri;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import app.hermesmobile.core.HermesClient;

import static app.hermesmobile.MainActivity.str;

/** 输入栏：构建、发送、排队、停止与按钮形态。 */
final class ComposerController {

    private final MainActivity host;
    private FrameLayout sendBtn;
    private View sendIconView, stopIconView;

    ComposerController(MainActivity host) {
        this.host = host;
    }

    /** 输入框占位文案：写明「给 显示名 发消息」，防止在多个 host.profile 间发错。 */
    private String composerHint() {
        String name = host.profileDisplayName(host.profile);
        return name == null || name.trim().isEmpty() ? "发消息…" : "给 " + name.trim() + " 发消息…";
    }

    void refreshHint() {
        if (host.input != null) host.input.setHint(composerHint());
    }

    View build() {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(host.dp(TdUi.SP_XS), host.dp(TdUi.SP_XS), host.dp(TdUi.SP_XS), host.dp(TdUi.SP_XS));
        // TDesign 输入框：容器色底 + 12 圆角，去掉浮起阴影（深色模式用色阶分层，不用投影）
        // 输入胶囊：浅色下必须比页面底色明显更白/更深，否则糊成一片
        row.setBackground(host.lightTheme
                ? TdUi.boxStroke(TdUi.BG_CONTAINER, TdUi.RADIUS_LG, TdUi.BORDER, host)
                : TdUi.box(TdUi.BG_ELEVATED, TdUi.RADIUS_LG, host));
        row.setElevation(0);

        // ＋ 附件（线性图标，与全站图标同一套描边）
        FrameLayout plus = TdIcon.button(host, TdIcon.PLUS, 20, TdUi.TEXT_SECONDARY,
                host.cards.attachments()::pickAttachment);
        FrameLayout.LayoutParams plp2 = new FrameLayout.LayoutParams(host.dp(36), host.dp(36));
        row.addView(plus, plp2);

        host.input = new EditText(host);
        host.input.setHint(composerHint());   // 带 host.profile 名，避免发错人
        host.input.setHintTextColor(TdUi.TEXT_PLACEHOLDER);
        host.input.setTextColor(TdUi.TEXT_PRIMARY);
        host.input.setTextSize(TdUi.FONT_S);
        host.input.setBackgroundColor(Color.TRANSPARENT);
        host.input.setMaxLines(6);
        host.input.setMinHeight(host.dp(44));
        host.input.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        host.input.setIncludeFontPadding(false);
        host.input.setPadding(host.dp(TdUi.SP_M), host.dp(TdUi.SP_S), host.dp(TdUi.SP_M), host.dp(TdUi.SP_S));
        host.input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        // 按住输入框说话、松开识别。
        // 用 OnLongClickListener 而不是自己算 touch 时间：它天然区分「点一下打字」和「按住说话」，
        // 后者返回 true 时系统不会再触发点击，也就不会弹键盘。
        host.input.setOnLongClickListener(v -> {
            host.beginVoiceHold();
            return true;
        });
        host.input.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_UP
                    || e.getAction() == android.view.MotionEvent.ACTION_CANCEL) {
                host.endVoiceHold();
            }
            return false;   // 不拦截，正常点击/光标定位照旧
        });

        host.input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN && !event.isShiftPressed())) {
                send();
                return true;
            }
            return false;
        });
        row.addView(host.input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sendBtn = new FrameLayout(host);
        // 图标按视觉重量补偿：箭头 24dp、方块 20dp，描边 2.5dp（接近 1.1 的笔画感）
        sendIconView = TdIcon.view(host, TdIcon.SEND, 24, TdUi.TEXT_ON_BRAND, 2.5f);
        FrameLayout.LayoutParams silp = new FrameLayout.LayoutParams(host.dp(24), host.dp(24));
        silp.gravity = Gravity.CENTER;
        sendBtn.addView(sendIconView, silp);
        stopIconView = TdIcon.view(host, TdIcon.STOP, 20, TdUi.TEXT_ON_BRAND, 2.5f);
        FrameLayout.LayoutParams stlp = new FrameLayout.LayoutParams(host.dp(20), host.dp(20));
        stlp.gravity = Gravity.CENTER;
        stopIconView.setVisibility(View.GONE);
        sendBtn.addView(stopIconView, stlp);
        GradientDrawable sb = new GradientDrawable();
        sb.setShape(GradientDrawable.OVAL);
        sb.setColor(host.ACCENT);
        sendBtn.setBackground(sb);
        sendBtn.setOnClickListener(v -> {
            boolean hasText = host.input.getText().length() > 0 || !host.cards.attachments().pending().isEmpty();
            if (host.session.running && !hasText) stopTurn(); else send();   // send() 在回合中会自己排队
        });
        // 输入框有字没字，按钮外观不一样（回合中：空=停止，有字=排队发送）
        host.input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(android.text.Editable s) {
                paintSendButton();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(host.dp(40), host.dp(40));
        slp.leftMargin = host.dp(TdUi.SP_S);
        row.addView(sendBtn, slp);
        return row;
    }


    void send() {
        host.todoSuppressed = false;
        final String text = host.input.getText().toString().trim();
        final boolean hasAtts = !host.cards.attachments().pending().isEmpty();
        // 只发图片/文件、不写字也要能发出去
        if (text.isEmpty() && !hasAtts) return;
        if (!host.wsReady()) {
            TdToast.show(host, "还没连上网关，正在重连");
            host.connectWs();
            return;
        }
        if (host.session.sid == null) {
            TdToast.show(host, "先新建一个会话");
            return;
        }
        // 回合还在跑：纯文字先排队；带附件的不能排队（附件没法延后上传），等这轮结束
        if (host.session.running && !hasAtts) {
            host.cards.outbox().add(text);
            host.input.setText("");
            host.cards.outbox().render();
            TdToast.show(host, "已排队 · 共 " + host.cards.outbox().size() + " 条");
            return;
        }
        if (host.session.running) {
            TdToast.show(host, "这一轮还在跑，等结束再发附件");
            return;
        }
        final List<Map<String, Object>> atts = new ArrayList<>(host.cards.attachments().pending());
        host.cards.attachments().pending().clear();
        // 本地缩略图：按 path 找回 URI，发出去的气泡直接显示图
        final List<Uri> localImages = new ArrayList<>();
        for (Map<String, Object> a : atts) {
            Uri u = host.cards.attachments().uris().remove(str(a.get("path"), ""));
            if (u != null) localImages.add(u);
        }
        String shown = text;
        int imageCount = localImages.size();
        int otherCount = atts.size() - imageCount;
        if (otherCount > 0) shown = text + "\n\n附件 " + otherCount + " 个";
        final TextView bubble = host.addUserMessage(shown, localImages);
        host.userTurns++;
        host.applyStats(host.lastStats);
        // 服务端 CAS 不回图：本机留副本，重开会话时按文字找回
        final String sidForImg = host.session.sid;
        if (!localImages.isEmpty()) {
            host.bg(() -> host.cards.attachments().sentImages().rememberSentImages(sidForImg, text, localImages));
        }
        host.input.setText("");
        host.cards.attachments().clearChips();
        host.emptyState.setVisibility(View.GONE);
        host.turns.reset();
        host.scrollBottom();
        final String sid = host.session.sid;
        final String prof = host.profile;
        host.bg(() -> {
            try {
                host.client.submit(sid, text, prof, atts);
                final boolean degraded = host.client.lastSubmitDegraded;
                host.ui.post(() -> {
                    // 发成功了就必须把上一次的「发送失败」擦掉，否则界面一直在骗人
                    if (degraded && bubble != null) bubble.append("\n附件已转为路径发送");
                    host.setStatus(host.wsReady() ? "已连接" : host.lastStatus);
                });
            } catch (Exception e) {
                final String why = e.getMessage() == null ? "" : e.getMessage();
                host.ui.post(() -> {
                    TdToast.longShow(host, "发送失败：" + why);
                    host.setStatus("发送失败：" + why);
                });
            }
        });
    }


    void paintSendButton() {
        if (sendBtn == null) return;
        boolean hasText = (host.input != null && host.input.getText().length() > 0) || !host.cards.attachments().pending().isEmpty();
        // TDesign 圆形按钮 + 线性图标；运行中显示停止（Red6），排队发送显示发送（Orange5）
        int bgColor = TdUi.BRAND;
        boolean showStop = host.session.running && !hasText;
        if (showStop) bgColor = TdUi.ERROR;
        else if (host.session.running) bgColor = TdUi.WARNING;
        if (stopIconView != null) stopIconView.setVisibility(showStop ? View.VISIBLE : View.GONE);
        if (sendIconView != null) sendIconView.setVisibility(showStop ? View.GONE : View.VISIBLE);
        GradientDrawable sbg = new GradientDrawable();
        sbg.setShape(GradientDrawable.OVAL);
        sbg.setColor(bgColor);
        sendBtn.setBackground(sbg);
        host.refreshStatus();
    }

    /** 叫停当前回合。interrupt 必须带该回合的 execution_generation；过期就 resume 取新的再试一次。 */

    void stopTurn() {
        final String sid = host.session.sid;
        final String prof = host.profile;
        if (sid == null) return;
        host.setStatus("正在停止…");
        host.bg(() -> {
            try {
                Long gen = host.session.generation;
                if (gen == null) gen = host.generationOf(sid, prof);
                try {
                    host.client.interrupt(sid, gen, prof);
                } catch (HermesClient.RpcException re) {
                    String reason = String.valueOf(re.data.get("reason"));
                    if (!"stale_generation".equals(reason)) throw re;
                    host.client.interrupt(sid, host.generationOf(sid, prof), prof);
                }
                host.ui.post(() -> {
                    host.setStatus("已请求停止");
                    // 打断后这张任务卡没有后续事件来收尾，留着会一直挂在输入框上方
                    host.cards.resetTodo();
                    host.todoSuppressed = true;   // 下一轮开始前不再让旧 todo 把卡画回来
                    host.cards.thinking().finish();
                    host.session.running = false;
                    paintSendButton();
                });
            } catch (Exception e) {
                final String m = e.getMessage() == null ? "停止失败" : e.getMessage();
                host.ui.post(() -> {
                    host.setStatus("停止失败");
                    TdToast.longShow(host, "停止失败：" + m);
                });
            }
        });
    }



}
