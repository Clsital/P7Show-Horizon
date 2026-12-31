package cp;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shell-UID binder reflection client for Android CarProperty service.
 * Uses the exact proven connection path from the head-unit carprobe agent,
 * plus native ICarPropertyEventListener registration and config inspection.
 */
public final class AndroidCarClient {

    public static final class Reading {
        public final Object value;
        public final long timestamp;
        public final int status;

        public Reading(Object value, long timestamp, int status) {
            this.value = value;
            this.timestamp = timestamp;
            this.status = status;
        }
    }

    public interface EventCallback {
        void onPropertyEvent(int propId, Object value, long timestamp, int status);
    }

    private ClassLoader loader;
    private Object propBinder;
    private Method mIsBinderAlive;
    private Object propApi;
    private Class<?> propCls;
    private String propDesc;
    private Method mGetProperty;
    private Method mGetValue;
    private Method mGetTimestamp;
    private Method mGetStatus;

    private Method mRegSingle;
    private Method mRegList;
    private Method mUnreg;
    private Class<?> listenerCls;
    private String listenerDesc;
    private Class<?> subCls;
    private Object listenerProxy;
    private Binder listenerBinder;
    private Method mEvtType;
    private Method mEvtPropVal;
    private Method mValPropId;
    private Method mValGet;
    private Method mValTs;
    private Method mValSt;
    private int txOnEventCode = IBinder.FIRST_CALL_TRANSACTION;

    private volatile EventCallback callback;
    private final Map<Integer, String> idToKey = new ConcurrentHashMap<Integer, String>();
    private final Set<Integer> subscribedIds = ConcurrentHashMap.newKeySet();
    private final Set<Integer> deniedIds = ConcurrentHashMap.newKeySet();
    private final Set<Integer> eventSeenIds = ConcurrentHashMap.newKeySet();

    private final Object connLock = new Object();
    private volatile long evCnt = 0L;
    private volatile long evTx = 0L;
    private volatile long evAt = 0L;
    private volatile String evKey = "";
    private volatile String evName = "";
    private volatile String evErr = "";
    private volatile String lastConnectErr = "";

    private static final int PROPERTY_EVENT_PROPERTY_CHANGE = 0;

    public boolean ensureConnected() {
        synchronized (connLock) {
            try {
                if (propApi != null && propBinder != null && mIsBinderAlive != null) {
                    Object alive = mIsBinderAlive.invoke(propBinder);
                    if (Boolean.TRUE.equals(alive)) {
                        return true;
                    }
                }
            } catch (Throwable ignored) {
            }
            resetConnection();
            return connect();
        }
    }

    private void resetConnection() {
        synchronized (connLock) {
            propBinder = null;
            propApi = null;
            propCls = null;
            mGetProperty = null;
            mRegSingle = null;
            mRegList = null;
            mUnreg = null;
            listenerProxy = null;
            listenerBinder = null;
            subscribedIds.clear();
            deniedIds.clear();
        }
    }

    private boolean connect() {
        try {
            ClassLoader cl = AndroidCarClient.class.getClassLoader();
            Class<?> smCls;
            try {
                smCls = Class.forName("android.os.ServiceManager");
            } catch (ClassNotFoundException e) {
                smCls = Class.forName("android.os.ServiceManager", false, null);
            }
            Object carBinderObj = smCls.getMethod("getService", String.class).invoke(null, "car_service");
            if (!(carBinderObj instanceof IBinder)) {
                lastConnectErr = "car_service_unavailable";
                return false;
            }
            Class<?> icarStub = Class.forName("android.car.ICar$Stub", false, cl);
            Class<?> icarCls = Class.forName("android.car.ICar", false, cl);
            Object icar = icarStub.getMethod("asInterface", IBinder.class).invoke(null, (IBinder) carBinderObj);
            if (icar == null) {
                lastConnectErr = "car_service_null_iface";
                return false;
            }
            Object propBinderObj = icarCls.getMethod("getCarService", String.class).invoke(icar, "property");
            if (!(propBinderObj instanceof IBinder)) {
                lastConnectErr = "property_service_unavailable";
                return false;
            }
            IBinder pb = (IBinder) propBinderObj;
            String desc = pb.getInterfaceDescriptor();
            if (!"android.car.hardware.property.ICarProperty".equals(desc)
                    && !"android.car.ICarProperty".equals(desc)) {
                lastConnectErr = "unsupported_property_interface:" + desc;
                return false;
            }
            Class<?> pStub = Class.forName(desc + "$Stub", false, cl);
            Class<?> pCls = Class.forName(desc, false, cl);
            Object api = pStub.getMethod("asInterface", IBinder.class).invoke(null, pb);
            if (api == null) {
                lastConnectErr = "property_stub_null";
                return false;
            }
            Method getProp = pCls.getMethod("getProperty", int.class, int.class);
            Class<?> cpvCls = Class.forName("android.car.hardware.CarPropertyValue", false, cl);
            Method gVal = cpvCls.getMethod("getValue");
            Method gTs = cpvCls.getMethod("getTimestamp");
            Method gSt = cpvCls.getMethod("getStatus");
            Method alive = IBinder.class.getMethod("isBinderAlive");

            this.loader = cl;
            this.propBinder = pb;
            this.mIsBinderAlive = alive;
            this.propApi = api;
            this.propCls = pCls;
            this.propDesc = desc;
            this.mGetProperty = getProp;
            this.mGetValue = gVal;
            this.mGetTimestamp = gTs;
            this.mGetStatus = gSt;
            this.lastConnectErr = "";
            return true;
        } catch (Throwable t) {
            lastConnectErr = shortErr(t);
            return false;
        }
    }

    public boolean isDeadError(Throwable t) {
        Throwable cur = t;
        while (cur != null) {
            String name = cur.getClass().getName();
            if ("android.os.DeadObjectException".equals(name)
                    || "android.os.DeadSystemException".equals(name)) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    public String lastConnectErr() {
        return lastConnectErr == null ? "" : lastConnectErr;
    }

    public void inspectPropertyConfigs(Collection<PropSpec> specs) {
        if (specs == null || specs.isEmpty() || !ensureConnected()) return;
        Map<Integer, List<PropSpec>> byId = new LinkedHashMap<Integer, List<PropSpec>>();
        for (PropSpec spec : specs) {
            if (spec == null) continue;
            List<PropSpec> list = byId.get(Integer.valueOf(spec.propId));
            if (list == null) {
                list = new ArrayList<PropSpec>(1);
                byId.put(Integer.valueOf(spec.propId), list);
            }
            list.add(spec);
        }
        try {
            Method gpl = propCls.getMethod("getPropertyList");
            Object listObj = gpl.invoke(propApi);
            if (!(listObj instanceof List<?>)) return;
            List<?> list = (List<?>) listObj;
            Method mId = null, mAreaIds = null, mMode = null, mMinRate = null;
            for (int i = 0; i < list.size(); i++) {
                Object cfg = list.get(i);
                if (cfg == null) continue;
                if (mId == null) {
                    Class<?> c = cfg.getClass();
                    mId = c.getMethod("getPropertyId");
                    try { mAreaIds = c.getMethod("getAreaIds"); } catch (Throwable ignored) { }
                    try { mMode = c.getMethod("getChangeMode"); } catch (Throwable ignored) { }
                    try { mMinRate = c.getMethod("getMinSampleRate"); } catch (Throwable ignored) { }
                }
                Object idObj = mId.invoke(cfg);
                if (!(idObj instanceof Number)) continue;
                List<PropSpec> matched = byId.get(Integer.valueOf(((Number) idObj).intValue()));
                if (matched == null) continue;

                int area = -1;
                if (mAreaIds != null) {
                    try {
                        Object ao = mAreaIds.invoke(cfg);
                        if (ao instanceof int[]) {
                            int[] aa = (int[]) ao;
                            if (aa.length > 0) area = aa[0];
                        }
                    } catch (Throwable ignored) { }
                }
                int mode = -1;
                if (mMode != null) {
                    try {
                        Object mo = mMode.invoke(cfg);
                        if (mo instanceof Number) mode = ((Number) mo).intValue();
                    } catch (Throwable ignored) { }
                }
                float rate = 0f;
                if (mode == 2) {
                    float minRate = 1f;
                    if (mMinRate != null) {
                        try {
                            Object mr = mMinRate.invoke(cfg);
                            if (mr instanceof Number) minRate = ((Number) mr).floatValue();
                        } catch (Throwable ignored) { }
                    }
                    rate = Math.max(1f, Math.min(5f, minRate > 0f ? minRate : 1f));
                }

                for (PropSpec spec : matched) {
                    if (area >= 0 && spec.areaId == 0) spec.areaId = area;
                    if (mode >= 0) spec.changeMode = mode;
                    spec.sampleRate = rate;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private boolean ensureListenerReady() {
        synchronized (connLock) {
            if (listenerProxy != null && (mRegSingle != null || mRegList != null)) {
                return true;
            }
            if (!ensureConnected()) return false;
            return initListenerLocked();
        }
    }

    private boolean initListenerLocked() {
        try {
            String pkg = pkgOf(propDesc);
            Class<?> lCls = tryLoad(loader,
                    "android.car.hardware.property.ICarPropertyEventListener",
                    pkg != null ? (pkg + ".ICarPropertyEventListener") : null);
            if (lCls == null) {
                evErr = "ICarPropertyEventListener_missing";
                return false;
            }
            String lDesc = lCls.getName();
            int txCode = IBinder.FIRST_CALL_TRANSACTION;
            try {
                Class<?> lStub = Class.forName(lDesc + "$Stub", false, loader);
                Field f = lStub.getDeclaredField("TRANSACTION_onEvent");
                f.setAccessible(true);
                int reflected = f.getInt(null);
                if (reflected >= IBinder.FIRST_CALL_TRANSACTION) {
                    txCode = reflected;
                }
            } catch (Throwable ignored) {
            }

            Class<?> evtCls = tryLoad(loader,
                    "android.car.hardware.property.CarPropertyEvent",
                    pkg != null ? (pkg + ".CarPropertyEvent") : null);
            if (evtCls == null) {
                evErr = "CarPropertyEvent_missing";
                return false;
            }
            Object creatorObj = evtCls.getField("CREATOR").get(null);
            if (!(creatorObj instanceof Parcelable.Creator<?>)) {
                evErr = "CarPropertyEvent_CREATOR_invalid";
                return false;
            }
            final Parcelable.Creator<?> creator = (Parcelable.Creator<?>) creatorObj;
            Method evtType = evtCls.getMethod("getEventType");
            Method evtPropVal = evtCls.getMethod("getCarPropertyValue");

            Method regSingle = null;
            Method regList = null;
            Method unreg = null;
            for (Method m : propCls.getMethods()) {
                String mn = m.getName();
                Class<?>[] pts = m.getParameterTypes();
                if ("registerListener".equals(mn)) {
                    if (pts.length == 3 && pts[0] == int.class && pts[1] == float.class
                            && pts[2].isAssignableFrom(lCls)) {
                        regSingle = m;
                    } else if (pts.length == 2 && List.class.isAssignableFrom(pts[0])
                            && pts[1].isAssignableFrom(lCls)) {
                        regList = m;
                    }
                } else if ("unregisterListener".equals(mn)) {
                    if (pts.length == 2 && pts[0] == int.class && pts[1].isAssignableFrom(lCls)) {
                        unreg = m;
                    }
                }
            }
            if (regSingle == null && regList == null) {
                evErr = "registerListener_not_found";
                return false;
            }
            Class<?> sCls = null;
            if (regList != null) {
                sCls = tryLoad(loader,
                        "android.car.hardware.property.CarSubscription",
                        "android.car.hardware.property.Subscription");
            }

            final String finalDesc = lDesc;
            final int finalTx = txCode;
            Binder binder = new Binder() {
                @Override
                protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
                    if (code == INTERFACE_TRANSACTION) {
                        if (reply != null) reply.writeString(finalDesc);
                        return true;
                    }
                    if (code == finalTx || code == IBinder.FIRST_CALL_TRANSACTION) {
                        evTx++;
                        try {
                            data.enforceInterface(finalDesc);
                            List<?> events = data.createTypedArrayList(creator);
                            handleEvents(events);
                            return true;
                        } catch (Throwable th) {
                            evErr = "onTransact:" + shortErr(th);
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
            binder.attachInterface(null, finalDesc);

            final Binder finalBinder = binder;
            Object proxy = Proxy.newProxyInstance(loader, new Class<?>[]{lCls}, new InvocationHandler() {
                @Override
                public Object invoke(Object self, Method method, Object[] args) {
                    String mn = method.getName();
                    if ("asBinder".equals(mn)) return finalBinder;
                    if ("onEvent".equals(mn) && args != null && args.length > 0 && args[0] instanceof List<?>) {
                        handleEvents((List<?>) args[0]);
                        return null;
                    }
                    if ("hashCode".equals(mn)) return Integer.valueOf(System.identityHashCode(self));
                    if ("equals".equals(mn)) return Boolean.valueOf(args != null && args.length > 0 && args[0] == self);
                    if ("toString".equals(mn)) return "P7ShellCarEventListener";
                    return null;
                }
            });

            this.listenerCls = lCls;
            this.listenerDesc = lDesc;
            this.txOnEventCode = txCode;
            this.mEvtType = evtType;
            this.mEvtPropVal = evtPropVal;
            this.mRegSingle = regSingle;
            this.mRegList = regList;
            this.mUnreg = unreg;
            this.subCls = sCls;
            this.listenerBinder = binder;
            this.listenerProxy = proxy;
            return true;
        } catch (Throwable t) {
            evErr = "listener_init:" + shortErr(t);
            return false;
        }
    }

    public int registerListeners(Collection<PropSpec> specs, EventCallback cb) {
        synchronized (connLock) {
            if (cb != null) this.callback = cb;
            if (specs == null || specs.isEmpty()) return subscribedIds.size();
            if (!ensureListenerReady()) return subscribedIds.size();
            return registerListenersLocked(specs);
        }
    }

    private int registerListenersLocked(Collection<PropSpec> specs) {
        String firstErr = "";
        int added = 0;
        for (PropSpec spec : specs) {
            if (spec == null) continue;
            Integer idObj = Integer.valueOf(spec.propId);
            idToKey.put(idObj, spec.key);
            if (subscribedIds.contains(idObj) || deniedIds.contains(idObj)) continue;
            if (spec.changeMode == 0) continue; // STATIC property
            float rate = spec.sampleRate;
            try {
                if (mRegSingle != null) {
                    mRegSingle.invoke(propApi, idObj, Float.valueOf(rate), listenerProxy);
                    subscribedIds.add(idObj);
                    added++;
                } else if (mRegList != null && subCls != null) {
                    Object sub = subCls.getDeclaredConstructor().newInstance();
                    try { subCls.getField("propertyId").setInt(sub, spec.propId); } catch (Throwable ignored) { }
                    try { subCls.getField("updateRateHz").setFloat(sub, rate); } catch (Throwable ignored) { }
                    mRegList.invoke(propApi, Collections.singletonList(sub), listenerProxy);
                    subscribedIds.add(idObj);
                    added++;
                }
            } catch (Throwable th) {
                Throwable cause = th.getCause() != null ? th.getCause() : th;
                if (isDeadError(cause)) {
                    resetConnection();
                    break;
                }
                String msg = shortErr(cause);
                String lower = msg.toLowerCase(Locale.US);
                if (cause instanceof SecurityException || lower.contains("permission") || lower.contains("security")) {
                    deniedIds.add(idObj);
                }
                if (firstErr.length() == 0) {
                    firstErr = spec.key + ":" + msg;
                }
            }
        }
        if (subscribedIds.isEmpty() && firstErr.length() > 0) {
            evErr = firstErr;
        } else if (added > 0 && evCnt > 0) {
            evErr = "";
        }
        return subscribedIds.size();
    }

    private void handleEvents(List<?> events) {
        if (events == null || events.isEmpty()) return;
        for (int i = 0; i < events.size(); i++) {
            Object evt = events.get(i);
            if (evt == null) continue;
            try {
                if (mEvtType != null) {
                    Object tObj = mEvtType.invoke(evt);
                    if (tObj instanceof Number && ((Number) tObj).intValue() != PROPERTY_EVENT_PROPERTY_CHANGE) {
                        continue;
                    }
                }
                Object cpv = mEvtPropVal != null ? mEvtPropVal.invoke(evt) : null;
                if (cpv == null) continue;
                if (mValPropId == null) mValPropId = cpv.getClass().getMethod("getPropertyId");
                if (mValGet == null) mValGet = cpv.getClass().getMethod("getValue");
                if (mValTs == null) mValTs = cpv.getClass().getMethod("getTimestamp");
                if (mValSt == null) mValSt = cpv.getClass().getMethod("getStatus");

                Object idObj = mValPropId.invoke(cpv);
                if (!(idObj instanceof Number)) continue;
                int propId = ((Number) idObj).intValue();
                Object val = normalizeValue(mValGet.invoke(cpv));
                long ts = 0L;
                Object tsObj = mValTs.invoke(cpv);
                if (tsObj instanceof Number) ts = ((Number) tsObj).longValue();
                int st = 0;
                Object stObj = mValSt.invoke(cpv);
                if (stObj instanceof Number) st = ((Number) stObj).intValue();

                evCnt++;
                evAt = System.currentTimeMillis();
                eventSeenIds.add(Integer.valueOf(propId));
                String key = idToKey.get(Integer.valueOf(propId));
                if (key != null && key.length() > 0) {
                    evKey = key;
                    evName = key;
                } else {
                    evName = "0x" + Integer.toHexString(propId);
                }
                evErr = "";
                EventCallback cb = callback;
                if (cb != null) {
                    cb.onPropertyEvent(propId, val, ts, st);
                }
            } catch (Throwable th) {
                evErr = "dispatch:" + shortErr(th);
            }
        }
    }

    public Reading read(PropSpec spec) throws Exception {
        if (spec == null) return null;
        Object api;
        Method getProp;
        Method getVal;
        Method getTs;
        Method getSt;
        synchronized (connLock) {
            if (!ensureConnected()) {
                throw new IllegalStateException(lastConnectErr.length() > 0 ? lastConnectErr : "not_connected");
            }
            api = propApi;
            getProp = mGetProperty;
            getVal = mGetValue;
            getTs = mGetTimestamp;
            getSt = mGetStatus;
        }
        if (api == null || getProp == null || getVal == null || getTs == null || getSt == null) {
            throw new IllegalStateException("property_handle_null");
        }
        Object cpv = null;
        Exception firstEx = null;
        try {
            cpv = getProp.invoke(api, Integer.valueOf(spec.propId), Integer.valueOf(spec.areaId));
        } catch (Exception e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            if (isDeadError(cause)) {
                resetConnection();
                throw e;
            }
            firstEx = e;
        }
        if (cpv == null && spec.areaId != 0) {
            try {
                cpv = getProp.invoke(api, Integer.valueOf(spec.propId), Integer.valueOf(0));
                if (cpv != null) {
                    spec.areaId = 0;
                    firstEx = null;
                }
            } catch (Exception e2) {
                Throwable cause = e2.getCause() != null ? e2.getCause() : e2;
                if (isDeadError(cause)) {
                    resetConnection();
                    throw e2;
                }
                if (firstEx == null) firstEx = e2;
            }
        }
        if (cpv == null) {
            if (firstEx != null) throw firstEx;
            return null;
        }
        Object rawVal = getVal.invoke(cpv);
        Object tsObj = getTs.invoke(cpv);
        Object stObj = getSt.invoke(cpv);
        long ts = (tsObj instanceof Number) ? ((Number) tsObj).longValue() : 0L;
        int st = (stObj instanceof Number) ? ((Number) stObj).intValue() : 0;
        return new Reading(normalizeValue(rawVal), ts, st);
    }

    public static Object normalizeValue(Object v) {
        if (v == null) return null;
        if (v instanceof Integer[] ) {
            Integer[] arr = (Integer[]) v;
            int[] out = new int[arr.length];
            for (int i = 0; i < arr.length; i++) out[i] = arr[i] == null ? 0 : arr[i].intValue();
            return out;
        }
        if (v instanceof Float[]) {
            Float[] arr = (Float[]) v;
            float[] out = new float[arr.length];
            for (int i = 0; i < arr.length; i++) out[i] = arr[i] == null ? 0f : arr[i].floatValue();
            return out;
        }
        if (v instanceof Double[]) {
            Double[] arr = (Double[]) v;
            double[] out = new double[arr.length];
            for (int i = 0; i < arr.length; i++) out[i] = arr[i] == null ? 0.0 : arr[i].doubleValue();
            return out;
        }
        if (v instanceof Long[]) {
            Long[] arr = (Long[]) v;
            long[] out = new long[arr.length];
            for (int i = 0; i < arr.length; i++) out[i] = arr[i] == null ? 0L : arr[i].longValue();
            return out;
        }
        if (v instanceof Boolean) {
            return Integer.valueOf(((Boolean) v).booleanValue() ? 1 : 0);
        }
        return v;
    }

    public void close() {
        synchronized (connLock) {
            Object api = propApi;
            Method unreg = mUnreg;
            Object proxy = listenerProxy;
            if (api != null && unreg != null && proxy != null) {
                for (Integer id : new ArrayList<Integer>(subscribedIds)) {
                    try { unreg.invoke(api, id, proxy); } catch (Throwable ignored) { }
                }
            }
            resetConnection();
        }
    }

    public boolean hasEventSeen(int propId) { return eventSeenIds.contains(Integer.valueOf(propId)); }
    public int evSub() { return subscribedIds.size(); }
    public long evCnt() { return evCnt; }
    public long evTx() { return evTx; }
    public long evAt() { return evAt; }
    public String evKey() { return evKey == null ? "" : evKey; }
    public String evName() { return evName == null ? "" : evName; }
    public String evErr() { return evErr == null ? "" : evErr; }

    public String evList() {
        if (subscribedIds.isEmpty()) return "";
        List<String> names = new ArrayList<String>();
        for (Integer id : subscribedIds) {
            String k = idToKey.get(id);
            if (k != null && k.length() > 0) names.add(k);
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

    private static Class<?> tryLoad(ClassLoader cl, String... names) {
        for (String name : names) {
            if (name == null || name.length() == 0) continue;
            try { return Class.forName(name, false, cl); } catch (Throwable ignored) { }
        }
        return null;
    }

    private static String pkgOf(String fqcn) {
        if (fqcn == null) return null;
        int dot = fqcn.lastIndexOf('.');
        return dot > 0 ? fqcn.substring(0, dot) : null;
    }

    static String shortErr(Throwable t) {
        if (t == null) return "null";
        String m = t.getMessage();
        return (m == null || m.length() == 0) ? t.getClass().getSimpleName() : m;
    }
}
