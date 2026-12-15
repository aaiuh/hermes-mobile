/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

import app.hermesmobile.core.HermesClient;

/** 消息视图渲染：用户气泡/助手正文/系统行/历史图片与 Markdown 定稿。 */
final class MessageRenderer {

    interface Host {
        LinearLayout chatBox();
        CardHost cards();
        int dp(int v);
        float fontScale();
        boolean markdown();
        int muted();
        int userBg();
        int codeBg();
        void quote(String text);
        void speak(String text);
        void copyText(String text);
        void hideEmpty();
        void scrollBottom();
        void toast(String text);
    }

    private final Context context;
    private final CardHost cards;
    private final Host host;

    MessageRenderer(Context context, CardHost cards, Host host) {
        this.context = context;
        this.cards = cards;
        this.host = host;
    }

    private int dp(int v) { return host.dp(v); }

    /** 长会话保护：超过 600 个消息视图就丢掉最早的。 */
    private void trimChatBox() {
        LinearLayout box = host.chatBox();
        if (box == null) return;
        while (box.getChildCount() > 600) box.removeViewAt(0);
    }

    TextView addUserMessage(String text) {
        return addUserMessage(text, null);
    }

    /** 用户气泡；*images* 非空时在气泡上方铺缩略图（发出的图不再只写「附图 N 张」）。 */
    TextView addUserMessage(String text, List<Uri> images) {
        return addUserMessage(text, images, null);
    }

    /** *dataUris*：历史消息里的内联图片；*localPaths*：本机发图时缓存的副本（服务端不回图）。 */
    TextView addUserMessage(String text, List<Uri> images, List<String> dataUris) {
        return addUserMessage(text, images, dataUris, null);
    }

    TextView addUserMessage(String text, List<Uri> images, List<String> dataUris,
                                    List<String> localPaths) {
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setGravity(Gravity.END);

        if (images != null && !images.isEmpty()) {
            LinearLayout strip = new LinearLayout(context);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setGravity(Gravity.END);
            for (Uri u : images) {
                android.widget.ImageView iv = new android.widget.ImageView(context);
                iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                GradientDrawable ib = new GradientDrawable();
                ib.setColor(TdUi.BORDER);
                ib.setCornerRadius(host.dp(TdUi.RADIUS_LG));
                iv.setBackground(ib);
                iv.setClipToOutline(true);
                iv.setOnClickListener(v -> cards.attachments().images().showImageFull(u));
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(120), dp(120));
                ilp.leftMargin = dp(TdUi.SP_S);
                strip.addView(iv, ilp);
                cards.attachments().images().loadThumb(u, iv);
            }
            outer.addView(strip);
        }

        if (dataUris != null && !dataUris.isEmpty()) {
            LinearLayout strip = new LinearLayout(context);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setGravity(Gravity.END);
            for (String du : dataUris) {
                android.widget.ImageView iv = new android.widget.ImageView(context);
                iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                GradientDrawable ib = new GradientDrawable();
                ib.setColor(TdUi.BORDER);
                ib.setCornerRadius(host.dp(TdUi.RADIUS_LG));
                iv.setBackground(ib);
                iv.setClipToOutline(true);
                iv.setOnClickListener(v -> cards.attachments().images().showDataUriFull(du));
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(120), dp(120));
                ilp.leftMargin = dp(TdUi.SP_S);
                strip.addView(iv, ilp);
                cards.attachments().images().loadDataUriThumb(du, iv);
            }
            outer.addView(strip);
        }

        // 本机缓存的历史图片（服务端不回图，靠发送时留的副本）
        if (localPaths != null && !localPaths.isEmpty()) {
            LinearLayout strip = new LinearLayout(context);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setGravity(Gravity.END);
            for (String path : localPaths) {
                android.widget.ImageView iv = new android.widget.ImageView(context);
                iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                GradientDrawable ib = new GradientDrawable();
                ib.setColor(TdUi.BORDER);
                ib.setCornerRadius(host.dp(TdUi.RADIUS_LG));
                iv.setBackground(ib);
                iv.setClipToOutline(true);
                iv.setOnClickListener(v -> cards.attachments().images().showLocalImageFull(path));
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(120), dp(120));
                ilp.leftMargin = dp(TdUi.SP_S);
                strip.addView(iv, ilp);
                cards.attachments().images().loadLocalThumb(path, iv);
            }
            outer.addView(strip);
        }

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);

        TextView b = new TextView(context);
        b.setText(text == null ? "" : text);
        b.setTextColor(TdUi.TEXT_ON_BRAND);          // 品牌蓝气泡上的文字
        b.setTextSize(TdUi.FONT_S);                  // 走字号 token，跟随设置里的字号缩放
        b.setLineSpacing(dp(3), 1f);
        b.setTextIsSelectable(true);
        b.setPadding(dp(16), dp(8), dp(16), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(host.userBg());
        bg.setCornerRadii(new float[]{dp(12), dp(12), dp(12), dp(12), dp(4), dp(4), dp(12), dp(12)});
        b.setBackground(bg);
        b.setElevation(0);      // 气泡不用投影
        b.setMaxWidth((int) (context.getResources().getDisplayMetrics().widthPixels * 0.85f));
        attachSelectionMenu(b, text);
        row.addView(b);
        if (text != null && !text.trim().isEmpty()) outer.addView(row);

        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(TdUi.SP_M);
        host.chatBox().addView(outer, rlp);
        trimChatBox();
        return b;
    }


    void addSystemMessage(String text, boolean error) {
        TextView t = new TextView(context);
        t.setText(text);
        t.setTextColor(error ? TdUi.alpha(TdUi.ERROR, 0.95f) : TdUi.TEXT_SECONDARY);
        t.setTextSize(TdUi.FONT_XS);
        t.setTextIsSelectable(true);
        t.setPadding(dp(TdUi.SP_M), dp(TdUi.SP_S), dp(TdUi.SP_M), dp(TdUi.SP_S));
        t.setBackground(TdUi.box(TdUi.BG_CONTAINER, TdUi.RADIUS_SM, context));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(TdUi.SP_S);
        lp.bottomMargin = dp(TdUi.SP_S);
        host.chatBox().addView(t, lp);
        host.scrollBottom();
    }


    /** 助手气泡统一走这里：开 Markdown 就渲染 span，关掉/渲染异常就退回纯文本。 */
    void applyAssistant(TextView t, String text) {
        if (t == null) return;
        String src = text == null ? "" : text;
        t.setTextSize(TdUi.FONT_S);                  // 走字号 token，跟随设置里的字号缩放
        if (!host.markdown()) {
            t.setText(src);
            return;
        }
        try {
            t.setText(Md.render(Md.prettify(src), host.muted(), host.codeBg(), context.getResources().getDisplayMetrics().density,
                    (copied, what) -> {
                        host.copyText(copied);
                        host.toast(what);
                    }));
            t.setMovementMethod(LinkTouch.get(host::copyText));   // 链接点击打开、长按复制
        } catch (Exception e) {
            HermesClient.log("md 渲染失败: " + e.getMessage());
            t.setText(src);
        }
    }


    TextView addAssistantMessage(String text) {
        TextView t = new TextView(context);
        applyAssistant(t, text == null ? "" : text);
        t.setTextColor(TdUi.TEXT_PRIMARY);
        t.setTextSize(TdUi.FONT_S);
        t.setLineSpacing(dp(4), 1.05f);
        t.setTextIsSelectable(true);
        t.setPadding(0, dp(TdUi.SP_XS), 0, 0);
        final String original = text;
        attachSelectionMenu(t, original);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(TdUi.SP_M);
        host.chatBox().addView(t, lp);
        trimChatBox();
        host.hideEmpty();
        return t;
    }



    /** 选区菜单：保留系统复制，额外提供引用回复 / 朗读。 */
    private void attachSelectionMenu(final TextView tv, final String fullText) {
        tv.setCustomSelectionActionModeCallback(new android.view.ActionMode.Callback() {
            private final int quoteId = android.view.Menu.FIRST + 1;
            private final int speakId = android.view.Menu.FIRST + 2;

            @Override
            public boolean onCreateActionMode(android.view.ActionMode mode, android.view.Menu menu) {
                menu.add(android.view.Menu.NONE, quoteId, 10, "引用回复");
                menu.add(android.view.Menu.NONE, speakId, 11, "朗读");
                return true;
            }

            @Override
            public boolean onPrepareActionMode(android.view.ActionMode mode, android.view.Menu menu) {
                return false;
            }

            @Override
            public boolean onActionItemClicked(android.view.ActionMode mode, android.view.MenuItem item) {
                if (item.getItemId() == quoteId) {
                    host.quote(fullText);
                    mode.finish();
                    return true;
                }
                if (item.getItemId() == speakId) {
                    host.speak(fullText);
                    mode.finish();
                    return true;
                }
                return false;
            }

            @Override
            public void onDestroyActionMode(android.view.ActionMode mode) {
            }
        });
    }

}
