/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
 */
package app.hermesmobile.core;

import java.util.ArrayList;
import java.util.List;

/**
 * 极简 Markdown 解析（纯 Java，无 Android 依赖，可在 JVM 上单测）。
 *
 * 只认聊天里真会出现的语法：粗体/斜体/删除线/行内代码/围栏代码块/标题/无序列表/有序列表/引用/分隔线/链接。
 * 产出「显示文本 + span 列表」，Android 侧 {app.hermesmobile.Md} 再把 kind 转成真正的 Span。
 *
 * 流式安全：未闭合的 ** 或 ` 当普通字符处理，绝不吞字、不抛异常。
 */
public final class MdParse {

    public static final int BOLD = 1;
    public static final int ITALIC = 2;
    public static final int STRIKE = 3;
    public static final int CODE = 4;        // 行内代码
    public static final int CODEBLOCK = 5;   // 围栏代码块
    public static final int HEADING = 6;     // extra=null, level=1..6
    public static final int QUOTE = 7;
    public static final int BULLET = 8;      // 整行（含缩进）
    public static final int HR = 9;
    public static final int LINK = 10;       // extra=URL

    public static final class Span {
        public final int kind;
        public final int start;
        public final int end;
        public final int level;
        public final String extra;

        Span(int kind, int start, int end, int level, String extra) {
            this.kind = kind;
            this.start = start;
            this.end = end;
            this.level = level;
            this.extra = extra;
        }
    }

    public static final class Result {
        public final String text;
        public final List<Span> spans;

        Result(String text, List<Span> spans) {
            this.text = text;
            this.spans = spans;
        }
    }

    public static Result parse(String md) {
        StringBuilder out = new StringBuilder(md == null ? 0 : md.length() + 32);
        List<Span> spans = new ArrayList<>();
        if (md == null || md.isEmpty()) return new Result("", spans);

        String[] lines = md.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.trim();

            // 围栏代码块
            if (trimmed.startsWith("```")) {
                i++;
                int start = out.length();
                boolean closed = false;
                while (i < lines.length) {
                    if (lines[i].trim().startsWith("```")) {
                        closed = true;
                        i++;
                        break;
                    }
                    out.append(lines[i]);
                    i++;
                    if (i < lines.length) out.append('\n');
                }
                i--; // 外层 for 会再 +1
                if (closed && out.length() > start) spans.add(new Span(CODEBLOCK, start, out.length(), 0, null));
                else if (out.length() > start) spans.add(new Span(CODEBLOCK, start, out.length(), 0, null));
                out.append('\n');
                continue;
            }

            // 分隔线
            if (trimmed.length() >= 3 && isRule(trimmed)) {
                int start = out.length();
                out.append("────────────────");
                spans.add(new Span(HR, start, out.length(), 0, null));
                out.append('\n');
                continue;
            }

            // 标题
            int hashes = 0;
            while (hashes < trimmed.length() && trimmed.charAt(hashes) == '#') hashes++;
            if (hashes >= 1 && hashes <= 6 && hashes < trimmed.length()
                    && trimmed.charAt(hashes) == ' ') {
                String body = trimmed.substring(hashes + 1).trim();
                int start = out.length();
                inline(body, out, spans);
                if (out.length() > start) spans.add(new Span(HEADING, start, out.length(), hashes, null));
                out.append('\n');
                continue;
            }

            // 无序列表
            String bullet = listPrefix(trimmed, "- ");
            if (bullet == null) bullet = listPrefix(trimmed, "* ");
            if (bullet == null) bullet = listPrefix(trimmed, "+ ");
            if (bullet != null) {
                int indent = indentOf(line);
                int start = out.length();
                for (int k = 0; k < indent; k++) out.append("    ");
                out.append("• ");
                inline(bullet, out, spans);
                spans.add(new Span(BULLET, start, out.length(), indent, null));
                out.append('\n');
                continue;
            }

            // 有序列表
            int numEnd = orderedNumberEnd(trimmed);
            if (numEnd > 0) {
                int indent = indentOf(line);
                int start = out.length();
                for (int k = 0; k < indent; k++) out.append("    ");
                out.append(trimmed, 0, numEnd).append(". ");
                // numEnd 指向分隔符（. 或 )），正文从分隔符 + 空格之后开始
                inline(trimmed.substring(numEnd + 2).trim(), out, spans);
                spans.add(new Span(BULLET, start, out.length(), indent, null));
                out.append('\n');
                continue;
            }

            // 引用
            if (trimmed.startsWith(">")) {
                String body = trimmed.substring(1);
                if (body.startsWith(" ")) body = body.substring(1);
                int start = out.length();
                inline(body, out, spans);
                if (out.length() > start) spans.add(new Span(QUOTE, start, out.length(), 0, null));
                out.append('\n');
                continue;
            }

            inline(line, out, spans);
            out.append('\n');
        }

        // 去掉末尾多余换行（聊天气泡不需要）
        int len = out.length();
        while (len > 0 && out.charAt(len - 1) == '\n') len--;
        return new Result(out.substring(0, len), spans);
    }

    private static boolean isRule(String t) {
        char c = t.charAt(0);
        if (c != '-' && c != '*' && c != '_') return false;
        for (int i = 0; i < t.length(); i++) {
            if (t.charAt(i) != c) return false;
        }
        return true;
    }

    private static String listPrefix(String t, String marker) {
        if (!t.startsWith(marker)) return null;
        return t.substring(marker.length()).trim();
    }

    /** 返回有序列表数字后的下标（不含分隔符），不是有序列表返回 -1。 */
    private static int orderedNumberEnd(String t) {
        int i = 0;
        while (i < t.length() && t.charAt(i) >= '0' && t.charAt(i) <= '9') i++;
        if (i == 0 || i > 9) return -1;
        if (i >= t.length()) return -1;
        char sep = t.charAt(i);
        if (sep != '.' && sep != ')') return -1;
        if (i + 1 >= t.length() || t.charAt(i + 1) != ' ') return -1;
        return i;
    }

    private static int indentOf(String line) {
        int n = 0;
        while (n < line.length() && line.charAt(n) == ' ') n++;
        return n / 2;
    }

    /** 行内语法：`code` **粗** *斜* __粗__ _斜_ ~~删~~ [文字](url) 裸链接。 */
    private static void inline(String s, StringBuilder out, List<Span> spans) {
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);

            if (c == '`') {
                int close = s.indexOf('`', i + 1);
                if (close > i + 1) {
                    int start = out.length();
                    out.append(s, i + 1, close);
                    spans.add(new Span(CODE, start, out.length(), 0, null));
                    i = close + 1;
                    continue;
                }
            }

            if (c == '*' && i + 1 < s.length() && s.charAt(i + 1) == '*') {
                int close = s.indexOf("**", i + 2);
                if (close > i + 2) {
                    int start = out.length();
                    inline(s.substring(i + 2, close), out, spans);
                    if (out.length() > start) spans.add(new Span(BOLD, start, out.length(), 0, null));
                    i = close + 2;
                    continue;
                }
            }

            if (c == '_' && i + 1 < s.length() && s.charAt(i + 1) == '_') {
                int close = s.indexOf("__", i + 2);
                if (close > i + 2) {
                    int start = out.length();
                    inline(s.substring(i + 2, close), out, spans);
                    if (out.length() > start) spans.add(new Span(BOLD, start, out.length(), 0, null));
                    i = close + 2;
                    continue;
                }
            }

            if (c == '~' && i + 1 < s.length() && s.charAt(i + 1) == '~') {
                int close = s.indexOf("~~", i + 2);
                if (close > i + 2) {
                    int start = out.length();
                    out.append(s, i + 2, close);
                    spans.add(new Span(STRIKE, start, out.length(), 0, null));
                    i = close + 2;
                    continue;
                }
            }

            if (c == '*') {
                int close = s.indexOf('*', i + 1);
                if (close > i + 1) {
                    int start = out.length();
                    inline(s.substring(i + 1, close), out, spans);
                    if (out.length() > start) spans.add(new Span(ITALIC, start, out.length(), 0, null));
                    i = close + 1;
                    continue;
                }
            }

            if (c == '_') {
                int close = s.indexOf('_', i + 1);
                if (close > i + 1) {
                    int start = out.length();
                    inline(s.substring(i + 1, close), out, spans);
                    if (out.length() > start) spans.add(new Span(ITALIC, start, out.length(), 0, null));
                    i = close + 1;
                    continue;
                }
            }

            if (c == '[') {
                int rb = s.indexOf(']', i + 1);
                if (rb > i && rb + 1 < s.length() && s.charAt(rb + 1) == '(') {
                    int rp = s.indexOf(')', rb + 2);
                    if (rp > rb + 2) {
                        String text = s.substring(i + 1, rb);
                        String url = s.substring(rb + 2, rp);
                        int start = out.length();
                        inline(text, out, spans);
                        if (out.length() > start) spans.add(new Span(LINK, start, out.length(), 0, url));
                        i = rp + 1;
                        continue;
                    }
                }
            }

            if ((c == 'h') && (s.startsWith("http://", i) || s.startsWith("https://", i))) {
                int end = i;
                while (end < s.length() && !Character.isWhitespace(s.charAt(end))) end++;
                int start = out.length();
                out.append(s, i, end);
                spans.add(new Span(LINK, start, out.length(), 0, s.substring(i, end)));
                i = end;
                continue;
            }

            out.append(c);
            i++;
        }
    }
}
