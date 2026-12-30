#!/system/bin/sh
# VER=2.4.0-horizon
# p7car.sh -- 车辆属性常驻推流器（含转向/双闪高频自适应突发）
#
# 用法: sh p7car.sh [PORT] [PERIOD_MS]
DIR=/data/local/tmp/p7nav
PORT=${1:-17668}
PERIOD_MS=${2:-1000}
PIDF=$DIR/car.pid
HOTF=$DIR/turn.hot
LOG=$DIR/car.log
HOST=127.0.0.1
SEP='@@P7FRAME@@'
PAT='lastEvent: Property=BCM_DOOR|VCU_CURRENT_GEARLEV|VCU_BMS_SOCDISP|VCU_EBS_BATT_SOC|VCU_DSTBAT_DISP|VCU_DSTBAT_DISP_CLTC|VCU_DSTBAT_DISP_CLTC_FLOAT|VCU_DSTBAT_DISP_WLTP_FLOAT|VCU_DSTBAT_DISP_NEDC_FLOAT|VCU_DSTBAT_DISP_NEW|VCU_CHARGE_STATUS|VCU_CHARGE_GUN_STATUS|BCM_CHARG_GUNL_ST|BMS_BAT_CHRG_ST|BMS_CHARGE_MODE|VCU_CHARGE_BATTCAP_FLOAT|VCU_CHARGE_COMPLETE_TIME|VCU_ACCPEDAL_SIG|VCU_BRKPEDAL_ST|VCU_BRAKE_SIG|VCU_PGEAR_VD|BCM_POWERMODE|VCU_CAR_STATIONARY_ST|BCM_TRUNKAJAR|BCM_BONNET|BCM_CENTRAL_LOCK_SW|BCM_DOOR_UNLOCK_REQRES|VCU_VEHELC_CONSP_100M|VCU_VEHELC_CONSP_AVG|VCU_OBC_DCVOLT|VCU_OBC_DCCUR|VCU_DCCCS_CURR|VCU_DCCCS_SUMU|BCM_LTURNLAMP_ST|BCM_RTURNLAMP_ST|FOG_LIGHTS_SWITCH_XP|BCM_LOW_BEAM|BCM_FRONT_LIGHT_GROUP_MODE|BCM_WIN_POS|TPMS_PRFL|TPMS_PRFR|TPMS_PRRL|TPMS_PRRR|TPMS_TEMP_ALL|TPMS_PRWARN_ALL|TPMS_SYSFAULTWARN|TPMS_ABNORMALPRWARN|TPMS_SENSOR_RESET|ENV_OUTSIDE_TEMPERATURE|HVAC_INNER_TEMPERATURE|VCU_RAW_CAR_SPEED|IMU_SCULOCAT_CARSPEED|MCU_BATTERY_DATA|VCU_DEADBATTERY_FLAG|VCU_BAT_VOLT_LOW|BCM_HAZARD_LIGHT_ST|BCM_HAZARD_SW|BCM_HAZARD_LAMP_ST|BCM_WARNING_LAMP_ST|BCM_EMERGENCY_LIGHT|BCM_EMERGENCY_LIGHT_ST|BCM_DOUBLE_FLASH|HAZARD_LIGHTS_STATE|HAZARD_LIGHTS_SWITCH|SCU_XPILOT_ST|SCU_ACC_ST|SCU_NGP_ST|SCU_XNGP_ST|SCU_HNGP_ST|SCU_CNGP_ST|SCU_LCC_SW|SCU_PILOT_ST|SCU_NGP_STATE|CDU_NGP_ST|XPILOT_NGP'
# nc 单轮寿命（秒）
NCLIFE=55

mkdir -p "$DIR" 2>/dev/null
log() { echo "$(date '+%F %T') $*" >> "$LOG"; }

# ---- 单实例保护 ----
me=$$
if [ -f "$PIDF" ]; then
  old=$(cat "$PIDF" 2>/dev/null)
  if [ -n "$old" ] && [ "$old" != "$me" ] && [ -r "/proc/$old/cmdline" ]; then
    a=$(tr '\0' '\n' < "/proc/$old/cmdline" 2>/dev/null | sed -n '2p')
    [ "$a" = "$DIR/p7car.sh" ] && { log "already running pid=$old"; exit 0; }
  fi
fi
echo "$me" > "$PIDF"

# ---- 清理历史残留 ----
for c in /proc/[0-9]*; do
  p=${c#/proc/}
  [ "$p" = "$me" ] && continue
  [ "$p" = "$PPID" ] && continue
  [ -r "$c/cmdline" ] || continue
  a=$(tr '\0' '\n' < "$c/cmdline" 2>/dev/null | sed -n '2p')
  if [ "$a" = "$DIR/p7car.sh" ]; then
    kill -9 "$p" 2>/dev/null && log "cleaned stale pid=$p"
  fi
done
for c in /proc/[0-9]*; do
  p=${c#/proc/}
  [ "$p" = "$me" ] && continue
  cl=$(tr '\0' ' ' < "$c/cmdline" 2>/dev/null)
  case "$cl" in
    *"nc 127.0.0.1 $PORT"*) kill -9 "$p" 2>/dev/null && log "cleaned stale nc pid=$p" ;;
  esac
done

NC=""
if command -v nc >/dev/null 2>&1; then NC="nc"
elif /system/bin/toybox nc 2>&1 | grep -q -i usage; then NC="/system/bin/toybox nc"
elif [ -x /system/bin/toybox ]; then NC="/system/bin/toybox nc"
else log "FATAL: nc missing"; rm -f "$PIDF"; exit 1
fi

# ---- timeout 探测 ----
if ! command -v timeout >/dev/null 2>&1; then
  if [ -x /system/bin/toybox ]; then TO="/system/bin/toybox timeout"
  else log "FATAL: timeout missing (refuse to run, would leak)"; rm -f "$PIDF"; exit 1
  fi
else
  TO="timeout"
fi

# ---- 采集周期（常态 + 转向/双闪突发高频） ----
sleep_s=$(awk -v ms="$PERIOD_MS" 'BEGIN{ if (ms < 50) ms = 50; printf "%.3f", ms / 1000 }' 2>/dev/null)
[ -n "$sleep_s" ] || sleep_s=$(( (PERIOD_MS + 999) / 1000 ))
[ -n "$sleep_s" ] || sleep_s=1
fast_s="0.25"
if ! sleep 0.001 2>/dev/null; then
  sleep_s=$(( (PERIOD_MS + 999) / 1000 ))
  [ "$sleep_s" -ge 1 ] || sleep_s=1
  fast_s=1
fi

# ---- 行过滤引擎 ----
AWK=""
if command -v awk >/dev/null 2>&1; then AWK="awk"
elif [ -x /system/bin/toybox ]; then AWK="/system/bin/toybox awk"
fi

log "start pid=$me port=$PORT nc=$NC to=$TO awk=${AWK:-none} period=${sleep_s}s fast=${fast_s}s life=${NCLIFE}s"
n=0
while :; do
  n=$((n + 1))
  log "conn#$n begin"
  (
    burst=0
    while :; do
      rm -f "$HOTF"
      if [ -n "$AWK" ]; then
        dumpsys car_service 2>/dev/null | $AWK -v pa="$PAT" -v hf="$HOTF" '
          BEGIN { n = split(pa, p, "|"); for (i = 1; i <= n; i++) K[i] = p[i]; c = 0; isTurn = 0; hot = 0 }
          {
            hit = 0
            for (i = 1; i <= n; i++) { if (index($0, K[i]) > 0) { hit = 1; break } }
            if (hit) {
              c = 3
              isTurn = (index($0, "BCM_LTURNLAMP_ST") > 0 || index($0, "BCM_RTURNLAMP_ST") > 0 || index($0, "HAZARD") > 0 || index($0, "DOUBLE_FLASH") > 0 || index($0, "EMERGENCY_LIGHT") > 0) ? 1 : 0
            }
            if (c > 0) {
              print
              if (isTurn && !hot && $0 ~ /\[[[:space:]]*[1-9]/) {
                hot = 1
                print "1" > hf
                close(hf)
              }
              c--
              if (c == 0) isTurn = 0
            }
          }
        '
      else
        dumpsys car_service 2>/dev/null | grep --line-buffered -A2 -E "$PAT"
      fi
      # 读端已死时这里会立即收到 SIGPIPE 并退出，防泄漏
      echo "$SEP" || exit 0
      if [ -f "$HOTF" ]; then
        burst=16
      fi
      if [ "$burst" -gt 0 ]; then
        burst=$((burst - 1))
        sleep "$fast_s"
      else
        sleep "$sleep_s"
      fi
    done
  ) | $TO $NCLIFE $NC $HOST $PORT
  log "conn#$n end rc=$?"
  sleep 1
done
