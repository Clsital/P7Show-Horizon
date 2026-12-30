package cp;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Property specification table and dynamic discovery parser for XPeng P7 (8295P).
 */
public final class PropSpec {

    public final String key;
    public final String rawName;
    public final int propId;
    public volatile int areaId;
    public final boolean fast;
    public volatile int changeMode;
    public volatile float sampleRate;

    private static final class MapTarget {
        final String key;
        final boolean fast;

        MapTarget(String key, boolean fast) {
            this.key = key;
            this.fast = fast;
        }
    }

    private static final Map<String, MapTarget> DISCOVERY_MAP = new LinkedHashMap<String, MapTarget>();
    private static final Pattern HAZARD_RE = Pattern.compile("^BCM_.*(HAZARD|DOUBLE_FLASH|EMERGENCY_LIGHT).*");
    private static final Pattern DUMP_PROP_RE = Pattern.compile(
            "Property\\s*[=:]\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*\\(\\s*(0x[0-9a-fA-F]+|\\d+)(?:\\s*,\\s*(0x[0-9a-fA-F]+|\\d+))?\\s*\\)");
    private static final Pattern HEX_RE = Pattern.compile("(0x[0-9a-fA-F]{4,10})");
    private static final Pattern UPPER_NAME_RE = Pattern.compile("\\b([A-Z][A-Z0-9_]{3,})\\b");
    private static final Pattern KV_OVERRIDE_RE = Pattern.compile(
            "^\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*[=:\\s]\\s*(0x[0-9a-fA-F]+|\\d+)\\s*(?:[,\\s]+(0x[0-9a-fA-F]+|\\d+))?");

    static {
        // Lamps & hazard (fast)
        reg("BCM_LOW_BEAM", "low_beam", true);
        reg("BCM_FRONT_LIGHT_GROUP_MODE", "front_light", true);
        reg("FOG_LIGHTS_SWITCH_XP", "fog", true);
        reg("VCU_BRAKE_SIG", "brake_sig", true);
        reg("TURN_SIGNAL_STATE", "turn_signal", true);
        reg("BCM_LTURNLAMP_ST", "turn_left", true);
        reg("BCM_RTURNLAMP_ST", "turn_right", true);

        // Hazard variants
        reg("BCM_HAZARD_LIGHT_ST", "hazard", true);
        reg("BCM_HAZARD_SW", "hazard", true);
        reg("BCM_HAZARD_LAMP_ST", "hazard", true);
        reg("BCM_WARNING_LAMP_ST", "hazard", true);
        reg("BCM_EMERGENCY_LIGHT", "hazard", true);
        reg("BCM_EMERGENCY_LIGHT_ST", "hazard", true);
        reg("BCM_DOUBLE_FLASH", "hazard", true);
        reg("HAZARD_LIGHTS_STATE", "hazard", true);
        reg("HAZARD_LIGHTS_SWITCH", "hazard", true);

        // Core body / windows / gear / speed
        reg("VCU_RAW_CAR_SPEED", "speed", true);
        reg("VCU_CURRENT_GEARLEV", "gear", true);
        reg("BCM_DOOR", "door", true);
        reg("BCM_TRUNKAJAR", "trunk", true);
        reg("BCM_BONNET", "bonnet", true);
        reg("VCU_BRKPEDAL_ST", "brk_pedal", true);
        reg("BCM_WIN_POS", "win_pos", true);
        reg("BCM_CENTRAL_LOCK_SW", "central_lock", false);
        reg("BCM_DOOR_UNLOCK_REQRES", "door_unlock", false);
        reg("BCM_POWERMODE", "power_mode", false);
        reg("VCU_CAR_STATIONARY_ST", "stationary", false);
        reg("VCU_PGEAR_VD", "pgear_vd", false);

        // Range / energy / charge / battery / TPMS extras
        reg("VCU_BMS_SOCDISP", "soc", false);
        reg("VCU_DSTBAT_DISP", "range_cur", false);
        reg("VCU_DSTBAT_DISP_CLTC_FLOAT", "range_cltc", false);
        reg("VCU_DSTBAT_DISP_WLTP_FLOAT", "range_wltp", false);
        reg("VCU_DSTBAT_DISP_NEDC_FLOAT", "range_nedc", false);
        reg("VCU_DSTBAT_DISP_NEW", "range_new", false);
        reg("VCU_VEHELC_CONSP_100M", "consp_100m", false);
        reg("VCU_VEHELC_CONSP_AVG", "energy_avg", false);
        reg("VCU_OBC_DCVOLT", "obc_volt", false);
        reg("VCU_OBC_DCCUR", "obc_cur", false);
        reg("VCU_DCCCS_CURR", "dccs_curr", false);
        reg("VCU_DCCCS_SUMU", "dccs_sumu", false);
        reg("VCU_CHARGE_STATUS", "chg_st", false);
        reg("VCU_CHARGE_GUN_STATUS", "chg_gun", false);
        reg("BCM_CHARG_GUNL_ST", "chg_gun_lid", false);
        reg("BMS_BAT_CHRG_ST", "bms_chg_st", false);
        reg("BMS_CHARGE_MODE", "bms_chg_mode", false);
        reg("VCU_CHARGE_BATTCAP_FLOAT", "chg_batt_cap", false);
        reg("VCU_CHARGE_COMPLETE_TIME", "chg_time", false);
        reg("VCU_EBS_BATT_SOC", "ebs_soc", false);
        reg("VCU_DEADBATTERY_FLAG", "dead_batt", false);
        reg("VCU_BAT_VOLT_LOW", "batt_low", false);
        reg("VCU_ACCPEDAL_SIG", "acc_pedal", false);
        reg("TPMS_PRFL", "tpms_fl", false);
        reg("TPMS_PRFR", "tpms_fr", false);
        reg("TPMS_PRRL", "tpms_rl", false);
        reg("TPMS_PRRR", "tpms_rr", false);
        reg("TPMS_TEMP_ALL", "tpms_temp", false);
        reg("TPMS_PRWARN_ALL", "tpms_warn", false);
        reg("TPMS_SYSFAULTWARN", "tpms_sys_fault", false);
        reg("TPMS_ABNORMALPRWARN", "tpms_abnormal", false);
        reg("TPMS_SENSOR_RESET", "tpms_sensor_reset", false);
        reg("HVAC_INNER_TEMPERATURE", "cabin_temp", false);
        reg("ENV_OUTSIDE_TEMPERATURE", "outside_temp", false);

        // ADAS / E-version NGP (fast)
        reg("SCU_XPILOT_ST", "scu_xp", true);
        reg("SCU_ACC_ST", "scu_acc", true);
        reg("SCU_NGP_ST", "scu_ngp", true);
        reg("SCU_XNGP_ST", "scu_xngp", true);
        reg("SCU_HNGP_ST", "scu_hngp", true);
        reg("SCU_CNGP_ST", "scu_cngp", true);
        reg("SCU_NGP_STATE", "scu_ngp_state", true);
        reg("CDU_NGP_ST", "cdu_ngp", true);
        reg("XPILOT_NGP", "xpilot_ngp", true);
        reg("NGP_STATUS", "ngp_status", true);
        reg("SCU_LCC_SW", "scu_lcc_sw", true);
        reg("SCU_PILOT_ST", "scu_pilot", true);
    }

    private static void reg(String rawName, String key, boolean fast) {
        DISCOVERY_MAP.put(rawName, new MapTarget(key, fast));
    }

    public PropSpec(String key, String rawName, int propId, int areaId, boolean fast) {
        this.key = key;
        this.rawName = rawName;
        this.propId = propId;
        this.areaId = areaId;
        this.fast = fast;
        this.changeMode = -1;
        this.sampleRate = 0f;
    }

    public static Map<String, PropSpec> defaultSpecs() {
        Map<String, PropSpec> m = new LinkedHashMap<String, PropSpec>();
        seed(m, "speed", "VCU_RAW_CAR_SPEED", 0x21601225, true);
        seed(m, "gear", "VCU_CURRENT_GEARLEV", 0x21401205, true);
        seed(m, "turn_left", "BCM_LTURNLAMP_ST", 0x21401c17, true);
        seed(m, "turn_right", "BCM_RTURNLAMP_ST", 0x21401c18, true);
        seed(m, "door", "BCM_DOOR", 0x21411c19, true);
        seed(m, "belt_drv", "BCM_DRV_BELT", 0x21401c0c, false);
        seed(m, "trunk", "BCM_TRUNKAJAR", 0x21401c0a, true);
        seed(m, "bonnet", "BCM_BONNET", 0x21401c29, true);
        seed(m, "tpms_fl", "TPMS_PRFL", 0x21601e02, false);
        seed(m, "tpms_fr", "TPMS_PRFR", 0x21601e03, false);
        seed(m, "tpms_rl", "TPMS_PRRL", 0x21601e04, false);
        seed(m, "tpms_rr", "TPMS_PRRR", 0x21601e05, false);
        seed(m, "tpms_temp", "TPMS_TEMP_ALL", 0x21411e0f, false);
        seed(m, "cabin_temp", "HVAC_INNER_TEMPERATURE", 0x21601a2d, false);
        seed(m, "outside_temp", "ENV_OUTSIDE_TEMPERATURE", 0x11600703, false);
        seed(m, "hvac_set", "HVAC_TEMP_SET", 0x15600503, false);
        seed(m, "odo", "ODO", 0x2160162e, false);
        seed(m, "soc", "VCU_BMS_SOCDISP", 0x21401202, false);
        seed(m, "range_cltc", "VCU_DSTBAT_DISP_CLTC_FLOAT", 0x2160127a, false);
        seed(m, "range_wltp", "VCU_DSTBAT_DISP_WLTP_FLOAT", 0x2160127b, false);
        seed(m, "chg_st", "VCU_CHARGE_STATUS", 0x21401229, false);
        seed(m, "chg_gun", "VCU_CHARGE_GUN_STATUS", 0x21401228, false);
        seed(m, "acc_pedal", "VCU_ACCPEDAL_SIG", 0x21401218, false);
        seed(m, "brk_pedal", "VCU_BRKPEDAL_ST", 0x21401217, true);
        seed(m, "avm_st", "AVM_ST", 0x21403410, false);
        seed(m, "cruise", "CRUISE", 0x2140124e, false);
        seed(m, "drive_mode", "DRIVE_MODE", 0x2140122a, false);
        seed(m, "energy_avg", "VCU_VEHELC_CONSP_AVG", 0x2160121b, false);
        seed(m, "v12", "BAT_12V_VOLT", 0x21612015, false);
        seed(m, "i12", "BAT_12V_CUR", 0x21612016, false);
        seed(m, "bsd_l", "BSD_LEFT", 0x21412024, true);
        seed(m, "bsd_r", "BSD_RIGHT", 0x21412023, true);
        return m;
    }

    private static void seed(Map<String, PropSpec> m, String key, String rawName, int id, boolean fast) {
        m.put(key, new PropSpec(key, rawName, id, 0, fast));
    }

    /**
     * Parses dumpsys car_service lines, list_properties lines, or key=0xHEX override lines
     * into {@code target}. Returns number of newly added or updated entries.
     */
    public static int parseDiscoveryText(String text, Map<String, PropSpec> target, boolean allowDirectOverride) {
        if (text == null || text.length() == 0 || target == null) return 0;
        int added = 0;
        String[] lines = text.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line == null) continue;
            String trimmed = line.trim();
            if (trimmed.length() == 0 || trimmed.startsWith("#")) continue;

            // 1) dumpsys format: Property=NAME(0xHEX) or Property:NAME(DEC, 0xHEX)
            Matcher dm = DUMP_PROP_RE.matcher(trimmed);
            boolean matchedDump = false;
            while (dm.find()) {
                matchedDump = true;
                String rawName = dm.group(1);
                Integer id = parsePropIdPair(dm.group(2), dm.group(3));
                if (id != null) {
                    if (addDiscovered(target, rawName, id.intValue())) added++;
                }
            }
            if (matchedDump) continue;

            // 2) list_properties line containing hex ID and uppercase property name
            Matcher hm = HEX_RE.matcher(trimmed);
            if (hm.find()) {
                String hex = hm.group(1);
                Matcher nm = UPPER_NAME_RE.matcher(trimmed);
                if (nm.find()) {
                    Integer id = parseId(hex);
                    String rawName = nm.group(1);
                    if (id != null && id.intValue() > 0 && addDiscovered(target, rawName, id.intValue())) {
                        added++;
                        continue;
                    }
                }
            }

            // 3) simple key=0xHEX or key 0xHEX [areaId] override (from --props)
            if (allowDirectOverride) {
                Matcher kv = KV_OVERRIDE_RE.matcher(trimmed);
                if (kv.find()) {
                    String k = kv.group(1);
                    Integer id = parseId(kv.group(2));
                    if (id != null && id.intValue() != 0) {
                        int area = 0;
                        if (kv.group(3) != null) {
                            Integer a = parseId(kv.group(3));
                            if (a != null) area = a.intValue();
                        }
                        MapTarget mt = DISCOVERY_MAP.get(k);
                        if (mt != null) {
                            if (addDiscoveredWithArea(target, k, id.intValue(), area)) added++;
                        } else {
                            PropSpec prev = target.get(k);
                            boolean fast = prev != null && prev.fast;
                            String rawName = prev != null ? prev.rawName : k;
                            PropSpec spec = new PropSpec(k, rawName, id.intValue(), area, fast);
                            if (prev == null || prev.propId != spec.propId || prev.areaId != spec.areaId) {
                                target.put(k, spec);
                                added++;
                            }
                        }
                    }
                }
            }
        }
        return added;
    }

    private static boolean addDiscovered(Map<String, PropSpec> target, String rawName, int propId) {
        return addDiscoveredWithArea(target, rawName, propId, 0);
    }

    private static boolean addDiscoveredWithArea(Map<String, PropSpec> target, String rawName, int propId, int areaId) {
        if (rawName == null || propId == 0) return false;
        MapTarget mt = DISCOVERY_MAP.get(rawName);
        String key;
        boolean fast;
        if (mt != null) {
            key = mt.key;
            fast = mt.fast;
            if ("hazard".equals(key)) {
                PropSpec existing = target.get("hazard");
                if (existing != null && !rawName.equals(existing.rawName) && existing.propId != propId) {
                    key = "hazard_" + rawName.toLowerCase(Locale.US)
                            .replaceFirst("^bcm_", "")
                            .replaceFirst("^hazard_", "");
                }
            }
        } else if (HAZARD_RE.matcher(rawName).matches()) {
            PropSpec existing = target.get("hazard");
            if (existing == null || existing.propId == propId || rawName.equals(existing.rawName)) {
                key = "hazard";
            } else {
                key = "hazard_" + rawName.toLowerCase(Locale.US).replaceFirst("^bcm_", "");
            }
            fast = true;
        } else {
            return false;
        }

        PropSpec existing = target.get(key);
        if (existing != null && existing.propId == propId && existing.areaId == areaId) {
            return false;
        }
        // Only override seeded key if discovered from exact matching rawName or new key
        if (existing != null && existing.propId != propId && existing.rawName != null && existing.rawName.equals(rawName)) {
            target.put(key, new PropSpec(key, rawName, propId, areaId, fast));
            return true;
        }
        if (existing == null) {
            target.put(key, new PropSpec(key, rawName, propId, areaId, fast));
            return true;
        }
        return false;
    }

    private static Integer parsePropIdPair(String g1, String g2) {
        Integer first = parseId(g1);
        Integer second = parseId(g2);
        // Prefer hex token when two tokens appear in (DEC, 0xHEX) or (0xHEX, DEC)
        if (g1 != null && (g1.startsWith("0x") || g1.startsWith("0X")) && first != null && first.intValue() != 0) {
            return first;
        }
        if (g2 != null && (g2.startsWith("0x") || g2.startsWith("0X")) && second != null && second.intValue() != 0) {
            return second;
        }
        if (first != null && first.intValue() > 0xFFFF) return first;
        if (second != null && second.intValue() > 0xFFFF) return second;
        return first != null ? first : second;
    }

    public static Integer parseId(String tok) {
        if (tok == null) return null;
        String t = tok.trim();
        if (t.length() == 0) return null;
        try {
            if (t.startsWith("0x") || t.startsWith("0X")) {
                return Integer.valueOf((int) Long.parseLong(t.substring(2), 16));
            }
            return Integer.valueOf((int) Long.parseLong(t));
        } catch (Throwable ignored) {
            return null;
        }
    }
}
