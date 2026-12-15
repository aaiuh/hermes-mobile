/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.util.Map;

/**
 * 本地通知：把网关推来的待办渲染成系统通知。
 *
 * 链路：网关 1.0 的 hermes-mobile-app-connector 插件 → 中继 → App 轮询 /pending → 这里发通知。
 * 通知点击回到 App 对应会话，处理完回报 /results 免得重复提醒。
 */
final class Notifier {

    private static final String CHANNEL_ID = "hermes_turns";
    private static final String CHANNEL_NAME = "回合与审批";
    private static final int NOTIFY_ID_BASE = 4100;

    private Notifier() {
    }

    /** 建通知渠道（Android 8+ 必须）；重复调用安全。 */
    static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("回合完成与审批请求提醒");
        ch.enableVibration(true);
        nm.createNotificationChannel(ch);
    }

    /**
     * 发一条通知。
     *
     * @param requestId 连接器给的通知 id（用来做槽位与回报，避免同一事件重复弹）
     * @param title     标题，如「FN Assistant」
     * @param text      正文，最好是助手回复的首句
     * @param sid       点开要回到的会话 id，可为 null
     */
    @SuppressWarnings("deprecation")
    static void post(Context c, String requestId, String title, String text, String sid) {
        ensureChannel(c);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        Intent open = new Intent(c, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (sid != null) open.putExtra("session_id", sid);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(c, slot(requestId), open, flags);

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(c, CHANNEL_ID);
        } else {
            b = new Notification.Builder(c);
        }
        b.setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle(title == null || title.isEmpty() ? "Hermes" : title)
                .setContentText(text == null ? "" : text)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setWhen(System.currentTimeMillis());
        if (Build.VERSION.SDK_INT >= 21) {
            b.setStyle(new Notification.BigTextStyle().bigText(text == null ? "" : text));
        }
        try {
            nm.notify(NOTIFY_ID_BASE + slot(requestId), b.build());
        } catch (SecurityException ignored) {
            // 用户关了通知权限
        }
    }

    /** 通知槽位：同一 requestId 用同一个槽，避免每次提醒都堆一条。 */
    private static int slot(String requestId) {
        if (requestId == null) return 0;
        int h = requestId.hashCode() & 0x7fffffff;
        return h % 900;
    }

    static void cancelAll(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancelAll();
    }

    /**
     * 从待办条目里取展示用的字段。
     *
     * 连接器给的结构不固定（不同事件类型字段不同），这里做宽松取值：
     * 先找最常见的几个键，都没有就退回短 JSON，至少不会显示空通知。
     */
    static String[] titleAndText(Map<String, Object> item) {
        if (item == null) return new String[]{"Hermes", ""};
        String profile = ContentFormat.str(item.get("profile"), "");
        String title = ContentFormat.str(item.get("title"),
                ContentFormat.str(item.get("profile_name"), profile.isEmpty() ? "Hermes" : profile));
        String text = ContentFormat.str(item.get("text"),
                ContentFormat.str(item.get("preview"),
                        ContentFormat.str(item.get("body"),
                                ContentFormat.str(item.get("summary"), ""))));
        if (text.isEmpty()) {
            String kind = ContentFormat.str(item.get("kind"),
                    ContentFormat.str(item.get("type"), ""));
            text = kind.isEmpty() ? "有新消息" : "有新消息：" + kind;
        }
        return new String[]{title, text};
    }
}
