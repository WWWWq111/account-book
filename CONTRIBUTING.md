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

发布构建需要自行提供 release 签名配置（`keystore.properties` 与 keystore）。这些文件已被 `.gitignore` 忽略，请勿提交。缺少配置时 `assembleRelease` 会直接失败，不会回退到 debug 签名；开发用的 `assembleDebug` 不受影响。

## 项目约定

- 金额一律用 `Long` 以「分」为单位存储，不使用浮点数。
- 数据库结构变更需提供 Room 迁移，并把导出的 schema 更新到 `app/schemas/`。
- 备份与导入导出保持 JSON 往返无损；导入是合并语义，不覆盖本地已有账目。
- 提交信息格式为 `<type>：<摘要>`（全角冒号）。`type` 为 feat/fix/refactor/docs/chore/test，摘要不超过 30 字且句末不加标点。
- 当前仓库未包含 JVM 单元测试套件。改动请至少通过 `assembleDebug` 构建，并在设备或模拟器上手动验证受影响流程。
- 不要提交 `local.properties`、keystore、`keystore.properties`、API Key，或带真实账目数据的截图与日志。
- GitHub 是源码托管、Issue 与版本发布的主渠道；应用内更新读取本仓库 `main` 分支的 `update/version.json` 与 `update/history.json`，并从 GitHub Release 下载 APK。

## 提交 Pull Request

- 一个 PR 聚焦一个问题，说明改动内容、验证方式与已知限制。
- UI 改动请附截图或录屏；涉及数据迁移、备份或金额计算时请写明验证过的场景。
- 发现安全问题时请按 [SECURITY.md](SECURITY.md) 私下报告，不要公开披露。

## 发布流程（维护者）

正式版只在维护者本地构建与发布，`.github/workflows/android.yml` 的 Android CI 只验证 `assembleDebug`，不会上传正式 APK。

1. 确保当前位于 `main`、工作区干净，且本地提交与 GitHub `origin/main` 一致。
2. 先预演（会实际执行带正式签名的 release 构建，校验 APK 证书指纹与 SHA-256；不调用 GitHub/Gitee 写接口、不提交、不推送）：

   ```bash
   ./scripts/release.sh 1.0.1 "面向用户的更新说明" --dry-run
   ```

   Windows PowerShell 可直接运行 `python scripts\release.py 1.0.1 "面向用户的更新说明" --dry-run`。
3. 去掉 `--dry-run` 正式执行。脚本会递增 Android `versionCode`（永不回退或复用）、同步 `README.md` 当前版本、构建并校验正式签名的 APK、更新 `update/version.json` 与 `update/history.json`、创建带说明和 APK 附件的 GitHub Release、上传同一 APK 到 Gitee 国内镜像 Release、推送 `main` 与标签，最后把兼容更新元数据同步到 Gitee `master`。更新元数据的下载顺序是 Gitee 镜像优先、GitHub 备用，两个地址对应同一 APK，下载后仍校验大小与 SHA-256。
4. 首个 GitHub 版本从展示版本 `1.0.0` 重新开始，但 `versionCode` 接着既有正式版递增为 `62`，确保已安装旧版的用户能正常收到升级。以后每个新版本号由脚本按 `max(已有 versionCode) + 1` 计算。

所需凭据（都不入库）：

- Git 推送 GitHub `main` 与标签的凭据（本机 Git 凭据管理器或 SSH key）。
- GitHub API 令牌：环境变量 `GH_TOKEN` / `GITHUB_TOKEN`，或仓库根目录的 `.github_token`，需有仓库 Contents 写权限（创建 Release 与上传附件）。
- Gitee 令牌：环境变量 `GITEE_TOKEN` 或 `.gitee_token`，用于上传 Gitee 国内镜像 APK，并把新版本更新元数据同步到 Gitee `master`。旧客户端仍从 Gitee 检查更新；新客户端也能在 GitHub raw 不可达时回退到 Gitee raw。此流程只写镜像 Release、更新元数据，不改 Gitee 源码。
- Gitee 镜像使用独立标签 `gh-vX.Y.Z`（附件仍是 `account-book-vX.Y.Z.apk`），避免与旧仓库已有的 `vX.Y.Z` 标签冲突。`python scripts/gitee_mirror.py X.Y.Z` 可单独补传；重复运行先核对已有 Release/附件并下载校验哈希，不重复上传，也不会发布 GitHub。
- 若 GitHub 已公开而后续步骤中断，按脚本提示依次运行 `python scripts/gitee_mirror.py X.Y.Z`、`git push origin refs/heads/main` 和 `python scripts/sync_gitee.py` 补齐；前两步可重复运行，不会重新发布 GitHub。
