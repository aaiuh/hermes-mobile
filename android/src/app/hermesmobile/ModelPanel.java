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

/** 模型选择、模型目录加载、provider 前缀与强度联动。 */
final class ModelPanel {

    private final MainActivity host;
    private final Runnable buildBars;
    private final Runnable showEffort;
    private final Runnable refreshEffort;
    private final Runnable refreshStats;

    ModelPanel(MainActivity host, Runnable buildBars, Runnable showEffort,
               Runnable refreshEffort, Runnable refreshStats) {
        this.host = host;
        this.buildBars = buildBars;
        this.showEffort = showEffort;
        this.refreshEffort = refreshEffort;
        this.refreshStats = refreshStats;
    }

    void refreshModelOverride() {
        if (host.client == null) return;
        if (host.reasoningEffort.isEmpty() || host.currentModel.isEmpty()) {
            host.client.modelOverride = null;
            return;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("model", host.currentModel);
        if (!host.currentProvider.isEmpty()) m.put("provider", host.currentProvider);
        m.put("reasoning", host.reasoningEffort);
        host.client.modelOverride = m;
    }

    /** 只去掉 provider 前缀（workbuddy/xxx → xxx），不做长度截断。 */
    static String fullModel(String full) {
        if (full == null || full.isEmpty()) return "";
        int i = full.lastIndexOf('/');
        return i >= 0 ? full.substring(i + 1) : full;
    }

    private static String shortModel(String full) {
        if (full == null || full.isEmpty()) return "—";
        int i = full.lastIndexOf('/');
        String m = i >= 0 ? full.substring(i + 1) : full;
        return m.length() > 12 ? m.substring(0, 12) + "…" : m;
    }

    void loadModelInfo() {
        host.bg(() -> {
            try {
                final Map<String, Object> info = host.client.modelInfo(host.profile);
                final String m = str(info.get("model"), "");
                final String prov = str(info.get("provider"), "");
                host.ui.post(() -> {
                    if (!m.isEmpty()) {
                        host.currentModel = m;
                        host.currentProvider = prov;
                        refreshEffort.run();
                        refreshModelOverride();
                    }
                });
            } catch (Exception e) {
                HermesClient.log("model info 失败: " + e.getMessage());
            }
        });
    }

    private void loadModelOptions(boolean refresh, final Runnable after) {
        host.bg(() -> {
            try {
                final Map<String, Object> opt = host.client.modelOptions(refresh, host.profile);
                final List<String[]> rows = new ArrayList<>();
                for (Object po : MainActivity.JsonList.of(opt.get("providers"))) {
                    if (!(po instanceof Map)) continue;
                    Map<?, ?> p = (Map<?, ?>) po;
                    String slug = str(p.get("slug"), str(p.get("name"), ""));
                    for (Object mo : MainActivity.JsonList.of(p.get("models"))) {
                        String mid = mo == null ? "" : String.valueOf(mo);
                        if (!mid.isEmpty()) rows.add(new String[]{slug, mid});
                    }
                }
                final String cur = str(opt.get("model"), host.currentModel);
                final String curProv = str(opt.get("provider"), host.currentProvider);
                host.ui.post(() -> {
                    host.modelRows = rows;
                    if (!cur.isEmpty()) {
                        host.currentModel = cur;
                        host.currentProvider = curProv;
                        refreshEffort.run();
                    }
                    if (after != null) after.run();
                });
            } catch (Exception e) {
                host.ui.post(() -> host.fail("取模型列表失败", e));
            }
        });
    }

    private void switchModel(String provider, String model) {
        host.bg(() -> {
            try {
                host.client.setModel(provider, model, host.profile);
                host.ui.post(() -> {
                    host.currentModel = model;
                    host.currentProvider = provider;
                    refreshEffort.run();
                    refreshModelOverride();
                    TdToast.show(host, "已切到 " + shortModel(model));
                    refreshStats.run();
                });
            } catch (Exception e) {
                host.ui.post(() -> host.fail("切换模型失败", e));
            }
        });
    }

    void showPicker() {
        final android.app.Dialog d = new android.app.Dialog(host);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(host.PANEL);
        float r = host.dp(20);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        bg.setStroke(host.dp(1), host.LINE);
        box.setBackground(bg);
        box.setPadding(host.dp(20), host.dp(12), host.dp(20), host.dp(12));
        box.addView(Dialogs.handle(host));

        LinearLayout headRow = new LinearLayout(host);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        headRow.setPadding(host.dp(4), host.dp(6), 0, host.dp(10));
        TextView title = new TextView(host);
        title.setText("选择模型");
        title.setTextColor(host.FG);
        title.setTextSize(TdUi.FONT_L);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        headRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 右上角：推理强度（信号格，格数=强度），点一下选
        host.effortBars = new LinearLayout(host);
        host.effortBars.setOrientation(LinearLayout.HORIZONTAL);
        host.effortBars.setGravity(Gravity.BOTTOM);
        host.effortBars.setPadding(host.dp(8), host.dp(4), host.dp(0), host.dp(4));
        buildBars.run();
        host.effortBars.setOnClickListener(v -> showEffort.run());
        headRow.addView(host.effortBars);
        box.addView(headRow);

        // 当前模型：每次重绘同步，不再停留在打开弹窗时的旧快照
        final TextView cur = new TextView(host);
        cur.setTextColor(host.MUTED);
        cur.setTextSize(TdUi.FONT_XS);
        cur.setPadding(host.dp(12), host.dp(10), host.dp(12), host.dp(10));
        cur.setBackground(TdUi.boxStroke(host.SURFACE, 12, host.LINE, host));
        LinearLayout.LayoutParams curlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        curlp.bottomMargin = host.dp(10);
        box.addView(cur, curlp);

        final EditText search = new EditText(host);
        search.setHint("搜索模型");
        search.setTextColor(host.FG);
        search.setHintTextColor(host.MUTED);
        search.setTextSize(TdUi.FONT_S);
        search.setSingleLine(true);
        search.setPadding(host.dp(14), host.dp(12), host.dp(14), host.dp(12));
        search.setBackground(TdUi.boxStroke(host.SURFACE, 12, host.LINE, host));
        box.addView(search, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final LinearLayout listBox = new LinearLayout(host);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setBackground(TdUi.boxStroke(host.SURFACE, 16, host.LINE, host));
        listBox.setPadding(0, host.dp(4), 0, host.dp(4));
        ScrollView sc = new ScrollView(host);
        sc.addView(listBox, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.min(host.dp(360),
                (int) (host.getResources().getDisplayMetrics().heightPixels * 0.45f)));
        slp.topMargin = host.dp(10);
        box.addView(sc, slp);

        LinearLayout btns = new LinearLayout(host);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        btns.setPadding(0, host.dp(10), 0, 0);
        TextView refresh = TdUi.button(host, "刷新", "text", TdUi.BTN_MEDIUM, null);
        LinearLayout.LayoutParams rfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btns.addView(refresh, rfLp);
        TextView close = TdUi.button(host, "关闭", "primary", TdUi.BTN_MEDIUM, d::dismiss);
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clLp.leftMargin = host.dp(TdUi.SP_S);
        btns.addView(close, clLp);
        box.addView(btns);

        d.setContentView(box);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.5f;
            lp.width = android.view.WindowManager.LayoutParams.MATCH_PARENT;
            lp.gravity = Gravity.BOTTOM;
            w.setAttributes(lp);
        }
        d.setCanceledOnTouchOutside(true);
        d.show();

        final Runnable render = () -> {
            cur.setText("当前模型  " + (host.currentModel.isEmpty() ? "—" : host.currentModel)
                    + (host.currentProvider.isEmpty() ? "" : "  ·  " + host.currentProvider));
            renderModelRows(listBox, search.getText().toString(), d);
        };
        refresh.setOnClickListener(v -> loadModelOptions(true, render));
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(android.text.Editable s) {
                renderModelRows(listBox, s == null ? "" : s.toString(), d);
            }
        });
        if (host.modelRows.isEmpty()) loadModelOptions(false, render);
        else render.run();
    }

    private void renderModelRows(LinearLayout container, String filter, final android.app.Dialog d) {
        container.removeAllViews();
        String f = filter == null ? "" : filter.trim().toLowerCase(Locale.US);
        int shown = 0;
        String lastProvider = null;
        for (final String[] row : host.modelRows) {
            String hay = (row[0] + " " + row[1]).toLowerCase(Locale.US);
            if (!f.isEmpty() && !hay.contains(f)) continue;
            boolean isCur = row[1].equals(host.currentModel) || host.currentModel.endsWith("/" + row[1]);
            if (!row[0].equals(lastProvider)) {
                lastProvider = row[0];
                TextView ph = new TextView(host);
                ph.setText(row[0].toUpperCase(Locale.US));
                ph.setTextColor(host.MUTED);
                ph.setTextSize(TdUi.FONT_XS);
                ph.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                ph.setPadding(host.dp(14), host.dp(8), host.dp(14), host.dp(4));
                container.addView(ph);
            }
            shown++;
            LinearLayout r = new LinearLayout(host);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setMinimumHeight(host.dp(50));
            r.setPadding(host.dp(14), host.dp(10), host.dp(10), host.dp(10));
            r.setBackground(TdUi.pressed(host, Color.TRANSPARENT, 12));
            TextView t = new TextView(host);
            t.setText(row[1]);
            t.setTextColor(isCur ? host.ACCENT : host.FG);
            t.setTextSize(TdUi.FONT_S);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            View mark = TdIcon.view(host, isCur ? TdIcon.CHECK : TdIcon.CHEVRON_RIGHT, 16,
                    isCur ? host.ACCENT : host.MUTED);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(host.dp(16), host.dp(16));
            mlp.leftMargin = host.dp(8);
            r.addView(mark, mlp);
            r.setOnClickListener(v -> {
                d.dismiss();
                if (!isCur) switchModel(row[0], row[1]);
            });
            container.addView(r);
            View line = new View(host);
            line.setBackgroundColor(host.LINE);
            LinearLayout.LayoutParams div = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, host.dp(1));
            div.leftMargin = host.dp(14);
            div.rightMargin = host.dp(14);
            container.addView(line, div);
        }
        if (shown == 0) {
            TextView none = new TextView(host);
            none.setText(host.modelRows.isEmpty() ? "加载中…（或没有可用模型）" : "没有匹配的模型");
            none.setTextColor(host.MUTED);
            none.setTextSize(TdUi.FONT_XS);
            none.setPadding(host.dp(14), host.dp(16), host.dp(14), host.dp(16));
            container.addView(none);
        }
    }

}
