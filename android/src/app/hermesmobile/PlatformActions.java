/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

/**
 * 系统能力封装：剪贴板、提示音。
 *
 * 原来这两个方法在 MainActivity 里，靠 getSystemService 和 getApplicationContext() 直接拿。
 * 它们只需要 Context，不需要 Activity 的视图与生命周期，所以拆出来；
 * MainActivity 只保留一层转发，调用点不用改。
 */
final class PlatformActions {

    private PlatformActions() {}

    /** 复制到剪贴板；成功会弹「已复制」。 */
    static void copyText(Activity context, String text) {
        if (text == null || text.isEmpty()) return;
        try {
            ClipboardManager cm =
                    (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("hermes", text));
                TdToast.show(context, "已复制");
            }
        } catch (Exception ignored) {
        }
    }

    /** 完成提示音（设置里可关）。铃声不可用时静默跳过，不影响消息显示。 */
    static void playDoneSound(Context context) {
        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            Ringtone r = RingtoneManager.getRingtone(context.getApplicationContext(), uri);
            if (r == null) return;
            if (Build.VERSION.SDK_INT >= 21) {
                r.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
            }
            r.play();
        } catch (Exception ignored) {
        }
    }
}
