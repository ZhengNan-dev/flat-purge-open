package io.github.etaflat.purge;

/**
 * 宿主目标包名与数据路径绑定。
 * Hook 进程启动后由 HookEntry 按 lpparam.packageName 绑定，避免硬编码单包名。
 */
public final class TargetPkg {

    public static final String MODULE_PKG = "io.github.etaflat.purge";
    public static final String PKG_COEXIST = "io.github.mangi.eta.coexist";
    public static final String[] SUPPORTED = { PKG_COEXIST };

    public static final String SUBDIR = "eta-flat-purge";

    private static volatile String boundPkg = PKG_COEXIST;

    private TargetPkg() {}

    public static boolean isSupported(String pkg) {
        if (pkg == null) return false;
        for (String s : SUPPORTED) {
            if (s.equals(pkg)) return true;
        }
        return false;
    }

    public static void bindHookPackage(String pkg) {
        if (isSupported(pkg)) {
            boundPkg = pkg;
        }
    }

    public static String pkg() {
        return boundPkg;
    }

    public static String filesDir() {
        return "/data/data/" + boundPkg + "/files";
    }

    public static String dataDir() {
        return filesDir() + "/" + SUBDIR;
    }

    public static String skillsDir() {
        return filesDir() + "/skills";
    }
}
