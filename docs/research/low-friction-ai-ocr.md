# 国内低门槛/免费额度 OpenAI 兼容模型与 Android 端侧 OCR / 小模型现状调研

- **对应票据**：[#289](https://github.com/Choco-emmm/jinchi/issues/289)（父决策地图：[#287](https://github.com/Choco-emmm/jinchi/issues/287)）
- **调研日期**：2026-12-15
- **适用边界**：面向中国大陆高校学生公开发行的纯本地优先 Android 应用（`minSdk = 29`、release 包仅打 `arm64-v8a`、无自建后端、无官方代付中转、100% 离线兜底），复用既有 OpenAI 兼容 `/chat/completions`（`OpenAiCompatibleL2Client` / `HttpUrlConnectionL2Transport`）与 `OcrEngine` 接缝。
- **领域术语基线**：严格沿用 [`GLOSSARY.md`](../../GLOSSARY.md) 与 [`docs/agents/ai-vision.md`](../agents/ai-vision.md)（**商家**、**开团活动**、**用餐记录**、**AI 托管**、**AI 识图**、**本地规则识别**）。

---

## 执行摘要（TL;DR）

1. **国内个人学生「低门槛 / 免费额度」BYOK 现状与预设选型结论**：
   - **合规硬约束**：中国大陆所有正规大模型 API 平台均实行**个人实名认证**（手机号 + 身份证/支付宝刷脸），**免企业认证**但不存在真正“零实名”的国内官方稳定免费 API；海外平台（如 OpenRouter）虽免国内实名，但校园网/国内直连不稳定且免费档仅 50 次/天，**不宜作为大众默认预设**。
   - **零付费开箱首选（推荐置顶）**：**智谱 BigModel**（`https://open.bigmodel.cn/api/paas/v4`）是目前唯一同时提供**长期 0 元免费文本模型（`glm-4-flash` / `glm-4.5-flash` / `glm-4.7-flash`）+ 长期 0 元免费视觉模型（`glm-4.6v-flash` / `glm-4v-flash`）+ 国内直连**的官方大厂，免绑卡充值，唯一代价是免费档默认低并发（约 1 并发），但与 Jinchi 单人低频手工触发及防抖托管高度契合。
   - **低成本主力与赠金梯队**：**硅基流动 SiliconFlow**（`https://api.siliconflow.cn/v1`，个人实名赠 ¥14 代金券 + 常驻免费开源池 + 支持 `/v1/user/info` 官方余额直查）与 **DeepSeek**（`https://api.deepseek.com`，当前官方主力 **`deepseek-flash` 已原生支持视觉 `image_url`** 且闲时低至 \$0.15/M 输入、支持 `/user/balance` 余额查询，充 ¥5–10 可用数月，且单模型图文一体完美契合 Jinchi 单槽 `ByokConfig`）；**阿里云百炼**（北京区每模型 100 万 Token / 90 天，**须强提示开启“用完即停”**）与 **火山方舟**（每模型 50 万 Token / 30 天 + 安心模式）作为补充预设；**魔搭 ModelScope**（每日 2,000 次含 Qwen-VL）无商业 SLA，仅适合极客备选。
   - **既有代码库待修正点**：`ModelServicePreset.kt` 缺失**硅基流动**与**火山方舟**预设；`Kimi` 默认模型仍停留在旧版 `moonshot-v1-8k`（Kimi 已转向原生多模态 `kimi-k3` / `kimi-k3.1-pro`）；`通义` 默认 `qwen-plus` 为付费纯文本模型，对零预算学生不够友好；`AccountBalance.kt` 可顺手接入硅基流动 `GET /v1/user/info`。
2. **Android 端侧离线中文 OCR 选型结论（ML Kit vs RapidOCR / PaddleOCR）**：
   - **实测代码库基线**：Jinchi 当前采用的是 **Bundled 版** `com.google.mlkit:text-recognition-chinese:16.0.1`（不依赖 Google Play Services，国内无 GMS 手机 100% 离线可用）。实测本地 Gradle 缓存内 AAR 构成：`arm64-v8a` 仅增加 **~6.4 MB 压缩体积**（`libmlkit_google_ocr_pipeline.so` 压缩 4.20 MB + 中文模型资产压缩 ~1.6 MB，其中 `Hani_ctc` 轻量 LSTM 仅 0.85 MB）。
   - **RapidOCR / PaddleOCR 移动端对比**：PP-OCRv4 mobile 模型约 15–16 MB、PP-OCRv5 mobile 约 21 MB（`det` 4.7 MB + `rec` 16 MB）；叠加原生推理引擎（`arm64-v8a` 单架构），ONNX Runtime 方案令 APK 增重 **~22–32 MB 压缩体积**（较 ML Kit 多 **+16~26 MB**），NCNN 纯 CPU + `opencv-mobile` 方案仍需 **~15–22 MB 压缩体积**（开启 Vulkan 更膨胀至 60–75 MB）。
   - **v1.0 建议**：**保留 ML Kit Bundled 作为内置默认离线 OCR**，不为了边缘纸质小票场景把基础 APK 撑大 15–26 MB；优先以 **0 MB 成本**修补 `MlKitChineseOcrEngine.kt` 两处现存短板（复用 `TextRecognizer` 实例避免逐图冷启 + 按 `Text.Line` 外接框做 Y 行聚类/X 排序，显著改善双栏外卖订单与价格错行）。
3. **Android 端侧轻量小模型（LiteRT-LM / MediaPipe / MNN + Gemma / Qwen）边界结论**：
   - **v1.0 明确不内置、不作为默认兜底**：`0.5B–0.6B`（下载 350–600 MB，峰值 RAM ~1.0–1.4 GB）在中文非结构化团购消息提取中**抽取幻觉与 Schema 漂移严重**，无语法约束解码（GBNF/Outlines）时连 JSON 合法率都难保；`1.5B–1.7B`（如 Qwen2.5-1.5B / Qwen3-1.7B INT4，下载 1.0–1.4 GB，峰值 RAM ~2.0–2.8 GB）叠加 KV Cache 后在学生常见的 **6 GB–8 GB 手机**上极易触发 Android LMK 杀后台——**直接威胁 Jinchi 赖以生存的 `NotificationListenerService` 常驻存活**；Gemma 4 E2B（2.58 GB）更要求 8–12 GB RAM。
   - **推荐的 v1.0 三层零后端架构**：`L0/L1 纯本地规则 + ML Kit 中文 OCR（0 成本 100% 离线兜底）` → `L2 极简 BYOK（首推智谱免费 Flash 图文一体 / 硅基流动赠金 / DeepSeek 极低价）` → `L1.5 端侧小模型推迟至 v1.x+ 作为 ≥8 GB 机型独立进程按需插件探索`。

---

## 1. 现状约束与一手代码基线

调研外部能力前，先锚定 Jinchi 当前仓库的一手实现基线：

| 维度 | 一手代码位置 | 现状事实与对决策的硬约束 |
|---|---|---|
| **打包与最低版本** | [`app/version.properties`](../../app/version.properties)、[`app/build.gradle.kts`](../../app/build.gradle.kts) | `MIN_SDK = 29`（Android 10），`release` 构建配置 `abiFilters += "arm64-v8a"`（当前 `isMinifyEnabled = false`）。端侧原生库只需评估 `arm64-v8a` 单架构增量。 |
| **当前 OCR 集成** | [`gradle/libs.versions.toml`](../../gradle/libs.versions.toml)、[`MlKitChineseOcrEngine.kt`](../../app/src/main/java/com/campuseats/capture/MlKitChineseOcrEngine.kt) | 已集成 **Bundled** 版 `com.google.mlkit:text-recognition-chinese:16.0.1`（离线直包，不依赖 GMS）。目前每次调用均 `TextRecognition.getClient(...)` 后即 `close()`，且直接返回原始 `text.text`，未做基于 `boundingBox` 的行排序。 |
| **当前 BYOK 传输层** | [`OpenAiCompatibleL2Client.kt`](../../app/src/main/java/com/campuseats/parser/OpenAiCompatibleL2Client.kt)、[`HttpUrlConnectionL2Transport.kt`](../../app/src/main/java/com/campuseats/parser/HttpUrlConnectionL2Transport.kt) | 统一拼接 `${baseUrl.trimEnd('/')}/chat/completions`，`Authorization: Bearer <key>`；带图请求发送标准 OpenAI `content` 数组（`type: "text"` + `type: "image_url"`，内联 `data:image/...;base64,...`），`temperature = 0.1`，读超时 30s。**关键约束：全局只配一套 `(baseUrl, modelName, apiKey)`**，单模型同时兼顾文本与识图时接入体验最佳。 |
| **当前服务商预设** | [`ModelServicePreset.kt`](../../app/src/main/java/com/campuseats/core/ModelServicePreset.kt) | 现有 5 家预设：`DeepSeek`（`https://api.deepseek.com` / `deepseek-flash`）、`智谱`（`https://open.bigmodel.cn/api/paas/v4` / `glm-4-flash`）、`通义`（`https://dashscope.aliyuncs.com/compatible-mode/v1` / `qwen-plus`）、`Kimi`（`https://api.moonshot.cn/v1` / `moonshot-v1-8k`）、`OpenAI`（`https://api.openai.com/v1` / `gpt-4o-mini`）+ `自定义`。缺失硅基流动、火山方舟、魔搭等高性价比国内入口。 |
| **余额直查能力** | [`AccountBalance.kt`](../../app/src/main/java/com/campuseats/core/AccountBalance.kt) | 仅注册了 DeepSeek（`/user/balance`）与 Kimi（`/v1/users/me/balance`）。 |
| **识图能力判定** | [`ModelSettingsProbe.kt`](../../app/src/main/java/com/campuseats/core/ModelSettingsProbe.kt)、[`docs/agents/ai-vision.md`](../agents/ai-vision.md) | 预设不声明能力，由 128×128 内置 PNG 实测判定三态（`SUPPORTED`/`NOT_SUPPORTED`/`UNKNOWN`）并支持手改覆盖。 |

---

## 2. 问题一：国内面向个人学生的低门槛 / 免费额度 OpenAI 兼容模型平台

### 2.1 全景横向对比矩阵（2026 年末一手官方口径）

> **关于实名认证的统一说明**：受中国大陆生成式 AI 与支付合规监管要求，所有国内正规平台均**免企业认证（面向个人开发者开放）**，但均要求**个人实名认证**（大陆手机号 + 身份证号或支付宝刷脸，约 1–2 分钟完成）。

| 平台 | 注册与实名门槛 | 免费额度 / 最低付费门槛 | 官方 OpenAI 兼容 Base URL | 推荐文本 / 视觉模型 ID（实测规范） | 图文单模型一体 | 国内直连稳定性 | 官方余额 API | 面向高校学生推荐度 |
|---|---|---|---|---|---|---|---|---|
| **智谱 BigModel** (`open.bigmodel.cn`) | 手机号注册 + **个人实名**（免企业、免绑卡充值） | **永久 0 元免费档**：带 `Flash` 的免费基础模型输入输出均免费（默认低并发，约 1 并发）；注意 `-FlashX` 及旗舰型号为付费 | `https://open.bigmodel.cn/api/paas/v4` | 文本：`glm-4-flash` / `glm-4.5-flash` / `glm-4.7-flash`<br>**视觉（免费）**：`glm-4.6v-flash` / `glm-4v-flash`（128K 上下文） | **支持**（`glm-4.6v-flash` 可兼顾文本与识图） | **极佳**（国内直连；免费档高峰偶发 429 限流，需客户端退避） | 暂无公开 Bearer 余额接口 | **★★★★★（0 预算首选）** |
| **硅基流动 SiliconFlow** (`cloud.siliconflow.cn`) | 手机号注册 + **支付宝扫码个人实名**（免企业） | 新人实名赠 **¥14 代金券**（优先抵扣付费模型）；另常驻**免费开源模型池**（限速内 0 元，如 Qwen2/2.5/3 轻量版、GLM-4 开源版、`PaddleOCR-VL-1.5` 等） | `https://api.siliconflow.cn/v1` | 免费文本：如 `Qwen/Qwen2.5-7B-Instruct` 等（以模型广场实时列表为准）<br>视觉：`Qwen/Qwen2.5-VL-*` / `PaddleOCR-VL-1.5` 等（`image_url` Base64 兼容） | 取决于所选 VLM（多数视觉模型走赠金/按量） | **极佳**（国内直连，速度稳） | **支持**：`GET /v1/user/info` 返回 `totalBalance` / `chargeBalance` | **★★★★★（赠金+免费池+查余额）** |
| **DeepSeek** (`platform.deepseek.com`) | 手机号注册 + 充值前个人实名（支付宝/微信人民币充值） | 无长期免费档（偶有注册赠金，优先扣赠金）；**极致低价按量付费**：`deepseek-flash` 闲时输入命中 \$0.003/M、未命中 \$0.15/M、输出 \$0.60/M（高峰 2×，CNY 计价），充 ¥5–10 可用半年+ | `https://api.deepseek.com` | **主力图文一体：`deepseek-flash`**（当前路由 `DeepSeek-V4.1-Flash`，1M 上下文，**原生支持 `image_url` Base64**，已取代旧 `deepseek-chat`）<br>强推理纯文本：`deepseek-v4-pro`（不支持识图） | **原生支持**（`deepseek-flash` 单模型覆盖全部文本+识图场景） | **极佳**（国内直连，商用级稳定） | **已接入**：`GET /user/balance` | **★★★★★（极低付费最佳体验）** |
| **阿里云百炼 DashScope** (`bailian.console.aliyun.com`) | 阿里云账号 + **个人实名** | 新人开通**仅限华北2（北京）地域**：主流模型各享 **100 万 Token / 90 天**免费额度。⚠️ **默认用完转按量后付费，必须在控制台手动开「免费额度用完即停」** | `https://dashscope.aliyuncs.com/compatible-mode/v1`（业务空间亦可用 `https://{WorkspaceId}.cn-beijing.maas.aliyuncs.com/compatible-mode/v1`） | 轻量文本：`qwen-flash`（付费低至约 ¥0.25–0.36/M 输入）<br>主力文本：`qwen-plus`<br>视觉：`qwen-vl-plus` / `qwen3-vl-plus` | 分离（文本模型与 `-vl` 模型分设；也可全程用 `qwen3-vl-plus` 覆盖） | **极佳**（阿里云商用 SLA） | 控制台查看（无简单推理 Key 余额接口） | **★★★★☆（高稳，但需防 90 天后误扣费）** |
| **火山方舟 Volcengine Ark** (`console.volcengine.com/ark`) | 手机号 + **个人实名**（免企业） | 个人实名通常每模型 **50 万 Token（30 天）**，支持**「安心模式」**（用完免费额度自动暂停不扣费）；企业/协作计划额度更高 | `https://ark.cn-beijing.volces.com/api/v3` | 支持直填官方模型版本 ID（如 `doubao-seed-*` 系列）或控制台创建的推理接入点 `ep-...`；视觉模型需在“开通管理”手动开通 | 视所选 `doubao-seed` 多模态版本 | **极佳**（字节国内节点） | 控制台查看 | **★★★☆☆（配置步骤稍多：需开通模型/区分 Endpoint ID）** |
| **魔搭社区 ModelScope** (`modelscope.cn`) | 注册并**绑定实名阿里云账号** | **每日 2,000 次免费调用**（UTC+8 00:00 重置，不累积），Token 形如 `ms-...` | `https://api-inference.modelscope.cn/v1` | 文本与视觉开源模型广场（如 `Qwen/Qwen2-VL-7B-Instruct` 等带 API 图标模型） | 视所选 VLM | **良好**，但官方明示为**非商业公益原型推理**，动态限流、无 SLA | 无 | **★★★☆☆（极客备选，不适合作为大众默认）** |
| **Kimi / Moonshot** (`platform.moonshot.cn` / `platform.kimi.com`) | 手机号 + **个人实名** | 新人实名赠 **¥15 代金券（3 个月有效）**，无永久免费档，部分最新旗舰模型对赠金有限制 | `https://api.moonshot.cn/v1` | 当前主力 **`kimi-k3` / `kimi-k3.1-pro` 原生支持视觉**；旧版 `moonshot-v1-xx-vision-preview` 已陆续下线 | **原生支持**（`kimi-k3` 系列） | **极佳**（国内直连） | **已接入**：`GET /v1/users/me/balance` | **★★★☆☆（赠金 3 个月到期后需充值）** |
| **OpenRouter** (`openrouter.ai`) | 邮箱/GitHub 注册，**免国内实名** | `:free` 模型与 `openrouter/free` 自动路由 0 元；但严限 **20 RPM / 50 次/天**（累计充值 ≥\$10 才升至 1,000 次/天，失败也计次） | `https://openrouter.ai/api/v1` | `openrouter/free` 或带 `:free` 后缀的开源文本/视觉模型（如 Qwen-VL 系列） | 视路由与所选模型 | **差（致命短板）**：海外端点，国内校园网/移动网直连易超时或被阻断 | 支持 `/api/v1/auth/key` | **★★☆☆☆（仅保留自定义兼容，不列入国内预设）** |

### 2.2 面向 Jinchi「单槽 BYOK」架构的关键发现与落地建议

1. **单模型图文一体对新手的降维打击**：
   - Jinchi 当前 `ByokConfig` 只配置单一 `(baseUrl, modelName, apiKey)`，既用于**AI 托管** / **AI 每日推荐**（纯文本），又用于**AI 识图**（带 Base64 图片）。
   - 如果新手按旧预设选了 `glm-4-flash`（纯文本）或 `qwen-plus`（纯文本），在设置页点「测试识图」会直接得到 `NOT_SUPPORTED`，从而困惑“为什么我配了 AI 还是不能识图”。
   - **实操解法**：
     - 零预算学生首推 **智谱 BigModel** 并把预设默认/推荐模型明确引导至 **`glm-4.6v-flash`**（实测同时支持纯文本解析与图片理解，且长期免费），或在预设卡片下提供「纯文本高速 `glm-4.5-flash` / 图文免费 `glm-4.6v-flash`」一键切换提示；
     - 愿充几块钱追求极致稳定与准确率的进阶学生首推 **DeepSeek `deepseek-flash`**（当前代码库已是 `deepseek-flash`，恰逢 DeepSeek-V4.1-Flash 原生支持视觉，一个模型打通文本+识图+余额查询）。
2. **预设列表与代码库对齐建议（给后续 Spec）**：
   - **新增预设**：`硅基流动`（`https://api.siliconflow.cn/v1`）与 `火山方舟`（`https://ark.cn-beijing.volces.com/api/v3`）；并在 `AccountBalance.kt` 中为硅基流动接入 `GET https://api.siliconflow.cn/v1/user/info`（解析 `data.totalBalance`）。
   - **刷新既有预设**：`智谱` 标明免费图文型号 `glm-4.6v-flash`；`通义` 提示 `qwen-flash` / `qwen3-vl-plus` 并增加「百炼控制台务必开启用完即停」风险提示；`Kimi` 默认模型从已老化的 `moonshot-v1-8k` 更新为当前原生多模态主力型号。
   - **429 限流韧性**：智谱免费档与魔搭均对并发敏感（约 1 并发），对**AI 托管**（后台通知批量到达）需保持既有的来源级防抖合并，并对 HTTP 429 提供有限退避或优雅降级为待核实**开团活动**，避免免费档短时限流导致丢单。

---

## 3. 问题二：Android 端侧离线中文 OCR 现状对比（ML Kit vs RapidOCR / PaddleOCR）

### 3.1 包体积增量实测与架构剖析（基于 Jinchi `arm64-v8a` Release 口径）

对本仓库本地 Gradle 缓存中的 `com.google.mlkit:text-recognition-chinese:16.0.1` 及其传递依赖 `text-recognition-bundled-common:17.0.0` 执行 ZIP 实测解包，并与 RapidOCR / PaddleOCR 移动端官方数据对照如下：

| 方案 | 运行时引擎与依赖 | `arm64-v8a` 核心二进制体积 | 中文模型权重体积 | **`arm64-v8a` 预计 APK 净增量（压缩后）** | GMS / 联网依赖 | 集成维护复杂度 |
|---|---|---|---|---|---|---|
| **Google ML Kit 中文（Bundled，当前基线）**<br>`com.google.mlkit:text-recognition-chinese:16.0.1` | `libmlkit_google_ocr_pipeline.so`（实测未压缩 10.55 MB / **压缩 4.20 MB**）+ `classes.jar` 0.62 MB | **~4.8 MB**（压缩） | **~1.6 MB**（压缩，未压缩 ~2.1 MB）：<br>• `Hani_ctc/lstm_model.fb`（0.85 MB）<br>• `rpn_text_detector_mobile_mbv2`（0.32 MB）<br>• `Latn_ctc` + `langid` + 聚类/分行模型（~0.9 MB） | **~6.4 MB**（已存在于当前包内） | **零 GMS、100% 离线**（严禁换成 `play-services-mlkit-*` unbundled 版，国内手机无 Play Services 会下载失败） | **极低**（一行 Gradle 依赖，无 NDK/CMake 维护） |
| **RapidOCR Android (NCNN CPU 版)**<br>`RapidOcrAndroidNcnn` + `opencv-mobile` | `libncnn` + `opencv-mobile` + `libRapidOcr.so`（未压缩 ~4.4–8 MB） | **~4–6 MB**（压缩；若开 Vulkan GPU 会飙升至 60–75 MB） | **PP-OCRv4 mobile**：~15–16 MB（`det` ~4.7 MB + `rec` ~10.8 MB + 可选 `cls` ~0.6 MB）<br>**PP-OCRv5 mobile**：~21 MB（`det` 4.7 MB + `rec` 16 MB） | **~15–22 MB**（相对当前包再增 **+9~16 MB**；按模型 FP16/INT8 量化浮动） | **零 GMS、100% 离线** | **中高**（需维护 JNI/C++ 或第三方封装库、升级 NDK 兼容与崩溃排查） |
| **RapidOCR Android (ONNX Runtime 版)**<br>`RapidOcrAndroidOnnx` | `libonnxruntime.so`（未压缩 15–18 MB / 压缩 ~6–8 MB）+ `libRapidOcr.so`（~4.4 MB）+ OpenCV | **~10–14 MB**（压缩） | 同上（PP-OCRv4 mobile ~15 MB / PP-OCRv5 mobile ~21 MB） | **~22–32 MB**（相对当前包再增 **+16~26 MB**） | **零 GMS、100% 离线** | **中高**（算子通用性好，但 ORT 动态库与 OpenCV 体积偏大） |

### 3.2 识别准确率、低端机耗时与 Jinchi 场景匹配度

1. **准确率差异的根因**：
   - **ML Kit Bundled 中文**的识别核心是仅 **0.85 MB** 的量化轻量 LSTM（`line_recognition_legacy_mobile/Hani_ctc`），对**清晰系统渲染截屏**（美团/淘宝闪购订单页、微信群聊天记录、微信群列表）识别准确率已经很高；但受限于极小词表与启发式块聚类，在以下两类图上明显弱于 PaddleOCR：
     - **物理拍照/低质图**：褶皱/反光/褪色的热敏纸小票、斜拍门店招牌、艺术字海报菜单；
     - **密集多栏排布**：左右分栏的「菜品名 —— ¥金额」或群接龙价目表，ML Kit 默认 `text.text` 容易把左栏全读完再读右栏，导致 `BillParser` 无法把金额与品名对齐。
   - **PP-OCRv4 / PP-OCRv5 mobile**：检测端（DBNet）对紧密排布的中文行分割极稳，识别端（SVTR/CTC，10.8–16 MB）在官方基准上 PP-OCRv4 mobile 通用准确率约 **83.28%**，PP-OCRv5 mobile 在涵盖简繁中文、英日混排、手写体、竖排与复杂版面的高难测试集上达 **81.29%**，在真实纸质小票、海报菜单与生僻菜名上显著领先 ML Kit。
2. **低端机与中端机耗时**：
   - ML Kit 官方文档明确指出中文等非拉丁脚本速度慢于拉丁文；实机在 `arm64-v8a` 主流中端机上处理单张 1080p 订单截屏约 **150–400 ms**，低端机约 **400–900 ms**。
   - RapidOCR（NCNN NEON 优化 / ONNX Runtime XNNPACK / MNN）在 `arm64-v8a` 中高端机上运行 PP-OCRv4/v5 mobile 端到端（det + cls + rec）同样处于 **100–350 ms** 区间，低端机密集整屏订单截屏约 **500–1,200 ms**（注意：严禁在手机端部署 Server 版模型，延迟会成倍恶化）。
   - **重要工程发现**：Jinchi 现有 [`MlKitChineseOcrEngine.kt:28-37`](../../app/src/main/java/com/campuseats/capture/MlKitChineseOcrEngine.kt#L28-L37) 每次 `recognizeText()` 都新建 `TextRecognition.getClient(...)` 并在回调里立刻 `recognizer.close()`，多图批量导入（如 `ACTION_SEND_MULTIPLE` 连发多张订单截图）时会反复冷加载原生管道与模型文件，拖慢低端机耗时。

### 3.3 端侧 OCR 选型与短期优化建议

- **v1.0 明确不替换 ML Kit 为内置 RapidOCR**：Jinchi 当前核心高频截屏场景（美团/淘宝闪购订单截图、微信群聊/群列表截图）属于**高清晰度屏幕渲染文本**，ML Kit Bundled 以 **~6.4 MB** 换取零 GMS 离线能力与零 C++ 维护成本，性价比极高；此时直接内置 RapidOCR 会让面向学生的 APK 体积凭空暴涨 **15–26 MB**，得不偿失。
- **0 MB 增量的高收益优化（推荐在 v1.0 落地）**：
  1. 在 `MlKitChineseOcrEngine` 中复用 `TextRecognizer`（懒加载持有实例，避免每张图重复初始化/销毁原生引擎）；
  2. 不直接吐出 `text.text`，而是读取 `text.textBlocks.flatMap { it.lines }` 的 `boundingBox`，按行中心 `centerY`（容差为行高 0.5×）聚类为视觉逻辑行、行内按 `left` 从左到右拼空格，再喂给 `BillParser`——直接解决双栏订单「菜名与价格错行」痛点。
- **远期演进预留**：受益于既有 `OcrEngine` 端口抽象，若公测后发现纸质小票/海报菜单成为高频刚需，后续可做**按需下载的 RapidOCR NCNN（PP-OCRv4/v5 mobile）扩展包**（模型落 `filesDir`，不打进基础 APK）。

---

## 4. 问题三：Android 端侧轻量小模型（LiteRT-LM / Gemma / Qwen）实用性边界

### 4.1 2026 年 Android 端侧 LLM 生态与硬件资源实测基线

Google 原 **MediaPipe LLM Inference API (`tasks-genai`)** 已演进为跨平台统一运行时 **Google AI Edge LiteRT-LM**（`com.google.ai.edge.litertlm:litertlm-android`，`minSdk = 24`，兼容 Jinchi 的 `minSdk = 29`）；国内针对 Qwen 系列优化最充分的则是阿里 **MNN** 与通用 **llama.cpp (GGUF)**。各量级模型在普通 Android 手机上的真实资源开销如下：

| 模型档位（4-bit / INT8 量化） | 模型下载体积（严禁打入 APK，须按需下到 `filesDir`） | 推理运行时 `.so` APK 增量 | 推理期峰值内存 RSS（权重 + KV Cache + 激活缓冲） | 最低实用整机 RAM | 中端 `arm64-v8a` 解码速度参考 |
|---|---|---|---|---|---|
| **Qwen2.5-0.5B / Qwen3-0.6B** (INT4/INT8) | **350 – 600 MB**（LiteRT `Qwen2.5-0.5B` INT8 约 521 MB） | +15 – 40 MB（视框架与 GPU/NPU Delegate） | **~1.0 – 1.4 GB** | 6 GB（4 GB 勉强可跑但极易杀后台） | 30 – 120 tok/s |
| **Qwen2.5-1.5B / Qwen3-1.7B** (Q4) | **1.0 – 1.4 GB** | +15 – 40 MB | **~2.0 – 2.8 GB**（上下文 2048–4096 tokens 时） | **8 GB**（6 GB 机型极易 OOM） | 15 – 40 tok/s（老中低端机仅 5–15 tok/s） |
| **Gemma 4 E2B / E4B** (`.litertlm`) | **2.58 GB**（E2B）/ **3.65 GB**（E4B） | +20 – 40 MB | **~3.0 – 4.5+ GB** | **8 – 12 GB** | 10 – 25 tok/s（依赖 NPU/GPU） |

### 4.2 面向 Jinchi 场景的四大工程与能力硬边界

1. **内存占用与「后台通知监听保活」存在结构性冲突**：
   - 学生主力安卓机仍有大量 **6 GB – 8 GB RAM** 机型，系统与常驻后台占用后，留给单个 App 的安全内存裕量往往只有 **2.5 – 3.5 GB**。
   - 一旦端侧加载 1.5B–2B 模型并推高进程 RSS 至 2 GB+，Android **LMK（Low Memory Killer）** 及国产 ROM 后台查杀策略会优先处决高内存进程——**这会直接连坐杀掉 Jinchi 的 `NotificationListenerService`，导致漏抓微信团餐开团通知**。
   - 此外，LiteRT-LM 的 OpenCL GPU 后端存在实测内存累积/泄漏风险（多轮会话未彻底销毁引擎时单轮可增长 ~110 MB），在 6 GB 机型上连续解析几条消息即可 OOM 闪退。
2. **中文结构化 JSON / 标签提取的可靠性边界**：
   - **语法合法率**：在无语法约束解码（Constrained Decoding，如 llama.cpp GBNF / Outlines JSON Schema Mask）的情况下，`0.5B–1.0B` 小模型极易出现未闭合括号、尾部逗号、夹带解释性废话或 UTF-8 多字节字符转义截断；`1.5B–1.7B` 只有叠加**强制语法约束 + 1–2 条中文 Few-Shot 示例**才能将 JSON 语法解析率推到 95%+。
   - **语义幻觉与字段编造（真正致命点）**：学术基准（如 *LLMStructBench*）与工程实测均表明，2B 以下小模型普遍缺乏“承认信息缺失并留空”的校准能力：
     - **抽取幻觉（Wrong Value）**：原消息未写截单时间或价格时，0.5B–1.5B 模型倾向按训练分布**凭空编造**一个看似合理的金额/时间，而非按 Jinchi 规则留空归入「待核实」；
     - **隐含语义与多轮口语推理不足**：面对校园团餐群高频口语（如“明天中午东门树下取，老规矩今晚八点截，周三加开一场、满20份成团，上一轮的别重复接”），1.5B 小模型对相对日期推算、停接判定与去重归场的错误率远高于云端免费大模型（如 `glm-4.5-flash` / `glm-4.6v-flash`）；
     - **Qwen3 Thinking 模式陷阱**：`Qwen3-0.6B/1.7B` 默认若开启思考模式会吐出冗长 `<think>` 推理链，在移动端拖慢数倍响应并导致发热掉帧，必须显式关闭（Non-Thinking 模式）。
3. **存储与首次下载摩擦远超 BYOK**：
   - 让学生为一款餐饮记录工具额外下载 **1 GB+ 模型权重**（无 Play AI Delivery、只能走自托管对象存储或 HuggingFace/ModelScope 镜像，在校园网下耗流量、占手机空间、且违背零运维静态分发底线），其开通摩擦与维护成本实际上**高于**直接引导用户在智谱 BigModel 免费领一个 API Key。
4. **多模态能力缺失**：
   - 0.5B–1.7B 端侧纯文本模型无法直接替代**AI 识图**（看懂复杂拼图菜单、手写价目表、带图团购海报）；而端侧 VLM（如 2B–4B 视觉模型）下载体积与内存门槛更是翻倍（2.5 GB+ / 8–12 GB RAM）。

### 4.3 端侧小模型决策边界

- **v1.0 明确不引入端侧小模型**：在免费国内云端 API（智谱 Flash 0 元永久免费、硅基流动 ¥14 赠金）已足够低门槛的前提下，端侧小模型在 **体积（1 GB+）、内存（OOM 威胁通知保活）、中文复杂语境抽取准确率** 三个维度均被「本地确定性规则 + 免费云端 BYOK」双端夹击。
- **未来触发重评条件（v1.x / v2.0）**：仅当满足以下全部前提时再以**独立进程可选插件**形式试验：
  1. 目标设备 RAM ≥ 8 GB 且用户显式选择“完全离网 AI 解析”；
  2. 采用 **MNN / LiteRT-LM + Qwen 1.5B–3B INT4 + 强制语法约束解码**，并限定在纯单条文本字段抽取（不跑多轮复杂推理），且通过 Android 独立 `:local_llm` 进程运行，防止 OOM 拖垮主进程通知监听；
  3. 下载源直接复用 ModelScope 等国内高速镜像，不自建付费 CDN。

---

## 5. 综合建议：Jinchi v1.0 无后端「零门槛 AI + 离线兜底」推荐方案

结合以上三部分一手事实，建议父地图 [#287](https://github.com/Choco-emmm/jinchi/issues/287) 在后续产品与架构 Spec 中锁定如下分层策略：

1. **L0 / L1 零配置离线底座（默认开箱即用，100% 离线）**：
   - 继续使用 **Bundled ML Kit 中文 OCR**（~6.4 MB，零 GMS）+ 本地规则引擎（`BillParser` + 通知规则解析）；
   - 在 v1.0 中优先实施 **0 MB 增量的 OCR 提质改动**：`MlKitChineseOcrEngine` 实例复用 + `Text.Line` 外接框 Y/X 行聚类排序，直接提升双栏外卖截屏的离线识别成功率。
2. **L2 极简零成本 BYOK 引导（主打 2 分钟搞定、不花一分钱）**：
   - **预设升级**：
     - 🥇 **智谱 BigModel（新手免费首选）**：`https://open.bigmodel.cn/api/paas/v4`，推荐默认 **`glm-4.6v-flash`**（0 元长期免费、图文一体、免绑卡），附注纯文本备选 `glm-4.5-flash` / `glm-4-flash` 与“高峰偶发限流自动降级本地”说明；
     - 🥈 **硅基流动 SiliconFlow（免费赠金 + 开源池）**：`https://api.siliconflow.cn/v1`，新人实名赠 ¥14 + 免费开源池，并同步在 `AccountBalance.kt` 接入 `/v1/user/info` 余额显示；
     - 🥉 **DeepSeek（进阶高稳低价首选）**：`https://api.deepseek.com` + **`deepseek-flash`**（原生图文一体 + 极低价按量 + 已接入余额查询）；
     - 补充预设：**阿里云百炼**（`https://dashscope.aliyuncs.com/compatible-mode/v1`，提示 `qwen-flash` / `qwen3-vl-plus` 与**“务必开启用完即停”**）、**火山方舟**（`https://ark.cn-beijing.volces.com/api/v3`，提示安心模式）、**Kimi**（更新默认型号至 `kimi-k3` 系列）、**自定义**（兼容魔搭 ModelScope、OpenRouter、自建网关等）。
3. **明确 Out-of-Scope（v1.0 不做）**：
   - 不在基础 APK 内置 RapidOCR / PaddleOCR 原生引擎（避免 +15~26 MB 体积膨胀）；
   - 不在 v1.0 引入 MediaPipe / LiteRT-LM / MNN 端侧小模型（避免 1 GB+ 下载、低准确率幻觉与 6–8 GB 机型 OOM 拖垮通知保活）。

---

## 6. 一手参考资料来源

### 6.1 模型平台官方文档
1. **智谱 BigModel 开放平台文档（模型概览、Flash 免费政策与 OpenAI 兼容接口）**：`https://docs.bigmodel.cn`（`glm-4-flash` / `glm-4.5-flash` / `glm-4.7-flash` / `glm-4v-flash` / `glm-4.6v-flash`，Base URL `https://open.bigmodel.cn/api/paas/v4`）。
2. **硅基流动 SiliconFlow 官方文档（模型列表、定价、VLM 图像调用与 `/v1/user/info` 接口）**：`https://docs.siliconflow.cn`、`https://cloud.siliconflow.cn`（Base URL `https://api.siliconflow.cn/v1`）。
3. **DeepSeek API 官方文档（Models & Pricing、Vision 图像输入与 `/user/balance`）**：`https://api-docs.deepseek.com`（`deepseek-flash` 原生视觉支持、`deepseek-v4-pro`、峰谷与缓存计价规则及 CNY 扣费顺序）。
4. **阿里云百炼 DashScope 官方文档（OpenAI 兼容模式、新人免费额度与用完即停）**：`https://help.aliyun.com` / `https://bailian.console.aliyun.com`（`dashscope.aliyuncs.com/compatible-mode/v1` 及华北2北京地域 90 天 100 万 Token 政策）。
5. **火山引擎火山方舟官方文档（OpenAI 兼容 API、模型 ID 与推理接入点）**：`https://www.volcengine.com/docs/82379`（Base URL `https://ark.cn-beijing.volces.com/api/v3`）。
6. **魔搭社区 ModelScope API-Inference 文档**：`https://modelscope.cn`（Base URL `https://api-inference.modelscope.cn/v1`，绑定阿里云实名每日 2,000 次免费调用）。
7. **Moonshot / Kimi 开放平台文档（计费、多模态与 `/v1/users/me/balance`）**：`https://platform.moonshot.cn` / `https://platform.kimi.com`。
8. **OpenRouter 官方文档（Free Models & Rate Limits）**：`https://openrouter.ai/docs`（`:free` 20 RPM / 50 RPD 与 ≥\$10 升至 1,000 RPD 规则）。

### 6.2 端侧 OCR 与端侧小模型一手来源
9. **Google ML Kit Text Recognition v2 Android 官方文档**：`https://developers.google.com/ml-kit/vision/text-recognition/v2/android`（Bundled vs Unbundled 体积差异、非拉丁脚本性能说明）及本仓库本地 Gradle 缓存实测（`text-recognition-bundled-common-17.0.0.aar`、`text-recognition-chinese-16.0.1.aar`）。
10. **PaddleOCR 官方仓库与 PP-OCRv4 / PP-OCRv5 文档**：`https://github.com/PaddlePaddle/PaddleOCR`、`https://www.paddleocr.ai`（`PP-OCRv4_mobile_rec` ~10.8 MB / 83.28%，`PP-OCRv5_mobile_det` 4.7 MB + `PP-OCRv5_mobile_rec` 16 MB / 81.29% 多语言复杂场景）。
11. **RapidOCR Android 官方仓库**：`https://github.com/RapidAI/RapidOcrAndroidNcnn`、`https://github.com/RapidAI/RapidOcrAndroidOnnx`（`arm64-v8a` CPU/Vulkan APK 体积、`libonnxruntime.so` / `libRapidOcr.so` 开销与推理延迟）。
12. **Google AI Edge LiteRT-LM（原 MediaPipe LLM Inference）官方文档**：`https://ai.google.dev/edge/litert`、`https://github.com/google-ai-edge/LiteRT-LM`（`minSdk 24`、Gemma 4 E2B/E4B 体积与内存要求、OpenCL GPU 内存回收注意点、动态下载到 `filesDir` 规范）。
13. **Qwen2.5 / Qwen3 移动端部署与结构化提取基准**：HuggingFace `litert-community`（`Qwen2.5-0.5B` INT8 521 MB / ~1.3 GB RSS）、Alibaba MNN / llama.cpp Android 实测数据、*LLMStructBench* 等小模型结构化 JSON 抽取幻觉与约束解码研究（arXiv）。
