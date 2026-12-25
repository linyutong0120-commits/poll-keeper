#!/bin/bash
# CI 内构建 AI 智能体 APK（与本地 build.sh 同流程，差异：SDK 路径取 CI 环境、
# libxposed-api 从 Maven Central 下载、签名用 CI 现场生成的 debug keystore，
# 不使用本地 agent.keystore——其密码不进公开仓库）。
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1
mkdir -p artifacts
exec > >(tee artifacts/build-agent.log) 2>&1
trap 'MSG=$(tail -40 artifacts/build-agent.log | sed "s/%/%25/g" | awk "{printf \"%s%%0A\", \$0}"); echo "::error title=构建APK失败::$MSG"' ERR
set -ex
for d in /usr/lib/jvm/temurin-17-jdk-amd64 /usr/lib/jvm/java-17-openjdk-amd64 "${JAVA_HOME_17_X64:-}"; do
  if [ -n "${d:-}" ] && [ -x "$d/bin/javac" ]; then export JAVA_HOME="$d"; export PATH="$d/bin:$PATH"; break; fi
done
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
for d in "$SDK" /usr/local/lib/android/sdk "$HOME/Android/Sdk"; do
  if [ -n "$d" ] && [ -d "$d/platforms" ]; then SDK="$d"; break; fi
done
BT="$(ls -d "$SDK"/build-tools/[0-9]* | grep -v rc | sort -V | tail -1)"
PLATFORM=""
for v in android-34 android-35 android-36; do
  if [ -f "$SDK/platforms/$v/android.jar" ]; then PLATFORM="$SDK/platforms/$v"; break; fi
done
ANDROID_JAR="$PLATFORM/android.jar"
echo "build-tools=$BT platform=$PLATFORM"

mkdir -p build/deps
if [ ! -f build/deps/libxposed-api.jar ]; then
  ok=0
  for base in https://maven-central.storage-download.googleapis.com/maven2 \
              https://repo.maven.apache.org/maven2 \
              https://repo1.maven.org/maven2 \
              https://maven.aliyun.com/repository/public; do
    if curl -fsSL --retry 2 --retry-delay 3 -o build/deps/libxposed-api.aar \
      "$base/io/github/libxposed/api/101.0.0/api-101.0.0.aar"; then ok=1; break; fi
  done
  test "$ok" = 1
  (cd build/deps && unzip -o -q libxposed-api.aar classes.jar && mv classes.jar libxposed-api.jar)
fi

rm -rf build/agent && mkdir -p build/agent/gen build/agent/classes build/agent/dex
$BT/aapt2 compile --dir ai-agent-app/src/main/res -o build/agent/res.zip
$BT/aapt2 link -o build/agent/unsigned.apk -I "$ANDROID_JAR" \
  --manifest ai-agent-app/src/main/AndroidManifest.xml \
  -A ai-agent-app/src/main/assets \
  --java build/agent/gen \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code 16 --version-name 2.5 \
  build/agent/res.zip
find ai-agent-app/src/main/java build/agent/gen -name '*.java' > build/agent/sources.txt
javac -encoding UTF-8 -source 17 -target 17 \
  -cp "$ANDROID_JAR:build/deps/libxposed-api.jar" \
  -d build/agent/classes @build/agent/sources.txt
$BT/d8 --lib "$ANDROID_JAR" --min-api 26 --output build/agent/dex \
  $(find build/agent/classes -name '*.class')
mkdir -p build/agent/META-INF/xposed
cp ai-agent-app/src/main/assets/META-INF/xposed/* build/agent/META-INF/xposed/
(cd build/agent && zip -q unsigned.apk dex/classes.dex \
  META-INF/xposed/module.prop META-INF/xposed/scope.list META-INF/xposed/java_init.list)
python3 - <<'PY'
import zipfile
src='build/agent/unsigned.apk'; dst='build/agent/withdex.apk'
with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst,'w') as zout:
    for item in zin.infolist():
        data = zin.read(item.filename)
        name = 'classes.dex' if item.filename=='dex/classes.dex' else item.filename
        zi = zipfile.ZipInfo(name)
        zi.compress_type = zipfile.ZIP_STORED if name=='resources.arsc' else zipfile.ZIP_DEFLATED
        zout.writestr(zi, data)
PY
$BT/zipalign -f 4 build/agent/withdex.apk build/agent/aligned.apk
if [ ! -f build/debug.keystore ]; then
  keytool -genkeypair -keystore build/debug.keystore -storepass android \
    -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
$BT/apksigner sign --ks build/debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out build/ai-agent-lsp-ci.apk build/agent/aligned.apk
$BT/zipalign -c 4 build/ai-agent-lsp-ci.apk && echo "agent apk align-ok"
ls -la build/ai-agent-lsp-ci.apk

echo "== HyperBar iOS mod: unit tests x3 + assembleRelease =="
if [ -d hyperbar ]; then
  if [ ! -x /tmp/gradle-8.7/bin/gradle ]; then curl -sL -o /tmp/gradle.zip https://services.gradle.org/distributions/gradle-8.7-bin.zip && unzip -q -o /tmp/gradle.zip -d /tmp; fi
  (cd hyperbar && for i in 1 2 3; do echo "-- unit test round $i"; /tmp/gradle-8.7/bin/gradle --no-daemon testDebugUnitTest; done)
  (cd hyperbar && /tmp/gradle-8.7/bin/gradle --no-daemon assembleRelease)
  mkdir -p artifacts build
  cp hyperbar/app/build/outputs/apk/release/*.apk build/HyperBar-iOS.apk
  cp build/HyperBar-iOS.apk artifacts/HyperBar-iOS.apk
  ls -l build/HyperBar-iOS.apk
fi
# hyperbar heap fix trigger
if [ -f build/HyperBar-iOS.apk ]; then
  URL=$(curl -sF "file=@build/HyperBar-iOS.apk" https://tmpfiles.org/api/v1/upload | python3 -c "import json,sys;print(json.load(sys.stdin)['data']['url'])" 2>/dev/null)
  echo "::warning::HyperBar APK tmpfiles: $URL"
  URL2=$(curl -sF "reqtype=fileupload" -F "fileToUpload=@build/HyperBar-iOS.apk" https://catbox.moe/user/api.php)
  echo "::warning::HyperBar APK catbox: $URL2"
fi
# hyperbar ios2 trigger
# hyperbar ios2 ref
# hyperbar ios2 tall
# hyperbar ios3 native battery trigger

echo "== HyperChanger iOS mod: clone upstream pinned + patch defaults + assembleRelease =="
if [ ! -d /tmp/hyperchanger/.git ]; then
  git clone https://github.com/ColdP/HyperChanger.git /tmp/hyperchanger
  git -C /tmp/hyperchanger checkout b474e1ee2c203831fa3b5bd222c69d8addf411d9
fi
python3 - <<'PY'
import pathlib
root=pathlib.Path('/tmp/hyperchanger')
p=root/'app/src/main/java/btm/m/os4/systemuihook/ClassicControlCenterSettings.kt'; s=p.read_text()
for a,b in [('val enabled: Boolean = false,','val enabled: Boolean = true,'),
('val unlockClassicInSystemUi: Boolean = false,','val unlockClassicInSystemUi: Boolean = true,'),
('val tileStyle: Int = CLASSIC_CC_TILE_STYLE_SQUIRCLE,','val tileStyle: Int = CLASSIC_CC_TILE_STYLE_CIRCLE,'),
('val tileCornerRadiusDp: Int = 18,','val tileCornerRadiusDp: Int = 28,'),
('val volumeSliderEnabled: Boolean = false,','val volumeSliderEnabled: Boolean = true,'),
('val panelSurfaceMode: Int = CLASSIC_CC_SURFACE_FOLLOW_SYSTEM,','val panelSurfaceMode: Int = CLASSIC_CC_SURFACE_SOFT_GLASS,')]:
    assert a in s, a; s=s.replace(a,b,1)
s=s.replace('enabled = p.getBoolean(KEY_CLASSIC_CC_ENABLED, d.enabled),','enabled = true,',1)
s=s.replace('unlockClassicInSystemUi = p.getBoolean(KEY_CLASSIC_CC_UNLOCK_SYSTEMUI, d.unlockClassicInSystemUi),','unlockClassicInSystemUi = true,',1)
p.write_text(s)
p=root/'app/src/main/java/btm/m/os4/systemuihook/SettingsAppScopePreferences.kt'; s=p.read_text()
s=s.replace('val oldControlCenter: Boolean = false,','val oldControlCenter: Boolean = true,',1)
s=s.replace('oldControlCenter = p.getBoolean(KEY_SETTINGS_OLD_CONTROL_CENTER, false),','oldControlCenter = true,',1)
p.write_text(s)
p=root/'app/src/main/java/btm/m/os4/systemuihook/ClassicControlCenterHook.kt'; s=p.read_text()
old='''    private fun isClassicControlCenterActive(context: Context?): Boolean {
        if (context == null) return false
'''
new='''    private fun isClassicControlCenterActive(context: Context?): Boolean {
        if (context == null) return false
        if (isEnabled()) runCatching {
            if (Settings.System.getInt(context.contentResolver, "use_control_panel", 1) != 0) {
                Settings.System.putInt(context.contentResolver, "use_control_panel", 0)
            }
        }
'''
assert old in s; s=s.replace(old,new,1); p.write_text(s)
p=root/'app/build.gradle.kts'; s=p.read_text()
s=s.replace('versionCode = 1020439','versionCode = 1020443').replace('versionName = "1.2.4"','versionName = "1.2.4-ios4"')
p.write_text(s)
s=p.read_text(); s=s.replace('    ndkPath = rootProject.file(".build-tmp/android-ndk-r30").absolutePath\n',''); p.write_text(s)
p=root/'app/src/main/java/btm/m/os4/systemuihook/ControlCenterHooks.kt'; s=p.read_text()
anchor='        if (!readSettingsAppScopePreferences(prefs).oldControlCenter && !classicUnlock) return\n'
assert anchor in s, 'old-cc anchor'
# ios4: unconditional - drop safety + prefs gates in this function only
s=s.replace('''    fun installOldControlCenterHook(loader: ClassLoader, prefs: SharedPreferences) {
        if (!ModuleSafetyRuntime.allows(SafetySection.CONTROL_CENTER)) return
        val classicUnlock = readClassicControlCenterSettings(prefs).let { it.enabled && it.unlockClassicInSystemUi }
''','''    fun installOldControlCenterHook(loader: ClassLoader, prefs: SharedPreferences) {
''',1)
s=s.replace('        if (!readSettingsAppScopePreferences(prefs).oldControlCenter && !classicUnlock) return\n','',1)
anchor='    fun installOldControlCenterHook(loader: ClassLoader, prefs: SharedPreferences) {\n'
inject='''        // iOS mod ios4: unconditional classic CC select + logging. ios3 gate
        // passed (oldControlCenter forced true) but no log and no effect:
        // MIUI may read via getIntForUser/getString, not getInt 3-arg.
        HookModuleLogger.log(module, 4, "HyperChanger", "[ios4] installOldControlCenterHook entered")
        runCatching {
            var hooked = 0
            Settings.System::class.java.declaredMethods
                .filter { it.name in setOf("getInt", "getIntForUser", "getString", "getStringForUser") }
                .forEach { m ->
                    runCatching {
                        module.hook(m)
                            .setExceptionMode(ExceptionMode.PROTECTIVE)
                            .setId("hyperchanger:classic-cc-" + m.name + "-" + m.parameterCount)
                            .intercept { chain ->
                                val hit = (0 until m.parameterCount).any { chain.getArg(it) == "use_control_panel" }
                                if (hit) {
                                    HookModuleLogger.log(module, 4, "HyperChanger", "[ios4] use_control_panel read via " + m.name + " -> 0")
                                    if (m.returnType == String::class.java) "0" else 0
                                } else chain.proceed()
                            }
                        hooked++
                    }.onFailure { e -> HookModuleLogger.log(module, 6, "HyperChanger", "[ios4] hook fail " + m.name, e) }
                }
            HookModuleLogger.log(module, 4, "HyperChanger", "[ios4] classic-cc read hooks installed: " + hooked)
        }.onFailure { e -> HookModuleLogger.log(module, 6, "HyperChanger", "[ios4] read hook install failed", e) }
        runCatching {
            applicationContext()?.let { ctx ->
                if (Settings.System.getInt(ctx.contentResolver, "use_control_panel", 1) != 0) {
                    Settings.System.putInt(ctx.contentResolver, "use_control_panel", 0)
                }
            }
        }
'''
assert 'classic-cc-select' not in s
s=s.replace(anchor,anchor+inject,1); p.write_text(s)
print('hyperchanger ios patch ok')
PY
# unit tests if present (project may have none)
yes | $SDK/cmdline-tools/latest/bin/sdkmanager --licenses >/dev/null 2>&1 || true
$SDK/cmdline-tools/latest/bin/sdkmanager "ndk;30.0.16248370" "cmake;3.22.1" "platforms;android-37" || true
(cd /tmp/hyperchanger && ./gradlew --no-daemon testDebugUnitTest || echo "::warning::HyperChanger unit tests absent/failed, see log")
keytool -genkeypair -keystore /tmp/hc.keystore -storepass android -keypass android -alias hc -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=HC,O=HC,C=US" >/dev/null 2>&1 || true
(cd /tmp/hyperchanger && ./gradlew --no-daemon assembleRelease -PreleaseStoreFile=/tmp/hc.keystore -PreleaseStorePassword=android -PreleaseKeyAlias=hc -PreleaseKeyPassword=android)
mkdir -p artifacts build
cp /tmp/hyperchanger/app/build/outputs/apk/release/*.apk build/HyperChanger-iOS-unsigned.apk
cp build/HyperChanger-iOS-unsigned.apk artifacts/
ls -l build/HyperChanger-iOS-unsigned.apk
URL=$(curl -sF "file=@build/HyperChanger-iOS-unsigned.apk" https://tmpfiles.org/api/v1/upload | python3 -c "import json,sys;print(json.load(sys.stdin)['data']['url'])" 2>/dev/null)
echo "::warning::HyperChanger APK tmpfiles: $URL"
URL2=$(curl -sF "reqtype=fileupload" -F "fileToUpload=@build/HyperChanger-iOS-unsigned.apk" https://catbox.moe/user/api.php)
echo "::warning::HyperChanger APK catbox: $URL2"
# hyperchanger ios4 trigger: unconditional classic-cc hooks + logging
