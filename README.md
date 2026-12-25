# 文件盒子 · LanBox

一个跑在 Windows 和 Android 上的局域网文件互传工具：**既是 FTP / FTPS / SMB 客户端，也能把自己设备上的文件夹共享给同一网络里的手机、电视、电脑**。

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![build](https://github.com/a14250/lanbox/actions/workflows/build.yml/badge.svg)](https://github.com/a14250/lanbox/actions/workflows/build.yml)
![Platform](https://img.shields.io/badge/platform-Windows%20%7C%20Android-2ea44f)
![Kotlin](https://img.shields.io/badge/Kotlin-1.9.24-7F52FF)

> Windows 端 v3.8.0，Android 端 v3.0.0，直链盒子 v1.6.0。两端共用一套协议实现思路，配置与传输记录都只保存在本机，密码不落明文。

---

## 界面预览

| Windows v3.4 · 我的共享 | Android v2.6 · 我的共享 |
| --- | --- |
| <img src="docs/screenshots/windows-share.png" width="560"> | <img src="docs/screenshots/android-share.png" width="240"> |
| 左边是本机共享设置（端口、目录、多账号、FTPS、开机自启），右边是运行状态：实际地址、在线连接、一键复制地址，以及「资源管理器怎么连」「连不上先看防火墙」的即时提示 | 把手机上的文件夹以 FTPS 共享给同一 WiFi 下的电脑 / 电视 / 手机；共享一开，前台服务 + 唤醒锁保活，息屏也能收文件 |

<table>
<tr>
<td align="center"><img src="docs/screenshots/windows-link.png" width="560"><br/><sub>Windows v3.7.6 · 公网直链：单文件或文件夹生成 IPv6 / IPv4 地址，令牌 + 提取码 + 有效期，每条地址可单独开关并实时标出可达 / 不可达</sub></td>
<td align="center"><img src="docs/screenshots/android-add-server.png" width="260"><br/><sub>添加服务器：FTP / FTPS / SMB 共用一个弹窗，端口跟协议走</sub></td>
</tr>
</table>

界面已重做为液态玻璃（Liquid Glass）风格：悬浮的顶栏 / 标签条 / 弹窗走真实背景模糊 + 折射 + 镜面高光 + 落影，内容区是实心材质渐变卡 + 胶囊按钮（按下内缩回弹）；跟系统深浅色自动适配。

---

## 功能

### 客户端

- **协议**：FTP、FTPS（显式 `AUTH TLS`，自签证书可一键信任）、SMB2 / SMB3（含 NTLM 认证与加密通道）
- **文件操作**：目录浏览、上传、下载、新建目录、删除
- **多选与全选**：每行可勾选，「全选 / 取消全选」，批量下载（选一次目标文件夹全部落盘）、批量删除（一次确认、逐项删除、失败项单独列出）
- **传输队列**：最多 2 个并发，实时进度与速度，暂停 / 继续（FTP 走 `REST`、SMB 按偏移续传）、终止并清理残留
- **传输记录持久化**：关掉软件再打开，记录还在；上次没传完的统一变成「已暂停」，点继续从断点接着传
- **服务器管理**：新增 / 修改 / 删除，密码用 AES-256/GCM 加密保存
- **地址复制**：服务器地址、共享地址、公网地址、在线连接 IP 均可一键复制

### 本机共享（服务端）

- 一键把电脑（或手机）上的文件夹以 **FTP / FTPS** 共享给同网段设备；默认端口 Windows `9333`、Android `2121`，可自行修改
- 可选「加密传输（自签证书）」、可选「允许公网访问（需在路由器做端口映射）」、开机自启
- 多账号、错误 3 次自动断开、共享目录之外的路径无法访问（做了逃逸校验）
- Android 端以前台服务 + 唤醒锁保活，息屏后仍能接收文件

### 公网直链（Windows）

不想让对方装客户端、也不用讲 FTP 账号：挑**一个文件或一个文件夹**，就能拿到一条能在公网直接下载的网址。

- **IPv4 与 IPv6 两条地址**：有全局 IPv6 的设备可直接用 `http://[240e:...]:9334/s/<令牌>`，对方走 IPv6 时不经过路由器映射；只有 IPv4 时用公网 IP + 端口（`9334`），需要路由器的**端口映射或 DMZ** 指到本机内网 IP，面板里会直接把该填的内网 IP 标出来
- **三件套访问控制**：随机令牌（20 位）+ 提取码（默认 4 位数字，可自定）+ 有效期（1 小时 / 1 天 / 7 天 / 30 天 / 永久）
- **随时改、随时停**：已生成的直链列在面板里，可**改有效期**、**关闭 / 重新开启**、**改提取码**、生成二维码、复制分享文案、删除；提取码连错 8 次锁 10 分钟
- **每条地址单独开关**：公网 IPv6、公网 IPv4、局域网三条通道各有自己的「开 / 关」，关掉的那一路请求直接 403，其它地址照旧可用（只想走 IPv6、不想暴露 IPv4 时，把 IPv4 那一路关掉即可）
- **每条地址自动测可达性**：卡片里每行地址末尾实时显示状态——从本机经这条地址真发一次 `/ping`（2.5 秒超时），通了标**绿**「● 可达 · xx ms」，不通标**红**「● 不可达 · 超时无应答 / 连不上」，公网 IPv6 能应答但不是运营商出口那条标红「● 不可达 · 不是出口地址」（出口那条排最前并标「公网 IPv6·出口」）；约每 5 秒复测，后台并行不占界面；「复制分享信息」与二维码只用当前可达的地址
- **文件夹自动打包**：访问文件夹直链时边读边压成 zip 流式发送，中文名保留，不落临时文件
- **断点续传**：支持 `Range` 请求（手机迅雷、浏览器下载器都能续）
- **下载记录**：每条直链下面记着「谁、什么时候、从哪个 IP、下了多少字节」——单文件下载和文件夹打包下载都会记，设备按 UA 识别成「Chrome · Android / 微信 / curl」这类，最多留 60 条，可展开全部、可一键清空；关掉软件再开还在
- 关掉软件后直链随之暂停，下次启动自动接回原来那几条（令牌、提取码、有效期都不变）

### 直链盒子（Android 独立 App）

只做公网直链一件事的精简版，用来在手机上验证直链（`com.lanbox.link`，包名与文件盒子不同，可以与它并存）：

- 选一个文件或整个文件夹 → 生成公网下载地址；令牌 + 提取码 + 有效期、三件套访问控制与 PC 端一致
- **地址列全**：本机全部全局 IPv6（运营商出口那条排最前、标「公网 IPv6·出口」）+ 公网 IPv4 + 局域网 IPv4，每条前面有自己的「开 / 关」
- **生成直链后自动测可达性**：每条地址都经该地址真发一次 HTTP `/ping`（并行，2.5 秒超时），通了标**绿**（可达 · xx ms），超时 / 连不上 / 不是出口地址标**红**并写原因；每 5 秒复测，进程被冻结也会立刻变红；复制分享与二维码只用当前可达的地址
- 每条直链同样带**下载记录**（时间 / 设备 / 通道 / IP / 字节数 / 是否分片），面板里可展开全部、可清空
- 前台服务 + 唤醒锁保活，并提供「免电池优化」引导，避免息屏几分钟后进程被系统冻结、端口在听却不回包

---

## 界面结构

两端都是「三级页签」的一致结构，便于对照使用：

| 页签 | Windows | Android |
| --- | --- | --- |
| 服务器 | 服务器卡片列表，连接 / 修改 / 删除 | 服务器卡片列表，点卡片进入目录 |
| 我的共享 | 左：共享设置；右：运行状态、在线连接、复制地址 | 共享开关、账号与安全设置 |
| 传输 | 任务卡片：进度条、暂停 / 继续 / 打开 / 目录 / 删除 | 任务卡片 + 下载保存目录（可自定义、可跳文件管理器） |

---

## 目录结构

```
lanbox/
├─ windows/                     # Windows 桌面端：Kotlin + Swing，Gradle fatJar
│  ├─ build.gradle
│  ├─ settings.gradle
│  └─ src/main/kotlin/com/lanbox/win/
│     ├─ Main.kt                # 窗口、服务器列表、浏览、共享、传输四个面板
│     ├─ ui/Ui.kt               # 玻璃拟态控件（按钮 / 输入框 / 卡片）
│     ├─ net/                   # FtpRemote、SmbRemote、RemoteClient、TransferManager
│     ├─ fsserver/FtpServer.kt  # 内置 FTP / FTPS 服务端
│     └─ data/                  # ServerStore、ShareStore、TransferStore、AutoStart
│
├─ android/                     # Android 端：Kotlin + Jetpack Compose
│  ├─ build.gradle              # 根构建脚本（AGP 8.5.2 / Kotlin 1.9.24）
│  ├─ settings.gradle
│  ├─ gradle.properties
│  └─ app/
│     ├─ build.gradle
│     └─ src/main/
│        ├─ AndroidManifest.xml
│        ├─ java/com/lanbox/fileshare/
│        │  ├─ App.kt, MainActivity.kt
│        │  ├─ data/            # ServerStore（加密）、Settings、SharePrefs
│        │  ├─ net/             # FtpRemote、SmbRemote、Transfers（队列 + 持久化）
│        │  ├─ fsserver/        # 内置 FTP/FTPS 服务端 + 前台服务
│        │  └─ ui/              # HomeScreen、BrowseScreen、TransferPanel、Glass（控件与主题）
│        └─ res/                # 图标、字符串、主题、FileProvider 路径
│
├─ android-link/                # 直链盒子：公网直链独立版（Kotlin + Compose，包名 com.lanbox.link）
│  ├─ build.gradle
│  ├─ settings.gradle
│  ├─ gradle.properties
│  └─ app/
│     ├─ build.gradle
│     └─ src/main/
│        ├─ AndroidManifest.xml
│        ├─ java/com/lanbox/link/
│        │  ├─ MainActivity.kt   # 直链面板：新建、改有效期、逐条开关、可达性检测、下载记录
│        │  ├─ LinkHub.kt        # 直链服务单例（启动/停止、地址列表）
│        │  ├─ LinkService.kt    # 前台服务 + 唤醒锁
│        │  └─ net/LinkShare.kt  # 直链 HTTP 服务端（与 windows 端同一套协议实现）
│        └─ res/                 # 图标、字符串、主题
│
└─ docs/
   ├─ screenshots/              # 界面截图（Windows / Android）
   ├─ architecture.md           # 模块划分、协议实现要点、数据存放格式
   └─ troubleshooting.md        # 连不上、浏览器打不开 ftp、防火墙等常见问题
```

---

## 构建

### 环境要求

| 组件 | 版本 |
| --- | --- |
| JDK | 17 |
| Gradle | 8.9（AGP 8.5.2 要求 ≥ 8.7） |
| Android SDK | compileSdk 34、minSdk 31 |

仓库不包含 Gradle Wrapper 的 `gradle-wrapper.jar`，请使用本机已安装的 Gradle 8.9（或自行 `gradle wrapper` 生成）。

### Windows

```bash
cd windows
gradle fatJar
java -jar build/libs/LanBoxWin.jar
```

`fatJar` 会把 commons-net、smbj、BouncyCastle 一起打进 `LanBoxWin.jar`，双击或 `java -jar` 直接运行，需要 JDK/JRE 17。

### Android

```bash
cd android
cp keystore.properties.example keystore.properties   # 填自己的签名信息，不填则产出未签名包
gradle assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

`keystore.properties` 只存在本地（已在 `.gitignore` 中），格式见 `keystore.properties.example`。

---

## 下载

| 平台 | 版本 | 安装包 |
| --- | --- | --- |
| Windows | v3.8.0 | [LanBox-Windows-v3.8.0-exe-x64.zip](../../releases/download/windows-v3.8.0/LanBox-Windows-v3.8.0-exe-x64.zip) |
| Android · 直链盒子 | v1.6.0 | [LinkBox-Android-v1.6.0.apk](../../releases/download/android-link-v1.6.0/LinkBox-Android-v1.6.0.apk) |
| Android · 文件盒子 | v3.0.0 | [LanBox-Android-v3.0.0.apk](../../releases/download/android-v3.0.0/LanBox-Android-v3.0.0.apk) |

- Windows：免安装，解压后运行 `文件盒子.exe`，内置运行时，支持 Windows 10 / 11
- Android：`minSdk 31`，Android 12 及以上
- 直链盒子是独立包名（`com.lanbox.link`），可以和文件盒子装在同一台手机上；它只做公网直链，地址列全（公网 IPv6 / 公网 IPv4 / 局域网 IPv4）并逐条标可达性
- 源码与仓库 `windows/`、`android/`、`android-link/` 目录一致；全部发布见 [Releases](../../releases)
- 想自己编译：跑 [build 工作流](../../actions/workflows/build.yml)，Windows fatJar 与 Android debug APK 会作为 artifact 输出

---

## 协议与兼容性说明

这几条能解释 90% 的「打不开」：

1. **浏览器不支持 `ftp://`**：Chrome 88 / Edge 起已移除 FTP 支持，在地址栏输入 `ftp://…` 打不开是正常的，请用本 App 或 Windows 资源管理器。
2. **Windows 资源管理器只认明文 FTP**：它不支持 FTPS，也不信任自签证书。要用资源管理器访问本机共享，先把「加密传输」取消勾选，重启共享，再访问 `ftp://IP:端口`。
3. **手机连不上电脑，先看防火墙**：Windows 首次启动共享时弹出的防火墙提示要点「允许访问」；跨网段/公网还需要路由器端口映射。
4. 手机与电脑通常要在**同一个路由器 / Wi-Fi** 下。

更多排查步骤见 [docs/troubleshooting.md](docs/troubleshooting.md)。

---

## 安全说明

- 账号密码一律加密保存：Android 用 `EncryptedSharedPreferences` + Android Keystore，Windows 用本机密钥文件（AES-256/GCM）。
- 共享端做路径逃逸校验，共享目录之外的文件无法访问；错误登录 3 次自动断开。
- 传输记录只保存文件名、路径、进度与服务器标识，**不保存密码**。
- 仓库内不含任何签名密钥、令牌或个人凭证。

---

## 版本与变更

见 [CHANGELOG.md](CHANGELOG.md)。

## 参与贡献

见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 许可证

[MIT](LICENSE) © 2026 a14250

