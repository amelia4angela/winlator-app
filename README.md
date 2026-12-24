<div align="center">
  <img src="logo.png" width="376" height="128" alt="Winlator">
</div>

# Winlator 简体中文版 · 应用源码

Android 版 Winlator 的应用源码仓库（本 Fork 的 `zh-cn` 分支带完整简体中文本地化）。
运行依赖 Wine + Box86/Box64，让 Android 设备跑起 Windows（x86_64）程序。

| | |
|---|---|
| 汉化分支 | `zh-cn`（`res/values-zh-rCN/strings.xml`、298 条） |
| 自动构建 | Actions → **Build zh-CN APK**（push `zh-cn` 触发），产物 Artifacts → `winlator-zh-cn-debug` |
| 主仓库 | [amelia4angela/winlator](https://github.com/amelia4angela/winlator)（含完整说明 / 使用贴士） |
| 上游源码 | [brunodev85/winlator-app](https://github.com/brunodev85/winlator-app) · [brunodev85/winlator](https://github.com/brunodev85/winlator) |

## 本地构建

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk（debug 签名，可直接安装）
```

## 致谢

- GLIBC Patches — [Termux Pacman](https://github.com/termux-pacman/glibc-packages)
- [Wine](https://www.winehq.org/) · Box86/Box64 — [ptitseb](https://github.com/ptitSeb)
- Mesa (Turnip/Zink/VirGL) — [mesa3d.org](https://www.mesa3d.org)
- [DXVK](https://github.com/doitsujin/dxvk) · [VKD3D](https://gitlab.winehq.org/wine/vkd3d) · [CNC DDraw](https://github.com/FunkyFr3sh/cnc-ddraw)
- 原始项目与全部贡献者
