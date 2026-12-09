/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static app.hermesmobile.MainActivity.join;
import static app.hermesmobile.MainActivity.num;
import static app.hermesmobile.MainActivity.str;

/** bot/profile 目录加载：display name、最近进度与上次 profile 恢复。 */
final class ProfileController {

    private final MainActivity host;

    /** bot → 最近一条会话的「标题 · 时间」，用于机器人行的进度显示。只在本类内使用。 */
    private final Map<String, String> activity = new LinkedHashMap<>();

    ProfileController(MainActivity host) {
        this.host = host;
    }

    void load() {
        host.bg(() -> {
            try {
                List<Map<String, Object>> list = host.client.profiles();
                // 每个 bot 的"最近进度"：最近一条会话标题 + 时间（和 WebApp 的机器人卡片对齐）
                final Map<String, String> activity = new LinkedHashMap<>();
                for (Map<String, Object> p : list) {
                    String n = str(p.get("name"), "default");
                    try {
                        List<Map<String, Object>> latest = host.client.sessions(n, 1, 0);
                        if (latest.isEmpty()) {
                            activity.put(n, "暂无会话");
                        } else {
                            Map<String, Object> s0 = latest.get(0);
                            String tt = str(s0.get("title"), str(s0.get("preview"), ""));
                            if (tt.isEmpty()) tt = "未命名会话";
                            double ts = num(s0.containsKey("last_active_at")
                                    ? s0.get("last_active_at") : s0.get("last_active"));
                            activity.put(n, join(" · ", tt, host.timeLabel(ts)));
                        }
                    } catch (Exception e) {
                        activity.put(n, "");
                    }
                }
                host.ui.post(() -> {
                    host.profiles.clear();
                    host.profiles.addAll(list);
                    host.refreshComposerHint();
                    if (host.nameView != null) host.nameView.setText(host.profileDisplayName(host.profile));
                    this.activity.clear();
                    this.activity.putAll(activity);
                    // 优先回到上次用的 host.profile，找不到才退回 default
                    String savedProf = host.getSharedPreferences(LoginActivity.PREFS, android.content.Context.MODE_PRIVATE)
                            .getString("last_profile", "");
                    String chosen = null;
                    if (!savedProf.isEmpty()) {
                        for (Map<String, Object> p : host.profiles) {
                            if (savedProf.equals(str(p.get("name"), ""))) {
                                chosen = savedProf;
                                break;
                            }
                        }
                    }
                    if (chosen == null) {
                        for (Map<String, Object> p : host.profiles) {
                            if ("default".equals(str(p.get("name"), ""))) {
                                chosen = "default";
                                break;
                            }
                        }
                    }
                    if (chosen == null) {
                        for (Map<String, Object> p : host.profiles) {
                            if (Boolean.TRUE.equals(p.get("is_default"))) {
                                chosen = str(p.get("name"), "default");
                                break;
                            }
                        }
                    }
                    if (chosen != null) host.profile = chosen;
                    host.renderDrawer();
                    host.loadSessions();
                });
            } catch (Exception e) {
                host.ui.post(() -> host.loadSessions());
            }
        });
    }



    /**
     * 切换到指定 bot：清掉当前会话、重载列表，再决定打开哪一条。
     *
     * 顺序很重要：先置空 sid 再 load，否则列表回来时 openForCurrentProfile
     * 会以为还停在旧会话上。
     */
    void switchTo(final String name) {
        if (name == null || name.isEmpty() || name.equals(host.profile)) return;
        host.profile = name;
        host.session.sid = null;
        host.renderDrawer();
        host.setStatus("切换到 " + name + "…");
        host.bg(() -> {
            try {
                final SessionRepository.Data d = host.sessionRepo.load(host.profile, host.wsReady());
                host.ui.post(() -> {
                    host.sessionList.apply(d);
                    // 上次打开的那条 → 最近一条 → 确认真没有才新建
                    host.openForCurrentProfile();
                });
            } catch (Exception e) {
                host.ui.post(() -> {
                    host.setStatus("会话加载失败：" + e.getMessage());
                    host.renderDrawer();
                });
            }
        });
    }
}
