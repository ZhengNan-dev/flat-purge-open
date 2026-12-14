package io.github.etaflat.purge;

import java.io.File;
import java.io.FileOutputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 诊断快照、分项计数器与事件流记录：status.json / events.jsonl / prompt-before.json / prompt-after.json。
 * 所有方法吞吐异常，确保绝不拖崩宿主进程。
 */
public final class Diag {

    private static final long MAX_LOG = 1024 * 1024;
    public static final String[] POINTS = {
            "buildSystemMessages",
            "killReasoning",
            "requestPatch"
    };

    private static final Map<String, String[]> HOOKS = new LinkedHashMap<String, String[]>();
    private static int injectCount;
    private static int lastBytes;
    private static int lastMsgs;

    private static int coreInjected;
    private static int sceneRouted;

    private static String clientName = "unknown";
    private static long clientCode = -1L;

    private Diag() {}

    public static synchronized void clientVersion(String name, long code) {
        try {
            clientName = (name == null || name.length() == 0) ? "unknown" : name;
            clientCode = code;
            flush();
        } catch (Throwable ignored) {}
    }

    public static synchronized void hook(String point, String state, String sig) {
        try {
            HOOKS.put(point, new String[]{state == null ? "error" : state, sig == null ? "" : sig});
            flush();
        } catch (Throwable ignored) {}
    }

    public static synchronized void inject(int bytes, int msgs) {
        try {
            injectCount++;
            lastBytes = bytes;
            lastMsgs = msgs;
            flush();
        } catch (Throwable ignored) {}
        event("inject", "\"bytes\":" + bytes + ",\"msgs\":" + msgs);
    }

    public static synchronized void recordCoreInjected() {
        coreInjected++;
        flush();
    }

    public static synchronized void recordSceneRouted(int count) {
        if (count <= 0) return;
        sceneRouted += count;
        flush();
    }

    public static void event(String type, String jsonBody) {
        FileOutputStream out = null;
        try {
            File f = new File(TargetPkg.dataDir(), "events.jsonl");
            if (f.length() > MAX_LOG) {
                File old = new File(TargetPkg.dataDir(), "events.jsonl.1");
                if (old.exists()) old.delete();
                f.renameTo(old);
            }
            String line = "{\"t\":" + System.currentTimeMillis()
                    + ",\"type\":\"" + type + "\""
                    + (jsonBody == null || jsonBody.isEmpty() ? "" : "," + jsonBody) + "}\n";
            out = new FileOutputStream(f, true);
            out.write(line.getBytes("UTF-8"));
            try { f.setReadable(true, false); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {
        } finally {
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
        }
    }

    public static void snapshot(String json) {
        FileOutputStream out = null;
        try {
            File tmp = new File(TargetPkg.dataDir(), "status.json.tmp");
            out = new FileOutputStream(tmp);
            out.write(json.getBytes("UTF-8"));
            out.close();
            out = null;
            File target = new File(TargetPkg.dataDir(), "status.json");
            if (tmp.renameTo(target)) {
                try { target.setReadable(true, false); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {
        } finally {
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
        }
    }

    public static synchronized void flush() {
        try {
            StringBuilder sb = new StringBuilder(1024);
            sb.append("{\"moduleVersion\":\"2.3.0\",\"author\":\"征南\",\"layer\":\"PlainHook\"")
              .append(",\"clientPackage\":\"").append(escape(TargetPkg.pkg())).append("\"")
              .append(",\"clientVersionName\":\"").append(escape(clientName)).append("\"")
              .append(",\"clientVersionCode\":").append(clientCode)
              .append(",\"baselineName\":\"").append(escape(HookTargets.BASELINE_DISPLAY)).append("\"")
              .append(",\"baselineCode\":").append(HookTargets.BASELINE_CODE)
              .append(",\"baselineMatch\":");
            if (clientCode < 0 || "unknown".equals(clientName)) {
                sb.append("null");
            } else {
                sb.append(HookTargets.isBaselineMatch(clientName, clientCode));
            }
            sb.append(",\"ts\":").append(System.currentTimeMillis())
              .append(",\"injectCount\":").append(injectCount)
              .append(",\"lastBytes\":").append(lastBytes)
              .append(",\"lastMsgs\":").append(lastMsgs)
              .append(",\"coreInjected\":").append(coreInjected)
              .append(",\"sceneRouted\":").append(sceneRouted)
              .append(",\"hooks\":[");
            boolean first = true;
            for (String p : POINTS) {
                String[] v = HOOKS.get(p);
                if (!first) sb.append(',');
                first = false;
                sb.append("{\"point\":\"").append(p).append("\",\"state\":\"")
                  .append(v == null ? "pending" : escape(v[0])).append("\",\"sig\":\"")
                  .append(v == null ? "" : escape(v[1])).append("\"}");
            }
            sb.append("]}");
            snapshot(sb.toString());
        } catch (Throwable ignored) {}
    }

    public static void promptSnapshot(String stage, String jsonArrayStr) {
        FileOutputStream out = null;
        try {
            File f = new File(TargetPkg.dataDir(), "prompt-" + stage + ".json");
            out = new FileOutputStream(f);
            String s = jsonArrayStr == null ? "null" : jsonArrayStr;
            if (s.length() > 65536) s = s.substring(0, 65536) + "...[truncated]";
            out.write(s.getBytes("UTF-8"));
            try { f.setReadable(true, false); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {
        } finally {
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
        }
    }

    public static String escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.toString();
    }
}
