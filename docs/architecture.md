# 架构与实现要点

## 一、模块划分

两端结构刻意保持一致，便于对照修改：

| 层 | Windows（`windows/src/main/kotlin/com/lanbox/win`） | Android（`android/app/src/main/java/com/lanbox/fileshare`） |
| --- | --- | --- |
| 界面 | `Main.kt` + `ui/Ui.kt`（Swing 自绘玻璃拟态） | `ui/*Screen.kt` + `ui/Glass.kt`（Compose） |
| 客户端协议 | `net/FtpRemote.kt`、`net/SmbRemote.kt`，统一接口 `net/RemoteClient.kt` | 同名同职责 |
| 传输队列 | `net/TransferManager.kt` | `net/Transfers.kt` |
| 服务端 | `fsserver/FtpServer.kt` | `fsserver/FtpServer.kt` + `FtpServerService.kt`（前台服务） |
| 持久化 | `data/ServerStore.kt`、`ShareStore.kt`、`TransferStore.kt`、`AutoStart.kt` | `data/ServerStore.kt`、`Settings.kt`、`SharePrefs.kt` |

`RemoteClient` 只有几个动作：`connect / list / download / upload / mkdir / delete / close / abort`，FTP 与 SMB 各自实现，界面层不关心底层协议。

## 二、客户端协议实现

**FTP / FTPS（commons-net 3.9）**

- FTPS 走显式加密：连接后 `AUTH TLS`（`execPBSZ(0)` / `execPROT("P")`），自签证书通过自定义 `TrustManager` 放行（仅在用户勾选「信任自签证书」时）。
- 被动模式优先；服务器返回的 `PASV` 地址是内网 / `0.0.0.0` 时，用控制连接的对端 IPv4 兜底（`ipv4Local()`）。
- 同时支持主动模式 `PORT`（IPv4）/ `EPRT`（IPv6），应对只允许主动模式的服务器。
- `LIST` 参数做过滤：客户端常带 `-la` 之类选项，服务端会当文件名解析失败，统一剥掉。
- 断点续传：下载前 `setRestartOffset(done)`，即 `REST`。

**SMB（smbj 0.13）**

- SMB2 / SMB3，NTLM 认证；`share` 名 + 子路径拼成远端路径。
- 上传 / 下载按流读写并上报偏移量，暂停后从 `done` 偏移继续。

## 三、服务端（内置 FTP / FTPS）

- 自己实现的轻量服务端，不依赖外部库的 server 部分，方便打包进 jar / APK。
- 传输层可选 TLS：首次启动生成自签证书（BouncyCastle），客户端不信任时可在 App 内关闭加密。
- 路径安全：所有远端路径先规范化再与共享根比对，越界（`..`、绝对路径、符号链接穿透）直接拒绝。
- 认证：账号列表存本地加密配置，连续错误 3 次断开连接。
- Android 侧用前台服务承载，配合 `PARTIAL_WAKE_LOCK` 与 `WIFI_MODE_FULL_HIGH_PERF`，避免息屏后掉线。

## 四、数据存放

| 内容 | Windows | Android |
| --- | --- | --- |
| 服务器配置（含密码） | `%APPDATA%\LanBox\servers.dat`，AES-256/GCM，密钥为本机 `.key` | `EncryptedSharedPreferences("servers_secure")`，密钥在 Android Keystore |
| 共享配置 | `%APPDATA%\LanBox\share.dat` | `EncryptedSharedPreferences("share_secure")` |
| 传输记录 | `%APPDATA%\LanBox\transfers.dat`（每行一条、字段 Base64、不含密码） | `SharedPreferences("transfer_history")`，JSON 数组、不含密码 |
| 下载目录等偏好 | 系统默认下载目录 | `SharedPreferences("settings")` |

传输记录不保存密码：恢复时按 `serverId` 回服务器列表里找完整配置，找不到就用不含密码的快照，记录仍可查看与删除。

## 五、界面约定

- 深色渐变背景 + 半透明玻璃卡片，圆角 16–22dp，1dp 高光描边。
- 强调色：青色 `#6FE3FF`、薄荷 `#7CF2C8`、紫色 `#9B8BFF`，危险操作用红。
- 列表行左侧主文本、右副文本，操作链接放行尾；`BoxLayout` 容器内所有子项显式 `LEFT_ALIGNMENT`，避免长短行被居中。
- 按钮统一带按压反馈（按下缩放约 0.965，松开回弹）。
