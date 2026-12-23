# Piko LAN 客户端

> 本项目基于 [NihilDigit/piko](https://github.com/NihilDigit/piko) 二次开发，非官方版本。感谢原作者 NihilDigit 和所有 Piko 贡献者。

[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-23865B?logo=android&logoColor=white)](app/build.gradle.kts)
[![配套服务端](https://img.shields.io/badge/Piko_LAN-Server-2563EB?logo=github)](https://github.com/xqcherry/piko-server)
[![Release](https://img.shields.io/badge/release-GitHub-2563EB?logo=github)](https://github.com/xqcherry/piko-client/releases/latest)
[![AGPL-3.0-or-later](https://img.shields.io/badge/license-AGPL--3.0--or--later-5755A5)](LICENSE)

**在 Android 手机上刷电脑里的视频、看原图，无需登录网盘。**

在电脑上运行 [Piko LAN 服务端](https://github.com/xqcherry/piko-server) 并添加共享目录。手机连入同一局域网，打开「本地服务器」→「添加服务器」，扫码配对即可。

## 下载

从 [GitHub Releases](https://github.com/xqcherry/piko-client/releases/latest) 下载签名 release APK（不提供 debug APK）：

- `Piko-LAN-<版本>-android-universal.apk`：通用安装包，不确定 CPU 架构时使用；
- `Piko-LAN-<版本>-android-arm64-v8a.apk`、`armeabi-v7a.apk`、`x86_64.apk`：按 ABI 分包的较小安装包；
- `Piko-LAN-<版本>-mapping.txt` 与 `SHA256SUMS.txt`：崩溃栈还原与校验文件。

| 本地瀑布流 | 视频信息流 | 原图浏览 |
| :---: | :---: | :---: |
| ![按类型筛选共享目录中的图片和视频](docs/screenshots/lan/gallery.png) | ![上下滑动切换视频，点按播放全片](docs/screenshots/lan/feed.png) | ![左右翻页查看共享原图](docs/screenshots/lan/viewer.png) |

## 二开新增

- **本地视频**：上下滑切换随机片段，停留 30 秒后默认接着播。可随时切到全片，再回到原来的片段。
- **本地图片**：图片和视频可一起浏览，也可按类型筛选，原图支持左右翻页、双击和双指缩放。
- **独立使用**：可与原版共存。本地和 PikPak 分开浏览，不混用播放队列、历史和缓存。

源码构建：`./gradlew :app:assembleRelease`（需要配置 release 签名环境变量）。正式包由 GitHub Actions 在推送 `piko-lan-vX.Y.Z` tag 时自动构建并发布。

源码沿用 [AGPL-3.0-or-later](LICENSE)。原作版权归原作者及贡献者所有，局域网功能由 xqcherry 于 2026-12-23 添加。Android 包内的 mpv 和 FFmpeg 按 GPLv3 构建。
