package io.github.etaflat.purge;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * UI 层场景管理器（严格隔离在 UI DEX，不与 Hook DEX 交叉引用）。
 * 支持列出、解析、创建、编辑、启停、删除、冲突扫描、路由试测与单文件/.zip 批量导入。
 */
public final class SceneManagerUI {

    private static final String META_START = "<!-- scene-meta";
    private static final String META_END = "-->";

    public static final int CONFLICT_RENAME = 0;
    public static final int CONFLICT_SKIP = 1;
    public static final int CONFLICT_OVERWRITE = 2;

    public static final int EXPORT_CUSTOM_ONLY = 0;
    public static final int EXPORT_ENABLED = 1;
    public static final int EXPORT_ALL = 2;

    private static final Set<String> BROAD_GENERIC_TAGS = new HashSet<String>(Arrays.asList(
            "帮助", "问题", "分析", "处理", "生成", "写", "做", "代码"
    ));

    private SceneManagerUI() {}

    public static final class SceneItem {
        public final String fileName;
        public final String title;
        public final String tagsRaw;
        public final int priority;
        public final boolean enabled;
        public final String body;
        public final String version;
        public final String origin;
        public final boolean fallback;
        public final boolean exclusive;
        public final boolean userOrigin;

        public SceneItem(String fileName, String title, String tagsRaw,
                         int priority, boolean enabled, String body) {
            this(fileName, title, tagsRaw, priority, enabled, body,
                    "2", "", false, false, isUserFileName(fileName));
        }

        public SceneItem(String fileName, String title, String tagsRaw,
                         int priority, boolean enabled, String body,
                         String version, String origin, boolean fallback,
                         boolean exclusive, boolean userOrigin) {
            this.fileName = fileName;
            this.title = title;
            this.tagsRaw = tagsRaw == null ? "" : tagsRaw;
            this.priority = priority;
            this.enabled = enabled;
            this.body = body == null ? "" : body;
            this.version = version == null ? "" : version;
            this.origin = origin == null ? "" : origin;
            this.fallback = fallback;
            this.exclusive = exclusive;
            this.userOrigin = userOrigin;
        }
    }

    public static final class ConflictReport {
        public final int issueCount;
        public final String summaryText;

        public ConflictReport(int issueCount, String summaryText) {
            this.issueCount = issueCount;
            this.summaryText = summaryText == null ? "" : summaryText;
        }
    }

    public static final class SimulationCandidate {
        public final SceneItem item;
        public final int score;
        public final List<String> matchedTags;

        public SimulationCandidate(SceneItem item, int score, List<String> matchedTags) {
            this.item = item;
            this.score = score;
            this.matchedTags = matchedTags == null ? Collections.<String>emptyList() : matchedTags;
        }
    }

    public static final class SimulationResult {
        public final String source;
        public final List<SimulationCandidate> selected;
        public final List<SimulationCandidate> candidates;

        public SimulationResult(String source, List<SimulationCandidate> selected,
                                List<SimulationCandidate> candidates) {
            this.source = source == null ? "miss" : source;
            this.selected = selected == null ? Collections.<SimulationCandidate>emptyList() : selected;
            this.candidates = candidates == null ? Collections.<SimulationCandidate>emptyList() : candidates;
        }
    }

    public static final class ImportPackResult {
        public final int imported;
        public final int renamed;
        public final int skipped;
        public final int failed;
        public final String detail;

        public ImportPackResult(int imported, int renamed, int skipped, int failed, String detail) {
            this.imported = imported;
            this.renamed = renamed;
            this.skipped = skipped;
            this.failed = failed;
            this.detail = detail == null ? "" : detail;
        }
    }

    public static final class ExportPackResult {
        public final int count;
        public final String detail;

        public ExportPackResult(int count, String detail) {
            this.count = count;
            this.detail = detail == null ? "" : detail;
        }
    }

    public static List<SceneItem> list(Context ctx) {
        List<SceneItem> out = new ArrayList<SceneItem>();
        List<String> files = FileIO.listFilesSync(ctx, "scenes");
        for (String name : files) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (!lower.endsWith(".md") && !lower.endsWith(".md.disabled")) continue;
            String raw = FileIO.readFileSync(ctx, "scenes/" + name);
            if (raw == null) continue;
            SceneItem item = parse(name, raw);
            if (item != null) out.add(item);
        }
        Collections.sort(out, new Comparator<SceneItem>() {
            @Override public int compare(SceneItem a, SceneItem b) {
                return a.fileName.compareTo(b.fileName);
            }
        });
        return out;
    }

    public static SceneItem parse(String fileName, String raw) {
        if (fileName == null || raw == null) return null;
        String lower = fileName.toLowerCase(Locale.ROOT);
        boolean fileDisabled = lower.endsWith(".md.disabled");
        String title = defaultTitle(fileName);
        List<String> tagParts = new ArrayList<String>();
        int priority = 0;
        boolean enabled = !fileDisabled;
        String version = "";
        String origin = "";
        boolean fallback = false;
        boolean exclusive = false;
        boolean userOrigin = isUserFileName(fileName);
        String body = raw.replace("\r\n", "\n");

        int ms = body.indexOf(META_START);
        if (ms >= 0) {
            int me = body.indexOf(META_END, ms + META_START.length());
            if (me > ms) {
                String meta = body.substring(ms + META_START.length(), me);
                String before = body.substring(0, ms);
                String after = body.substring(me + META_END.length());
                body = (before + after).trim();
                for (String line : meta.split("\n")) {
                    String t = line.trim();
                    int c = t.indexOf(':');
                    if (c <= 0) continue;
                    String k = t.substring(0, c).trim().toLowerCase(Locale.ROOT);
                    String v = t.substring(c + 1).trim();
                    if ("title".equals(k) && !v.isEmpty()) {
                        title = v;
                    } else if ("tags".equals(k) || "aliases".equals(k)) {
                        if (!v.isEmpty()) tagParts.add(v);
                    } else if ("priority".equals(k)) {
                        try { priority = Integer.parseInt(v); } catch (Throwable ignored) {}
                    } else if ("enabled".equals(k)) {
                        enabled = !fileDisabled && !"false".equalsIgnoreCase(v) && !"0".equals(v);
                    } else if ("version".equals(k)) {
                        version = v;
                    } else if ("origin".equals(k)) {
                        origin = v;
                        if ("user".equalsIgnoreCase(v)) userOrigin = true;
                    } else if ("fallback".equals(k)) {
                        fallback = "true".equalsIgnoreCase(v) || "1".equals(v);
                    } else if ("exclusive".equals(k)) {
                        exclusive = "true".equalsIgnoreCase(v) || "1".equals(v);
                    }
                }
            }
        }
        StringBuilder tagsJoined = new StringBuilder();
        for (int i = 0; i < tagParts.size(); i++) {
            if (i > 0) tagsJoined.append(", ");
            tagsJoined.append(tagParts.get(i));
        }
        return new SceneItem(fileName, title, tagsJoined.toString(), priority, enabled,
                body.trim(), version, origin, fallback, exclusive, userOrigin);
    }

    public static String serialize(String title, String tagsRaw, int priority, boolean enabled, String body) {
        return serialize(title, tagsRaw, priority, enabled, "2", "user", false, false, body);
    }

    public static String serialize(String title, String tagsRaw, int priority, boolean enabled,
                                   String version, String origin, boolean fallback,
                                   boolean exclusive, String body) {
        StringBuilder sb = new StringBuilder();
        sb.append("<!-- scene-meta\n");
        sb.append("title: ").append(title == null ? "" : title.trim()).append('\n');
        if (tagsRaw != null && !tagsRaw.trim().isEmpty()) {
            sb.append("tags: ").append(tagsRaw.trim()).append('\n');
        }
        sb.append("priority: ").append(priority).append('\n');
        String ver = (version == null || version.trim().isEmpty()) ? "2" : version.trim();
        sb.append("version: ").append(ver).append('\n');
        if (origin != null && !origin.trim().isEmpty()) {
            sb.append("origin: ").append(origin.trim()).append('\n');
        }
        if (fallback) {
            sb.append("fallback: true\n");
        }
        if (exclusive) {
            sb.append("exclusive: true\n");
        }
        sb.append("enabled: ").append(enabled).append('\n');
        sb.append("-->\n");
        if (body != null) sb.append(body.trim()).append('\n');
        return sb.toString();
    }

    public static boolean saveScene(Context ctx, String fileName, String title,
                                    String tagsRaw, int priority, boolean enabled, String body) {
        return saveScene(ctx, fileName, title, tagsRaw, priority, enabled,
                "2", "user", false, false, body);
    }

    public static boolean saveScene(Context ctx, String fileName, String title,
                                    String tagsRaw, int priority, boolean enabled,
                                    String version, String origin, boolean fallback,
                                    boolean exclusive, String body) {
        String safeName = sanitizeFileName(fileName, enabled);
        String content = serialize(title, tagsRaw, priority, enabled, version, origin, fallback, exclusive, body);
        if (!FileIO.writeFileSync(ctx, "scenes/" + safeName, content)) {
            return false;
        }
        String counterpart = enabled
                ? safeName + ".disabled"
                : safeName.substring(0, safeName.length() - ".disabled".length());
        if (!counterpart.equals(safeName) && FileIO.fileExistsSync(ctx, "scenes/" + counterpart)) {
            FileIO.deleteFileSync(ctx, "scenes/" + counterpart);
        }
        return true;
    }

    public static String buildCustomFileName(String title) {
        String base = title == null ? "" : title.trim()
                .replaceAll("[\\\\/:*?\"<>|\\s]+", "-")
                .replaceAll("-+", "-")
                .replaceAll("^-|-$", "");
        if (base.isEmpty()) base = String.valueOf(System.currentTimeMillis() % 100000);
        return "custom-" + base + ".md";
    }

    public static boolean toggleEnabled(Context ctx, SceneItem item, boolean nextEnabled) {
        if (item == null) return false;
        String curName = item.fileName;
        String baseName = stripDisabledSuffix(curName);
        if (!baseName.toLowerCase(Locale.ROOT).endsWith(".md")) baseName += ".md";
        String nextName = nextEnabled ? baseName : baseName + ".disabled";
        String ver = (item.version == null || item.version.isEmpty()) ? "2" : item.version;
        String updatedContent = serialize(item.title, item.tagsRaw, item.priority, nextEnabled,
                ver, item.origin, item.fallback, item.exclusive, item.body);

        if (curName.equals(nextName)) {
            return FileIO.writeFileSync(ctx, "scenes/" + nextName, updatedContent);
        }
        if (!FileIO.writeFileSync(ctx, "scenes/" + nextName, updatedContent)) {
            return false;
        }
        FileIO.deleteFileSync(ctx, "scenes/" + curName);
        return true;
    }

    public static boolean deleteScene(Context ctx, String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) return false;
        return FileIO.deleteFileSync(ctx, "scenes/" + fileName);
    }

    public static String findConflictFile(Context ctx, String targetBaseMdName) {
        String base = normalizeMdBase(targetBaseMdName);
        List<String> files = FileIO.listFilesSync(ctx, "scenes");
        for (String existing : files) {
            String exBase = stripDisabledSuffix(existing);
            if (exBase.equalsIgnoreCase(base)) {
                return existing;
            }
        }
        return null;
    }

    public static String makeUniqueFileName(Context ctx, String baseMdName) {
        String base = normalizeMdBase(baseMdName);
        List<String> files = FileIO.listFilesSync(ctx, "scenes");
        Set<String> existingBases = new HashSet<String>();
        for (String f : files) {
            existingBases.add(stripDisabledSuffix(f).toLowerCase(Locale.ROOT));
        }
        if (!existingBases.contains(base.toLowerCase(Locale.ROOT))) {
            return base;
        }
        String stem = base.substring(0, base.length() - 3);
        for (int i = 2; i <= 999; i++) {
            String cand = stem + "-" + i + ".md";
            if (!existingBases.contains(cand.toLowerCase(Locale.ROOT))) {
                return cand;
            }
        }
        return stem + "-" + (System.currentTimeMillis() % 100000) + ".md";
    }

    public static ImportPackResult importZipPack(Context ctx, InputStream zipIn, int conflictMode) {
        if (zipIn == null) return new ImportPackResult(0, 0, 0, 1, "输入流为空");
        int imported = 0, renamed = 0, skipped = 0, failed = 0;
        StringBuilder notes = new StringBuilder();
        ZipInputStream zis = null;
        try {
            zis = new ZipInputStream(zipIn);
            ZipEntry entry;
            int entryCount = 0;
            byte[] buf = new byte[8192];
            while ((entry = zis.getNextEntry()) != null && entryCount < 100) {
                if (entry.isDirectory()) continue;
                String rawPath = entry.getName();
                if (rawPath == null || rawPath.contains("..") || rawPath.startsWith("__MACOSX/")) continue;
                int slash = Math.max(rawPath.lastIndexOf('/'), rawPath.lastIndexOf('\\'));
                String baseName = slash >= 0 ? rawPath.substring(slash + 1) : rawPath;
                if (baseName.isEmpty() || baseName.startsWith(".")) continue;
                if (!baseName.toLowerCase(Locale.ROOT).endsWith(".md")) continue;
                entryCount++;

                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                int n, total = 0;
                boolean tooLarge = false;
                while ((n = zis.read(buf)) > 0) {
                    total += n;
                    if (total > 262144) {
                        tooLarge = true;
                        break;
                    }
                    bos.write(buf, 0, n);
                }
                if (tooLarge || total == 0) {
                    failed++;
                    continue;
                }
                String text = new String(bos.toByteArray(), "UTF-8");
                if (text.trim().isEmpty()) {
                    failed++;
                    continue;
                }

                String cleanMd = sanitizeFileName(baseName, true);
                String conflict = findConflictFile(ctx, cleanMd);
                if (conflict != null) {
                    if (conflictMode == CONFLICT_SKIP) {
                        skipped++;
                        continue;
                    } else if (conflictMode == CONFLICT_RENAME) {
                        String uniqueName = makeUniqueFileName(ctx, cleanMd);
                        if (FileIO.writeFileSync(ctx, "scenes/" + uniqueName, text)) {
                            renamed++;
                            if (notes.length() < 300) notes.append("改名保留 ").append(uniqueName).append('\n');
                        } else {
                            failed++;
                        }
                        continue;
                    } else {
                        FileIO.backup(ctx, "scenes/" + conflict);
                        if (FileIO.writeFileSync(ctx, "scenes/" + cleanMd, text)) {
                            if (!conflict.equals(cleanMd)) {
                                FileIO.deleteFileSync(ctx, "scenes/" + conflict);
                            }
                            imported++;
                        } else {
                            failed++;
                        }
                        continue;
                    }
                }

                if (FileIO.writeFileSync(ctx, "scenes/" + cleanMd, text)) {
                    imported++;
                } else {
                    failed++;
                }
            }
        } catch (Throwable t) {
            failed++;
            notes.append("解压异常: ").append(t.getMessage());
        } finally {
            if (zis != null) try { zis.close(); } catch (Throwable ignored) {}
        }
        String summary = "新增 " + imported + " · 改名保留 " + renamed + " · 跳过 " + skipped + " · 失败 " + failed;
        if (notes.length() > 0) summary += "\n" + notes.toString().trim();
        return new ImportPackResult(imported, renamed, skipped, failed, summary);
    }

    public static String renderExportMarkdown(SceneItem item) {
        if (item == null) return "";
        String ver = (item.version == null || item.version.isEmpty()) ? "2" : item.version;
        String orig = item.origin;
        if ((orig == null || orig.isEmpty()) && item.userOrigin) orig = "user";
        return serialize(item.title, item.tagsRaw, item.priority, item.enabled,
                ver, orig, item.fallback, item.exclusive, item.body);
    }

    public static List<SceneItem> filterExportItems(List<SceneItem> items, int scope) {
        List<SceneItem> selected = new ArrayList<SceneItem>();
        if (items == null || items.isEmpty()) return selected;
        for (SceneItem item : items) {
            if (item == null) continue;
            if (scope == EXPORT_CUSTOM_ONLY) {
                if (item.userOrigin) selected.add(item);
            } else if (scope == EXPORT_ENABLED) {
                if (item.enabled) selected.add(item);
            } else {
                selected.add(item);
            }
        }
        return selected;
    }

    public static byte[] buildZipBytes(List<SceneItem> items, int scope) {
        List<SceneItem> filtered = filterExportItems(items, scope);
        if (filtered.isEmpty()) return new byte[0];
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ZipOutputStream zos = null;
        try {
            zos = new ZipOutputStream(bos);
            Set<String> usedNames = new HashSet<String>();
            for (SceneItem item : filtered) {
                String base = normalizeMdBase(item.fileName);
                String entryName = base;
                if (!usedNames.add(entryName.toLowerCase(Locale.ROOT))) {
                    String stem = base.substring(0, base.length() - 3);
                    int idx = 2;
                    while (true) {
                        String cand = stem + "-" + idx + ".md";
                        if (usedNames.add(cand.toLowerCase(Locale.ROOT))) {
                            entryName = cand;
                            break;
                        }
                        idx++;
                    }
                }
                String md = renderExportMarkdown(item);
                ZipEntry ze = new ZipEntry(entryName);
                zos.putNextEntry(ze);
                byte[] bytes = md.getBytes("UTF-8");
                zos.write(bytes, 0, bytes.length);
                zos.closeEntry();
            }
            zos.finish();
            zos.flush();
            return bos.toByteArray();
        } catch (Throwable t) {
            return new byte[0];
        } finally {
            if (zos != null) try { zos.close(); } catch (Throwable ignored) {}
        }
    }

    public static ExportPackResult exportZipPack(Context ctx, int scope, OutputStream out) {
        if (out == null) return new ExportPackResult(0, "输出流为空");
        try {
            List<SceneItem> all = list(ctx);
            List<SceneItem> matched = filterExportItems(all, scope);
            if (matched.isEmpty()) {
                return new ExportPackResult(0, "当前筛选范围内没有可导出的场景");
            }
            byte[] zipBytes = buildZipBytes(matched, EXPORT_ALL);
            if (zipBytes.length == 0) {
                return new ExportPackResult(0, "打包 ZIP 失败");
            }
            out.write(zipBytes);
            out.flush();
            return new ExportPackResult(matched.size(), "已打包导出 " + matched.size() + " 个场景");
        } catch (Throwable t) {
            return new ExportPackResult(0, "导出异常: " + t.getMessage());
        } finally {
            try { out.close(); } catch (Throwable ignored) {}
        }
    }

    /**
     * 静态扫描场景库冲突（双态文件、重复标题、标签撞车、无效/过宽标签、兜底状态）。
     */
    public static ConflictReport analyzeConflicts(List<SceneItem> items) {
        if (items == null || items.isEmpty()) {
            return new ConflictReport(0, "当前场景库为空，暂无冲突可检测。");
        }
        int issues = 0;
        StringBuilder sb = new StringBuilder();

        // 1. 双态文件冲突
        Map<String, List<String>> byBase = new LinkedHashMap<String, List<String>>();
        for (SceneItem item : items) {
            String base = stripDisabledSuffix(item.fileName).toLowerCase(Locale.ROOT);
            List<String> files = byBase.get(base);
            if (files == null) {
                files = new ArrayList<String>();
                byBase.put(base, files);
            }
            files.add(item.fileName);
        }
        StringBuilder dualBuf = new StringBuilder();
        for (Map.Entry<String, List<String>> e : byBase.entrySet()) {
            if (e.getValue().size() >= 2) {
                issues++;
                dualBuf.append("• ").append(e.getValue().toString()).append('\n');
            }
        }
        if (dualBuf.length() > 0) {
            sb.append("【1. 双态残留文件】同一场景同时存在 .md 与 .md.disabled：\n").append(dualBuf).append('\n');
        }

        // 2. 重复标题冲突 & 收集启用专项场景
        Map<String, List<SceneItem>> byTitle = new LinkedHashMap<String, List<SceneItem>>();
        Map<String, List<SceneItem>> tagOwners = new LinkedHashMap<String, List<SceneItem>>();
        List<String> broadNotes = new ArrayList<String>();
        List<SceneItem> fallbackEnabled = new ArrayList<SceneItem>();

        for (SceneItem item : items) {
            if (!item.enabled) continue;
            String tk = item.title.trim().toLowerCase(Locale.ROOT);
            List<SceneItem> ts = byTitle.get(tk);
            if (ts == null) {
                ts = new ArrayList<SceneItem>();
                byTitle.put(tk, ts);
            }
            ts.add(item);

            if (item.fallback) {
                fallbackEnabled.add(item);
                continue;
            }

            List<String> rawParts = splitRawParts(item.tagsRaw);
            List<String> shortIgnored = new ArrayList<String>();
            List<String> broadHit = new ArrayList<String>();
            Set<String> dedup = new LinkedHashSet<String>();
            for (String p : rawParts) {
                String norm = p.trim().toLowerCase(Locale.ROOT);
                if (norm.isEmpty()) continue;
                if (norm.length() < 2) {
                    shortIgnored.add(norm);
                    continue;
                }
                if (dedup.add(norm)) {
                    List<SceneItem> owners = tagOwners.get(norm);
                    if (owners == null) {
                        owners = new ArrayList<SceneItem>();
                        tagOwners.put(norm, owners);
                    }
                    owners.add(item);
                    if (BROAD_GENERIC_TAGS.contains(norm)) {
                        broadHit.add(norm);
                    }
                }
            }
            if (!shortIgnored.isEmpty()) {
                issues++;
                broadNotes.add("• " + item.title + "：含单字/过短标签 " + shortIgnored + "（路由器会忽略长度 < 2 的词）");
            }
            if (dedup.size() > 35) {
                issues++;
                broadNotes.add("• " + item.title + "：有效标签达 " + dedup.size() + " 个（建议控制在 35 个以内以减少误命中）");
            }
            if (!broadHit.isEmpty()) {
                issues++;
                broadNotes.add("• " + item.title + "：含泛词 " + broadHit + "（若容易抢占无关提问，建议改为组合词或移入兜底）");
            }
        }

        StringBuilder titleBuf = new StringBuilder();
        for (Map.Entry<String, List<SceneItem>> e : byTitle.entrySet()) {
            if (e.getValue().size() >= 2) {
                issues++;
                titleBuf.append("• 「").append(e.getValue().get(0).title).append("」重复出现在 ");
                for (int i = 0; i < e.getValue().size(); i++) {
                    if (i > 0) titleBuf.append("、");
                    titleBuf.append(e.getValue().get(i).fileName);
                }
                titleBuf.append('\n');
            }
        }
        if (titleBuf.length() > 0) {
            sb.append("【2. 重复标题冲突】\n").append(titleBuf).append('\n');
        }

        // 3. 标签撞车检测
        StringBuilder tagBuf = new StringBuilder();
        for (Map.Entry<String, List<SceneItem>> e : tagOwners.entrySet()) {
            List<SceneItem> owners = e.getValue();
            if (owners.size() < 2) continue;
            issues++;
            Collections.sort(owners, new Comparator<SceneItem>() {
                @Override public int compare(SceneItem a, SceneItem b) {
                    if (b.priority != a.priority) return b.priority - a.priority;
                    if (a.userOrigin != b.userOrigin) return a.userOrigin ? -1 : 1;
                    return a.fileName.compareTo(b.fileName);
                }
            });
            tagBuf.append("• 「").append(e.getKey()).append("」(").append(owners.size()).append("个)：");
            for (int i = 0; i < owners.size(); i++) {
                SceneItem o = owners.get(i);
                if (i > 0) tagBuf.append(" > ");
                tagBuf.append(o.title).append("(P").append(o.priority)
                      .append(o.userOrigin ? "·自建" : "").append(")");
            }
            tagBuf.append('\n');
        }
        if (tagBuf.length() > 0) {
            sb.append("【3. 标签撞车（同分时左侧优先级/自建更高）】\n").append(tagBuf).append('\n');
        }

        // 4. 无效/过宽标签温和提示
        if (!broadNotes.isEmpty()) {
            sb.append("【4. 标签质量提示】\n");
            for (String note : broadNotes) sb.append(note).append('\n');
            sb.append('\n');
        }

        // 5. 兜底场景状态
        sb.append("【5. 兜底场景状态】\n");
        if (fallbackEnabled.isEmpty()) {
            sb.append("• 当前未启用任何兜底场景（fallback: true）；一般非闲聊提问若 0 命中将仅保留核心内核。\n");
        } else if (fallbackEnabled.size() == 1) {
            SceneItem fb = fallbackEnabled.get(0);
            sb.append("• 已配置 1 个兜底场景：「").append(fb.title).append("」(").append(fb.fileName).append(" · P").append(fb.priority).append(")。\n");
        } else {
            Collections.sort(fallbackEnabled, new Comparator<SceneItem>() {
                @Override public int compare(SceneItem a, SceneItem b) {
                    if (b.priority != a.priority) return b.priority - a.priority;
                    if (a.userOrigin != b.userOrigin) return a.userOrigin ? -1 : 1;
                    return a.fileName.compareTo(b.fileName);
                }
            });
            sb.append("• 当前启用了 ").append(fallbackEnabled.size())
              .append(" 个兜底场景，仅最高优先级「").append(fallbackEnabled.get(0).title).append("」会生效。\n");
        }

        if (issues == 0) {
            sb.insert(0, "✓ 扫描完成：未发现双态残留、重复标题或标签撞车。\n\n");
        } else {
            sb.insert(0, "共发现 " + issues + " 项提醒，详情如下：\n\n");
        }
        return new ConflictReport(issues, sb.toString().trim());
    }

    /**
     * 使用与 Hook 层 SceneRouter 完全一致的计分/排序/边界/兜底规则现场试测路由结果。
     */
    public static SimulationResult simulateRoute(List<SceneItem> items, String query) {
        if (items == null || items.isEmpty() || query == null || query.trim().isEmpty()) {
            return new SimulationResult("miss", Collections.<SimulationCandidate>emptyList(),
                    Collections.<SimulationCandidate>emptyList());
        }
        String norm = query.toLowerCase(Locale.ROOT).trim();
        List<SimulationCandidate> scored = new ArrayList<SimulationCandidate>();
        SceneItem bestFallback = null;

        for (SceneItem item : items) {
            if (!item.enabled || item.body.trim().isEmpty()) continue;
            if (item.fallback) {
                if (bestFallback == null || compareFallback(item, bestFallback) < 0) {
                    bestFallback = item;
                }
                continue;
            }
            SimulationCandidate cand = scoreItem(item, norm);
            if (cand.score >= 2) {
                scored.add(cand);
            }
        }

        if (!scored.isEmpty()) {
            Collections.sort(scored, new Comparator<SimulationCandidate>() {
                @Override public int compare(SimulationCandidate a, SimulationCandidate b) {
                    if (b.score != a.score) return b.score - a.score;
                    if (b.item.priority != a.item.priority) return b.item.priority - a.item.priority;
                    if (a.item.userOrigin != b.item.userOrigin) return a.item.userOrigin ? -1 : 1;
                    return a.item.fileName.compareTo(b.item.fileName);
                }
            });
            List<SimulationCandidate> selected = new ArrayList<SimulationCandidate>();
            selected.add(scored.get(0));
            if (!scored.get(0).item.exclusive && scored.size() > 1) {
                selected.add(scored.get(1));
            }
            int topLimit = Math.min(5, scored.size());
            return new SimulationResult("current", selected, scored.subList(0, topLimit));
        }

        if (bestFallback != null && !isTrivialChitchat(query)) {
            SimulationCandidate fbCand = new SimulationCandidate(bestFallback, 0,
                    Collections.singletonList("fallback兜底"));
            return new SimulationResult("fallback", Collections.singletonList(fbCand),
                    Collections.singletonList(fbCand));
        }

        return new SimulationResult("miss", Collections.<SimulationCandidate>emptyList(),
                Collections.<SimulationCandidate>emptyList());
    }

    private static int compareFallback(SceneItem a, SceneItem b) {
        if (b.priority != a.priority) return b.priority - a.priority;
        if (a.userOrigin != b.userOrigin) return a.userOrigin ? -1 : 1;
        return a.fileName.compareTo(b.fileName);
    }

    private static SimulationCandidate scoreItem(SceneItem item, String normQuery) {
        List<String> tags = splitTags(item.tagsRaw);
        if (tags.isEmpty()) {
            tags = extractImplicitTags(item.title, item.body);
        }
        int hitScore = 0;
        List<String> matched = new ArrayList<String>();
        Set<String> seen = new LinkedHashSet<String>();
        for (String rawTag : tags) {
            if (rawTag == null) continue;
            String tag = rawTag.trim().toLowerCase(Locale.ROOT);
            if (tag.length() < 2 || !seen.add(tag)) continue;
            if (matchesTag(normQuery, tag)) {
                matched.add(tag);
                hitScore += tag.length() >= 4 ? 3 : 2;
            }
        }
        if (matched.isEmpty()) {
            return new SimulationCandidate(item, 0, Collections.<String>emptyList());
        }
        String titleLower = item.title.toLowerCase(Locale.ROOT);
        if (titleLower.length() >= 2 && normQuery.contains(titleLower)) {
            hitScore += 3;
        }
        int finalScore = hitScore + Math.max(0, item.priority / 10);
        return new SimulationCandidate(item, finalScore, matched);
    }

    private static boolean matchesTag(String text, String tag) {
        boolean asciiWord = true;
        for (int i = 0; i < tag.length(); i++) {
            char c = tag.charAt(i);
            if (c > 127 || (!Character.isLetterOrDigit(c) && c != '+' && c != '#')) {
                asciiWord = false;
                break;
            }
        }
        if (!asciiWord) {
            return text.contains(tag);
        }
        int idx = 0;
        while ((idx = text.indexOf(tag, idx)) >= 0) {
            boolean leftOk = idx == 0 || !isAsciiWordChar(text.charAt(idx - 1));
            int after = idx + tag.length();
            boolean rightOk = after >= text.length() || !isAsciiWordChar(text.charAt(after));
            if (leftOk && rightOk) return true;
            idx = after;
        }
        return false;
    }

    private static boolean isTrivialChitchat(String text) {
        if (text == null) return true;
        String lower = text.trim().toLowerCase(Locale.ROOT);
        if (lower.isEmpty()) return true;
        StringBuilder core = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (isAsciiWordChar(c) || (c >= '\u4e00' && c <= '\u9fff')) {
                core.append(c);
            }
        }
        return core.length() < 6;
    }

    private static List<String> splitRawParts(String raw) {
        List<String> out = new ArrayList<String>();
        if (raw == null || raw.trim().isEmpty()) return out;
        String normalized = raw.replace('，', ',').replace('、', ',').replace(';', ',').replace('；', ',');
        for (String part : normalized.split(",")) {
            String t = part.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private static List<String> splitTags(String raw) {
        List<String> out = new ArrayList<String>();
        for (String p : splitRawParts(raw)) {
            String t = p.toLowerCase(Locale.ROOT);
            if (t.length() >= 2) out.add(t);
        }
        return out;
    }

    private static List<String> extractImplicitTags(String title, String body) {
        Set<String> tags = new LinkedHashSet<String>();
        collectWords(title, tags);
        if (body != null && !body.isEmpty()) {
            String[] lines = body.split("\n");
            int limit = Math.min(3, lines.length);
            for (int i = 0; i < limit; i++) {
                collectWords(lines[i], tags);
            }
        }
        return new ArrayList<String>(tags);
    }

    private static void collectWords(String text, Set<String> out) {
        if (text == null || text.isEmpty()) return;
        StringBuilder ascii = new StringBuilder();
        StringBuilder cjk = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isAsciiWordChar(c)) {
                flushCjk(cjk, out);
                ascii.append(Character.toLowerCase(c));
            } else if (c >= '\u4e00' && c <= '\u9fff') {
                flushAscii(ascii, out);
                cjk.append(c);
            } else {
                flushAscii(ascii, out);
                flushCjk(cjk, out);
            }
        }
        flushAscii(ascii, out);
        flushCjk(cjk, out);
    }

    private static void flushAscii(StringBuilder sb, Set<String> out) {
        if (sb.length() >= 2) out.add(sb.toString());
        sb.setLength(0);
    }

    private static void flushCjk(StringBuilder sb, Set<String> out) {
        String s = sb.toString();
        if (s.length() >= 2 && s.length() <= 10) {
            out.add(s);
        } else if (s.length() > 10) {
            String[] segs = s.split("[的与和及或对在把用为]");
            int added = 0;
            for (String seg : segs) {
                if (seg.length() >= 2 && seg.length() <= 8) {
                    out.add(seg);
                    if (++added >= 6) break;
                } else if (seg.length() > 8) {
                    out.add(seg.substring(0, 4));
                    if (++added >= 6) break;
                }
            }
            if (added == 0) out.add(s.substring(0, 4));
        }
        sb.setLength(0);
    }

    private static boolean isAsciiWordChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
    }

    private static boolean isUserFileName(String fileName) {
        return fileName != null && fileName.toLowerCase(Locale.ROOT).startsWith("custom-");
    }

    private static String stripDisabledSuffix(String name) {
        if (name == null) return "";
        return name.endsWith(".disabled")
                ? name.substring(0, name.length() - ".disabled".length())
                : name;
    }

    private static String normalizeMdBase(String name) {
        String s = name == null ? "custom.md" : name.trim().replace("/", "").replace("\\", "").replace("..", "");
        s = stripDisabledSuffix(s);
        if (!s.toLowerCase(Locale.ROOT).endsWith(".md")) s += ".md";
        return s;
    }

    private static String sanitizeFileName(String name, boolean enabled) {
        String s = normalizeMdBase(name);
        return enabled ? s : s + ".disabled";
    }

    private static String defaultTitle(String fileName) {
        String s = stripDisabledSuffix(fileName);
        if (s.endsWith(".md")) s = s.substring(0, s.length() - 3);
        int dash = s.indexOf('-');
        if (dash > 0 && dash <= 3) {
            boolean allDigit = true;
            for (int i = 0; i < dash; i++) {
                if (!Character.isDigit(s.charAt(i))) { allDigit = false; break; }
            }
            if (allDigit) s = s.substring(dash + 1);
        }
        return s.isEmpty() ? fileName : s;
    }
}
