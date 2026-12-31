package cp;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Shell-UID event-driven vehicle data probe agent for P7Show-Horizon.
 *
 * Dual-engine architecture:
 *  - Engine A: Native ICarPropertyEventListener (shell UID) pushing frames immediately on change.
 *  - Engine B: Fast change-detector watch (default 120ms) for high-priority properties not yet firing events.
 *  - Engine C: Periodic full verification sweep (default 2000ms) reconciling all properties and heartbeating.
 */
public final class Probe {

    public static final String AGENT_VER = "2.4.1-horizon";

    private static final class PropState {
        volatile Object value;
        volatile long ts;
        volatile int status;
        volatile long readAtMs;
        volatile int errCount;
        volatile boolean hasValue;
    }

    private static final class ClientSession {
        final Socket socket;
        final OutputStream out;
        volatile boolean alive = true;

        ClientSession(Socket socket) throws Exception {
            this.socket = socket;
            this.out = socket.getOutputStream();
        }

        synchronized boolean send(byte[] line) {
            if (!alive) return false;
            try {
                out.write(line);
                out.flush();
                return true;
            } catch (Exception e) {
                alive = false;
                close();
                return false;
            }
        }

        void close() {
            alive = false;
            try { socket.close(); } catch (Throwable ignored) { }
        }
    }

    private final int port;
    private final int verifyMs;
    private final int fastMs;
    private final String pidFile;
    private final String propsFile;
    private final String autoPropsFile;

    private final AndroidCarClient car = new AndroidCarClient();
    private final Map<String, PropSpec> specs = new LinkedHashMap<String, PropSpec>();
    private final Map<Integer, List<PropSpec>> idToSpecs = new LinkedHashMap<Integer, List<PropSpec>>();
    private final Map<String, PropState> states = new LinkedHashMap<String, PropState>();
    private final CopyOnWriteArrayList<ClientSession> sessions = new CopyOnWriteArrayList<ClientSession>();
    private final AtomicLong seq = new AtomicLong(0L);
    private final Object stateLock = new Object();

    private volatile boolean running = true;
    private volatile int discoveredCount = 0;
    private volatile long lastVerifyAt = 0L;
    private volatile long lastVerifyCostMs = 0L;
    private volatile long lastSpeedPushAt = 0L;
    private volatile long lastSlowPushAt = 0L;
    private volatile long fastOkCount = 0L;
    private volatile String lastFrameJson = "{}";
    private volatile ServerSocket serverSocket;

    public static void main(String[] args) {
        int port = 17666;
        int verifyMs = 2000;
        int fastMs = 120;
        String pidFile = null;
        String propsFile = null;
        String autoPropsFile = null;

        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if ("--port".equals(a) && i + 1 < args.length) {
                port = parseInt(args[++i], port);
            } else if (("--verify".equals(a) || "--period".equals(a)) && i + 1 < args.length) {
                verifyMs = Math.max(1000, parseInt(args[++i], verifyMs));
            } else if ("--fast".equals(a) && i + 1 < args.length) {
                fastMs = Math.max(50, Math.min(500, parseInt(args[++i], fastMs)));
            } else if ("--pid".equals(a) && i + 1 < args.length) {
                pidFile = args[++i];
            } else if ("--props".equals(a) && i + 1 < args.length) {
                propsFile = args[++i];
            } else if ("--auto-props".equals(a) && i + 1 < args.length) {
                autoPropsFile = args[++i];
            }
        }

        Probe probe = new Probe(port, verifyMs, fastMs, pidFile, propsFile, autoPropsFile);
        probe.run();
    }

    private Probe(int port, int verifyMs, int fastMs, String pidFile, String propsFile, String autoPropsFile) {
        this.port = port;
        this.verifyMs = verifyMs;
        this.fastMs = fastMs;
        this.pidFile = pidFile;
        this.propsFile = propsFile;
        this.autoPropsFile = autoPropsFile;
        specs.putAll(PropSpec.defaultSpecs());
        rebuildIndex();
    }

    private void rebuildIndex() {
        synchronized (stateLock) {
            idToSpecs.clear();
            for (PropSpec s : specs.values()) {
                List<PropSpec> list = idToSpecs.get(Integer.valueOf(s.propId));
                if (list == null) {
                    list = new ArrayList<PropSpec>(1);
                    idToSpecs.put(Integer.valueOf(s.propId), list);
                }
                list.add(s);
                if (!states.containsKey(s.key)) {
                    states.put(s.key, new PropState());
                }
            }
        }
    }

    private void writePid() {
        if (pidFile == null || pidFile.length() == 0) return;
        try {
            int pid = android.os.Process.myPid();
            FileOutputStream fos = new FileOutputStream(pidFile);
            try {
                fos.write((pid + "\n").getBytes(StandardCharsets.UTF_8));
                fos.flush();
            } finally {
                fos.close();
            }
        } catch (Throwable t) {
            log("writePid failed: " + t.getMessage());
        }
    }

    private int loadPropsFile(String path, boolean allowDirectOverride) {
        if (path == null || path.length() == 0) return 0;
        File f = new File(path);
        if (!f.exists() || !f.isFile()) return 0;
        try {
            StringBuilder sb = new StringBuilder();
            BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
            try {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            } finally {
                br.close();
            }
            int added;
            synchronized (stateLock) {
                added = PropSpec.parseDiscoveryText(sb.toString(), specs, allowDirectOverride);
            }
            if (added > 0) rebuildIndex();
            log("loaded " + added + " props from " + path);
            return added;
        } catch (Throwable t) {
            log("loadPropsFile error " + path + ": " + t.getMessage());
            return 0;
        }
    }

    private void run() {
        writePid();
        log("starting p7 caragent ver=" + AGENT_VER + " port=" + port + " verify=" + verifyMs + "ms fast=" + fastMs + "ms");

        int autoAdded = loadPropsFile(autoPropsFile, false);
        discoveredCount += autoAdded;
        loadPropsFile(propsFile, true);

        // Initial connect, inspect, verify, and subscribe
        car.ensureConnected();
        List<PropSpec> initSpecs = snapshotSpecs();
        car.inspectPropertyConfigs(initSpecs);
        doVerifyPass(0);
        int sub = car.registerListeners(initSpecs, eventCallback);
        log("initial subscribed=" + sub + " specs=" + initSpecs.size() + " evErr=" + car.evErr());

        // Start TCP server
        try {
            ServerSocket ss = new ServerSocket();
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port));
            serverSocket = ss;
            Thread acceptThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    acceptLoop();
                }
            }, "p7-accept");
            acceptThread.setDaemon(true);
            acceptThread.start();
        } catch (Throwable t) {
            log("bind failed port=" + port + ": " + t.getMessage());
            return;
        }

        // Background one-shot discovery if auto-props had < 5 new entries
        if (autoAdded < 5) {
            Thread discThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    runBackgroundDiscovery();
                }
            }, "p7-discover");
            discThread.setDaemon(true);
            discThread.start();
        }

        // Engine B: fast change-detector watch
        Thread fastThread = new Thread(new Runnable() {
            @Override
            public void run() {
                fastWatchLoop();
            }
        }, "p7-fast-watch");
        fastThread.setDaemon(true);
        fastThread.start();

        // Engine C: periodic full verification loop (runs on main thread)
        int cycle = 0;
        while (running) {
            sleepQuietly(verifyMs);
            if (!running) break;
            cycle++;
            try {
                doVerifyPass(cycle);
                if (cycle % 15 == 0) {
                    // Periodically retry listener registration in case car_service restarted
                    car.registerListeners(snapshotSpecs(), eventCallback);
                }
            } catch (Throwable t) {
                log("verify error: " + t.getMessage());
            }
        }
        closeAll();
    }

    private final AndroidCarClient.EventCallback eventCallback = new AndroidCarClient.EventCallback() {
        @Override
        public void onPropertyEvent(int propId, Object value, long timestamp, int status) {
            if (status != 0 || value == null) return;
            List<PropSpec> matched;
            synchronized (stateLock) {
                matched = idToSpecs.get(Integer.valueOf(propId));
            }
            if (matched == null || matched.isEmpty()) return;
            long now = System.currentTimeMillis();
            boolean shouldPush = false;
            String pushKey = "";
            synchronized (stateLock) {
                for (int i = 0; i < matched.size(); i++) {
                    PropSpec s = matched.get(i);
                    PropState st = getState(s.key);
                    boolean changed = !st.hasValue || !valuesEqual(st.value, value);
                    st.value = value;
                    st.ts = timestamp;
                    st.status = status;
                    st.readAtMs = now;
                    st.hasValue = true;
                    st.errCount = 0;
                    if (isUrgentKey(s.key)) {
                        if (changed || "turn_left".equals(s.key) || "turn_right".equals(s.key) || "hazard".equals(s.key) || (s.key != null && s.key.startsWith("hazard_"))) {
                            shouldPush = true;
                            pushKey = s.key;
                        }
                    } else if ("speed".equals(s.key)) {
                        if (changed && now - lastSpeedPushAt >= 50L) {
                            lastSpeedPushAt = now;
                            shouldPush = true;
                            pushKey = s.key;
                        }
                    } else if (changed && now - lastSlowPushAt >= 250L) {
                        lastSlowPushAt = now;
                        shouldPush = true;
                        pushKey = s.key;
                    }
                }
            }
            if (shouldPush) {
                broadcastFrame("event", pushKey);
            }
        }
    };

    private static boolean isUrgentKey(String key) {
        if (key == null || key.length() == 0) return false;
        if ("turn_left".equals(key) || "turn_right".equals(key) || "turn_signal".equals(key)
                || "door".equals(key) || "trunk".equals(key) || "bonnet".equals(key) || "win_pos".equals(key)
                || "gear".equals(key) || "low_beam".equals(key) || "front_light".equals(key) || "fog".equals(key)
                || "brk_pedal".equals(key) || "brake_sig".equals(key) || "chg_st".equals(key) || "chg_gun".equals(key)
                || "bsd_l".equals(key) || "bsd_r".equals(key)
                || "cdu_ngp".equals(key) || "xpilot_ngp".equals(key) || "ngp_status".equals(key)) {
            return true;
        }
        return key.startsWith("hazard") || key.startsWith("scu_");
    }

    private void runBackgroundDiscovery() {
        String cmd = "dumpsys car_service 2>/dev/null | grep -E 'Property[=:].*(BCM_|VCU_|SCU_|FOG_|TPMS_|ENV_|HVAC_|NGP|HAZARD|CDU_|BMS_)'";
        Process proc = null;
        try {
            ProcessBuilder pb = new ProcessBuilder("sh", "-c", cmd);
            pb.redirectErrorStream(false);
            proc = pb.start();
            final StringBuilder out = new StringBuilder();
            final Process pRef = proc;
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        BufferedReader br = new BufferedReader(new InputStreamReader(pRef.getInputStream(), StandardCharsets.UTF_8));
                        String line;
                        while ((line = br.readLine()) != null) {
                            out.append(line).append('\n');
                        }
                    } catch (Throwable ignored) { }
                }
            }, "p7-disc-read");
            reader.setDaemon(true);
            reader.start();

            boolean finished = proc.waitFor(6000L, TimeUnit.MILLISECONDS);
            if (!finished) {
                proc.destroyForcibly();
            }
            reader.join(500L);
            if (out.length() > 0) {
                int added;
                synchronized (stateLock) {
                    added = PropSpec.parseDiscoveryText(out.toString(), specs, false);
                }
                if (added > 0) {
                    discoveredCount += added;
                    rebuildIndex();
                    List<PropSpec> all = snapshotSpecs();
                    car.inspectPropertyConfigs(all);
                    doVerifyPass(0);
                    int sub = car.registerListeners(all, eventCallback);
                    log("bg discovery added=" + added + " total=" + all.size() + " subscribed=" + sub);
                }
            }
        } catch (Throwable t) {
            log("bg discovery error: " + t.getMessage());
        } finally {
            if (proc != null) {
                try { proc.destroy(); } catch (Throwable ignored) { }
            }
        }
    }

    private void fastWatchLoop() {
        while (running) {
            sleepQuietly(fastMs);
            if (!running || sessions.isEmpty()) continue;
            List<PropSpec> list = snapshotSpecs();
            long now = System.currentTimeMillis();
            for (int i = 0; i < list.size(); i++) {
                PropSpec s = list.get(i);
                if (!s.fast) continue;
                if (car.hasEventSeen(s.propId)) continue;
                PropState st = getState(s.key);
                if (st.errCount >= 3) continue;
                try {
                    AndroidCarClient.Reading r = car.read(s);
                    if (r == null || r.value == null || r.status != 0) {
                        st.errCount++;
                        continue;
                    }
                    st.errCount = 0;
                    fastOkCount++;
                    boolean changed = false;
                    synchronized (stateLock) {
                        if (st.hasValue && st.ts > 0L && r.timestamp > 0L && r.timestamp < st.ts) {
                            continue;
                        }
                        changed = !st.hasValue || !valuesEqual(st.value, r.value);
                        st.value = r.value;
                        st.ts = r.timestamp;
                        st.status = r.status;
                        st.readAtMs = now;
                        st.hasValue = true;
                    }
                    if (changed) {
                        broadcastFrame("diff", s.key);
                    }
                } catch (Throwable th) {
                    st.errCount++;
                }
            }
        }
    }

    private void doVerifyPass(int cycle) {
        long t0 = System.currentTimeMillis();
        boolean retryUnsupported = (cycle == 0 || cycle % 30 == 0);
        List<PropSpec> list = snapshotSpecs();
        for (int i = 0; i < list.size(); i++) {
            PropSpec s = list.get(i);
            PropState st = getState(s.key);
            if (!retryUnsupported && st.errCount >= 3) continue;
            try {
                AndroidCarClient.Reading r = car.read(s);
                if (r == null || r.value == null || r.status != 0) {
                    st.errCount++;
                    continue;
                }
                synchronized (stateLock) {
                    st.errCount = 0;
                    if (st.hasValue && st.ts > 0L && r.timestamp > 0L && r.timestamp < st.ts) {
                        continue;
                    }
                    st.value = r.value;
                    st.ts = r.timestamp;
                    st.status = r.status;
                    st.readAtMs = System.currentTimeMillis();
                    st.hasValue = true;
                }
            } catch (Throwable th) {
                st.errCount++;
            }
        }
        long end = System.currentTimeMillis();
        lastVerifyAt = end;
        lastVerifyCostMs = end - t0;
        broadcastFrame("verify", "");
    }

    private void broadcastFrame(String trigger, String evKey) {
        String json = buildFrameJson(trigger, evKey);
        lastFrameJson = json;
        if (sessions.isEmpty()) return;
        byte[] bytes = (json + "\n").getBytes(StandardCharsets.UTF_8);
        for (ClientSession session : sessions) {
            if (!session.send(bytes)) {
                sessions.remove(session);
            }
        }
    }

    private String buildFrameJson(String trigger, String evKey) {
        long now = System.currentTimeMillis();
        long s = seq.incrementAndGet();
        int evSub = car.evSub();
        long evCnt = car.evCnt();
        String mode = (evSub > 0 && evCnt > 0) ? "event"
                : ((evSub > 0 || fastOkCount > 0) ? "hybrid" : "poll");

        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("t", Long.valueOf(now));
        root.put("seq", Long.valueOf(s));
        root.put("agent_ver", AGENT_VER);
        root.put("mode", mode);
        root.put("trigger", trigger == null ? "verify" : trigger);
        root.put("ev_key", evKey == null ? "" : evKey);
        root.put("ev_sub", Integer.valueOf(evSub));
        root.put("ev_cnt", Long.valueOf(evCnt));
        root.put("ev_tx", Long.valueOf(car.evTx()));
        root.put("ev_at", Long.valueOf(car.evAt()));
        root.put("ev_name", car.evName());
        root.put("ev_list", car.evList());
        root.put("ev_err", car.evErr());
        root.put("discovered", Integer.valueOf(discoveredCount));
        root.put("sample_age_ms", Long.valueOf(lastVerifyAt > 0L ? Math.max(0L, now - lastVerifyAt) : -1L));
        root.put("verify_ms", Long.valueOf(lastVerifyCostMs));

        Map<String, Object> propsMap = new LinkedHashMap<String, Object>();
        synchronized (stateLock) {
            for (Map.Entry<String, PropState> e : states.entrySet()) {
                PropState st = e.getValue();
                if (!st.hasValue || st.value == null) continue;
                Map<String, Object> entry = new LinkedHashMap<String, Object>(3);
                entry.put("v", st.value);
                entry.put("ts", Long.valueOf(st.ts));
                entry.put("st", Integer.valueOf(st.status));
                propsMap.put(e.getKey(), entry);
            }
        }
        root.put("props", propsMap);
        return Json.stringify(root);
    }

    private void acceptLoop() {
        while (running && serverSocket != null && !serverSocket.isClosed()) {
            try {
                final Socket s = serverSocket.accept();
                s.setTcpNoDelay(true);
                Thread t = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        handleClient(s);
                    }
                }, "p7-client");
                t.setDaemon(true);
                t.start();
            } catch (Throwable t) {
                if (running) sleepQuietly(200L);
            }
        }
    }

    private void handleClient(Socket s) {
        ClientSession session = null;
        try {
            s.setSoTimeout(5000);
            BufferedReader reader = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            String cmd = reader.readLine();
            if (cmd == null) cmd = "stream";
            cmd = cmd.trim();
            if ("ping".equalsIgnoreCase(cmd)) {
                OutputStream os = s.getOutputStream();
                os.write(("{\"ok\":true,\"agent_ver\":\"" + AGENT_VER + "\"}\n").getBytes(StandardCharsets.UTF_8));
                os.flush();
                s.close();
                return;
            }
            if ("once".equalsIgnoreCase(cmd) || "snapshot".equalsIgnoreCase(cmd)) {
                OutputStream os = s.getOutputStream();
                os.write((lastFrameJson + "\n").getBytes(StandardCharsets.UTF_8));
                os.flush();
                s.close();
                return;
            }
            s.setSoTimeout(0);
            session = new ClientSession(s);
            session.send((lastFrameJson + "\n").getBytes(StandardCharsets.UTF_8));
            sessions.add(session);
            // Block until client closes connection
            while (running && session.alive && reader.readLine() != null) {
                // Keep reading to detect EOF
            }
        } catch (Throwable ignored) {
        } finally {
            if (session != null) {
                sessions.remove(session);
                session.close();
            } else {
                try { s.close(); } catch (Throwable ignored) { }
            }
        }
    }

    private List<PropSpec> snapshotSpecs() {
        synchronized (stateLock) {
            return new ArrayList<PropSpec>(specs.values());
        }
    }

    private PropState getState(String key) {
        synchronized (stateLock) {
            PropState st = states.get(key);
            if (st == null) {
                st = new PropState();
                states.put(key, st);
            }
            return st;
        }
    }

    private void closeAll() {
        running = false;
        try { if (serverSocket != null) serverSocket.close(); } catch (Throwable ignored) { }
        for (ClientSession session : sessions) session.close();
        sessions.clear();
        car.close();
    }

    private static boolean valuesEqual(Object a, Object b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        if (a instanceof int[] && b instanceof int[]) return Arrays.equals((int[]) a, (int[]) b);
        if (a instanceof float[] && b instanceof float[]) return Arrays.equals((float[]) a, (float[]) b);
        if (a instanceof double[] && b instanceof double[]) return Arrays.equals((double[]) a, (double[]) b);
        if (a instanceof long[] && b instanceof long[]) return Arrays.equals((long[]) a, (long[]) b);
        if (a instanceof byte[] && b instanceof byte[]) return Arrays.equals((byte[]) a, (byte[]) b);
        if (a instanceof Object[] && b instanceof Object[]) return Arrays.deepEquals((Object[]) a, (Object[]) b);
        if (a instanceof Number && b instanceof Number) {
            return Double.compare(((Number) a).doubleValue(), ((Number) b).doubleValue()) == 0;
        }
        return a.equals(b);
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Throwable t) { return def; }
    }

    private static void sleepQuietly(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private static void log(String msg) {
        System.out.println("[p7agent] " + msg);
        System.out.flush();
    }
}
