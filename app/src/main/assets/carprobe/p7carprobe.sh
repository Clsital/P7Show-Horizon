#!/system/bin/sh
# VER=2.4.1-horizon
# P7Show-Horizon event-driven car-data probe launcher (run as shell via adbd).
# Usage: sh /data/local/tmp/p7carprobe/p7carprobe.sh [port]
DIR=/data/local/tmp/p7carprobe
JAR=$DIR/carprobe.jar
LOG=$DIR/probe.log
PIDF=$DIR/agent.pid
AUTOPROPS=$DIR/props_auto.txt
PORT=${1:-17666}

kill_old_agents() {
  SELF=$$
  PARENT=$PPID
  if [ -f "$PIDF" ]; then
    OLD=$(cat "$PIDF" 2>/dev/null)
    if [ -n "$OLD" ] && [ "$OLD" != "$SELF" ] && [ "$OLD" != "$PARENT" ]; then
      kill "$OLD" 2>/dev/null
    fi
    rm -f "$PIDF"
  fi
  for pdir in /proc/[0-9]*; do
    pid=${pdir#/proc/}
    if [ "$pid" = "$SELF" ] || [ "$pid" = "$PARENT" ]; then
      continue
    fi
    [ -r "$pdir/cmdline" ] || continue
    cmd=$(tr '\0' ' ' < "$pdir/cmdline" 2>/dev/null)
    case "$cmd" in
      *cp.Probe*|*carprobe.jar*|*p7agent*|*caragent*)
        kill "$pid" 2>/dev/null
        ;;
    esac
  done
  sleep 0.3
  for pdir in /proc/[0-9]*; do
    pid=${pdir#/proc/}
    if [ "$pid" = "$SELF" ] || [ "$pid" = "$PARENT" ]; then
      continue
    fi
    [ -r "$pdir/cmdline" ] || continue
    cmd=$(tr '\0' ' ' < "$pdir/cmdline" 2>/dev/null)
    case "$cmd" in
      *cp.Probe*|*carprobe.jar*|*p7agent*|*caragent*)
        kill -9 "$pid" 2>/dev/null
        ;;
    esac
  done
}

if [ ! -f "$JAR" ]; then
  echo "missing_jar"
  exit 2
fi

kill_old_agents

if [ -f "$LOG" ]; then
  SZ=$(stat -c %s "$LOG" 2>/dev/null)
  if [ -n "$SZ" ] && [ "$SZ" -gt 2000000 ]; then
    mv "$LOG" "$LOG.1"
  fi
fi

# One-shot dynamic property discovery (non-fatal) so shell agent picks up all lamp/hazard/ADAS IDs immediately
(dumpsys car_service 2>/dev/null | grep -E 'Property[=:].*(BCM_|VCU_|SCU_|FOG_|TPMS_|ENV_|HVAC_|NGP|HAZARD|CDU_|BMS_)' > "$AUTOPROPS.tmp" 2>/dev/null && mv "$AUTOPROPS.tmp" "$AUTOPROPS") || rm -f "$AUTOPROPS.tmp"

PROPS=""
if [ -f "$DIR/props.txt" ]; then
  PROPS="--props $DIR/props.txt"
fi

AUTO_FLAG=""
if [ -s "$AUTOPROPS" ]; then
  AUTO_FLAG="--auto-props $AUTOPROPS"
fi

CP=$JAR
if [ -f /system/framework/android.car.jar ]; then
  CP=$JAR:/system/framework/android.car.jar
fi

setsid app_process -Djava.class.path=$CP /system/bin cp.Probe --port $PORT --verify 2000 --fast 120 --pid $PIDF $AUTO_FLAG $PROPS </dev/null >>"$LOG" 2>&1 &
sleep 1

if [ -f "$PIDF" ]; then
  P=$(cat "$PIDF" 2>/dev/null)
  if [ -n "$P" ] && kill -0 "$P" 2>/dev/null; then
    echo "started $P"
  else
    echo "start_failed"
    tail -n 20 "$LOG" 2>/dev/null
  fi
else
  echo "start_failed"
  tail -n 20 "$LOG" 2>/dev/null
fi
