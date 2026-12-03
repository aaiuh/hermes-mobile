/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (C) 2026 aaiuh
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版（GPL-3.0）
 * 的条款重新发布和/或修改它，许可证全文见项目根目录 LICENSE 文件。
 * 本程序不提供任何担保，详见许可证。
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

/** 把 MdParse 的解析结果套成 Android span（纯展示层，逻辑都在 MdParse 里、可 JVM 单测）。 */
public final class Md {

    private static final int FLAG = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
    private static final int LINK_COLOR = 0xFF9B8CFF;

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
                    b.setSpan(new ForegroundColorSpan(0xFF4A4D57), a, e, FLAG);
                    break;
                case MdParse.LINK:
                    if (s.extra != null && !s.extra.isEmpty()) {
                        // 点击打开浏览器；长按复制由 LinkTouch 处理
                        b.setSpan(new android.text.style.URLSpan(s.extra), a, e, FLAG);
                    }
                    b.setSpan(new ForegroundColorSpan(LINK_COLOR), a, e, FLAG);
                    b.setSpan(new UnderlineSpan(), a, e, FLAG);
                    break;
                default:
                    break;
            }
        }
        return b;
    }
}
