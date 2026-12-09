/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.content.Intent;
import android.widget.EditText;

/**
 * 「分享到 Hermes」的入口：把别的应用发过来的文字填进输入框。
 *
 * 原写在 MainActivity.takeSharedText 里。抽出来之后取值顺序清楚：
 * EXTRA_TEXT → ClipData 第一项 → 都没有就忽略。
 *
 * 已有内容用空格衔接（见 ContentFormat.mergeSharedText），不会覆盖用户打到一半的字。
 */
final class ShareIntake {

    interface Host {
        /** 主线程执行。 */
        void ui(Runnable task);

        EditText input();

        /** 输入内容变化后重绘发送按钮。 */
        void paintSendButton();

        void toast(String text);
    }

    private ShareIntake() {}

    /** 解析 Intent 里的分享文字；没有则返回 null。 */
    static String textOf(android.content.Context ctx, Intent it) {
        if (it == null || !Intent.ACTION_SEND.equals(it.getAction())) return null;
        String text = it.getStringExtra(Intent.EXTRA_TEXT);
        if (text == null && it.getClipData() != null && it.getClipData().getItemCount() > 0) {
            CharSequence cs = it.getClipData().getItemAt(0).coerceToText(ctx);
            text = cs == null ? null : cs.toString();
        }
        if (text == null) return null;
        String trimmed = text.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 把分享文字并入输入框。 */
    static void accept(android.content.Context ctx, Host host, Intent it) {
        final String shared = textOf(ctx, it);
        if (shared == null) return;
        host.ui(() -> {
            EditText input = host.input();
            if (input == null) return;
            String current = input.getText().toString();
            input.setText(ContentFormat.mergeSharedText(current, shared));
            input.setSelection(input.getText().length());
            host.paintSendButton();
            host.toast("已填入输入框");
        });
    }
}
