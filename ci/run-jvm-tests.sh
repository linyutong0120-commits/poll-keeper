#!/bin/bash
# JVM 单测（50 项）：与本地 test/run-tests.sh 同内容，CI 路径适配。
# 失败时把日志尾部写进 Step Summary 与 artifacts，便于无日志权限时定位。
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1
mkdir -p artifacts
LOG=artifacts/jvm-test.log
exec > >(tee "$LOG") 2>&1
set -x
fail() {
  echo "FAILED at line $1"
  if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
    { echo '## JVM 单测失败日志（尾部）'; echo '```'; tail -60 "$LOG"; echo '```'; } >> "$GITHUB_STEP_SUMMARY"
  fi
  MSG=$(tail -40 "$LOG" | sed 's/%/%25/g' | awk '{printf "%s%%0A", $0}')
  echo "::error title=JVM单测失败::$MSG" 
  exit 1
}
trap 'fail $LINENO' ERR
set -e
# 锁定 JDK17（本地验证环境）；runner 默认 JDK 可能更高，行为有差异
for d in /usr/lib/jvm/temurin-17-jdk-amd64 /usr/lib/jvm/java-17-openjdk-amd64 "${JAVA_HOME_17_X64:-}"; do
  if [ -n "${d:-}" ] && [ -x "$d/bin/javac" ]; then export JAVA_HOME="$d"; export PATH="$d/bin:$PATH"; break; fi
done
java -version
javac -version
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
for d in "$SDK" /usr/local/lib/android/sdk "$HOME/Android/Sdk"; do
  if [ -n "$d" ] && [ -d "$d/platforms" ]; then SDK="$d"; break; fi
done
echo "SDK=$SDK"
ls "$SDK/platforms" || true
PLATFORM=""
for v in android-34 android-35 android-36; do
  if [ -f "$SDK/platforms/$v/android.jar" ]; then PLATFORM="$SDK/platforms/$v"; break; fi
done
if [ -z "$PLATFORM" ]; then
  PLATFORM="$(ls -d "$SDK"/platforms/android-[0-9]* 2>/dev/null | grep -v beta | sort -V | tail -1 || true)"
fi
if [ -z "$PLATFORM" ]; then
  echo "无 platform，尝试 sdkmanager 安装 android-34"
  yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" "platforms;android-34" || true
  PLATFORM="$SDK/platforms/android-34"
fi
ANDROID_JAR="$PLATFORM/android.jar"
echo "ANDROID_JAR=$ANDROID_JAR"
test -f "$ANDROID_JAR"
SRC=ai-agent-app/src/main/java/com/socute/aiagent
mkdir -p build/deps build/test/classes
# Maven Central 对 runner IP 限流 429，多镜像兜底
fetch() { # $1=输出 $2=仓库相对路径
  local out="$1" rel="$2" base
  for base in https://maven-central.storage-download.googleapis.com/maven2 \
              https://repo.maven.apache.org/maven2 \
              https://repo1.maven.org/maven2 \
              https://maven.aliyun.com/repository/public; do
    echo "fetch $base/$rel"
    if curl -fsSL --retry 2 --retry-delay 3 -o "$out" "$base/$rel"; then return 0; fi
  done
  return 1
}
if [ ! -f build/deps/json.jar ]; then
  fetch build/deps/json.jar org/json/json/20240303/json-20240303.jar
fi
if [ ! -f build/deps/libxposed-api.jar ]; then
  fetch build/deps/libxposed-api.aar io/github/libxposed/api/101.0.0/api-101.0.0.aar
  (cd build/deps && unzip -o -q libxposed-api.aar classes.jar && mv classes.jar libxposed-api.jar)
fi
javac -encoding UTF-8 -cp "build/deps/json.jar:$ANDROID_JAR" -d build/test/classes \
  $SRC/CommandParser.java $SRC/Agent.java $SRC/Shell.java $SRC/OpLog.java $SRC/FileChannel.java \
  ai-agent-test/src/TestMain.java
# CI 无免密 su（本地 root 环境 su 直通）：垫片把 su 转发到 sh，测 Shell 逻辑本身
mkdir -p build/fakebin
printf '#!/bin/sh\nexec /bin/sh "$@"\n' > build/fakebin/su
chmod +x build/fakebin/su
export PATH="$PWD/build/fakebin:$PATH"
LANG=C.UTF-8 java -Xmx512m -Dfile.encoding=UTF-8 \
  -cp "build/test/classes:build/deps/json.jar:$ANDROID_JAR" TestMain
mkdir -p build/test/full
find ai-agent-app/src/main/java -name '*.java' > build/test/sources.txt
javac -encoding UTF-8 -source 17 -target 17 \
  -cp "$ANDROID_JAR:build/deps/libxposed-api.jar:build/deps/json.jar" \
  -d build/test/full @build/test/sources.txt
echo "全源码编译 OK"
