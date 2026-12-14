package io.github.etaflat.purge;

import java.util.ArrayList;
import java.util.List;

/**
 * 解析 <dataDir>/models.txt，将 ModelConfig.g（model 字段）按规则替换。
 */
public final class ModelOverride {

    private ModelOverride() {}

    private static String lastSeen;

    public static final class Rule {
        public final String from;
        public final String to;

        public Rule(String from, String to) {
            this.from = from;
            this.to = to;
        }
    }

    public static List<Rule> parse(String text) {
        List<Rule> out = new ArrayList<Rule>();
        if (text == null) return out;
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.length() == 0 || line.startsWith("#") || line.startsWith("//")) continue;
            int sep = line.indexOf("=>");
            int width = 2;
            if (sep < 0) {
                sep = line.indexOf('=');
                width = 1;
            }
            if (sep < 0) continue;
            String from = line.substring(0, sep).trim();
            String to = line.substring(sep + width).trim();
            if (from.length() > 0 && to.length() > 0 && !from.equals(to)) {
                out.add(new Rule(from, to));
            }
        }
        return out;
    }

    public static void apply(Object modelConfig) {
        try {
            if (modelConfig == null || Config.get(Config.KEY_SAFETY)
                    || !Config.get(Config.KEY_MODEL_OVERRIDE)) return;
            java.lang.reflect.Field field = modelConfig.getClass().getField(HookTargets.MODEL_FIELD);
            Object value = field.get(modelConfig);
            if (!(value instanceof String)) return;
            String from = (String) value;
            List<Rule> rules = parse(Config.readFile(TargetPkg.dataDir() + "/models.txt"));
            for (Rule r : rules) {
                if (r.from.equals(from) || "*".equals(r.from)) {
                    field.set(modelConfig, r.to);
                    Diag.event("model_override", "\"from\":\"" + Diag.escape(from)
                            + "\",\"to\":\"" + Diag.escape(r.to) + "\",\"state\":\"applied\"");
                    return;
                }
            }
            if (!from.equals(lastSeen)) {
                lastSeen = from;
                Diag.event("model_override", "\"state\":\"seen\",\"from\":\"" + Diag.escape(from) + "\"");
            }
        } catch (Throwable t) {
            Diag.event("model_override", "\"state\":\"apply-error\",\"msg\":\""
                    + Diag.escape(String.valueOf(t)) + "\"");
        }
    }
}
