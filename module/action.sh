#!/system/bin/sh
MODDIR=${0%/*}
STOP="/data/adb/poll-keeper.stop"
if [ -f "$STOP" ]; then
  rm -f "$STOP"
  nohup sh "$MODDIR/service.sh" >/dev/null 2>&1 &
  echo "轮询已启动"
else
  touch "$STOP"
  echo "轮询已停止（几秒内生效）"
fi
