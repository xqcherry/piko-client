# Piko LAN Client

[简体中文](README.md) | English

> This project is an unofficial fork based on [NihilDigit/piko](https://github.com/NihilDigit/piko). Thanks to NihilDigit and all Piko contributors.
>
> All existing features of the original project are preserved. This README only documents the added LAN capabilities. For the original project's features and usage, see the [upstream project](https://github.com/NihilDigit/piko).

[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-23865B?logo=android&logoColor=white)](app/build.gradle.kts)
[![Piko LAN Server](https://img.shields.io/badge/Piko_LAN-Server-2563EB?logo=github)](https://github.com/xqcherry/piko-server)
[![Release](https://img.shields.io/badge/release-GitHub-2563EB?logo=github)](https://github.com/xqcherry/piko-client/releases/latest)
[![AGPL-3.0-or-later](https://img.shields.io/badge/license-AGPL--3.0--or--later-5755A5)](LICENSE)

**Browse videos and images from your computer on an Android phone over your local network, without signing in to a cloud drive.**

Run [Piko LAN Server](https://github.com/xqcherry/piko-server) on your computer and add shared folders. With the phone and computer on the same LAN, open **Local Server → Add Server** in the client and pair by QR code or manually.

| Local gallery | Video feed | Image viewer |
| :---: | :---: | :---: |
| <img src="docs/screenshots/lan/gallery.png" width="220" alt="Filter images and videos in a shared folder"> | <img src="docs/screenshots/lan/feed.png" width="220" alt="Swipe vertically between videos and open the full video"> | <img src="docs/screenshots/lan/viewer.png" width="220" alt="Page through shared original images"> |

## Download and install

Download a signed package from [GitHub Releases](https://github.com/xqcherry/piko-client/releases/latest):

| File | Purpose |
| --- | --- |
| `Piko-LAN-<version>-android-universal.apk` | Universal APK; use this if you are unsure of the device CPU architecture |
| `Piko-LAN-<version>-android-arm64-v8a.apk` | Most modern Android phones |
| `Piko-LAN-<version>-android-armeabi-v7a.apk` | Older 32-bit devices |
| `Piko-LAN-<version>-android-x86_64.apk` | x86_64 devices such as emulators |
| `SHA256SUMS.txt` | Package checksums |

Android 8.0 or later is required. Android may ask you to allow installation from unknown sources. When connecting, it may also request camera permission (used only for QR scanning) and local network permission.

## Quick start

1. Start [Piko LAN Server](https://github.com/xqcherry/piko-server) on your computer and add folders containing videos or images.
2. Make sure the phone and computer are on the same LAN.
3. Open **Local Server → Add Server** in the client.
4. Scan the one-time QR code shown under **Devices** in the server admin page, or enter the server address, port, and pairing code manually.
5. Once paired, browse the shared folders, play videos, and view images.

The server admin page opens at `http://127.0.0.1:9527` on the server machine. Phone connections use the computer's LAN address and port `9528`.

## Fork additions

### Local server entry

- A separate local-server entry that works without a PikPak account.
- QR pairing, manual pairing, editing/removing servers, revoking pairings, and retrying after disconnects.
- The server certificate fingerprint is pinned during connection; cloud accounts and cloud-drive authentication are not involved.

### LAN browsing and playback

- Browse as a directory list or waterfall grid, filtered by **All**, **Videos**, or **Images**.
- Videos support original-quality playback, pause, seeking, resume, and switching to the full video.
- Directory tree state, pagination state, and the return position are preserved within the current page.

### Local feed

- Reuses the original feed's vertical-swipe interaction and picks a random 30-second clip from each video.
- When a clip ends, playback can extend to the next 30 seconds by default or switch to auto-advancing to the next clip.
- Supports pause, long-press playback speed, immersive mode, switching to the full video, locating the current folder, and resuming the original clip after returning.
- Local feed queues, history, and preferences are separate from the cloud-drive feed.

### Image browsing

- Images and videos can be displayed together in a folder, or filtered to images only.
- The gallery supports left/right paging, double-tap zoom, pinch zoom, and GIF animation.
- Original images are cached only temporarily in the app's private directory and removed when the viewer closes; they are not written to the cloud-drive image cache.
- Image sharing is enabled per folder on the server. If images do not appear, check that **Share images** is enabled for that folder in the server admin page.

### Separate app and data isolation

- Uses the app ID `dev.piko.lan`, so it can be installed alongside the original Piko app.
- The local-server entry and the PikPak entry are separate; playback queues, history, and caches are not mixed.
- Local-server device credentials are encrypted with Android Keystore and are never written to URLs, logs, or cloud-drive sync.
- The original PikPak entry and existing features remain available.

## Original project features

This fork preserves all existing features and entry points of the original project. This README does not repeat their documentation; see [NihilDigit/piko](https://github.com/NihilDigit/piko) for the original project's feature descriptions, usage, and release notes.

## FAQ

**Can't find the server on my phone?**

Make sure the phone and computer are on the same LAN, the server is running, and the phone port (default `9528`) is not blocked by a firewall or router isolation. Guest networks and router "AP isolation" settings can prevent devices from reaching each other.

**Why don't images appear?**

The server shares videos only by default. Enable **Share images** for the relevant folder in the server admin page. JPG, JPEG, PNG, WebP, and GIF are supported; older servers do not support image sharing.

**Do I need a PikPak account for the local server?**

No. A PikPak account is only needed for the original PikPak features. The two entries are independent.

**Pairing expired or the server address changed?**

Edit the server address in the client, or revoke the old device in the server's **Devices** page and generate a new pairing code. If the server's LAN IP changes, update the address or pair again.

**Playback is slow or the format is unsupported?**

Local playback uses the original project's mpv/FFmpeg playback stack. Supported formats depend on the device's decoders and the media format. Check the LAN connection first, try original-quality playback, and use a video format supported by the server.

**How do I update the app?**

Download the newer package from Releases and install it over the existing installation; the app ID remains `dev.piko.lan`. Check that the local-server pairing still works after updating.

## License and credits

This project's source code is licensed under [AGPL-3.0-or-later](LICENSE). Copyright for the original project's code, design, and existing features belongs to the original authors and contributors. The LAN features added by this fork are also released under AGPL-3.0-or-later. mpv and FFmpeg inside the Android package are built under GPLv3.

Original project: [NihilDigit/piko](https://github.com/NihilDigit/piko)
Companion server: [xqcherry/piko-server](https://github.com/xqcherry/piko-server)
