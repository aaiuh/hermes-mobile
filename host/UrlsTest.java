import app.hermesmobile.core.Urls;

/** URL 默认协议的回归测试：私网走 http，公网走 https。 */
public class UrlsTest {
    private static int pass, fail;

    private static void check(String raw, String expect) {
        String got = Urls.withScheme(raw);
        if (expect.equals(got)) {
            pass++;
            System.out.println("PASS " + raw + " -> " + got);
        } else {
            fail++;
            System.out.println("FAIL " + raw + " -> " + got + " (expect " + expect + ")");
        }
    }

    public static void main(String[] args) {
        check("10.0.0.5:9120", "http://10.0.0.5:9120");
        check("10.0.0.5:9120", "http://10.0.0.5:9120");
        check("172.16.0.9:9120", "http://172.16.0.9:9120");
        check("localhost:9120", "http://localhost:9120");
        check("nas.local:9120", "http://nas.local:9120");
        check("example.com", "https://example.com");
        check("example.com/hermes-agent", "https://example.com/hermes-agent");
        check("http://10.0.0.5:9120", "http://10.0.0.5:9120");
        check("https://example.com/hermes-agent", "https://example.com/hermes-agent");
        System.out.println();
        System.out.println("通过 " + pass + " 项，失败 " + fail + " 项");
        if (fail > 0) System.exit(1);
    }
}
