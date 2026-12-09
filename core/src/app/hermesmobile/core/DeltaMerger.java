package app.hermesmobile.core;

/**
 * 流式增量归一化。
 *
 * 网关在不同情况下会发两种形态的 delta：
 *   1) 真增量：只含新增片段（"你好" → "，世界"）
 *   2) 累计快照：每次带「目前为止的全部文本」（"你好"，"你好，世界"）
 * 重连/重新订阅时还会把整段重放一次。
 *
 * 客户端如果一律 append，就会看到整段文字重复两遍、三遍。
 *
 * 做法：不猜内容，而是**识别流形态**——
 *   第二次收到以当前全文开头的片段，就锁定「累计模式」，之后一律整体替换；
 *   否则按「增量模式」追加，只丢弃明显是重放的等长整段（≥12 字）。
 * 这样一个实例只服务一条消息/一段思考，模式锁定后行为稳定，也不会误删真实重复（「好的好的」）。
 */
public final class DeltaMerger {

    private static final int MODE_UNKNOWN = 0;
    private static final int MODE_INCREMENTAL = 1;
    private static final int MODE_CUMULATIVE = 2;

    /** 整段重放的最小长度：太短（如「好的」）更可能是真实重复，不猜。 */
    private static final int REPLAY_MIN = 4;
    /** 尾部重放的最小长度：长尾几乎不可能是真实重复。 */
    private static final int TAIL_REPLAY_MIN = 8;

    private final StringBuilder buf = new StringBuilder();
    private int mode = MODE_UNKNOWN;

    public void reset() {
        buf.setLength(0);
        mode = MODE_UNKNOWN;
    }

    public String text() {
        return buf.toString();
    }

    /** 喂入一个片段，返回合并后的全文。 */
    public String apply(String delta) {
        if (delta == null || delta.isEmpty()) return text();

        if (buf.length() == 0) {
            buf.append(delta);
            return text();
        }

        String cur = buf.toString();

        if (mode == MODE_CUMULATIVE) {
            if (delta.equals(cur)) return cur;                                  // 同一快照重放
            if (delta.length() > cur.length() && delta.startsWith(cur)) {       // 新快照
                buf.setLength(0);
                buf.append(delta);
                return text();
            }
            // 快照模式下的异常片段：仍按增量处理，避免丢内容
            buf.append(delta);
            return text();
        }

        boolean looksCumulative = delta.length() > cur.length() && delta.startsWith(cur);
        if (mode == MODE_UNKNOWN) {
            mode = looksCumulative ? MODE_CUMULATIVE : MODE_INCREMENTAL;
            if (looksCumulative) {
                buf.setLength(0);
                buf.append(delta);
                return text();
            }
        } else if (looksCumulative) {
            mode = MODE_CUMULATIVE;      // 中途切成快照流，同样整体替换
            buf.setLength(0);
            buf.append(delta);
            return text();
        }

        // 增量模式：丢弃「整条重放」与「长尾重放」
        if (delta.length() >= REPLAY_MIN && delta.equals(cur)) return cur;
        if (delta.length() >= TAIL_REPLAY_MIN && cur.endsWith(delta)) return cur;

        buf.append(delta);
        return text();
    }

    /** 当前是否按累计快照处理（便于日志/自检）。 */
    public boolean isCumulative() {
        return mode == MODE_CUMULATIVE;
    }
}
