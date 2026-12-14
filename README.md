# Flat Purge（纯净开源归档版 · by 征南）

专为 **Eta Flat**（`io.github.mangi.eta.coexist`）打造的外置提示词场景路由与技能管理增强模块。

- 模块包名：`io.github.etaflat.purge`
- 桌面名称：`Flat Purge`
- 当前版本：`v2.3.0`（`versionCode = 14`）
- 当前适配基线：`Eta Flat v4.5.0`（`versionCode = 2026121401`）
- 仓库状态：**纯净开源归档版，后续原则上不再持续维护**

---

## 安全变更与项目定位声明

因此前历史版本涉及严重的网络安全与法律合规风险，自 **v2.3.0** 起已对本项目进行彻底纯净化处理：
- **已彻底移除**：内容过滤放行、敏感工具权限覆盖、命令摘要取消脱敏、宿主安全提示词改写与自动重试机制。
- **当前定位**：仅作为 **Eta Flat 的纯中立效率工具**（提示词三层按需场景路由、自由导入导出、技能包可视化管理与思考/模型参数开关），**原样完整保留宿主原生安全指令与工具边界**。

> **严正须知**：严禁对任何历史测试安装包进行逆向提取、二次修改或再分发，严禁将本模块或历史版本用于绕过安全机制及其他任何违反法律法规与平台规则的用途，相关后果均由使用者自行承担。

---

## 核心功能（v2.3.0 保留能力）

1. **唯一合并 `system` 装配**：完整保留 Eta Flat 原生提示词与富文本指令（`eta-chart` / `eta-gallery` / `eta-video` / `mermaid` / `eta-doc` / `eta-ui` 等），在其末尾拼接清洗控制符后的外置核心骨架与追加规范，消除多 `system` 兼容性问题。
2. **三层按需场景路由（`auto` / `all` / `off`）**：
   - **L1（当前提问）**：按标签、别名（`aliases`）与标题精准匹配 0~2 个专项场景；同分优先用户自定义场景，支持 `exclusive: true` 独占生效。
   - **L2（上下文延续）**：简短追问（≤ 45 字或含常见追问词）自动向前借用最多 3 轮历史提问延续场景。
   - **L3（显式兜底）**：非闲聊请求仍 0 命中时，按需挂载可选的 `fallback: true` 兜底场景；并在诊断日志 `scene_route` 中完整记录命中来源（含 `miss` 0 命中观测）。
3. **自由导入导出与冲突排查**：
   - 支持单 `.md` 与批量 `.zip` 自由导入导出（系统 SAF 文件选择器，Root 与免 Root 均可用），重名支持改名保留 / 跳过 / 备份覆盖；
   - 面板内置「冲突检测」（双态残留、重复标题、标签撞车、无效/过宽标签）与「试测路由」工具；
   - 带 `origin: user` 的场景在升级与重置时受保护不会被覆盖。
4. **可视化技能管理器**：扫描 `files/skills/`，支持无损启停、批量开关与 `.zip` / `.tar.gz` / `.tar` 技能包导入；内置 `flat-purge-doctor` 与 `flat-purge-scene-author` 两个标准 Skill。
5. **思考参数开关与模型覆盖**：支持关闭深度思考（枚举 `OFF` + 请求体 9 类 `thinking`/`reasoning` 键递归剥离）与 `models.txt` 模型名替换。
6. **自动版本检查与诊断面板**：宿主内左上角长按 ≥650ms 唤出面板，提供体检、自检探针、快照对比与事件流诊断。

---

## 本机构建（Windows PowerShell）

```powershell
Set-Location 'D:\AntigravityWork\flat-purge-open'
.\build.ps1
```

产物输出：`dist\FlatPurge-v2.3.0.apk`（首次运行自动在 `keystore/` 生成本地独立签名，已被 `.gitignore` 忽略）。

---

## 离线单元测试

```powershell
# 需确保原始 org.json jar（非 android.jar 内置 stub）位于 classpath 最前面
javac -encoding UTF-8 -source 8 -target 8 -cp "<org.json.jar>;<android.jar>" -d build_test stub\**\*.java src\hook\**\*.java src\ui\**\*.java tests\UnitTestRunner.java
java -cp "build_test;<org.json.jar>;<android.jar>" UnitTestRunner
```
