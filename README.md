# 今吃 (Jinchi)

[![CI](https://github.com/Choco-emmm/jinchi/actions/workflows/ci.yml/badge.svg)](https://github.com/Choco-emmm/jinchi/actions/workflows/ci.yml)
[![Android API 29+](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84)](app/version.properties)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

**今吃**是一款面向大学城与个人日常场景的**本地优先 Android 餐饮决策与限时团购追踪助手**。它把「下一顿吃什么」「微信群校园团餐接龙」「线上烘焙/团购订单与囤货」以及「用餐复盘」收拢在一个无后端、完全离线可用的 App 里，并支持按需接入自己的 OpenAI 兼容模型（BYOK）增强通知解析与推荐。

> 仓库原名 `campus-eats`，现已更名为 `jinchi`。

## 核心能力

- **今日行动首页（「今日」）**：首屏只展示此刻能跟的团（「现在可订」）、今日待办（「待取餐」+「临期囤货」），以及基于个人印象与近期用餐记录的「下一顿吃什么」翻牌推荐。
- **微信群团购自动捕获（「开团·囤货」）**：
  - 本地 `NotificationListenerService` 实时监听已绑定的微信群 / 商家私聊通知，按纯本地规则解析开订、截单、取餐时刻与常用取餐点，**默认零 Token 消耗**；
  - 对话术不规律的群可按来源单独开启 **AI 托管**，并持续提炼**商家运行画像**（锁定预订窗口 + AI 推测规律，支持人工编辑升格锁定）；
  - **校园团餐**走极轻「已跟团」闭环（选实选取餐点 + 一句速记 → 驱动首页待取餐与餐后记一餐，无需建订单）；**线上团购**支持完整跟团订单、订单截图全屏回看、预计收货追踪与一键入库囤货。
- **三温区囤货与采购建议**：管理常温 / 冷藏 / 冷冻现货批次与保质期提醒，支持结合现货与在途订单生成采购建议，防止重复囤货。
- **离线 OCR 与智能捕获**：内置 ML Kit 中文离线 OCR，支持系统分享截图、拍照或粘贴群文本，一键自动路由到开团活动、跟团订单、用餐记录或店铺收藏。
- **商家与渠道管理（「商家」）**：统一归档常驻外卖、校园团餐、线上团购与零售品牌，关联微信群、小程序（群接龙 / 快团团等）、美团 / 淘宝等外部渠道，一键跳转原平台。
- **带图全量备份与同校清单（「我的」）**：
  - 个人全量备份默认导出带回看配图与商家运行画像的 `.zip` 归档（也保留纯文本 JSON 选项），支持自动识别导入、清空恢复前的无损回滚快照；
  - **同校清单模板**仅导出纯文本商家与渠道清单，自动剥离配图、用餐记录、私人备注与所有密钥，可直接分享给同校同学。

## 隐私与设计边界

**今吃做什么：**
- **完全本地优先**：无自建后端、无账号登录、无遥测上报，全部数据保存在本机 Room 数据库与 DataStore 中。
- **透明可控的可选 AI（BYOK）**：不填 API Key 也能完整使用；开启后支持发送前本地脱敏、仅对选定发团来源启用 AI 托管，并在端内保留 7 天外发审计与 Token 用量记录。

**今吃不做什么：**
- 不做平台爬虫、不自动抢单、不代发微信消息或自动下单。
- 当前仅支持 Android 10+（API 29+），暂无 iOS 版本。

## 快速上手（用户）

1. **下载安装**：前往 [下载页](https://jinchi.choconote.cn/) 或本仓库 [Releases](https://github.com/Choco-emmm/jinchi/releases) 下载 `arm64-v8a` APK（需 Android 10 及以上）。
2. **建立你的商家池**：在「商家」页手动添加常吃店铺，或在「我的 → 备份与同校分享」导入同学分享的同校清单。
3. **开启团购通知捕获（可选）**：在「我的 → 通知捕获设置」授予通知使用权，点击「从通知栏 / 最近群聊选择」或上传微信群列表截图批量绑定发团来源。
4. **配置 BYOK 模型（可选）**：如需对不规律发团群开启 AI 托管或使用 AI 识图/推荐，在「我的 → AI 设置」填入自己的 OpenAI 兼容接口地址与 API Key（仅存本机加密存储）。

## 从源码构建（开发者）

### 环境要求
- **JDK 17**（Gradle 8.13；Windows 上可通过 `scripts/gradle.ps1` 自动定位 JDK 17/21）
- **Android SDK**：`compileSdk = 35`、`targetSdk = 35`、`minSdk = 29`

### 构建与验证命令

Windows（PowerShell）：

```powershell
# 全量验证（单元测试 + Android Lint + Debug APK，与 CI 同口径）
.\scripts\gradle.ps1

# 仅跑单个测试类
.\scripts\gradle.ps1 testDebugUnitTest --tests "com.campuseats.ui.MealCaptureUiTest"

# 仅打 Debug APK
.\scripts\gradle.ps1 assembleDebug
```

Linux / macOS：

```bash
./gradlew testDebugUnitTest :release-tools:test lintDebug assembleDebug --console=plain
```

### 技术栈概览
- **UI**：Kotlin + Jetpack Compose（Material 3），单 Activity + `NavHost`
- **持久化**：Room（SQLite + 导出的版本 Schema）+ Jetpack DataStore Preferences
- **离线识别**：Google ML Kit Chinese Text Recognition
- **测试**：JUnit 4 + Robolectric + Compose UI Testing（全部外部副作用经 `AppContainer` 注入确定性假实现）

## 文档导航

- [GLOSSARY.md](GLOSSARY.md) — 项目统一领域词汇表
- [docs/architecture.md](docs/architecture.md) — 包结构、依赖注入接缝与界面路由
- [docs/adr/](docs/adr/) — 架构决策记录（ADR-0001 起）
- [docs/agents/android-dev.md](docs/agents/android-dev.md) — 构建、Windows CLI 与本地 ADB 调试指南
- [docs/agents/android-testing.md](docs/agents/android-testing.md) — 单元测试、Room 迁移与 Compose UI 测试指南
- [docs/release.md](docs/release.md) — 单源版本号、CI 自动发版与静态分发说明
- [CHANGELOG.md](CHANGELOG.md) — 版本更新日志

## License

本项目基于 [MIT License](LICENSE) 开源。
