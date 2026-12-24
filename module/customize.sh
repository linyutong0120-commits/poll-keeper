#!/system/bin/sh
# Install-time only. No system partition, boot image, or prop changes.
ui_print "- 轮询守护通用版 1.0"
ui_print "- 安装后打开模块界面，填自己的服务器地址和令牌"
ui_print "- 不动系统分区、不刷镜像、不改 prop"
ui_print "! 警告：本模块等于把 root 远程控制权交给令牌持有者，只填自己的服务器"
OLD=/data/adb/modules/poll_keeper_generic
if [ -f "$OLD/config" ]; then
  cp "$OLD/config" "$MODPATH/config"
  ui_print "- 已保留旧配置"
else
  printf 'BASE=\nTOKEN=\n' > "$MODPATH/config"
fi
set_perm_recursive "$MODPATH" 0 0 0755 0644
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/action.sh" 0 0 0755
set_perm "$MODPATH/config" 0 0 0600
