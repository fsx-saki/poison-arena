#!/usr/bin/env bash
# 服务器端（无头）构建：把同一份纯逻辑核心 + GameServer 打成一个 jar，跑在 VPS 的 JRE 上。
# 用法： server/build.sh
set -euo pipefail
cd "$(dirname "$0")/.."

SRC=app/src/main/java/com/fsx/poisonarena
OUT=server/out
JAVAC=$(command -v javac || true)
if [ -z "$JAVAC" ] && [ -x "$JAVA_HOME/bin/javac" ]; then JAVAC="$JAVA_HOME/bin/javac"; fi
if [ -z "$JAVAC" ]; then echo "找不到 javac"; exit 1; fi

rm -rf "$OUT"
mkdir -p "$OUT/classes"

"$JAVAC" --release 17 -encoding UTF-8 -nowarn -d "$OUT/classes" \
    "$SRC/World.java" "$SRC/MapData.java" "$SRC/Snap.java" "$SRC/Input.java" \
    "$SRC/Proto.java" "$SRC/Result.java" "$SRC/Skill.java" "$SRC/Skills.java" \
    "$SRC/Fx.java" "$SRC/Nav.java" "$SRC/Session.java" "$SRC/GameServer.java" \
    server/stub/android/util/Log.java \
    server/ArenaMain.java

# 用 jar 打包（class 版本 61 = Java 17，VPS 上 JRE 17/21 都能跑）
JAR=$(command -v jar || true)
if [ -z "$JAR" ] && [ -x "$JAVA_HOME/bin/jar" ]; then JAR="$JAVA_HOME/bin/jar"; fi
"$JAR" --create --file "$OUT/arena-server.jar" \
    --main-class com.fsx.poisonarena.ArenaMain -C "$OUT/classes" .

ls -l "$OUT/arena-server.jar"
