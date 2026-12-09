import app.hermesmobile.core.DeltaMerger;

/** DeltaMerger 行为测试：真增量、累计快照、整段重放、短重复保留。 */
public class DeltaMergerTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void eq(String name, String expect, String actual) {
        if (expect.equals(actual)) {
            pass++;
            System.out.println("PASS " + name);
        } else {
            fail++;
            System.out.println("FAIL " + name + "\n  expect: " + expect + "\n  actual: " + actual);
        }
    }

    private static String run(String... deltas) {
        DeltaMerger m = new DeltaMerger();
        String out = "";
        for (String d : deltas) out = m.apply(d);
        return out;
    }

    public static void main(String[] args) {
        eq("增量拼接", "你好，世界", run("你好", "，", "世界"));
        eq("累计快照", "你好，世界", run("你好", "你好，世界"));
        eq("累计快照三次", "你好，世界", run("你好", "你好，世界", "你好，世界", "你好，世界"));
        eq("整段重放", "你好，世界", run("你好", "，世界", "你好，世界"));

        String body = "三个问题我都查到了原因，先说结论再改";
        eq("尾部重放", body, run(body.substring(0, 10), body.substring(10), body));

        // 真实重复必须保留：短文本
        eq("短重复保留", "好的好的", run("好的", "好的"));
        // 真实重复必须保留：长文本里相同词出现两次
        eq("词内重复保留", "这个方案方案可行", run("这个方案", "方案可行"));

        eq("思考混合", "先看代码再看日志", run("先看", "代码", "先看代码", "再看日志"));
        eq("空片段", "abc", run("abc", "", null));

        // 模式锁定后可查询
        DeltaMerger cum = new DeltaMerger();
        cum.apply("a");
        cum.apply("ab");
        eq("识别累计模式", "true", String.valueOf(cum.isCumulative()));

        DeltaMerger inc = new DeltaMerger();
        inc.apply("hello ");
        inc.apply("world");
        eq("识别增量模式", "false", String.valueOf(inc.isCumulative()));

        System.out.println();
        System.out.println("通过 " + pass + " 项，失败 " + fail + " 项");
        if (fail > 0) System.exit(1);
    }
}
