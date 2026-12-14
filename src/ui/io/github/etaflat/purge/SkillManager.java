package io.github.etaflat.purge;

import android.content.Context;
import android.net.Uri;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 技能包管理器：扫描、无损启停（.disabled- 前缀）、批量切换、删除与 SAF 压缩包安全导入（支持 .zip / .tar.gz / .tar）。
 */
public final class SkillManager {

    private static final String DISABLED_PREFIX = ".disabled-";
    private static final String[] PROTECTED = { "skill-creator", "self-improving-agent" };
    private static final int MAX_ARCHIVE_BYTES = 20 * 1024 * 1024;

    public static final class SkillEntry {
        public final String id;
        public final String name;
        public final String description;
        public final boolean enabled;
        public final boolean protectedBuiltin;

        public SkillEntry(String id, String name, String description, boolean enabled, boolean protectedBuiltin) {
            this.id = id;
            this.name = name;
            this.description = description;
            this.enabled = enabled;
            this.protectedBuiltin = protectedBuiltin;
        }
    }

    public static final class ImportResult {
        public final boolean ok;
        public final int count;
        public final String message;

        public ImportResult(boolean ok, int count, String message) {
            this.ok = ok;
            this.count = count;
            this.message = message;
        }
    }

    private SkillManager() {}

    public static boolean isSafeId(String id) {
        return id != null && id.length() > 0 && id.length() <= 80 && id.matches("[A-Za-z0-9._-]+")
                && !".".equals(id) && !"..".equals(id) && !id.startsWith(".");
    }

    public static boolean isProtected(String id) {
        if (id == null) return false;
        for (String p : PROTECTED) {
            if (p.equals(id)) return true;
        }
        return false;
    }

    public static List<SkillEntry> list(Context ctx) {
        List<SkillEntry> out = new ArrayList<SkillEntry>();
        String rootPath = FileIO.skillsDir(ctx);
        if (FileIO.isInEtaProcess(ctx)) {
            File root = new File(rootPath);
            File[] dirs = root.listFiles();
            if (dirs != null) {
                for (File d : dirs) {
                    if (!d.isDirectory()) continue;
                    String fn = d.getName();
                    boolean enabled;
                    String id;
                    if (fn.startsWith(DISABLED_PREFIX)) {
                        enabled = false;
                        id = fn.substring(DISABLED_PREFIX.length());
                    } else if (fn.startsWith(".")) {
                        continue;
                    } else {
                        enabled = true;
                        id = fn;
                    }
                    if (!isSafeId(id)) continue;
                    File md = new File(d, "SKILL.md");
                    if (!md.isFile()) continue;
                    String head = readHead(md, 2048);
                    String[] meta = parseSkillMeta(id, head);
                    out.add(new SkillEntry(id, meta[0], meta[1], enabled, isProtected(id)));
                }
            }
        } else {
            String qRoot = FileIO.shellQuote(rootPath);
            String cmd = "S=" + qRoot + "; [ -d \"$S\" ] || exit 0; "
                    + "for d in \"$S\"/* \"$S\"/.disabled-*; do "
                    + "[ -d \"$d\" ] || continue; "
                    + "b=$(basename \"$d\"); "
                    + "[ -f \"$d/SKILL.md\" ] || continue; "
                    + "echo \"===ETA_SKILL:$b===\"; head -n 16 \"$d/SKILL.md\"; "
                    + "done";
            FileIO.SuResult r = FileIO.suSync(cmd);
            if (r != null && r.code == 0 && r.out != null) {
                parseSuList(r.out, out);
            }
        }
        Collections.sort(out, new Comparator<SkillEntry>() {
            @Override public int compare(SkillEntry a, SkillEntry b) {
                if (a.enabled != b.enabled) return a.enabled ? -1 : 1;
                return a.id.compareToIgnoreCase(b.id);
            }
        });
        return out;
    }

    private static void parseSuList(String raw, List<SkillEntry> out) {
        String[] blocks = raw.split("===ETA_SKILL:");
        for (String blk : blocks) {
            int end = blk.indexOf("===");
            if (end <= 0) continue;
            String dirName = blk.substring(0, end).trim();
            String body = blk.substring(end + 3);
            boolean enabled;
            String id;
            if (dirName.startsWith(DISABLED_PREFIX)) {
                enabled = false;
                id = dirName.substring(DISABLED_PREFIX.length());
            } else {
                enabled = true;
                id = dirName;
            }
            if (!isSafeId(id)) continue;
            String[] meta = parseSkillMeta(id, body);
            out.add(new SkillEntry(id, meta[0], meta[1], enabled, isProtected(id)));
        }
    }

    public static String[] parseSkillMeta(String id, String text) {
        String name = id;
        String desc = "";
        if (text != null) {
            String[] lines = text.replace("\r\n", "\n").split("\n");
            for (String l : lines) {
                String t = l.trim();
                if (t.startsWith("name:") && t.length() > 5) {
                    name = stripQuotes(t.substring(5).trim());
                } else if (t.startsWith("description:") && t.length() > 12) {
                    desc = stripQuotes(t.substring(12).trim());
                } else if (name.equals(id) && t.startsWith("# ")) {
                    name = t.substring(2).trim();
                } else if (desc.isEmpty() && !t.isEmpty() && !t.equals("---")
                        && !t.startsWith("#") && !t.contains(":")) {
                    desc = t;
                }
            }
        }
        if (desc.length() > 110) desc = desc.substring(0, 110) + "…";
        return new String[]{ name.isEmpty() ? id : name, desc };
    }

    private static String stripQuotes(String s) {
        if (s.length() >= 2 && ((s.startsWith("\"") && s.endsWith("\""))
                || (s.startsWith("'") && s.endsWith("'")))) {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }

    private static String readHead(File f, int maxBytes) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] buf = new byte[maxBytes];
            int n = in.read(buf);
            return n <= 0 ? "" : new String(buf, 0, n, "UTF-8");
        } catch (Throwable t) {
            return "";
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    public static boolean setEnabled(Context ctx, String id, boolean enable) {
        if (!isSafeId(id)) return false;
        String root = FileIO.skillsDir(ctx);
        String onName = id;
        String offName = DISABLED_PREFIX + id;
        if (FileIO.isInEtaProcess(ctx)) {
            File src = new File(root, enable ? offName : onName);
            File dst = new File(root, enable ? onName : offName);
            if (!src.isDirectory()) return dst.isDirectory();
            if (dst.exists()) deleteRec(dst);
            return src.renameTo(dst);
        }
        String pkg = FileIO.targetPkg(ctx);
        String src = FileIO.shellQuote(root + "/" + (enable ? offName : onName));
        String dst = FileIO.shellQuote(root + "/" + (enable ? onName : offName));
        String cmd = "set -e; [ -d " + src + " ] || { [ -d " + dst + " ] && exit 0 || exit 1; }; "
                + "rm -rf " + dst + "; mv " + src + " " + dst + "; "
                + "OWN=$(stat -c %u:%g /data/data/" + pkg + "); "
                + "[ -n \"$OWN\" ] && chown -R \"$OWN\" " + dst + " || true";
        FileIO.SuResult r = FileIO.suSync(cmd);
        return r != null && r.code == 0;
    }

    public static int setAllEnabled(Context ctx, boolean enable) {
        List<SkillEntry> all = list(ctx);
        int changed = 0;
        for (SkillEntry s : all) {
            if (s.enabled != enable && setEnabled(ctx, s.id, enable)) {
                changed++;
            }
        }
        return changed;
    }

    public static boolean deleteSkill(Context ctx, String id) {
        if (!isSafeId(id) || isProtected(id)) return false;
        String root = FileIO.skillsDir(ctx);
        if (FileIO.isInEtaProcess(ctx)) {
            boolean a = deleteRec(new File(root, id));
            boolean b = deleteRec(new File(root, DISABLED_PREFIX + id));
            return a || b;
        }
        FileIO.SuResult r = FileIO.suSync("rm -rf "
                + FileIO.shellQuote(root + "/" + id) + " "
                + FileIO.shellQuote(root + "/" + DISABLED_PREFIX + id));
        return r != null && r.code == 0;
    }

    public static ImportResult importArchive(Context ctx, Uri uri, String displayName) {
        File archiveTmp = new File(ctx.getCacheDir(), "skill_imp_" + System.currentTimeMillis() + ".bin");
        File stageRoot = new File(ctx.getCacheDir(), "skill_stage_" + System.currentTimeMillis());
        try {
            if (!FilePicker.copyToFile(ctx, uri, archiveTmp, MAX_ARCHIVE_BYTES)) {
                return new ImportResult(false, 0, "读取压缩包失败或文件超过 20 MB");
            }
            if (!stageRoot.mkdirs() && !stageRoot.isDirectory()) {
                return new ImportResult(false, 0, "创建临时解压目录失败");
            }

            byte[] magic = new byte[4];
            FileInputStream mf = new FileInputStream(archiveTmp);
            int mn = mf.read(magic);
            mf.close();

            if (mn >= 2 && magic[0] == 0x50 && magic[1] == 0x4B) {
                unpackZip(archiveTmp, stageRoot);
            } else if (mn >= 2 && (magic[0] & 0xFF) == 0x1F && (magic[1] & 0xFF) == 0x8B) {
                InputStream gz = new GZIPInputStream(new BufferedInputStream(new FileInputStream(archiveTmp)));
                try { unpackTar(gz, stageRoot); } finally { gz.close(); }
            } else {
                InputStream raw = new BufferedInputStream(new FileInputStream(archiveTmp));
                try { unpackTar(raw, stageRoot); } finally { raw.close(); }
            }

            List<File> skillDirs = new ArrayList<File>();
            findSkillDirs(stageRoot, 0, skillDirs);
            if (skillDirs.isEmpty()) {
                return new ImportResult(false, 0, "压缩包内未找到 SKILL.md");
            }

            String skillsRoot = FileIO.skillsDir(ctx);
            String fallbackId = sanitizeId(displayName);
            int installed = 0;
            for (File srcDir : skillDirs) {
                String id = srcDir.equals(stageRoot) ? fallbackId : sanitizeId(srcDir.getName());
                if (!isSafeId(id)) continue;
                if (installOneDir(ctx, srcDir, skillsRoot, id)) {
                    installed++;
                }
            }
            if (installed == 0) {
                return new ImportResult(false, 0, "技能目录安装失败，请检查 Root 权限");
            }
            return new ImportResult(true, installed, "成功导入 " + installed + " 个技能（重启宿主生效）");
        } catch (Throwable t) {
            return new ImportResult(false, 0, "导入失败：" + t.getMessage());
        } finally {
            deleteRec(archiveTmp);
            deleteRec(stageRoot);
        }
    }

    private static boolean installOneDir(Context ctx, File srcDir, String skillsRoot, String id) {
        if (FileIO.isInEtaProcess(ctx)) {
            File dst = new File(skillsRoot, id);
            File dis = new File(skillsRoot, DISABLED_PREFIX + id);
            deleteRec(dst);
            deleteRec(dis);
            return copyRec(srcDir, dst);
        }
        String pkg = FileIO.targetPkg(ctx);
        String qSrc = FileIO.shellQuote(srcDir.getAbsolutePath());
        String qRoot = FileIO.shellQuote(skillsRoot);
        String qDst = FileIO.shellQuote(skillsRoot + "/" + id);
        String qDis = FileIO.shellQuote(skillsRoot + "/" + DISABLED_PREFIX + id);
        String cmd = "set -e; "
                + "OWN=$(stat -c %u:%g /data/data/" + pkg + ") || exit 10; "
                + "mkdir -p " + qRoot + "; chown \"$OWN\" " + qRoot + "; chmod 0755 " + qRoot + "; "
                + "rm -rf " + qDst + " " + qDis + "; "
                + "cp -r " + qSrc + " " + qDst + "; "
                + "chown -R \"$OWN\" " + qDst + "; "
                + "find " + qDst + " -type d -exec chmod 0755 {} +; "
                + "find " + qDst + " -type f -exec chmod 0644 {} +; "
                + "CTX=$(stat -c %C /data/data/" + pkg + "/files 2>/dev/null || true); "
                + "[ -n \"$CTX\" ] && chcon -R \"$CTX\" " + qDst + " 2>/dev/null || true";
        FileIO.SuResult r = FileIO.suSync(cmd);
        return r != null && r.code == 0;
    }

    private static void findSkillDirs(File dir, int depth, List<File> out) {
        if (depth > 3 || !dir.isDirectory()) return;
        File md = new File(dir, "SKILL.md");
        if (md.isFile()) {
            out.add(dir);
            return;
        }
        File[] ch = dir.listFiles();
        if (ch == null) return;
        for (File c : ch) {
            if (c.isDirectory() && !c.getName().startsWith(".") && !"__MACOSX".equals(c.getName())) {
                findSkillDirs(c, depth + 1, out);
            }
        }
    }

    private static String sanitizeId(String raw) {
        if (raw == null) return "custom-skill";
        String s = raw.replaceAll("\\.(tar\\.gz|tgz|tar|zip)$", "");
        s = s.replaceAll("[^A-Za-z0-9._-]+", "-").replaceAll("^[-.]+|[-.]+$", "");
        if (s.isEmpty() || ".".equals(s) || "..".equals(s)) return "custom-skill";
        return s.length() > 64 ? s.substring(0, 64) : s;
    }

    private static File safeDest(File root, String entryName) throws IOException {
        if (entryName == null || entryName.isEmpty() || entryName.indexOf('\0') >= 0) {
            throw new IOException("invalid entry name");
        }
        String norm = entryName.replace('\\', '/');
        while (norm.startsWith("./")) norm = norm.substring(2);
        if (norm.startsWith("/") || norm.contains("../") || "..".equals(norm)) {
            throw new IOException("path traversal rejected: " + entryName);
        }
        File out = new File(root, norm);
        String rootCanon = root.getCanonicalPath();
        String outCanon = out.getCanonicalPath();
        if (!outCanon.equals(rootCanon) && !outCanon.startsWith(rootCanon + File.separator)) {
            throw new IOException("escaped root: " + entryName);
        }
        return out;
    }

    private static void unpackZip(File zipFile, File stageRoot) throws IOException {
        ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(zipFile)));
        try {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = zis.getNextEntry()) != null) {
                File out = safeDest(stageRoot, e.getName());
                if (e.isDirectory()) {
                    out.mkdirs();
                } else {
                    File p = out.getParentFile();
                    if (p != null && !p.isDirectory()) p.mkdirs();
                    FileOutputStream fos = new FileOutputStream(out);
                    try {
                        int n;
                        while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                    } finally {
                        fos.close();
                    }
                }
                zis.closeEntry();
            }
        } finally {
            zis.close();
        }
    }

    private static void unpackTar(InputStream in, File stageRoot) throws IOException {
        byte[] hdr = new byte[512];
        byte[] buf = new byte[8192];
        while (readExact(in, hdr, 512) == 512) {
            boolean zero = true;
            for (int i = 0; i < 512; i++) {
                if (hdr[i] != 0) { zero = false; break; }
            }
            if (zero) break;
            String name = tarStr(hdr, 0, 100);
            String prefix = tarStr(hdr, 345, 155);
            if (!prefix.isEmpty()) name = prefix + "/" + name;
            long size = tarOctal(hdr, 124, 12);
            byte type = hdr[156];
            if (name.equals("./") || name.equals(".")) {
                skipFully(in, pad512(size));
                continue;
            }
            if (type == '2' || type == '1') {
                // 跳过符号链接/硬链接，防越界链接攻击
                skipFully(in, pad512(size));
                continue;
            }
            if (type == '5' || name.endsWith("/")) {
                File d = safeDest(stageRoot, name);
                d.mkdirs();
                skipFully(in, pad512(size));
                continue;
            }
            if (type == 0 || type == '0') {
                File out = safeDest(stageRoot, name);
                File p = out.getParentFile();
                if (p != null && !p.isDirectory()) p.mkdirs();
                FileOutputStream fos = new FileOutputStream(out);
                try {
                    long rem = size;
                    while (rem > 0) {
                        int want = (int) Math.min(buf.length, rem);
                        int n = in.read(buf, 0, want);
                        if (n <= 0) throw new IOException("unexpected tar EOF");
                        fos.write(buf, 0, n);
                        rem -= n;
                    }
                } finally {
                    fos.close();
                }
                long pad = (512 - (size % 512)) % 512;
                if (pad > 0) skipFully(in, pad);
            } else {
                // Pax headers ('x', 'g', etc.)
                skipFully(in, pad512(size));
            }
        }
    }

    private static long pad512(long size) {
        long rem = size % 512;
        return rem == 0 ? size : size + (512 - rem);
    }

    private static int readExact(InputStream in, byte[] dst, int len) throws IOException {
        int off = 0;
        while (off < len) {
            int n = in.read(dst, off, len - off);
            if (n < 0) return off;
            off += n;
        }
        return off;
    }

    private static void skipFully(InputStream in, long n) throws IOException {
        byte[] tmp = new byte[4096];
        long rem = n;
        while (rem > 0) {
            int r = in.read(tmp, 0, (int) Math.min(tmp.length, rem));
            if (r < 0) break;
            rem -= r;
        }
    }

    private static String tarStr(byte[] b, int off, int len) throws IOException {
        int end = off;
        int max = off + len;
        while (end < max && b[end] != 0) end++;
        return new String(b, off, end - off, "UTF-8").trim();
    }

    private static long tarOctal(byte[] b, int off, int len) {
        long val = 0;
        for (int i = off; i < off + len; i++) {
            byte c = b[i];
            if (c == 0 || c == ' ') {
                if (val != 0) break;
                continue;
            }
            if (c >= '0' && c <= '7') val = (val << 3) + (c - '0');
        }
        return val;
    }

    private static boolean copyRec(File src, File dst) {
        try {
            if (src.isDirectory()) {
                if (!dst.isDirectory() && !dst.mkdirs()) return false;
                dst.setReadable(true, false);
                dst.setExecutable(true, false);
                File[] ch = src.listFiles();
                if (ch != null) {
                    for (File c : ch) {
                        if (!copyRec(c, new File(dst, c.getName()))) return false;
                    }
                }
                return true;
            }
            FileInputStream in = new FileInputStream(src);
            FileOutputStream out = new FileOutputStream(dst);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } finally {
                in.close();
                out.close();
            }
            dst.setReadable(true, false);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean deleteRec(File f) {
        if (f == null || !f.exists()) return false;
        if (f.isDirectory()) {
            File[] ch = f.listFiles();
            if (ch != null) {
                for (File c : ch) deleteRec(c);
            }
        }
        return f.delete();
    }
}
