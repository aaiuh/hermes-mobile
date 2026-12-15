/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 消息与字段的格式化工具（原 MainActivity 里的静态工具组）。
 *
 * 这些方法是纯函数：不碰视图、不碰网络、不依赖 Activity，所以从上帝类里搬出来，
 * 既能单测，也让 MainActivity 少背一层无关代码。
 */
final class ContentFormat {

    private ContentFormat() {}

    // ---------------- 通用取值 ----------------

    static String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }

    static double num(Object o) {
        return o instanceof Number ? ((Number) o).doubleValue() : 0;
    }

    /** 网关布尔字段：Number（0/1）、Boolean、"true" 都要认。 */
    static boolean boolOf(Object o) {
        if (o instanceof Boolean) return (Boolean) o;
        if (o instanceof Number) return ((Number) o).intValue() != 0;
        return "true".equalsIgnoreCase(String.valueOf(o));
    }

    /** 非空才拼接，避免 "a · " 这种尾巴。 */
    static String join(String sep, String a, String b) {
        if (a == null || a.isEmpty()) return b == null ? "" : b;
        if (b == null || b.isEmpty()) return a;
        return a + sep + b;
    }

    // ---------------- 时间 ----------------

    static String timeLabel(Object ts) {
        double d = num(ts);
        if (d <= 0) return "";
        long ms = (long) (d * 1000);
        if (ms < 1_000_000_000_000L) ms *= 1000;
        long delta = System.currentTimeMillis() - ms;
        if (delta < 60_000) return "刚刚";
        if (delta < 3_600_000) return (delta / 60_000) + " 分钟前";
        if (delta < 86_400_000L) return (delta / 3_600_000) + " 小时前";
        return new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(ms));
    }

    // ---------------- 来源显示名 ----------------

    /** 会话来源的显示名：侧栏里不要露出 weixin / tui 这种原始 source。 */
    static String sourceLabel(String src) {
        if (src == null) return "";
        switch (src) {
            case "weixin": return "微信";
            case "telegram": return "Telegram";
            case "discord": return "Discord";
            case "slack": return "Slack";
            case "matrix": return "Matrix";
            case "feishu": return "飞书";
            case "webapp": return "网页";
            case "gui": return "App";
            case "desktop": return "桌面";
            case "acp": return "ACP";
            case "gateway": return "网关";
            case "local": return "本机";
            case "tui": return "终端";
            case "cli": return "CLI";
            case "oneshot": return "单次";
            case "cron": return "定时";
            case "tool": return "工具";
            case "kanban": return "看板";
            case "subagent": return "子代理";
            default: return src;
        }
    }

    // ---------------- 消息内容 ----------------

    /** 内联图片：网关可能把图存成 data URI。 */
    static final Pattern DATA_URI_RE =
            Pattern.compile("data:image/[a-zA-Z0-9.+-]+;base64,[A-Za-z0-9+/=\\s]+");

    /** 降级留痕：提交 attachments 被拒后代码自己写进正文的路径标记。 */
    static final Pattern ATTACH_TAG_RE =
            Pattern.compile("\\[用户附图[:：]\\s*([^\\]]+)\\]");

    /**
     * 网关回写的图片说明（实测原文）：
     * `[The user sent an image but I couldn't quite see it this time (>_<)
     *   You can try looking at it yourself with vision_analyze using image_url: /path/x.png]`
     *
     * 这是内核在模型不支持视觉时插进用户消息里的提示，整段是给人看的**系统说明**，
     * 直接渲染就是一坨长英文 + 路径——用户反馈的「图片变成一大串字符」正是它。
     */
    static final Pattern IMAGE_NOTICE_RE = Pattern.compile(
            "\\[The user sent an image[^\\]]*?image_url:\\s*([^\\]\\s]+)\\]",
            Pattern.CASE_INSENSITIVE);

    /** 兜底：任何残留的 `image_url: /path` 片段。 */
    static final Pattern IMAGE_URL_TAG_RE = Pattern.compile(
            "image_url:\\s*/[^\\]\\s，,。;；]+");

    /**
     * 取消息正文（给人看的那部分）。
     *
     * 必须剥掉两类内容，否则刷新历史时会把它们当普通文字铺在聊天里：
     *  1. 内联图片 `data:image/xxx;base64,....`
     *  2. 降级留痕 `[用户附图: /path/to/x.png]`
     *
     * 图片本身走缩略图渲染，不进正文。
     */
    static String textOf(Object content) {
        String raw = textOfRaw(content);
        String s = DATA_URI_RE.matcher(raw).replaceAll("");
        s = IMAGE_NOTICE_RE.matcher(s).replaceAll("");
        s = ATTACH_TAG_RE.matcher(s).replaceAll("");
        s = IMAGE_URL_TAG_RE.matcher(s).replaceAll("");
        return s.trim();
    }

    /**
     * 正文里提到的**本机**图片路径（文件存在才返回）。
     *
     * 注意网关回写的 image_url 一般是**服务端路径**（/srv/hermes/...），
     * 手机根本访问不到，硬去解码只会刷 FileNotFoundException。
     * 这里只收本机可读的路径，服务端路径交给「按会话+正文找回本机副本」那条路。
     */
    static List<String> attachPathsOf(Object content) {
        List<String> out = new ArrayList<>();
        String raw = textOfRaw(content);
        Matcher m = ATTACH_TAG_RE.matcher(raw);
        while (m.find()) addLocalPath(out, m.group(1));
        Matcher n = IMAGE_NOTICE_RE.matcher(raw);
        while (n.find()) addLocalPath(out, n.group(1));
        return out;
    }

    /** 只把「本机确实能读到」的路径放进结果。 */
    private static void addLocalPath(List<String> out, String rawPath) {
        if (rawPath == null) return;
        String p = rawPath.trim();
        if (p.isEmpty() || out.contains(p)) return;
        try {
            if (new java.io.File(p).isFile()) out.add(p);
        } catch (Exception ignored) {
            // 路径异常直接跳过
        }
    }

    /** 原始正文（不剥图片）。 */
    static String textOfRaw(Object content) {
        if (content instanceof String) return (String) content;
        if (content instanceof List) {
            StringBuilder sb = new StringBuilder();
            for (Object part : (List<?>) content) {
                if (part instanceof Map) {
                    Object t = ((Map<?, ?>) part).get("text");
                    if (t != null) sb.append(t);
                } else if (part instanceof String) {
                    sb.append(part);
                }
            }
            return sb.toString();
        }
        return content == null ? "" : String.valueOf(content);
    }

    // ---------------- profile 显示名 ----------------

    /** Bot Mode 配置里的机器人名：profile.yaml 的 ui_meta['hermes-bots'].title（新版 WebApp 优先用它）。 */
    static String botMetaTitle(Map<String, Object> p) {
        if (p == null) return "";
        Object ui = p.get("ui_meta");
        if (!(ui instanceof Map)) return "";
        Object bots = ((Map<?, ?>) ui).get("hermes-bots");
        if (!(bots instanceof Map)) return "";
        Object t = ((Map<?, ?>) bots).get("title");
        return t == null ? "" : String.valueOf(t).trim();
    }

    /**
     * profile 的显示名：优先 ui_meta 的 Bot Mode 标题，其次 bot_title，再次 display_name / title，
     * 最后才退回 id。与新版 WebApp 的 agent 行取名顺序一致。
     *
     * 注意网关对 bot_title / title 常返回**空串**而不是 null，
     * 所以这里逐个跳过空值再往下找，否则侧栏机器人行会显示成空白。
     */
    static String profileDisplayName(List<Map<String, Object>> profiles, String id) {
        if (id == null || id.isEmpty()) return "";
        if (profiles != null) {
            for (Map<String, Object> p : profiles) {
                String pid = str(p.get("name"), str(p.get("id"), ""));
                if (!id.equals(pid)) continue;
                String d = botMetaTitle(p);
                if (d.isEmpty()) d = str(p.get("bot_title"), "");
                if (d.isEmpty()) d = str(p.get("display_name"), "");
                if (d.isEmpty()) d = str(p.get("title"), "");
                if (!d.isEmpty()) return d;
            }
        }
        return id;
    }

    // ---------------- 数值与推理内容 ----------------

    /**
     * 转 Long。网关有时把 generation 这类字段发成数字，有时发成字符串，
     * 甚至发成 "1.0"（JSON 数字被序列化成浮点）——三种都要认，否则世代比对会失败。
     */
    static Long longOf(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            String t = ((String) v).trim();
            if (t.isEmpty()) return null;
            try {
                return Long.parseLong(t);
            } catch (NumberFormatException ignored) {
                try {
                    return (long) Double.parseDouble(t);
                } catch (NumberFormatException ignored2) {
                    return null;
                }
            }
        }
        return null;
    }

    /** 取出消息里的思考过程文本（字段名有 reasoning / reasoning_content 两种）。 */
    static String reasoningOf(Object row) {
        if (!(row instanceof Map)) return "";
        Map<?, ?> m = (Map<?, ?>) row;
        Object v = m.get("reasoning");
        if (v == null) v = m.get("reasoning_content");
        if (v == null) return "";
        if (v instanceof Map) v = ((Map<?, ?>) v).get("text");
        String s = textOf(v);
        return s == null ? "" : s.trim();
    }

    /**
     * 把外部分享进来的文字并进输入框。
     *
     * 用户可能已经打了一半字，直接覆盖会让他白打，所以已有内容时用空格衔接。
     */
    static String mergeSharedText(String current, String shared) {
        if (shared == null) return current == null ? "" : current;
        String s = shared.trim();
        if (s.isEmpty()) return current == null ? "" : current;
        if (current == null || current.isEmpty()) return s;
        // 用户可能已经在末尾敲了空格，别再补一个变成双空格
        return current.endsWith(" ") ? current + s : current + " " + s;
    }

    // ---------------- 侧栏列表判定 ----------------

    /**
     * 是否有未读。
     *
     * 口径：最后活动时间晚于「最后已读水位」才算未读；last_read_at 为空表示从没读过，
     * 按服务端口径**不算**未读（否则老会话全部标红）。
     * 时间戳可能在 last_activity_at / last_active_at / last_active 三处，取最大。
     */
    static boolean isUnread(Map<String, Object> row) {
        if (row == null) return false;
        Object lr = row.get("last_read_at");
        if (lr == null) return false;
        double readAt = num(lr);
        if (readAt <= 0) return false;
        double lastActive = Math.max(num(row.get("last_activity_at")),
                Math.max(num(row.get("last_active_at")), num(row.get("last_active"))));
        return lastActive > readAt;
    }

    /** 会话分组标签：今天 / 昨天 / 更早。 */
    static String groupLabel(Map<String, Object> row) {
        double ts = num(row == null ? null
                : (row.containsKey("last_active_at") ? row.get("last_active_at") : row.get("last_active")));
        if (ts <= 0) return "更早";
        long ms = (long) (ts * 1000);
        if (ms < 1_000_000_000_000L) ms *= 1000;
        java.util.Calendar now = java.util.Calendar.getInstance();
        java.util.Calendar then = java.util.Calendar.getInstance();
        then.setTimeInMillis(ms);
        if (sameDay(now, then)) return "今天";
        now.add(java.util.Calendar.DAY_OF_YEAR, -1);
        if (sameDay(now, then)) return "昨天";
        return "更早";
    }

    private static boolean sameDay(java.util.Calendar a, java.util.Calendar b) {
        return a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR)
                && a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR);
    }

    /** 把 Object 当 List<Object> 用，避免到处强转。 */
    static List<Object> listOf(Object o) {
        if (o instanceof List) {
            List<Object> out = new ArrayList<>();
            for (Object v : (List<?>) o) out.add(v);
            return out;
        }
        return new ArrayList<>();
    }
}
