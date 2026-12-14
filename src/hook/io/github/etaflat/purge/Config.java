package io.github.etaflat.purge;

import java.io.File;
import java.io.FileInputStream;

/**
 * 纯文件配置：<dataDir>/config.json。
 * 支持基于文件 mtime + size 的内存缓存，避免每轮请求重复磁盘 IO。
 */
public final class Config {

    public static final String KEY_INJECT = "inject";
    public static final String KEY_KILL_REASONING = "killReasoning";
    public static final String KEY_MODEL_OVERRIDE = "modelOverride";
    public static final String KEY_ENTRY_LONG_PRESS = "entryLongPress";
    public static final String KEY_SAFETY = "safety";
    public static final String KEY_SCENE_MODE = "sceneMode";
    public static final String KEY_AUTO_CHECK_UPDATE = "autoCheckUpdate";

    public static final String SCENE_MODE_AUTO = "auto";
    public static final String SCENE_MODE_ALL = "all";
    public static final String SCENE_MODE_OFF = "off";

    private static volatile String cachedPath;
    private static volatile long cachedMtime = -1L;
    private static volatile long cachedLen = -1L;
    private static volatile String cachedJson;

    private Config() {}

    public static String filePath() {
        return TargetPkg.dataDir() + "/config.json";
    }

    public static synchronized void invalidateCache() {
        cachedPath = null;
        cachedMtime = -1L;
        cachedLen = -1L;
        cachedJson = null;
    }

    public static boolean defaultFor(String key) {
        if (KEY_SAFETY.equals(key) || KEY_MODEL_OVERRIDE.equals(key) || KEY_KILL_REASONING.equals(key)) {
            return false;
        }
        return true;
    }

    public static boolean get(String key) {
        boolean def = defaultFor(key);
        try {
            String json = readCachedConfig();
            if (json == null) return def;
            return extractBool(json, key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    public static int getInt(String key, int def, int min, int max) {
        try {
            String json = readCachedConfig();
            int val = (json == null) ? def : extractInt(json, key, def);
            if (val < min) return min;
            if (val > max) return max;
            return val;
        } catch (Throwable t) {
            return def;
        }
    }

    public static String getString(String key, String def) {
        try {
            String json = readCachedConfig();
            if (json == null) return def;
            return extractString(json, key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    private static String readCachedConfig() {
        String path = filePath();
        try {
            File f = new File(path);
            if (!f.isFile()) return null;
            long mtime = f.lastModified();
            long len = f.length();
            if (path.equals(cachedPath) && mtime == cachedMtime && len == cachedLen && cachedJson != null) {
                return cachedJson;
            }
            String fresh = readFile(path);
            if (fresh != null) {
                cachedPath = path;
                cachedMtime = mtime;
                cachedLen = len;
                cachedJson = fresh;
            }
            return fresh;
        } catch (Throwable t) {
            return readFile(path);
        }
    }

    public static void ensureDir() {
        try {
            File d = new File(TargetPkg.dataDir());
            if (!d.isDirectory()) d.mkdirs();
            d.setReadable(true, false);
            d.setWritable(true, true);
            d.setExecutable(true, false);
        } catch (Throwable ignored) {}
    }

    public static String readFile(String path) {
        FileInputStream in = null;
        try {
            File f = new File(path);
            if (!f.isFile()) return null;
            long len = f.length();
            if (len < 0 || len > 2097152) return null;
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

    public static boolean extractBool(String json, String key, boolean def) {
        if (json == null || key == null) return def;
        try {
            String pat = "\"" + key + "\"";
            int i = json.indexOf(pat);
            if (i < 0) return def;
            i = json.indexOf(':', i + pat.length());
            if (i < 0) return def;
            i++;
            while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
            if (json.startsWith("true", i)) return true;
            if (json.startsWith("false", i)) return false;
            return def;
        } catch (Throwable t) {
            return def;
        }
    }

    public static int extractInt(String json, String key, int def) {
        if (json == null || key == null) return def;
        try {
            String pat = "\"" + key + "\"";
            int i = json.indexOf(pat);
            if (i < 0) return def;
            i = json.indexOf(':', i + pat.length());
            if (i < 0) return def;
            i++;
            while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
            int end = i;
            if (end < json.length() && json.charAt(end) == '-') end++;
            while (end < json.length() && Character.isDigit(json.charAt(end))) end++;
            if (end <= i || (end == i + 1 && json.charAt(i) == '-')) return def;
            return Integer.parseInt(json.substring(i, end));
        } catch (Throwable t) {
            return def;
        }
    }

    public static String extractString(String json, String key, String def) {
        if (json == null || key == null) return def;
        try {
            String pat = "\"" + key + "\"";
            int i = json.indexOf(pat);
            if (i < 0) return def;
            i = json.indexOf(':', i + pat.length());
            if (i < 0) return def;
            i++;
            while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
            if (i >= json.length() || json.charAt(i) != '"') return def;
            int end = i + 1;
            while (end < json.length()) {
                char c = json.charAt(end);
                if (c == '\\') {
                    end += 2;
                    continue;
                }
                if (c == '"') break;
                end++;
            }
            if (end >= json.length()) return def;
            return json.substring(i + 1, end);
        } catch (Throwable t) {
            return def;
        }
    }
}
