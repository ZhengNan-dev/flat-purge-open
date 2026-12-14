package io.github.etaflat.purge;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 轻量自动/手动版本检查：
 * - 默认内置官方静态清单源 + GitHub Releases API 兜底，支持用户在面板覆盖自定义更新源。
 * - 支持静态 version.json 与 GitHub Releases API 两种 JSON 格式，并采用 Semver 精准比对。
 * - 支持 6 小时静默自动检查缓存与“忽略此版本”持久化。
 */
public final class UpdateChecker {

    public static final String DEFAULT_MANIFEST_URL =
            "https://raw.githubusercontent.com/ZhengNan-dev/flat-purge-open/main/version.json";
    public static final String FALLBACK_GITHUB_API_URL =
            "https://api.github.com/repos/ZhengNan-dev/flat-purge-open/releases/latest";

    public static final String URL_FILE = "update_url.txt";
    public static final String CACHE_FILE = "update_cache.json";
    public static final String IGNORED_FILE = "ignored_update_ver.txt";
    public static final long AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L;

    public static final class ReleaseInfo {
        public final int versionCode;
        public final String versionName;
        public final String publishedAt;
        public final String changelog;
        public final String downloadUrl;
        public final String passcode;

        public ReleaseInfo(int versionCode, String versionName, String publishedAt,
                           String changelog, String downloadUrl, String passcode) {
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.publishedAt = publishedAt;
            this.changelog = changelog;
            this.downloadUrl = downloadUrl;
            this.passcode = passcode;
        }
    }

    public static final class CheckResult {
        public final boolean ok;
        public final boolean hasUpdate;
        public final int currentCode;
        public final String currentName;
        public final ReleaseInfo latest;
        public final String error;

        public CheckResult(boolean ok, boolean hasUpdate, int currentCode,
                           String currentName, ReleaseInfo latest, String error) {
            this.ok = ok;
            this.hasUpdate = hasUpdate;
            this.currentCode = currentCode;
            this.currentName = currentName;
            this.latest = latest;
            this.error = error;
        }
    }

    public interface Callback {
        void onResult(CheckResult result);
    }

    private UpdateChecker() {}

    public static String getCustomManifestUrl(Context ctx) {
        try {
            String fromFile = FileIO.readFileSync(ctx, URL_FILE);
            if (fromFile != null && fromFile.trim().startsWith("http")) {
                return fromFile.trim();
            }
        } catch (Throwable ignored) {}
        return "";
    }

    public static String getManifestUrl(Context ctx) {
        String custom = getCustomManifestUrl(ctx);
        return custom.isEmpty() ? DEFAULT_MANIFEST_URL : custom;
    }

    public static ReleaseInfo parseRelease(String jsonText) throws Exception {
        JSONObject root = new JSONObject(jsonText);

        // GitHub Releases API 格式兼容
        if (root.has("tag_name") && !root.has("versionName")) {
            String tag = root.optString("tag_name", "").trim();
            if (tag.startsWith("v") || tag.startsWith("V")) {
                tag = tag.substring(1).trim();
            }
            if (tag.isEmpty()) {
                throw new IllegalArgumentException("Release 缺少 tag_name");
            }
            String pub = root.optString("published_at", "").trim();
            if (pub.length() >= 10) pub = pub.substring(0, 10);
            String body = root.optString("body", "").trim();
            String dlUrl = "";
            JSONArray assets = root.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.optJSONObject(i);
                    if (a == null) continue;
                    String u = a.optString("browser_download_url", "").trim();
                    if (u.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                        dlUrl = u;
                        break;
                    }
                    if (dlUrl.isEmpty() && !u.isEmpty()) dlUrl = u;
                }
            }
            if (dlUrl.isEmpty()) {
                dlUrl = root.optString("html_url", "").trim();
            }
            int code = root.optInt("versionCode", 0);
            return new ReleaseInfo(code, tag, pub, body, dlUrl, "");
        }

        // 静态 version.json 格式
        JSONObject obj = root.has("latest") && root.optJSONObject("latest") != null
                ? root.optJSONObject("latest") : root;
        int code = obj.optInt("versionCode", 0);
        String name = obj.optString("versionName", "").trim();
        if (name.startsWith("v") || name.startsWith("V")) name = name.substring(1).trim();
        String date = obj.optString("publishedAt", "").trim();
        String log = obj.optString("changelog", "").trim();
        String url = obj.optString("downloadUrl", obj.optString("url", "")).trim();
        String codeStr = obj.optString("passcode", obj.optString("extractCode", "")).trim();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("清单缺少 versionName");
        }
        return new ReleaseInfo(code, name, date, log, url, codeStr);
    }

    public static int compareSemver(String a, String b) {
        int[] pa = parseSemverParts(a);
        int[] pb = parseSemverParts(b);
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int va = i < pa.length ? pa[i] : 0;
            int vb = i < pb.length ? pb[i] : 0;
            if (va != vb) return va > vb ? 1 : -1;
        }
        return 0;
    }

    private static int[] parseSemverParts(String v) {
        if (v == null) return new int[]{0};
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash >= 0) s = s.substring(0, dash);
        String[] parts = s.split("\\.");
        int[] nums = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                nums[i] = Integer.parseInt(parts[i].replaceAll("[^0-9]", ""));
            } catch (Throwable ignored) {
                nums[i] = 0;
            }
        }
        return nums;
    }

    public static boolean isNewer(ReleaseInfo info, int curCode, String curName) {
        if (info == null) return false;
        if (info.versionCode > 0 && info.versionCode > curCode) return true;
        return compareSemver(info.versionName, curName) > 0;
    }

    public static int currentVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(FileIO.MODULE_PKG, 0);
            return (int) pi.getLongVersionCode();
        } catch (Throwable t) {
            return 14;
        }
    }

    public static String currentVersionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(FileIO.MODULE_PKG, 0);
            return pi.versionName != null ? pi.versionName : "2.3.0";
        } catch (Throwable t) {
            return "2.3.0";
        }
    }

    public static boolean isVersionIgnored(Context ctx, String versionName) {
        if (versionName == null || versionName.trim().isEmpty()) return false;
        try {
            String s = FileIO.readFileSync(ctx, IGNORED_FILE);
            return s != null && versionName.trim().equals(s.trim());
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void ignoreVersionAsync(final Context ctx, final String versionName) {
        if (versionName == null || versionName.trim().isEmpty()) return;
        new Thread(new Runnable() {
            @Override public void run() {
                FileIO.writeFileSync(ctx, IGNORED_FILE, versionName.trim());
            }
        }).start();
    }

    public static void checkAsync(final Context ctx, final Callback cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                final CheckResult res = checkSync(ctx);
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override public void run() {
                        cb.onResult(res);
                    }
                });
            }
        }).start();
    }

    /**
     * 自动静默检查：命中 6 小时缓存则直接回放缓存结果，否则后台静默拉取并写入缓存。
     */
    public static void checkAutoSilent(final Context ctx, final Callback cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                CheckResult cached = readFreshCache(ctx);
                final CheckResult res = cached != null ? cached : checkSync(ctx);
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override public void run() {
                        cb.onResult(res);
                    }
                });
            }
        }).start();
    }

    private static CheckResult readFreshCache(Context ctx) {
        try {
            String raw = FileIO.readFileSync(ctx, CACHE_FILE);
            if (raw == null || raw.trim().isEmpty()) return null;
            JSONObject obj = new JSONObject(raw);
            long checkedAt = obj.optLong("checkedAt", 0L);
            if (System.currentTimeMillis() - checkedAt > AUTO_CHECK_INTERVAL_MS) return null;
            ReleaseInfo info = new ReleaseInfo(
                    obj.optInt("versionCode", 0),
                    obj.optString("versionName", ""),
                    obj.optString("publishedAt", ""),
                    obj.optString("changelog", ""),
                    obj.optString("downloadUrl", ""),
                    obj.optString("passcode", ""));
            if (info.versionName.isEmpty()) return null;
            int curCode = currentVersionCode(ctx);
            String curName = currentVersionName(ctx);
            return new CheckResult(true, isNewer(info, curCode, curName), curCode, curName, info, null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void saveCache(Context ctx, ReleaseInfo info) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("checkedAt", System.currentTimeMillis());
            obj.put("versionCode", info.versionCode);
            obj.put("versionName", info.versionName);
            obj.put("publishedAt", info.publishedAt);
            obj.put("changelog", info.changelog);
            obj.put("downloadUrl", info.downloadUrl);
            obj.put("passcode", info.passcode);
            FileIO.writeFileSync(ctx, CACHE_FILE, obj.toString());
        } catch (Throwable ignored) {}
    }

    public static CheckResult checkSync(Context ctx) {
        int curCode = currentVersionCode(ctx);
        String curName = currentVersionName(ctx);
        List<String> candidates = new ArrayList<String>();
        String custom = getCustomManifestUrl(ctx);
        if (!custom.isEmpty()) {
            candidates.add(custom);
        } else {
            candidates.add(DEFAULT_MANIFEST_URL);
            candidates.add(FALLBACK_GITHUB_API_URL);
        }

        String lastErr = "检查更新失败";
        for (String url : candidates) {
            try {
                String body = httpGet(url, curName);
                ReleaseInfo info = parseRelease(body);
                saveCache(ctx, info);
                return new CheckResult(true, isNewer(info, curCode, curName), curCode, curName, info, null);
            } catch (Throwable t) {
                lastErr = t.getMessage() != null ? t.getMessage() : String.valueOf(t);
            }
        }
        return new CheckResult(false, false, curCode, curName, null, "检查失败：" + lastErr);
    }

    private static String httpGet(String url, String curName) throws Exception {
        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            String reqUrl = url + (url.contains("?") ? "&" : "?") + "t=" + System.currentTimeMillis();
            conn = (HttpURLConnection) new URL(reqUrl).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("Cache-Control", "no-cache");
            conn.setRequestProperty("User-Agent", "FlatPurge/" + curName);
            if (url.contains("api.github.com")) {
                conn.setRequestProperty("Accept", "application/vnd.github+json");
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("HTTP " + code);
            }
            in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 524288) throw new IllegalStateException("响应体积过大");
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
            if (conn != null) try { conn.disconnect(); } catch (Throwable ignored) {}
        }
    }
}
