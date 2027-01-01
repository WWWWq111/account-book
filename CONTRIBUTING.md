# 参与贡献

感谢你关注记账本。提交 Issue 或 Pull Request 前，请先阅读下面的说明。

## 环境要求

- JDK 17
- Android SDK：compileSdk / targetSdk 为 35，minSdk 为 26
- 首次构建需要访问 Google Maven、Maven Central 下载 Gradle Wrapper 与依赖

## 本地构建

1. 克隆仓库并进入仓库根目录。
2. 配置 Android SDK：设置环境变量 `ANDROID_HOME`，或在根目录新建不入库的 `local.properties`：

   ```properties
   sdk.dir=/path/to/Android/Sdk
   ```

   Windows 路径可使用正斜杠（如 `D:/Android/Sdk`）。
3. 构建 Debug APK：

   ```bash
   ./gradlew assembleDebug
   ```

   Windows：

   ```bat
   gradlew.bat assembleDebug
   ```

   APK 输出位置：`app/build/outputs/apk/debug/app-debug.apk`。

发布构建需要自行提供 release 签名配置（`keystore.properties` 与 keystore）。这些文件已被 `.gitignore` 忽略，请勿提交。

## 项目约定

- 金额一律用 `Long` 以「分」为单位存储，不使用浮点数。
- 数据库结构变更需提供 Room 迁移，并把导出的 schema 更新到 `app/schemas/`。
- 备份与导入导出保持 JSON 往返无损；导入是合并语义，不覆盖本地已有账目。
- 提交信息格式为 `<type>：<摘要>`（全角冒号）。`type` 为 feat/fix/refactor/docs/chore/test，摘要不超过 30 字且句末不加标点。
- 当前仓库未包含 JVM 单元测试套件。改动请至少通过 `assembleDebug` 构建，并在设备或模拟器上手动验证受影响流程。
- 不要提交 `local.properties`、keystore、`keystore.properties`、API Key，或带真实账目数据的截图与日志。
- 应用内更新通道当前指向 Gitee Release；GitHub 用于源码托管与问题跟踪。

## 提交 Pull Request

- 一个 PR 聚焦一个问题，说明改动内容、验证方式与已知限制。
- UI 改动请附截图或录屏；涉及数据迁移、备份或金额计算时请写明验证过的场景。
- 发现安全问题时请按 [SECURITY.md](SECURITY.md) 私下报告，不要公开披露。