/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import java.util.Map;

/** 当前会话的共享状态：只放会话身份与回合代际，不放 UI、不放网络。 */
final class SessionState {
    String sid;
    Map<String, Object> row;
    boolean running;
    Long generation;
    int msgLimit = 60;
    boolean wantTop;
}
