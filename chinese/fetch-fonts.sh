#!/usr/bin/env bash
# 准备中文化 rootfs 用的 Noto Sans CJK SC 字体（Regular + Bold）
#
#  1. 下载完整字体（固定 notofonts/noto-cjk 提交 + sha256 校验）
#  2. 用 fonttools 做子集化：只保留 常用拉丁/标点 + CJK 统一汉字(U+4E00-9FFF) 等区块
#     → 每份从 ~16MB 降到 ~6MB，避免把 APK 撑大 30MB
#
# 用法: fetch-fonts.sh [输出目录，默认 脚本目录/fonts]
# 依赖: curl, python3（含 fontTools.subset，缺则 pip install fonttools）
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEST="${1:-$HERE/fonts}"
RAW="$DEST/raw"

# 固定到 notofonts/noto-cjk 的一个提交，保证产物可复现
PIN="f8d157532fbfaeda587e826d4cd5b21a49186f7c"
BASE="https://cdn.jsdelivr.net/gh/notofonts/noto-cjk@${PIN}/Sans/OTF/SimplifiedChinese"

# 保留的 Unicode 区块：基本拉丁 / 拉丁补充 / 常用标点 / CJK 标点 / 部首区 / 汉字 / 全角
# 也含 日文假名 / CJK 扩展 A（生僻字），不然日文游戏与生僻字仍会豆腐块
UNICODES="U+0020-007E,U+00A0-00FF,U+2000-206F,U+2E80-2EFF,U+3000-303F,U+3040-30FF,U+31F0-31FF,U+4E00-9FFF,U+FE30-FE4F,U+FF00-FFEF"

declare -A SHA=(
  [NotoSansCJKsc-Regular.otf]=2c76254f6fc379fddfce0a7e84fb5385bb135d3e399294f6eeb6680d0365b74b
  [NotoSansCJKsc-Bold.otf]=b5f0d1a190a7f9b43c310a8850630af12553df32c4c050543f9059732d9b4c0a
)

mkdir -p "$DEST" "$RAW"

python3 -c "import fontTools.subset" 2>/dev/null || {
  echo "  [pip] 安装 fonttools"
  python3 -m pip install --quiet --disable-pip-version-check fonttools
}

for f in NotoSansCJKsc-Regular.otf NotoSansCJKsc-Bold.otf; do
  full="$RAW/$f"
  out="$DEST/$f"

  if [ -f "$full" ] && echo "${SHA[$f]}  $full" | sha256sum -c - >/dev/null 2>&1; then
    echo "  [ok] 已有完整字体 $f"
  else
    echo "  [dl] $f"
    curl -fsSL --retry 3 -o "$full.part" "$BASE/$f"
    echo "${SHA[$f]}  $full.part" | sha256sum -c - >/dev/null || { echo "!!! $f sha256 不匹配"; rm -f "$full.part"; exit 1; }
    mv "$full.part" "$full"
  fi

  echo "  [subset] $f -> $out"
  python3 -m fontTools.subset "$full" --unicodes="$UNICODES" --layout-features='' --output-file="$out.part"
  mv "$out.part" "$out"

  # 断言子集里真的有汉字（中/文/龙/。）与假名（あ/ア）
  python3 - "$out" <<'PY'
import sys
from fontTools.ttLib import TTFont
cmap = TTFont(sys.argv[1]).getBestCmap()
missing = [hex(c) for c in (0x4E2D, 0x6587, 0x9F99, 0x3002, 0x3042, 0x30A2) if c not in cmap]
if missing:
    print("!!! 子集缺字:", missing); sys.exit(1)
print("      子集校验 OK：", len(cmap), "个码位")
PY
done

rm -rf "$RAW"
ls -lh "$DEST"
