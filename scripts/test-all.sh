#!/usr/bin/env bash
# 全量离线测试（不需要设备 / 模拟器）。
#
# 覆盖：
#   core 协议层  : ProtocolTest / HttpTest / DeltaMergerTest / UrlsTest
#   UI 层逻辑    : ContentFormatTest（图片剥离）/ OutboxStoreTest（队列落盘）
#                  SentImageIndexTest（图片副本索引）/ StatusTextTest（顶栏状态优先级）
#   网关行为（可选）: ReuseTest（连接复用）/ InterjectTest（插话发送不打断当前回合）
#
# 用法：bash scripts/test-all.sh
set -euo pipefail
cd "$(dirname "$0")/.."

TC="${HERMES_ANDROID_TOOLCHAIN:-/vol1/devtools}"
export JAVA_HOME="$TC/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
export LANG=C.UTF-8 LC_ALL=C.UTF-8
AJ=$(ls "$TC"/android-build/sdk/platforms/*/android.jar | sort -V | tail -1)

OUT=$(mktemp -d "${TMPDIR:-/tmp}/hermes-tests-XXXXXX")
mkdir -p "$OUT/core" "$OUT/ui"

echo "== 编译 core + host 探针 =="
find core/src host -name '*.java' | sed 's/.*/"&"/' > "$OUT/srcs.txt"
javac -nowarn -encoding UTF-8 -d "$OUT/core" "@$OUT/srcs.txt"

echo
echo "== core 协议层 =="
fail=0
run_core() {
  printf "  %-24s " "$1"
  if java -cp "$OUT/core" "$2"; then :; else fail=$((fail+1)); fi
}
run_core "ProtocolTest"   ProtocolTest
run_core "HttpTest"       app.hermesmobile.core.HttpTest
run_core "DeltaMergerTest" DeltaMergerTest
run_core "UrlsTest"       UrlsTest

echo
echo "== UI 层逻辑（不依赖设备） =="
javac -nowarn -encoding UTF-8 -classpath "$AJ" -d "$OUT/ui" \
  android/src/app/hermesmobile/ContentFormat.java \
  android/src/app/hermesmobile/ContentFormatTest.java \
  android/src/app/hermesmobile/TdToast.java \
  android/src/app/hermesmobile/TdUi.java \
  android/src/app/hermesmobile/TdIcon.java \
  android/src/app/hermesmobile/OutboxStore.java \
  android/src/app/hermesmobile/OutboxStoreTest.java \
  android/src/app/hermesmobile/SentImageIndex.java \
  android/src/app/hermesmobile/SentImageIndexTest.java \
  android/src/app/hermesmobile/StatusText.java \
  android/src/app/hermesmobile/StatusTextTest.java \
  android/src/app/hermesmobile/PrefKeys.java

printf "  %-24s " "ContentFormatTest"
java -cp "$OUT/ui:$AJ" app.hermesmobile.ContentFormatTest || fail=$((fail+1))
printf "  %-24s " "OutboxStoreTest"
java -cp "$OUT/ui:$AJ" app.hermesmobile.OutboxStoreTest || fail=$((fail+1))
printf "  %-24s " "SentImageIndexTest"
java -cp "$OUT/ui:$AJ" app.hermesmobile.SentImageIndexTest || fail=$((fail+1))
printf "  %-24s " "StatusTextTest"
java -cp "$OUT/ui:$AJ" app.hermesmobile.StatusTextTest || fail=$((fail+1))

echo
echo "== 网关行为测试（需要网关，可选） =="
if [ -n "${HERMES_TEST_BASE:-}" ]; then
  printf "  %-24s " "ReuseTest"
  if java -cp "$OUT/core" ReuseTest "${HERMES_TEST_BASE}" "${HERMES_TEST_USER:-}" "${HERMES_TEST_PASS:-}"; then :; else fail=$((fail+1)); fi
  printf "  %-24s " "InterjectTest"
  if java -cp "$OUT/core" InterjectTest "${HERMES_TEST_BASE}" "${HERMES_TEST_USER:-}" "${HERMES_TEST_PASS:-}"; then :; else fail=$((fail+1)); fi
else
  echo "  跳过（未设置 HERMES_TEST_BASE / HERMES_TEST_USER / HERMES_TEST_PASS）"
  echo "  例：HERMES_TEST_BASE=http://127.0.0.1:9120 HERMES_TEST_USER=u HERMES_TEST_PASS=p bash scripts/test-all.sh"
fi

echo
if [ "$fail" -eq 0 ]; then
  echo "全部测试通过 ✅"
else
  echo "有 $fail 个套件失败 ❌"
  exit 1
fi
