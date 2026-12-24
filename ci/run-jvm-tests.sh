#!/bin/bash
# JVM 单测（50 项）：与本地 test/run-tests.sh 同内容，CI 路径适配。
set -euo pipefail
cd "$(dirname "$0")/.."
SDK="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
PLATFORM="$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)"
ANDROID_JAR="$PLATFORM/android.jar"
SRC=ai-agent-app/src/main/java/com/socute/aiagent
mkdir -p build/deps build/test/classes
if [ ! -f build/deps/json.jar ]; then
  curl -fsSL -o build/deps/json.jar \
    https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar
fi
if [ ! -f build/deps/libxposed-api.jar ]; then
  curl -fsSL -o build/deps/libxposed-api.aar \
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
  -cp "$ANDROID_JAR:build/deps/libxposed-api.jar" \
  -d build/test/full @build/test/sources.txt
echo "全源码编译 OK"
