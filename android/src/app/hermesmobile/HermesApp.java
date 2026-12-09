/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Application;

import app.hermesmobile.core.HermesClient;

/** Application 作用域的客户端容器：替代 MainActivity 的静态 shared 单例。 */
public final class HermesApp extends Application {

    private HermesClient client;

    public HermesClient client() {
        return client;
    }

    public void setClient(HermesClient client) {
        this.client = client;
    }
}
