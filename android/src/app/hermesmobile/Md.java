/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.QuoteSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.ClickableSpan;
import android.text.style.UnderlineSpan;

import app.hermesmobile.core.MdParse;

import java.util.ArrayList;

/** 把 MdParse 的解析结果套成 Android span（纯展示层，逻辑都在 MdParse 里、可 JVM 单测）。 */
public final class Md {

    private static final int FLAG = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;

    /** 点击代码块 / 链接时的复制回调（由宿主接到剪贴板 + 提示）。 */
    public interface CopySink {
        void copy(String text, String what);
    }

    public static CharSequence render(String src, int muted, int codeBg, float dpUnit) {
        return render(src, muted, codeBg, dpUnit, null);
    }

    public static CharSequence render(String src, int muted, int codeBg, float dpUnit,
                                     final CopySink sink) {
        MdParse.Result r = MdParse.parse(src);
        SpannableStringBuilder b = new SpannableStringBuilder(r.text);
        for (MdParse.Span s : r.spans) {
            int a = Math.max(0, Math.min(s.start, b.length()));
            int e = Math.max(a, Math.min(s.end, b.length()));
            if (e <= a) continue;
            switch (s.kind) {
                case MdParse.BOLD:
                    b.setSpan(new StyleSpan(Typeface.BOLD), a, e, FLAG);
                    break;
                case MdParse.ITALIC:
                    b.setSpan(new StyleSpan(Typeface.ITALIC), a, e, FLAG);
                    break;
                case MdParse.STRIKE:
                    b.setSpan(new StrikethroughSpan(), a, e, FLAG);
                    break;
                case MdParse.CODE:
                    b.setSpan(new TypefaceSpan("monospace"), a, e, FLAG);
                    b.setSpan(new BackgroundColorSpan(codeBg), a, e, FLAG);
                    b.setSpan(new RelativeSizeSpan(0.94f), a, e, FLAG);
                    break;
                case MdParse.CODEBLOCK: {
                    b.setSpan(new TypefaceSpan("monospace"), a, e, FLAG);
                    b.setSpan(new BackgroundColorSpan(codeBg), a, e, FLAG);
                    b.setSpan(new RelativeSizeSpan(0.90f), a, e, FLAG);
                    b.setSpan(new LeadingMarginSpan.Standard((int) (4 * dpUnit)), a, e, FLAG);
                    if (sink != null) {
                        final String code = b.subSequence(a, e).toString();
                        b.setSpan(new ClickableSpan() {
                            @Override
                            public void onClick(android.view.View w) {
                                sink.copy(code, "代码已复制");
                            }
                        }, a, e, FLAG);
                    }
                    break;
                }
                case MdParse.HEADING: {
                    float size = s.level <= 1 ? 1.34f : (s.level == 2 ? 1.20f : 1.10f);
                    b.setSpan(new RelativeSizeSpan(size), a, e, FLAG);
                    b.setSpan(new StyleSpan(Typeface.BOLD), a, e, FLAG);
                    break;
                }
                case MdParse.QUOTE:
                    b.setSpan(new QuoteSpan(), a, e, FLAG);
                    b.setSpan(new ForegroundColorSpan(muted), a, e, FLAG);
                    b.setSpan(new StyleSpan(Typeface.ITALIC), a, e, FLAG);
                    break;
                case MdParse.BULLET: {
                    int extra = (int) (8 * dpUnit) + s.level * (int) (12 * dpUnit);
                    b.setSpan(new LeadingMarginSpan.Standard(extra, extra), a, e, FLAG);
                    break;
                }
                case MdParse.HR:
                    b.setSpan(new ForegroundColorSpan(TdUi.DIVIDER), a, e, FLAG);
                    break;
                case MdParse.LINK:
                    if (s.extra != null && !s.extra.isEmpty()) {
                        // 点击打开浏览器；长按复制由 LinkTouch 处理
                        b.setSpan(new android.text.style.URLSpan(s.extra), a, e, FLAG);
                    }
                    b.setSpan(new ForegroundColorSpan(TdUi.LINK), a, e, FLAG);
                    b.setSpan(new UnderlineSpan(), a, e, FLAG);
                    break;
                default:
                    break;
            }
        }
        return b;
    }

    /** 渲染前的轻量规整：任务列表转成勾选符号，表格转成对齐的等宽块（MdParse 不认表格语法）。 */
    public static String prettify(String md) {
        if (md == null || md.isEmpty()) return "";
        String s = md
                .replaceAll("(?m)^(\\s*)[-*+]\\s+\\[ \\]\\s+", "$1☐ ")
                .replaceAll("(?m)^(\\s*)[-*+]\\s+\\[([xX])\\]\\s+", "$1☑ ");
        if (s.indexOf('|') < 0) return s;

        String[] lines = s.split("\n", -1);
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < lines.length) {
            String line = lines[i];
            if (line.trim().startsWith("|") && line.indexOf('|', line.indexOf('|') + 1) > 0) {
                java.util.List<String> rows = new ArrayList<>();
                while (i < lines.length && lines[i].trim().startsWith("|")) {
                    rows.add(lines[i].trim());
                    i++;
                }
                java.util.List<String[]> cells = new ArrayList<>();
                for (String r : rows) {
                    String body = r;
                    if (body.startsWith("|")) body = body.substring(1);
                    if (body.endsWith("|")) body = body.substring(0, body.length() - 1);
                    String[] cols = body.split("\\|", -1);
                    boolean sep = true;
                    for (String c2 : cols) {
                        if (!c2.trim().matches(":?-{2,}:?")) {
                            sep = false;
                            break;
                        }
                    }
                    if (sep) continue;
                    for (int k = 0; k < cols.length; k++) cols[k] = cols[k].trim();
                    cells.add(cols);
                }
                if (!cells.isEmpty()) {
                    String[] head = null;
                    java.util.List<String[]> body = new ArrayList<>();
                    boolean firstIsHeader = true;
                    for (String[] c2 : cells) {
                        if (head == null && firstIsHeader) { head = c2; firstIsHeader = false; continue; }
                        body.add(c2);
                    }
                    if (head == null) { head = new String[0]; body = cells; }
                    for (String[] c2 : body) {
                        String title = c2.length > 0 ? c2[0].trim() : "";
                        if (!title.isEmpty()) out.append("**").append(title).append("**\n");
                        for (int k = 1; k < c2.length; k++) {
                            String key = k < head.length ? head[k].trim() : "";
                            String val = c2[k].trim();
                            if (val.isEmpty()) continue;
                            out.append("· ").append(key.isEmpty() ? "" : key + "：").append(val).append("\n");
                        }
                        out.append("\n");
                    }
                }
                continue;
            }
            out.append(line).append('\n');
            i++;
        }
        return out.toString();
    }

}
