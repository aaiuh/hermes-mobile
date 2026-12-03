#!/usr/bin/env bash
# 一键发版：构建 → 校验 → 提交 → 打 tag → 建 Release → 清理旧 Release（只留最近 3 个）
#
# 用法：HERMES_ANDROID_TOOLCHAIN=... HERMES_KS_PASS=... scripts/release.sh 1.12
# 前置：android/AndroidManifest.xml 里的 versionName/versionCode 已按规则改好
set -euo pipefail
cd "$(dirname "$0")/.."

VERSION="${1:?用法: release.sh <版本，例如 1.12>}"
KEEP_RELEASES="${KEEP_RELEASES:-3}"
REPO="${REPO:-aaiuh/hermes-mobile}"

echo "== 1/5 构建 =="
VERSION="$VERSION" bash android/build.sh

echo "== 2/5 校验 =="
bash scripts/verify-apk.sh "build/android/Hermes-$VERSION.apk" "$VERSION"

echo "== 3/5 放入 dist =="
mkdir -p dist
cp "build/android/Hermes-$VERSION.apk" dist/
find dist -maxdepth 1 -name 'Hermes-*.apk' ! -name "Hermes-$VERSION.apk" -delete
ls -la dist/

echo "== 4/5 提交并推送 =="
git add -A
git -c user.name=aaiuh -c user.email=aaiuh@users.noreply.github.com \
  commit -m "$VERSION: 发布" || echo "（没有改动可提交）"
git push origin main

echo "== 5/5 建 Release 并清理旧版本 =="
if [ -n "${GH_TOKEN:-}" ]; then
  gh release create "v$VERSION" "dist/Hermes-$VERSION.apk" --repo "$REPO" \
    --title "Hermes Mobile $VERSION" --notes-file "${NOTES_FILE:-/dev/stdin}" </dev/null || true
  # 只保留最近 N 个 release
  mapfile -t TAGS < <(gh release list --repo "$REPO" --limit 100 --json tagName --jq '.[].tagName')
  if [ "${#TAGS[@]}" -gt "$KEEP_RELEASES" ]; then
    for t in "${TAGS[@]:$KEEP_RELEASES}"; do
      echo "清理旧版本 $t"
      gh release delete "$t" --repo "$REPO" --yes --cleanup-tag
    done
  fi
  gh release list --repo "$REPO" --limit 10
else
  echo "未设置 GH_TOKEN，跳过发布（APK 已在 dist/）"
fi
