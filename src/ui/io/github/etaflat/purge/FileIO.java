package io.github.etaflat.purge;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 文件 IO 与目标宿主包名统一封装（锁定 Eta Flat：io.github.mangi.eta.coexist）：
 * - 在宿主进程内：直接 Java 文件 IO（免 su）
 * - 在独立模块进程内：su + nsenter 兜底并修正属主
 */
public final class FileIO {

    public static final String MODULE_PKG = "io.github.etaflat.purge";
    public static final String TARGET_PKG = "io.github.mangi.eta.coexist";
    public static final String SUBDIR = "eta-flat-purge";

    private static final int BAK_KEEP = 3;

    public static volatile String lastWriteError = null;

    private FileIO() {}

    public static boolean isInEtaProcess(Context ctx) {
        try {
            return TARGET_PKG.equals(ctx.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isPkgInstalled(Context ctx, String pkg) {
        try {
            ctx.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    public static String targetPkg(Context ctx) {
        return TARGET_PKG;
    }

    public static String targetLabel(String pkg) {
        return "Eta Flat";
    }

    public static String dataDir(Context ctx) {
        return "/data/data/" + targetPkg(ctx) + "/files/" + SUBDIR;
    }

    public static String skillsDir(Context ctx) {
        return "/data/data/" + targetPkg(ctx) + "/files/skills";
    }

    public static String shellQuote(String s) {
        if (s == null) return "''";
        return "'" + s.replace("'", "'\"'\"'") + "'";
    }

    // ============ 同步/异步读写 ============

    public static String readFileSync(Context ctx, String fileName) {
        String path = dataDir(ctx) + "/" + fileName;
        String direct = readFileDirect(path);
        if (direct != null) return direct;
        if (isInEtaProcess(ctx)) return null;
        return readFileSu(path);
    }

    private static String readFileDirect(String path) {
        FileInputStream in = null;
        try {
            File f = new File(path);
            if (!f.isFile()) return null;
            long len = f.length();
            if (len < 0 || len > 10485760) return null;
            in = new FileInputStream(f);
            byte[] buf = new byte[(int) len];
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n < 0) break;
                off += n;
            }
            return new String(buf, 0, off, "UTF-8");
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    private static String readFileSu(String path) {
        try {
            SuResult r = suSync("/system/bin/cat " + shellQuote(path));
            if (r == null || r.code != 0) {
                r = suSync("nsenter -t 1 -m -- /system/bin/cat " + shellQuote(path));
            }
            return (r != null && r.code == 0) ? r.out : null;
        } catch (Throwable t) {
            return null;
        }
    }

    public interface ReadCallback {
        void onResult(String content, boolean success);
    }

    public static void readFileAsync(final Context ctx, final String fileName, final ReadCallback callback) {
        new Thread(new Runnable() {
            @Override public void run() {
                final String content = readFileSync(ctx, fileName);
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override public void run() {
                        callback.onResult(content, content != null);
                    }
                });
            }
        }).start();
    }

    public static void backup(Context ctx, String fileName) {
        try {
            String content = readFileSync(ctx, fileName);
            if (content == null || content.length() == 0) return;
            String stamp = new SimpleDateFormat("yyMMdd-HHmm", Locale.ROOT).format(new Date());
            writeFileSync(ctx, fileName + ".bak-" + stamp, content);
            pruneBackups(ctx, fileName);
        } catch (Throwable ignored) {}
    }

    private static void pruneBackups(Context ctx, String fileName) {
        String dirPath = dataDir(ctx);
        String prefix = fileName + ".bak-";
        try {
            if (isInEtaProcess(ctx)) {
                File dir = new File(dirPath);
                String[] names = dir.list();
                if (names == null) return;
                List<String> mine = new ArrayList<String>();
                for (String n : names) {
                    if (n.startsWith(prefix) && n.matches(".*\\.bak-\\d{6}-\\d{4}$")) mine.add(n);
                }
                Collections.sort(mine);
                for (int i = 0; i < mine.size() - BAK_KEEP; i++) {
                    new File(dir, mine.get(i)).delete();
                }
                return;
            }
            suSync("ls -1 " + shellQuote(dirPath) + "/" + shellQuote(prefix) + "* 2>/dev/null | sort | head -n -"
                    + BAK_KEEP + " | xargs -r rm -f");
        } catch (Throwable ignored) {}
    }

    public static String tailFile(Context ctx, String fileName, int lines) {
        String path = dataDir(ctx) + "/" + fileName;
        try {
            if (!isInEtaProcess(ctx)) {
                SuResult r = suSync("tail -n " + lines + " " + shellQuote(path) + " 2>/dev/null");
                if (r != null && r.code == 0 && r.out != null && r.out.length() > 0) return r.out;
            }
        } catch (Throwable ignored) {}
        return tailDirect(path, lines);
    }

    private static String tailDirect(String path, int lines) {
        RandomAccessFile raf = null;
        try {
            File f = new File(path);
            if (!f.isFile()) return null;
            long len = f.length();
            if (len <= 0) return "";
            int cap = (int) Math.min(len, 512 * 1024);
            raf = new RandomAccessFile(f, "r");
            raf.seek(len - cap);
            byte[] buf = new byte[cap];
            raf.readFully(buf);
            String all = new String(buf, "UTF-8");
            String[] parts = all.split("\n");
            int start = Math.max(0, parts.length - lines);
            if (cap < len && start > 0) start++;
            StringBuilder sb = new StringBuilder();
            for (int i = start; i < parts.length; i++) {
                sb.append(parts[i]).append('\n');
            }
            return sb.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            if (raf != null) try { raf.close(); } catch (Throwable ignored) {}
        }
    }

    public static boolean writeFileSync(Context ctx, String fileName, String content) {
        lastWriteError = null;
        String path = dataDir(ctx) + "/" + fileName;
        if (isInEtaProcess(ctx)) {
            return writeFileDirect(path, content);
        }
        return writeFileSu(ctx, targetPkg(ctx), path, content);
    }

    public static boolean fileExistsSync(Context ctx, String fileName) {
        String path = dataDir(ctx) + "/" + fileName;
        try {
            if (new File(path).isFile()) return true;
        } catch (Throwable ignored) {}
        if (isInEtaProcess(ctx)) return false;
        SuResult r = suSync("[ -f " + shellQuote(path) + " ]");
        if (r != null && r.code == 0) return true;
        SuResult r2 = suSync("nsenter -t 1 -m -- /system/bin/test -f " + shellQuote(path));
        return r2 != null && r2.code == 0;
    }

    public static String readSkillFileSync(Context ctx, String relPath) {
        String path = skillsDir(ctx) + "/" + relPath;
        String direct = readFileDirect(path);
        if (direct != null) return direct;
        if (isInEtaProcess(ctx)) return null;
        return readFileSu(path);
    }

    public static boolean writeSkillFileSync(Context ctx, String relPath, String content) {
        lastWriteError = null;
        String path = skillsDir(ctx) + "/" + relPath;
        if (isInEtaProcess(ctx)) {
            return writeFileDirect(path, content);
        }
        return writeFileSu(ctx, targetPkg(ctx), path, content);
    }

    private static boolean writeFileDirect(String path, String content) {
        FileOutputStream out = null;
        try {
            File dir = new File(path).getParentFile();
            if (dir != null && !dir.isDirectory()) {
                dir.mkdirs();
                dir.setReadable(true, false);
                dir.setExecutable(true, false);
            }
            File tmp = new File(path + ".tmp");
            out = new FileOutputStream(tmp);
            out.write(content.getBytes("UTF-8"));
            out.close();
            out = null;
            boolean ok = tmp.renameTo(new File(path));
            if (ok) {
                try { new File(path).setReadable(true, false); } catch (Throwable ignored) {}
            }
            return ok;
        } catch (Throwable t) {
            lastWriteError = String.valueOf(t);
            return false;
        } finally {
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
        }
    }

    private static boolean writeFileSu(Context ctx, String pkg, String targetPath, String content) {
        try {
            File tmp = new File(ctx.getCacheDir(), "tmp_" + System.currentTimeMillis() + ".dat");
            FileOutputStream o = new FileOutputStream(tmp);
            o.write(content.getBytes("UTF-8"));
            o.close();

            File script = new File(ctx.getCacheDir(), "write_script.sh");
            StringBuilder sb = new StringBuilder();
            sb.append("#!/system/bin/sh\n");
            sb.append("SRC=").append(shellQuote(tmp.getAbsolutePath())).append('\n');
            sb.append("DST=").append(shellQuote(targetPath)).append('\n');
            sb.append("DIR=$(dirname \"$DST\")\n");
            sb.append("OWN=$(stat -c %u:%g /data/data/").append(pkg).append(") || exit 10\n");
            sb.append("[ -n \"$OWN\" ] || exit 10\n");
            sb.append("mkdir -p \"$DIR\" || exit 11\n");
            sb.append("chown \"$OWN\" \"$DIR\" || exit 12\n");
            sb.append("chmod 0755 \"$DIR\" || exit 13\n");
            sb.append("cp \"$SRC\" \"$DST.tmp\" || exit 14\n");
            sb.append("chown \"$OWN\" \"$DST.tmp\" || exit 15\n");
            sb.append("chmod 0644 \"$DST.tmp\" || exit 16\n");
            sb.append("mv \"$DST.tmp\" \"$DST\" || exit 17\n");
            sb.append("exit 0\n");
            FileOutputStream so = new FileOutputStream(script);
            so.write(sb.toString().getBytes("UTF-8"));
            so.close();

            SuResult r = suSync("/system/bin/sh " + shellQuote(script.getAbsolutePath()));
            if (r == null || r.code != 0) {
                SuResult r2 = suSync("nsenter -t 1 -m -- /system/bin/sh " + shellQuote(script.getAbsolutePath()));
                if (r2 != null && r2.code == 0) {
                    r = r2;
                } else {
                    lastWriteError = "su exit=" + (r == null ? -1 : r.code)
                            + (r2 == null ? "" : ", nsenter exit=" + r2.code)
                            + (r2 != null && r2.out != null && r2.out.length() > 0
                               ? ", " + r2.out.trim().replace('\n', ' ').substring(0, Math.min(80, r2.out.trim().length())) : "");
                }
            }
            try { tmp.delete(); } catch (Throwable ignored) {}
            try { script.delete(); } catch (Throwable ignored) {}
            return r != null && r.code == 0;
        } catch (Throwable t) {
            lastWriteError = String.valueOf(t);
            return false;
        }
    }

    public interface WriteCallback {
        void onResult(boolean success, String message);
    }

    public static void writeFileAsync(final Context ctx, final String fileName,
                                      final String content, final WriteCallback callback) {
        new Thread(new Runnable() {
            @Override public void run() {
                final boolean ok = writeFileSync(ctx, fileName, content);
                final String msg = ok ? "已保存 " + fileName + " (" + content.length() + " B)"
                        : "写入 " + fileName + " 失败";
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override public void run() {
                        callback.onResult(ok, msg);
                    }
                });
            }
        }).start();
    }

    public static void clearStatusAsync(final Context ctx, final Runnable onComplete) {
        final String dir = dataDir(ctx);
        new Thread(new Runnable() {
            @Override public void run() {
                if (isInEtaProcess(ctx)) {
                    try {
                        new File(dir, "status.json").delete();
                        new File(dir, "events.jsonl").delete();
                        new File(dir, "prompt-after.json").delete();
                    } catch (Throwable ignored) {}
                } else {
                    suSync("nsenter -t 1 -m -- /system/bin/rm -f "
                            + shellQuote(dir + "/status.json") + " "
                            + shellQuote(dir + "/events.jsonl") + " "
                            + shellQuote(dir + "/prompt-after.json"));
                }
                if (onComplete != null) {
                    new Handler(Looper.getMainLooper()).post(onComplete);
                }
            }
        }).start();
    }

    public static void exportDiagAsync(final Context ctx, final WriteCallback callback) {
        final String dir = dataDir(ctx);
        new Thread(new Runnable() {
            @Override public void run() {
                String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
                final String dest = "/sdcard/Download/EtaFlatPurge-diag-" + stamp + ".jsonl";
                SuResult r = suSync("nsenter -t 1 -m -- /system/bin/cp "
                        + shellQuote(dir + "/events.jsonl") + " " + shellQuote(dest));
                final boolean ok = r != null && r.code == 0;
                final String msg = ok ? "已导出到 Download: " + new File(dest).getName()
                        : "导出失败: " + (r == null ? "no su" : r.out);
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override public void run() {
                        callback.onResult(ok, msg);
                    }
                });
            }
        }).start();
    }

    public static int countFiles(Context ctx, String dirName) {
        String base = dataDir(ctx) + "/" + dirName;
        try {
            if (isInEtaProcess(ctx)) {
                File d = new File(base);
                String[] fs = d.list();
                if (fs == null) return 0;
                int n = 0;
                for (String f : fs) if (!f.startsWith(".")) n++;
                return n;
            }
        } catch (Throwable ignored) {}
        try {
            SuResult r = suSync("ls -1 " + shellQuote(base) + " 2>/dev/null | grep -v '^\\.' | wc -l");
            if (r != null && r.code == 0) {
                String t = r.out.trim();
                int nl = t.indexOf('\n');
                if (nl > 0) t = t.substring(0, nl).trim();
                return Integer.parseInt(t);
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    public static List<String> listFilesSync(Context ctx, String subDir) {
        List<String> out = new ArrayList<String>();
        if (subDir == null || subDir.contains("..")) return out;
        String base = dataDir(ctx) + "/" + subDir;
        try {
            if (isInEtaProcess(ctx)) {
                File d = new File(base);
                File[] fs = d.listFiles();
                if (fs != null) {
                    for (File f : fs) {
                        String n = f.getName();
                        if (f.isFile() && !n.startsWith(".")) out.add(n);
                    }
                    Collections.sort(out);
                }
                return out;
            }
        } catch (Throwable ignored) {}
        try {
            SuResult r = suSync("ls -1 " + shellQuote(base) + " 2>/dev/null");
            if (r == null || r.code != 0) {
                r = suSync("nsenter -t 1 -m -- /system/bin/ls -1 " + shellQuote(base) + " 2>/dev/null");
            }
            if (r != null && r.code == 0 && r.out != null) {
                for (String line : r.out.split("\n")) {
                    String n = line.trim();
                    if (!n.isEmpty() && !n.startsWith(".") && !n.contains("/")) {
                        out.add(n);
                    }
                }
                Collections.sort(out);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static boolean deleteFileSync(Context ctx, String relPath) {
        lastWriteError = null;
        if (relPath == null || relPath.isEmpty() || relPath.contains("..") || relPath.startsWith("/")) {
            lastWriteError = "非法路径";
            return false;
        }
        String path = dataDir(ctx) + "/" + relPath;
        if (isInEtaProcess(ctx)) {
            try {
                File f = new File(path);
                return !f.exists() || f.delete();
            } catch (Throwable t) {
                lastWriteError = String.valueOf(t);
                return false;
            }
        }
        SuResult r = suSync("/system/bin/rm -f " + shellQuote(path));
        if (r == null || r.code != 0) {
            r = suSync("nsenter -t 1 -m -- /system/bin/rm -f " + shellQuote(path));
        }
        return r != null && r.code == 0;
    }

    public static boolean renameFileSync(Context ctx, String srcRel, String dstRel) {
        lastWriteError = null;
        if (srcRel == null || dstRel == null || srcRel.contains("..") || dstRel.contains("..")
                || srcRel.startsWith("/") || dstRel.startsWith("/")) {
            lastWriteError = "非法路径";
            return false;
        }
        String srcPath = dataDir(ctx) + "/" + srcRel;
        String dstPath = dataDir(ctx) + "/" + dstRel;
        if (isInEtaProcess(ctx)) {
            try {
                File s = new File(srcPath);
                if (!s.isFile()) return false;
                File d = new File(dstPath);
                File dp = d.getParentFile();
                if (dp != null && !dp.isDirectory()) dp.mkdirs();
                if (d.exists()) d.delete();
                return s.renameTo(d);
            } catch (Throwable t) {
                lastWriteError = String.valueOf(t);
                return false;
            }
        }
        String cmd = "DIR=$(dirname " + shellQuote(dstPath) + "); mkdir -p \"$DIR\" && mv -f "
                + shellQuote(srcPath) + " " + shellQuote(dstPath);
        SuResult r = suSync("/system/bin/sh -c " + shellQuote(cmd));
        if (r == null || r.code != 0) {
            r = suSync("nsenter -t 1 -m -- /system/bin/sh -c " + shellQuote(cmd));
        }
        return r != null && r.code == 0;
    }

    // ============ su 执行 ============

    public static class SuResult {
        public final int code;
        public final String out;
        public SuResult(int c, String o) { code = c; out = o; }
    }

    public static SuResult suSync(String cmd) {
        for (String su : SU_CANDIDATES) {
            try {
                Process p = Runtime.getRuntime().exec(new String[]{su, "-c", cmd});
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                BufferedReader e = new BufferedReader(new InputStreamReader(p.getErrorStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) sb.append(line).append('\n');
                while ((line = e.readLine()) != null) sb.append(line).append('\n');
                int code = p.waitFor();
                return new SuResult(code, sb.toString());
            } catch (java.io.IOException ex) {
                // try next su path
            } catch (Exception ex) {
                return new SuResult(-1, String.valueOf(ex));
            }
        }
        return new SuResult(-1, "no su candidate");
    }

    private static final String[] SU_CANDIDATES = {
        "/system/bin/su",
        "/system/xbin/su",
        "/debug_ramdisk/su",
        "/sbin/su",
        "/data/adb/ksu/bin/su",
        "su"
    };
}
