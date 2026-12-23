# Piko LAN 客户端（二次开发）

> 本项目基于 [NihilDigit/piko](https://github.com/NihilDigit/piko) 二次开发，不是上游官方项目，也与上游没有隶属或授权关系。
> 感谢原作者 NihilDigit 及所有贡献者的开源工作。原项目的代码、设计与既有功能均归原项目及其贡献者所有；本项目遵循原项目的 **AGPL-3.0-or-later** 许可证。

本仓库是二开后的客户端，配套服务端见 [xqcherry/piko-server](https://github.com/xqcherry/piko-server)。

## 二开新增

- 独立的本地服务器入口：无需登录网盘即可连接自己的服务端，支持扫码、手动配对、编辑移除、撤销、断线重试和证书指纹固定。
- 局域网浏览与播放：目录、瀑布流、原画播放、拖动续播；本地服务器与 PikPak 入口、队列、历史和缓存相互隔离。
- 本地信息流：复用原版信息流交互，随机 30 秒片段、上下滑、自动顺延、自动连刷、暂停、倍速、沉浸、全片切换与目录定位。
- 图片浏览：目录与瀑布流支持视频/图片混排和筛选；相册支持左右翻页、双指/双击缩放、GIF 动图；原图只使用临时缓存并在退出时清理。
- 连续播放优化：限制预读、取消过期请求、按服务器隔离缓存并支持失败重试。
- 独立包名 `dev.piko.lan`（调试包 `dev.piko.lan.debug`），可与原版共存。

## 构建

```bash
./gradlew :app:assembleDebug
```

调试 APK 输出于 `app/build/outputs/apk/debug/app-debug.apk`。

## 许可证

[AGPL-3.0-or-later](LICENSE)
