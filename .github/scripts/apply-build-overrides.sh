#!/usr/bin/env bash
# ════════════════════════════════════════════════════════════════════════
# GitHub Actions 构建前的「现场改参数」（P18.1）
#
# 目的：不改代码就能出一版定制 APK——版本号、包名、应用名、桌面图标。
# 全部从环境变量读；留空 = 保持仓库里的值。
#
#   INPUT_VERSION_NAME   1.1.1
#   INPUT_VERSION_CODE   3
#   INPUT_APPLICATION_ID com.kernixdev.conest.beta
#   INPUT_APP_NAME       CoNest Beta
#   INPUT_ICON_URL       https://…/icon.png  或  data:image/png;base64,…
#
# 只改这几处，不碰其它源码：
#   app/build.gradle.kts                 → versionName / versionCode / applicationId
#   res/values{,-en,-zh-rTW}/strings.xml → app_name
#   res/drawable-xxxhdpi/ic_launcher_foreground.png ← 图标（同时删掉原来的矢量 xml）
# ════════════════════════════════════════════════════════════════════════
set -euo pipefail

log() { printf '\033[36m==>\033[0m %s\n' "$*"; }

VERSION_NAME="${INPUT_VERSION_NAME:-}"
VERSION_CODE="${INPUT_VERSION_CODE:-}"
APPLICATION_ID="${INPUT_APPLICATION_ID:-}"
APP_NAME="${INPUT_APP_NAME:-}"
ICON_URL="${INPUT_ICON_URL:-}"

GRADLE_FILE="app/build.gradle.kts"

if [ -n "$VERSION_NAME" ]; then
  log "versionName → $VERSION_NAME"
  sed -i -E "s/versionName = \"[^\"]*\"/versionName = \"$VERSION_NAME\"/" "$GRADLE_FILE"
fi

if [ -n "$VERSION_CODE" ]; then
  if ! [[ "$VERSION_CODE" =~ ^[0-9]+$ ]]; then
    echo "::error::version_code 必须是正整数（收到：$VERSION_CODE）"; exit 1
  fi
  log "versionCode → $VERSION_CODE"
  sed -i -E "s/versionCode = [0-9]+/versionCode = $VERSION_CODE/" "$GRADLE_FILE"
fi

if [ -n "$APPLICATION_ID" ]; then
  log "applicationId → $APPLICATION_ID"
  sed -i -E "s/applicationId = \"[^\"]*\"/applicationId = \"$APPLICATION_ID\"/" "$GRADLE_FILE"
fi

if [ -n "$APP_NAME" ]; then
  log "应用名 → $APP_NAME"
  for f in app/src/main/res/values/strings.xml \
           app/src/main/res/values-en/strings.xml \
           app/src/main/res/values-zh-rTW/strings.xml; do
    if [ -f "$f" ]; then
      # XML 转义：& < > 必须换掉，否则资源编译直接失败
      SAFE_NAME=$(printf '%s' "$APP_NAME" | sed -e 's/&/\&amp;/g' -e 's/</\&lt;/g' -e 's/>/\&gt;/g')
      sed -i -E "s#<string name=\"app_name\">[^<]*</string>#<string name=\"app_name\">${SAFE_NAME}</string>#" "$f"
    fi
  done
fi

if [ -n "$ICON_URL" ]; then
  log "替换桌面图标：${ICON_URL:0:48}…"
  TMP="$(mktemp -d)"
  if [[ "$ICON_URL" == data:*base64,* ]]; then
    printf '%s' "${ICON_URL#*base64,}" | base64 -d > "$TMP/icon-src.png"
  else
    curl -fsSL --retry 3 --connect-timeout 15 "$ICON_URL" -o "$TMP/icon-src.png"
  fi
  file "$TMP/icon-src.png" || true

  # 统一成 432×432 的透明 PNG（自适应图标前景安全区：内容缩到 288、四周各留 72）
  if command -v magick >/dev/null 2>&1; then CONV="magick"; elif command -v convert >/dev/null 2>&1; then CONV="convert"; else CONV=""; fi
  if [ -n "$CONV" ]; then
    "$CONV" "$TMP/icon-src.png" -background none -resize 288x288 \
      -gravity center -extent 432x432 "PNG32:$TMP/icon.png"
  else
    echo "::warning::没有 ImageMagick，图标按原尺寸使用（可能不符合自适应图标安全区）"
    cp "$TMP/icon-src.png" "$TMP/icon.png"
  fi

  rm -f app/src/main/res/drawable/ic_launcher_foreground.xml
  mkdir -p app/src/main/res/drawable-xxxhdpi
  cp "$TMP/icon.png" app/src/main/res/drawable-xxxhdpi/ic_launcher_foreground.png
  log "图标已写入 res/drawable-xxxhdpi/ic_launcher_foreground.png（$(stat -c%s "$TMP/icon.png") 字节）"
fi

# 把最终生效的值写回 GITHUB_OUTPUT，后面的步骤与 Release 标题都用它
NAME=$(grep -E '^[[:space:]]*versionName' "$GRADLE_FILE" | head -1 | sed -E 's/.*"([^"]+)".*/\1/')
CODE=$(grep -E '^[[:space:]]*versionCode' "$GRADLE_FILE" | head -1 | tr -dc '0-9')
APPID=$(grep -E '^[[:space:]]*applicationId' "$GRADLE_FILE" | head -1 | sed -E 's/.*"([^"]+)".*/\1/')

if [ -n "${GITHUB_OUTPUT:-}" ]; then
  {
    echo "name=$NAME"
    echo "code=$CODE"
    echo "application_id=$APPID"
  } >> "$GITHUB_OUTPUT"
fi

log "本次构建：$APPID · $NAME ($CODE)"
