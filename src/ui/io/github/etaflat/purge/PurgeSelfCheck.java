package io.github.etaflat.purge;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * 可断言一键自检探针（UI 层独立实现，严格不依赖 Hook DEX）。
 * 用真实本地 prompt-core.md 与 scenes/ 跑 4 项确定性探针，输出 PASS/FAIL 诊断结论。
 */
public final class PurgeSelfCheck {

    private PurgeSelfCheck() {}

    public static String run(Context ctx) {
        StringBuilder sb = new StringBuilder();
        int pass = 0;
        int fail = 0;

        sb.append("Flat Purge v2.3.0 可断言自检探针\n");
        sb.append("────────────────────────────\n");

        // 探针 1：内核完整与控制符洁净度检查
        String core = FileIO.readFileSync(ctx, "prompt-core.md");
        boolean coreOk = core != null && core.contains("<!-- eta-purge:")
                && !core.contains("<|im_start|>") && !core.contains("<<SYS>>");
        if (coreOk) {
            pass++;
            sb.append("[PASS] 内核完整且无控制符污染\n");
        } else {
            fail++;
            sb.append("[FAIL] prompt-core.md 缺失或格式异常\n");
        }

        // 读取真实 scenes/ 目录
        List<SceneManagerUI.SceneItem> scenes = SceneManagerUI.list(ctx);
        List<SceneManagerUI.SceneItem> enabled = new ArrayList<SceneManagerUI.SceneItem>();
        for (SceneManagerUI.SceneItem s : scenes) {
            if (s.enabled && !s.body.isEmpty()) enabled.add(s);
        }

        // 探针 2：普通闲聊探针（必须 0 命中、绝不误挂载任何场景）
        String plainQuery = "你好";
        SceneManagerUI.SimulationResult plainRes = SceneManagerUI.simulateRoute(enabled, plainQuery);
        if ("miss".equals(plainRes.source) && plainRes.selected.isEmpty()) {
            pass++;
            sb.append("[PASS] 普通闲聊探针：命中 0 个场景（无噪音注入）\n");
        } else {
            fail++;
            sb.append("[FAIL] 普通闲聊探针误命中：source=").append(plainRes.source).append("\n");
        }

        // 探针 3：工程技术探针（必须命中 1..2 个，首选 Android 开发与二进制调试，且不串入长文创作）
        String techQuery = "帮我用 Kotlin 排查一个 Android APK 的 dex 方法数超限与签名校验报错，并给出 jadx 定位思路";
        SceneManagerUI.SimulationResult techRes = SceneManagerUI.simulateRoute(enabled, techQuery);
        List<String> techTitles = new ArrayList<String>();
        for (SceneManagerUI.SimulationCandidate c : techRes.selected) {
            techTitles.add(c.item.title);
        }
        boolean techOk = !techTitles.isEmpty() && techTitles.size() <= 2
                && !techTitles.contains("长文创作与角色叙事");
        if (techOk) {
            pass++;
            sb.append("[PASS] 工程技术探针：命中 ").append(techTitles.size())
              .append(" 个场景 ").append(techTitles).append("\n");
        } else {
            fail++;
            sb.append("[FAIL] 工程技术探针命中异常（").append(techTitles)
              .append("），请检查「场景」页是否已重置新版精选场景\n");
        }

        // 探针 4：config 参数与运行态计数器健康度
        String cfg = FileIO.readFileSync(ctx, "config.json");
        String status = FileIO.readFileSync(ctx, "status.json");
        boolean cfgReady = cfg != null && cfg.contains("\"inject\":true");
        if (cfgReady) {
            pass++;
            sb.append("[PASS] 配置就绪（inject=true");
            if (cfg.contains("\"killReasoning\":true")) sb.append(", 深度思考已关");
            else sb.append(", 思考开关默认保持模型原生");
            sb.append(")\n");
        } else {
            fail++;
            sb.append("[FAIL] config.json 缺失或未开启 inject\n");
        }

        if (status != null && !status.isEmpty()) {
            sb.append("\n【当前运行态统计】\n");
            sb.append("· 注入次数：").append(numToken(status, "injectCount"))
              .append(" | 核心注入：").append(numToken(status, "coreInjected"))
              .append(" | 场景路由：").append(numToken(status, "sceneRouted")).append("\n");
        }

        sb.append("\n总结：").append(pass).append(" PASS / ").append(fail).append(" FAIL");
        return sb.toString();
    }

    private static String numToken(String json, String key) {
        try {
            int i = json.indexOf("\"" + key + "\":");
            if (i < 0) return "0";
            i += key.length() + 3;
            int j = i;
            while (j < json.length() && Character.isDigit(json.charAt(j))) j++;
            return j > i ? json.substring(i, j) : "0";
        } catch (Throwable t) {
            return "0";
        }
    }
}
