# 直链盒子 · LinkBox（Android）

「文件盒子」的公网直链模块独立版：挑一个文件或一个文件夹，生成一条能在公网直接下载的网址，把链接发给别人就能下，对方不用装任何东西。

包名 `com.lanbox.link`，与文件盒子（`com.lanbox.fileshare`）不同，可以装在同一台手机上并存。

## 和文件盒子的关系

- HTTP 服务端是同一套实现（`net/LinkShare.kt` 由 Windows 端移植而来），协议完全一致：`/s/{令牌}`、`/dl`、`/f?p=`、`/z?p=`、`/ping`，默认端口 `9334`
- 访问控制三件套一致：20 位随机令牌 + 提取码（默认 4 位，可改）+ 有效期（1 小时 / 1 天 / 7 天 / 30 天 / 永久）
- 单文件支持 `Range` / 206 断点续传；文件夹访问时边读边压成 zip 流式发送，中文文件名保留

## 这一版（v1.4）的不同

- **只给公网 IPv6 地址**：手机只有拿到公网 IPv6 才能被外网直连，IPv4 / 局域网地址不再显示（手机蜂窝网没有端口映射，显示出来也连不上）
- **生成直链后自动测可达性**：卡片里把本机全部全局 IPv6 候选都列出来，每一条都经该地址真发一次 HTTP `/ping`（2.5 秒超时）——
  - 应答 200 → **绿色**「可达 · xx ms」
  - 超时 / 连不上 → **红色**「不可达 · 超时无应答 / 连不上」
  - 能应答但不是运营商出口那条 → **红色**「不可达 · 不是出口地址」（这类地址外面连不上）
  - 每 4 秒复测一轮；进程被系统冻结、IPv6 地址掉了都会立刻变红
  - 「复制分享」只带当前可达的地址（都不可达时退回出口那条），二维码同样优先用可达地址
- **下载记录**：每条直链卡片下记录每次下载的时间、设备（按 UA 识别成「Chrome · Android」「微信」「curl」这类）、通道、来源 IP、文件名、字节数、是否分片；默认显示最近 3 条，可展开全部 60 条，可一键清空。记录落 `downloads.dat`，重启后还在
- 前台服务 + 唤醒锁保活，并给出「免电池优化」引导与每 3 秒本机回环自检——息屏后进程被系统冻结时，界面上能直接看出来
- v1.4 修了一处：Manifest 补 `android:usesCleartextTraffic="true"`（targetSdk 34 默认禁明文 HTTP，之前本机 `http://127.0.0.1` 的自检会被系统直接拦掉）

## 构建

```bash
# JDK 17 与 Android SDK（compileSdk 35）就绪后
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk

gradle assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk（需自备签名；未配置签名时产出未签名包）
```

仓库不包含 Gradle Wrapper 与签名密钥。签名信息请放本地 `keystore.properties`（已在 `.gitignore` 中排除），或在 `app/build.gradle` 里改成自己的 keystore。

## 权限说明

- `MANAGE_EXTERNAL_STORAGE`（所有文件访问）：Android 的 SAF 拿不到真实文件路径，为了直接复用已验证的服务端实现，这里按「所有文件访问」授权后用 `File` API 读文件。首次进入需要手动在系统设置里授予
- `INTERNET`、`FOREGROUND_SERVICE`、`POST_NOTIFICATIONS`、`WAKE_LOCK`：监听端口、前台保活、下载状态通知

## 已知限制

- 手机必须在支持 IPv6 的网络下（移动数据一般支持，部分 Wi-Fi 没有），且对方也要能走 IPv6
- 手机息屏 / 长时间后台时系统可能冻结进程，表现为端口能连上但迟迟不回包；请在电池设置里对本 App「不限制」并允许自启动
- 端口固定 `9334`，与 PC 端同一端口；如果同时在本机跑文件盒子，注意别冲突
