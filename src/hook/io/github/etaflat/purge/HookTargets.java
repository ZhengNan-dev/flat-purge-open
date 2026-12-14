package io.github.etaflat.purge;

/**
 * Eta Flat 混淆映射与基线版本真源（v4.5.0 / 2026121401）。
 * 纯净版仅保留提示词装配、思考参数控制与请求路由所需锚点。
 */
public final class HookTargets {

    private HookTargets() {}

    public static final String BASELINE_DISPLAY = "4.5.0-coexist";
    public static final long BASELINE_CODE = 2026121401L;
    public static final String[] BASELINE_NAMES = { "4.5.0-coexist" };

    // 1) AgentPromptBuilder.buildSystemMessages(...) -> JSONArray (merged into WorkspaceFileStoreKt)
    public static final String BSM_CLS = "xk7";
    public static final String BSM_METHOD = "o";

    // 2) ModelConfig.getEffectiveReasoningEffort() -> ReasoningEffort (OFF = ed5.i)
    public static final String MODEL_CFG_CLS = "gp";
    public static final String MODEL_FIELD = "g";
    public static final String REASONING_METHOD = "b";
    public static final String REASONING_ENUM_CLS = "ed5";
    public static final String REASONING_OFF_FIELD = "i";

    // 3) ProviderRequest.<init>(ModelConfig, JSONArray messages, JSONArray tools, String, Purpose, Map)
    public static final String REQ_CLS = "ia5";

    public static boolean isBaselineMatch(String versionName, long versionCode) {
        if (versionCode != BASELINE_CODE || versionName == null) return false;
        for (String name : BASELINE_NAMES) {
            if (name.equals(versionName)) return true;
        }
        return false;
    }
}
