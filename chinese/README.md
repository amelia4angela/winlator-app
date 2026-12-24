# chinese/ — rootfs 中文化构建期补丁

这里的脚本给 Winlator 的 rootfs / Wine 前缀注入中文支持（不改任何 Java 逻辑）。
灵感来自社区改版 [yuqingmiao2008/winlator-cn](https://github.com/yuqingmiao2008/winlator-cn)
与 [quan-xiao/winlator-plus](https://github.com/quan-xiao/winlator-plus) 的做法。

## 做了什么

| 资产 | 注入内容 |
|---|---|
| `rootfs.tzst` | `usr/share/fonts/opentype/noto/NotoSansCJKsc-{Regular,Bold}.otf`、`etc/fonts/conf.d/69-noto-cjk.conf`（中文字体族别名/回退）、`usr/lib/locale/zh_CN.utf8`、`usr/share/X11/locale/zh_CN.UTF-8` |
| `container_pattern.tzst` | `.wine/system.reg` 里注册 Noto 字体 + 把 `SimSun / 宋体 / 微软雅黑 / SimHei / KaiTi / FangSong / MS Shell Dlg …` 替换为 Noto；字体拷进 `.wine/drive_c/windows/Fonts` |
| `rootfs_patches.tzst` | 字体拷进 `home/xuser/.wine/drive_c/windows/Fonts` |

上游 rootfs 只有 en_US / pt_BR / ru_RU 三个 locale，也没有任何 CJK 字体 —— 这就是镜像里中文显示
方块（豆腐块）的原因；界面汉化和这里的字体/locale 是两件事，缺一不可。

## 文件

- `fetch-fonts.sh` — 下载 Noto Sans CJK SC（固定提交 + sha256）并用 fonttools 子集化（16MB → ~6MB）
- `patch-rootfs.sh` — 解包/注入/重打包三个 `.tzst`（`ZSTD_LEVEL` 默认 9，CI 用 19）
- `reg-patch.py` — 给 `.wine/system.reg` 打字体注册/替换补丁（幂等）
- `69-noto-cjk.conf` — fontconfig 中文别名
- `fonts/` — 子集化后的两份字体（OFL 1.1，见 `fonts/LICENSE-NOTO.txt`）：拉丁 + 标点 + CJK 汉字区 + 日文假名；
  不含 CJK 扩展 A（生僻字）——需要的话在 `fetch-fonts.sh` 的 `UNICODES` 加 `U+3400-4DBF` 重跑即可（约 +1MB/份）

## 本地构建怎么用

```bash
bash chinese/fetch-fonts.sh            # 首次：拉字体 + 子集化（需要 python3 + fonttools）
bash chinese/patch-rootfs.sh app/src/main/assets   # 在仓库根（winlator-app）执行
./gradlew assembleDebug
```

> `patch-rootfs.sh` 会**就地改写** `assets/*.tzst`（git 里能看到改动），用完 `git checkout -- app/src/main/assets` 还原即可。
> CI 每次都是全新 checkout，所以不需要提交这些改过的二进制资产。

## 已有容器怎么办

字体/注册表是在**新建容器**与**首次安装系统文件**时生效的：
旧容器需要「设置 → 重新安装系统文件」（或新建一个容器），注册表里的字体替换才会应用。
