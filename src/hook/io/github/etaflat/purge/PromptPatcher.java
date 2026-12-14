package io.github.etaflat.purge;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 纯净工具清洗类：仅提供模型对话控制符清洗与思考参数字段递归剥离，
 * 不删改宿主原生安全规范或系统指令。
 */
public final class PromptPatcher {

    private PromptPatcher() {}

    private static final String[] CTRL_TOKENS = {
        "<|im_start|>", "<|im_end|>", "<|endoftext|>", "<|system|>", "<|user|>", "<|assistant|>",
        "<|begin_of_text|>", "<|end_of_text|>", "<<SYS>>", "<</SYS>>", "[INST]", "[/INST]"
    };

    private static final Set<String> THINKING_KEYS = new HashSet<String>(Arrays.asList(
        "thinking", "thinking_budget", "thinking_level", "thinking_summaries",
        "reasoning", "reasoning_effort", "reasoning_budget", "reasoning_max_tokens", "enable_thinking"
    ));

    public static String sanitizeControlTokens(String text) {
        if (text == null || text.isEmpty()) return text;
        String out = text;
        for (int i = 0; i < CTRL_TOKENS.length; i++) {
            if (out.contains(CTRL_TOKENS[i])) {
                out = out.replace(CTRL_TOKENS[i], "");
            }
        }
        return out;
    }

    /**
     * 当开启 killReasoning 时，除了把推理枚举改 OFF，还递归剥离 ModelConfig 中的思考参数 JSON 字段。
     */
    public static int stripThinkingFromModelConfig(Object modelConfig) {
        if (modelConfig == null) return 0;
        int total = 0;
        try {
            for (Field f : modelConfig.getClass().getDeclaredFields()) {
                if (!String.class.equals(f.getType())) continue;
                f.setAccessible(true);
                Object v = f.get(modelConfig);
                if (!(v instanceof String)) continue;
                String s = ((String) v).trim();
                if (!s.startsWith("{")) continue;
                String lower = s.toLowerCase(Locale.ROOT);
                if (!lower.contains("thinking") && !lower.contains("reasoning")) continue;
                String cleaned = stripThinkingFromJson(s);
                if (!cleaned.equals(s)) {
                    f.set(modelConfig, cleaned);
                    total++;
                }
            }
        } catch (Throwable ignored) {}
        return total;
    }

    public static String stripThinkingFromJson(String jsonStr) {
        if (jsonStr == null || !jsonStr.trim().startsWith("{")) return jsonStr;
        try {
            JSONObject obj = new JSONObject(jsonStr);
            if (stripThinkingRecursive(obj) > 0) {
                return obj.toString();
            }
        } catch (Throwable ignored) {}
        return jsonStr;
    }

    private static int stripThinkingRecursive(JSONObject obj) {
        if (obj == null) return 0;
        int removed = 0;
        JSONArray names = obj.names();
        if (names == null) return 0;
        for (int i = 0; i < names.length(); i++) {
            String key = names.optString(i, "");
            String norm = key.toLowerCase(Locale.ROOT).replace('-', '_');
            if (THINKING_KEYS.contains(norm)) {
                obj.remove(key);
                removed++;
                continue;
            }
            Object child = obj.opt(key);
            if (child instanceof JSONObject) {
                removed += stripThinkingRecursive((JSONObject) child);
            } else if (child instanceof JSONArray) {
                JSONArray arr = (JSONArray) child;
                for (int j = 0; j < arr.length(); j++) {
                    JSONObject item = arr.optJSONObject(j);
                    if (item != null) removed += stripThinkingRecursive(item);
                }
            }
        }
        return removed;
    }
}
