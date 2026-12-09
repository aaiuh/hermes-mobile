#!/usr/bin/env bash
# 校验出包结果：版本号、minSdk、签名证书是否齐全，用于 CI 与发版前自检。
# 用法：scripts/verify-apk.sh <apk 路径> [期望版本名]
set -euo pipefail

APK="${1:?用法: verify-apk.sh <apk> [期望版本]}"
WANT="${2:-}"

TC="${HERMES_ANDROID_TOOLCHAIN:-}"
if [ -n "$TC" ] && [ -x "$TC/jdk/bin/java" ]; then
  export PATH="$TC/jdk/bin:$PATH"
elif [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
  export PATH="$JAVA_HOME/bin:$PATH"
fi
if [ -n "$TC" ]; then
  BT=$(ls -d "$TC"/android-build/sdk/build-tools/* 2>/dev/null | sort -V | tail -1)
else
  SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
  BT=$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1)
fi
[ -n "$BT" ] && [ -x "$BT/aapt2" ] || { echo "找不到 build-tools（设置 HERMES_ANDROID_TOOLCHAIN 或 ANDROID_SDK_ROOT）" >&2; exit 1; }

BADGING=$("$BT/aapt2" dump badging "$APK")
PKG=$(echo "$BADGING" | sed -n "s/^package: name='\([^']*\)'.*versionCode='\([0-9]*\)'.*versionName='\([^']*\)'.*/\1 \2 \3/p" | head -1)
NAME=$(echo "$PKG" | awk '{print $1}')
CODE=$(echo "$PKG" | awk '{print $2}')
VER=$(echo "$PKG" | awk '{print $3}')
MIN=$(echo "$BADGING" | sed -n "s/^minSdkVersion:'\([0-9]*\)'.*/\1/p" | head -1)

echo "包名: $NAME"
echo "版本: $VER (versionCode $CODE)"
echo "minSdk: $MIN"

fail=0
[ "$NAME" = "app.hermesmobile" ] || { echo "✗ 包名不符：$NAME"; fail=1; }
if [ -n "$WANT" ]; then
  [ "$VER" = "$WANT" ] || { echo "✗ 版本名不符：$VER != $WANT"; fail=1; }
  # versionCode = 主版本 × 100 + 次版本（1.0 → 100、1.1 → 101）
  EXPECT_CODE=$(( $(echo "$WANT" | cut -d. -f1) * 100 + $(echo "$WANT" | cut -d. -f2) ))
  [ "$CODE" = "$EXPECT_CODE" ] || { echo "✗ versionCode 不符：$CODE != $EXPECT_CODE（规则：主×100+次）"; fail=1; }
fi
[ "$MIN" = "26" ] || { echo "✗ minSdk 应为 26，实际 $MIN"; fail=1; }

if "$BT/apksigner" verify --print-certs "$APK" >/tmp/apkverify.$$ 2>&1; then
  echo "签名: $(grep -m1 'SHA-256 digest' /tmp/apkverify.$$ | sed 's/.*: //')"
else
  echo "✗ 签名校验失败"; cat /tmp/apkverify.$$; fail=1
fi

if grep -q "V3.0 Signer\|V2.0 Signer" /tmp/apkverify.$$; then :; else echo "✗ 缺少 v2/v3 签名"; fail=1; fi
rm -f /tmp/apkverify.$$

if [ "$fail" -ne 0 ]; then echo "校验未通过"; exit 1; fi
echo "✓ 校验通过"
