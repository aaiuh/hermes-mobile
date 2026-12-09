/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * 发送队列的落盘读写（原 OutboxController 里的 save/load）。
 *
 * 抽出来的原因：
 *  1. 它只需要 SharedPreferences，不需要 Activity / 视图，可以脱离设备单测
 *  2. 「刷新后队列丢失」是用户报过的问题，存储格式值得单独测
 *
 * 存储格式：每条消息按序号单独存（outbox_<sid>_<i>），张数放 outbox_n_<sid>。
 * 不用分隔符拼整串，因为一旦混入分隔符或被截断，整队会解析成一条。
 */
class OutboxStore {

    private final Context context;

    OutboxStore(Context context) {
        this.context = context;
    }

    /** 取偏好文件；单测里可覆写换成内存实现。 */
    SharedPreferences prefs() {
        return context.getSharedPreferences(PrefKeys.LOGIN_PREFS, Context.MODE_PRIVATE);
    }

    /** 覆盖保存整个队列。 */
    void save(String sid, List<String> messages) {
        if (sid == null || sid.isEmpty() || messages == null) return;
        try {
            SharedPreferences sp = prefs();
            SharedPreferences.Editor ed = sp.edit();
            int oldCount = sp.getInt("outbox_n_" + sid, 0);
            for (int i = 0; i < messages.size(); i++) {
                ed.putString("outbox_" + sid + "_" + i, messages.get(i));
            }
            // 删短后把多余序号清掉，避免残留
            for (int i = messages.size(); i < oldCount; i++) {
                ed.remove("outbox_" + sid + "_" + i);
            }
            ed.putInt("outbox_n_" + sid, messages.size());
            ed.apply();
        } catch (Exception ignored) {
        }
    }

    /** 读取队列；自动兼容旧的「分隔符拼串」格式并迁移。 */
    List<String> load(String sid) {
        List<String> out = new ArrayList<>();
        if (sid == null || sid.isEmpty()) return out;
        try {
            SharedPreferences sp = prefs();
            int n = sp.getInt("outbox_n_" + sid, 0);
            for (int i = 0; i < n; i++) {
                String v = sp.getString("outbox_" + sid + "_" + i, null);
                if (v != null && !v.isEmpty()) out.add(v);
            }
            if (out.isEmpty()) {
                // 旧格式兼容：升级上来的用户原队列还在
                String raw = sp.getString("outbox_" + sid, "");
                if (raw != null && !raw.isEmpty()) {
                    for (String s : raw.split("\u0001", -1)) {
                        if (!s.isEmpty()) out.add(s);
                    }
                    save(sid, out);
                    sp.edit().remove("outbox_" + sid).apply();
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }
}
