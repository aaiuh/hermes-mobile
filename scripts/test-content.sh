#!/usr/bin/env bash
# ContentFormat 纯逻辑测试（不需要设备）。
# 覆盖「图片刷新后变一大串字符」的修复：data URI 与降级路径必须从正文剥掉。
set -euo pipefail
cd "$(dirname "$0")/.."
TC="${HERMES_ANDROID_TOOLCHAIN:-/vol1/devtools}"
export JAVA_HOME="$TC/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
export LANG=C.UTF-8
AJ=$(ls "$TC"/android-build/sdk/platforms/*/android.jar | sort -V | tail -1)
OUT=$(mktemp -d "${TMPDIR:-/tmp}/cf-test-XXXXXX")
mkdir -p "$OUT"
javac -nowarn -encoding UTF-8 -classpath "$AJ" -d "$OUT" \
  android/src/app/hermesmobile/ContentFormat.java \
  android/src/app/hermesmobile/ContentFormatTest.java \
  android/src/app/hermesmobile/TdToast.java \
  android/src/app/hermesmobile/TdUi.java \
  android/src/app/hermesmobile/TdIcon.java
java -cp "$OUT:$AJ" app.hermesmobile.ContentFormatTest
