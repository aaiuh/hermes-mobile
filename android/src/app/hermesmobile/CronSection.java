/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import app.hermesmobile.core.HermesClient;

/**
 * 侧栏「定时任务」段：一行一个任务，长按暂停 / 启用 / 立即运行 / 删除。
 *
 * 从 MainActivity 抽出的第一个功能域（原文件 240 KB，长期看要按域继续拆）。
 * 只负责渲染与动作，状态仍由宿主持有。
 */
final class CronSection {

    /** 宿主只需要提供这些能力，避免反向依赖整个 Activity。 */
    interface Host {
        Activity activity();

        LinearLayout container();

        HermesClient client();

        String profile();

        int dp(int v);

        int colorText();

        int colorMuted();

        int colorAccent();

        Executor net();          // 后台线程

        void post(Runnable r);   // 回主线程

        void toast(String text);

        void setStatus(String text);

        void refresh();          // 重新拉列表

        void openRun(Map<String, Object> row);   // 打开某次执行

        void closeDrawer();
    }

    private final Host host;
    private final List<Map<String, Object>> jobs = new ArrayList<>();

    CronSection(Host host) {
        this.host = host;
    }

    void setJobs(List<Map<String, Object>> list) {
        jobs.clear();
        if (list != null) jobs.addAll(list);
    }

    boolean isEmpty() {
        return jobs.isEmpty();
    }

    /** 渲染整段（含小标题）。 */
    void render() {
        if (jobs.isEmpty()) return;
        host.container().addView(sectionLabel("定时任务"));
        for (final Map<String, Object> job : jobs) {
            host.container().addView(jobRow(job));
        }
    }

    private TextView sectionLabel(String text) {
        TextView h = new TextView(host.activity());
        h.setText(text);
        h.setTextColor(host.colorMuted());
        h.setTextSize(TdUi.FONT_XS);
        h.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        h.setPadding(host.dp(8), host.dp(16), host.dp(8), host.dp(8));
        return h;
    }

    @SuppressWarnings("unchecked")
    private View jobRow(final Map<String, Object> job) {
        String name = Local.str(job.get("name"), Local.str(job.get("title"), ""));
        if (name.isEmpty()) name = Local.str(job.get("id"), "定时任务");
        final String jobName = name;

        Object sched = job.get("schedule");
        String display = "";
        if (sched instanceof Map) display = Local.str(((Map<String, Object>) sched).get("display"), "");
        if (display.isEmpty()) display = Local.str(sched, "");
        boolean enabled = !Boolean.FALSE.equals(job.get("enabled"));
        String sub = Local.join(" · ", display, enabled ? "启用" : "已暂停");

        LinearLayout item = new LinearLayout(host.activity());
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(host.dp(8), host.dp(8), host.dp(8), host.dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.TRANSPARENT);
        bg.setCornerRadius(host.dp(12));
        item.setBackground(bg);

        TextView title = new TextView(host.activity());
        title.setText(name);
        title.setTextColor(host.colorText());
        title.setTextSize(TdUi.FONT_S);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        item.addView(title);

        TextView desc = new TextView(host.activity());
        desc.setText(sub);
        desc.setTextColor(host.colorMuted());
        desc.setTextSize(TdUi.FONT_XS);
        desc.setSingleLine(true);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = host.dp(2);
        item.addView(desc, dlp);

        final String jobId = Local.str(job.get("id"), Local.str(job.get("job_id"), ""));
        item.setOnLongClickListener(v -> {
            menu(job, jobId, jobName);
            return true;
        });
        item.setOnClickListener(v -> {
            if (jobId.isEmpty()) return;
            host.setStatus("打开「" + jobName + "」最近一次执行…");
            host.net().execute(() -> {
                try {
                    Map<String, Object> run = host.client().cronLatestRun(jobId, host.profile());
                    String sid = run == null ? "" : Local.str(run.get("session_id"), Local.str(run.get("id"), ""));
                    if (sid.isEmpty()) {
                        host.post(() -> {
                            host.setStatus("已连接");
                            host.toast("该任务还没有执行记录");
                        });
                        return;
                    }
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("session_id", sid);
                    row.put("title", jobName);
                    row.put("source", "cron");
                    host.post(() -> {
                        host.closeDrawer();
                        host.openRun(row);
                    });
                } catch (Exception e) {
                    host.post(() -> host.setStatus("打开执行记录失败：" + e.getMessage()));
                }
            });
        });
        return item;
    }

    /** 长按菜单：暂停 / 启用 / 立即运行 / 删除。 */
    private void menu(final Map<String, Object> job, final String jobId, final String name) {
        if (jobId.isEmpty()) return;
        final boolean enabled = !Boolean.FALSE.equals(job.get("enabled"));
        Dialogs.list(host.activity(), name.isEmpty() ? "定时任务" : name, new String[]{
                enabled ? "暂停" : "启用",
                "立即运行",
                "删除"
        }, which -> {
            if (which == 0) {
                run(() -> {
                    host.client().cronSetEnabled(jobId, !enabled, host.profile());
                    host.post(() -> {
                        host.toast(enabled ? "已暂停" : "已启用");
                        host.refresh();
                    });
                }, "操作失败");
            } else if (which == 1) {
                run(() -> {
                    try {
                        host.client().cronTrigger(jobId, host.profile());
                    } catch (HermesClient.TriggerSubmitted submitted) {
                        // 网关同步执行任务导致读超时：任务其实已经在跑，不能报失败
                        host.post(() -> TdToast.show(host.activity(), "已触发，正在执行…"));
                    }
                    host.post(() -> {
                        host.toast("已触发，稍后看执行记录");
                        host.post(() -> host.refresh());
                    });
                }, "触发失败");
            } else if (which == 2) {
                Dialogs.message(host.activity(), "删除定时任务",
                        "「" + name + "」将被永久删除，之后不再按计划执行。",
                        new String[]{"删除", "取消"}, new Runnable[]{
                                () -> run(() -> {
                                    host.client().cronDelete(jobId, host.profile());
                                    host.post(() -> {
                                        host.toast("已删除");
                                        host.refresh();
                                    });
                                }, "删除失败"),
                                () -> {
                                }
                        });
            }
        });
    }

    private interface Action {
        void run() throws Exception;
    }

    private void run(final Action action, final String failurePrefix) {
        host.net().execute(() -> {
            try {
                action.run();
            } catch (Exception e) {
                host.post(() -> TdToast.longShow(host.activity(),
                        failurePrefix + "：" + (e.getMessage() == null ? "" : e.getMessage())));
            }
        });
    }

    /** 小工具（与 MainActivity 里同名逻辑保持一致，避免重复解析）。 */
    private static final class Local {
        static String str(Object o, String def) {
            if (o == null) return def;
            String s = String.valueOf(o);
            return s.isEmpty() ? def : s;
        }

        static String join(String sep, String a, String b) {
            if (a == null || a.isEmpty()) return b == null ? "" : b;
            if (b == null || b.isEmpty()) return a;
            return a + sep + b;
        }
    }
}
