/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

/**
 * 偏好文件名与键名。
 *
 * 单独放一个类，是为了让「只管存取的组件」（OutboxStore 等）不必依赖 LoginActivity ——
 * 否则它们为了拿一个常量就要拖进整个登录页（含网络、加密存储），也无法单独测试。
 *
 * 取值与 LoginActivity.PREFS 完全一致，升级不丢登录态与队列。
 */
final class PrefKeys {

    private PrefKeys() {}

    /** 登录态所在的偏好文件名（等价 LoginActivity.PREFS）。 */
    static final String LOGIN_PREFS = "hermes_native";
}
