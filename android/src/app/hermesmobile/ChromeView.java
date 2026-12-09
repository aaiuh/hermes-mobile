/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import app.hermesmobile.core.HermesClient;

import static app.hermesmobile.MainActivity.str;

/**
 * 应用外壳：顶栏与底栏统计行。
 *
 * 2.2 重构第 ④ 步：从 MainActivity 迁出。与 DrawerPanel / SettingsView 一样，
 * 属于宿主的视图层，同包访问字段与动作，不引入庞大的 Host 接口。
 */
final class ChromeView {

    private final MainActivity host;
    private final StatsPanel stats;
    private final EffortPanel effort;
    private final ModelPanel model;

    ChromeView(MainActivity host) {
        this.host = host;
        this.model = new ModelPanel(host, this::buildEffortBars, this::showEffortPicker, this::refreshEffortCell, this::refreshStats);
        this.effort = new EffortPanel(host, this::refreshModelOverride);
        this.stats = new StatsPanel(host, model::showPicker, this::effortShortLabel, this::buildBottomEffortMeter);
    }

    View buildTopBar() {
        return new TopBarView(host).build();
    }

    // ================= 底栏统计 / 模型 / 推理强度 =================

    ViewGroup buildStatsRow() { return stats.buildStatsRow(); }

    void refreshStats() { stats.refresh(); }

    void applyStats(Map<String, Object> s) { stats.apply(s); }

    void buildEffortBars() { effort.buildBars(); }

    String effortShortLabel() { return effort.shortLabel(); }

    void refreshEffortCell() { effort.refreshCell(); }

    private void buildBottomEffortMeter() { effort.buildBottomMeter(); }

    private void showEffortPicker() { effort.showPicker(); }

    // ---------- 模型切换 ----------

    void refreshModelOverride() { model.refreshModelOverride(); }

    static String fullModel(String full) { return ModelPanel.fullModel(full); }

    void loadModelInfo() { model.loadModelInfo(); }

}
