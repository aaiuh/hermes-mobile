/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 本机偏好读取（原来是 onCreate 里 3 个裸 SharedPreferences 调用 + 一次 reasoning_effort）。
 *
 * 集中成一处的好处：键名只有一份，默认值与 MainActivity 字段的初值不会再各写各的。
 */
final class Prefs {

    private final SharedPreferences sp;

    Prefs(Context context) {
        this.sp = context.getSharedPreferences(PrefKeys.LOGIN_PREFS, Context.MODE_PRIVATE);
    }

    boolean showReasoning() {
        return sp.getBoolean(KEY_SHOW_REASONING, true);
    }

    boolean markdown() {
        return sp.getBoolean(KEY_MARKDOWN, true);
    }

    boolean doneSound() {
        return sp.getBoolean(KEY_DONE_SOUND, true);
    }

    /** 推理强度档位；空串表示跟随模型默认。 */
    String reasoningEffort() {
        return sp.getString(KEY_REASONING_EFFORT, "");
    }

    private static final String KEY_SHOW_REASONING = "show_reasoning";
    private static final String KEY_MARKDOWN = "markdown";
    private static final String KEY_DONE_SOUND = "done_sound";
    private static final String KEY_REASONING_EFFORT = "reasoning_effort";
}
