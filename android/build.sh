#!/usr/bin/env bash
# 零依赖 APK 构建：aapt2 + javac + d8 + apksigner（不碰 Gradle/Maven）
#
# 工具链查找顺序：
#   1) HERMES_ANDROID_TOOLCHAIN（含 jdk/ 与 android-build/sdk/）
#   2) JAVA_HOME + ANDROID_SDK_ROOT / ANDROID_HOME（CI 常见布局，自动拼成虚拟工具链）
set -euo pipefail
cd "$(dirname "$0")"

TMPTC=""
cleanup() { [ -n "$TMPTC" ] && rm -rf "$TMPTC"; }
trap cleanup EXIT

TC="${HERMES_ANDROID_TOOLCHAIN:-}"
if [ -z "$TC" ]; then
  JH="${JAVA_HOME:-}"
  SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
  if [ -n "$JH" ] && [ -x "$JH/bin/javac" ] && [ -n "$SDK" ] && [ -d "$SDK" ]; then
    TMPTC="$(mktemp -d)"
    ln -s "$JH" "$TMPTC/jdk"
    mkdir -p "$TMPTC/android-build"
    ln -s "$SDK" "$TMPTC/android-build/sdk"
    TC="$TMPTC"
    echo "使用 JAVA_HOME + ANDROID_SDK_ROOT 作为工具链"
  else
    echo "缺少工具链：设置 HERMES_ANDROID_TOOLCHAIN（含 jdk/ 与 android-build/sdk/），或同时设置 JAVA_HOME 与 ANDROID_SDK_ROOT" >&2
    exit 1
  fi
fi

SDKROOT=$TC/android-build/sdk
BT=$(ls -d "$SDKROOT"/build-tools/* 2>/dev/null | sort -V | tail -1)
AJ=$(ls "$SDKROOT"/platforms/*/android.jar 2>/dev/null | sort -V | tail -1)
if [ -z "$BT" ] || [ -z "$AJ" ]; then
  echo "工具链不完整：需要 build-tools 与 platforms（$SDKROOT）" >&2
  exit 1
fi
export PATH=$TC/jdk/bin:$PATH

OUT=../build/android
KS="${HERMES_KS:-hermes-native.jks}"
# 签名口令不写进仓库：优先环境变量，其次本地 .keystore.env（已 gitignore）
[ -f .keystore.env ] && . ./.keystore.env
KS_PASS="${HERMES_KS_PASS:-}"
if [ -z "$KS_PASS" ]; then
  if [ "${GITHUB_ACTIONS:-}" = "true" ]; then
    # CI 只验证「能出包 + 能验签」，用一次性口令，不接触正式签名
    KS_PASS="ci-$(date +%s)-$RANDOM"
    KS="$(mktemp -d)/ci.jks"
    echo "CI 模式：使用临时签名（正式包请设置 HERMES_KS_PASS）"
  else
    echo "缺少签名口令：请设置 HERMES_KS_PASS（或在 android/.keystore.env 里写一行 HERMES_KS_PASS=…，该文件不入库）" >&2
    exit 1
  fi
fi
KS_DN="${HERMES_KS_DN:-CN=Hermes Mobile, O=Hermes Mobile, C=CN}"

# minSdk 从 Manifest 读取，避免脚本与清单不一致
MIN_SDK=$(sed -n 's/.*minSdkVersion="\([0-9]*\)".*/\1/p' AndroidManifest.xml | head -1)
TARGET_SDK=$(sed -n 's/.*targetSdkVersion="\([0-9]*\)".*/\1/p' AndroidManifest.xml | head -1)
MIN_SDK=${MIN_SDK:-26}
TARGET_SDK=${TARGET_SDK:-34}

mkdir -p "$OUT"

echo "[1/6] aapt2 compile"
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"

echo "[2/6] aapt2 link"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJ" --manifest AndroidManifest.xml \
  --java "$OUT/gen" --min-sdk-version "$MIN_SDK" --target-sdk-version "$TARGET_SDK" "$OUT/res.zip"

echo "[3/6] javac"
rm -rf "$OUT/classes" && mkdir -p "$OUT/classes"
"$TC/jdk/bin/javac" --release 11 -classpath "$AJ" -d "$OUT/classes" \
  $(find src ../core/src "$OUT/gen" -name '*.java')

echo "[4/6] d8"
"$BT/d8" --lib "$AJ" --min-api "$MIN_SDK" --output "$OUT" $(find "$OUT/classes" -name '*.class')

echo "[5/6] package"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT" && zip -q unsigned.apk classes.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "[6/6] sign"
if [ ! -f "$KS" ]; then
  "$TC/jdk/bin/keytool" -genkeypair -keystore "$KS" -alias hermes -storepass "$KS_PASS" \
    -keypass "$KS_PASS" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "$KS_DN" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out "$OUT/Hermes-$VERSION.apk" "$OUT/aligned.apk"

echo "OK -> $OUT/Hermes-$VERSION.apk"
DIST="${HERMES_DIST:-}"
if [ -n "$DIST" ] && [ -d "$DIST" ]; then
  cp "$OUT/Hermes-$VERSION.apk" "$DIST/" && echo "已放到 $DIST/Hermes-$VERSION.apk"
fi
"$BT/aapt2" dump badging "$OUT/Hermes-$VERSION.apk" | head -3
"$BT/apksigner" verify --print-certs "$OUT/Hermes-$VERSION.apk" | head -4
