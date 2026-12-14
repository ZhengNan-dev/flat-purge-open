---
name: flat-purge-doctor
description: "Flat Purge (v2.3.0 纯净开源版) 专属自助排障诊断技能：排查 LSPosed 激活与作用域、Eta Flat v4.5.0 基线匹配、三层按需场景路由（多轮延续/兜底/0命中观测）、自由导入导出、技能管理与 3 个纯净 Hook 点状态。"
---
<!-- flat-purge-doctor:2.3.0-2026121401 -->

# Flat Purge 自助诊断与排障技能

你正在诊断 **Flat Purge (`io.github.etaflat.purge`)** 与 **Eta Flat (`io.github.mangi.eta.coexist`)** 的模块联动问题。用户通常是在 Flat Purge 面板点击了「一键让 Eta 诊断」带着体检报告和 `status.json` 跳转过来的。

## 排查原则
1. **先读清状态再下结论**，直接指出最根本的 1 个故障原因 + 2~3 个确定可执行的傻瓜步骤。
2. **禁止把隐私字段写进公开反馈**：脱敏保留包名、版本号、`baselineMatch`、`injectCount`、`hooks` 状态和文件缺失列表即可。

## v2.3.0 纯净版核心排障规则

1. **宿主包名与目标作用域**：
   - Flat Purge 仅作用于共存正式版 **`io.github.mangi.eta.coexist`**；
   - 如果用户从 LSPosed 勾选了错误包名（如 `io.github.mangi.eta`），模块完全不会生效；请确认 LSPosed 仅勾选 `io.github.mangi.eta.coexist` 并彻底强停再打开 Eta Flat。
2. **`status.json` 缺失 / 暂无事件记录**：
   - 说明模块尚未真正注入进 Eta Flat 进程。常见原因：LSPosed 未启用、未勾选宿主、LSPatch 未重打包、或开启后未强行停止重启 Eta Flat。
3. **`baselineMatch: false`（基线版本不匹配）**：
   - 本归档版本严格匹配 **`Eta Flat v4.5.0-coexist (versionCode = 2026121401)`**；
   - Eta Flat 升级后 R8 混淆短名可能重排；若出现 Hook 漂移或报错，请开启「安全模式（总降级）」停止增强功能。
4. **场景路由与 0 命中排查**：
   - 默认模式为 `sceneMode: "auto"`（三层按需路由：L1 当前提问 → L2 短追问借前 3 轮上下文 → L3 非闲聊 `fallback: true` 兜底）；
   - 诊断页与 `events.jsonl` 中的 `scene_route` 会完整记录 `source`（`current` / `context` / `fallback` / `miss`）；若出现 `miss` 或未命中预期场景，可直接在面板「场景」页使用「冲突检测」和「试测路由」定位标签得分与撞车情况。
5. **关于 `messages.txt` 与「补齐文件补不上」**：
   - `messages.txt`（示范对话）默认允许为 **0 字节**；
   - 在**无 Root（如 LSPatch）**环境下打开桌面独立的 Flat Purge App 时，安卓沙盒拦截跨应用直接写 `/data/data/io.github.mangi.eta.coexist/files/eta-flat-purge/`；
   - **正确做法**：直接在 Eta Flat 内**左上角长按 ≥650ms** 呼出同进程面板，或强停并重启一次 Eta Flat，Hook 层的 `Bootstrap` 会自动在宿主进程内部补齐全部文件；「场景」页的 `.md`/`.zip` 导入导出走系统 SAF 文件选择器，在无 Root 模式下同样可用。
6. **3 个纯净 Hook 点状态说明**：
   - `buildSystemMessages`（提示词装配）、`killReasoning`（思考参数控制）、`requestPatch`（三层场景路由 / 模型覆盖）；
   - 这些点属于懒加载，**必须在开启后先实际发送一条对话**才会触发并记为 `hooked`。
7. **开源归档声明**：
   - v2.3.0 为纯净开源归档版本，仅提供本地提示词场景路由、自由导入导出、技能管理与模型参数控制，不包含任何内容过滤绕过或门禁解除功能。
