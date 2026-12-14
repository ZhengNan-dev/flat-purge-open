package io.github.etaflat.purge;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * 纯 UI 层资源修复器（与 Hook DEX 完全隔离）：
 * 从 APK 内置 assets/files/ 读取 manifest 与默认文件，通过 FileIO 对数据目录做真实补齐，
 * 保护标记 origin: user 的用户自定义场景不被覆盖，并支持一键重置精选场景。
 */
public final class AssetRepair {

    private static final String ASSET_ROOT = "assets/files/";
    private static final String MANIFEST = ASSET_ROOT + "manifest.txt";
    private static final String CORE = "prompt-core.md";
    private static final String DISCLAIMER = "disclaimer.txt";
    private static final String VER_TAG = "<!-- eta-purge:";
    private static final String DISCLAIMER_TAG = "<!-- disclaimer:";
    private static final String DOCTOR_ASSET_REL = "skills/flat-purge-doctor/SKILL.md";
    private static final String DOCTOR_TARGET_REL = "flat-purge-doctor/SKILL.md";
    private static final String DOCTOR_TAG = "<!-- flat-purge-doctor:";
    private static final String SCENE_AUTHOR_ASSET_REL = "skills/flat-purge-scene-author/SKILL.md";
    private static final String SCENE_AUTHOR_TARGET_REL = "flat-purge-scene-author/SKILL.md";
    private static final String SCENE_AUTHOR_TAG = "<!-- flat-purge-scene-author:";

    private AssetRepair() {}

    public static final class RepairResult {
        public final int wrote;
        public final int skipped;
        public final int failed;
        public final boolean skillSynced;
        public final String errorHint;

        public RepairResult(int wrote, int skipped, int failed, boolean skillSynced, String errorHint) {
            this.wrote = wrote;
            this.skipped = skipped;
            this.failed = failed;
            this.skillSynced = skillSynced;
            this.errorHint = errorHint == null ? "" : errorHint;
        }
    }

    public static RepairResult repair(Context ctx) {
        int wrote = 0;
        int skipped = 0;
        int failed = 0;
        boolean skillSynced = false;
        String firstError = null;

        String manifest = readAssetText(MANIFEST);
        if (manifest == null || manifest.trim().length() == 0) {
            return new RepairResult(0, 0, 1, false, "APK 内置 manifest.txt 读取失败");
        }

        for (String line : manifest.split("\n")) {
            String rel = line.trim();
            if (rel.length() == 0 || rel.startsWith("#")) continue;

            byte[] assetBytes = readAssetBytes(ASSET_ROOT + rel);
            if (assetBytes == null) {
                failed++;
                continue;
            }
            String assetText = toUtf8(assetBytes);
            if (assetText == null) {
                failed++;
                continue;
            }

            boolean exists;
            if (assetBytes.length == 0) {
                exists = FileIO.fileExistsSync(ctx, rel);
            } else {
                String existing = FileIO.readFileSync(ctx, rel);
                exists = existing != null && existing.length() > 0;
                if (exists && CORE.equals(rel) && isTaggedStale(existing, assetText, VER_TAG)) {
                    FileIO.backup(ctx, rel);
                    exists = false;
                } else if (exists && DISCLAIMER.equals(rel) && isTaggedStale(existing, assetText, DISCLAIMER_TAG)) {
                    FileIO.backup(ctx, rel);
                    exists = false;
                } else if (exists && rel.startsWith("scenes/") && staleBuiltinScene(existing, assetText)) {
                    FileIO.backup(ctx, rel);
                    exists = false;
                }
            }

            if (exists) {
                skipped++;
                continue;
            }

            if (FileIO.writeFileSync(ctx, rel, assetText)) {
                wrote++;
            } else {
                failed++;
                if (firstError == null && FileIO.lastWriteError != null) {
                    firstError = FileIO.lastWriteError;
                }
            }
        }

        String docSkillText = readAssetText(ASSET_ROOT + DOCTOR_ASSET_REL);
        if (docSkillText != null && docSkillText.length() > 0) {
            String existingSkill = FileIO.readSkillFileSync(ctx, DOCTOR_TARGET_REL);
            if (existingSkill == null || isTaggedStale(existingSkill, docSkillText, DOCTOR_TAG)) {
                skillSynced = FileIO.writeSkillFileSync(ctx, DOCTOR_TARGET_REL, docSkillText);
            } else {
                skillSynced = true;
            }
        }
        syncSkill(ctx, SCENE_AUTHOR_ASSET_REL, SCENE_AUTHOR_TARGET_REL, SCENE_AUTHOR_TAG);

        String hint = "";
        if (failed > 0) {
            if (!FileIO.isInEtaProcess(ctx)) {
                hint = "独立 App 无跨应用写入权限（未 Root）：请先确保 LSPosed 已勾选 "
                        + FileIO.targetPkg(ctx)
                        + "，强停并重开 Eta Flat，Hook 自举会自动写入（或在 Eta 左上角长按打开同进程面板）";
            } else if (firstError != null) {
                hint = firstError;
            }
        }
        return new RepairResult(wrote, skipped, failed, skillSynced, hint);
    }

    private static boolean syncSkill(Context ctx, String assetRel, String targetRel, String tag) {
        String text = readAssetText(ASSET_ROOT + assetRel);
        if (text == null || text.length() == 0) return false;
        String existing = FileIO.readSkillFileSync(ctx, targetRel);
        if (existing == null || isTaggedStale(existing, text, tag)) {
            return FileIO.writeSkillFileSync(ctx, targetRel, text);
        }
        return true;
    }

    /**
     * 将新版 8 个内置精选场景写入/恢复到 scenes/（保留用户自定义场景）。
     */
    public static RepairResult resetBuiltinScenes(Context ctx) {
        int wrote = 0, skipped = 0, failed = 0;
        String firstError = null;

        String manifest = readAssetText(MANIFEST);
        if (manifest == null || manifest.trim().length() == 0) {
            return new RepairResult(0, 0, 1, false, "APK 内置 manifest.txt 读取失败");
        }
        for (String line : manifest.split("\n")) {
            String rel = line.trim();
            if (!rel.startsWith("scenes/")) continue;
            String text = readAssetText(ASSET_ROOT + rel);
            if (text == null) { failed++; continue; }
            if (FileIO.fileExistsSync(ctx, rel)) {
                FileIO.backup(ctx, rel);
            }
            if (FileIO.writeFileSync(ctx, rel, text)) {
                wrote++;
            } else {
                failed++;
                if (firstError == null && FileIO.lastWriteError != null) firstError = FileIO.lastWriteError;
            }
        }

        String hint = "";
        if (failed > 0) {
            hint = !FileIO.isInEtaProcess(ctx)
                    ? "无跨应用写入权限（未 Root），请在 Eta 内长按左上角呼出同进程面板后再试"
                    : (firstError == null ? "写入失败" : firstError);
        }
        return new RepairResult(wrote, skipped, failed, false, hint);
    }

    public static boolean isUserManagedScene(String content) {
        if (content == null || content.isEmpty()) return false;
        String norm = content.replace("\r\n", "\n");
        for (String line : norm.split("\n")) {
            String t = line.trim();
            int colon = t.indexOf(':');
            if (colon <= 0) continue;
            String k = t.substring(0, colon).trim().toLowerCase(java.util.Locale.ROOT);
            if ("origin".equals(k)) {
                String v = t.substring(colon + 1).trim();
                if ("user".equalsIgnoreCase(v)) return true;
            }
        }
        return false;
    }

    private static boolean isTaggedStale(String existing, String assetText, String tagPrefix) {
        int ai = assetText.indexOf(tagPrefix);
        if (ai < 0) return false;
        int ae = assetText.indexOf("-->", ai);
        if (ae <= ai) return false;
        String verTag = assetText.substring(ai, ae);
        return existing == null || !existing.contains(verTag);
    }

    private static boolean staleBuiltinScene(String existing, String assetText) {
        if (assetText == null || !assetText.contains("version: 2")) return false;
        if (isUserManagedScene(existing)) return false;
        return existing != null && existing.contains("<!-- scene-meta") && !existing.contains("version: 2");
    }

    private static String readAssetText(String path) {
        return toUtf8(readAssetBytes(path));
    }

    private static String toUtf8(byte[] data) {
        if (data == null) return null;
        try {
            return new String(data, "UTF-8");
        } catch (Throwable t) {
            return null;
        }
    }

    private static byte[] readAssetBytes(String path) {
        InputStream in = null;
        try {
            ClassLoader cl = AssetRepair.class.getClassLoader();
            if (cl == null) return null;
            in = cl.getResourceAsStream(path);
            if (in == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream(Math.max(1024, in.available()));
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }
}
