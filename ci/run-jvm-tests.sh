#!/bin/bash
# JVM 单测（50 项）：与本地 test/run-tests.sh 同内容，CI 路径适配。
set -euo pipefail
set -x
# 锁定 JDK17（本地验证环境）；runner 默认 JDK 可能更高，行为有差异
for d in /usr/lib/jvm/temurin-17-jdk-amd64 /usr/lib/jvm/java-17-openjdk-amd64 "${JAVA_HOME_17_X64:-}"; do
  if [ -n "${d:-}" ] && [ -x "$d/bin/javac" ]; then export JAVA_HOME="$d"; export PATH="$d/bin:$PATH"; break; fi
done
java -version
javac -version
cd "$(dirname "$0")/.."
SDK="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
PLATFORM="$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)"
ANDROID_JAR="$PLATFORM/android.jar"
SRC=ai-agent-app/src/main/java/com/socute/aiagent
mkdir -p build/deps build/test/classes
if [ ! -f build/deps/json.jar ]; then
  curl -fsSL --retry 3 --retry-delay 5 -o build/deps/json.jar \
    https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar
fi
if [ ! -f build/deps/libxposed-api.jar ]; then
  curl -fsSL --retry 3 --retry-delay 5 -o build/deps/libxposed-api.aar \
    https://repo1.maven.org/maven2/io/github/libxposed/api/101.0.0/api-101.0.0.aar
  (cd build/deps && unzip -o -q libxposed-api.aar classes.jar && mv classes.jar libxposed-api.jar)
fi
javac -encoding UTF-8 -cp "build/deps/json.jar:$ANDROID_JAR" -d build/test/classes \
  $SRC/CommandParser.java $SRC/Agent.java $SRC/Shell.java $SRC/OpLog.java $SRC/FileChannel.java \
  ai-agent-test/src/TestMain.java
LANG=C.UTF-8 java -Xmx512m -Dfile.encoding=UTF-8 \
  -cp "build/test/classes:build/deps/json.jar:$ANDROID_JAR" TestMain
mkdir -p build/test/full
find ai-agent-app/src/main/java -name '*.java' > build/test/sources.txt
javac -encoding UTF-8 -source 17 -target 17 \
  -cp "$ANDROID_JAR:build/deps/libxposed-api.jar:build/deps/json.jar" \
  -d build/test/full @build/test/sources.txt
echo "全源码编译 OK"
