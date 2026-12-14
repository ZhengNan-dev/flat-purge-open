package io.github.etaflat.purge;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 按需场景解析与智能路由器（Hook 层）。
 * - 支持带 <!-- scene-meta ... --> 的标准场景文件，也兼容用户直接放入的零元数据纯 .md 文件。
 * - 在每轮请求发送前按用户最新提问动态匹配最相关的 0~2 个场景并幂等挂载/剥离，绝不把无关内容塞进上下文。
 */
public final class SceneRouter {

    public static final String ROUTE_START = "\n\n<!-- purge-routed-scenes -->\n";
    public static final String ROUTE_END = "\n<!-- /purge-routed-scenes -->";

    private static final String META_START = "<!-- scene-meta";
    private static final String META_END = "-->";

    private SceneRouter() {}

    public static final class SceneEntry {
        public final String fileName;
        public final String title;
        public final List<String> tags;
        public final int priority;
        public final boolean enabled;
        public final String body;
        public final boolean fallback;
        public final boolean userOrigin;
        public final boolean exclusive;
        public final String version;

        public SceneEntry(String fileName, String title, List<String> tags,
                          int priority, boolean enabled, String body) {
            this(fileName, title, tags, priority, enabled, body,
                    false, isUserFileName(fileName), false, "");
        }

        public SceneEntry(String fileName, String title, List<String> tags,
                          int priority, boolean enabled, String body,
                          boolean fallback, boolean userOrigin, boolean exclusive, String version) {
            this.fileName = fileName;
            this.title = title;
            this.tags = tags;
            this.priority = priority;
            this.enabled = enabled;
            this.body = body;
            this.fallback = fallback;
            this.userOrigin = userOrigin;
            this.exclusive = exclusive;
            this.version = version == null ? "" : version;
        }
    }

    public static final class RouteOutcome {
        public final boolean evaluated;
        public final String source;
        public final List<String> titles;

        public RouteOutcome(boolean evaluated, String source, List<String> titles) {
            this.evaluated = evaluated;
            this.source = source == null ? "skip" : source;
            this.titles = titles == null ? Collections.<String>emptyList() : titles;
        }
    }

    private static final class ScoredScene {
        final SceneEntry entry;
        final int score;

        ScoredScene(SceneEntry entry, int score) {
            this.entry = entry;
            this.score = score;
        }
    }

    /**
     * 解析单个场景文件，兼容带 scene-meta 头与无头部纯 Markdown 文件。
     */
    public static SceneEntry parseScene(String fileName, String raw) {
        if (fileName == null || raw == null) return null;
        String lowerName = fileName.toLowerCase(Locale.ROOT);
        boolean fileDisabled = lowerName.endsWith(".md.disabled");
        if (!lowerName.endsWith(".md") && !fileDisabled) return null;

        String title = defaultTitleFromFile(fileName);
        List<String> tags = new ArrayList<String>();
        int priority = 0;
        boolean enabled = !fileDisabled;
        boolean fallback = false;
        boolean exclusive = false;
        boolean userOrigin = isUserFileName(fileName);
        String version = "";
        String body = raw.replace("\r\n", "\n");

        int ms = body.indexOf(META_START);
        if (ms >= 0) {
            int me = body.indexOf(META_END, ms + META_START.length());
            if (me > ms) {
                String metaBlock = body.substring(ms + META_START.length(), me);
                String before = body.substring(0, ms);
                String after = body.substring(me + META_END.length());
                body = (before + after).trim();

                for (String line : metaBlock.split("\n")) {
                    String t = line.trim();
                    if (t.isEmpty()) continue;
                    int colon = t.indexOf(':');
                    if (colon <= 0) continue;
                    String k = t.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                    String v = t.substring(colon + 1).trim();
                    if ("title".equals(k) && !v.isEmpty()) {
                        title = v;
                    } else if ("tags".equals(k) || "aliases".equals(k)) {
                        tags.addAll(splitTags(v));
                    } else if ("priority".equals(k)) {
                        try { priority = Integer.parseInt(v); } catch (Throwable ignored) {}
                    } else if ("enabled".equals(k)) {
                        enabled = !fileDisabled && !"false".equalsIgnoreCase(v) && !"0".equals(v);
                    } else if ("fallback".equals(k)) {
                        fallback = "true".equalsIgnoreCase(v) || "1".equals(v);
                    } else if ("exclusive".equals(k)) {
                        exclusive = "true".equalsIgnoreCase(v) || "1".equals(v);
                    } else if ("origin".equals(k)) {
                        if ("user".equalsIgnoreCase(v)) userOrigin = true;
                    } else if ("version".equals(k)) {
                        version = v;
                    }
                }
            }
        }

        body = body.trim();
        if (tags.isEmpty()) {
            tags.addAll(extractImplicitTags(title, body));
        }

        return new SceneEntry(fileName, title, Collections.unmodifiableList(tags),
                priority, enabled, body, fallback, userOrigin, exclusive, version);
    }

    public static List<SceneEntry> loadEnabledScenes(String scenesDir) {
        List<SceneEntry> list = new ArrayList<SceneEntry>();
        try {
            File d = new File(scenesDir);
            if (!d.isDirectory()) return list;
            File[] fs = d.listFiles();
            if (fs == null || fs.length == 0) return list;
            Arrays.sort(fs, new Comparator<File>() {
                @Override public int compare(File a, File b) {
                    return a.getName().compareTo(b.getName());
                }
            });
            for (File f : fs) {
                String n = f.getName();
                if (!f.isFile() || n.startsWith(".")) continue;
                if (!n.toLowerCase(Locale.ROOT).endsWith(".md")) continue;
                String raw = Config.readFile(f.getAbsolutePath());
                if (raw == null || raw.trim().isEmpty()) continue;
                SceneEntry entry = parseScene(n, raw);
                if (entry != null && entry.enabled && !entry.body.isEmpty()) {
                    list.add(entry);
                }
            }
        } catch (Throwable ignored) {}
        return list;
    }

    public static String renderAllEnabled(String scenesDir) {
        List<SceneEntry> list = loadEnabledScenes(scenesDir);
        if (list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append("\n\n");
            sb.append(list.get(i).body);
        }
        return sb.toString().trim();
    }

    /**
     * 基于提问文本匹配前 maxCount 个常规专项场景（排除 fallback 兜底场景）；无足够把握时返回空列表。
     */
    public static List<SceneEntry> matchScenes(List<SceneEntry> scenes, String userText, int maxCount) {
        if (scenes == null || scenes.isEmpty() || userText == null) return Collections.emptyList();
        String norm = userText.toLowerCase(Locale.ROOT).trim();
        if (norm.isEmpty()) return Collections.emptyList();

        List<ScoredScene> scored = new ArrayList<ScoredScene>();
        for (SceneEntry entry : scenes) {
            if (!entry.enabled || entry.fallback || entry.body.isEmpty()) continue;
            int score = scoreEntry(entry, norm);
            if (score >= 2) {
                scored.add(new ScoredScene(entry, score));
            }
        }
        if (scored.isEmpty()) return Collections.emptyList();

        Collections.sort(scored, new Comparator<ScoredScene>() {
            @Override public int compare(ScoredScene a, ScoredScene b) {
                if (b.score != a.score) return b.score - a.score;
                if (b.entry.priority != a.entry.priority) return b.entry.priority - a.entry.priority;
                if (a.entry.userOrigin != b.entry.userOrigin) return a.entry.userOrigin ? -1 : 1;
                return a.entry.fileName.compareTo(b.entry.fileName);
            }
        });

        if (scored.get(0).entry.exclusive) {
            return Collections.singletonList(scored.get(0).entry);
        }

        int limit = Math.min(Math.max(1, maxCount), scored.size());
        List<SceneEntry> out = new ArrayList<SceneEntry>(limit);
        for (int i = 0; i < limit; i++) {
            out.add(scored.get(i).entry);
        }
        return out;
    }

    /**
     * 在请求消息列表的首条 system 消息上幂等更新当前轮次的按需路由场景。
     * 返回命中的场景标题列表（若无命中或模式非 auto，返回空列表）。
     */
    public static List<String> applyToMessages(JSONArray messages, String mode, String scenesDir) {
        return applyToMessagesDetailed(messages, mode, scenesDir).titles;
    }

    /**
     * 三层按需路由（L1 当前提问精确/模糊匹配 -> L2 短追问多轮上下文继承 -> L3 非闲聊兜底）并返回详细路由结果。
     */
    public static RouteOutcome applyToMessagesDetailed(JSONArray messages, String mode, String scenesDir) {
        if (messages == null || messages.length() == 0) {
            return new RouteOutcome(false, "skip", Collections.<String>emptyList());
        }
        JSONObject sysMsg = null;
        for (int i = 0; i < messages.length(); i++) {
            JSONObject m = messages.optJSONObject(i);
            if (m != null && "system".equals(m.optString("role"))) {
                sysMsg = m;
                break;
            }
        }
        if (sysMsg == null) {
            return new RouteOutcome(false, "skip", Collections.<String>emptyList());
        }

        String content = sysMsg.optString("content", "");
        // 仅主对话请求带 <!-- eta-purge: 标记；跳过后台标题生成/摘要等非主会话请求
        if (!content.contains("<!-- eta-purge:")) {
            return new RouteOutcome(false, "skip", Collections.<String>emptyList());
        }
        String stripped = stripRoutedBlock(content);

        if (!Config.SCENE_MODE_AUTO.equalsIgnoreCase(mode)) {
            if (!stripped.equals(content)) {
                try { sysMsg.put("content", stripped); } catch (Throwable ignored) {}
            }
            return new RouteOutcome(false, "skip", Collections.<String>emptyList());
        }

        List<String> recentUsers = extractRecentUserTexts(messages, 4);
        if (recentUsers.isEmpty()) {
            if (!stripped.equals(content)) {
                try { sysMsg.put("content", stripped); } catch (Throwable ignored) {}
            }
            return new RouteOutcome(false, "skip", Collections.<String>emptyList());
        }

        List<SceneEntry> all = loadEnabledScenes(scenesDir);
        String latestUser = recentUsers.get(0);
        String source = "current";
        List<SceneEntry> matched = matchScenes(all, latestUser, 2);

        if (matched.isEmpty() && recentUsers.size() > 1 && isFollowUpTurn(latestUser)) {
            for (int i = 1; i < recentUsers.size(); i++) {
                List<SceneEntry> prevMatched = matchScenes(all, recentUsers.get(i), 2);
                if (!prevMatched.isEmpty()) {
                    matched = prevMatched;
                    source = "context";
                    break;
                }
            }
        }

        if (matched.isEmpty() && !isTrivialChitchat(latestUser)) {
            SceneEntry fb = matchFallback(all);
            if (fb != null) {
                matched = Collections.singletonList(fb);
                source = "fallback";
            }
        }

        if (matched.isEmpty()) {
            if (!stripped.equals(content)) {
                try { sysMsg.put("content", stripped); } catch (Throwable ignored) {}
            }
            return new RouteOutcome(true, "miss", Collections.<String>emptyList());
        }

        StringBuilder block = new StringBuilder();
        block.append(ROUTE_START);
        block.append("[当前任务参考标准]\n\n");
        List<String> titles = new ArrayList<String>(matched.size());
        for (int i = 0; i < matched.size(); i++) {
            SceneEntry e = matched.get(i);
            if (i > 0) block.append("\n\n");
            block.append(e.body);
            titles.add(e.title);
        }
        block.append(ROUTE_END);

        try {
            sysMsg.put("content", stripped + block.toString());
        } catch (Throwable ignored) {}
        return new RouteOutcome(true, source, titles);
    }

    public static SceneEntry matchFallback(List<SceneEntry> scenes) {
        if (scenes == null || scenes.isEmpty()) return null;
        SceneEntry best = null;
        for (SceneEntry entry : scenes) {
            if (!entry.enabled || !entry.fallback || entry.body.isEmpty()) continue;
            if (best == null || compareFallbackPriority(entry, best) < 0) {
                best = entry;
            }
        }
        return best;
    }

    private static int compareFallbackPriority(SceneEntry a, SceneEntry b) {
        if (b.priority != a.priority) return b.priority - a.priority;
        if (a.userOrigin != b.userOrigin) return a.userOrigin ? -1 : 1;
        return a.fileName.compareTo(b.fileName);
    }

    public static boolean isFollowUpTurn(String text) {
        if (text == null) return false;
        String t = text.trim();
        if (t.isEmpty()) return false;
        if (t.length() <= 45) return true;
        String lower = t.toLowerCase(Locale.ROOT);
        String[] cues = {
            "继续", "展开", "详细", "完整", "代码", "报错", "错误", "怎么改",
            "下一步", "再试试", "不对", "为什么", "还有呢", "接着", "补充",
            "优化一下", "重写", "改一下"
        };
        for (String cue : cues) {
            if (lower.contains(cue)) return true;
        }
        return false;
    }

    public static boolean isTrivialChitchat(String text) {
        if (text == null) return true;
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return true;
        String lower = trimmed.toLowerCase(Locale.ROOT);
        StringBuilder core = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (isAsciiWordChar(c) || (c >= '\u4e00' && c <= '\u9fff')) {
                core.append(c);
            }
        }
        String norm = core.toString();
        if (norm.length() < 6) {
            String[] exact = {
                "你好", "您好", "在吗", "谢谢", "感谢", "好的", "收到", "知道了",
                "明白", "ok", "okay", "hi", "hello", "thanks", "嗯", "哦",
                "哈哈", "测试", "test"
            };
            for (String w : exact) {
                if (norm.equals(w)) return true;
            }
            return true;
        }
        return false;
    }

    public static List<String> extractRecentUserTexts(JSONArray messages, int maxTurns) {
        if (messages == null || maxTurns <= 0) return Collections.emptyList();
        List<String> out = new ArrayList<String>();
        for (int i = messages.length() - 1; i >= 0 && out.size() < maxTurns; i--) {
            JSONObject m = messages.optJSONObject(i);
            if (m == null || !"user".equals(m.optString("role"))) continue;
            String text = extractTextFromContent(m.opt("content"));
            if (!text.isEmpty()) {
                out.add(text);
            }
        }
        return out;
    }

    private static String extractTextFromContent(Object raw) {
        if (raw instanceof String) {
            return ((String) raw).trim();
        }
        if (raw instanceof JSONArray) {
            JSONArray parts = (JSONArray) raw;
            StringBuilder sb = new StringBuilder();
            for (int j = 0; j < parts.length(); j++) {
                JSONObject part = parts.optJSONObject(j);
                if (part == null) continue;
                if ("text".equals(part.optString("type"))) {
                    String t = part.optString("text", "");
                    if (!t.isEmpty()) {
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(t);
                    }
                }
            }
            return sb.toString().trim();
        }
        return "";
    }

    public static String stripRoutedBlock(String content) {
        if (content == null || content.isEmpty()) return "";
        int start = content.indexOf(ROUTE_START);
        if (start < 0) return content;
        int end = content.indexOf(ROUTE_END, start + ROUTE_START.length());
        if (end < 0) return content.substring(0, start);
        String head = content.substring(0, start);
        String tail = content.substring(end + ROUTE_END.length());
        return head + tail;
    }

    public static String extractLastUserText(JSONArray messages) {
        List<String> recent = extractRecentUserTexts(messages, 1);
        return recent.isEmpty() ? "" : recent.get(0);
    }

    private static int scoreEntry(SceneEntry entry, String normUserText) {
        int hitScore = 0;
        int hitCount = 0;
        Set<String> seen = new LinkedHashSet<String>();
        for (String rawTag : entry.tags) {
            if (rawTag == null) continue;
            String tag = rawTag.trim().toLowerCase(Locale.ROOT);
            if (tag.length() < 2 || !seen.add(tag)) continue;
            if (matchesTag(normUserText, tag)) {
                hitCount++;
                hitScore += tag.length() >= 4 ? 3 : 2;
            }
        }
        if (hitCount == 0) return 0;

        String titleLower = entry.title.toLowerCase(Locale.ROOT);
        if (titleLower.length() >= 2 && normUserText.contains(titleLower)) {
            hitScore += 3;
        }
        return hitScore + Math.max(0, entry.priority / 10);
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
        // 纯英文短词要求单词边界，防止 "go"/"ai"/"c" 等子串误触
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

    private static boolean isAsciiWordChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
    }

    private static List<String> splitTags(String raw) {
        List<String> out = new ArrayList<String>();
        if (raw == null) return out;
        String normalized = raw.replace('，', ',').replace('、', ',').replace(';', ',').replace('；', ',');
        for (String part : normalized.split(",")) {
            String t = part.trim().toLowerCase(Locale.ROOT);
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
            if (added == 0) {
                out.add(s.substring(0, 4));
            }
        }
        sb.setLength(0);
    }

    private static boolean isUserFileName(String fileName) {
        return fileName != null && fileName.toLowerCase(Locale.ROOT).startsWith("custom-");
    }

    private static String defaultTitleFromFile(String fileName) {
        String s = fileName;
        if (s.endsWith(".disabled")) s = s.substring(0, s.length() - ".disabled".length());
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
