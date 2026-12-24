#!/system/bin/sh
MODDIR=${0%/*}
touch /data/adb/poll-keeper.stop
pid=$(cat "$MODDIR/poll.pid" 2>/dev/null)
if [ -n "$pid" ] && [ -r "/proc/$pid/cmdline" ]; then
  if tr '\0' ' ' < "/proc/$pid/cmdline" 2>/dev/null | grep -q "poll_keeper_generic"; then
    kill "$pid" 2>/dev/null
  fi
fi
rm -f /data/adb/poll-keeper.stop
