package io.github.etaflat.purge;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * 首次加载自举：把 APK assets/files/ 下的默认提示词、场景与技能释放到目标宿主数据目录。
 * 保留用户自建/已标记 origin: user 的场景不被升级覆盖。
 */
public final class Bootstrap {

    private static final String ASSET_ROOT = "assets/files/";
    private static final String MANIFEST = ASSET_ROOT + "manifest.txt";
    private static final String CORE = "prompt-core.md";
    private static final String DISCLAIMER = "disclaimer.txt";
    private static final String VER_TAG = "<!-- eta-purge:";
    private static final String DISCLAIMER_TAG = "<!-- disclaimer:";
    private static final String DOCTOR_SKILL_REL = "skills/flat-purge-doctor/SKILL.md";
    private static final String DOCTOR_SKILL_TARGET_REL = "flat-purge-doctor/SKILL.md";
    private static final String DOCTOR_TAG = "<!-- flat-purge-doctor:";
    private static final String SCENE_AUTHOR_SKILL_REL = "skills/flat-purge-scene-author/SKILL.md";
    private static final String SCENE_AUTHOR_SKILL_TARGET_REL = "flat-purge-scene-author/SKILL.md";
    private static final String SCENE_AUTHOR_TAG = "<!-- flat-purge-scene-author:";
    private static volatile boolean done = false;

    private Bootstrap() {}

    public static synchronized void ensure(boolean force) {
        if (done && !force) return;
        done = true;
        int wrote = 0, skipped = 0, failed = 0;
        boolean coreUpgraded = false;
        try {
            Config.ensureDir();
            String dir = TargetPkg.dataDir();
            String list = readAsset(MANIFEST);
            if (list == null) {
                Diag.event("bootstrap", "\"state\":\"no-manifest\"");
                return;
            }
            for (String line : list.split("\n")) {
                String rel = line.trim();
                if (rel.length() == 0 || rel.startsWith("#")) continue;
                File target = new File(dir, rel);
                byte[] data = readAssetBytes(ASSET_ROOT + rel);
                if (data == null) { failed++; continue; }

                boolean exists = data.length == 0
                        ? target.isFile()
                        : (target.isFile() && target.length() > 0);
                if (exists) {
                    if (CORE.equals(rel) && staleCore(target, data)) {
                        backup(target, ".bak");
                        coreUpgraded = true;
                    } else if (DISCLAIMER.equals(rel) && staleTaggedFile(target, data, DISCLAIMER_TAG)) {
                        backup(target, ".bak");
                    } else if (rel.startsWith("scenes/") && staleBuiltinScene(target, data)) {
                        backup(target, ".bak");
                    } else {
                        skipped++;
                        continue;
                    }
                }
                File parent = target.getParentFile();
                if (parent != null && !parent.isDirectory()) {
                    parent.mkdirs();
                    relaxDir(parent);
                }
                if (write(target, data)) wrote++; else failed++;
            }

            File scenesDir = new File(dir, "scenes");
            File histDir = new File(dir, "histories");
            scenesDir.mkdirs();
            histDir.mkdirs();
            relaxDir(scenesDir);
            relaxDir(histDir);

            fixPerms(new File(dir));
            ensureDoctorSkill();
            ensureSceneAuthorSkill();
            Diag.event("bootstrap", "\"state\":\"done\",\"wrote\":" + wrote
                    + ",\"skipped\":" + skipped + ",\"failed\":" + failed
                    + ",\"coreUpgraded\":" + coreUpgraded);
        } catch (Throwable t) {
            Diag.event("bootstrap", "\"state\":\"error\",\"msg\":\""
                    + Diag.escape(String.valueOf(t)) + "\"");
        }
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

    public static boolean isStaleBuiltinSceneContent(String existing, String assetText) {
        if (assetText == null || !assetText.contains("version: 2")) return false;
        if (existing == null) return true;
        if (isUserManagedScene(existing)) return false;
        return existing.contains("<!-- scene-meta") && !existing.contains("version: 2");
    }

    private static void ensureDoctorSkill() {
        ensureSkill(DOCTOR_SKILL_REL, DOCTOR_SKILL_TARGET_REL, DOCTOR_TAG);
    }

    private static void ensureSceneAuthorSkill() {
        ensureSkill(SCENE_AUTHOR_SKILL_REL, SCENE_AUTHOR_SKILL_TARGET_REL, SCENE_AUTHOR_TAG);
    }

    private static void ensureSkill(String assetRel, String targetRel, String tag) {
        try {
            byte[] assetBytes = readAssetBytes(ASSET_ROOT + assetRel);
            if (assetBytes == null || assetBytes.length == 0) return;
            File skillsRoot = new File(TargetPkg.skillsDir());
            if (!skillsRoot.isDirectory()) {
                skillsRoot.mkdirs();
                relaxDir(skillsRoot);
            }
            File skillFile = new File(skillsRoot, targetRel);
            File skillDir = skillFile.getParentFile();
            if (skillDir != null && !skillDir.isDirectory()) {
                skillDir.mkdirs();
                relaxDir(skillDir);
            }
            if (!skillFile.isFile() || staleTaggedAsset(skillFile, assetBytes, tag)) {
                write(skillFile, assetBytes);
            } else {
                relaxPerms(skillFile);
            }
        } catch (Throwable ignored) {}
    }

    private static boolean staleCore(File local, byte[] assetData) {
        return staleTaggedAsset(local, assetData, VER_TAG);
    }

    private static boolean staleTaggedFile(File local, byte[] assetData, String tagPrefix) {
        return staleTaggedAsset(local, assetData, tagPrefix);
    }

    private static boolean staleBuiltinScene(File local, byte[] assetData) {
        try {
            String asset = new String(assetData, "UTF-8");
            String cur = readFile(local);
            return isStaleBuiltinSceneContent(cur, asset);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean staleTaggedAsset(File local, byte[] assetData, String tagPrefix) {
        try {
            String asset = new String(assetData, "UTF-8");
            int ai = asset.indexOf(tagPrefix);
            if (ai < 0) return false;
            int ae = asset.indexOf("-->", ai);
            String assetVer = ae > ai ? asset.substring(ai, ae) : "";
            if (assetVer.length() == 0) return false;
            String cur = readFile(local);
            if (cur == null) return true;
            return !cur.contains(assetVer);
        } catch (Throwable t) {
            return false;
        }
    }

    private static String readFile(File f) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    private static void backup(File f, String suffix) {
        try {
            String s = readFile(f);
            if (s == null) return;
            File bak = new File(f.getAbsolutePath() + suffix);
            FileOutputStream out = new FileOutputStream(bak);
            out.write(s.getBytes("UTF-8"));
            out.flush();
            out.close();
            relaxPerms(bak);
        } catch (Throwable ignored) {}
    }

    private static boolean write(File f, byte[] data) {
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(f);
            out.write(data);
            out.flush();
            relaxPerms(f);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
        }
    }

    private static void relaxPerms(File f) {
        try {
            f.setReadable(true, false);
            f.setWritable(true, true);
            f.setExecutable(false, false);
        } catch (Throwable ignored) {}
    }

    private static void relaxDir(File d) {
        try {
            d.setReadable(true, false);
            d.setWritable(true, true);
            d.setExecutable(true, false);
        } catch (Throwable ignored) {}
    }

    private static String readAsset(String path) {
        byte[] b = readAssetBytes(path);
        if (b == null) return null;
        try {
            return new String(b, "UTF-8");
        } catch (Throwable t) {
            return null;
        }
    }

    private static byte[] readAssetBytes(String path) {
        InputStream in = null;
        try {
            ClassLoader cl = Bootstrap.class.getClassLoader();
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

    private static void fixPerms(File dir) {
        try {
            File[] fs = dir.listFiles();
            if (fs == null) return;
            for (File f : fs) {
                String n = f.getName();
                if (f.isDirectory()) {
                    if ("histories".equals(n) || "scenes".equals(n)) {
                        relaxDir(f);
                        fixPerms(f);
                    }
                    continue;
                }
                if (n.startsWith(".")) continue;
                if (!(n.endsWith(".json") || n.endsWith(".jsonl") || n.endsWith(".md")
                        || n.endsWith(".txt"))) continue;
                relaxPerms(f);
            }
        } catch (Throwable ignored) {}
    }
}
