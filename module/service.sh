#!/system/bin/sh
# Poll keeper (generic): poll your own bridge server every second and
# execute commands as root. Config (BASE/TOKEN) is re-read every loop,
# so edits in the WebUI take effect without a restart.
MODDIR=${0%/*}
LOG="$MODDIR/poll.log"
PIDFILE="$MODDIR/poll.pid"
STOP="/data/adb/poll-keeper.stop"
CONFIG="$MODDIR/config"

log(){ echo "$(date '+%F %T') $*" >> "$LOG"; }

if [ -f "$PIDFILE" ]; then
  oldpid=$(cat "$PIDFILE" 2>/dev/null)
  if [ -n "$oldpid" ] && [ "$oldpid" != "$$" ] && [ -r "/proc/$oldpid/cmdline" ]; then
    if tr '\0' ' ' < "/proc/$oldpid/cmdline" 2>/dev/null | grep -q "poll_keeper_generic"; then
      log "already running pid=$oldpid, this instance exits"
      exit 0
    fi
  fi
fi
echo $$ > "$PIDFILE"

rotate_log(){
  if [ -f "$LOG" ] && [ "$(wc -c < "$LOG" 2>/dev/null)" -gt 262144 ]; then
    mv "$LOG" "$LOG.old"
  fi
}
rotate_log
log "poll keeper started pid=$$"

fetch(){
  if command -v curl >/dev/null 2>&1; then
    curl -s -m 5 -H "Authorization: Bearer $2" "$1/v1/poll"
  elif command -v wget >/dev/null 2>&1; then
    wget -qO- -T 5 --header="Authorization: Bearer $2" "$1/v1/poll"
  else
    return 127
  fi
}

fails=0
while true; do
  if [ -f "$STOP" ] || [ -f "$MODDIR/stop" ]; then
    log "stop file present, exiting"
    rm -f "$PIDFILE"
    exit 0
  fi

  BASE=$(sed -n 's/^BASE=//p' "$CONFIG" 2>/dev/null | head -1)
  TOKEN=$(sed -n 's/^TOKEN=//p' "$CONFIG" 2>/dev/null | head -1)
  BASE=$(printf '%s' "$BASE" | sed 's:/*$::')
  if [ -z "$BASE" ] || [ -z "$TOKEN" ]; then
    log "config incomplete, waiting (fill BASE/TOKEN in module WebUI)"
    sleep 15
    continue
  fi

  resp=$(fetch "$BASE" "$TOKEN" 2>/dev/null)
  if [ $? -ne 0 ] || [ -z "$resp" ]; then
    fails=$((fails+1))
    if [ $((fails % 30)) -eq 1 ]; then
      log "poll failed x$fails (network or server), backing off"
    fi
    rotate_log
    sleep 5
    continue
  fi
  fails=0

  cmd=$(printf '%s' "$resp" | sed -n 's/.*"cmd": "\(.*\)"}/\1/p')
  if [ -n "$cmd" ]; then
    cmd=$(printf '%s' "$cmd" | sed 's/\\"/"/g; s/\\\//\//g; s/\\\\/\\/g')
    # Log length only: commands may contain secrets, never log content.
    log "exec cmd len=${#cmd}"
    if command -v timeout >/dev/null 2>&1; then
      timeout 300 sh -c "$cmd" >> "$LOG" 2>&1 &
    else
      sh -c "$cmd" >> "$LOG" 2>&1 &
    fi
  fi

  rotate_log
  sleep 1
done
