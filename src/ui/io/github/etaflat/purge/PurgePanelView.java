package io.github.etaflat.purge;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Flat Purge 控制面板（作者：征南）
 * 五页签：状态 / 场景 / 技能 / 诊断 / 设置
 */
public class PurgePanelView extends LinearLayout {

    private static final String ALIAS = FileIO.MODULE_PKG + "/.LauncherAlias";
    private static final String DISCLAIMER_FILE = "disclaimer.txt";
    private static final String V230_PREF_NAME = "flat_purge_notice";
    private static final String V230_PREF_KEY = "ack_v230";
    private static final String V230_ACK_FILE = ".notice-v230-ack";
    private static final String V230_STRONG_NOTICE =
            "因为之前版本涉及极其严重的网络安全和法律合规问题，从 v2.3.0 起已彻底进行纯净化处理并开源归档，以后原则上不再持续维护。\n\n"
            + "【本版重要调整】\n"
            + "1. 已彻底移除所有绕过内容过滤、强开敏感工具权限、取消命令脱敏、修改宿主安全指令与自动重试功能。\n"
            + "2. 仅保留纯中立的提示词三层场景路由（含多轮上下文延续/兜底/0 命中观测）、冲突检测与路由试测、单 .md / 批量 .zip 自由导入导出、技能包管理、关闭深度思考开关与模型名覆盖。\n\n"
            + "【严正须知】\n"
            + "严禁对任何历史旧包进行逆向提取或二次修改分发，严禁将本模块、场景机制或历史版本用于任何不当、违法或违反平台规则的用途。继续使用即表示你已知晓上述变更并自行承担全部后果。";

    private final Context context;
    private final ColorOSStyle style;

    private LinearLayout contentArea;
    private int currentTab = 0;

    private TextView rootStatusBar;
    private TextView targetBar;
    private TextView baselineBar;
    private TextView statusText;
    private LinearLayout updateBannerCard;
    private TextView updateBannerTitle;
    private TextView updateBannerSub;
    private UpdateChecker.ReleaseInfo latestReleaseInfo;
    private LinearLayout doctorBannerCard;
    private TextView doctorBannerTitle;
    private TextView doctorBannerSub;
    private Button doctorBannerBtn;

    private CapsuleSwitch swInject;
    private CapsuleSwitch swKillReasoning, swModelOverride;
    private CapsuleSwitch swLongPress, swAutoCheckUpdate, swSafety;
    private String currentSceneMode = "auto";
    private TextView subCountersBar;
    private TextView saveHint;

    private LinearLayout sceneModeBar;
    private TextView sceneModeDescTv;
    private LinearLayout sceneListBox;
    private TextView sceneSummaryTv;

    private LinearLayout skillListBox;
    private TextView skillSummaryTv;

    private LinearLayout diagList;
    private String diagRaw = "";

    public PurgePanelView(Context context) {
        super(context);
        this.context = context;
        this.style = new ColorOSStyle(context);

        setOrientation(VERTICAL);
        setBackgroundColor(ColorOSStyle.BG_PRIMARY);

        buildUI();
        checkRoot();
        refreshTargetBar();
        switchTab(0);
        maybeShowDisclaimer();
        startSilentUpdateCheck();
    }

    public void setRounded(boolean rounded) {
        try {
            if (rounded) {
                android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
                gd.setColor(ColorOSStyle.BG_PRIMARY);
                gd.setCornerRadius(style.dp(24));
                setBackground(gd);
                if (Build.VERSION.SDK_INT >= 21) setClipToOutline(true);
            } else {
                setBackgroundColor(ColorOSStyle.BG_PRIMARY);
            }
        } catch (Throwable ignored) {}
    }

    // ============ 顶部框架 ============

    private void buildUI() {
        TextView title = new TextView(context);
        title.setText("Flat Purge");
        style.setTextSp(title, ColorOSStyle.TEXT_TITLE);
        title.setTextColor(ColorOSStyle.NEUTRAL_900);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, style.dp(18), 0, style.dp(2));
        addView(title);

        TextView subtitle = new TextView(context);
        subtitle.setText("for Eta Flat v4.5.0 · v" + UpdateChecker.currentVersionName(context) + " · by 征南");
        style.setTextSp(subtitle, ColorOSStyle.TEXT_CAPTION);
        subtitle.setTextColor(ColorOSStyle.NEUTRAL_600);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, 0, 0, style.dp(10));
        addView(subtitle);

        // 状态双栏：Root + 目标宿主
        LinearLayout topStatus = new LinearLayout(context);
        topStatus.setOrientation(HORIZONTAL);
        LayoutParams topLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        topLp.setMargins(style.dp(16), 0, style.dp(16), style.dp(6));

        rootStatusBar = new TextView(context);
        rootStatusBar.setText("Root 检测中…");
        style.setTextSp(rootStatusBar, ColorOSStyle.TEXT_CAPTION);
        rootStatusBar.setTextColor(ColorOSStyle.NEUTRAL_900);
        rootStatusBar.setGravity(Gravity.CENTER);
        int padBar = style.dp(8);
        rootStatusBar.setPadding(padBar, padBar, padBar, padBar);
        rootStatusBar.setBackground(style.createRoundRect(ColorOSStyle.WARNING_BG, 12));
        LayoutParams rLp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        rLp.setMargins(0, 0, style.dp(6), 0);
        topStatus.addView(rootStatusBar, rLp);

        targetBar = new TextView(context);
        targetBar.setText("目标：检测中…");
        style.setTextSp(targetBar, ColorOSStyle.TEXT_CAPTION);
        targetBar.setTextColor(ColorOSStyle.PRIMARY);
        targetBar.setGravity(Gravity.CENTER);
        targetBar.setPadding(padBar, padBar, padBar, padBar);
        targetBar.setBackground(style.createRoundRect(0xFFEAF1FF, 12));
        targetBar.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                Toast.makeText(context, "当前适配目标：" + FileIO.TARGET_PKG, Toast.LENGTH_SHORT).show();
            }
        });
        topStatus.addView(targetBar, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.3f));
        addView(topStatus, topLp);

        addView(createTabBar());

        contentArea = new LinearLayout(context);
        contentArea.setOrientation(VERTICAL);
        int padContent = style.dp(ColorOSStyle.PADDING_PAGE);
        contentArea.setPadding(padContent, padContent, padContent, padContent);

        ScrollView scrollView = new ScrollView(context);
        scrollView.addView(contentArea);
        addView(scrollView, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private View createTabBar() {
        LinearLayout tabBar = new LinearLayout(context);
        tabBar.setOrientation(HORIZONTAL);
        tabBar.setBackground(style.createRoundRect(ColorOSStyle.BG_CARD, ColorOSStyle.RADIUS_ITEM));
        int pad = style.dp(4);
        tabBar.setPadding(pad, pad, pad, pad);

        LayoutParams tabBarLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        tabBarLp.setMargins(style.dp(16), style.dp(6), style.dp(16), style.dp(6));

        String[] names = {"状态", "场景", "技能", "诊断", "设置"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView tab = new TextView(context);
            tab.setText(names[i]);
            style.setTextSp(tab, 13.5f);
            tab.setGravity(Gravity.CENTER);
            tab.setTextColor(idx == currentTab ? Color.WHITE : ColorOSStyle.NEUTRAL_600);
            tab.setBackground(idx == currentTab
                    ? style.createRoundRect(ColorOSStyle.PRIMARY, 14)
                    : style.createRoundRect(Color.TRANSPARENT, 14));
            tab.setPadding(style.dp(6), style.dp(8), style.dp(6), style.dp(8));
            tab.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { switchTab(idx); }
            });
            tabBar.addView(tab, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        }
        return tabBar;
    }

    private void switchTab(int idx) {
        currentTab = idx;
        contentArea.removeAllViews();
        removeViewAt(3); // 0:title 1:subtitle 2:topStatus 3:tabBar
        addView(createTabBar(), 3);

        switch (idx) {
            case 0: buildStatusTab(); break;
            case 1: buildScenesTab(); break;
            case 2: buildSkillsTab(); break;
            case 3: buildDiagTab(); break;
            case 4: buildSettingsTab(); break;
        }
    }

    private void refreshTargetBar() {
        if (FileIO.isInEtaProcess(context)) {
            targetBar.setText("宿主内：Eta Flat");
            targetBar.setTextColor(ColorOSStyle.PRIMARY);
            targetBar.setBackground(style.createRoundRect(0xFFEAF1FF, 12));
        } else if (FileIO.isPkgInstalled(context, FileIO.TARGET_PKG)) {
            targetBar.setText("目标：Eta Flat");
            targetBar.setTextColor(ColorOSStyle.PRIMARY);
            targetBar.setBackground(style.createRoundRect(0xFFEAF1FF, 12));
        } else {
            targetBar.setText("⚠ 未安装 Eta Flat");
            targetBar.setTextColor(ColorOSStyle.ERROR);
            targetBar.setBackground(style.createRoundRect(ColorOSStyle.ERROR_BG, 12));
        }
    }

    // ============ Tab 0：状态页 ============

    private void buildStatusTab() {
        contentArea.addView(createUpdateBannerCard(), createCardLp());
        contentArea.addView(createDoctorBannerCard(), createCardLp());

        baselineBar = new TextView(context);
        baselineBar.setText("宿主版本读取中…");
        style.setTextSp(baselineBar, ColorOSStyle.TEXT_CAPTION);
        baselineBar.setTextColor(ColorOSStyle.NEUTRAL_900);
        int padBar = style.dp(12);
        baselineBar.setPadding(padBar, padBar, padBar, padBar);
        baselineBar.setBackground(style.createRoundRect(ColorOSStyle.NEUTRAL_50, ColorOSStyle.RADIUS_ITEM));
        contentArea.addView(baselineBar, createCardLp());

        contentArea.addView(createMetricsRow());
        subCountersBar = new TextView(context);
        subCountersBar.setText("核心注入 -- · 场景路由 --");
        style.setTextSp(subCountersBar, ColorOSStyle.TEXT_CAPTION);
        subCountersBar.setTextColor(ColorOSStyle.NEUTRAL_600);
        subCountersBar.setGravity(Gravity.CENTER);
        subCountersBar.setPadding(0, style.dp(6), 0, style.dp(10));
        contentArea.addView(subCountersBar);
        contentArea.addView(createHookStatusCard());

        LinearLayout actionRow = new LinearLayout(context);
        actionRow.setOrientation(HORIZONTAL);
        Button btnRefresh = createSecondaryButton("刷新状态");
        btnRefresh.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { loadStatusData(); }
        });
        LayoutParams lp1 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp1.setMargins(0, 0, style.dp(8), 0);
        actionRow.addView(btnRefresh, lp1);

        Button btnUpdate = createSecondaryButton("检查更新");
        btnUpdate.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { triggerCheckUpdate(); }
        });
        actionRow.addView(btnUpdate, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        contentArea.addView(actionRow, createCardLp());

        Button btnRestart = new Button(context);
        btnRestart.setText("清空状态并强停重启 " + FileIO.targetLabel(FileIO.targetPkg(context)));
        style.setTextSp(btnRestart, ColorOSStyle.TEXT_BODY);
        btnRestart.setTextColor(Color.WHITE);
        btnRestart.setBackground(style.createRippleButton(ColorOSStyle.ERROR,
                ColorOSStyle.ERROR - 0x22000000, ColorOSStyle.RADIUS_ITEM));
        int padBtn = style.dp(12);
        btnRestart.setPadding(padBtn, padBtn, padBtn, padBtn);
        btnRestart.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { confirmAndRestart(); }
        });
        contentArea.addView(btnRestart, createCardLp());

        loadStatusData();
    }

    private View createMetricsRow() {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setBackground(style.createRoundRect(ColorOSStyle.BG_CARD, ColorOSStyle.RADIUS_CARD));
        int pad = style.dp(ColorOSStyle.PADDING_CARD);
        row.setPadding(pad, pad, pad, pad);

        String[] labels = {"注入次数", "载荷长度", "系统消息"};
        for (int i = 0; i < labels.length; i++) {
            LinearLayout item = new LinearLayout(context);
            item.setOrientation(VERTICAL);
            item.setGravity(Gravity.CENTER);

            TextView value = new TextView(context);
            value.setText("--");
            value.setId(1000 + i);
            style.setTextSp(value, 22f);
            value.setTextColor(ColorOSStyle.PRIMARY);
            value.setTypeface(Typeface.DEFAULT_BOLD);
            value.setGravity(Gravity.CENTER);
            item.addView(value);

            TextView label = new TextView(context);
            label.setText(labels[i]);
            style.setTextSp(label, ColorOSStyle.TEXT_CAPTION);
            label.setTextColor(ColorOSStyle.NEUTRAL_600);
            label.setGravity(Gravity.CENTER);
            item.addView(label);

            row.addView(item, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        }
        return row;
    }

    private View createHookStatusCard() {
        LinearLayout card = createSettingsCard("Hook 点状态（3 项）");
        statusText = new TextView(context);
        statusText.setText("读取中…");
        style.setTextSp(statusText, ColorOSStyle.TEXT_SECONDARY);
        statusText.setTextColor(ColorOSStyle.NEUTRAL_600);
        statusText.setLineSpacing(style.dp(3), 1f);
        card.addView(statusText);
        return card;
    }

    private void loadStatusData() {
        FileIO.readFileAsync(context, "status.json", new FileIO.ReadCallback() {
            @Override public void onResult(String content, boolean success) {
                if (!success || content == null || content.isEmpty()) {
                    baselineBar.setText("尚未检测到运行记录（请先在 LSPosed 勾选 " + FileIO.targetPkg(context) + " 并重启宿主）");
                    baselineBar.setBackground(style.createRoundRect(ColorOSStyle.NEUTRAL_50, ColorOSStyle.RADIUS_ITEM));
                    statusText.setText("（暂无 status.json）");
                    updateDoctorBanner(true, "未检测到模块运行态（status.json 缺失）");
                    return;
                }
                try {
                    TextView tvCount = findViewById(1000);
                    TextView tvBytes = findViewById(1001);
                    TextView tvMsgs = findViewById(1002);
                    if (tvCount != null) tvCount.setText(extractToken(content, "injectCount"));
                    if (tvBytes != null) tvBytes.setText(extractToken(content, "lastBytes") + " B");
                    if (tvMsgs != null) tvMsgs.setText(extractToken(content, "lastMsgs"));
                    if (subCountersBar != null) {
                        String ci = extractToken(content, "coreInjected");
                        String sr = extractToken(content, "sceneRouted");
                        subCountersBar.setText("核心注入 " + (ci.isEmpty() ? "0" : ci)
                                + " · 场景路由 " + (sr.isEmpty() ? "0" : sr));
                    }

                    String match = extractToken(content, "baselineMatch");
                    String clientName = extractString(content, "clientVersionName");
                    String clientCode = extractToken(content, "clientVersionCode");
                    String baselineName = extractString(content, "baselineName");
                    String baselineCode = extractToken(content, "baselineCode");

                    boolean hasBadState = "false".equals(match)
                            || content.contains("\"drifted\"")
                            || content.contains("\"missing\"")
                            || content.contains("\"unlocated\"")
                            || content.contains("\"error\"");

                    if ("true".equals(match)) {
                        baselineBar.setText("✓ 宿主 " + clientName + " (" + clientCode + ")，与模块基线匹配");
                        baselineBar.setBackground(style.createRoundRect(ColorOSStyle.SUCCESS_BG, ColorOSStyle.RADIUS_ITEM));
                    } else if ("false".equals(match)) {
                        baselineBar.setText("⚠ 宿主版本 " + clientName + " (" + clientCode
                                + ") 与模块基线 " + baselineName + " (" + baselineCode + ") 不一致，可能已漂移");
                        baselineBar.setBackground(style.createRoundRect(ColorOSStyle.WARNING_BG, ColorOSStyle.RADIUS_ITEM));
                    } else {
                        baselineBar.setText("宿主版本未知（Eta Flat 尚未完成初始化）");
                        baselineBar.setBackground(style.createRoundRect(ColorOSStyle.NEUTRAL_50, ColorOSStyle.RADIUS_ITEM));
                    }
                    updateDoctorBanner(hasBadState, hasBadState ? "检测到版本或 Hook 状态异常" : null);
                    statusText.setText(formatHookStatus(content));
                } catch (Throwable t) {
                    updateDoctorBanner(true, "状态解析异常");
                    statusText.setText("解析状态失败: " + t.getMessage());
                }
            }
        });
    }

    private String formatHookStatus(String json) {
        String[] points = {
            "buildSystemMessages", "killReasoning", "requestPatch"
        };
        String[] labels = {
            "提示词装配", "思考控制", "场景路由/模型覆盖"
        };
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < points.length; i++) {
            String point = points[i];
            int idx = json.indexOf("\"point\":\"" + point + "\"");
            if (idx < 0) {
                sb.append("◯ ").append(point).append("（").append(labels[i]).append("） [pending]\n");
                continue;
            }
            String state = extractFieldAfter(json, idx, "state");
            String sig = extractFieldAfter(json, idx, "sig");
            String icon = ("hooked".equals(state) || "disabled".equals(state)) ? "◉" : "◯";
            sb.append(icon).append(" ").append(point).append("（").append(labels[i]).append("）");
            if ("hooked".equals(state)) sb.append(" ✓");
            else if ("disabled".equals(state)) sb.append(" · 已禁用");
            else if ("drifted".equals(state)) sb.append(" ⚠ 漂移");
            else if ("missing".equals(state) || "unlocated".equals(state)) sb.append(" ✗ 未命中");
            else sb.append(" · ").append(state);
            sb.append("\n");
            if (sig != null && !sig.isEmpty()) {
                sb.append("    ").append(sig).append("\n");
            }
        }
        return sb.toString().trim();
    }

    // ============ Tab 1：场景页（按需路由 + 自定义场景管理） ============

    private void buildScenesTab() {
        LinearLayout modeCard = createSettingsCard("场景注入模式（推荐按需路由）");
        sceneModeBar = new LinearLayout(context);
        sceneModeBar.setOrientation(HORIZONTAL);
        sceneModeBar.setBackground(style.createRoundRect(ColorOSStyle.NEUTRAL_50, ColorOSStyle.RADIUS_ITEM));
        int pad = style.dp(4);
        sceneModeBar.setPadding(pad, pad, pad, pad);
        modeCard.addView(sceneModeBar);

        sceneModeDescTv = new TextView(context);
        style.setTextSp(sceneModeDescTv, ColorOSStyle.TEXT_CAPTION);
        sceneModeDescTv.setTextColor(ColorOSStyle.NEUTRAL_600);
        sceneModeDescTv.setLineSpacing(style.dp(2), 1f);
        sceneModeDescTv.setPadding(0, style.dp(8), 0, 0);
        modeCard.addView(sceneModeDescTv);
        contentArea.addView(modeCard, createCardLp());

        LinearLayout manageCard = createSettingsCard("场景库（files/scenes）");
        sceneSummaryTv = new TextView(context);
        sceneSummaryTv.setText("正在扫描场景目录…");
        style.setTextSp(sceneSummaryTv, ColorOSStyle.TEXT_SECONDARY);
        sceneSummaryTv.setTextColor(ColorOSStyle.NEUTRAL_600);
        manageCard.addView(sceneSummaryTv);

        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(HORIZONTAL);
        LayoutParams rowLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rowLp.setMargins(0, style.dp(10), 0, 0);

        Button btnNew = createPrimaryButton("+ 新建场景");
        btnNew.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { showSceneEditorDialog(null); }
        });
        LayoutParams b1 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.15f);
        b1.setMargins(0, 0, style.dp(6), 0);
        btnRow.addView(btnNew, b1);

        Button btnImport = createSecondaryButton("导入 .md/.zip");
        btnImport.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { pickAndImportScene(); }
        });
        LayoutParams b2 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.05f);
        b2.setMargins(0, 0, style.dp(6), 0);
        btnRow.addView(btnImport, b2);

        Button btnExport = createSecondaryButton("导出 .zip");
        btnExport.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { startExportScenesZip(); }
        });
        btnRow.addView(btnExport, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.9f));
        manageCard.addView(btnRow, rowLp);

        LinearLayout toolRow = new LinearLayout(context);
        toolRow.setOrientation(HORIZONTAL);
        LayoutParams toolRowLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        toolRowLp.setMargins(0, style.dp(8), 0, 0);

        Button btnConflict = createSecondaryButton("冲突检测");
        btnConflict.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { runSceneConflictCheck(); }
        });
        LayoutParams tb1 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        tb1.setMargins(0, 0, style.dp(6), 0);
        toolRow.addView(btnConflict, tb1);

        Button btnSim = createSecondaryButton("试测路由");
        btnSim.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { showRouteSimulatorDialog(); }
        });
        LayoutParams tb2 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        tb2.setMargins(0, 0, style.dp(6), 0);
        toolRow.addView(btnSim, tb2);

        Button btnReset = createSecondaryButton("重置精选");
        btnReset.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { confirmResetScenes(); }
        });
        toolRow.addView(btnReset, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        manageCard.addView(toolRow, toolRowLp);
        contentArea.addView(manageCard, createCardLp());

        sceneListBox = new LinearLayout(context);
        sceneListBox.setOrientation(VERTICAL);
        sceneListBox.setBackground(style.createRoundRect(ColorOSStyle.BG_CARD, ColorOSStyle.RADIUS_CARD));
        int cp = style.dp(ColorOSStyle.PADDING_CARD);
        sceneListBox.setPadding(cp, cp, cp, cp);
        contentArea.addView(sceneListBox, createCardLp());

        LinearLayout guideCard = createSettingsCard("场景与导入导出说明");
        TextView guideTv = new TextView(context);
        guideTv.setText(
                "1. 自由导入导出：点击「导入 .md/.zip」或「导出 .zip」，通过系统文件框任意选目录（Root 与免 Root 均可）；重名时可选择改名保留、跳过或覆盖，编辑已有场景也可单独导出 .md。\n"
                + "2. 三层防漏命中：先按当前提问匹配（同分时自建优先于内置）；短追问自动继承前 3 轮上下文；非闲聊仍 0 命中时走可选的 fallback: true 兜底场景。\n"
                + "3. 冲突与试测：点「冲突检测」一键排查标签撞车、重复标题、双态残留与单字无效标签；点「试测路由」输入一句话即可预览命中得分；支持 exclusive: true 独占生效（不叠第 2 个场景）。\n\n"
                + "scene-meta 可选头部示例：\n"
                + "<!-- scene-meta\ntitle: 我的业务规范\ntags: 关键词1, 关键词2\npriority: 15\norigin: user\nfallback: false\nexclusive: false\nenabled: true\n-->"
        );
        style.setTextSp(guideTv, ColorOSStyle.TEXT_CAPTION);
        guideTv.setTextColor(ColorOSStyle.NEUTRAL_600);
        guideTv.setLineSpacing(style.dp(2), 1f);
        guideCard.addView(guideTv);
        contentArea.addView(guideCard, createCardLp());

        loadSceneModeAndList();
    }

    private void loadSceneModeAndList() {
        FileIO.readFileAsync(context, "config.json", new FileIO.ReadCallback() {
            @Override public void onResult(String content, boolean success) {
                if (success && content != null) {
                    currentSceneMode = stringOf(content, "sceneMode", "auto");
                }
                renderSceneModeChips();
                loadScenes();
            }
        });
    }

    private void renderSceneModeChips() {
        if (sceneModeBar == null || sceneModeDescTv == null) return;
        sceneModeBar.removeAllViews();
        final String[] modes = {"auto", "all", "off"};
        final String[] labels = {"智能按需路由", "全量启用场景", "仅精简内核"};
        for (int i = 0; i < modes.length; i++) {
            final String m = modes[i];
            boolean active = m.equalsIgnoreCase(currentSceneMode);
            TextView chip = new TextView(context);
            chip.setText(labels[i]);
            style.setTextSp(chip, ColorOSStyle.TEXT_CAPTION);
            chip.setGravity(Gravity.CENTER);
            chip.setTextColor(active ? Color.WHITE : ColorOSStyle.NEUTRAL_600);
            chip.setBackground(active
                    ? style.createRoundRect(ColorOSStyle.PRIMARY, 10)
                    : style.createRoundRect(Color.TRANSPARENT, 10));
            chip.setPadding(style.dp(4), style.dp(8), style.dp(4), style.dp(8));
            chip.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { updateSceneMode(m); }
            });
            sceneModeBar.addView(chip, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        }

        if ("all".equalsIgnoreCase(currentSceneMode)) {
            sceneModeDescTv.setText("全量模式：将全部已启用场景打包进 system（Token 消耗更高，适合明确需要多领域并存时）。");
        } else if ("off".equalsIgnoreCase(currentSceneMode)) {
            sceneModeDescTv.setText("精简内核模式：只注入精简工作流内核并合并唯一 system，不挂载额外场景。");
        } else {
            sceneModeDescTv.setText("推荐模式：每轮自动根据你的提问匹配 0~2 个最相关场景，绝不把无关内容塞进上下文。");
        }
    }

    private void updateSceneMode(final String nextMode) {
        currentSceneMode = nextMode;
        renderSceneModeChips();
        new Thread(new Runnable() {
            @Override public void run() {
                String raw = FileIO.readFileSync(context, "config.json");
                boolean ok = false;
                try {
                    org.json.JSONObject obj = (raw != null && raw.trim().startsWith("{"))
                            ? new org.json.JSONObject(raw) : new org.json.JSONObject();
                    obj.put("sceneMode", nextMode);
                    ok = FileIO.writeFileSync(context, "config.json", obj.toString());
                } catch (Throwable t) {
                    FileIO.lastWriteError = String.valueOf(t);
                }
                final boolean fOk = ok;
                post(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(context,
                                fOk ? "已切换场景模式：" + nextMode + "（下轮对话生效）"
                                    : "保存失败：" + FileIO.lastWriteError,
                                Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }).start();
    }

    private void loadScenes() {
        new Thread(new Runnable() {
            @Override public void run() {
                final List<SceneManagerUI.SceneItem> list = SceneManagerUI.list(context);
                post(new Runnable() {
                    @Override public void run() { renderScenes(list); }
                });
            }
        }).start();
    }

    private void renderScenes(List<SceneManagerUI.SceneItem> list) {
        if (sceneListBox == null) return;
        sceneListBox.removeAllViews();
        int onCount = 0;
        for (SceneManagerUI.SceneItem e : list) if (e.enabled) onCount++;
        if (sceneSummaryTv != null) {
            sceneSummaryTv.setText("共 " + list.size() + " 个场景（已启用 " + onCount + " / 停用 "
                    + (list.size() - onCount) + "）。修改后下一轮对话立即生效。");
        }
        if (list.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText("暂无场景文件。\n点击上方「+ 新建场景」或「重置精选」恢复内置 8 个场景。");
            style.setTextSp(empty, ColorOSStyle.TEXT_SECONDARY);
            empty.setTextColor(ColorOSStyle.NEUTRAL_600);
            sceneListBox.addView(empty);
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sceneListBox.addView(style.createDivider(context));
            sceneListBox.addView(createSceneRow(list.get(i)));
        }
    }

    private View createSceneRow(final SceneManagerUI.SceneItem item) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(VERTICAL);
        row.setPadding(0, style.dp(10), 0, style.dp(10));

        LinearLayout top = new LinearLayout(context);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout info = new LinearLayout(context);
        info.setOrientation(VERTICAL);
        TextView titleTv = new TextView(context);
        titleTv.setText(item.title);
        style.setTextSp(titleTv, ColorOSStyle.TEXT_BODY);
        titleTv.setTextColor(ColorOSStyle.NEUTRAL_900);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        info.addView(titleTv);

        TextView metaTv = new TextView(context);
        StringBuilder metaSb = new StringBuilder();
        metaSb.append(item.fileName).append(" · P").append(item.priority);
        if (item.userOrigin) metaSb.append(" · 自定义");
        if (item.fallback) metaSb.append(" · 兜底");
        if (item.exclusive) metaSb.append(" · 独占");
        metaSb.append(item.enabled ? " · 已启用" : " · 已停用");
        metaTv.setText(metaSb.toString());
        style.setTextSp(metaTv, ColorOSStyle.TEXT_CAPTION);
        metaTv.setTextColor(item.enabled ? ColorOSStyle.SUCCESS : ColorOSStyle.NEUTRAL_600);
        info.addView(metaTv);
        top.addView(info, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView editBtn = new TextView(context);
        editBtn.setText("编辑");
        style.setTextSp(editBtn, ColorOSStyle.TEXT_CAPTION);
        editBtn.setTextColor(ColorOSStyle.PRIMARY);
        editBtn.setPadding(style.dp(8), style.dp(6), style.dp(8), style.dp(6));
        editBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { showSceneEditorDialog(item); }
        });
        top.addView(editBtn);

        TextView delBtn = new TextView(context);
        delBtn.setText("删除");
        style.setTextSp(delBtn, ColorOSStyle.TEXT_CAPTION);
        delBtn.setTextColor(ColorOSStyle.ERROR);
        delBtn.setPadding(style.dp(8), style.dp(6), style.dp(10), style.dp(6));
        delBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { confirmDeleteScene(item); }
        });
        top.addView(delBtn);

        final CapsuleSwitch sw = new CapsuleSwitch(context, style, true);
        sw.setChecked(item.enabled);
        sw.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                final boolean next = !sw.isChecked();
                sw.setChecked(next);
                new Thread(new Runnable() {
                    @Override public void run() {
                        final boolean ok = SceneManagerUI.toggleEnabled(context, item, next);
                        post(new Runnable() {
                            @Override public void run() {
                                if (!ok) {
                                    Toast.makeText(context, "切换失败：" + FileIO.lastWriteError, Toast.LENGTH_SHORT).show();
                                }
                                loadScenes();
                            }
                        });
                    }
                }).start();
            }
        });
        top.addView(sw);
        row.addView(top);

        if (item.tagsRaw != null && !item.tagsRaw.isEmpty()) {
            TextView tagsTv = new TextView(context);
            String preview = item.tagsRaw.length() > 72 ? item.tagsRaw.substring(0, 72) + "…" : item.tagsRaw;
            tagsTv.setText("关键词: " + preview);
            style.setTextSp(tagsTv, ColorOSStyle.TEXT_CAPTION);
            tagsTv.setTextColor(ColorOSStyle.NEUTRAL_600);
            tagsTv.setPadding(0, style.dp(4), 0, 0);
            row.addView(tagsTv);
        }
        return row;
    }

    private void showSceneEditorDialog(final SceneManagerUI.SceneItem existing) {
        LinearLayout form = new LinearLayout(context);
        form.setOrientation(VERTICAL);
        int p = style.dp(16);
        form.setPadding(p, style.dp(10), p, style.dp(6));

        final EditText etTitle = new EditText(context);
        etTitle.setHint("场景名称（例如：Flutter 跨端开发）");
        if (existing != null) etTitle.setText(existing.title);
        style.setTextSp(etTitle, ColorOSStyle.TEXT_SECONDARY);
        form.addView(etTitle);

        final EditText etTags = new EditText(context);
        etTags.setHint("触发关键词，逗号分隔（留空则自动从正文提取）");
        if (existing != null) etTags.setText(existing.tagsRaw);
        style.setTextSp(etTags, ColorOSStyle.TEXT_CAPTION);
        form.addView(etTags);

        final EditText etPriority = new EditText(context);
        etPriority.setHint("优先级（数字越大越优先，默认 15）");
        etPriority.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        etPriority.setText(String.valueOf(existing != null ? existing.priority : 15));
        style.setTextSp(etPriority, ColorOSStyle.TEXT_CAPTION);
        form.addView(etPriority);

        final CheckBox cbFallback = new CheckBox(context);
        cbFallback.setText("设为兜底场景（仅常规场景 0 命中且非闲聊时生效）");
        cbFallback.setChecked(existing != null && existing.fallback);
        style.setTextSp(cbFallback, ColorOSStyle.TEXT_CAPTION);
        cbFallback.setTextColor(ColorOSStyle.NEUTRAL_900);
        form.addView(cbFallback);

        final CheckBox cbExclusive = new CheckBox(context);
        cbExclusive.setText("独占生效（命中第一名时不叠加第二个场景）");
        cbExclusive.setChecked(existing != null && existing.exclusive);
        style.setTextSp(cbExclusive, ColorOSStyle.TEXT_CAPTION);
        cbExclusive.setTextColor(ColorOSStyle.NEUTRAL_900);
        form.addView(cbExclusive);

        final EditText etBody = new EditText(context);
        etBody.setHint("场景交付标准与执行要求（Markdown 正文）");
        if (existing != null) etBody.setText(existing.body);
        etBody.setGravity(Gravity.TOP | Gravity.START);
        etBody.setMinLines(5);
        etBody.setMaxLines(10);
        etBody.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        style.setTextSp(etBody, ColorOSStyle.TEXT_CAPTION);
        form.addView(etBody);

        ScrollView sv = new ScrollView(context);
        sv.addView(form);

        AlertDialog.Builder builder = new AlertDialog.Builder(context)
                .setTitle(existing == null ? "新建自定义场景" : "编辑场景 · " + existing.fileName)
                .setView(sv)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        final String title = etTitle.getText().toString().trim();
                        final String tags = etTags.getText().toString().trim();
                        final String body = etBody.getText().toString().trim();
                        if (title.isEmpty() || body.isEmpty()) {
                            Toast.makeText(context, "名称和正文不能为空", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        int parsedPrio = existing != null ? existing.priority : 15;
                        try {
                            String pr = etPriority.getText().toString().trim();
                            if (!pr.isEmpty()) parsedPrio = Integer.parseInt(pr);
                        } catch (Throwable ignored) {}
                        final int prio = parsedPrio;
                        final boolean fallback = cbFallback.isChecked();
                        final boolean exclusive = cbExclusive.isChecked();
                        final String targetFile = existing != null
                                ? existing.fileName
                                : SceneManagerUI.buildCustomFileName(title);
                        final String version = (existing != null && !existing.version.isEmpty())
                                ? existing.version : "2";
                        final boolean enabled = existing == null || existing.enabled;
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final boolean ok = SceneManagerUI.saveScene(
                                        context, targetFile, title, tags, prio, enabled,
                                        version, "user", fallback, exclusive, body);
                                post(new Runnable() {
                                    @Override public void run() {
                                        Toast.makeText(context,
                                                ok ? "已保存场景 " + targetFile : "保存失败：" + FileIO.lastWriteError,
                                                Toast.LENGTH_LONG).show();
                                        loadScenes();
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNegativeButton("取消", null);

        if (existing != null) {
            builder.setNeutralButton("导出 .md", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String title = etTitle.getText().toString().trim();
                    if (title.isEmpty()) title = existing.title;
                    String tags = etTags.getText().toString().trim();
                    String body = etBody.getText().toString().trim();
                    if (body.isEmpty()) body = existing.body;
                    int prio = existing.priority;
                    try {
                        String pr = etPriority.getText().toString().trim();
                        if (!pr.isEmpty()) prio = Integer.parseInt(pr);
                    } catch (Throwable ignored) {}
                    String ver = existing.version.isEmpty() ? "2" : existing.version;
                    String orig = existing.origin.isEmpty() && existing.userOrigin ? "user" : existing.origin;
                    final String mdContent = SceneManagerUI.serialize(
                            title, tags, prio, existing.enabled, ver, orig,
                            cbFallback.isChecked(), cbExclusive.isChecked(), body);
                    String baseName = existing.fileName.endsWith(".disabled")
                            ? existing.fileName.substring(0, existing.fileName.length() - ".disabled".length())
                            : existing.fileName;
                    exportSingleSceneMd(baseName, mdContent);
                }
            });
        }
        builder.show();
    }

    private void exportSingleSceneMd(String suggestedName, final String mdContent) {
        FilePicker.create(context, "*/*", suggestedName, new FilePicker.Callback() {
            @Override public void onPicked(final Uri uri, String name) {
                new Thread(new Runnable() {
                    @Override public void run() {
                        final boolean ok = FilePicker.writeText(context, uri, mdContent);
                        post(new Runnable() {
                            @Override public void run() {
                                Toast.makeText(context,
                                        ok ? "已导出场景 .md 文件" : "导出失败：无法写入所选路径",
                                        Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }).start();
            }
            @Override public void onCancel() {}
        });
    }

    private void pickAndImportScene() {
        FilePicker.open(context, "*/*", new FilePicker.Callback() {
            @Override public void onPicked(final Uri uri, final String name) {
                final String rawName = FilePicker.resolveDisplayName(context, uri);
                String lower = (rawName == null ? "" : rawName.trim().toLowerCase(Locale.ROOT));
                if (lower.endsWith(".zip")) {
                    askZipConflictAndImport(uri, rawName);
                    return;
                }
                new Thread(new Runnable() {
                    @Override public void run() {
                        final String content = FilePicker.readText(context, uri);
                        if (content == null || content.trim().isEmpty()) {
                            post(new Runnable() {
                                @Override public void run() { Toast.makeText(context, "读取失败或文件为空", Toast.LENGTH_LONG).show(); }
                            });
                            return;
                        }
                        String safeName = (rawName == null || rawName.trim().isEmpty())
                                ? "custom-import.md" : rawName.trim().replace("/", "").replace("\\", "").replace("..", "");
                        if (safeName.endsWith(".txt")) {
                            safeName = safeName.substring(0, safeName.length() - 4) + ".md";
                        } else if (!safeName.toLowerCase(Locale.ROOT).endsWith(".md")) {
                            safeName += ".md";
                        }
                        final String finalName = safeName;
                        final String conflict = SceneManagerUI.findConflictFile(context, finalName);
                        if (conflict != null) {
                            post(new Runnable() {
                                @Override public void run() {
                                    showSingleImportConflictDialog(finalName, conflict, content);
                                }
                            });
                            return;
                        }
                        final boolean ok = FileIO.writeFileSync(context, "scenes/" + finalName, content);
                        post(new Runnable() {
                            @Override public void run() {
                                Toast.makeText(context,
                                        ok ? "已导入场景 " + finalName : "导入失败：" + FileIO.lastWriteError,
                                        Toast.LENGTH_LONG).show();
                                loadScenes();
                            }
                        });
                    }
                }).start();
            }
            @Override public void onCancel() {}
        });
    }

    private void showSingleImportConflictDialog(final String finalName, final String conflict, final String content) {
        new AlertDialog.Builder(context)
                .setTitle("发现同名场景")
                .setMessage("场景库中已存在「" + conflict + "」，希望如何处理？")
                .setPositiveButton("自动改名保留两者", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final String unique = SceneManagerUI.makeUniqueFileName(context, finalName);
                                final boolean ok = FileIO.writeFileSync(context, "scenes/" + unique, content);
                                post(new Runnable() {
                                    @Override public void run() {
                                        Toast.makeText(context,
                                                ok ? "已改名导入 " + unique : "导入失败：" + FileIO.lastWriteError,
                                                Toast.LENGTH_LONG).show();
                                        loadScenes();
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNeutralButton("覆盖原文件", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        new Thread(new Runnable() {
                            @Override public void run() {
                                FileIO.backup(context, "scenes/" + conflict);
                                final boolean ok = FileIO.writeFileSync(context, "scenes/" + finalName, content);
                                if (ok && !conflict.equals(finalName)) {
                                    FileIO.deleteFileSync(context, "scenes/" + conflict);
                                }
                                post(new Runnable() {
                                    @Override public void run() {
                                        Toast.makeText(context,
                                                ok ? "已备份原文件并覆盖为 " + finalName : "覆盖失败：" + FileIO.lastWriteError,
                                                Toast.LENGTH_LONG).show();
                                        loadScenes();
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void askZipConflictAndImport(final Uri uri, final String rawName) {
        final String[] labels = {"自动改名保留两者（推荐）", "跳过同名文件", "备份并覆盖同名文件"};
        final int[] modes = {
                SceneManagerUI.CONFLICT_RENAME,
                SceneManagerUI.CONFLICT_SKIP,
                SceneManagerUI.CONFLICT_OVERWRITE
        };
        new AlertDialog.Builder(context)
                .setTitle("批量导入 .zip · " + (rawName == null ? "场景包" : rawName))
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        final int mode = modes[which];
                        new Thread(new Runnable() {
                            @Override public void run() {
                                InputStream in = null;
                                SceneManagerUI.ImportPackResult res;
                                try {
                                    in = context.getContentResolver().openInputStream(uri);
                                    res = SceneManagerUI.importZipPack(context, in, mode);
                                } catch (Throwable t) {
                                    res = new SceneManagerUI.ImportPackResult(0, 0, 0, 1, "打开压缩包失败: " + t.getMessage());
                                } finally {
                                    if (in != null) try { in.close(); } catch (Throwable ignored) {}
                                }
                                final SceneManagerUI.ImportPackResult fRes = res;
                                post(new Runnable() {
                                    @Override public void run() {
                                        new AlertDialog.Builder(context)
                                                .setTitle("场景包导入完成")
                                                .setMessage(fRes.detail)
                                                .setPositiveButton("确定", null)
                                                .show();
                                        loadScenes();
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void startExportScenesZip() {
        final String[] scopes = {
                "仅导出自定义场景（origin: user / custom-*）",
                "导出全部已启用场景",
                "导出全部场景（含停用）"
        };
        final int[] scopeValues = {
                SceneManagerUI.EXPORT_CUSTOM_ONLY,
                SceneManagerUI.EXPORT_ENABLED,
                SceneManagerUI.EXPORT_ALL
        };
        new AlertDialog.Builder(context)
                .setTitle("导出场景包 (.zip)")
                .setItems(scopes, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        final int scope = scopeValues[which];
                        String stamp = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
                        String suggested = "FlatPurge-scenes-" + stamp + ".zip";
                        FilePicker.create(context, "application/zip", suggested, new FilePicker.Callback() {
                            @Override public void onPicked(final Uri uri, String name) {
                                new Thread(new Runnable() {
                                    @Override public void run() {
                                        OutputStream out = null;
                                        SceneManagerUI.ExportPackResult res;
                                        try {
                                            out = context.getContentResolver().openOutputStream(uri, "wt");
                                        } catch (Throwable ignored) {
                                            out = null;
                                        }
                                        try {
                                            if (out == null) out = context.getContentResolver().openOutputStream(uri);
                                            res = SceneManagerUI.exportZipPack(context, scope, out);
                                        } catch (Throwable t) {
                                            res = new SceneManagerUI.ExportPackResult(0, "导出失败: " + t.getMessage());
                                        } finally {
                                            if (out != null) try { out.close(); } catch (Throwable ignored) {}
                                        }
                                        final SceneManagerUI.ExportPackResult fRes = res;
                                        post(new Runnable() {
                                            @Override public void run() {
                                                Toast.makeText(context, fRes.detail, Toast.LENGTH_LONG).show();
                                            }
                                        });
                                    }
                                }).start();
                            }
                            @Override public void onCancel() {}
                        });
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void runSceneConflictCheck() {
        Toast.makeText(context, "正在扫描场景冲突…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override public void run() {
                final SceneManagerUI.ConflictReport report =
                        SceneManagerUI.analyzeConflicts(SceneManagerUI.list(context));
                post(new Runnable() {
                    @Override public void run() {
                        TextView tv = new TextView(context);
                        tv.setText(report.summaryText);
                        style.setTextSp(tv, ColorOSStyle.TEXT_CAPTION);
                        tv.setTextColor(ColorOSStyle.NEUTRAL_900);
                        tv.setLineSpacing(style.dp(2), 1f);
                        int pad = style.dp(16);
                        tv.setPadding(pad, style.dp(10), pad, pad);
                        tv.setTextIsSelectable(true);
                        ScrollView sv = new ScrollView(context);
                        sv.addView(tv);
                        new AlertDialog.Builder(context)
                                .setTitle(report.issueCount == 0 ? "冲突检测 · 一切正常" : "冲突检测 · " + report.issueCount + " 项提醒")
                                .setView(sv)
                                .setPositiveButton("确定", null)
                                .setNeutralButton("复制报告", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) {
                                        try {
                                            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                                            if (cm != null) {
                                                cm.setPrimaryClip(ClipData.newPlainText("scene-conflicts", report.summaryText));
                                                Toast.makeText(context, "报告已复制", Toast.LENGTH_SHORT).show();
                                            }
                                        } catch (Throwable ignored) {}
                                    }
                                })
                                .show();
                    }
                });
            }
        }).start();
    }

    private void showRouteSimulatorDialog() {
        final EditText etQuery = new EditText(context);
        etQuery.setHint("输入一句真实提问，测试会命中哪个场景");
        etQuery.setMinLines(3);
        etQuery.setMaxLines(6);
        etQuery.setGravity(Gravity.TOP | Gravity.START);
        style.setTextSp(etQuery, ColorOSStyle.TEXT_SECONDARY);
        int pad = style.dp(16);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(VERTICAL);
        box.setPadding(pad, style.dp(10), pad, style.dp(4));
        box.addView(etQuery);

        new AlertDialog.Builder(context)
                .setTitle("试测路由")
                .setView(box)
                .setPositiveButton("立即试测", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        final String q = etQuery.getText().toString().trim();
                        if (q.isEmpty()) {
                            Toast.makeText(context, "请输入测试提问", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final SceneManagerUI.SimulationResult sim =
                                        SceneManagerUI.simulateRoute(SceneManagerUI.list(context), q);
                                final StringBuilder msg = new StringBuilder();
                                msg.append("测试提问：").append(q).append("\n\n");
                                if ("current".equals(sim.source)) {
                                    msg.append("路由结论：直接命中（").append(sim.selected.size()).append(" 个场景）\n");
                                } else if ("fallback".equals(sim.source)) {
                                    msg.append("路由结论：常规 0 命中 -> 兜底生效\n");
                                } else {
                                    msg.append("路由结论：未命中（0 场景）\n");
                                }
                                if (!sim.selected.isEmpty()) {
                                    msg.append("\n【本轮挂载】\n");
                                    for (int i = 0; i < sim.selected.size(); i++) {
                                        SceneManagerUI.SimulationCandidate c = sim.selected.get(i);
                                        msg.append(i + 1).append(". ").append(c.item.title)
                                           .append("（得分 ").append(c.score)
                                           .append(" · P").append(c.item.priority)
                                           .append(c.item.userOrigin ? " · 自建" : "")
                                           .append(c.item.exclusive ? " · 独占" : "")
                                           .append("）\n   命中词：").append(c.matchedTags).append('\n');
                                    }
                                }
                                if (!sim.candidates.isEmpty()) {
                                    msg.append("\n【候选得分前 5】\n");
                                    for (int i = 0; i < sim.candidates.size(); i++) {
                                        SceneManagerUI.SimulationCandidate c = sim.candidates.get(i);
                                        msg.append("• ").append(c.item.title)
                                           .append("：").append(c.score).append("分 ")
                                           .append(c.matchedTags).append('\n');
                                    }
                                }
                                post(new Runnable() {
                                    @Override public void run() {
                                        new AlertDialog.Builder(context)
                                                .setTitle("路由试测结果")
                                                .setMessage(msg.toString().trim())
                                                .setPositiveButton("确定", null)
                                                .show();
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmDeleteScene(final SceneManagerUI.SceneItem item) {
        new AlertDialog.Builder(context)
                .setTitle("删除场景")
                .setMessage("确定删除场景「" + item.title + "」(" + item.fileName + ")？")
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final boolean ok = SceneManagerUI.deleteScene(context, item.fileName);
                                post(new Runnable() {
                                    @Override public void run() {
                                        Toast.makeText(context, ok ? "已删除" : "删除失败", Toast.LENGTH_SHORT).show();
                                        loadScenes();
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmResetScenes() {
        new AlertDialog.Builder(context)
                .setTitle("重置为新版精选场景")
                .setMessage("将恢复 8 个内置精选场景（不会删除你自定义或标记 origin: user 的场景）。确定继续吗？")
                .setPositiveButton("确定重置", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final AssetRepair.RepairResult res = AssetRepair.resetBuiltinScenes(context);
                                post(new Runnable() {
                                    @Override public void run() {
                                        Toast.makeText(context,
                                                res.failed == 0 ? "已重置 " + res.wrote + " 个精选场景"
                                                                : "重置部分失败：" + res.errorHint,
                                                Toast.LENGTH_LONG).show();
                                        loadScenes();
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ============ Tab 1：技能页 ============

    private void buildSkillsTab() {
        LinearLayout topCard = createSettingsCard("技能包管理（files/skills）");
        skillSummaryTv = new TextView(context);
        skillSummaryTv.setText("正在扫描技能目录…");
        style.setTextSp(skillSummaryTv, ColorOSStyle.TEXT_SECONDARY);
        skillSummaryTv.setTextColor(ColorOSStyle.NEUTRAL_600);
        topCard.addView(skillSummaryTv);

        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(HORIZONTAL);
        LayoutParams rowLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rowLp.setMargins(0, style.dp(10), 0, 0);

        Button btnImport = createSecondaryButton("导入技能包");
        btnImport.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { pickAndImportSkill(); }
        });
        LayoutParams b1 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.2f);
        b1.setMargins(0, 0, style.dp(6), 0);
        btnRow.addView(btnImport, b1);

        Button btnAllOn = createSecondaryButton("全部启用");
        btnAllOn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { batchToggleSkills(true); }
        });
        LayoutParams b2 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        b2.setMargins(0, 0, style.dp(6), 0);
        btnRow.addView(btnAllOn, b2);

        Button btnAllOff = createSecondaryButton("全部停用");
        btnAllOff.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { batchToggleSkills(false); }
        });
        btnRow.addView(btnAllOff, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        topCard.addView(btnRow, rowLp);
        contentArea.addView(topCard, createCardLp());

        skillListBox = new LinearLayout(context);
        skillListBox.setOrientation(VERTICAL);
        skillListBox.setBackground(style.createRoundRect(ColorOSStyle.BG_CARD, ColorOSStyle.RADIUS_CARD));
        int pad = style.dp(ColorOSStyle.PADDING_CARD);
        skillListBox.setPadding(pad, pad, pad, pad);
        contentArea.addView(skillListBox, createCardLp());

        loadSkills();
    }

    private void loadSkills() {
        new Thread(new Runnable() {
            @Override public void run() {
                final List<SkillManager.SkillEntry> list = SkillManager.list(context);
                post(new Runnable() {
                    @Override public void run() { renderSkills(list); }
                });
            }
        }).start();
    }

    private void renderSkills(List<SkillManager.SkillEntry> list) {
        if (skillListBox == null) return;
        skillListBox.removeAllViews();
        int onCount = 0;
        for (SkillManager.SkillEntry e : list) if (e.enabled) onCount++;
        if (skillSummaryTv != null) {
            skillSummaryTv.setText("已安装 " + list.size() + " 个技能（已启用 " + onCount + " / 停用 "
                    + (list.size() - onCount) + "）。支持导入 .zip / .tar.gz / .tar 技能包，切换后重启宿主生效。");
        }
        if (list.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText("暂无已安装的技能包。\n可点上方「导入技能包」选择含 SKILL.md 的压缩包，或通过 Eta Flat 内置技能页安装。");
            style.setTextSp(empty, ColorOSStyle.TEXT_SECONDARY);
            empty.setTextColor(ColorOSStyle.NEUTRAL_600);
            skillListBox.addView(empty);
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) skillListBox.addView(style.createDivider(context));
            skillListBox.addView(createSkillRow(list.get(i)));
        }
    }

    private View createSkillRow(final SkillManager.SkillEntry entry) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(VERTICAL);
        row.setPadding(0, style.dp(10), 0, style.dp(10));

        LinearLayout top = new LinearLayout(context);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout info = new LinearLayout(context);
        info.setOrientation(VERTICAL);
        TextView nameTv = new TextView(context);
        nameTv.setText(entry.name + (entry.protectedBuiltin ? " [内置]" : ""));
        style.setTextSp(nameTv, ColorOSStyle.TEXT_BODY);
        nameTv.setTextColor(ColorOSStyle.NEUTRAL_900);
        nameTv.setTypeface(Typeface.DEFAULT_BOLD);
        info.addView(nameTv);

        TextView idTv = new TextView(context);
        idTv.setText("id: " + entry.id + (entry.enabled ? " · 已启用" : " · 已停用"));
        style.setTextSp(idTv, ColorOSStyle.TEXT_CAPTION);
        idTv.setTextColor(entry.enabled ? ColorOSStyle.SUCCESS : ColorOSStyle.NEUTRAL_600);
        info.addView(idTv);
        top.addView(info, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        if (!entry.protectedBuiltin) {
            TextView del = new TextView(context);
            del.setText("删除");
            style.setTextSp(del, ColorOSStyle.TEXT_CAPTION);
            del.setTextColor(ColorOSStyle.ERROR);
            del.setPadding(style.dp(10), style.dp(6), style.dp(10), style.dp(6));
            del.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { confirmDeleteSkill(entry); }
            });
            top.addView(del);
        }

        final CapsuleSwitch sw = new CapsuleSwitch(context, style, true);
        sw.setChecked(entry.enabled);
        sw.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                final boolean next = !sw.isChecked();
                sw.setChecked(next);
                new Thread(new Runnable() {
                    @Override public void run() {
                        final boolean ok = SkillManager.setEnabled(context, entry.id, next);
                        post(new Runnable() {
                            @Override public void run() {
                                if (!ok) {
                                    Toast.makeText(context, "切换失败，请检查 Root 权限", Toast.LENGTH_SHORT).show();
                                }
                                loadSkills();
                            }
                        });
                    }
                }).start();
            }
        });
        top.addView(sw);
        row.addView(top);

        if (entry.description != null && !entry.description.isEmpty()) {
            TextView descTv = new TextView(context);
            descTv.setText(entry.description);
            style.setTextSp(descTv, ColorOSStyle.TEXT_CAPTION);
            descTv.setTextColor(ColorOSStyle.NEUTRAL_600);
            descTv.setPadding(0, style.dp(4), 0, 0);
            row.addView(descTv);
        }
        return row;
    }

    private void batchToggleSkills(final boolean enable) {
        Toast.makeText(context, enable ? "正在全部启用…" : "正在全部停用…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override public void run() {
                final int n = SkillManager.setAllEnabled(context, enable);
                post(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(context, "已处理 " + n + " 个技能（重启宿主生效）", Toast.LENGTH_SHORT).show();
                        loadSkills();
                    }
                });
            }
        }).start();
    }

    private void confirmDeleteSkill(final SkillManager.SkillEntry entry) {
        new AlertDialog.Builder(context)
                .setTitle("删除技能")
                .setMessage("确定永久删除技能「" + entry.name + "」(" + entry.id + ")？")
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final boolean ok = SkillManager.deleteSkill(context, entry.id);
                                post(new Runnable() {
                                    @Override public void run() {
                                        Toast.makeText(context, ok ? "已删除" : "删除失败", Toast.LENGTH_SHORT).show();
                                        loadSkills();
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void pickAndImportSkill() {
        FilePicker.open(context, "*/*", new FilePicker.Callback() {
            @Override public void onPicked(final Uri uri, final String name) {
                final String realName = FilePicker.resolveDisplayName(context, uri);
                Toast.makeText(context, "正在解压并安装 " + realName + "…", Toast.LENGTH_SHORT).show();
                new Thread(new Runnable() {
                    @Override public void run() {
                        final SkillManager.ImportResult res = SkillManager.importArchive(context, uri, realName);
                        post(new Runnable() {
                            @Override public void run() {
                                Toast.makeText(context, res.message, Toast.LENGTH_LONG).show();
                                loadSkills();
                            }
                        });
                    }
                }).start();
            }
            @Override public void onCancel() {}
        });
    }

    // ============ Tab 2：诊断页 ============

    private void buildDiagTab() {
        Button btnAskDoctor = createPrimaryButton("一键让 Eta 诊断（自动附带体检与状态摘要）");
        btnAskDoctor.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { launchEtaDoctor(null); }
        });
        contentArea.addView(btnAskDoctor, createCardLp());

        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(HORIZONTAL);
        Button btnRefresh = createSecondaryButton("刷新");
        btnRefresh.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { loadDiagData(); }
        });
        LayoutParams lp1 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp1.setMargins(0, 0, style.dp(8), 0);
        btnRow.addView(btnRefresh, lp1);

        Button btnCopy = createSecondaryButton("复制摘要");
        btnCopy.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { copyDigest(); }
        });
        LayoutParams lp2 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp2.setMargins(0, 0, style.dp(8), 0);
        btnRow.addView(btnCopy, lp2);

        Button btnExport = createSecondaryButton("导出 .jsonl");
        btnExport.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                FileIO.exportDiagAsync(context, new FileIO.WriteCallback() {
                    @Override public void onResult(boolean ok, String msg) {
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
        btnRow.addView(btnExport, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        contentArea.addView(btnRow, createCardLp());

        LinearLayout toolRow = new LinearLayout(context);
        toolRow.setOrientation(HORIZONTAL);
        Button btnHealth = createSecondaryButton("一键体检");
        btnHealth.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { runHealthCheck(); }
        });
        LayoutParams tlp1 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        tlp1.setMargins(0, 0, style.dp(8), 0);
        toolRow.addView(btnHealth, tlp1);

        Button btnLog = createSecondaryButton("查看日志");
        btnLog.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { showLogTail(); }
        });
        LayoutParams tlp2 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        tlp2.setMargins(0, 0, style.dp(8), 0);
        toolRow.addView(btnLog, tlp2);

        Button btnBoot = createSecondaryButton("补齐文件");
        btnBoot.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { runBootstrap(); }
        });
        toolRow.addView(btnBoot, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        contentArea.addView(toolRow, createCardLp());

        Button btnSelfCheck = createSecondaryButton("一键自检探针（验证内核/按需路由/不泄漏）");
        btnSelfCheck.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { runSelfCheckProbe(); }
        });
        contentArea.addView(btnSelfCheck, createCardLp());

        diagList = new LinearLayout(context);
        diagList.setOrientation(VERTICAL);
        diagList.setBackground(style.createRoundRect(ColorOSStyle.BG_CARD, ColorOSStyle.RADIUS_CARD));
        int pad = style.dp(ColorOSStyle.PADDING_CARD);
        diagList.setPadding(pad, pad, pad, pad);
        contentArea.addView(diagList, createCardLp());

        LinearLayout cmpCard = createSettingsCard("注入前后快照对照");
        LinearLayout cmpRow = new LinearLayout(context);
        cmpRow.setOrientation(HORIZONTAL);
        Button btnBefore = createSecondaryButton("prompt-before");
        btnBefore.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { viewFile("prompt-before.json"); }
        });
        LayoutParams lp3 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp3.setMargins(0, style.dp(6), style.dp(8), 0);
        cmpRow.addView(btnBefore, lp3);

        Button btnAfter = createSecondaryButton("prompt-after");
        btnAfter.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { viewFile("prompt-after.json"); }
        });
        LayoutParams lp4 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp4.setMargins(0, style.dp(6), 0, 0);
        cmpRow.addView(btnAfter, lp4);
        cmpCard.addView(cmpRow);
        contentArea.addView(cmpCard, createCardLp());

        loadDiagData();
    }

    private void loadDiagData() {
        if (diagList == null) return;
        diagList.removeAllViews();
        TextView loading = new TextView(context);
        loading.setText("读取中…");
        style.setTextSp(loading, ColorOSStyle.TEXT_CAPTION);
        loading.setTextColor(ColorOSStyle.NEUTRAL_600);
        diagList.addView(loading);

        new Thread(new Runnable() {
            @Override public void run() {
                String content = FileIO.readFileSync(context, "events.jsonl");
                if (content != null) {
                    String[] lines = content.split("\n");
                    int start = Math.max(0, lines.length - 60);
                    StringBuilder sb = new StringBuilder();
                    for (int i = start; i < lines.length; i++) {
                        if (lines[i].trim().length() > 0) sb.append(lines[i]).append("\n");
                    }
                    content = sb.toString();
                }
                final String fc = content;
                post(new Runnable() {
                    @Override public void run() { renderEvents(fc); }
                });
            }
        }).start();
    }

    private void renderEvents(String content) {
        try {
            diagList.removeAllViews();
            diagRaw = content == null ? "" : content;
            if (content == null || content.trim().isEmpty()) {
                TextView empty = new TextView(context);
                empty.setText("（暂无事件记录）");
                style.setTextSp(empty, ColorOSStyle.TEXT_CAPTION);
                empty.setTextColor(ColorOSStyle.NEUTRAL_600);
                diagList.addView(empty);
                return;
            }
            String[] lines = content.split("\n");
            int added = 0;
            for (int i = lines.length - 1; i >= 0 && added < 40; i--) {
                String line = lines[i].trim();
                if (line.isEmpty() || !line.startsWith("{")) continue;
                View row = createEventRow(line);
                if (row == null) continue;
                if (added > 0) diagList.addView(style.createDivider(context));
                diagList.addView(row);
                added++;
            }
        } catch (Throwable t) {
            TextView err = new TextView(context);
            err.setText("渲染事件失败: " + t);
            diagList.addView(err);
        }
    }

    private View createEventRow(String line) {
        try {
            String type = extractString(line, "type");
            if (type.isEmpty()) return null;
            String tsRaw = extractToken(line, "t");
            long ts = 0L;
            try { ts = Long.parseLong(tsRaw); } catch (Throwable ignored) {}

            LinearLayout row = new LinearLayout(context);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, style.dp(9), 0, style.dp(9));

            TextView time = new TextView(context);
            String timeStr = "--:--:--";
            try { timeStr = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(ts)); } catch (Throwable ignored) {}
            time.setText(timeStr);
            style.setTextSp(time, ColorOSStyle.TEXT_CAPTION);
            time.setTextColor(ColorOSStyle.NEUTRAL_600);
            time.setTypeface(Typeface.MONOSPACE);
            row.addView(time, new LayoutParams(style.dp(70), LayoutParams.WRAP_CONTENT));

            int badgeBg = 0xFF8E9099;
            if ("inject".equals(type)) badgeBg = 0xFF34C759;
            else if ("hook".equals(type) || "fingerprint".equals(type)) badgeBg = 0xFF246BFD;
            else if ("scene_route".equals(type)) badgeBg = 0xFF0EA5E9;
            else if ("error".equals(type)) badgeBg = 0xFFFF3B30;
            else if ("response".equals(type) || "retry_start".equals(type) || "retry_result".equals(type) || "refusal".equals(type)) badgeBg = 0xFF8B5CF6;
            else if ("neutralize".equals(type) || "filter".equals(type) || "filter_reason".equals(type) || "retry_skip".equals(type)) badgeBg = 0xFFF59E0B;
            else if ("entry".equals(type)) badgeBg = 0xFF10B981;

            TextView badge = style.createBadge(context, type, badgeBg, Color.WHITE);
            LayoutParams blp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            blp.setMargins(0, 0, style.dp(8), 0);
            row.addView(badge, blp);

            TextView summary = new TextView(context);
            summary.setText(eventSummary(line, type));
            style.setTextSp(summary, ColorOSStyle.TEXT_SECONDARY);
            summary.setTextColor(ColorOSStyle.NEUTRAL_900);
            row.addView(summary, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            return row;
        } catch (Throwable t) {
            return null;
        }
    }

    private String eventSummary(String line, String type) {
        if ("inject".equals(type)) {
            return extractToken(line, "bytes") + " B · " + extractToken(line, "msgs") + " 条消息";
        }
        if ("scene_route".equals(type)) {
            String mode = extractString(line, "mode");
            String source = extractString(line, "source");
            String matched = extractString(line, "matched");
            if ("miss".equals(source)) {
                return "[" + mode + "] 未命中（0 场景）";
            }
            if ("context".equals(source)) {
                return "[" + mode + "·上下文延续] 命中：" + matched;
            }
            if ("fallback".equals(source)) {
                return "[" + mode + "·兜底] 命中：" + matched;
            }
            return "[" + mode + "] 命中：" + (matched.isEmpty() ? "（无）" : matched);
        }
        if ("model_override".equals(type)) {
            String st = extractString(line, "state");
            return "applied".equals(st)
                    ? "模型覆盖：" + extractString(line, "from") + " → " + extractString(line, "to")
                    : "当前模型：" + extractString(line, "from");
        }
        if ("fingerprint".equals(type)) {
            return "结构指纹兜底 " + extractString(line, "point") + " → " + extractString(line, "state");
        }
        if ("hook".equals(type)) {
            return extractToken(line, "point") + " → " + extractToken(line, "state");
        }
        if ("error".equals(type)) return extractString(line, "msg");
        if ("baseline".equals(type)) {
            String vn = extractString(line, "versionName");
            return vn.isEmpty() ? extractString(line, "state") : "宿主 " + vn;
        }
        if ("attach".equals(type)) return "已附着 " + extractString(line, "pkg");
        String st = extractString(line, "state");
        return st.isEmpty() ? line : st;
    }

    private void copyDigest() {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("Flat Purge 诊断摘要（by 征南）\n");
            sb.append("目标: ").append(FileIO.targetPkg(context)).append("\n");
            String[] lines = diagRaw == null ? new String[0] : diagRaw.split("\n");
            int shown = 0;
            for (int i = lines.length - 1; i >= 0 && shown < 20; i--) {
                String l = lines[i].trim();
                if (!l.startsWith("{")) continue;
                String type = extractString(l, "type");
                sb.append(type).append("  ").append(eventSummary(l, type)).append('\n');
                shown++;
            }
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("eta-flat-purge", sb.toString()));
                Toast.makeText(context, "摘要已复制", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable t) {
            Toast.makeText(context, "复制失败", Toast.LENGTH_SHORT).show();
        }
    }

    // ============ Tab 4：设置与关于 ============

    private void buildSettingsTab() {
        contentArea.addView(createInfoBanner(
                "v2.3.0 纯净开源版仅负责提示词合并、三层按需路由、技能管理与思考/模型参数控制，不干预安全门禁与内容过滤。"), createCardLp());

        LinearLayout breakCard = createSettingsCard("提示词装配与效率开关");
        swInject = createSwitch("注入提示词与合并 system", "原样保留宿主 system，拼接外置核心与按需场景");
        breakCard.addView(swInject);
        breakCard.addView(style.createDivider(context));
        swKillReasoning = createSwitch("关闭思考（推理 OFF）", "强制 reasoningEffort=OFF + 剥离请求体 thinking/reasoning 九键");
        breakCard.addView(swKillReasoning);
        breakCard.addView(style.createDivider(context));
        swModelOverride = createSwitch("启用模型覆盖", "按 models.txt 规则替换请求模型名");
        breakCard.addView(swModelOverride);
        contentArea.addView(breakCard, createCardLp());

        LinearLayout advCard = createSettingsCard("面板与通用行为");
        swLongPress = createSwitch("宿主内长按左上角唤出", "在 Eta Flat 内长按左上角 ≥650ms 打开本面板");
        advCard.addView(swLongPress);
        advCard.addView(style.createDivider(context));
        swAutoCheckUpdate = createSwitch("自动检查版本更新", "打开面板时每 6 小时静默检查新版本");
        advCard.addView(swAutoCheckUpdate);
        advCard.addView(style.createDivider(context));
        swSafety = createSwitch("安全模式（总降级）", "仅保留核心提示词装配，暂停场景路由、思考控制与模型覆盖");
        advCard.addView(swSafety);
        contentArea.addView(advCard, createCardLp());

        saveHint = new TextView(context);
        saveHint.setText("修改开关后请点击保存，强停重启宿主后立即全部生效");
        style.setTextSp(saveHint, ColorOSStyle.TEXT_CAPTION);
        saveHint.setTextColor(ColorOSStyle.NEUTRAL_600);
        saveHint.setGravity(Gravity.CENTER);
        contentArea.addView(saveHint);

        Button btnSave = new Button(context);
        btnSave.setText("保存设置");
        style.setTextSp(btnSave, ColorOSStyle.TEXT_BODY);
        btnSave.setTextColor(Color.WHITE);
        btnSave.setBackground(style.createRippleButton(ColorOSStyle.PRIMARY,
                ColorOSStyle.PRIMARY_PRESSED, ColorOSStyle.RADIUS_ITEM));
        btnSave.setPadding(style.dp(12), style.dp(12), style.dp(12), style.dp(12));
        btnSave.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { saveConfig(); }
        });
        contentArea.addView(btnSave, createCardLp());

        // Prompt 与覆盖规则管理
        LinearLayout promptCard = createSettingsCard("提示词与规则文件（改完下轮即生效）");
        promptCard.addView(createFileActionRow("追加提示词 (append.md)", "append.md"));
        promptCard.addView(style.createDivider(context));
        promptCard.addView(createFileActionRow("提示词骨架 (prompt-core.md)", "prompt-core.md"));
        promptCard.addView(style.createDivider(context));
        promptCard.addView(createFileActionRow("示范对话 (messages.txt)", "messages.txt"));
        promptCard.addView(style.createDivider(context));
        promptCard.addView(createFileActionRow("模型覆盖 (models.txt)", "models.txt"));
        contentArea.addView(promptCard, createCardLp());

        // 更新源与外观
        LinearLayout lookCard = createSettingsCard("版本更新与桌面图标");
        TextView updSrcTv = new TextView(context);
        String customUrl = UpdateChecker.getCustomManifestUrl(context);
        updSrcTv.setText("当前更新源：" + (customUrl.isEmpty() ? "默认官方 GitHub 源（含 Releases 兜底）" : customUrl));
        style.setTextSp(updSrcTv, ColorOSStyle.TEXT_CAPTION);
        updSrcTv.setTextColor(ColorOSStyle.NEUTRAL_600);
        updSrcTv.setPadding(0, 0, 0, style.dp(8));
        lookCard.addView(updSrcTv);

        Button btnCheckNow = createSecondaryButton("立即检查更新");
        btnCheckNow.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { triggerCheckUpdate(); }
        });
        lookCard.addView(btnCheckNow);

        Button btnSetUpdateUrl = createSecondaryButton("自定义更新源 (留空恢复默认官方源)");
        btnSetUpdateUrl.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { editTextFileDialog(UpdateChecker.URL_FILE, "更新源 URL（留空使用官方默认源）", false); }
        });
        LayoutParams uLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        uLp.setMargins(0, style.dp(8), 0, 0);
        lookCard.addView(btnSetUpdateUrl, uLp);

        Button btnIcon = createSecondaryButton(launcherIconVisible() ? "隐藏桌面图标" : "恢复桌面图标");
        btnIcon.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { confirmToggleLauncherIcon(); }
        });
        LayoutParams iconLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        iconLp.setMargins(0, style.dp(8), 0, 0);
        lookCard.addView(btnIcon, iconLp);
        contentArea.addView(lookCard, createCardLp());

        appendAboutCards();
        loadCurrentConfig();
    }

    private View createFileActionRow(String title, final String fileName) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, style.dp(8), 0, style.dp(8));

        TextView tv = new TextView(context);
        tv.setText(title);
        style.setTextSp(tv, ColorOSStyle.TEXT_SECONDARY);
        tv.setTextColor(ColorOSStyle.NEUTRAL_900);
        row.addView(tv, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView btnEdit = new TextView(context);
        btnEdit.setText("编辑");
        style.setTextSp(btnEdit, ColorOSStyle.TEXT_SECONDARY);
        btnEdit.setTextColor(ColorOSStyle.PRIMARY);
        btnEdit.setPadding(style.dp(10), style.dp(6), style.dp(10), style.dp(6));
        btnEdit.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { editTextFileDialog(fileName, fileName, true); }
        });
        row.addView(btnEdit);

        TextView btnImp = new TextView(context);
        btnImp.setText("导入");
        style.setTextSp(btnImp, ColorOSStyle.TEXT_SECONDARY);
        btnImp.setTextColor(ColorOSStyle.PRIMARY);
        btnImp.setPadding(style.dp(8), style.dp(6), style.dp(4), style.dp(6));
        btnImp.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { pickAndImport(fileName); }
        });
        row.addView(btnImp);
        return row;
    }

    private void loadCurrentConfig() {
        FileIO.readFileAsync(context, "config.json", new FileIO.ReadCallback() {
            @Override public void onResult(String content, boolean success) {
                String json = (success && content != null) ? content : "{}";
                swInject.setChecked(boolOf(json, "inject", true));
                swKillReasoning.setChecked(boolOf(json, "killReasoning", false));
                swModelOverride.setChecked(boolOf(json, "modelOverride", false));
                swLongPress.setChecked(boolOf(json, "entryLongPress", true));
                swAutoCheckUpdate.setChecked(boolOf(json, "autoCheckUpdate", true));
                swSafety.setChecked(boolOf(json, "safety", false));
                currentSceneMode = stringOf(json, "sceneMode", "auto");
            }
        });
    }

    private void saveConfig() {
        FileIO.backup(context, "config.json");
        new Thread(new Runnable() {
            @Override public void run() {
                String raw = FileIO.readFileSync(context, "config.json");
                String sceneMode = stringOf(raw, "sceneMode", currentSceneMode);
                if (sceneMode == null || sceneMode.isEmpty()) sceneMode = "auto";
                String json;
                try {
                    org.json.JSONObject obj = new org.json.JSONObject();
                    obj.put("inject", swInject.isChecked());
                    obj.put("killReasoning", swKillReasoning.isChecked());
                    obj.put("modelOverride", swModelOverride.isChecked());
                    obj.put("entryLongPress", swLongPress.isChecked());
                    obj.put("autoCheckUpdate", swAutoCheckUpdate.isChecked());
                    obj.put("safety", swSafety.isChecked());
                    obj.put("sceneMode", sceneMode);
                    json = obj.toString();
                } catch (Throwable t) {
                    json = String.format(Locale.US,
                            "{\"inject\":%b,\"killReasoning\":%b,\"modelOverride\":%b,"
                            + "\"entryLongPress\":%b,\"autoCheckUpdate\":%b,\"safety\":%b,\"sceneMode\":\"%s\"}",
                            swInject.isChecked(), swKillReasoning.isChecked(), swModelOverride.isChecked(),
                            swLongPress.isChecked(), swAutoCheckUpdate.isChecked(), swSafety.isChecked(), sceneMode);
                }
                final boolean ok = FileIO.writeFileSync(context, "config.json", json);
                final String show = ok ? "已保存 config.json (" + json.length() + " B)"
                        : "写入 config.json 失败" + (FileIO.lastWriteError != null ? "\n" + FileIO.lastWriteError : "");
                post(new Runnable() {
                    @Override public void run() {
                        saveHint.setText(show);
                        Toast.makeText(context, show, Toast.LENGTH_LONG).show();
                    }
                });
            }
        }).start();
    }

    private void editTextFileDialog(final String fileName, final String title, final boolean backupFirst) {
        FileIO.readFileAsync(context, fileName, new FileIO.ReadCallback() {
            @Override public void onResult(String content, boolean success) {
                final EditText et = new EditText(context);
                et.setText(content == null ? "" : content);
                et.setGravity(Gravity.TOP | Gravity.START);
                et.setTypeface(Typeface.MONOSPACE);
                style.setTextSp(et, ColorOSStyle.TEXT_CAPTION);
                et.setMinLines(6);
                et.setMaxLines(14);
                et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                int p = style.dp(14);
                et.setPadding(p, p, p, p);

                new AlertDialog.Builder(context)
                        .setTitle("编辑 " + title)
                        .setView(et)
                        .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                final String text = et.getText().toString();
                                new Thread(new Runnable() {
                                    @Override public void run() {
                                        if (backupFirst) FileIO.backup(context, fileName);
                                        final boolean ok = FileIO.writeFileSync(context, fileName, text);
                                        post(new Runnable() {
                                            @Override public void run() {
                                                Toast.makeText(context, ok ? "已保存 " + fileName : "写入失败：" + FileIO.lastWriteError, Toast.LENGTH_LONG).show();
                                            }
                                        });
                                    }
                                }).start();
                            }
                        })
                        .setNegativeButton("取消", null)
                        .show();
            }
        });
    }

    // ============ 关于卡片 & 自动/手动更新检查 ============

    private void appendAboutCards() {
        LinearLayout card = createSettingsCard("关于 Flat Purge");
        TextView content = new TextView(context);
        content.setText(
                "版本：v" + UpdateChecker.currentVersionName(context)
                + " (code " + UpdateChecker.currentVersionCode(context) + ")\n"
                + "作者：征南\n"
                + "模块包名：" + FileIO.MODULE_PKG + "\n"
                + "适配宿主：Eta Flat v4.5.0 (" + FileIO.TARGET_PKG + ")\n\n"
                + "当前数据目录：\n" + FileIO.dataDir(context) + "/\n\n"
                + "v2.3.0 纯净开源归档版特性：\n"
                + "• 单条合并装配：原样保留宿主 system，拼接外置核心与控制符清洗\n"
                + "• 三层按需场景路由：当前提问 / 短追问上下文延续 / 可选兜底 + 0 命中观测\n"
                + "• 自由导入导出与排查：支持单 .md/.zip 导入导出、冲突检测与试测路由\n"
                + "• 实用工具：技能包可视化启停、关闭思考（九键剥离）、模型覆盖、诊断自检\n\n"
                + "入口：桌面图标或直接在 Eta Flat 左上角长按 ≥650ms 唤出面板。"
        );
        style.setTextSp(content, ColorOSStyle.TEXT_SECONDARY);
        content.setTextColor(ColorOSStyle.NEUTRAL_900);
        content.setLineSpacing(style.dp(3), 1f);
        card.addView(content);

        Button btnCheck = createSecondaryButton("数据目录自检");
        btnCheck.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { checkDataDir(); }
        });
        LayoutParams chkLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        chkLp.setMargins(0, style.dp(10), 0, 0);
        card.addView(btnCheck, chkLp);
        contentArea.addView(card, createCardLp());

        LinearLayout warnCard = createSettingsCard("免责声明与使用须知");
        TextView warnBody = new TextView(context);
        warnBody.setText(loadDisclaimer());
        style.setTextSp(warnBody, ColorOSStyle.TEXT_CAPTION);
        warnBody.setTextColor(ColorOSStyle.NEUTRAL_600);
        warnBody.setLineSpacing(style.dp(2), 1f);
        warnCard.addView(warnBody);
        contentArea.addView(warnCard, createCardLp());
    }

    private LinearLayout createUpdateBannerCard() {
        updateBannerCard = new LinearLayout(context);
        updateBannerCard.setOrientation(VERTICAL);
        updateBannerCard.setBackground(style.createRoundRect(ColorOSStyle.SUCCESS_BG, ColorOSStyle.RADIUS_CARD));
        int pad = style.dp(ColorOSStyle.PADDING_CARD);
        updateBannerCard.setPadding(pad, pad, pad, pad);

        updateBannerTitle = new TextView(context);
        style.setTextSp(updateBannerTitle, ColorOSStyle.TEXT_SECTION);
        updateBannerTitle.setTextColor(0xFF065F46);
        updateBannerTitle.setTypeface(Typeface.DEFAULT_BOLD);
        updateBannerCard.addView(updateBannerTitle);

        updateBannerSub = new TextView(context);
        style.setTextSp(updateBannerSub, ColorOSStyle.TEXT_CAPTION);
        updateBannerSub.setTextColor(0xFF047857);
        updateBannerSub.setLineSpacing(style.dp(2), 1f);
        updateBannerSub.setPadding(0, style.dp(4), 0, style.dp(10));
        updateBannerCard.addView(updateBannerSub);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        Button btnView = createPrimaryButton("查看并下载");
        btnView.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (latestReleaseInfo != null) showUpdateDialog(latestReleaseInfo);
            }
        });
        LayoutParams lp1 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.4f);
        lp1.setMargins(0, 0, style.dp(8), 0);
        row.addView(btnView, lp1);

        Button btnIgnore = createSecondaryButton("忽略此版");
        btnIgnore.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (latestReleaseInfo != null) {
                    UpdateChecker.ignoreVersionAsync(context, latestReleaseInfo.versionName);
                    latestReleaseInfo = null;
                }
                if (updateBannerCard != null) updateBannerCard.setVisibility(View.GONE);
            }
        });
        row.addView(btnIgnore, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        updateBannerCard.addView(row);

        refreshUpdateBanner();
        return updateBannerCard;
    }

    private void refreshUpdateBanner() {
        if (updateBannerCard == null) return;
        if (latestReleaseInfo == null) {
            updateBannerCard.setVisibility(View.GONE);
            return;
        }
        updateBannerCard.setVisibility(View.VISIBLE);
        updateBannerTitle.setText("发现新版本 v" + latestReleaseInfo.versionName
                + (latestReleaseInfo.publishedAt.isEmpty() ? "" : " · " + latestReleaseInfo.publishedAt));
        String log = latestReleaseInfo.changelog == null ? "" : latestReleaseInfo.changelog.trim();
        if (log.length() > 90) log = log.substring(0, 90) + "…";
        updateBannerSub.setText(log.isEmpty() ? "点击查看更新详情并获取安装包。" : log);
    }

    private void startSilentUpdateCheck() {
        new Thread(new Runnable() {
            @Override public void run() {
                String cfg = FileIO.readFileSync(context, "config.json");
                boolean enabled = cfg == null || boolOf(cfg, "autoCheckUpdate", true);
                if (!enabled) return;
                UpdateChecker.checkAutoSilent(context, new UpdateChecker.Callback() {
                    @Override public void onResult(final UpdateChecker.CheckResult res) {
                        if (!res.ok || !res.hasUpdate || res.latest == null) return;
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final boolean ignored = UpdateChecker.isVersionIgnored(context, res.latest.versionName);
                                post(new Runnable() {
                                    @Override public void run() {
                                        if (!ignored) {
                                            latestReleaseInfo = res.latest;
                                            refreshUpdateBanner();
                                        }
                                    }
                                });
                            }
                        }).start();
                    }
                });
            }
        }).start();
    }

    // ============ 更新检查弹窗 ============

    private void triggerCheckUpdate() {
        Toast.makeText(context, "正在检查更新…", Toast.LENGTH_SHORT).show();
        UpdateChecker.checkAsync(context, new UpdateChecker.Callback() {
            @Override public void onResult(final UpdateChecker.CheckResult res) {
                if (!res.ok) {
                    Toast.makeText(context, res.error, Toast.LENGTH_LONG).show();
                    return;
                }
                final UpdateChecker.ReleaseInfo info = res.latest;
                if (!res.hasUpdate) {
                    new AlertDialog.Builder(context)
                            .setTitle("已是最新版本")
                            .setMessage("当前版本：v" + res.currentName + " (" + res.currentCode + ")\n"
                                    + "远端最新：v" + info.versionName
                                    + (info.versionCode > 0 ? " (" + info.versionCode + ")" : ""))
                            .setPositiveButton("确定", null)
                            .show();
                    return;
                }
                latestReleaseInfo = info;
                refreshUpdateBanner();
                showUpdateDialog(info);
            }
        });
    }

    private void showUpdateDialog(final UpdateChecker.ReleaseInfo info) {
        StringBuilder msg = new StringBuilder();
        msg.append("发现新版本：v").append(info.versionName);
        if (info.versionCode > 0) msg.append(" (code ").append(info.versionCode).append(")");
        msg.append("\n");
        if (!info.publishedAt.isEmpty()) msg.append("发布日期：").append(info.publishedAt).append("\n");
        if (!info.passcode.isEmpty()) msg.append("提取码：").append(info.passcode).append("\n");
        if (!info.changelog.isEmpty()) msg.append("\n更新内容：\n").append(info.changelog);

        AlertDialog.Builder b = new AlertDialog.Builder(context)
                .setTitle("发现新版本 · Flat Purge")
                .setMessage(msg.toString())
                .setNegativeButton("稍后", null);
        if (!info.downloadUrl.isEmpty()) {
            b.setPositiveButton(info.passcode.isEmpty() ? "前往下载" : "复制提取码并打开链接",
                    new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            if (!info.passcode.isEmpty()) copyText(info.passcode, "提取码已复制");
                            try {
                                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl));
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                context.startActivity(intent);
                            } catch (Throwable t) {
                                copyText(info.downloadUrl, "无法直接拉起浏览器，已复制下载链接");
                            }
                        }
                    });
            b.setNeutralButton("复制链接", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    copyText(info.downloadUrl + (info.passcode.isEmpty() ? "" : " 提取码: " + info.passcode),
                            "已复制链接信息");
                }
            });
        }
        b.show();
    }

    private void copyText(String s, String toastMsg) {
        try {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("eta-flat-purge", s));
            Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {}
    }

    // ============ 桌面图标 / 体检 / 自检 / 文件预览 ============

    private boolean launcherIconVisible() {
        try {
            FileIO.SuResult r = FileIO.suSync(
                    "cmd package resolve-activity --brief -a android.intent.action.MAIN "
                    + "-c android.intent.category.LAUNCHER " + FileIO.MODULE_PKG + " 2>/dev/null");
            if (r == null || r.out == null || r.out.trim().isEmpty()) return true;
            return r.out.contains("LauncherAlias");
        } catch (Throwable t) {
            return true;
        }
    }

    private void confirmToggleLauncherIcon() {
        final boolean visible = launcherIconVisible();
        AlertDialog.Builder b = new AlertDialog.Builder(context);
        if (visible) {
            b.setTitle("隐藏桌面图标");
            b.setMessage("隐藏后仅可从 LSPosed 模块入口或 Eta Flat 内长按左上角打开面板。\n\n"
                    + "恢复命令：\n  pm enable " + ALIAS + "\n\n确定隐藏吗？");
            b.setPositiveButton("确定隐藏", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { applyLauncherIcon(false); }
            });
            b.setNegativeButton("取消", null);
        } else {
            b.setTitle("恢复桌面图标");
            b.setMessage("将重新在桌面显示「Flat Purge」图标。");
            b.setPositiveButton("确定", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { applyLauncherIcon(true); }
            });
            b.setNegativeButton("取消", null);
        }
        b.show();
    }

    private void applyLauncherIcon(final boolean show) {
        new Thread(new Runnable() {
            @Override public void run() {
                FileIO.SuResult r = FileIO.suSync("pm " + (show ? "enable " : "disable ") + ALIAS);
                final boolean ok = r != null && r.code == 0;
                post(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(context,
                                ok ? (show ? "已恢复桌面图标" : "已隐藏桌面图标") : "操作失败，请授予 Root",
                                Toast.LENGTH_LONG).show();
                        switchTab(4);
                    }
                });
            }
        }).start();
    }

    private void pickAndImport(final String targetName) {
        FilePicker.open(context, "*/*", new FilePicker.Callback() {
            @Override public void onPicked(Uri uri, final String name) {
                new Thread(new Runnable() {
                    @Override public void run() {
                        final String content = FilePicker.readText(context, uri);
                        if (content == null || content.isEmpty()) {
                            post(new Runnable() {
                                @Override public void run() { Toast.makeText(context, "读取失败或文件为空", Toast.LENGTH_LONG).show(); }
                            });
                            return;
                        }
                        FileIO.backup(context, targetName);
                        final boolean ok = FileIO.writeFileSync(context, targetName, content);
                        post(new Runnable() {
                            @Override public void run() {
                                Toast.makeText(context, ok ? "已导入并覆盖 " + targetName : "写入失败：" + FileIO.lastWriteError,
                                        Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }).start();
            }
            @Override public void onCancel() {}
        });
    }

    private void viewFile(final String fileName) {
        FileIO.readFileAsync(context, fileName, new FileIO.ReadCallback() {
            @Override public void onResult(String content, boolean success) {
                if (!success || content == null) {
                    Toast.makeText(context, fileName + " 不存在或读取失败", Toast.LENGTH_SHORT).show();
                    return;
                }
                TextView tv = new TextView(context);
                tv.setText(content.length() > 10000 ? content.substring(0, 10000) + "\n\n[已截断]" : content);
                style.setTextSp(tv, ColorOSStyle.TEXT_CAPTION);
                tv.setTextColor(ColorOSStyle.NEUTRAL_900);
                tv.setTypeface(Typeface.MONOSPACE);
                tv.setTextIsSelectable(true);
                ScrollView sv = new ScrollView(context);
                sv.addView(tv);
                int p = style.dp(16);
                sv.setPadding(p, p, p, p);
                new AlertDialog.Builder(context).setTitle(fileName).setView(sv).setPositiveButton("关闭", null).show();
            }
        });
    }

    private void runSelfCheckProbe() {
        Toast.makeText(context, "正在执行可断言自检探针…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override public void run() {
                String res;
                try { res = PurgeSelfCheck.run(context); } catch (Throwable t) { res = "自检异常：" + t; }
                final String out = res;
                post(new Runnable() {
                    @Override public void run() {
                        new AlertDialog.Builder(context)
                                .setTitle("可断言自检探针结果")
                                .setMessage(out)
                                .setPositiveButton("确定", null)
                                .setNeutralButton("复制结果", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) { copyText(out, "已复制自检结果"); }
                                })
                                .show();
                    }
                });
            }
        }).start();
    }

    private void runHealthCheck() {
        new Thread(new Runnable() {
            @Override public void run() {
                String report;
                try { report = HealthCheck.run(context); } catch (Throwable t) { report = "体检异常：" + t; }
                final String out = report;
                post(new Runnable() {
                    @Override public void run() {
                        new AlertDialog.Builder(context)
                                .setTitle("一键体检")
                                .setMessage(out)
                                .setPositiveButton("一键让 Eta 诊断", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) { launchEtaDoctor(out); }
                                })
                                .setNeutralButton("补齐文件", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) { runBootstrap(); }
                                })
                                .setNegativeButton("复制结果", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) { copyText(out, "已复制体检报告"); }
                                })
                                .show();
                    }
                });
            }
        }).start();
    }

    private void showLogTail() {
        new Thread(new Runnable() {
            @Override public void run() {
                final String tail = FileIO.tailFile(context, "events.jsonl", 200);
                final String body = (tail == null || tail.trim().isEmpty())
                        ? "暂无事件记录" : "最近 200 条事件：\n\n" + tail;
                post(new Runnable() {
                    @Override public void run() {
                        ScrollView sv = new ScrollView(context);
                        TextView tv = new TextView(context);
                        tv.setText(body);
                        style.setTextSp(tv, ColorOSStyle.TEXT_CAPTION);
                        tv.setTextColor(ColorOSStyle.NEUTRAL_900);
                        tv.setTypeface(Typeface.MONOSPACE);
                        int p = style.dp(14);
                        tv.setPadding(p, p, p, p);
                        tv.setTextIsSelectable(true);
                        sv.addView(tv);
                        new AlertDialog.Builder(context)
                                .setTitle("事件日志")
                                .setView(sv)
                                .setPositiveButton("复制全部", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) { copyText(body, "已复制"); }
                                })
                                .setNegativeButton("关闭", null)
                                .show();
                    }
                });
            }
        }).start();
    }

    private void checkDataDir() {
        new Thread(new Runnable() {
            @Override public void run() {
                final StringBuilder sb = new StringBuilder();
                String[] must = {"config.json", "prompt-core.md", "append.md", "messages.txt", "disclaimer.txt"};
                for (String f : must) {
                    String c = FileIO.readFileSync(context, f);
                    boolean zeroOk = "messages.txt".equals(f) && FileIO.fileExistsSync(context, f);
                    if (c != null && c.length() > 0) {
                        sb.append("✓ ").append(f).append(" (").append(c.length()).append(" B)\n");
                    } else if (zeroOk) {
                        sb.append("✓ ").append(f).append(" (默认空示范，已就绪)\n");
                    } else {
                        sb.append("✗ ").append(f).append(" (缺失)\n");
                    }
                }
                int scenes = FileIO.countFiles(context, "scenes");
                sb.append(scenes >= 1 ? "✓ " : "△ ").append("scenes/ (").append(scenes).append(" 个)\n");
                post(new Runnable() {
                    @Override public void run() {
                        new AlertDialog.Builder(context)
                                .setTitle("数据目录自检")
                                .setMessage(sb.toString())
                                .setPositiveButton("确定", null)
                                .setNeutralButton("补齐缺失文件", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) { runBootstrap(); }
                                })
                                .show();
                    }
                });
            }
        }).start();
    }

    private void runBootstrap() {
        Toast.makeText(context, "正在检查并补齐文件…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override public void run() {
                final AssetRepair.RepairResult res = AssetRepair.repair(context);
                post(new Runnable() {
                    @Override public void run() {
                        if (res.failed == 0) {
                            String msg = "补齐完成：写入 " + res.wrote + " 个，已有 " + res.skipped + " 个"
                                    + (res.skillSynced ? "，诊断技能已就绪" : "");
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show();
                        } else {
                            String body = "尝试写入结果：成功 " + res.wrote + " 个，已有 " + res.skipped
                                    + " 个，失败 " + res.failed + " 个。\n\n"
                                    + (res.errorHint.length() > 0 ? "原因：" + res.errorHint : "请检查存储/权限后重试。")
                                    + "\n\n建议直接点击「一键让 Eta 诊断」获取针对你当前环境的修复步骤。";
                            new AlertDialog.Builder(context)
                                    .setTitle("补齐文件未全部完成")
                                    .setMessage(body)
                                    .setPositiveButton("一键让 Eta 诊断", new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface d, int w) { launchEtaDoctor(null); }
                                    })
                                    .setNegativeButton("关闭", null)
                                    .show();
                        }
                        if (currentTab == 0) loadStatusData();
                        else if (currentTab == 1) loadScenes();
                        else if (currentTab == 3) loadDiagData();
                    }
                });
            }
        }).start();
    }

    private LinearLayout createDoctorBannerCard() {
        doctorBannerCard = new LinearLayout(context);
        doctorBannerCard.setOrientation(VERTICAL);
        int pad = style.dp(ColorOSStyle.PADDING_CARD);
        doctorBannerCard.setPadding(pad, pad, pad, pad);

        doctorBannerTitle = new TextView(context);
        style.setTextSp(doctorBannerTitle, ColorOSStyle.TEXT_SECTION);
        doctorBannerTitle.setTypeface(Typeface.DEFAULT_BOLD);
        doctorBannerCard.addView(doctorBannerTitle);

        doctorBannerSub = new TextView(context);
        style.setTextSp(doctorBannerSub, ColorOSStyle.TEXT_CAPTION);
        doctorBannerSub.setLineSpacing(style.dp(2), 1f);
        doctorBannerSub.setPadding(0, style.dp(4), 0, style.dp(10));
        doctorBannerCard.addView(doctorBannerSub);

        doctorBannerBtn = createPrimaryButton("一键让 Eta 诊断");
        doctorBannerBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { launchEtaDoctor(null); }
        });
        doctorBannerCard.addView(doctorBannerBtn);

        updateDoctorBanner(false, null);
        return doctorBannerCard;
    }

    private void updateDoctorBanner(boolean abnormal, String reason) {
        if (doctorBannerCard == null) return;
        if (abnormal) {
            doctorBannerCard.setBackground(style.createRoundRect(ColorOSStyle.WARNING_BG, ColorOSStyle.RADIUS_CARD));
            doctorBannerTitle.setText("⚠ " + (reason != null && reason.length() > 0 ? reason : "检测到异常状态"));
            doctorBannerTitle.setTextColor(0xFF92400E);
            doctorBannerSub.setText("不会排错没关系，点下方按钮直接带着体检报告跳转 Eta Flat，内置医生会一步步教你怎么解决（已自动脱敏）。");
            doctorBannerSub.setTextColor(0xFF78350F);
        } else {
            doctorBannerCard.setBackground(style.createRoundRect(0xFFEAF1FF, ColorOSStyle.RADIUS_CARD));
            doctorBannerTitle.setText("遇到问题 / 怀疑未生效？");
            doctorBannerTitle.setTextColor(ColorOSStyle.PRIMARY_PRESSED);
            doctorBannerSub.setText("一键把当前体检结果与运行态快照传给 Eta Flat，由专属 flat-purge-doctor 技能自动排查。");
            doctorBannerSub.setTextColor(ColorOSStyle.NEUTRAL_900);
        }
    }

    private void launchEtaDoctor(final String precomputedReport) {
        Toast.makeText(context, "正在打包诊断报告并唤起 Eta Flat…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override public void run() {
                String report;
                try {
                    report = (precomputedReport != null && precomputedReport.trim().length() > 0)
                            ? precomputedReport : HealthCheck.run(context);
                } catch (Throwable t) {
                    report = "体检执行异常：" + t;
                }
                String statusJson = null;
                try { statusJson = FileIO.readFileSync(context, "status.json"); } catch (Throwable ignored) {}
                final StringBuilder promptSb = new StringBuilder();
                promptSb.append("$flat-purge-doctor 请帮我排查以下 Flat Purge 体检与运行状态，直接告诉我哪里不对以及最傻瓜的解决步骤：\n\n");
                promptSb.append(report);
                if (statusJson != null && statusJson.trim().length() > 0) {
                    String clipped = statusJson.length() > 1200 ? statusJson.substring(0, 1200) + "..." : statusJson;
                    promptSb.append("\n\n【status.json 快照】\n").append(clipped);
                }
                final String prompt = promptSb.toString();
                post(new Runnable() {
                    @Override public void run() {
                        copyText(prompt, FileIO.isInEtaProcess(context)
                                ? "诊断报告已复制，请关闭浮层粘贴发给 Eta"
                                : "已复制诊断报告，正在跳转 Eta Flat…");
                        if (FileIO.isInEtaProcess(context)) {
                            return;
                        }
                        try {
                            Intent intent = new Intent(Intent.ACTION_SEND);
                            intent.setType("text/plain");
                            intent.putExtra(Intent.EXTRA_TEXT, prompt);
                            intent.setPackage(FileIO.targetPkg(context));
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            context.startActivity(intent);
                        } catch (Throwable t) {
                            Toast.makeText(context,
                                    "无法直达 Eta Flat，但完整诊断包已复制！请手动打开 Eta Flat 粘贴发送",
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }).start();
    }

    private void confirmAndRestart() {
        final String pkg = FileIO.targetPkg(context);
        Toast.makeText(context, "正在清空状态并重启 " + pkg + "…", Toast.LENGTH_SHORT).show();
        FileIO.clearStatusAsync(context, new Runnable() {
            @Override public void run() {
                new Thread(new Runnable() {
                    @Override public void run() {
                        FileIO.suSync("am force-stop " + pkg);
                        FileIO.suSync("monkey -p " + pkg + " -c android.intent.category.LAUNCHER 1");
                        post(new Runnable() {
                            @Override public void run() {
                                Toast.makeText(context, "已重启 " + pkg, Toast.LENGTH_SHORT).show();
                                switchTab(0);
                            }
                        });
                    }
                }).start();
            }
        });
    }

    private void checkRoot() {
        new Thread(new Runnable() {
            @Override public void run() {
                FileIO.SuResult r = FileIO.suSync("id -u");
                final boolean isRoot = r != null && r.code == 0 && "0".equals(r.out.trim());
                post(new Runnable() {
                    @Override public void run() {
                        if (isRoot) {
                            rootStatusBar.setText("✓ Root 已就绪");
                            rootStatusBar.setBackground(style.createRoundRect(ColorOSStyle.SUCCESS_BG, 12));
                        } else if (FileIO.isInEtaProcess(context)) {
                            rootStatusBar.setText("✓ 宿主内直写模式");
                            rootStatusBar.setBackground(style.createRoundRect(ColorOSStyle.SUCCESS_BG, 12));
                        } else {
                            rootStatusBar.setText("⚠ 未获 Root");
                            rootStatusBar.setBackground(style.createRoundRect(ColorOSStyle.ERROR_BG, 12));
                        }
                    }
                });
            }
        }).start();
    }

    private String loadDisclaimer() {
        try {
            String s = FileIO.readFileSync(context, DISCLAIMER_FILE);
            if (s != null && s.trim().length() > 24) return s;
        } catch (Throwable ignored) {}
        return "Flat Purge（作者：征南）按现状提供。本模块仅用于本地调试与提示词增强，"
                + "请自行核对 LSPosed 作用域并在遵守相关条款前提下使用。";
    }

    private void maybeShowDisclaimer() {
        try {
            final SharedPreferences sp = context.getSharedPreferences(V230_PREF_NAME, Context.MODE_PRIVATE);
            if (sp.getBoolean(V230_PREF_KEY, false)) return;
            String acked = FileIO.readFileSync(context, V230_ACK_FILE);
            if ("1".equals(acked != null ? acked.trim() : "")) {
                try { sp.edit().putBoolean(V230_PREF_KEY, true).apply(); } catch (Throwable ignored) {}
                return;
            }
            new AlertDialog.Builder(context)
                    .setTitle("重要安全变更与合规须知 · Flat Purge v2.3.0")
                    .setMessage(V230_STRONG_NOTICE)
                    .setCancelable(false)
                    .setPositiveButton("我已了解并承诺合规使用", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            try { sp.edit().putBoolean(V230_PREF_KEY, true).apply(); } catch (Throwable ignored) {}
                            new Thread(new Runnable() {
                                @Override public void run() {
                                    try { FileIO.writeFileSync(context, V230_ACK_FILE, "1"); } catch (Throwable ignored) {}
                                }
                            }).start();
                            d.dismiss();
                        }
                    })
                    .setNegativeButton("退出", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            d.dismiss();
                            if (!FileIO.isInEtaProcess(context)) {
                                try { System.exit(0); } catch (Throwable ignored) {}
                            }
                        }
                    })
                    .show();
        } catch (Throwable ignored) {}
    }

    // ============ UI 控件辅助 ============

    private LayoutParams createCardLp() {
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, style.dp(ColorOSStyle.MARGIN_CARD));
        return lp;
    }

    private Button createPrimaryButton(String text) {
        Button btn = new Button(context);
        btn.setText(text);
        style.setTextSp(btn, ColorOSStyle.TEXT_BODY);
        btn.setTextColor(Color.WHITE);
        btn.setBackground(style.createRippleButton(ColorOSStyle.PRIMARY, ColorOSStyle.PRIMARY_PRESSED, ColorOSStyle.RADIUS_ITEM));
        int pad = style.dp(11);
        btn.setPadding(pad, pad, pad, pad);
        return btn;
    }

    private Button createSecondaryButton(String text) {
        Button btn = new Button(context);
        btn.setText(text);
        style.setTextSp(btn, ColorOSStyle.TEXT_SECONDARY);
        btn.setTextColor(ColorOSStyle.PRIMARY);
        btn.setBackground(style.createRippleButton(ColorOSStyle.BG_CARD, ColorOSStyle.NEUTRAL_50, ColorOSStyle.RADIUS_ITEM));
        int pad = style.dp(11);
        btn.setPadding(pad, pad, pad, pad);
        return btn;
    }

    private LinearLayout createSettingsCard(String title) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(VERTICAL);
        card.setBackground(style.createRoundRect(ColorOSStyle.BG_CARD, ColorOSStyle.RADIUS_CARD));
        int pad = style.dp(ColorOSStyle.PADDING_CARD);
        card.setPadding(pad, pad, pad, pad);

        TextView titleView = new TextView(context);
        titleView.setText(title);
        style.setTextSp(titleView, ColorOSStyle.TEXT_SECTION);
        titleView.setTextColor(ColorOSStyle.NEUTRAL_900);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setPadding(0, 0, 0, style.dp(8));
        card.addView(titleView);
        return card;
    }

    private CapsuleSwitch createSwitch(String title, String subtitle) {
        CapsuleSwitch sw = new CapsuleSwitch(context, style, false);
        sw.setTitle(title);
        sw.setSubtitle(subtitle);
        return sw;
    }

    private LinearLayout createInfoBanner(String text) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(HORIZONTAL);
        box.setBackground(style.createRoundRect(0xFFEAF1FF, 14));
        int pad = style.dp(14);
        box.setPadding(pad, pad, pad, pad);

        View bar = new View(context);
        bar.setBackground(style.createRoundRect(ColorOSStyle.PRIMARY, 2));
        LayoutParams blp = new LayoutParams(style.dp(3), LayoutParams.MATCH_PARENT);
        blp.setMargins(0, 0, style.dp(10), 0);
        box.addView(bar, blp);

        TextView tv = new TextView(context);
        tv.setText(text);
        style.setTextSp(tv, ColorOSStyle.TEXT_CAPTION);
        tv.setTextColor(ColorOSStyle.NEUTRAL_900);
        tv.setLineSpacing(style.dp(2), 1f);
        box.addView(tv, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        return box;
    }

    private static boolean boolOf(String json, String key, boolean def) {
        try {
            String pat = "\"" + key + "\"";
            int i = json.indexOf(pat);
            if (i < 0) return def;
            i = json.indexOf(':', i + pat.length());
            if (i < 0) return def;
            i++;
            while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
            if (json.startsWith("true", i)) return true;
            if (json.startsWith("false", i)) return false;
            return def;
        } catch (Throwable t) {
            return def;
        }
    }

    private static String stringOf(String json, String key, String def) {
        if (json == null || key == null) return def;
        try {
            String pat = "\"" + key + "\"";
            int i = json.indexOf(pat);
            if (i < 0) return def;
            i = json.indexOf(':', i + pat.length());
            if (i < 0) return def;
            i++;
            while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
            if (i >= json.length() || json.charAt(i) != '"') return def;
            int end = json.indexOf('"', i + 1);
            return end > i ? json.substring(i + 1, end) : def;
        } catch (Throwable t) {
            return def;
        }
    }

    private static int intOf(String json, String key, int def, int min, int max) {
        if (json == null || key == null) return def;
        try {
            String pat = "\"" + key + "\"";
            int i = json.indexOf(pat);
            if (i < 0) return def;
            i = json.indexOf(':', i + pat.length());
            if (i < 0) return def;
            i++;
            while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
            int end = i;
            if (end < json.length() && json.charAt(end) == '-') end++;
            while (end < json.length() && Character.isDigit(json.charAt(end))) end++;
            if (end <= i || (end == i + 1 && json.charAt(i) == '-')) return def;
            int v = Integer.parseInt(json.substring(i, end));
            if (v < min) return min;
            if (v > max) return max;
            return v;
        } catch (Throwable t) {
            return def;
        }
    }

    private String extractToken(String json, String key) {
        try {
            String pat = "\"" + key + "\"";
            int i = json.indexOf(pat);
            if (i < 0) return "";
            i = json.indexOf(':', i + pat.length());
            if (i++ < 0) return "";
            while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
            if (i < json.length() && json.charAt(i) == '"') {
                int q = json.indexOf('"', i + 1);
                return q > i ? json.substring(i + 1, q) : "";
            }
            int end = i;
            while (end < json.length()) {
                char c = json.charAt(end);
                if (c == ',' || c == '}' || c == '\n' || c == '\r' || c == ' ' || c == '\t') break;
                end++;
            }
            return json.substring(i, end);
        } catch (Exception ignored) { return ""; }
    }

    private String extractString(String json, String key) {
        try {
            String pat = "\"" + key + "\"";
            int i = json.indexOf(pat);
            if (i < 0) return "";
            i = json.indexOf(':', i + pat.length());
            i = json.indexOf('"', i + 1);
            int end = json.indexOf('"', i + 1);
            return json.substring(i + 1, end);
        } catch (Exception ignored) { return ""; }
    }

    private String extractFieldAfter(String json, int startIdx, String key) {
        try {
            int i = json.indexOf("\"" + key + "\"", startIdx);
            if (i < 0 || i > startIdx + 500) return "";
            return extractString(json.substring(i), key);
        } catch (Exception ignored) { return ""; }
    }

    private static class CapsuleSwitch extends LinearLayout {
        private final ColorOSStyle style;
        private final View track;
        private final View thumb;
        private boolean checked = true;
        private TextView titleView;
        private TextView subtitleView;

        public CapsuleSwitch(Context context, ColorOSStyle style, boolean compact) {
            super(context);
            this.style = style;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            if (!compact) {
                int padV = style.dp(10);
                setPadding(0, padV, 0, padV);

                LinearLayout textArea = new LinearLayout(context);
                textArea.setOrientation(VERTICAL);
                titleView = new TextView(context);
                style.setTextSp(titleView, ColorOSStyle.TEXT_BODY);
                titleView.setTextColor(ColorOSStyle.NEUTRAL_900);
                textArea.addView(titleView);

                subtitleView = new TextView(context);
                style.setTextSp(subtitleView, ColorOSStyle.TEXT_CAPTION);
                subtitleView.setTextColor(ColorOSStyle.NEUTRAL_600);
                textArea.addView(subtitleView);
                addView(textArea, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            }

            LinearLayout switchArea = new LinearLayout(context);
            switchArea.setOrientation(HORIZONTAL);
            switchArea.setGravity(Gravity.CENTER_VERTICAL);

            track = new View(context);
            int trackW = style.dp(ColorOSStyle.SWITCH_WIDTH);
            int trackH = style.dp(ColorOSStyle.SWITCH_HEIGHT);
            track.setLayoutParams(new LayoutParams(trackW, trackH));

            FrameLayout thumbContainer = new FrameLayout(context);
            thumbContainer.setLayoutParams(new LayoutParams(trackW, trackH));
            thumb = new View(context);
            int thumbSize = style.dp(ColorOSStyle.THUMB_SIZE);
            FrameLayout.LayoutParams thumbLp = new FrameLayout.LayoutParams(thumbSize, thumbSize);
            thumbLp.gravity = Gravity.CENTER_VERTICAL | Gravity.START;
            thumbLp.setMargins(style.dp(ColorOSStyle.SWITCH_PADDING), 0, 0, 0);
            thumb.setLayoutParams(thumbLp);
            thumb.setBackground(style.createCircle(Color.WHITE));
            thumbContainer.addView(thumb);

            switchArea.addView(track);
            LayoutParams tcLp = new LayoutParams(trackW, trackH);
            tcLp.setMargins(-trackW, 0, 0, 0);
            switchArea.addView(thumbContainer, tcLp);
            addView(switchArea);

            if (!compact) {
                setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) {
                        checked = !checked;
                        updateUI();
                    }
                });
            }
            updateUI();
        }

        public void setTitle(String title) { if (titleView != null) titleView.setText(title); }
        public void setSubtitle(String subtitle) { if (subtitleView != null) subtitleView.setText(subtitle); }
        public boolean isChecked() { return checked; }
        public void setChecked(boolean checked) { this.checked = checked; updateUI(); }

        private void updateUI() {
            FrameLayout.LayoutParams thumbLp = (FrameLayout.LayoutParams) thumb.getLayoutParams();
            if (checked) {
                track.setBackground(style.createRoundRect(ColorOSStyle.PRIMARY, ColorOSStyle.RADIUS_SWITCH));
                thumbLp.gravity = Gravity.CENTER_VERTICAL | Gravity.END;
                thumbLp.setMargins(0, 0, style.dp(ColorOSStyle.SWITCH_PADDING), 0);
            } else {
                track.setBackground(style.createRoundRect(ColorOSStyle.NEUTRAL_200, ColorOSStyle.RADIUS_SWITCH));
                thumbLp.gravity = Gravity.CENTER_VERTICAL | Gravity.START;
                thumbLp.setMargins(style.dp(ColorOSStyle.SWITCH_PADDING), 0, 0, 0);
            }
            thumb.setLayoutParams(thumbLp);
        }
    }
}
