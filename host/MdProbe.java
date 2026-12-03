/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
 */
import app.hermesmobile.core.MdParse;

import java.util.List;

/** Markdown 解析自测：打印显示文本 + 每个 span 命中的片段。 */
public final class MdProbe {

    private static String kindName(int k) {
        switch (k) {
            case MdParse.BOLD: return "BOLD";
            case MdParse.ITALIC: return "ITALIC";
            case MdParse.STRIKE: return "STRIKE";
            case MdParse.CODE: return "CODE";
            case MdParse.CODEBLOCK: return "CODEBLOCK";
            case MdParse.HEADING: return "H";
            case MdParse.QUOTE: return "QUOTE";
            case MdParse.BULLET: return "BULLET";
            case MdParse.HR: return "HR";
            case MdParse.LINK: return "LINK";
            default: return "?" + k;
        }
    }

    private static void show(String title, String md) {
        MdParse.Result r = MdParse.parse(md);
        System.out.println("=== " + title + " ===");
        System.out.println("text: 《" + r.text.replace("\n", "\\n") + "》");
        List<MdParse.Span> spans = r.spans;
        for (MdParse.Span s : spans) {
            int a = Math.max(0, Math.min(s.start, r.text.length()));
            int b = Math.max(a, Math.min(s.end, r.text.length()));
            String frag = r.text.substring(a, b).replace("\n", "\\n");
            System.out.println("  " + kindName(s.kind) + (s.kind == MdParse.HEADING ? s.level : "")
                    + (s.extra != null ? "(" + s.extra + ")" : "")
                    + " [" + s.start + "," + s.end + "] 「" + frag + "」");
        }
        System.out.println();
    }

    public static void main(String[] args) {
        show("粗体+行内代码+斜体",
                "**思路**：先算 17×23=391，再 `echo $((17*23*4))` 复核，*顺便* 说下 __重点__。");
        show("标题+列表",
                "# 方案\n\n- 第一点 **粗**\n- 第二点 `code`\n  - 嵌套\n\n1. 第一步\n2. 第二步");
        show("代码块",
                "示例：\n```bash\nls -la\nrm -rf /tmp/x\n```\n结束");
        show("引用+分隔线+链接",
                "> 这是一句引用\n\n---\n\n看 [文档](https://example.com/a) 或 https://x.com/y 都行");
        show("流式未闭合（不能吞字）",
                "正在写 **还没闭合的粗体和 `半个代码 以及 [半个链接");
        show("删除线+空行",
                "~~废弃~~ 保留\n\n\n完毕");
    }
}
