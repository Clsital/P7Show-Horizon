package com.show.p7;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.Log;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * 原生 ICarProperty 事件监听桥（纯反射，零编译期 android.car 依赖）。
 *
 * <p>职责：向 car_service 的 property 子服务注册高频/关键属性变更监听，在转向灯、双闪、
 * 灯光、车门、车窗、档位以及 E 版 NGP/智驾属性变化瞬间主动回调 {@link AdbClient#onNativePropertyEvent}，
 * 避免仅靠 dumpsys 周期轮询造成的 1s+ 延迟与闪灯节奏失步。</p>
 *
 * <p>兼容性与降级：所有反射、权限（SecurityException）与 Binder 调用均独立 try/catch；
 * 单个属性被拒不阻断其余属性，整条通道不可用时仅记录 {@link #lastErr()} 并平滑回退到常驻流/轮询。</p>
 */
public final class CarEventBridge {

    private static final String TAG = "P7Show";

    private static final Pattern WATCH_BCM_RE =
            Pattern.compile("^BCM_.*(HAZARD|TURNLAMP|DOUBLE_FLASH|EMERGENCY_LIGHT).*");
    private static final Pattern WATCH_SCU_RE =
            Pattern.compile("^SCU_.*(NGP|XPILOT|ACC|LCC).*");

    private static final int PROPERTY_EVENT_PROPERTY_CHANGE = 0;

    private static volatile AdbClient sAdb = null;
    private static volatile boolean sRunning = false;
    private static volatile boolean sActive = false;

    private static volatile Object sPropApi = null;
    private static volatile String sPropDesc = null;
    private static volatile Method sRegSingle = null;     // registerListener(int, float, ICarPropertyEventListener)
    private static volatile Method sRegList = null;       // registerListener(List, ICarPropertyEventListener) (Android 14+)
    private static volatile Method sUnreg = null;         // unregisterListener(int, ICarPropertyEventListener)
    private static volatile Class<?> sListenerCls = null;
    private static volatile String sListenerDesc = null;
    private static volatile Object sListenerProxy = null;
    private static volatile Binder sListenerBinder = null;
    private static volatile Parcelable.Creator<?> sEventCreator = null;
    private static volatile Method sEvtType = null;
    private static volatile Method sEvtPropVal = null;
    private static volatile Method sValPropId = null;
    private static volatile Method sValGet = null;
    private static volatile Method sCreateSub = null;     // CarSubscriptionOption / Subscription static builder (Android 14+)
    private static volatile Class<?> sSubCls = null;
    private static volatile int sTxOnEventCode = IBinder.FIRST_CALL_TRANSACTION;

    private static final ConcurrentHashMap<Integer, String> ID_TO_NAME = new ConcurrentHashMap<Integer, String>();
    private static final ConcurrentHashMap<String, Integer> NAME_TO_ID = new ConcurrentHashMap<String, Integer>();
    private static final ConcurrentHashMap<Integer, Boolean> SUBSCRIBED = new ConcurrentHashMap<Integer, Boolean>();
    private static final ConcurrentHashMap<Integer, Boolean> DENIED = new ConcurrentHashMap<Integer, Boolean>();
    private static final ConcurrentHashMap<Integer, Float> PROP_RATES = new ConcurrentHashMap<Integer, Float>();

    private static volatile long sEventCount = 0L;
    private static volatile long sTxCount = 0L;
    private static volatile int sLastTxCode = 0;
    private static volatile long sLastEventAt = 0L;
    private static volatile String sLastEventName = "";
    private static volatile String sLastErr = "";
    private static volatile String sLastEventErr = "";
    private static volatile long sLastInitAt = 0L;
    private static final long INIT_RETRY_MS = 20000L;

    private static final Object INIT_LOCK = new Object();
    private static final Object REG_LOCK = new Object();

    private CarEventBridge() {
    }

    public static boolean isActive() {
        return sActive;
    }

    public static int subscribedCount() {
        return SUBSCRIBED.size();
    }

    public static int deniedCount() {
        return DENIED.size();
    }

    public static long eventCount() {
        return sEventCount;
    }

    public static long txCount() {
        return sTxCount;
    }

    public static int lastTxCode() {
        return sLastTxCode;
    }

    public static long lastEventAt() {
        return sLastEventAt;
    }

    public static String lastEventName() {
        return sLastEventName == null ? "" : sLastEventName;
    }

    public static String lastErr() {
        if (sLastEventErr != null && sLastEventErr.length() > 0) {
            return sLastEventErr;
        }
        return sLastErr == null ? "" : sLastErr;
    }

    public static String subscribedSummary() {
        if (SUBSCRIBED.isEmpty()) return "";
        List<String> names = new ArrayList<String>();
        for (Integer id : SUBSCRIBED.keySet()) {
            String n = ID_TO_NAME.get(id);
            if (n != null && n.length() > 0) names.add(n);
        }
        Collections.sort(names);
        StringBuilder sb = new StringBuilder(144);
        for (int i = 0; i < names.size(); i++) {
            String n = names.get(i);
            if (sb.length() > 0) {
                if (sb.length() + n.length() + 1 > 136) {
                    sb.append(",...");
                    break;
                }
                sb.append(',');
            }
            sb.append(n);
        }
        return sb.toString();
    }

    private static void seedFallbackIds() {
        // 已实车验证的小鹏 P7 私有属性 ID（取自 carprobe.jar cp.Core 表）
        seedOne("BCM_LTURNLAMP_ST", 0x21401c17);
        seedOne("BCM_RTURNLAMP_ST", 0x21401c18);
        seedOne("BCM_DOOR", 0x21411c19);
        seedOne("BCM_TRUNKAJAR", 0x21401c0a);
        seedOne("BCM_BONNET", 0x21401c29);
        seedOne("VCU_CURRENT_GEARLEV", 0x21401205);
        seedOne("VCU_BRKPEDAL_ST", 0x21401217);
        seedOne("VCU_ACCPEDAL_SIG", 0x21401218);
        seedOne("VCU_BMS_SOCDISP", 0x21401202);
        seedOne("VCU_CHARGE_STATUS", 0x21401229);
        seedOne("VCU_CHARGE_GUN_STATUS", 0x21401228);
        // 标准 AAOS 兜底属性 ID
        seedOne("TURN_SIGNAL_STATE", 0x11400408);
        seedOne("HAZARD_LIGHTS_STATE", 0x11400f03);
        seedOne("HAZARD_LIGHTS_SWITCH", 0x11400f13);
    }

    private static boolean isOptionalFallbackId(int propId) {
        return propId == 0x11400408 || propId == 0x11400f03 || propId == 0x11400f13;
    }

    private static void seedOne(String name, int propId) {
        if (name == null || name.length() == 0) return;
        ID_TO_NAME.putIfAbsent(Integer.valueOf(propId), name);
        NAME_TO_ID.putIfAbsent(name, Integer.valueOf(propId));
    }

    /** 是否属于需要事件监听的关键属性。 */
    public static boolean isWatchedProperty(String name) {
        if (name == null || name.length() == 0) return false;
        // Turn & hazard
        if ("BCM_LTURNLAMP_ST".equals(name)
                || "BCM_RTURNLAMP_ST".equals(name)
                || "TURN_SIGNAL_STATE".equals(name)
                || "BCM_HAZARD_LIGHT_ST".equals(name)
                || "BCM_HAZARD_SW".equals(name)
                || "BCM_HAZARD_LAMP_ST".equals(name)
                || "BCM_WARNING_LAMP_ST".equals(name)
                || "BCM_EMERGENCY_LIGHT".equals(name)
                || "BCM_EMERGENCY_LIGHT_ST".equals(name)
                || "BCM_DOUBLE_FLASH".equals(name)
                || "HAZARD_LIGHTS_STATE".equals(name)
                || "HAZARD_LIGHTS_SWITCH".equals(name)
                || WATCH_BCM_RE.matcher(name).matches()) {
            return true;
        }
        // Lamps & brake
        if ("BCM_LOW_BEAM".equals(name)
                || "BCM_FRONT_LIGHT_GROUP_MODE".equals(name)
                || "FOG_LIGHTS_SWITCH_XP".equals(name)
                || "VCU_BRKPEDAL_ST".equals(name)
                || "VCU_BRAKE_SIG".equals(name)) {
            return true;
        }
        // Doors & windows & gear & core VCU signals
        if ("BCM_DOOR".equals(name)
                || "BCM_TRUNKAJAR".equals(name)
                || "BCM_BONNET".equals(name)
                || "BCM_WIN_POS".equals(name)
                || "VCU_CURRENT_GEARLEV".equals(name)
                || "VCU_ACCPEDAL_SIG".equals(name)
                || "VCU_BMS_SOCDISP".equals(name)
                || "VCU_CHARGE_STATUS".equals(name)
                || "VCU_CHARGE_GUN_STATUS".equals(name)) {
            return true;
        }
        // ADAS / E-version NGP
        if ("SCU_XPILOT_ST".equals(name)
                || "SCU_ACC_ST".equals(name)
                || "SCU_NGP_ST".equals(name)
                || "SCU_XNGP_ST".equals(name)
                || "SCU_HNGP_ST".equals(name)
                || "SCU_CNGP_ST".equals(name)
                || "SCU_LCC_SW".equals(name)
                || "SCU_PILOT_ST".equals(name)
                || "SCU_NGP_STATE".equals(name)
                || "CDU_NGP_ST".equals(name)
                || "XPILOT_NGP".equals(name)
                || "NGP_STATUS".equals(name)
                || WATCH_SCU_RE.matcher(name).matches()) {
            return true;
        }
        return false;
    }

    /** 启动原生事件监听（幂等，在后台守护线程初始化与注册）。 */
    public static void start(AdbClient adb) {
        sAdb = adb;
        seedFallbackIds();
        if (sRunning) return;
        sRunning = true;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!ensureApi()) {
                        return;
                    }
                    registerAllKnown();
                } catch (Throwable th) {
                    sLastErr = shortMsg(th);
                    Log.w(TAG, "CarEventBridge start failed: " + sLastErr);
                }
            }
        }, "p7-car-event-init");
        t.setDaemon(true);
        t.start();
    }

    /** 接收 AdbClient 解析/list_properties 发现的属性 ID 表，增量订阅新目标属性。 */
    public static void syncPropertyIds(Map<String, String> propHexId) {
        if (propHexId == null || propHexId.isEmpty()) return;
        boolean added = false;
        for (Map.Entry<String, String> e : propHexId.entrySet()) {
            String name = e.getKey();
            if (!isWatchedProperty(name)) continue;
            Integer id = parseHexId(e.getValue());
            if (id == null) continue;
            String prev = ID_TO_NAME.put(id, name);
            NAME_TO_ID.put(name, id);
            if (prev == null || !SUBSCRIBED.containsKey(id)) {
                if (!DENIED.containsKey(id)) {
                    added = true;
                }
            }
        }
        if (!sRunning || !added) return;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!ensureApi()) return;
                    registerAllKnown();
                } catch (Throwable th) {
                    sLastErr = shortMsg(th);
                }
            }
        }, "p7-car-event-sync");
        t.setDaemon(true);
        t.start();
    }

    /** 停止并注销全部已订阅监听。 */
    public static void stop() {
        sRunning = false;
        sActive = false;
        Object api = sPropApi;
        Method unreg = sUnreg;
        Object proxy = sListenerProxy;
        if (api != null && unreg != null && proxy != null) {
            List<Integer> ids = new ArrayList<Integer>(SUBSCRIBED.keySet());
            for (int i = 0; i < ids.size(); i++) {
                try {
                    unreg.invoke(api, ids.get(i), proxy);
                } catch (Throwable ignored) {
                }
            }
        }
        SUBSCRIBED.clear();
        DENIED.clear();
        sPropApi = null;
        sListenerProxy = null;
        sListenerBinder = null;
        sAdb = null;
    }

    private static boolean ensureApi() {
        if (sPropApi != null && sListenerProxy != null && (sRegSingle != null || sRegList != null)) {
            return true;
        }
        synchronized (INIT_LOCK) {
            if (sPropApi != null && sListenerProxy != null && (sRegSingle != null || sRegList != null)) {
                return true;
            }
            long now = System.currentTimeMillis();
            if (sLastInitAt > 0L && (now - sLastInitAt) < INIT_RETRY_MS) {
                return false;
            }
            sLastInitAt = now;
            try {
                ClassLoader cl = CarEventBridge.class.getClassLoader();
                Class<?> smCls;
                try {
                    smCls = Class.forName("android.os.ServiceManager");
                } catch (ClassNotFoundException e) {
                    smCls = Class.forName("android.os.ServiceManager", false, null);
                }
                Object carBinderObj = smCls.getMethod("getService", String.class).invoke(null, "car_service");
                if (!(carBinderObj instanceof IBinder)) {
                    sLastErr = "car_service binder=null";
                    return false;
                }
                Class<?> icarCls = Class.forName("android.car.ICar", false, cl);
                Class<?> icarStub = Class.forName("android.car.ICar$Stub", false, cl);
                Object icar = icarStub.getMethod("asInterface", IBinder.class).invoke(null, (IBinder) carBinderObj);
                Object propBinderObj = icarCls.getMethod("getCarService", String.class).invoke(icar, "property");
                if (!(propBinderObj instanceof IBinder)) {
                    sLastErr = "property binder=null";
                    return false;
                }
                IBinder propBinder = (IBinder) propBinderObj;
                String desc = propBinder.getInterfaceDescriptor();
                if (desc == null || desc.length() == 0) {
                    sLastErr = "property descriptor empty";
                    return false;
                }
                Class<?> propCls = Class.forName(desc, false, cl);
                Class<?> propStub = Class.forName(desc + "$Stub", false, cl);
                Object api = propStub.getMethod("asInterface", IBinder.class).invoke(null, propBinder);

                // Resolve ICarPropertyEventListener
                Class<?> listenerCls = loadListenerClass(desc, cl);
                if (listenerCls == null) {
                    sLastErr = "ICarPropertyEventListener missing";
                    return false;
                }
                String listenerDesc = listenerCls.getName();
                int txCode = IBinder.FIRST_CALL_TRANSACTION;
                try {
                    Class<?> listenerStub = Class.forName(listenerDesc + "$Stub", false, cl);
                    java.lang.reflect.Field fTx = listenerStub.getDeclaredField("TRANSACTION_onEvent");
                    fTx.setAccessible(true);
                    int reflected = fTx.getInt(null);
                    if (reflected >= IBinder.FIRST_CALL_TRANSACTION) {
                        txCode = reflected;
                    }
                } catch (Throwable ignored) {
                }
                sTxOnEventCode = txCode;

                // Resolve CarPropertyEvent & its CREATOR + getters
                Class<?> evtCls = loadEventClass(desc, cl);
                if (evtCls == null) {
                    sLastErr = "CarPropertyEvent missing";
                    return false;
                }
                Object creatorObj = evtCls.getField("CREATOR").get(null);
                if (!(creatorObj instanceof Parcelable.Creator<?>)) {
                    sLastErr = "CarPropertyEvent.CREATOR invalid";
                    return false;
                }
                Parcelable.Creator<?> creator = (Parcelable.Creator<?>) creatorObj;
                Method mEvtType = evtCls.getMethod("getEventType");
                Method mEvtPropVal = evtCls.getMethod("getCarPropertyValue");

                // Discover registerListener / unregisterListener signatures
                Method regSingle = null;
                Method regList = null;
                Method unreg = null;
                Class<?> subCls = null;
                for (Method m : propCls.getMethods()) {
                    String mn = m.getName();
                    Class<?>[] pts = m.getParameterTypes();
                    if ("registerListener".equals(mn)) {
                        if (pts.length == 3 && pts[0] == int.class && pts[1] == float.class
                                && pts[2].isAssignableFrom(listenerCls)) {
                            regSingle = m;
                        } else if (pts.length == 2 && List.class.isAssignableFrom(pts[0])
                                && pts[1].isAssignableFrom(listenerCls)) {
                            regList = m;
                        }
                    } else if ("unregisterListener".equals(mn)) {
                        if (pts.length == 2 && pts[0] == int.class && pts[1].isAssignableFrom(listenerCls)) {
                            unreg = m;
                        }
                    }
                }
                if (regSingle == null && regList == null) {
                    sLastErr = "registerListener method not found on " + desc;
                    return false;
                }
                if (regList != null) {
                    subCls = tryLoadClass(cl,
                            "android.car.hardware.property.CarSubscription",
                            "android.car.hardware.property.Subscription");
                }

                // Build raw Binder listener to receive Parcel transaction directly
                final String finalListenerDesc = listenerDesc;
                final Parcelable.Creator<?> finalCreator = creator;
                final int finalTxCode = txCode;
                Binder binder = new Binder() {
                    @Override
                    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
                        if (code == INTERFACE_TRANSACTION) {
                            if (reply != null) reply.writeString(finalListenerDesc);
                            return true;
                        }
                        sLastTxCode = code;
                        if (code == finalTxCode || code == IBinder.FIRST_CALL_TRANSACTION) {
                            sTxCount++;
                            try {
                                data.enforceInterface(finalListenerDesc);
                                List<?> events = data.createTypedArrayList(finalCreator);
                                handleEventList(events);
                                return true;
                            } catch (Throwable th) {
                                sLastEventErr = "onTransact:" + shortMsg(th);
                                return false;
                            }
                        }
                        try {
                            return super.onTransact(code, data, reply, flags);
                        } catch (Throwable th) {
                            return false;
                        }
                    }
                };
                binder.attachInterface(null, finalListenerDesc);

                final Binder finalBinder = binder;
                Object proxy = Proxy.newProxyInstance(cl, new Class<?>[]{listenerCls}, new InvocationHandler() {
                    @Override
                    public Object invoke(Object self, Method method, Object[] args) {
                        String mn = method.getName();
                        if ("asBinder".equals(mn)) {
                            return finalBinder;
                        }
                        if ("onEvent".equals(mn) && args != null && args.length > 0 && args[0] instanceof List) {
                            handleEventList((List<?>) args[0]);
                            return null;
                        }
                        if ("hashCode".equals(mn)) {
                            return Integer.valueOf(System.identityHashCode(self));
                        }
                        if ("equals".equals(mn)) {
                            return Boolean.valueOf(args != null && args.length > 0 && args[0] == self);
                        }
                        if ("toString".equals(mn)) {
                            return "P7CarEventListenerProxy";
                        }
                        return null;
                    }
                });

                sPropApi = api;
                sPropDesc = desc;
                sRegSingle = regSingle;
                sRegList = regList;
                sUnreg = unreg;
                sListenerCls = listenerCls;
                sListenerDesc = listenerDesc;
                sListenerBinder = binder;
                sListenerProxy = proxy;
                sEventCreator = creator;
                sEvtType = mEvtType;
                sEvtPropVal = mEvtPropVal;
                sSubCls = subCls;
                sActive = true;
                sLastErr = "";
                sLastEventErr = "";
                // Best-effort: inspect property configs to pick continuous sample rates
                loadSampleRates(propCls, api);
                Log.i(TAG, "CarEventBridge ready desc=" + desc
                        + " txCode=" + txCode
                        + " single=" + (regSingle != null) + " list=" + (regList != null));
                return true;
            } catch (Throwable th) {
                sLastErr = shortMsg(th);
                sActive = false;
                Log.w(TAG, "CarEventBridge init failed: " + sLastErr);
                return false;
            }
        }
    }

    private static Class<?> loadListenerClass(String propDesc, ClassLoader cl) {
        String pkg = pkgOf(propDesc);
        return tryLoadClass(cl,
                "android.car.hardware.property.ICarPropertyEventListener",
                pkg != null ? (pkg + ".ICarPropertyEventListener") : null);
    }

    private static Class<?> loadEventClass(String propDesc, ClassLoader cl) {
        String pkg = pkgOf(propDesc);
        return tryLoadClass(cl,
                "android.car.hardware.property.CarPropertyEvent",
                pkg != null ? (pkg + ".CarPropertyEvent") : null);
    }

    private static Class<?> tryLoadClass(ClassLoader cl, String... names) {
        for (String name : names) {
            if (name == null || name.length() == 0) continue;
            try {
                return Class.forName(name, false, cl);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static String pkgOf(String fqcn) {
        if (fqcn == null) return null;
        int dot = fqcn.lastIndexOf('.');
        return dot > 0 ? fqcn.substring(0, dot) : null;
    }

    private static void registerAllKnown() {
        Object api = sPropApi;
        Object proxy = sListenerProxy;
        if (api == null || proxy == null) return;
        synchronized (REG_LOCK) {
            List<Integer> ids = new ArrayList<Integer>(ID_TO_NAME.keySet());
            for (int i = 0; i < ids.size(); i++) {
                Integer id = ids.get(i);
                if (id == null || SUBSCRIBED.containsKey(id) || DENIED.containsKey(id)) {
                    continue;
                }
                registerOne(api, proxy, id.intValue());
            }
        }
    }

    private static void loadSampleRates(Class<?> propCls, Object api) {
        try {
            Method gpl = propCls.getMethod("getPropertyList");
            Object listObj = gpl.invoke(api);
            if (!(listObj instanceof List)) return;
            List<?> list = (List<?>) listObj;
            Method mId = null, mMode = null, mMinRate = null;
            for (int i = 0; i < list.size(); i++) {
                Object cfg = list.get(i);
                if (cfg == null) continue;
                if (mId == null) {
                    mId = cfg.getClass().getMethod("getPropertyId");
                    try { mMode = cfg.getClass().getMethod("getChangeMode"); } catch (Throwable ignored) { }
                    try { mMinRate = cfg.getClass().getMethod("getMinSampleRate"); } catch (Throwable ignored) { }
                }
                Object idObj = mId.invoke(cfg);
                if (!(idObj instanceof Number)) continue;
                int pid = ((Number) idObj).intValue();
                int mode = 1;
                if (mMode != null) {
                    Object modeObj = mMode.invoke(cfg);
                    if (modeObj instanceof Number) mode = ((Number) modeObj).intValue();
                }
                float rate = 0f;
                if (mode == 2) {
                    float minRate = 1f;
                    if (mMinRate != null) {
                        Object mrObj = mMinRate.invoke(cfg);
                        if (mrObj instanceof Number) minRate = ((Number) mrObj).floatValue();
                    }
                    rate = Math.max(1f, Math.min(5f, minRate > 0f ? minRate : 1f));
                }
                PROP_RATES.put(Integer.valueOf(pid), Float.valueOf(rate));
            }
        } catch (Throwable ignored) {
        }
    }

    private static void registerOne(Object api, Object proxy, int propId) {
        float rate = 0f;
        Float cfgRate = PROP_RATES.get(Integer.valueOf(propId));
        if (cfgRate != null) rate = cfgRate.floatValue();
        try {
            if (sRegSingle != null) {
                sRegSingle.invoke(api, Integer.valueOf(propId), Float.valueOf(rate), proxy);
                SUBSCRIBED.put(Integer.valueOf(propId), Boolean.TRUE);
                return;
            }
            if (sRegList != null && sSubCls != null) {
                Object sub = sSubCls.getDeclaredConstructor().newInstance();
                try {
                    sSubCls.getField("propertyId").setInt(sub, propId);
                } catch (Throwable ignored) {
                }
                try {
                    sSubCls.getField("updateRateHz").setFloat(sub, rate);
                } catch (Throwable ignored) {
                }
                sRegList.invoke(api, Collections.singletonList(sub), proxy);
                SUBSCRIBED.put(Integer.valueOf(propId), Boolean.TRUE);
            }
        } catch (Throwable th) {
            Throwable cause = (th.getCause() != null) ? th.getCause() : th;
            String msg = shortMsg(cause);
            String lower = msg.toLowerCase(Locale.US);
            if (cause instanceof SecurityException || lower.contains("security") || lower.contains("permission")) {
                DENIED.put(Integer.valueOf(propId), Boolean.TRUE);
            }
            if (!isOptionalFallbackId(propId) || SUBSCRIBED.isEmpty()) {
                sLastErr = ID_TO_NAME.get(Integer.valueOf(propId)) + ":" + msg;
            }
        }
    }

    private static void handleEventList(List<?> events) {
        if (events == null || events.isEmpty()) return;
        for (int i = 0; i < events.size(); i++) {
            Object evt = events.get(i);
            if (evt == null) continue;
            try {
                if (sEvtType != null) {
                    Object typeObj = sEvtType.invoke(evt);
                    if (typeObj instanceof Number && ((Number) typeObj).intValue() != PROPERTY_EVENT_PROPERTY_CHANGE) {
                        continue;
                    }
                }
                Object cpv = sEvtPropVal != null ? sEvtPropVal.invoke(evt) : null;
                if (cpv == null) continue;
                if (sValPropId == null) {
                    sValPropId = cpv.getClass().getMethod("getPropertyId");
                }
                if (sValGet == null) {
                    sValGet = cpv.getClass().getMethod("getValue");
                }
                Object idObj = sValPropId.invoke(cpv);
                if (!(idObj instanceof Number)) continue;
                int propId = ((Number) idObj).intValue();
                Object val = sValGet.invoke(cpv);
                dispatchEvent(propId, val);
            } catch (Throwable th) {
                sLastEventErr = "dispatch:" + shortMsg(th);
            }
        }
    }

    private static void dispatchEvent(int propId, Object value) {
        String name = ID_TO_NAME.get(Integer.valueOf(propId));
        if (name == null || name.length() == 0) return;
        sEventCount++;
        sLastEventAt = System.currentTimeMillis();
        sLastEventName = name;
        AdbClient adb = sAdb;
        if (adb != null) {
            try {
                adb.onNativePropertyEvent(name, value, sLastEventAt);
            } catch (Throwable th) {
                sLastEventErr = "cb:" + shortMsg(th);
            }
        }
    }

    private static Integer parseHexId(String s) {
        if (s == null) return null;
        String t = s.trim();
        try {
            if (t.startsWith("0x") || t.startsWith("0X")) {
                return Integer.valueOf((int) Long.parseLong(t.substring(2), 16));
            }
            return Integer.valueOf((int) Long.parseLong(t));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String shortMsg(Throwable t) {
        if (t == null) return "null";
        String m = t.getMessage();
        return (m == null || m.length() == 0) ? t.getClass().getSimpleName() : m;
    }
}
