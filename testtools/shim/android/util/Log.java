package android.util;

/**
 * 纯 JVM 测试用的 {@code android.util.Log} 替身。
 *
 * <p>引擎实现（{@code PikafishEngine} / {@code RapfiEngine} / {@code EngineProcess}）会调用
 * {@code android.util.Log}，而本机无法运行 Gradle 单元测试（测试 Worker 起不来，
 * 见 docs/build-environment.md §4），只能在纯 JVM 下编译这些类。
 * 本文件<b>仅</b>在 {@code testtools} 的编译单元里参与，且明确排在源码目录<b>之后</b>，
 * 因此绝不会进入 APK。
 *
 * <p>输出到 stderr 以便测试日志里能看到引擎诊断，但不参与任何断言。
 */
public final class Log {

    public static int d(String tag, String msg) {
        System.err.println("D/" + tag + ": " + msg);
        return 0;
    }

    public static int d(String tag, String msg, Throwable tr) {
        System.err.println("D/" + tag + ": " + msg);
        if (tr != null) {
            tr.printStackTrace();
        }
        return 0;
    }

    public static int i(String tag, String msg) {
        System.err.println("I/" + tag + ": " + msg);
        return 0;
    }

    public static int i(String tag, String msg, Throwable tr) {
        System.err.println("I/" + tag + ": " + msg);
        if (tr != null) {
            tr.printStackTrace();
        }
        return 0;
    }

    public static int w(String tag, String msg) {
        System.err.println("W/" + tag + ": " + msg);
        return 0;
    }

    public static int w(String tag, String msg, Throwable tr) {
        System.err.println("W/" + tag + ": " + msg);
        if (tr != null) {
            tr.printStackTrace();
        }
        return 0;
    }

    public static int e(String tag, String msg) {
        System.err.println("E/" + tag + ": " + msg);
        return 0;
    }

    public static int e(String tag, String msg, Throwable tr) {
        System.err.println("E/" + tag + ": " + msg);
        if (tr != null) {
            tr.printStackTrace();
        }
        return 0;
    }

    private Log() {
    }
}
