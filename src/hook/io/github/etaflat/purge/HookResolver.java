package io.github.etaflat.purge;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * 纯 Java 结构指纹定位器 + hookmap.json 磁盘缓存。
 * 当硬编码混淆短名随宿主升级失效时，从 ProviderRequest 锚点推导构造器、ModelConfig 与 ReasoningEffort。
 */
public final class HookResolver {

    private static final String CACHE_FILE = "hookmap.json";

    private HookResolver() {}

    public static final class ResolvedRequest {
        public final Constructor<?> requestCtor;
        public final Class<?> modelConfigClass;
        public final Method reasoningMethod;
        public final Object reasoningOffValue;

        public ResolvedRequest(Constructor<?> requestCtor, Class<?> modelConfigClass,
                               Method reasoningMethod, Object reasoningOffValue) {
            this.requestCtor = requestCtor;
            this.modelConfigClass = modelConfigClass;
            this.reasoningMethod = reasoningMethod;
            this.reasoningOffValue = reasoningOffValue;
        }
    }

    /**
     * 从 ProviderRequest 类出发推导 6 参构造器、ModelConfig、ReasoningEffort 及 OFF 枚举值。
     */
    public static ResolvedRequest deriveRequest(Class<?> reqCls) {
        if (reqCls == null) return null;
        try {
            List<Constructor<?>> ctors = new ArrayList<Constructor<?>>();
            for (Constructor<?> ctor : reqCls.getDeclaredConstructors()) {
                Class<?>[] ps = ctor.getParameterTypes();
                if (ps.length == 6
                        && JSONArray.class.equals(ps[1])
                        && JSONArray.class.equals(ps[2])
                        && String.class.equals(ps[3])
                        && java.util.Map.class.equals(ps[5])) {
                    ctors.add(ctor);
                }
            }
            if (ctors.size() != 1) return null;
            Constructor<?> targetCtor = ctors.get(0);
            Class<?> modelCfgCls = targetCtor.getParameterTypes()[0];

            // 在 ModelConfig 中找无参非静态返回 Enum 的唯一方法（getEffectiveReasoningEffort）
            List<Method> reasoningMethods = new ArrayList<Method>();
            for (Method m : modelCfgCls.getDeclaredMethods()) {
                if (!Modifier.isStatic(m.getModifiers())
                        && m.getParameterTypes().length == 0
                        && m.getReturnType().isEnum()) {
                    reasoningMethods.add(m);
                }
            }
            Method reasoningMethod = reasoningMethods.size() == 1 ? reasoningMethods.get(0) : null;
            Object offVal = null;
            if (reasoningMethod != null) {
                Object[] constants = reasoningMethod.getReturnType().getEnumConstants();
                if (constants != null) {
                    for (Object c : constants) {
                        if ("OFF".equalsIgnoreCase(String.valueOf(c))) {
                            offVal = c;
                            break;
                        }
                    }
                    if (offVal == null && constants.length > 0) {
                        offVal = constants[0];
                    }
                }
            }
            return new ResolvedRequest(targetCtor, modelCfgCls, reasoningMethod, offVal);
        } catch (Throwable t) {
            return null;
        }
    }

    public static void saveHookMap(String fingerprint, JSONObject entries) {
        FileOutputStream out = null;
        try {
            JSONObject root = new JSONObject();
            root.put("fingerprint", fingerprint == null ? "" : fingerprint);
            root.put("updatedAt", System.currentTimeMillis());
            root.put("entries", entries == null ? new JSONObject() : entries);
            File tmp = new File(TargetPkg.dataDir(), CACHE_FILE + ".tmp");
            out = new FileOutputStream(tmp);
            out.write(root.toString().getBytes("UTF-8"));
            out.close();
            out = null;
            File dst = new File(TargetPkg.dataDir(), CACHE_FILE);
            if (tmp.renameTo(dst)) {
                try { dst.setReadable(true, false); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {
        } finally {
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
        }
    }

    public static JSONObject loadHookMap(String expectedFingerprint) {
        try {
            String raw = Config.readFile(TargetPkg.dataDir() + "/" + CACHE_FILE);
            if (raw == null || raw.trim().isEmpty()) return null;
            JSONObject root = new JSONObject(raw);
            if (expectedFingerprint != null && !expectedFingerprint.equals(root.optString("fingerprint"))) {
                return null;
            }
            return root.optJSONObject("entries");
        } catch (Throwable t) {
            return null;
        }
    }
}
