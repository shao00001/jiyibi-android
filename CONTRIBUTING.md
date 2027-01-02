# 参与贡献

感谢你对「记一笔 · JiYiBi」的关注！本文档说明本地开发环境、构建与测试命令、提交与 Pull Request 规范。

## 环境要求

| 项目 | 版本 / 要求 | 依据 |
| --- | --- | --- |
| JDK | 17（Temurin 17 或 Android Studio 自带 JBR 17） | `JiYiBi/app/build.gradle.kts`：`sourceCompatibility / targetCompatibility = VERSION_17`、`kotlin { jvmToolchain(17) }` |
| Android SDK | Platform 37（`compileSdk = 37`，`compileSdkMinor = 2`）、Build-Tools 37.0.0 | `JiYiBi/app/build.gradle.kts`；本机 SDK 目录见 `JiYiBi/local.properties`（已被 `.gitignore` 忽略，不提交） |
| minSdk / targetSdk | 26（Android 8.0）/ 36 | `JiYiBi/app/build.gradle.kts` |
| Gradle | 9.6.0（wrapper 锁定，见 `JiYiBi/gradle/wrapper/gradle-wrapper.properties`） | Gradle Wrapper |
| Android Gradle Plugin | 9.5.3 | `JiYiBi/gradle/libs.versions.toml` |
| Kotlin / Compose | Kotlin 2.4.21 · Jetpack Compose BOM 2026.12.00 | `JiYiBi/gradle/libs.versions.toml` |

推荐使用 Android Studio 打开 **`JiYiBi/` 子目录**进行开发；命令行开发需先在 `JiYiBi/` 目录下新建 `local.properties`，写入本机 SDK 路径：

```properties
sdk.dir=D:/Android/Sdk
```

## 构建与单元测试

工程根目录为仓库下的 `JiYiBi/`，所有 Gradle 命令都在该目录执行。

Linux / macOS / WSL：

```bash
cd JiYiBi
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Windows PowerShell：

```powershell
cd JiYiBi
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
```

- 构建产物：`JiYiBi/app/build/outputs/apk/debug/app-debug.apk`
- 本地单元测试位于 `JiYiBi/app/src/test/kotlin/com/jiyibi/app/`，纯 Kotlin/JVM 测试，不依赖 Android 框架。
- 推送 / 发起 PR 后，GitHub Actions（`.github/workflows/android.yml`）会自动执行构建与单元测试，可在仓库 Actions 页面查看。

> 说明：在本机非 ASCII（中文）路径下，Gradle 的 worker 可能出现 classpath 编码相关的 `ClassNotFoundException`；这是本地环境问题，CI（Linux、ASCII 路径）不受影响。遇到此类问题可先用 Android Studio Sync，或参考测试类直接用 JUnit 运行。

## 代码与目录约定

- 语言：Kotlin + Jetpack Compose；缩进为 **2 个空格**，延续现有文件的命名与排版风格。
- 主要目录（详见 README「目录结构」）：
  - `app/src/main/kotlin/com/jiyibi/app/data/`：通知 / 支付成功页 / 账单文件等纯 Kotlin 解析规则（`NotifyParser`、`WeChatPayScreen`、`ManualPayScreen`、`BillCsv`、`BillXlsx` 等）
  - `app/src/main/kotlin/com/jiyibi/app/service/`：通知监听、无障碍读屏与 OCR、前台服务、存钱闹钟、快捷磁贴
  - `app/src/main/kotlin/com/jiyibi/app/overlay/`：灵动岛悬浮窗绘制
  - `app/src/main/kotlin/com/jiyibi/app/ui/`：账本、统计、自动记账、设置、存钱等 Compose 页面与账本数据层
  - `app/src/test/kotlin/com/jiyibi/app/`：单元测试
- 解析规则尽量保持纯 Kotlin、可独立测试；新增可规则化的文案判断时，优先在 `data/` 下补充对应单元测试。
- **改解析规则前先跑 fixture 回归集**：`app/src/test/kotlin/com/jiyibi/app/data/ParseFixturesTest.kt` 会遍历 `data/fixtures/` 下的脱敏样本（真机实测 / 文档参考样本未实测，各自标注证据等级与期望结果），并打印分场景样本数、通过率与待补规则清单；新增场景**必须**同时配 fixture（真实样本请按 `docs/真机采样指南.md` 采集，并先脱敏姓名 / 商户 / 长订单号；不要把未实测样本标成「真机实测」，已知缺口用 `knownGap` 标注而不是删除样本）。

## 隐私红线

本 App 未申请 `android.permission.INTERNET` 权限，所有账单、钱包与规则数据均保存在设备本地。新增功能须遵守：

- 不引入网络权限、网络请求或远程配置；
- 不上传截图、通知文本、账单内容等个人财务数据；端侧 OCR 模型仅在本机运行；
- 不把调试日志、诊断信息写到可被其他应用读取的位置。

## 提交规范

- 一次提交只做一件事，提交信息能说清「改了什么、为什么」。
- 推荐使用类型前缀（与现有提交习惯保持一致即可）：
  - `feat:` 新功能 · `fix:` 缺陷修复 · `docs:` 文档 · `refactor:` 重构 · `style:` 格式 · `test:` 测试 · `chore:` 构建 / 工程配置
- 提交信息可使用中文或英文；涉及金额、商户、对方昵称等真实样本时，提交前请打码或替换为示例数据。

## Pull Request 要求

1. 先在 Issue 中说明背景与方案，避免重复劳动；PR 描述里关联对应 Issue 编号。
2. 自测通过：debug 构建成功、相关单元测试通过；改动 UI 请附前后截图，改动自动记账请附入账结果或关键日志。
3. 新增逻辑应补充对应单元测试；修改解析规则时，注意覆盖正常、噪声、边界样本，**并先跑 `ParseFixturesTest` fixture 回归集**：新增或修复的解析场景必须配一条 fixture（含证据等级与期望结果），修复缺口后把对应 `knownGap` 改为正常断言，不要删除失败样本。
4. 不要提交 `local.properties`、keystore、`.workbuddy/` 目录、真机备份与本地 APK 等本机私有文件（`.gitignore` 已默认排除）。
5. 不得弱化或删除 README 中已声明的实测范围与已知限制；新场景未经真机验证前，请勿在代码注释、文档或 UI 文案中宣称「已支持 / 已实测」。

## 报告问题

缺陷反馈请使用仓库的 Issue 模板，填写机型、系统版本、App 版本、复现步骤与日志；安全与隐私相关问题见 [SECURITY.md](SECURITY.md)。
