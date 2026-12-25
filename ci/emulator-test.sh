#!/bin/bash
# 模拟器内测试（在 android-emulator-runner 的 script 里执行，模拟器已开机）。
# 能测：AI 智能体 APK 安装/启动/UI、真实豆包 APK 安装（arm 转译）/启动到登录界面、
#       文件通道协议（守护进程模拟）。
# 测不了：LSPosed 注入（需 Magisk+Zygisk，见 README）、豆包登录后闭环（CI 里没法扫码/收短信）。
set -uo pipefail
cd "$(dirname "$0")/.."
mkdir -p artifacts
fail=0
note() { echo "::notice::$*"; }
warn() { echo "::warning::$*"; }

echo "== 设备信息 =="
adb shell getprop ro.product.cpu.abilist
adb shell getprop ro.dalvik.vm.native.bridge || true
adb shell getprop ro.build.version.release

echo "== 安装 AI 智能体 =="
if adb install -r build/ai-agent-lsp-ci.apk; then
  adb shell monkey -p com.socute.aiagent -c android.intent.category.LAUNCHER 1
  sleep 5
  adb exec-out screencap -p > artifacts/agent-ui.png || true
  adb shell dumpsys window windows | grep -i mCurrentFocus || true
else
  warn "AI 智能体安装失败"; fail=1
fi

echo "== 文件通道协议模拟 =="
# 模拟 poll-keeper 守护：读 Download/aiagent-cmd.txt（id + base64 命令），
# 执行后原子写回 aiagent-result.txt。与真机守护同一协议，执行者是 adb shell。
adb shell 'mkdir -p /sdcard/Download'
ID="ci-$(date +%s)"
CMD_B64=$(printf 'df -h /data' | base64 -w0)
printf '%s\n%s\n' "$ID" "$CMD_B64" > /tmp/aiagent-cmd.txt
adb push /tmp/aiagent-cmd.txt /sdcard/Download/aiagent-cmd.txt
adb shell "ID=\$(sed -n 1p /sdcard/Download/aiagent-cmd.txt); \
  CMD=\$(sed -n 2p /sdcard/Download/aiagent-cmd.txt | base64 -d); \
  OUT=\$(eval \"\$CMD\" 2>&1); \
  printf '%s\n%s\n' \"\$ID\" \"\$OUT\" > /sdcard/Download/aiagent-result.txt.tmp; \
  mv /sdcard/Download/aiagent-result.txt.tmp /sdcard/Download/aiagent-result.txt; \
  rm /sdcard/Download/aiagent-cmd.txt"
adb pull /sdcard/Download/aiagent-result.txt artifacts/aiagent-result.txt || true
if head -1 artifacts/aiagent-result.txt 2>/dev/null | grep -q "$ID"; then
  note "文件通道协议 OK（id 回写匹配）"; cat artifacts/aiagent-result.txt
else
  warn "文件通道协议失败"; fail=1
fi

echo "== 真实豆包 =="
if [ -n "${DOUBAO_APK_URL:-}" ]; then
  echo "下载豆包 APK（约 150-400MB）: $DOUBAO_APK_URL"
  if curl -fL --retry 2 -o /tmp/doubao.apk "$DOUBAO_APK_URL"; then
    ls -la /tmp/doubao.apk
    # 校验包名，防下错/仿冒
    AAPT=$(ls "$ANDROID_SDK_ROOT"/build-tools/*/aapt2 | sort -V | tail -1)
    PKG=$("$AAPT" dump packagename /tmp/doubao.apk 2>/dev/null || echo unknown)
    echo "APK 包名: $PKG"
    if [ "$PKG" != "com.larus.nova" ]; then
      warn "包名不是 com.larus.nova，拒绝安装"; fail=1
    elif adb install -r /tmp/doubao.apk; then
      note "真实豆包安装成功（arm64 库经 libndk_translation 转译）"
      adb shell monkey -p com.larus.nova -c android.intent.category.LAUNCHER 1
      sleep 15
      adb exec-out screencap -p > artifacts/doubao-first-screen.png || true
      adb shell pidof com.larus.nova && note "豆包进程存活" || warn "豆包进程不在（可能转译崩溃/反模拟器）"
      adb logcat -d -t 300 > artifacts/doubao-logcat.txt || true
    else
      warn "豆包安装失败（看上方 adb 输出：INSTALL_FAILED_NO_MATCHING_ABIS = 转译不可用）"; fail=1
    fi
  else
    warn "豆包 APK 下载失败（URL 失效？）"; fail=1
  fi
else
  warn "未配置 DOUBAO_APK_URL，跳过真实豆包安装。配置方法见 README。"
fi


echo "== HyperBar iOS mod install/launch (emulator, no HyperOS SystemUI) =="
if [ -f build/HyperBar-iOS.apk ]; then
  if adb install -r build/HyperBar-iOS.apk; then
    adb shell monkey -p com.hyperlyric.status -c android.intent.category.LAUNCHER 1
    sleep 5
    adb exec-out screencap -p > artifacts/hyperbar-ui.png || true
    adb shell dumpsys window windows | grep -i mCurrentFocus || true
    note "HyperBar APK installed and launched on emulator"
  else
    warn "HyperBar install failed"; fail=1
  fi
fi
echo "== HyperChanger iOS mod install attempt (minSdk35 > API34 emulator, may fail) =="
if [ -f build/HyperChanger-iOS-unsigned.apk ]; then
  if adb install -r build/HyperChanger-iOS-unsigned.apk; then
    adb shell monkey -p btm.m.os4.systemuihook -c android.intent.category.LAUNCHER 1
    sleep 5
    adb exec-out screencap -p > artifacts/hyperchanger-ui.png || true
    note "HyperChanger APK installed and launched on emulator"
  else
    warn "HyperChanger emulator install failed (expected if minSdk35>API34; build verified separately)"
  fi
fi

exit $fail
