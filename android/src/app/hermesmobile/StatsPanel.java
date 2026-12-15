/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;
import java.util.Map;

import app.hermesmobile.core.HermesClient;

import static app.hermesmobile.MainActivity.str;

/** 底栏统计行与三个统计弹窗；模型入口通过回调，不直接依赖 ChromeView。 */
final class StatsPanel {

    private final MainActivity host;
    private final Runnable openModel;
    private final java.util.function.Supplier<String> effortLabel;
    private final Runnable refreshEffort;

    StatsPanel(MainActivity host, Runnable openModel,
               java.util.function.Supplier<String> effortLabel, Runnable refreshEffort) {
        this.host = host;
        this.openModel = openModel;
        this.effortLabel = effortLabel;
        this.refreshEffort = refreshEffort;
    }

    /** 上下文占用小圆环。 */
    class RingView extends android.view.View {
        private float pct;

        RingView(android.content.Context c) {
            super(c);
        }

        void setPct(float p) {
            pct = Math.max(0f, Math.min(1f, p));
            invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            super.onDraw(c);
            float d = host.getResources().getDisplayMetrics().density;
            float w = getWidth(), h = getHeight();
            float r = Math.min(w, h) / 2f - 2.5f * d;
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(2.5f * d);
            p.setColor(host.LINE);
            c.drawCircle(w / 2f, h / 2f, r, p);
            if (pct > 0.001f) {
                p.setColor(pct >= 0.85f ? TdUi.ERROR : TdUi.BRAND);
                android.graphics.RectF box = new android.graphics.RectF(
                        w / 2f - r, h / 2f - r, w / 2f + r, h / 2f + r);
                c.drawArc(box, -90f, 360f * pct, false, p);
            }
        }
    }


    ViewGroup buildStatsRow() {
        // 1.1 版布局：前三项按内容宽排开，中间弹性空隙，第四项贴右。
        // 等间距横排：相邻两项空隙完全相同（LinearLayout+weight 会因项宽不同显得有远有近）
        host.statsRow = new EvenGapRow(host);
        host.statsRow.setPadding(host.dp(10), host.dp(2), host.dp(10), host.dp(2));
        // 单击回最新消息、双击刷新当前会话（从顶栏中间迁到输入框下方这一栏）
        final android.view.GestureDetector statsTap = new android.view.GestureDetector(host,
                new android.view.GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onSingleTapConfirmed(android.view.MotionEvent e) {
                        if (host.session.sid == null) return true;
                        host.followBottom = true;
                        host.scrollBottom();
                        return true;
                    }

                    @Override
                    public boolean onDoubleTap(android.view.MotionEvent e) {
                        host.refreshCurrentSession();
                        return true;
                    }
                });
        host.statsRow.setClickable(true);
        host.statsRow.setOnTouchListener((v, ev) -> statsTap.onTouchEvent(ev));

        host.statTurnView = statText("0 轮 0 步");
        LinearLayout c1 = statCell(TdIcon.CLOCK, host.statTurnView);
        host.statsRow.addView(c1);

        host.statTokenView = statText("0 tok");
        LinearLayout c2 = statCell(TdIcon.CHART, host.statTokenView);
        host.statsRow.addView(c2);

        LinearLayout c3 = new LinearLayout(host);
        c3.setOrientation(LinearLayout.HORIZONTAL);
        c3.setGravity(Gravity.CENTER);
        c3.setPadding(0, 0, 0, 0);
        host.statRing = new RingView(host);
        c3.addView(host.statRing, new LinearLayout.LayoutParams(host.dp(13), host.dp(13)));
        host.statPctView = statText("0%");
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.leftMargin = host.dp(4);
        c3.addView(host.statPctView, plp);
        host.statsRow.addView(c3);

        // 不再用「弹性空隙」把第四格顶到最右：那样前三格挤在一起、中间一大段空，看着有远有近。
        // 四格各占 1/4、内容居中，间距自然均匀。

        // 第四格：推理强度（图标 + 文字），点击仍进模型选择
        host.effortMeter = new LinearLayout(host);
        host.effortMeter.setOrientation(LinearLayout.HORIZONTAL);
        host.effortMeter.setGravity(Gravity.BOTTOM);
        host.statModelView = statText(effortLabel.get());

        LinearLayout c4 = new LinearLayout(host);
        c4.setOrientation(LinearLayout.HORIZONTAL);
        c4.setGravity(Gravity.CENTER);
        c4.setPadding(0, 0, 0, 0);
        c4.addView(host.effortMeter);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.leftMargin = host.dp(4);
        c4.addView(host.statModelView, mlp);
        c4.setOnClickListener(v -> openModel.run());
        c4.setOnLongClickListener(v -> {
            TdToast.show(host, "当前模型：" + MainActivity.fullModel(host.currentModel) + " · 强度：" + effortLabel.get());
            return true;
        });
        host.statsRow.addView(c4);
        refreshEffort.run();

        return host.statsRow;
    }


    private TextView statText(String s) {
        TextView t = new TextView(host);
        t.setText(s);
        t.setTextColor(host.MUTED);
        t.setTextSize(TdUi.FONT_XS);
        t.setTypeface(Typeface.MONOSPACE);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);   // 空间不够就省略，绝不把后面的项挤出去
        return t;
    }

    /** 底栏四格严格等分：各占 1/4，长度溢出由内部省略。 */
    /** 项间等宽空隙：weight 相同 → 四段间距完全一致，同时把整行排满。 */

    private LinearLayout statCell(String icon, TextView label) {
        LinearLayout cell = new LinearLayout(host);
        cell.setOrientation(LinearLayout.HORIZONTAL);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(0, 0, 0, 0);   // 间距完全交给 EvenGapRow，避免各格自带右内边距导致远的远近的近
        View ic = TdIcon.view(host, icon, 14, TdUi.TEXT_SECONDARY);
        cell.addView(ic, new LinearLayout.LayoutParams(host.dp(14), host.dp(14)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = host.dp(4);
        cell.addView(label, lp);
        return cell;
    }

    /** 拉一次 session.stats（切会话、回合结束、点按钮时）。 */
    void refresh() {
        final String sid = host.session.sid;
        final String prof = host.profile;
        if (sid == null) {
            apply(null);
            return;
        }
        host.bg(() -> {
            try {
                final Map<String, Object> s = host.client.stats(sid, prof);
                host.ui.post(() -> apply(s));
            } catch (Exception e) {
                HermesClient.log("stats 失败: " + e.getMessage());
            }
        });
    }

    void apply(Map<String, Object> s) {
        // 只展示服务端当前会话的实际计数（内核内存口径）；不再叠加本机跨重启补记，
        // 服务端归零就显示零，避免出现 34M 这种「看着不像本轮」的估值。
        host.lastStats = s;
        if (s == null) {
            host.statTurnView.setText(host.userTurns + " 轮 " + host.stepCount + " 步");
            host.statTokenView.setText("缓存 0%");
            host.statPctView.setText("0%");
            host.statRing.setPct(0f);
            return;
        }
        long apiCalls = lng(s.get("api_calls"));
        long toolCalls = host.session.row == null ? 0 : lng(host.session.row.get("tool_call_count"));
        host.stepCount = (int) (apiCalls + toolCalls);
        host.statTurnView.setText(host.userTurns + " 轮 " + host.stepCount + " 步");

        long total = lng(s.get("total_tokens"));
        long in = lng(s.get("input_tokens"));
        long cr = lng(s.get("cache_read_tokens"));
        long cw = lng(s.get("cache_write_tokens"));
        if (total <= 0) total = in + lng(s.get("output_tokens"));
        long promptTotal = in + cr + cw;
        int hit = promptTotal > 0 ? (int) Math.round(cr * 100.0 / promptTotal) : 0;
        host.statTokenView.setText("缓存 " + hit + "%");   // 只留命中率：token 总量会把第四格挤出屏幕

        long ctx = lng(s.get("context_tokens"));
        long len = lng(s.get("context_length"));
        float pct = len > 0 ? (float) ctx / (float) len : 0f;
        host.statRing.setPct(pct);
        host.statPctView.setText(Math.round(pct * 100) + "%");
    }

    /** 点开统计弹窗：先现拉一次最新数据，再渲染。 */
    private void fetchStatsThen(final Runnable render) {
        final String sid = host.session.sid;
        final String prof = host.profile;
        if (sid == null) {
            render.run();
            return;
        }
        host.bg(() -> {
            try {
                final Map<String, Object> s = host.client.stats(sid, prof);
                host.ui.post(() -> {
                    apply(s);
                    render.run();
                });
            } catch (Exception e) {
                host.ui.post(render);
            }
        });
    }

    private void showStatsDialog() {
        fetchStatsThen(this::renderStatsDialog);
    }

    private void showTokenDialog() {
        fetchStatsThen(this::renderTokenDialog);
    }

    private void showContextDialog() {
        fetchStatsThen(this::renderContextDialog);
    }

    private void renderStatsDialog() {
        StringBuilder b = new StringBuilder();
        b.append("轮次：").append(host.userTurns).append(" 轮\n");
        b.append("步数：").append(host.stepCount).append("（模型调用 + 工具调用）\n\n");
        double lat = host.lastStats == null ? 0 : MainActivity.num(host.lastStats.get("avg_latency_s"));
        double tps = host.lastStats == null ? 0 : MainActivity.num(host.lastStats.get("tokens_per_s"));
        long calls = host.lastStats == null ? 0 : lng(host.lastStats.get("api_calls"));
        long comp = host.lastStats == null ? 0 : lng(host.lastStats.get("compression_count"));
        b.append("模型用时（每次调用平均）：").append(lat > 0 ? String.format(Locale.US, "%.1f 秒", lat) : "—").append("\n");
        b.append("输出速度：").append(tps > 0 ? String.format(Locale.US, "%.0f tok/s", tps) : "—").append("\n");
        b.append("API 调用：").append(calls).append(" 次\n");
        b.append("上下文压缩：").append(comp).append(" 次\n\n");
        b.append("TTFT、工具调用耗时：网关未提供");
        Dialogs.message(host, "会话统计", b.toString(), new String[]{"知道了"}, new Runnable[]{null});
    }

    private void renderTokenDialog() {
        StringBuilder b = new StringBuilder();
        long in = lng(host.lastStats == null ? null : host.lastStats.get("input_tokens"));
        long out = lng(host.lastStats == null ? null : host.lastStats.get("output_tokens"));
        long cr = lng(host.lastStats == null ? null : host.lastStats.get("cache_read_tokens"));
        long cw = lng(host.lastStats == null ? null : host.lastStats.get("cache_write_tokens"));
        long total = lng(host.lastStats == null ? null : host.lastStats.get("total_tokens"));
        if (total <= 0) total = in + out;
        long promptTotal = in + cr + cw;
        int hit = promptTotal > 0 ? (int) Math.round(cr * 100.0 / promptTotal) : 0;
        b.append("总量：").append(String.format(Locale.US, "%,d", total)).append("\n\n");
        b.append("未缓存输入：").append(String.format(Locale.US, "%,d", in)).append("\n");
        b.append("缓存读取：").append(String.format(Locale.US, "%,d", cr)).append("\n");
        if (cw > 0) b.append("缓存写入：").append(String.format(Locale.US, "%,d", cw)).append("\n");
        b.append("输出：").append(String.format(Locale.US, "%,d", out)).append("\n\n");
        b.append("缓存命中率：").append(hit).append("%");
        if (total == 0 && in == 0 && out == 0 && cr == 0) {
            b.append("\n\n说明：这些计数由内核在内存里维护，切换模型或重建会话后会从零重新累计；")
                    .append("本轮跑完一轮就会重新有数。轮数/步数来自会话记录，不受影响。");
        }
        Dialogs.message(host, "Token 用量", b.toString(), new String[]{"知道了"}, new Runnable[]{null});
    }

    private void renderContextDialog() {
        long ctx = lng(host.lastStats == null ? null : host.lastStats.get("context_tokens"));
        long len = lng(host.lastStats == null ? null : host.lastStats.get("context_length"));
        long comp = lng(host.lastStats == null ? null : host.lastStats.get("compression_count"));
        String src = host.lastStats == null ? "" : str(host.lastStats.get("context_source"), "");
        int pct = len > 0 ? (int) Math.round(ctx * 100.0 / len) : 0;
        StringBuilder b = new StringBuilder();
        b.append("已用：").append(fmtTokens(ctx)).append(" / ").append(len > 0 ? fmtTokens(len) : "未知");
        b.append("（").append(pct).append("%）\n\n");
        b.append("上下文压缩：").append(comp).append(" 次\n");
        if (!src.isEmpty()) b.append("来源：").append(src).append("\n");
        b.append("\n系统提示 / 工具定义 / 聊天消息明细：网关未提供");
        Dialogs.message(host, "上下文已用 " + pct + "%", b.toString(), new String[]{"知道了"}, new Runnable[]{null});
    }

    /** 数字取 long；无法解析按 0 处理（longOf 的 0 值版本，避免两份解析逻辑）。 */
    private static long lng(Object v) {
        Long n = MainActivity.longOf(v);
        return n == null ? 0L : n;
    }

    private static String fmtTokens(long n) {
        if (n >= 1_000_000) return String.format(Locale.US, "%.1fM", n / 1_000_000.0);
        if (n >= 1_000) return Math.round(n / 1000.0) + "K";
        return String.valueOf(n);
    }

}
