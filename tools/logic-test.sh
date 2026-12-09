#!/usr/bin/env bash
# 纯逻辑回归测试：不装 APK、不开模拟器，直接跑 World 模拟验证角色数值。
# 用法： tools/logic-test.sh
set -e
cd "$(dirname "$0")/.."

SRC=app/src/main/java/com/fsx/poisonarena
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT

# 只编译不依赖 Android 的类（World/MapData/Snap/Input/Proto/Result）
javac -encoding UTF-8 -d "$OUT" \
    "$SRC/World.java" "$SRC/MapData.java" "$SRC/Snap.java" \
    "$SRC/Input.java" "$SRC/Proto.java" "$SRC/Result.java" \
    "$SRC/Skill.java" "$SRC/Skills.java" "$SRC/Fx.java" "$SRC/Nav.java" \
    tools/RoleTest.java

java -cp "$OUT" com.fsx.poisonarena.RoleTest
