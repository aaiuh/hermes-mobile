/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.hermesmobile.core.HermesClient;

import static app.hermesmobile.MainActivity.join;
import static app.hermesmobile.MainActivity.num;
import static app.hermesmobile.MainActivity.str;

/** bot/profile 目录加载：display name、最近进度、跨 bot 置顶与上次 profile 恢复。 */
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
                // 新版 WebApp 的 agent 行读的是 WS profiles.list 名册：canonical_session（Bot Chat 权威入口）、
                // last_session、ui_meta（Bot Mode 标题）。REST /api/profiles 不下发这几个字段，这里合并进来。
                if (host.wsReady()) {
                    try {
                        List<Map<String, Object>> roster = host.client.profilesRoster();
                        Map<String, Map<String, Object>> byName = new LinkedHashMap<>();
                        for (Map<String, Object> r : roster) byName.put(str(r.get("name"), ""), r);
                        for (Map<String, Object> p : list) {
                            Map<String, Object> r = byName.get(str(p.get("name"), ""));
                            if (r == null) continue;
                            for (String k : new String[]{"canonical_session", "last_session", "ui_meta"}) {
                                if (r.get(k) != null) p.put(k, r.get(k));
                            }
                        }
                    } catch (Exception e) {
                        HermesClient.log("取机器人名册失败: " + e.getMessage());
                    }
                }
                // 每个 bot 的"最近进度"：最近一条会话标题 + 时间（和 WebApp 的机器人卡片对齐）；
                // 顺手收集跨 bot 的置顶会话（新版 WebApp 的 Pinned 段）。
                final Map<String, String> activity = new LinkedHashMap<>();
                final List<Map<String, Object>> pinned = new ArrayList<>();
                for (Map<String, Object> p : list) {
                    String n = str(p.get("name"), "default");
                    try {
                        List<Map<String, Object>> all = host.client.sessions(n, 100, 0);
                        if (all.isEmpty()) {
                            activity.put(n, "暂无会话");
                        } else {
                            Map<String, Object> s0 = all.get(0);
                            String tt = str(s0.get("title"), str(s0.get("preview"), ""));
                            if (tt.isEmpty()) tt = "未命名会话";
                            double ts = num(s0.containsKey("last_active_at")
                                    ? s0.get("last_active_at") : s0.get("last_active"));
                            activity.put(n, join(" · ", tt, host.timeLabel(ts)));
                        }
                        String label = ContentFormat.profileDisplayName(list, n);
                        for (Map<String, Object> s : all) {
                            if (!MainActivity.boolOf(s.get("pinned"))) continue;
                            Map<String, Object> row = new LinkedHashMap<>(s);
                            row.put("profile", n);
                            row.put("agent_label", label);
                            pinned.add(row);
                        }
                    } catch (Exception e) {
                        activity.put(n, "");
                    }
                }
                Collections.sort(pinned, (a, b) -> Double.compare(lastActive(b), lastActive(a)));
                host.ui.post(() -> {
                    host.profiles.clear();
                    host.profiles.addAll(list);
                    host.refreshComposerHint();
                    if (host.nameView != null) host.nameView.setText(host.profileDisplayName(host.profile));
                    this.activity.clear();
                    this.activity.putAll(activity);
                    host.pinnedGlobal.clear();
                    host.pinnedGlobal.addAll(pinned);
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

    private static double lastActive(Map<String, Object> row) {
        return Math.max(num(row.get("last_active_at")),
                Math.max(num(row.get("last_active")), num(row.get("last_activity_at"))));
    }

    /**
     * 切换到指定 bot（agent 行语义：点 bot = 进它的 Bot Chat）。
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
                    // 跨 bot 置顶点进来的：直接打开那条会话；否则按 agent 行语义进 Bot Chat
                    Map<String, Object> want = host.pendingSessionAfterSwitch;
                    if (want != null) {
                        host.pendingSessionAfterSwitch = null;
                        host.openSession(want);
                    } else {
                        host.openBotChat();
                    }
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
