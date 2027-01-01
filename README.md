<p align="center">
  <img src="screenshots/app_icon_512.png" width="112" alt="记一笔图标" />
</p>

<h1 align="center">记一笔 · JiYiBi</h1>

<p align="center">
  一款本地优先、自动记账、带「顶部灵动岛」提醒的 Android 记账 App
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue.svg" alt="License: MIT" /></a>
  <img src="https://img.shields.io/badge/Platform-Android%208.0%2B%20(minSdk%2026)-3ddc84.svg" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4.svg" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Network-No%20INTERNET%20Permission-lightgrey.svg" alt="No INTERNET permission" />
</p>

## ✨ 核心特性

- **自动记账（微信 / 支付宝）**
  - 监听支付通知，纯 Kotlin 规则解析金额、收支方向、交易对手与商户，自动过滤退款、待支付、理财搬运和营销噪声。
  - 商户分类规则记忆：不认识的商户先请你确认，「教一次，以后不用管」；不确定的账单进入待确认队列，避免误记。
  - **端侧 OCR / 读屏兜底**：针对拼多多等不发送支付通知的场景，在付款完成后的短时间窗口内识别「支付成功」页面金额（ML Kit 中文模型端侧识别，不上传图片）。
- **多钱包与转账**
  - 支持微信、支付宝、银行卡、现金、其他钱包；设置起始余额后每笔收支自动增减。
  - 区分普通支出/收入、**钱包内部互转**（不计入收支）与**对外转账**（计入支出），支持对方名字与备注。
- **预算、统计与日历**
  - 月度预算与剩余额度进度条、收支分类统计、账单详情与备注、按天翻看的月历账单。
- **「存一笔」与定期存钱计划**
  - 账本翻面进入存钱罐：手动存钱记录目标与进度；定期存钱支持「每月固定日」或「每 N 天」，通过系统闹钟到点自动结算扣款，并支持误扣后一键退回原钱包。
- **顶部灵动岛 / 超级岛提醒**
  - 付款或定期扣款后在屏幕顶端（避开前置摄像头）弹出悬浮胶囊/卡片，自动检测下拉通知栏与其他岛让位；支持 Shizuku 辅助授权系统权限。
- **液态玻璃视觉**
  - Jetpack Compose + Haze 2 毛玻璃/液态玻璃质感、滚动数字（Odometer）金额动效。

## 📱 应用截图

<table>
  <tr>
    <td align="center"><img src="screenshots/01_home.png" width="180" /><br/>首页账本与预算</td>
    <td align="center"><img src="screenshots/03_auto.png" width="180" /><br/>自动记账与商户规则</td>
    <td align="center"><img src="screenshots/02_stats.png" width="180" /><br/>收支统计</td>
    <td align="center"><img src="screenshots/12_wallet.png" width="180" /><br/>多钱包余额管理</td>
  </tr>
  <tr>
    <td align="center"><img src="screenshots/14_island_alipay.png" width="180" /><br/>付款灵动岛提醒</td>
    <td align="center"><img src="screenshots/11_transfer.png" width="180" /><br/>钱包互转</td>
    <td align="center"><img src="screenshots/18_save_goal.png" width="180" /><br/>存钱目标</td>
    <td align="center"><img src="screenshots/29_calendar_open.png" width="180" /><br/>日历账单</td>
  </tr>
</table>

> 完整 32 张真机/模拟器截图与预览页见 [`screenshots/`](screenshots/index.html)，UI 原型见 [`mockup/index.html`](mockup/index.html)。
> 以上截图均为演示数据。

## 🛠 技术栈与配置要求

- **语言与 UI**：Kotlin 2.4.21 · Jetpack Compose（BOM 2026.12.00）· Material 3
- **核心依赖**：Haze 2.3.0（毛玻璃）、compose-rolling-text（滚动数字）、Shizuku API 13.1.5（辅助授权）、ML Kit Text Recognition Chinese 16.0.1（端侧 OCR）
- **环境要求**：
  - JDK 17
  - Android SDK Platform 37（`compileSdk = 37`，`targetSdk = 36`，最低运行 Android 8.0 / API 26）
  - Android Gradle Plugin 9.5.3 / Gradle 9.6.0

## 🚀 下载与本地构建

### 方式一：直接安装 APK（普通用户）

前往仓库右侧 **Releases** 页面下载最新测试版 APK（Release 中的安装包为 debug 签名，适合体验与测试；正式分发请自行签名 release 包）。如果手机已安装同包名但签名不同的版本，需先备份并卸载旧版再安装。

### 方式二：从源码构建（开发者）

1. 克隆仓库：
   ```bash
   git clone https://github.com/shao00001/jiyibi-android.git
   cd jiyibi-android/JiYiBi
   ```
2. 在 `JiYiBi/` 目录下新建 `local.properties`（此文件已被 `.gitignore` 忽略，不会提交），写入本机 Android SDK 路径：
   ```properties
   sdk.dir=D:\\Android\\Sdk
   ```
   > 注意路径中的反斜杠需要写成双反斜杠，或使用正斜杠 `sdk.dir=D:/Android/Sdk`。
3. 使用 Android Studio 打开 **`JiYiBi` 子目录**进行 Sync 与运行；或在命令行执行（Windows PowerShell）：
   ```powershell
   .\gradlew.bat :app:assembleDebug
   ```
   生成的安装包位于 `JiYiBi/app/build/outputs/apk/debug/app-debug.apk`。

> `gradle/wrapper/gradle-wrapper.properties` 默认配置了腾讯云 Gradle 镜像加速国内下载；海外构建如下载异常，可改回官方地址 `https://services.gradle.org/distributions/gradle-9.6.0-bin.zip`。

运行单元测试：
```powershell
.\gradlew.bat :app:testDebugUnitTest
```

## 📂 目录结构

```text
├── JiYiBi/                     # Android Gradle 工程根目录（在 Android Studio 中打开此目录）
│   ├── app/src/main/kotlin/com/jiyibi/app/
│   │   ├── data/               # 通知解析 NotifyParser、支付成功页识别 WeChatPayScreen、入账闸门 PayGate
│   │   ├── service/            # 通知监听、灵动岛无障碍与前台服务、定期存钱闹钟
│   │   ├── overlay/            # 顶部灵动岛悬浮窗绘制
│   │   ├── shizuku/            # Shizuku 权限授予
│   │   └── ui/                 # 账本、统计、自动记账、权限引导、存钱与统计等 Compose 页面
│   └── app/src/test/           # 本地单元测试
├── docs/                       # 设计研究文档：通知抓取、灵动岛实现、多钱包转账、存一笔与翻面
├── screenshots/                # 应用截图与 HTML 预览画廊
└── mockup/                     # 交互原型 HTML
```

## ⚠️ 实测范围与已知限制（重要）

> **请务必在下载或二次开发前阅读：**

- **目前仅实测验证过两个支付场景**：
  1. **拼多多购物付款**（包括微信收银台不发送系统通知时，通过端侧 OCR / 读屏兜底识别「支付成功」页金额）；
  2. **微信付款码转账**（线下扫码 / 付款码支付后的转账通知）。
- **其他支付场景未做实测保证**：微信其他入口付款、支付宝各类付款、银行卡直接扣款等虽按通用规则做了兼容解析，但未逐一实机验证，识别准确率与字段完整性请以实际为准，可能出现漏记或金额/商户识别偏差。
- **微信内好友通过聊天窗口发起的转账无法监听，必须手动填写**：
  - 微信好友之间在聊天界面直接发的「转账」（以及收款确认过程）**不会向系统推送可被本 App 解析的标准支付扣款通知**，因此**本 App 无法自动监听和入账**这类好友聊天转账。
  - 发生此类转账时，请打开「记一笔」**手动记一笔**（选择支出/收入、对应钱包并填写金额与对方/备注），或查看待确认提示手动补录。
- **建议养成核对习惯**：由于依赖系统通知与支付页展示规则，请定期核对「钱包余额」是否与实际一致，发现漏记及时手动补记。

## 🔐 权限与隐私说明

本 App 未申请 `android.permission.INTERNET` 权限，所有账单、钱包与规则数据均保存在设备本地（SharedPreferences），作者不收集、不上传任何个人财务数据。

| 权限 / 能力 | 用途说明 |
| --- | --- |
| 通知使用权（Notification Listener） | 仅监听微信与支付宝包名的支付通知，解析金额与商户并自动记账 |
| 悬浮窗（SYSTEM_ALERT_WINDOW）与前台服务 | 在其他 App 上方绘制付款/扣款灵动岛胶囊与卡片 |
| 无障碍服务（Accessibility） | 检测通知栏下拉与其他灵动岛窗口以便自动避让；在刚出现支付收银台后的短时间窗口内读取「支付成功」页面文字，或截屏后经 ML Kit **端侧 OCR** 识别金额 |
| 开机自启与闹钟（RECEIVE_BOOT_COMPLETED / Alarm） | 定期存钱计划到点唤醒结算，以及在开机、手动改时间或改时区后重新对表 |
| Shizuku（可选） | 仅通过 shell uid 辅助授予上述系统权限，减少手动跳转设置 |

> **使用提示**：微信/支付宝的通知样式与「支付成功」页面结构可能随版本更新变化，自动记账无法保证 100% 识别；建议定期核对钱包余额。本软件按 MIT 协议「按原样」提供，不对账务准确性或资金损失承担责任。微信、支付宝等名称仅用于说明兼容的支付通知来源，本项目与相关公司无隶属关系。

## 📄 开源协议与第三方声明

本项目自有代码采用 [MIT License](LICENSE) 开源。

第三方组件遵循各自许可证：

- [Haze](https://github.com/chrisbanes/haze) — Apache License 2.0
- [compose-rolling-text](https://github.com/morozione/compose-rolling-text) — Apache License 2.0（Copyright 2024 Ivan Moroz）
- [Shizuku API](https://github.com/RikkaApps/Shizuku-API) — Apache License 2.0
- [ML Kit Text Recognition](https://developers.google.com/ml-kit/terms) — 遵循 Google ML Kit 服务条款（模型端侧运行）
- [AndroidX / Jetpack Compose](https://developer.android.com/jetpack/compose) — Apache License 2.0

欢迎提交 Issue 反馈兼容问题，或提交 Pull Request 一起改进！
