# Piko LAN 客户端

简体中文 | [English](README.en.md)

> 本项目基于 [NihilDigit/piko](https://github.com/NihilDigit/piko) 二次开发，非官方版本。感谢原作者 NihilDigit 和所有 Piko 贡献者。
>
> 本分支完整保留原项目的既有功能，本 README 只介绍新增的局域网能力。原项目的具体功能与用法请查看 [上游项目文档](https://github.com/NihilDigit/piko)。

[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-23865B?logo=android&logoColor=white)](app/build.gradle.kts)
[![配套服务端](https://img.shields.io/badge/Piko_LAN-Server-2563EB?logo=github)](https://github.com/xqcherry/piko-server)
[![Release](https://img.shields.io/badge/release-GitHub-2563EB?logo=github)](https://github.com/xqcherry/piko-client/releases/latest)
[![AGPL-3.0-or-later](https://img.shields.io/badge/license-AGPL--3.0--or--later-5755A5)](LICENSE)

**在 Android 手机上通过局域网浏览电脑里的视频和图片，无需登录网盘。**

在电脑上运行 [Piko LAN 服务端](https://github.com/xqcherry/piko-server) 并添加共享目录。手机和电脑连接同一局域网后，在客户端打开「本地服务器」→「添加服务器」，扫码或手动配对即可。

| 本地瀑布流 | 视频信息流 | 原图浏览 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/lan/gallery.png" width="220" alt="按类型筛选共享目录中的图片和视频"> | <img src="docs/screenshots/lan/feed.png" width="220" alt="上下滑动切换视频，点按播放全片"> | <img src="docs/screenshots/lan/viewer.png" width="220" alt="左右翻页查看共享原图"> |

## 下载与安装

从 [GitHub Releases](https://github.com/xqcherry/piko-client/releases/latest) 下载签名安装包：

| 文件 | 说明 |
| --- | --- |
| `Piko-LAN-<版本>-android-universal.apk` | 通用安装包，不确定设备 CPU 架构时使用 |
| `Piko-LAN-<版本>-android-arm64-v8a.apk` | 适用于大多数现代 Android 手机 |
| `Piko-LAN-<版本>-android-armeabi-v7a.apk` | 适用于较旧的 32 位设备 |
| `Piko-LAN-<版本>-android-x86_64.apk` | 适用于 x86_64 模拟器等设备 |
| `SHA256SUMS.txt` | 安装包校验和 |

要求 Android 8.0 或更高版本。首次安装时，Android 可能要求允许安装未知来源应用；连接时可能请求相机权限（仅扫码时使用）和本地网络权限。

## 快速开始

1. 在电脑上启动 [Piko LAN 服务端](https://github.com/xqcherry/piko-server)，添加要共享的视频或图片目录。
2. 确认手机和电脑连接同一局域网。
3. 打开客户端的「本地服务器」→「添加服务器」。
4. 扫描服务端「设备管理」中生成的一次性二维码，或手动输入服务端地址、端口和配对码。
5. 配对成功后即可浏览共享目录、播放视频和查看图片。

服务端管理页默认在本机地址 `http://127.0.0.1:9527` 打开；手机连接使用局域网地址和端口 `9528`。

## 二开新增

### 本地服务器入口

- 独立的本地服务器登录入口，不需要 PikPak 账号即可使用局域网功能。
- 支持扫码配对、手动配对、编辑和移除服务器、撤销配对、断线重试。
- 连接时固定校验服务端证书指纹，不依赖云账号或云盘鉴权。

### 局域网浏览与播放

- 支持目录与瀑布流浏览，可按「全部」「视频」「图片」筛选。
- 视频支持原画播放、暂停、拖动定位、续播和全片播放。
- 目录树、分页浏览和返回位置会保留在当前页面中。

### 本地信息流

- 复用原版信息流的上下滑动交互，默认从视频中随机选取 30 秒片段播放。
- 片段播完后默认顺延到后续 30 秒，也可切换为自动连刷下一段。
- 支持暂停、长按倍速、沉浸模式、切到全片、定位所在目录，以及返回后继续播放原片段。
- 本地信息流与网盘信息流的队列、历史和偏好相互隔离。

### 图片浏览

- 图片和视频可在同一目录中混排显示，也可单独筛选图片。
- 相册支持左右翻页、双击缩放、双指缩放以及 GIF 动图。
- 原图只临时缓存到应用私有目录，退出查看后清理，不写入网盘图片缓存。
- 服务端按目录控制是否共享图片。如果看不到图片，请在服务端管理页确认对应目录已开启「共享图片」。

### 独立使用与数据隔离

- 使用独立包名 `dev.piko.lan`，可与原版 Piko 同时安装。
- 本地服务器入口与原 PikPak 入口分开，播放队列、播放历史和缓存互不混用。
- 本地服务器的设备凭据使用 Android Keystore 加密保存，不会写入 URL、日志或网盘同步。
- 原项目的 PikPak 入口和既有功能保持可用。

## 原项目功能

本分支完整保留原项目的既有功能，未移除或改变原项目入口；本 README 不重复介绍这些功能。原项目功能的具体说明、使用方式和更新日志请查看 [NihilDigit/piko](https://github.com/NihilDigit/piko)。

## 常见问题

**手机找不到服务端？**

确认手机和电脑在同一局域网，服务端已启动，手机接口端口（默认 `9528`）未被防火墙或路由器隔离。部分路由器的「AP 隔离」或访客网络会阻止设备互相访问。

**看不到图片？**

服务端默认只共享视频。请在服务端管理页为对应目录开启「共享图片」；支持 JPG、JPEG、PNG、WebP 和 GIF，旧版服务端不支持图片共享。

**使用本地服务器需要登录 PikPak 吗？**

不需要。只有使用原项目的 PikPak 功能时才需要登录 PikPak。两类入口互不影响。

**配对失效或更换了服务器地址？**

在客户端编辑服务器地址，或在服务端「设备管理」中撤销旧设备后重新生成配对码。服务端地址或局域网 IP 变化后也需要重新配对或更新地址。

**播放不流畅或格式不支持？**

本地播放使用原项目的 mpv/FFmpeg 播放链路，具体支持范围取决于设备解码能力和媒体格式。可以先确认局域网连接稳定，并尝试切换原画播放或使用服务端支持的视频格式。

**App 如何更新？**

从 Releases 下载新版安装包覆盖安装即可；包名保持为 `dev.piko.lan`。更新前建议确认设备上的本地服务器配对信息仍可正常使用。

## 许可与致谢

本项目源代码沿用 [AGPL-3.0-or-later](LICENSE)。原项目代码、设计与既有功能的版权归原作者及贡献者所有；本分支新增的局域网功能同样以 AGPL-3.0-or-later 发布。Android 包内的 mpv 和 FFmpeg 按 GPLv3 构建。

原项目：[NihilDigit/piko](https://github.com/NihilDigit/piko)
配套服务端：[xqcherry/piko-server](https://github.com/xqcherry/piko-server)
