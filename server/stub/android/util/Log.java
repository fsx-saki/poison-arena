package android.util;

/** 服务器端替身：让 GameServer 可以在普通 JVM 上跑（安卓的 Log 依赖不参与逻辑）。 */
public final class Log {
    public static int i(String tag, String msg) {
        System.out.println("[I/" + tag + "] " + msg);
        return 0;
    }

    public static int w(String tag, String msg) {
        System.out.println("[W/" + tag + "] " + msg);
        return 0;
    }

    public static int e(String tag, String msg) {
        System.err.println("[E/" + tag + "] " + msg);
        return 0;
    }

    public static int d(String tag, String msg) {
        return 0;
    }

    public static String getStackTraceString(Throwable t) {
        return String.valueOf(t);
    }
}
