package com.show.p7;

import android.util.Log;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 智驾状态数据源（兼容 XPILOT / ACC 与 E 版 NGP 独立状态属性）。
 *
 * <p>数据来源优先级：
 * <ol>
 *   <li>{@link #feedValue(String, int, String)}：来自 {@link CarEventBridge} 原生属性事件；</li>
 *   <li>{@link #feedFromDump(Map, String)}：来自 {@code p7car.sh} 常驻推流 / AdbClient dumpsys 轮询；</li>
 *   <li>自身 {@code sr-lcc} 后台线程兜底执行 dumpsys grep。</li>
 * </ol>
 *
 * <p>向前端 {@code AndroidLccBridge.getAdas()} 输出向后兼容的 {@code xp/acc/err/at}，
 * 同时透传 {@code ngp/ngpProp/lccSw/pilotSt/src/ageMs/raw} 供 E 版 NGP 判定与参数页诊断。</p>
 */
public final class LccSource {

    private static final String TAG = "P7Show-Lcc";

    /** 扩展抓取命令：兼容多行输出与 E 版 NGP 独立属性 */
    static final String CMD =
            "dumpsys car_service 2>/dev/null | grep -A2 -E "
                    + "'lastEvent:.*(SCU_(XPILOT_ST|ACC_ST|NGP_ST|XNGP_ST|HNGP_ST|CNGP_ST|LCC_SW|PILOT_ST|NGP_STATE)|CDU_NGP_ST|XPILOT_NGP|NGP_STATUS)'";

    private static final String[] NGP_PRIORITY = new String[]{
            "SCU_NGP_ST",
            "SCU_XNGP_ST",
            "SCU_HNGP_ST",
            "SCU_CNGP_ST",
            "SCU_NGP_STATE",
            "CDU_NGP_ST",
            "XPILOT_NGP",
            "NGP_STATUS"
    };

    private static final Pattern PROP_RE = Pattern.compile("Property\\s*[=:]\\s*([A-Za-z_][A-Za-z0-9_]*)");
    private static final Pattern INT32_RE = Pattern.compile("int32(?:_?[Vv]alues?)?\\s*[:=]\\s*\\[?\\s*(-?\\d+)");
    private static final Pattern FLOAT_RE = Pattern.compile("float(?:_?[Vv]alues?)?\\s*[:=]\\s*\\[?\\s*(-?\\d+(?:\\.\\d+)?)");
    private static final Pattern VALUE_RE = Pattern.compile("m?[Vv]alue\\s*[:=]\\s*\\[?\\s*(-?\\d+)");

    private static final long EXEC_TIMEOUT_MS = 6000L;
    private static final long FIRST_DELAY_MS = 4000L;
    private static final long POLL_INTERVAL_MS = 2000L;

    private static final int INVALID = Integer.MIN_VALUE;

    private static AdbClient adb;

    private static int xp = INVALID;
    private static int acc = INVALID;
    private static int ngp = INVALID;
    private static String ngpProp = "";
    private static int lccSw = INVALID;
    private static int pilotSt = INVALID;
    private static final LinkedHashMap<String, Integer> rawProps = new LinkedHashMap<String, Integer>();
    private static String err = "未启动";
    private static String lastSrc = "";
    private static volatile boolean running = false;
    private static long lastPollAt = 0L;

    private LccSource() {
    }

    public static synchronized int xp() {
        return xp;
    }

    public static synchronized int acc() {
        return acc;
    }

    public static synchronized int ngp() {
        return ngp;
    }

    public static synchronized String ngpProp() {
        return ngpProp;
    }

    public static synchronized String err() {
        return err;
    }

    public static synchronized String lastSrc() {
        return lastSrc;
    }

    public static synchronized long lastPollAt() {
        return lastPollAt;
    }

    /** 是否属于本类跟踪的智驾/NGP 属性。 */
    public static boolean isAdasProp(String name) {
        if (name == null || name.length() == 0) return false;
        if ("SCU_XPILOT_ST".equals(name)
                || "SCU_ACC_ST".equals(name)
                || "SCU_LCC_SW".equals(name)
                || "SCU_PILOT_ST".equals(name)) {
            return true;
        }
        return isNgpProp(name);
    }

    private static boolean isNgpProp(String name) {
        for (int i = 0; i < NGP_PRIORITY.length; i++) {
            if (NGP_PRIORITY[i].equals(name)) return true;
        }
        return false;
    }

    private static int ngpRank(String name) {
        for (int i = 0; i < NGP_PRIORITY.length; i++) {
            if (NGP_PRIORITY[i].equals(name)) return i;
        }
        return 999;
    }

    private static void applyOneLocked(String propName, int val, String source) {
        if (!isAdasProp(propName)) return;
        rawProps.put(propName, Integer.valueOf(val));
        if ("SCU_XPILOT_ST".equals(propName)) {
            xp = val;
        } else if ("SCU_ACC_ST".equals(propName)) {
            acc = val;
        } else if ("SCU_LCC_SW".equals(propName)) {
            lccSw = val;
        } else if ("SCU_PILOT_ST".equals(propName)) {
            pilotSt = val;
        }
        recomputeNgpLocked();
        err = "";
        lastPollAt = System.currentTimeMillis();
        if (source != null && source.length() > 0) {
            lastSrc = source;
        }
    }

    private static void recomputeNgpLocked() {
        for (int i = 0; i < NGP_PRIORITY.length; i++) {
            String k = NGP_PRIORITY[i];
            Integer v = rawProps.get(k);
            if (v != null) {
                ngp = v.intValue();
                ngpProp = k;
                return;
            }
        }
        // 保留既有值语义
        if (ngp == INVALID) ngpProp = "";
    }

    /** 原生属性事件入口（CarEventBridge / AdbClient 调用）。 */
    public static synchronized void feedValue(String propName, int val, String source) {
        if (!isAdasProp(propName)) return;
        applyOneLocked(propName, val, source == null ? "event" : source);
    }

    /** dumpsys 常驻流 / 轮询解析表批量喂入入口。 */
    public static synchronized void feedFromDump(Map<String, Integer> intVals, String source) {
        if (intVals == null || intVals.isEmpty()) return;
        boolean hit = false;
        for (Map.Entry<String, Integer> e : intVals.entrySet()) {
            String k = e.getKey();
            Integer v = e.getValue();
            if (v == null || !isAdasProp(k)) continue;
            applyOneLocked(k, v.intValue(), source == null ? "stream" : source);
            hit = true;
        }
        if (hit && err.length() > 0) {
            err = "";
        }
    }

    /** 从多行 dumpsys 文本段落解析整数值（兼容 int32Values / floatValues / value=）。 */
    static int parseVal(String seg) {
        if (seg == null || seg.length() == 0) {
            return INVALID;
        }
        Matcher im = INT32_RE.matcher(seg);
        if (im.find()) {
            try {
                return Integer.parseInt(im.group(1));
            } catch (Throwable ignored) {
            }
        }
        Matcher fm = FLOAT_RE.matcher(seg);
        if (fm.find()) {
            try {
                return Math.round(Float.parseFloat(fm.group(1)));
            } catch (Throwable ignored) {
            }
        }
        Matcher vm = VALUE_RE.matcher(seg);
        if (vm.find()) {
            try {
                return Integer.parseInt(vm.group(1));
            } catch (Throwable ignored) {
            }
        }
        return INVALID;
    }

    private static String exec(String cmd, long timeoutMs) {
        AdbClient c = adb;
        if (c == null) {
            return null;
        }
        String r;
        try {
            // 统一包裹 sh -c，兼容 adbd 不解释管道/引号的 P7 ROM
            String wrapped = "sh -c '" + cmd.replace("'", "'\\''") + "'";
            r = c.execShell(wrapped, timeoutMs);
        } catch (Throwable th) {
            return null;
        }
        if (r == null) {
            return null;
        }
        try {
            JSONObject o = new JSONObject(r);
            if (!o.optBoolean("ok", false)) {
                return null;
            }
            return o.optString("output", "");
        } catch (Throwable th) {
            return null;
        }
    }

    private static void poll() {
        synchronized (LccSource.class) {
            boolean agentFresh = ("agent-event".equals(lastSrc)
                    || "agent-diff".equals(lastSrc)
                    || "agent-verify".equals(lastSrc))
                    && lastPollAt > 0L
                    && (System.currentTimeMillis() - lastPollAt) < 10000L;
            if (agentFresh) return;
        }
        String out = exec(CMD, EXEC_TIMEOUT_MS);
        if (out == null) {
            synchronized (LccSource.class) {
                if (lastPollAt == 0L || (System.currentTimeMillis() - lastPollAt) > 15000L) {
                    err = "adb 未授权";
                }
            }
            return;
        }
        LinkedHashMap<String, Integer> found = new LinkedHashMap<String, Integer>();
        Matcher pm = PROP_RE.matcher(out);
        int lastStart = -1;
        String lastName = null;
        while (pm.find()) {
            if (lastName != null && isAdasProp(lastName)) {
                int v = parseVal(out.substring(lastStart, pm.start()));
                if (v != INVALID) found.put(lastName, Integer.valueOf(v));
            }
            lastName = pm.group(1);
            lastStart = pm.start();
        }
        if (lastName != null && isAdasProp(lastName)) {
            int v = parseVal(out.substring(lastStart));
            if (v != INVALID) found.put(lastName, Integer.valueOf(v));
        }

        if (found.isEmpty()) {
            synchronized (LccSource.class) {
                if (lastPollAt == 0L || (System.currentTimeMillis() - lastPollAt) > 15000L) {
                    err = "dumpsys 未返回 XPILOT/ACC/NGP";
                }
            }
            return;
        }

        synchronized (LccSource.class) {
            for (Map.Entry<String, Integer> e : found.entrySet()) {
                // 若最近 3s 内已有原生事件写入，不让较慢的 poll 覆盖更新鲜的 event 来源标签
                String src = ("event".equals(lastSrc) && (System.currentTimeMillis() - lastPollAt) < 3000L)
                        ? lastSrc : "poll";
                applyOneLocked(e.getKey(), e.getValue().intValue(), src);
            }
        }
    }

    /** 启动后台 sr-lcc 线程（幂等）。 */
    public static void start(AdbClient client) {
        adb = client;
        if (running) {
            return;
        }
        running = true;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(FIRST_DELAY_MS);
                } catch (InterruptedException ignore) {
                    /* 忽略 */
                }
                while (running) {
                    try {
                        poll();
                    } catch (Throwable th) {
                        synchronized (LccSource.class) {
                            err = "poll 异常";
                        }
                        Log.w(TAG, "poll failed: " + th);
                    }
                    try {
                        Thread.sleep(POLL_INTERVAL_MS);
                    } catch (InterruptedException ignore) {
                        /* 忽略 */
                    }
                }
            }
        }, "sr-lcc");
        t.setDaemon(true);
        t.start();
    }

    /** JS 桥入口：只读缓存，输出兼容旧版并附带 E 版 NGP 与诊断字段。 */
    public static synchronized String getAdas() {
        JSONObject o = new JSONObject();
        try {
            o.put("xp", xp == INVALID ? JSONObject.NULL : xp);
            o.put("acc", acc == INVALID ? JSONObject.NULL : acc);
            o.put("ngp", ngp == INVALID ? JSONObject.NULL : ngp);
            o.put("ngpProp", ngpProp == null ? "" : ngpProp);
            o.put("lccSw", lccSw == INVALID ? JSONObject.NULL : lccSw);
            o.put("pilotSt", pilotSt == INVALID ? JSONObject.NULL : pilotSt);
            o.put("src", lastSrc == null ? "" : lastSrc);
            long age = lastPollAt > 0L ? Math.max(0L, System.currentTimeMillis() - lastPollAt) : -1L;
            o.put("ageMs", age);
            JSONObject raw = new JSONObject();
            for (Map.Entry<String, Integer> e : rawProps.entrySet()) {
                raw.put(e.getKey(), e.getValue().intValue());
            }
            o.put("raw", raw);
            o.put("err", err == null ? "" : err);
            o.put("at", lastPollAt);
        } catch (Throwable th) {
            return "{\"xp\":null,\"acc\":null,\"ngp\":null,\"ngpProp\":\"\",\"lccSw\":null,\"pilotSt\":null,\"src\":\"\",\"ageMs\":-1,\"raw\":{},\"err\":\"序列化失败\",\"at\":0}";
        }
        return o.toString();
    }
}
