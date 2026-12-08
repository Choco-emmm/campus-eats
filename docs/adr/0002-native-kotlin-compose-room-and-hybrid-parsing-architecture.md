# 0002. 采用原生 Kotlin + Compose、Room/双模式 JSON 与离线优先混合解析架构

在已确立的「GitHub 开源、本地优先、零中心化后端 Android 工具」定位（见 ADR-0001）下，Campus Eats V1 采用**纯原生 Kotlin + Jetpack Compose（Material 3）**单模块工程，以 **SQLite（Room）+ Jetpack DataStore** 作为本地持久化与偏好存储，配套**「个人全量备份」与「去隐私同校清单模板」双模式 JSON 交换边界**；解析层采用 **Google ML Kit Bundled 中文离线 OCR + 纯 Kotlin L1 规则主干 + 可选 BYOK OpenAI 兼容 L2 显式兜底**（预留 Vision 多模态扩展点），底层提醒与通知捕获分别基于 **`AlarmManager` 精准闹钟（辅以可选 `CalendarContract` 兜底）** 与 **默认监听目标应用弹窗 → 本地 L1 关键词过滤入库为捕获线索（永不自动清通知，支持按来源屏蔽）** 实现。

## Considered Options

- **跨端框架（Flutter / KMP）**：虽具备跨端潜力，但 V1 已明确不做 iOS（未来若转向校内公开版亦按 ADR-0001 切换微信小程序而非 iOS App）；且核心能力重度绑定 `NotificationListenerService`、`cancelNotification`、`ACTION_SEND`、`AlarmManager` 与本地数据库写入，跨端框架仍需维护完整 Kotlin 原生服务层并承担双栈数据同步与引擎桥接复杂度。
- **纯本地 JSON 文件直读写（无 SQLite/Room）**：前期实现更轻，但难以稳健处理后台通知监听服务与前台 Compose UI 的并发读写，也缺乏索引去重、历史**用餐记录**聚合查询与版本迁移能力。
- **端侧重型 OCR（PaddleOCR / RapidOCR NDK 推理）或 V1 直接强依赖多模态大模型识图**：PaddleOCR 需引入原生 C++/ONNX 推理库并显著增加包体与维护成本；而强依赖云端多模态模型会打破“零 Key 即可 100% 离线闭环”的产品底线。
- **`WorkManager` 作为准点提醒主通道或后台静默自动调用 L2 LLM**：国产 Android ROM 对 `WorkManager` 周期调度延迟不可控，难以保证开团/查价准点；后台自动将微信通知发送至外部 LLM 存在不可接受的隐私外泄与意外扣费风险。

## Consequences

- **构建与分发边界**：设定 `minSdk = 29`（Android 10+）、`targetSdk = 35`；GitHub Release 主推 `arm64-v8a` 精简包以控制 ML Kit Bundled 中文模型带来的体积增量，由 GitHub Actions 自动化构建（签名凭证仅存 Secrets，不入源码库）。
- **可测性与解耦边界**：单 `:app` Gradle 模块按职责分包（`capture`、`parser`、`storage`、`reminder`、`ui`）；L1 中文时间与关键词解析保持纯 Kotlin 无 Android 依赖以支持毫秒级 JVM 单元测试；OCR 经薄 `OcrEngine` 接口解耦；L2 解析入口预留 `ParseInput(text, imageUri?)`，V1 先落地 OCR 纯文本解析，后续可无痛开启自配 Vision 模型直传识图。
- **双模式 JSON 与幂等导入约束**：顶层统一携带 `schemaVersion`，所有导出模式严禁包含任何 API Key；「同校清单模板」仅导出**商家**、**渠道入口**与**自定义分组**标签，自动剥离**用餐记录**、**店铺立场**主观记录与私人备注，并基于稳定 `UUID` 及「平台 + 规范化名称」软去重做非破坏性增量合并；「个人全量备份」导入提供合并或清空恢复选项，且操作前强制在本地留存回滚快照。
- **零遥测与密钥/通知隐私底线**：BYOK API Key 仅经 Android Keystore 加密存本地（不入 Room、不入 JSON、不打日志）；除用户主动配置并手动触发 L2 外全流程零外网请求；`NotificationListenerService` 仅对目标应用（微信、企业微信、微店）已弹窗通知执行本地 L1 关键词过滤，命中开团特征的写入**捕获线索**，永不执行 `cancelNotification` 自动清通知；未命中的普通私聊直接丢弃且不写入本地 7 天滚动捕获日志，用户可对误报来源一键屏蔽并支持一键清空日志。
