package io.github.etaflat.purge;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import org.json.JSONArray;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Eta Flat 纯净 Hook 调度层（仅保留提示词装配、思考控制、按需场景路由与模型覆盖）。
 */
public final class PlainHook {

    private PlainHook() {}

    public static void apply(XC_LoadPackage.LoadPackageParam lpparam) {
        String pkg = TargetPkg.pkg();
        Config.ensureDir();
        Bootstrap.ensure(false);
        Diag.event("attach", "\"pkg\":\"" + Diag.escape(pkg) + "\"");
        scheduleClientVersion(pkg);

        try {
            ClassLoader cl = lpparam.classLoader;

            // 1) buildSystemMessages -> 单条合并装配外置骨架与场景
            hookBsm(cl);

            // 2) killReasoning (ModelConfig.getEffectiveReasoningEffort) -> OFF
            hookReasoning(cl);

            // 3) requestPatch (ProviderRequest.<init>) -> 按需三层场景路由 / 模型覆盖 / 思考参数剥离
            hookRequestPatch(cl);

            // 宿主内长按左上角唤出面板 & SAF 文件选择/导出回调转发
            installLongPressEntry(pkg);
            installActivityResultHook();

            XposedBridge.log("[EtaFlatPurge] plain-layer active pkg=" + pkg);
            Diag.flush();
        } catch (Throwable t) {
            XposedBridge.log("[EtaFlatPurge] apply failed: " + t);
            Diag.event("error", "\"msg\":\"" + Diag.escape(String.valueOf(t)) + "\"");
        }
    }

    private static void scheduleClientVersion(final String pkg) {
        readClientVersion(pkg);
        try {
            android.os.Looper.getMainLooper().getQueue().addIdleHandler(
                    new android.os.MessageQueue.IdleHandler() {
                        private int attempts;
                        @Override public boolean queueIdle() {
                            readClientVersion(pkg);
                            return ++attempts < 3;
                        }
                    });
        } catch (Throwable t) {
            Diag.event("baseline", "\"state\":\"schedule-error\",\"msg\":\"" + Diag.escape(String.valueOf(t)) + "\"");
        }
    }

    private static void readClientVersion(String pkg) {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            android.content.Context ctx = null;
            try { ctx = (android.content.Context) at.getMethod("currentApplication").invoke(null); } catch (Throwable ignored) {}
            if (ctx == null) {
                try {
                    Object thread = at.getMethod("currentActivityThread").invoke(null);
                    if (thread != null) ctx = (android.content.Context) at.getMethod("getSystemContext").invoke(thread);
                } catch (Throwable ignored) {}
            }
            if (ctx == null) {
                try { ctx = (android.content.Context) at.getMethod("getSystemContext").invoke(null); } catch (Throwable ignored) {}
            }
            if (ctx == null) {
                Diag.event("baseline", "\"state\":\"unknown\",\"reason\":\"no-context\"");
                return;
            }
            android.content.pm.PackageInfo pi = ctx.getPackageManager().getPackageInfo(pkg, 0);
            Diag.clientVersion(pi.versionName, pi.getLongVersionCode());
            Diag.event("baseline", "\"pkg\":\"" + Diag.escape(pkg)
                    + "\",\"versionName\":\"" + Diag.escape(pi.versionName)
                    + "\",\"versionCode\":" + pi.getLongVersionCode());
        } catch (Throwable t) {
            Diag.event("baseline", "\"state\":\"unknown\",\"msg\":\"" + Diag.escape(String.valueOf(t)) + "\"");
        }
    }

    private static void hookBsm(ClassLoader cl) {
        XC_MethodHook after = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    if (!Config.get(Config.KEY_INJECT)) return;
                    Object r = p.getResult();
                    if (!(r instanceof JSONArray)) return;
                    Diag.promptSnapshot("before", r.toString());
                    if (Shield.tryPrepend(p)) {
                        Object nr = p.getResult();
                        if (nr instanceof JSONArray) {
                            JSONArray na = (JSONArray) nr;
                            Diag.promptSnapshot("after", na.toString());
                            Diag.inject(firstContentLen(na), na.length());
                        } else {
                            Diag.inject(0, 0);
                        }
                        return;
                    }
                    JSONArray arr = (JSONArray) r;
                    Diag.event("inject", "\"state\":\"legacy-fallback\"");
                    legacyInject(arr);
                    Diag.promptSnapshot("after", arr.toString());
                    Diag.inject(firstContentLen(arr), arr.length());
                } catch (Throwable t) {
                    XposedBridge.log("[EtaFlatPurge] inject miss: " + t);
                }
            }
        };

        Class<?> c = load(HookTargets.BSM_CLS, cl);
        if (c == null) {
            Diag.event("hook", "\"point\":\"buildSystemMessages\",\"state\":\"missing\"");
            Diag.hook("buildSystemMessages", "missing", "");
            return;
        }
        try {
            Method[] ms = c.getDeclaredMethods();
            for (Method m : ms) {
                if (!HookTargets.BSM_METHOD.equals(m.getName())) continue;
                try {
                    if (match(m, 5)) {
                        String st = mount(m, after, null);
                        Diag.event("hook", "\"point\":\"buildSystemMessages\",\"state\":\"" + st + "\"");
                        Diag.hook("buildSystemMessages", st, sigOf(m));
                        return;
                    }
                } catch (Throwable ignored) {}
            }
            Diag.event("hook", "\"point\":\"buildSystemMessages\",\"state\":\"drifted\"");
            Diag.hook("buildSystemMessages", "drifted", "");
        } catch (Throwable t) {
            Diag.event("hook", "\"point\":\"buildSystemMessages\",\"state\":\"error\",\"msg\":\""
                    + Diag.escape(String.valueOf(t)) + "\"");
            Diag.hook("buildSystemMessages", "error", "");
        }
    }

    private static void hookReasoning(ClassLoader cl) {
        try {
            Class<?> enumCls = load(HookTargets.REASONING_ENUM_CLS, cl);
            Object offValue = null;
            if (enumCls != null) {
                try {
                    Field offField = enumCls.getField(HookTargets.REASONING_OFF_FIELD);
                    offValue = offField.get(null);
                    if (offValue != null && !enumCls.isInstance(offValue)) offValue = null;
                } catch (Throwable ignored) {}
            }

            final Object fOffValue = offValue;
            XC_MethodHook hook = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        if (!Config.get(Config.KEY_SAFETY) && Config.get(Config.KEY_KILL_REASONING) && fOffValue != null) {
                            p.setResult(fOffValue);
                        }
                    } catch (Throwable ignored) {}
                }
            };

            if (fOffValue != null && doPoint(cl, "killReasoning", HookTargets.MODEL_CFG_CLS, HookTargets.REASONING_METHOD, 8, hook, null)) {
                return;
            }

            Class<?> reqCls = load(HookTargets.REQ_CLS, cl);
            HookResolver.ResolvedRequest rr = HookResolver.deriveRequest(reqCls);
            if (rr != null && rr.reasoningMethod != null && rr.reasoningOffValue != null) {
                final Object dOff = rr.reasoningOffValue;
                String st = mount(rr.reasoningMethod, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            if (!Config.get(Config.KEY_SAFETY) && Config.get(Config.KEY_KILL_REASONING)) {
                                p.setResult(dOff);
                            }
                        } catch (Throwable ignored) {}
                    }
                }, null);
                Diag.hook("killReasoning", st, sigOf(rr.reasoningMethod) + " [fingerprint]");
                Diag.event("fingerprint", "\"point\":\"killReasoning\",\"state\":\"" + st + "\"");
                return;
            }
            Diag.hook("killReasoning", enumCls == null ? "missing" : "drifted", "");
        } catch (Throwable t) {
            Diag.event("hook", "\"point\":\"killReasoning\",\"state\":\"error\",\"msg\":\""
                    + Diag.escape(String.valueOf(t)) + "\"");
            Diag.hook("killReasoning", "error", "");
        }
    }

    private static void hookRequestPatch(ClassLoader cl) {
        try {
            Class<?> reqCls = load(HookTargets.REQ_CLS, cl);
            Constructor<?> target = null;
            String source = "hardcoded";
            if (reqCls != null) {
                for (Constructor<?> ctor : reqCls.getDeclaredConstructors()) {
                    Class<?>[] ps = ctor.getParameterTypes();
                    if (ps.length == 6
                            && HookTargets.MODEL_CFG_CLS.equals(ps[0].getName())
                            && "org.json.JSONArray".equals(ps[1].getName())
                            && "org.json.JSONArray".equals(ps[2].getName())
                            && "java.util.Map".equals(ps[5].getName())) {
                        target = ctor;
                        break;
                    }
                }
                if (target == null) {
                    HookResolver.ResolvedRequest rr = HookResolver.deriveRequest(reqCls);
                    if (rr != null) {
                        target = rr.requestCtor;
                        source = "fingerprint";
                    }
                }
            }
            if (target == null) {
                Diag.hook("requestPatch", reqCls == null ? "missing" : "drifted", "");
                Diag.event("hook", "\"point\":\"requestPatch\",\"state\":\"" + (reqCls == null ? "missing" : "drifted") + "\"");
                return;
            }
            XposedBridge.hookMethod(target, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        if (Config.get(Config.KEY_SAFETY) || p.args == null || p.args.length < 3) return;
                        ModelOverride.apply(p.args[0]);
                        if (Config.get(Config.KEY_KILL_REASONING)) {
                            PromptPatcher.stripThinkingFromModelConfig(p.args[0]);
                        }
                        if (p.args[1] instanceof JSONArray) {
                            JSONArray reqMsgs = (JSONArray) p.args[1];
                            if (Config.get(Config.KEY_INJECT)) {
                                String mode = Config.getString(Config.KEY_SCENE_MODE, Config.SCENE_MODE_AUTO);
                                SceneRouter.RouteOutcome route = SceneRouter.applyToMessagesDetailed(
                                        reqMsgs, mode, TargetPkg.dataDir() + "/scenes");
                                if (route.evaluated) {
                                    if (!route.titles.isEmpty()) {
                                        Diag.recordSceneRouted(route.titles.size());
                                    }
                                    StringBuilder joined = new StringBuilder();
                                    for (int i = 0; i < route.titles.size(); i++) {
                                        if (i > 0) joined.append(',');
                                        joined.append(route.titles.get(i));
                                    }
                                    Diag.event("scene_route", "\"mode\":\"" + Diag.escape(mode)
                                            + "\",\"source\":\"" + Diag.escape(route.source)
                                            + "\",\"matched\":\"" + Diag.escape(joined.toString()) + "\"");
                                }
                            }
                        }
                    } catch (Throwable ignored) {}
                }
            });
            Diag.hook("requestPatch", "hooked", "(ModelConfig,JSONArray,JSONArray,...) [" + source + "]");
            Diag.event("hook", "\"point\":\"requestPatch\",\"state\":\"hooked\",\"source\":\"" + source + "\"");
        } catch (Throwable t) {
            Diag.hook("requestPatch", "error", "");
            Diag.event("hook", "\"point\":\"requestPatch\",\"state\":\"error\",\"msg\":\""
                    + Diag.escape(String.valueOf(t)) + "\"");
        }
    }

    private static boolean doPoint(ClassLoader cl, String label, String cls, String name,
                                int shape, XC_MethodHook before, XC_MethodHook after) {
        Class<?> c = load(cls, cl);
        if (c == null) {
            Diag.event("hook", "\"point\":\"" + label + "\",\"state\":\"missing\"");
            Diag.hook(label, "missing", "");
            return false;
        }
        try {
            Method[] ms = c.getDeclaredMethods();
            boolean found = false;
            for (Method m : ms) {
                if (name.equals(m.getName())) { found = true; break; }
            }
            if (!found) {
                Diag.event("hook", "\"point\":\"" + label + "\",\"state\":\"unlocated\"");
                Diag.hook(label, "unlocated", "");
                return false;
            }
            for (Method m : ms) {
                if (!name.equals(m.getName())) continue;
                try {
                    if (match(m, shape)) {
                        String st = mount(m, before, after);
                        XposedBridge.log("[EtaFlatPurge] hook " + st + ": " + label + " " + cls + "." + name);
                        Diag.event("hook", "\"point\":\"" + label + "\",\"state\":\"" + st + "\"");
                        Diag.hook(label, st, sigOf(m));
                        return "hooked".equals(st);
                    }
                } catch (Throwable ignored) {}
            }
            Diag.event("hook", "\"point\":\"" + label + "\",\"state\":\"drifted\"");
            Diag.hook(label, "drifted", "");
            return false;
        } catch (Throwable t) {
            Diag.event("hook", "\"point\":\"" + label + "\",\"state\":\"error\",\"msg\":\""
                    + Diag.escape(String.valueOf(t)) + "\"");
            Diag.hook(label, "error", "");
            return false;
        }
    }

    private static Class<?> load(String name, ClassLoader cl) {
        try {
            return Class.forName(name, false, cl);
        } catch (Throwable t) {
            try { Thread.sleep(50); } catch (Throwable ignored) {}
            try { return Class.forName(name, false, cl); } catch (Throwable t2) { return null; }
        }
    }

    private static String mount(Method m, XC_MethodHook before, XC_MethodHook after) {
        try {
            XC_MethodHook.Unhook u = XposedBridge.hookMethod(m, before);
            if (u == null) return "error";
            if (after != null) {
                XC_MethodHook.Unhook u2 = XposedBridge.hookMethod(m, after);
                if (u2 == null) { u.unhook(); return "error"; }
            }
            return "hooked";
        } catch (Throwable t) {
            return "error";
        }
    }

    private static boolean match(Method m, int shape) {
        try {
            Class<?>[] ps = m.getParameterTypes();
            String ret = m.getReturnType().getName();
            boolean st = Modifier.isStatic(m.getModifiers());
            switch (shape) {
                case 5: // buildSystemMessages：static，6/7 参，ps[3]==Z，返回 JSONArray
                    return (ps.length == 6 || ps.length == 7) && st
                            && "boolean".equals(ps[3].getName())
                            && "org.json.JSONArray".equals(ret);
                case 8: // getEffectiveReasoningEffort：0 参实例，返回 ReasoningEffort
                    return ps.length == 0 && !st
                            && HookTargets.REASONING_ENUM_CLS.equals(ret);
                default:
                    return false;
            }
        } catch (Throwable t) {
            return false;
        }
    }

    private static int firstContentLen(JSONArray arr) {
        try {
            org.json.JSONObject first = arr.optJSONObject(0);
            if (first == null) return 0;
            String c = first.optString("content");
            return c == null ? 0 : c.length();
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String sigOf(Method m) {
        try {
            StringBuilder sb = new StringBuilder("(");
            Class<?>[] ps = m.getParameterTypes();
            for (int i = 0; i < ps.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(ps[i].getSimpleName());
            }
            sb.append(')').append(m.getReturnType().getSimpleName());
            return sb.toString();
        } catch (Throwable t) {
            return "?";
        }
    }

    private static void legacyInject(JSONArray arr) {
        try {
            JSONArray merged = Shield.assembleSystemMessages(arr, PromptData.TEXT, null);
            while (arr.length() > 0) arr.remove(0);
            for (int i = 0; i < merged.length(); i++) arr.put(merged.opt(i));
        } catch (Throwable ignored) {}
    }

    // ============ 宿主内长按左上角入口 + SAF 转发 ============

    private static final float[] DOWN_POS = new float[]{-1f, -1f};
    private static long downAt = 0L;
    private static final java.util.WeakHashMap<android.app.Activity, android.app.Dialog> OPEN_DIALOGS =
            new java.util.WeakHashMap<android.app.Activity, android.app.Dialog>();

    private static void installLongPressEntry(final String targetPkg) {
        try {
            Class<?> actCls = Class.forName("android.app.Activity");
            Method m = actCls.getDeclaredMethod("dispatchTouchEvent", android.view.MotionEvent.class);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        android.app.Activity a = (android.app.Activity) param.thisObject;
                        if (a == null || !targetPkg.equals(a.getPackageName())) return;
                        if (!Config.get(Config.KEY_ENTRY_LONG_PRESS)) return;
                        android.view.MotionEvent ev = (android.view.MotionEvent) param.args[0];
                        if (ev == null) return;

                        float d = a.getResources().getDisplayMetrics().density;
                        int action = ev.getActionMasked();
                        if (action == android.view.MotionEvent.ACTION_DOWN) {
                            DOWN_POS[0] = ev.getRawX();
                            DOWN_POS[1] = ev.getRawY();
                            downAt = System.currentTimeMillis();
                        } else if (action == android.view.MotionEvent.ACTION_UP) {
                            long dur = System.currentTimeMillis() - downAt;
                            float dx = Math.abs(ev.getRawX() - DOWN_POS[0]);
                            float dy = Math.abs(ev.getRawY() - DOWN_POS[1]);
                            boolean inBox = DOWN_POS[0] > 0 && DOWN_POS[1] > 0
                                    && DOWN_POS[0] < 140 * d && DOWN_POS[1] > 16 * d
                                    && DOWN_POS[1] < 170 * d;
                            if (dur >= 650 && inBox && dx < 45 * d && dy < 45 * d) {
                                Diag.event("entry", "\"state\":\"touch-hold\"");
                                openPurgePanel(a);
                                param.setResult(Boolean.TRUE);
                            }
                            DOWN_POS[0] = -1f;
                            DOWN_POS[1] = -1f;
                        } else if (action == android.view.MotionEvent.ACTION_CANCEL) {
                            DOWN_POS[0] = -1f;
                            DOWN_POS[1] = -1f;
                        }
                    } catch (Throwable ignored) {}
                }
            });
            Diag.event("entry", "\"state\":\"touch-hook-installed\"");
        } catch (Throwable t) {
            Diag.event("entry", "\"state\":\"touch-install-failed\",\"msg\":\""
                    + Diag.escape(String.valueOf(t)) + "\"");
        }
    }

    private static void installActivityResultHook() {
        try {
            Class<?> actCls = Class.forName("android.app.Activity");
            Method m = actCls.getDeclaredMethod("onActivityResult",
                    int.class, int.class, android.content.Intent.class);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        int req = (Integer) param.args[0];
                        if (req != 0xE7B1 && req != 0xE7B2) return;
                        int res = (Integer) param.args[1];
                        android.content.Intent data = (android.content.Intent) param.args[2];
                        Class<?> fp = Class.forName("io.github.etaflat.purge.FilePicker",
                                true, PlainHook.class.getClassLoader());
                        Method h = fp.getMethod("handleResult", int.class, int.class, android.content.Intent.class);
                        h.invoke(null, req, res, data);
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    private static void openPurgePanel(final android.app.Activity activity) {
        try {
            android.app.Dialog existing = OPEN_DIALOGS.get(activity);
            if (existing != null && existing.isShowing()) return;

            android.app.Dialog dialog = new android.app.Dialog(activity,
                    android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar);
            ClassLoader moduleCl = PlainHook.class.getClassLoader();
            Class<?> panelClass = Class.forName("io.github.etaflat.purge.PurgePanelView", true, moduleCl);
            Constructor<?> ctor = panelClass.getConstructor(android.content.Context.class);
            android.view.View panel = (android.view.View) ctor.newInstance(activity);
            try { panelClass.getMethod("setRounded", boolean.class).invoke(panel, Boolean.TRUE); } catch (Throwable ignored) {}

            dialog.setContentView(panel);
            android.view.Window win = dialog.getWindow();
            if (win != null) {
                float d = activity.getResources().getDisplayMetrics().density;
                android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                bg.setColor(0xFFF4F6F9);
                bg.setCornerRadius(24 * d);
                win.setBackgroundDrawable(bg);
                android.util.DisplayMetrics dm = activity.getResources().getDisplayMetrics();
                win.setLayout((int) (dm.widthPixels * 0.92), (int) (dm.heightPixels * 0.86));
            }
            dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
                @Override public void onDismiss(android.content.DialogInterface di) {
                    try { OPEN_DIALOGS.remove(activity); } catch (Throwable ignored) {}
                }
            });
            OPEN_DIALOGS.put(activity, dialog);
            dialog.show();
        } catch (Throwable t) {
            XposedBridge.log("[EtaFlatPurge] panel open failed: " + t);
            try {
                android.widget.Toast.makeText(activity,
                        "控制面板启动失败，请从桌面「Flat Purge」打开",
                        android.widget.Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {}
        }
    }
}
