#!/usr/bin/env bash
# ============================================================================
# patch-rootfs.sh — 给 Winlator 的 rootfs 注入简体中文支持（无界面改动，仅资源层）
#
# 做四件事：
#   1. rootfs.tzst: 加入 Noto Sans CJK SC 字体 + fontconfig 中文别名
#   2. rootfs.tzst: 生成 zh_CN.utf8 locale（glibc 数据，架构无关）+ X11 zh_CN locale
#   3. container_pattern.tzst: 给 .wine/system.reg 打中文字体注册/替换补丁，
#      并把字体拷进 .wine/drive_c/windows/Fonts
#   4. rootfs_patches.tzst: 把字体拷进 home/xuser/.wine/drive_c/windows/Fonts
#
# 用法: patch-rootfs.sh <assets 目录>      （会就地改写其中的 *.tzst）
# 需要: tar / zstd / localedef / python3 / 字体文件（chinese/fetch-fonts.sh 下载）
#
# 说明：上游在 CI 里跑完再 gradle 打包；本脚本只在构建期修改工作区的 assets，
# 不提交。本地不跑也能构建（只是没有中文环境）。
# ============================================================================
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ASSETS="$(cd "${1:?用法: patch-rootfs.sh <assets 目录>}" && pwd)"
FONTS="$HERE/fonts"
ZSTD_LEVEL="${ZSTD_LEVEL:-9}"

for f in NotoSansCJKsc-Regular.otf NotoSansCJKsc-Bold.otf; do
  [ -f "$FONTS/$f" ] || { echo "!!! 缺少字体 $FONTS/$f，先跑 chinese/fetch-fonts.sh"; exit 1; }
done

WORK="$(mktemp -d /tmp/rootfs-work.XXXXXX)"
AUX="$(mktemp -d /tmp/rootfs-aux.XXXXXX)"
trap 'rm -rf "$WORK" "$AUX"' EXIT

pack() {  # pack <dir> <outfile>
  ( cd "$1" && tar --numeric-owner --owner=0 --group=0 --sort=name \
      -cf "$2.new" --use-compress-program="zstd -q -$ZSTD_LEVEL -T0" . )
  mv "$2.new" "$2"
}

echo "==> [1/7] 解包 rootfs.tzst"
tar -I zstd -xf "$ASSETS/rootfs.tzst" -C "$WORK"

echo "==> [2/7] 注入 Noto Sans CJK SC + fontconfig 中文别名"
mkdir -p "$WORK/usr/share/fonts/opentype/noto"
cp "$FONTS/NotoSansCJKsc-Regular.otf" "$FONTS/NotoSansCJKsc-Bold.otf" "$WORK/usr/share/fonts/opentype/noto/"
mkdir -p "$WORK/etc/fonts/conf.d"
cp "$HERE/69-noto-cjk.conf" "$WORK/etc/fonts/conf.d/69-noto-cjk.conf"

echo "==> [3/7] 生成 zh_CN.utf8 locale"
command -v localedef >/dev/null || { echo "!!! 缺少 localedef（apt install locales）"; exit 1; }
mkdir -p "$WORK/usr/lib/locale"
localedef --no-archive --prefix="$WORK/" -i zh_CN -f UTF-8 zh_CN.utf8
[ -d "$WORK/usr/lib/locale/zh_CN.utf8" ] || { echo "!!! localedef 未生成 zh_CN.utf8"; exit 1; }
ls "$WORK/usr/lib/locale/zh_CN.utf8" | head -3 | sed 's/^/      /'

echo "==> [4/7] X11 zh_CN locale（xim / fontset）"
if [ -d /usr/share/X11/locale/zh_CN.UTF-8 ]; then
  mkdir -p "$WORK/usr/share/X11/locale"
  cp -a /usr/share/X11/locale/zh_CN.UTF-8 "$WORK/usr/share/X11/locale/"
  touch "$WORK/usr/share/X11/locale/locale.dir"
  grep -q '^zh_CN.UTF-8' "$WORK/usr/share/X11/locale/locale.dir" || \
    printf 'zh_CN.UTF-8\t\tzh_CN.UTF-8\nzh_CN\t\t\tzh_CN.UTF-8\n' >> "$WORK/usr/share/X11/locale/locale.dir"
else
  echo "    (警告) 宿主没有 /usr/share/X11/locale/zh_CN.UTF-8（apt install libx11-data），跳过"
fi

echo "==> [5/7] 重新打包 rootfs.tzst"
pack "$WORK" "$ASSETS/rootfs.tzst"
ls -lh "$ASSETS/rootfs.tzst"

echo "==> [6/7] 修补 container_pattern.tzst（注册表 + Fonts）"
CP="$AUX/cp"; mkdir -p "$CP"
tar -I zstd -xf "$ASSETS/container_pattern.tzst" -C "$CP"
[ -f "$CP/.wine/system.reg" ] || { echo "!!! container_pattern 里没有 .wine/system.reg（上游结构变了？）"; exit 1; }
python3 "$HERE/reg-patch.py" "$CP/.wine/system.reg"
grep -q '^"SimSun"="Noto Sans CJK SC"$' "$CP/.wine/system.reg" || { echo "!!! 注册表补丁未生效"; exit 1; }
mkdir -p "$CP/.wine/drive_c/windows/Fonts"
cp "$FONTS/NotoSansCJKsc-Regular.otf" "$FONTS/NotoSansCJKsc-Bold.otf" "$CP/.wine/drive_c/windows/Fonts/"
pack "$CP" "$ASSETS/container_pattern.tzst"
ls -lh "$ASSETS/container_pattern.tzst"

echo "==> [7/7] 修补 rootfs_patches.tzst（Fonts）"
RP="$AUX/rp"; mkdir -p "$RP"
tar -I zstd -xf "$ASSETS/rootfs_patches.tzst" -C "$RP"
mkdir -p "$RP/home/xuser/.wine/drive_c/windows/Fonts"
cp "$FONTS/NotoSansCJKsc-Regular.otf" "$FONTS/NotoSansCJKsc-Bold.otf" "$RP/home/xuser/.wine/drive_c/windows/Fonts/"
for reg in "$RP/home/xuser/.wine/system.reg" "$RP/home/xuser/.wine/user.reg"; do
  [ -f "$reg" ] && python3 "$HERE/reg-patch.py" "$reg" || true
done
pack "$RP" "$ASSETS/rootfs_patches.tzst"
ls -lh "$ASSETS/rootfs_patches.tzst"

echo "PATCH_ROOTFS_OK"
