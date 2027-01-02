<p align="center">
  <img src="screenshots/app_icon_512.png" width="112" alt="记一笔图标" />
</p>

<h1 align="center">记一笔 · JiYiBi</h1>

<p align="center">
  一款本地优先、自动记账、带「顶部灵动岛」提醒的 Android 记账 App
</p>

<p align="center">
  <a href="https://github.com/shao00001/jiyibi-android/actions/workflows/android.yml"><img src="https://github.com/shao00001/jiyibi-android/actions/workflows/android.yml/badge.svg" alt="Android CI" /></a>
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
- **导入微信 / 支付宝账单**
  - 在「设置 → 账本数据 → 导入账单」选择官方导出的账单文件（微信支付账单 **XLSX / CSV**、支付宝交易流水 CSV；压缩包先解压）：自动识别编码与来源，按商户猜分类，区分转账、红包、经营收款、退款与提现/充值等不计收支行；经营码收入默认落银行卡钱包。
  - 先给出预演（共多少行、可导入多少笔、跳过重复多少笔、忽略多少行），确认后才写入；同一份账单重复导入不会重复记账（按订单号 + 时间 + 金额去重，也能认出通知已自动入账的同笔交易）。
- **收款账本（可选，默认关）**
  - 设置页一键开启：首页显示「今日收款」卡，点开是日结（净额 / 笔数 / 客单价 / 较昨日 / 渠道分布 / 当日流水 / 现金盘点 / 存钱罐联动 / 复制日结单），日切时间可设 0 / 2 / 4 / 6 点。
  - 客户与应收：带名字的收入自动建客户档案；应收支持新增、部分 / 全额核销，首页与自动页显示待收合计；快捷收款弹层两步记一笔收入。
  - 统计页「支出 / 收入」切换：收入构成、渠道构成、Top 客户、近 7 天收款。
  - 自动识别增强：退款到账自动冲减原收入（负数收入 + 原收入标记已退）；开启收款账本或命中「收入规则」后，到账收入静默入账并提示，不再逐笔弹岛确认。
  - 数据出口：导出 CSV（UTF-8 BOM）、口令加密的全量 JSON 备份与恢复。
- **预算、统计与日历**
  - 月度预算与剩余额度进度条；统计页支持「支出 / 收入」视角与「本月 / 近 3 月 / 近 6 月 / 本年」时间范围切换，含区间汇总（支出 / 收入 / 结余 / 日均）、近 6 个月收支双柱趋势（点月份可跳转）、分类排行（金额 / 笔数 / 占比 / 进度条）与预算执行卡（本月预算、已用、剩余、剩余天数日均可用、与上月同期对比）；账单详情与备注、按天翻看的月历账单。
- **自定义分类**
  - 「设置 → 账本数据 → 分类管理」可新增、重命名、删除与调整支出 / 收入分类顺序（最多 12 字、不可重名、保底「其他」）；重命名同步更新历史流水与规则，删除后相关流水与规则自动归入「其他」。记一笔、详情改分类、待确认分类、规则编辑与灵动岛收入分类均读取自定义分类。
- **「存一笔」与定期存钱计划**
  - 账本翻面进入存钱罐：手动存钱记录目标与进度；定期存钱支持「每月固定日」或「每 N 天」，通过系统闹钟到点自动结算扣款，并支持误扣后一键退回原钱包。
- **顶部灵动岛 / 超级岛提醒**
  - 付款或定期扣款后在屏幕顶端（避开前置摄像头）弹出悬浮胶囊/卡片，自动检测下拉通知栏与其他岛让位；支持 Shizuku 辅助授权系统权限。
- **液态玻璃视觉**
  - Jetpack Compose + Haze 2 毛玻璃/液态玻璃质感、滚动数字（Odometer）金额动效。
- **本地加密存储**
  - 账本持久化使用本地 SQLite 快照表（`snapshots`，只保留最近 3 份），每条快照以 Android Keystore 中不可导出的 AES-256-GCM 密钥加密并附 SHA-256 校验，数据库文件不含明文商户 / 金额；旧版 SharedPreferences 明文数据在首次启动时自动迁移、读回校验通过后删除明文，Keystore 失效或快照损坏时回退旧存储恢复并重新加密写回。详见 [`docs/数据层加固.md`](docs/数据层加固.md)。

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

## 📚 项目文档

- [贡献指南](CONTRIBUTING.md)：环境要求、构建与单元测试命令、提交与 PR 规范
- [更新日志](CHANGELOG.md)：按日期归并的功能、修复与已知限制
- [安全与隐私说明](SECURITY.md)：本地隐私模型、数据存储位置与漏洞报告流程
- [自动记账覆盖矩阵](docs/自动记账覆盖矩阵.md)：各支付场景实测状态、样本数与通过率、代码依据与待真机确认项
- [真机采样指南](docs/真机采样指南.md)：8 类支付 / 收款场景的 0.01 元采样步骤、识别日志期望与日志复制方法
- [数据层加固](docs/数据层加固.md)：本地 SQLite 加密快照、Android Keystore 密钥与迁移 / 回退流程

## ⚠️ 实测范围与已知限制（重要）

> **请务必在下载或二次开发前阅读：**

- **目前仅实测验证过两个支付场景**：
  1. **拼多多购物付款**（包括微信收银台不发送系统通知时，通过端侧 OCR / 读屏兜底识别「支付成功」页金额）；
  2. **微信付款码转账**（线下扫码 / 付款码支付后的转账通知）。
- **其他支付场景未做实测保证**：微信其他入口付款、支付宝各类付款、银行卡直接扣款等虽按通用规则做了兼容解析，但未逐一实机验证，识别准确率与字段完整性请以实际为准，可能出现漏记或金额/商户识别偏差。
- **微信内好友通过聊天窗口发起的转账无法自动监听，用通知栏磁贴手动识屏补记**：
  - 微信好友之间在聊天界面直接发的「转账」（以及收款确认过程）**不会向系统推送可被本 App 解析的标准支付扣款通知**，自动监听覆盖不到这类页面。
  - 补记方式一（推荐，Android 11+）：在「设置」页把「记一笔·识屏」加到控制中心（或控制中心编辑里手动拖入快捷开关）。停在好友转账 / 收款结果页时，**下拉通知栏点一下「记一笔·识屏」**：自动收起通知栏、截当前屏并端侧 OCR，认出「转给 XX / 已收款」后弹出灵动岛确认卡，点「就这么记」入账。磁贴只识别好友转账 / 收款页，普通支付成功页仍交给自动路径，自动已认到的同金额也会让位，不会重复弹卡；平时不点磁贴就不运行。
  - 补记方式二：打开「记一笔」**手动记一笔**（选择支出/收入、对应钱包并填写金额与对方/备注）。
- **建议养成核对习惯**：由于依赖系统通知与支付页展示规则，请定期核对「钱包余额」是否与实际一致，发现漏记及时手动补记。
- **样本与通过率（2027-01-02，fixture 回归集 `ParseFixturesTest` 真实输出）**：回归集共 **63 条** fixture——已真机实测 **5 条（5/5，100.0%）**、文档参考样本未实测 **58 条（55/58，94.8%）**，合计通过率 **95.2%（60/63）**；3 条已知缺口（纯红包 / 报销 / 代发工资通知未在 `parse` 入口放行，标记 `knownGap`）计入分母、不计通过，详见 `docs/自动记账覆盖矩阵.md` §五。**参考样本来自文档与既有单测，不等同真机实测**；真机实测仍只覆盖上表两个支付场景与好友转账 OCR / 手动磁贴。想帮我们把缺失场景补成真机样本：按 [`docs/真机采样指南.md`](docs/真机采样指南.md) 用 0.01 元逐类触发，在「自动 → 识别日志」卡片点「复制日志」把脱敏日志发回即可（日志只存本机、不联网）。
- **2027-01-02 收款场景 P0 修复（未做真机收款抓样，先用单元测试与编译验证）**：
  - 收款通知识别细分：个人码 / 经营码 / 红包 / 群收款 / AA / 赞赏 / 转账，收入自动落到「经营收款 / 红包 / AA 代收 / 报销 / 工资 / 转账收入」等分类，经营码到账默认落银行卡钱包；
  - 微信收款成功页（扫码收款 / 收款到账）加入读屏与端侧 OCR 解析，通知栏磁贴「记一笔·识屏」也不再放弃无对方昵称的收款码页；
  - 灵动岛改为事件队列：待处理期间新事件排队不覆盖，胶囊超时 / 无法弹岛 / 宿主切换时自动写入「待确认」（`Tag.PENDING`），收入卡片支持在岛上切换收入分类；
  - 仍需真机确认：微信收款成功页的 Activity 类名是否命中现有读屏窗口、支付宝收款页暂无 OCR 兜底；样本采集表见 `docs/收款场景调研与改进.md` §7。
- **2027-01-02 新增账单导入（微信 XLSX / 支付宝 CSV）**：
  - 解析与映射逻辑（`data/BillCsv.kt`、`data/BillXlsx.kt`、`ui/BillImport.kt`）有单元测试覆盖（微信 XLSX/CSV、支付宝新版 / 旧版 GBK、Excel 序列日期、退款抵扣、去重、重复导入幂等）；
  - 支持微信支付账单 XLSX / CSV、支付宝新版账单 CSV、支付宝旧版 GBK 账单 CSV；暂不支持银行流水、微信「零钱通」内部转入转出以外的特殊账务；
  - 示例文件见 `docs/账单导入示例/`，真机端到端导入待导出真实账单后验证。

## 🔐 权限与隐私说明

本 App 未申请 `android.permission.INTERNET` 权限，所有账单、钱包与规则数据均保存在设备本地（SQLite 数据库 `jiyibi_ledger.db` 中的加密快照，加密密钥由 Android Keystore 生成且不可导出，数据库文件不含明文商户 / 金额），作者不收集、不上传任何个人财务数据。

| 权限 / 能力 | 用途说明 |
| --- | --- |
| 通知使用权（Notification Listener） | 仅监听微信与支付宝包名的支付通知，解析金额与商户并自动记账 |
| 悬浮窗（SYSTEM_ALERT_WINDOW）与前台服务 | 在其他 App 上方绘制付款/扣款灵动岛胶囊与卡片 |
| 无障碍服务（Accessibility） | 检测通知栏下拉与其他灵动岛窗口以便自动避让；在刚出现支付收银台后的短时间窗口内读取「支付成功」页面文字，或截屏后经 ML Kit **端侧 OCR** 识别金额；也可由通知栏磁贴「记一笔·识屏」手动触发一次截屏，仅识别微信好友转账 / 收款结果页 |
| 控制中心快捷开关（TileService） | 提供一个「记一笔·识屏」磁贴，仅在用户点击时触发一次截屏识别，平时不运行、不截图 |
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
- **2027-01-02 新增收款账本 P1（客户 / 应收、退款冲减、收入视角、日结、导出备份、收入规则静默入账、收款必看）**：
  - 详见 `docs/收款场景-补齐说明.md`；单测 95 例通过，真机仅验证安装启动与设置页新卡片渲染；
  - 未做：应受到期闹钟提醒、经营码手续费文案拆分与三列展示、岛内撤销条、支付宝收款 OCR；日结单为复制到剪贴板，未接分享面板。
- **2027-01-02 本轮补齐（统计增强 / 自定义分类与存储加固 / 识别日志 / 开源工程化）**：
  - 统计页：新增时间范围切换、区间汇总、近 6 个月收支趋势、分类排行、预算执行卡（不改原有环图 / 7 天柱图 / 常付款方 / 收入视角，新模块跳过待确认流水与内部转账）；
  - 自定义分类：`ui/Ledger.kt` 收支分类可增删改排序并持久化，`ui/screens/CategorySheet.kt` 分类管理弹层从设置页进入；重命名 / 删除会同步迁移流水与规则；
  - 存储加固：`data_v2` 写入前把上一份有效 JSON 备份到 `data_v2_bak`，主键损坏时回退备份并提示「已从备份恢复」；JSON 增加 `version: 3`（本轮后续已改为 SQLite 加密快照，见下一条）；
  - 识别日志：`data/ParseLog.kt` 记录通知 / 读屏 / OCR / 手动识屏各分支的结果与原因（最多 80 条、本地持久化、不保存通知全文），自动记账页新增可折叠「识别日志」卡片；
  - 工程化：新增 `.github/workflows/android.yml`（JDK 17 + Android SDK 37，构建与单测并上传 APK artifact）、Issue / PR 模板、`CONTRIBUTING.md`、`CHANGELOG.md`、`SECURITY.md`、`docs/自动记账覆盖矩阵.md`；本地单测 101 例通过（新增 `LedgerCategoryTest` 6 例覆盖自定义分类逻辑），真机覆盖安装与统计页 / 设置页分类管理 / 自动页识别日志卡片渲染正常；
  - 已知限制：快捷收款弹层与订阅弹层的分类选项仍是固定列表（未接入自定义分类）；预算仍为单一月度总额（无分类预算 / 周期预算 / 超支提醒）；CI 尚未在 GitHub 实跑。
- **2027-01-02 数据层加固（本地 SQLite + Keystore 加密存储）**：
  - `ui/LedgerStore.kt`（新增）：`LedgerStore` 接口 + `SqliteLedgerStore`；表 `snapshots(id, version, sha256, payload BLOB, created_at, tx_count)`，每次 persist 在单事务内插入新快照并只保留最近 3 份，`PRAGMA synchronous=FULL` 同步落盘；payload 为 AES-256-GCM 加密的 `iv(12B) || ciphertext`，密钥由 Android Keystore 生成的不可导出 AES-256 密钥（固定 alias，随机 IV 强制），读取时解密 + SHA-256 校验失败的损坏快照自动跳过并尝试上一份；
  - `ui/Ledger.kt`：`init()` 优先走 SQLite 加密快照，旧 `data_v2 / data_v2_bak` 明文一次性迁移写入后做读回校验（解密 + SHA-256 + tx/wallet/rule/customer 计数一致），通过才删除明文键、只留 `migrated_to_sqlite=true` 标记，之后 `persist()` 只写加密 DB 不再写明文 prefs；Keystore 失效或全部快照不可用（或迁移校验失败）时回退旧 prefs 恢复并提示 `restoreWarning`，可写回时重新加密写回；启动日志 tag `LedgerStore` 输出 `path=sqlite / legacy->sqlite / fallback-legacy / seed`；`seed() / clearLedger() / restoreBackup() / backupJson()` 等公开 API 与语义不变；
  - 验证：`LedgerStoreTest` 新增 10 例纯 JVM 单测（AES-GCM 加解密、SHA-256、损坏快照跳过、旧 prefs 取舍、启动路径决策、迁移读回校验），全部单测 111 例通过；小米 15 覆盖安装实测 `legacy->sqlite` 迁移后首页 17 笔流水 / 4 个钱包 / 微信零钱 ¥1,398.05 / 预算 ¥1,200.00 与迁移前一致，重启走 `sqlite` 路径；`run-as` 查看 `jiyibi_ledger.db` 及 journal 不含明文商户名，`jiyibi_ledger.xml` 仅剩 migrated 标记（125 字节）；详见 [`docs/数据层加固.md`](docs/数据层加固.md)；
  - 仍有限制：仍是 SQLite 快照表存整账本 JSON 密文，未做 Room / 按业务表建模与增量写入；本地密钥不要求用户认证（未做应用锁）；损坏快照与 Keystore 失效分支由单元测试覆盖，未在真机手动破坏复现。
- **2027-01-02 真机采样流水线 + fixture 脱敏回归集**：
  - 新增 fixture 回归框架 `JiYiBi/app/src/test/kotlin/com/jiyibi/app/data/fixtures/ParseFixtures.kt` + `ParseFixturesTest.kt`：统一 fixture 模型（id / 场景 / 来源类型 / 脱敏输入 / 期望结果 / 证据等级 / knownGap），收拢 63 条样本——已真机实测 5 条（拼多多 OCR 2、好友聊天转账手动识屏 3，姓名脱敏为「李*航」）、文档参考样本未实测 58 条；遍历现有 `NotifyParser` / `WeChatPayScreen` / `ManualPayScreen` 公开 API 断言期望并打印分来源样本数、通过率、knownGap 与待补规则清单；当前 **实测 5/5（100.0%）、参考 55/58（94.8%）、合计 60/63（95.2%）**，3 条 knownGap（N07 红包 / A05 报销 / A06 代发工资通知入口未放行）不删除、单列待补规则；全部单测 117 例通过；
  - 诊断与采样辅助：`data/ParseLog.kt` 支持「复制诊断日志」纯文本导出（`formatDiagnostics / exportText / copyToClipboard`），自动记账页识别日志卡片新增「复制日志」按钮与页内提示；`service/PayNotificationListener.kt` 对微信 / 支付宝通知（含被忽略 / 无金额分支）额外记录脱敏原始字段摘要（title / text / bigText / subText / lines，≥8 位连续数字中段打码，总长 ≤120 字，存入 `ParseLogEntry.raw`，兼容旧 JSON），识别与入账逻辑未改；
  - 文档：新增 `docs/真机采样指南.md`（8 类场景 + 退款 / 提现噪声的 0.01 元采样清单、期望日志、复制方法、注意事项）；`docs/自动记账覆盖矩阵.md` 每行补充样本数 / 通过率 / 最近验证日期与 §五真实汇总；`CONTRIBUTING.md` 增加「改解析规则前先跑 fixture、新增场景必须配 fixture」；
  - 真机验证（小米 15，2027-01-02）：`adb install -r` 覆盖安装（不清数据、沿用原账本）启动无 FATAL，`LedgerStore` 走 sqlite 路径；自动记账页识别日志卡片「复制日志」按钮渲染正常，因当前无识别记录，点击提示「暂无记录可复制」，未写入剪贴板、未改账本；
  - 仍缺真机样本（需用户按 `docs/真机采样指南.md` 实付 0.01 元补采）：支付宝付款码 / 商家码付款、支付宝收款成功页、微信扫个人码 / 经营码收款、微信付款码转账通知原文、群收款 / 红包 / 赞赏、退款到账、提现 / 充值噪声、拼多多 OCR 与好友转账（回归复采）。
