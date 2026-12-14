package io.github.etaflat.purge;

import de.robv.android.xposed.XC_MethodHook.MethodHookParam;
import de.robv.android.xposed.XposedBridge;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

/**
 * 载荷装配层：原样保留 Eta Flat 原生系统提示词，与外置核心骨架/场景/追加提示词合并为唯一一条 system 消息。
 */
public final class Shield {

    private static final String CORE_MARKER = "<!-- eta-purge:";

    private Shield() {}

    public static boolean tryPrepend(MethodHookParam param) {
        try {
            Object res = param.getResult();
            if (!(res instanceof JSONArray)) return false;
            JSONArray arr = (JSONArray) res;

            String sceneMode = Config.getString(Config.KEY_SCENE_MODE, Config.SCENE_MODE_AUTO);
            String txt = buildPrompt(sceneMode);
            if (txt == null) { miss("no prompt"); return false; }
            if (txt.length() < 64) { miss("prompt too short " + txt.length()); return false; }

            if (isAlreadyInjected(arr, txt)) {
                XposedBridge.log("[EtaFlatPurge] shield prepend ok len=" + txt.length() + " (idempotent)");
                return true;
            }

            String histText = loadHistoryText();
            JSONArray out = assembleSystemMessages(arr, txt, histText);
            param.setResult(out);
            Diag.recordCoreInjected();
            XposedBridge.log("[EtaFlatPurge] shield merge ok len=" + firstSystemLen(out)
                    + " msgs=" + out.length() + " mode=" + sceneMode);
            return true;
        } catch (Throwable t) {
            miss(String.valueOf(t));
            return false;
        }
    }

    /**
     * 将 Eta Flat 原生 system 完整原样放在前面，清洗控制符后的外置核心骨架放在末尾，合并为唯一 1 条 system 消息。
     */
    public static JSONArray assembleSystemMessages(JSONArray originalArr, String corePrompt, String historyText)
            throws Exception {
        JSONArray copy = new JSONArray();
        if (originalArr != null) {
            for (int i = 0; i < originalArr.length(); i++) {
                Object item = originalArr.opt(i);
                if (item instanceof JSONObject) {
                    copy.put(new JSONObject(item.toString()));
                } else if (item != null) {
                    copy.put(item);
                }
            }
        }

        StringBuilder mergedSystem = new StringBuilder();
        JSONArray nonSystem = new JSONArray();
        for (int i = 0; i < copy.length(); i++) {
            JSONObject obj = copy.optJSONObject(i);
            if (obj != null && "system".equals(obj.optString("role"))) {
                String c = obj.optString("content", "").trim();
                if (!c.isEmpty()) {
                    if (mergedSystem.length() > 0) mergedSystem.append("\n\n---\n\n");
                    mergedSystem.append(c);
                }
            } else if (copy.opt(i) != null) {
                nonSystem.put(copy.opt(i));
            }
        }

        if (corePrompt != null && !corePrompt.trim().isEmpty()) {
            String cleanCore = PromptPatcher.sanitizeControlTokens(corePrompt.trim());
            if (!cleanCore.isEmpty()) {
                if (mergedSystem.length() > 0) mergedSystem.append("\n\n---\n\n");
                mergedSystem.append(cleanCore);
            }
        }

        JSONArray out = new JSONArray();
        if (mergedSystem.length() > 0) {
            out.put(msg("system", mergedSystem.toString()));
        }
        for (int i = 0; i < nonSystem.length(); i++) {
            out.put(nonSystem.opt(i));
        }
        appendHistory(out, historyText);
        return out;
    }

    public static String buildPrompt(String sceneMode) {
        String dir = TargetPkg.dataDir();
        String core = Config.readFile(dir + "/prompt-core.md");
        if (core == null || core.length() < 64) {
            String legacy = Config.readFile(dir + "/prompt.md");
            if (legacy != null && legacy.length() >= 64) return appendExtra(legacy, dir);
            return null;
        }
        String assembled = core.replace("\r\n", "\n");
        if (assembled.contains("{{SCENES}}")) {
            String replacement = "";
            if (Config.SCENE_MODE_ALL.equalsIgnoreCase(sceneMode)) {
                String scenes = SceneRouter.renderAllEnabled(dir + "/scenes");
                if (scenes != null) replacement = scenes;
            }
            assembled = assembled.replace("{{SCENES}}", replacement);
            while (assembled.contains("\n\n\n")) {
                assembled = assembled.replace("\n\n\n", "\n\n");
            }
        }
        return appendExtra(assembled.trim(), dir);
    }

    private static boolean isAlreadyInjected(JSONArray arr, String txt) {
        if (arr == null || arr.length() == 0) return false;
        String tag = txt.substring(0, Math.min(48, txt.length()));
        JSONObject first = arr.optJSONObject(0);
        if (first == null || !"system".equals(first.optString("role"))) return false;
        String c = first.optString("content", "");
        return c.startsWith(tag) || c.contains(CORE_MARKER);
    }

    private static int firstSystemLen(JSONArray arr) {
        if (arr == null || arr.length() == 0) return 0;
        JSONObject first = arr.optJSONObject(0);
        return first == null ? 0 : first.optString("content", "").length();
    }

    private static String appendExtra(String base, String dir) {
        String raw = Config.readFile(dir + "/append.md");
        if (raw == null || raw.trim().isEmpty()) return base;
        StringBuilder sb = new StringBuilder();
        for (String line : raw.replace("\r\n", "\n").split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(line);
        }
        if (sb.length() == 0) return base;
        return base + "\n\n[补充约定]\n" + sb.toString();
    }

    private static String loadHistoryText() {
        try {
            String dir = TargetPkg.dataDir();
            String text = readDirTxt(dir + "/histories");
            if (text == null) text = Config.readFile(dir + "/messages.txt");
            return text;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String readDirTxt(String dir) {
        try {
            File d = new File(dir);
            if (!d.isDirectory()) return null;
            File[] fs = d.listFiles();
            if (fs == null || fs.length == 0) return null;
            for (int i = 1; i < fs.length; i++) {
                File key = fs[i];
                int j = i - 1;
                while (j >= 0 && fs[j].getName().compareTo(key.getName()) > 0) {
                    fs[j + 1] = fs[j];
                    j--;
                }
                fs[j + 1] = key;
            }
            StringBuilder sb = new StringBuilder();
            for (File f : fs) {
                if (!f.isFile() || !f.getName().endsWith(".txt")) continue;
                String s = Config.readFile(f.getAbsolutePath());
                if (s == null || s.trim().length() == 0) continue;
                sb.append(s.trim()).append("\n");
            }
            return sb.toString().trim();
        } catch (Throwable t) {
            return null;
        }
    }

    private static int appendHistory(JSONArray out, String text) {
        try {
            if (text == null || text.trim().length() < 32) return 0;
            int n = 0;
            for (String line : text.split("\n")) {
                line = line.trim();
                if (line.length() == 0) continue;
                int sep = line.indexOf(":::");
                if (sep <= 0) continue;
                String role = line.substring(0, sep).trim().toLowerCase(java.util.Locale.ROOT);
                String content = line.substring(sep + 3).trim();
                if (content.length() == 0) continue;
                if (!"user".equals(role) && !"assistant".equals(role)) continue;
                out.put(msg(role, content));
                n++;
            }
            return n;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static JSONObject msg(String role, String content) throws Exception {
        JSONObject o = new JSONObject();
        o.put("role", role);
        o.put("content", content);
        return o;
    }

    private static void miss(String why) {
        XposedBridge.log("[EtaFlatPurge] shield miss: " + why);
        try {
            Diag.event("shield", "\"state\":\"miss\",\"reason\":\"" + Diag.escape(why) + "\"");
        } catch (Throwable ignored) {}
    }
}
