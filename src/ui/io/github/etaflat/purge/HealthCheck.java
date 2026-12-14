package io.github.etaflat.purge;

import android.content.Context;

/**
 * 一键体检（只读检查）：文件 / 内容 / 配置 / 3 个纯净 Hook 点运行态 / 排查指引。
 */
public final class HealthCheck {

    private HealthCheck() {}

    private static void hint(StringBuilder sb, String how) {
        sb.append("　　→ ").append(how).append("\n");
    }

    public static String run(Context ctx) {
        StringBuilder sb = new StringBuilder();
        int fail = 0, warn = 0;

        String pkg = FileIO.targetPkg(ctx);
        sb.append("Flat Purge v2.3.0 纯净版体检（by 征南）\n");
        sb.append("目标宿主：").append(pkg).append("\n");

        // ---------- 文件层 ----------
        sb.append("\n【文件】\n");
        String[] must = {"config.json", "prompt-core.md", "append.md", "messages.txt", "disclaimer.txt"};
        String[] name = {"配置开关", "精简内核", "追加提示词", "示范对话", "声明文本"};
        for (int i = 0; i < must.length; i++) {
            String c = FileIO.readFileSync(ctx, must[i]);
            boolean zeroByteOk = "messages.txt".equals(must[i]) && FileIO.fileExistsSync(ctx, must[i]);
            if (c != null && c.length() > 0) {
                sb.append("✓ ").append(must[i]).append("（").append(name[i]).append("）").append(c.length()).append(" 字符\n");
            } else if (zeroByteOk) {
                sb.append("✓ ").append(must[i]).append("（").append(name[i]).append("，默认空示范）已就绪\n");
            } else {
                sb.append("✗ ").append(must[i]).append("（").append(name[i]).append("）缺失或读不到\n");
                hint(sb, "点下方「补齐文件」自动生成；无 Root 时请重开 Eta Flat 由 Hook 自动初始化");
                fail++;
            }
        }

        String cfg = FileIO.readFileSync(ctx, "config.json");
        String sceneMode = extractJsonString(cfg, "sceneMode", "auto");
        int scenes = FileIO.countFiles(ctx, "scenes");
        if ("off".equals(sceneMode)) {
            sb.append("· scenes/ ").append(scenes).append(" 个（当前路由模式为 off，已关闭场景挂载）\n");
        } else if (scenes >= 1) {
            sb.append("✓ scenes/ ").append(scenes).append(" 个场景（模式：").append(sceneMode).append("）\n");
        } else {
            sb.append("△ scenes/ 为空（当前模式：").append(sceneMode).append("）\n");
            hint(sb, "可点「补齐文件」或在「场景」页导入/新建场景");
            warn++;
        }

        // ---------- 内容层 ----------
        sb.append("\n【内容】\n");
        String core = FileIO.readFileSync(ctx, "prompt-core.md");
        if (core == null) {
            sb.append("· 骨架读不到，内容检查已跳过\n");
            hint(sb, "先解决上面的文件缺失，再重新体检");
        } else {
            if (core.contains("{{SCENES}}")) {
                sb.append("✓ 含场景占位符 {{SCENES}}\n");
            } else {
                sb.append("△ 未含 {{SCENES}} 占位符（全量模式将不展开场景，按需路由不受影响）\n");
                warn++;
            }
            if (core.contains("eta-purge:500")) {
                sb.append("✓ 已升级至 v2.3.0 纯净专业内核\n");
            } else {
                sb.append("△ 仍为旧版提示词内核，建议点「补齐文件」升级至 v2.3.0\n");
                warn++;
            }
        }

        // ---------- 配置层 ----------
        sb.append("\n【配置】\n");
        if (cfg == null) {
            sb.append("✗ config.json 读不到\n");
            hint(sb, "点「补齐缺失文件」生成默认配置，或在「设置」页保存一次");
            fail++;
        } else {
            if (cfg.contains("\"inject\":true")) {
                sb.append("✓ 提示词注入与场景路由已开启（模式：").append(sceneMode).append("）\n");
            } else {
                sb.append("✗ 提示词注入被关闭\n");
                hint(sb, "到设置页打开「注入提示词与合并 system」并保存");
                fail++;
            }
            if (cfg.contains("\"safety\":true")) {
                sb.append("△ 安全模式已开启（路由、思考控制与模型覆盖已暂停）\n");
                warn++;
            } else {
                sb.append("✓ 增强功能运行中\n");
            }
        }

        // ---------- 运行态 ----------
        sb.append("\n【运行态】\n");
        String ev = FileIO.readFileSync(ctx, "events.jsonl");
        if (ev == null || ev.length() == 0) {
            sb.append("· 暂无事件记录\n");
            hint(sb, "请确认 LSPosed 已启用「Flat Purge」并勾选 " + pkg + "，强停 Eta Flat 后重开");
            fail++;
        } else {
            String lastInject = lastLine(ev, "\"type\":\"inject\"");
            if (lastInject != null) {
                int bytes = intOf(lastInject, "bytes");
                int msgs = intOf(lastInject, "msgs");
                sb.append("· 最近注入 ").append(bytes).append(" 字符 / ").append(msgs).append(" 条消息\n");
                if (bytes > 0 && bytes < 120) {
                    sb.append("△ 载荷异常偏短\n");
                    hint(sb, "骨架可能被删改过短，建议检查 prompt-core.md");
                    warn++;
                }
            } else {
                sb.append("· 尚无注入记录（已加载但尚未发起对话）\n");
                warn++;
            }

            if (ev.contains("legacy-fallback")) {
                sb.append("✗ 出现过内置回落\n");
                hint(sb, "检查 prompt-core.md 是否存在且大于 64 字符");
                fail++;
            } else {
                sb.append("✓ 无异常回落\n");
            }

            String[] points = {
                "buildSystemMessages", "killReasoning", "requestPatch"
            };
            String[] pname = {
                "提示词装配", "思考控制", "场景路由/模型覆盖"
            };
            int bad = 0;
            for (int i = 0; i < points.length; i++) {
                String ln = lastLine(ev, "\"point\":\"" + points[i] + "\"");
                String st = ln == null ? "" : strOf(ln, "state");
                if ("hooked".equals(st) || "disabled".equals(st)) {
                    sb.append("✓ ").append(points[i]).append("（").append(pname[i]).append("）→ ").append(st).append("\n");
                } else {
                    sb.append("✗ ").append(points[i]).append("（").append(pname[i]).append("）→ ")
                      .append(st.isEmpty() ? "未记录" : st).append("\n");
                    bad++;
                }
            }
            if (bad > 0) {
                fail++;
                hint(sb, "发一条对话即可激活懒加载 Hook 点；若仍漂移，说明宿主版本已变更");
            }
        }

        // ---------- 结论 ----------
        sb.append("\n【结论】\n");
        if (fail == 0 && warn == 0) {
            sb.append("全部正常，无需处理。\n");
        } else {
            sb.append("发现 ").append(fail).append(" 个问题");
            if (warn > 0) sb.append("、").append(warn).append(" 项提示");
            sb.append("。\n★ 懒得自己翻配置？直接点击下方「一键让 Eta 诊断」，让 Eta 自动分析！\n\n【常见排查】\n");
            sb.append("1. 文件缺失或旧版残留 → 点下方「补齐文件」；若无 Root，强停重开 Eta Flat 即可自动写入\n");
            sb.append("2. 无事件记录 → 检查 LSPosed 作用域是否勾了 ").append(pkg).append(" 并强停重启 Eta Flat\n");
            sb.append("3. Hook 点漂移 → Eta Flat 升级导致混淆短名变化，当前归档版适配 v4.5.0\n");
        }
        sb.append("\n—— Flat Purge · 征南");
        return sb.toString();
    }

    private static String extractJsonString(String json, String key, String def) {
        if (json == null) return def;
        String val = strOf(json, key);
        return val.isEmpty() ? def : val;
    }

    private static String lastLine(String text, String marker) {
        int idx = text.lastIndexOf(marker);
        if (idx < 0) return null;
        int start = text.lastIndexOf('\n', idx);
        int end = text.indexOf('\n', idx);
        return text.substring(start < 0 ? 0 : start + 1, end < 0 ? text.length() : end);
    }

    private static int intOf(String json, String key) {
        try {
            int i = json.indexOf("\"" + key + "\":");
            if (i < 0) return -1;
            i += key.length() + 3;
            int j = i;
            while (j < json.length() && (Character.isDigit(json.charAt(j)) || json.charAt(j) == '-')) j++;
            return Integer.parseInt(json.substring(i, j));
        } catch (Throwable t) {
            return -1;
        }
    }

    private static String strOf(String json, String key) {
        try {
            int i = json.indexOf("\"" + key + "\":\"");
            if (i < 0) return "";
            i += key.length() + 4;
            int j = json.indexOf('"', i);
            return j > i ? json.substring(i, j) : "";
        } catch (Throwable t) {
            return "";
        }
    }
}
