## 下载

- **Windows v3.4 免安装版**：解压即用（内置运行时），无需安装，支持 Windows 10/11
- **Android v2.6 APK**：`minSdk 31`，Android 12 及以上

二进制产物不随仓库提交（体积较大），获取方式二选一：

1. 看 [Releases](../../releases) 页面的正式发布包（免安装 zip、APK）；
2. 或直接跑 [build 工作流](../../actions/workflows/build.yml)，Windows fatJar 与 Android debug APK 会作为 artifact 输出（Releases 尚未创建时用这个）。
