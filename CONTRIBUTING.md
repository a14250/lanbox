# 参与贡献

## 开发环境

- JDK 17
- Gradle 8.9
- Android Studio（可选，主要用命令行构建）

## 编译

```bash
# Windows 端
cd windows && gradle fatJar          # 产物 build/libs/LanBoxWin.jar

# Android 端
cd android && gradle assembleDebug   # 产物 app/build/outputs/apk/debug/
```

## 提交规范

提交信息用 `type(scope): 说明` 的形式，type 取 `feat` / `fix` / `refactor` / `docs` / `build` / `chore`：

```
feat(android): 浏览页支持多选与批量下载
fix(windows): 共享页运行状态整列居中错位
docs: 补充浏览器不支持 ftp:// 的说明
```

scope 用 `windows` / `android` / `docs` / `build`。

## 代码约定

- Kotlin 官方代码风格（4 空格缩进）。
- 两端功能尽量对齐：新增一个界面能力时，Windows（Swing）与 Android（Compose）都要有对应实现，并在 `CHANGELOG.md` 里各记一条。
- 不在代码里写死任何凭证、密钥、个人路径。
- 界面改动请附截图；Swing 端注意 `BoxLayout` 必须绑定到它管理的那个容器，且子项显式 `LEFT_ALIGNMENT`。

## 不要提交的内容

签名文件（`*.jks` / `*.keystore`）、`keystore.properties`、`local.properties`、构建产物、日志。`.gitignore` 已覆盖，请勿强行 `git add -f`。
