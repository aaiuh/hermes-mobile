/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Map;

/** 会话列表刷新：取数、落列表、回前台/事件触发的去抖刷新。 */
final class SessionListController {

    private final MainActivity host;

    SessionListController(MainActivity host) {
        this.host = host;
    }

    void refresh() {
        host.bg(() -> {
            try {
                final SessionRepository.Data d = host.sessionRepo.load(host.profile, host.ws.isReady());
                host.ui.post(() -> {
                    apply(d);
                    if (host.pendingProfileOpen != null && host.pendingProfileOpen.equals(host.profile)) {
                        host.pendingProfileOpen = null;
                        host.openForCurrentProfile();      // 切 bot 时挂起的打开，等合并到位再定
                    } else if (host.openedPlaceholder) {
                        host.openedPlaceholder = false;
                        host.openForCurrentProfile();      // 之前是占位的空会话：换成真实的（置顶 / bot chat / 最近）
                    } else {
                        host.autoOpenLast();               // 启动时会话：合并到位后才决定，避免误建
                    }
                });
            } catch (Exception ignored) {
                // 列表刷新失败不影响聊天
            }
        });
    }

    void apply(SessionRepository.Data d) {
        host.app.dataLoaded = true;   // 标记已拉到数据，recreate 时据此跳过重拉
        host.sessions.clear();
        host.sessions.addAll(d.recents);
        applyPinOverrides();
        host.cronJobs.clear();
        host.cronJobs.addAll(d.cron);
        host.archivedSessions.clear();
        host.archivedSessions.addAll(d.archived);
        host.msgSessions.clear();
        host.msgSessions.addAll(d.messaging == null ? new ArrayList<>() : d.messaging);
        host.chatsMerged = d.merged;
        host.renderDrawer();
    }

    /** 置顶写入后，侧栏快照可能还是旧值；短时以本地值为准，服务端确认后自动解除。 */
    private void applyPinOverrides() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, Boolean>> it = host.pinOverrides.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Boolean> e = it.next();
            String id = e.getKey();
            Boolean want = e.getValue();
            Long until = host.pinOverrideUntil.get(id);
            if (until == null || now > until) {
                it.remove();
                host.pinOverrideUntil.remove(id);
                continue;
            }
            for (Map<String, Object> row : host.sessions) {
                String rid = String.valueOf(row.get("session_id"));
                if (rid == null || "null".equals(rid)) rid = String.valueOf(row.get("id"));
                if (!id.equals(rid)) continue;
                boolean current = MainActivity.boolOf(row.get("pinned"));
                if (current == want.booleanValue()) {
                    it.remove();
                    host.pinOverrideUntil.remove(id);
                } else {
                    row.put("pinned", want.booleanValue());
                }
                break;
            }
        }
    }

    /**
     * 别的会话有消息 / 服务端结构变化时，把侧栏（含未读红点）刷一遍。
     * 原来这些事件被「防串台」直接丢掉，导致不在当前会话时红点永远不出现。
     */
    void schedule() {
        if (host.sidebarRefreshQueued) return;
        host.sidebarRefreshQueued = true;
        host.ui.postDelayed(() -> {
            host.sidebarRefreshQueued = false;
            load();
        }, 1200);
    }

    void load() {
        host.bg(() -> {
            try {
                final SessionRepository.Data d = host.sessionRepo.load(host.profile, host.ws.isReady());
                host.ui.post(() -> {
                    apply(d);
                    if (host.ws.isReady()) host.setStatus("已连接");
                    host.autoOpenLast();
                });
            } catch (Exception e) {
                host.ui.post(() -> host.setStatus("会话加载失败：" + e.getMessage()));
            }
        });
    }


}
