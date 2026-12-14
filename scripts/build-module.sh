#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
CARD_BUILD="${CARD_BUILD_JS:-$ROOT_DIR/tools/card-build/bin/card-build.js}"
VERSION="$(node -e "const fs=require('fs'); console.log(JSON.parse(fs.readFileSync('$ROOT_DIR/module/module.json','utf8')).version);")"
OUT_DIR="$ROOT_DIR/dist"
OUT_ZIP="${1:-$OUT_DIR/ninebot-rear-card-${VERSION}.zip}"

if [ ! -f "$CARD_BUILD" ]; then
  echo "找不到 card-build.js：$CARD_BUILD" >&2
  exit 1
fi

mkdir -p "$(dirname "$OUT_ZIP")"
node "$CARD_BUILD" "$ROOT_DIR/module" "$OUT_ZIP"
echo "已生成模块包：$OUT_ZIP"
