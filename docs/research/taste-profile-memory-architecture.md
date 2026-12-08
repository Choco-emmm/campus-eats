# 端侧 BYOK「口味画像」记忆架构、冷启动策略与低 Token 推荐 Prompt 范式调研

- **对应票据**：[#86](https://github.com/Choco-emmm/campus-eats/issues/86)（父决策地图：[#85](https://github.com/Choco-emmm/campus-eats/issues/85)）
- **调研日期**：2026-12-08
- **适用边界**：纯端侧本地优先 Android 应用（无后端、无向量数据库、100% 离线可用兜底），复用既有 BYOK OpenAI 兼容 `/chat/completions` 通道（`OpenAiCompatibleL2Client` / `HttpUrlConnectionL2Transport`），个人单用户规模：**50~300 家商家**、**数百至数千条用餐记录**。
- **领域术语基线**：严格沿用 [`GLOSSARY.md`](../../GLOSSARY.md) 与 [ADR-0008](../adr/0008-five-tab-ia-optional-channels-and-ai-daily-recommendation.md)（**商家**、**供给形态**、**商家印象**、**用餐记录**、**餐段**、**校园团餐**、**AI 每日推荐**、**自定义分组**）。

---

## 执行摘要（TL;DR）

1. **推荐记忆架构：双层混合架构（C-Hybrid = 本地确定性统计底座 + 浅层结构化长期画像 + 近期用餐记录滑窗）**。
   - 纯文本滚动摘要（方案 A）虽易读但极易在多轮增量重写中产生**语义漂移、静默覆盖用户手改**与格式失控；纯扁平结构化 JSON（方案 B）难以表达近期突发腻味与短期波动。
   - **C-Hybrid** 借鉴 LangMem 的 *Semantic Profile + Episodic Window* 分层与 MemGPT 的固定预算 *Core Memory Block* 思想：长期层只存受控的浅层结构化偏好与硬性忌口（总大小恒定 ≤ 350 tokens），近期层直接由本地 Room 查询最近 14 天 / 最近 10~15 条有效**用餐记录**与确定性统计（餐段参考价、近期已吃商家/品名），**零向量库、零额外检索模型、提炼与推荐 Token 均为 O(1)**。
2. **用户手改保护协议：双分区 + 墓碑表（`userLocked` + `aiInferred` + `suppressedTags`）与客户端确定性合并**。
   - AI 提炼端**无权修改 `userLocked` 分区**，只读参考 `userLocked` 后产出 `aiInferred` 的增量更新；客户端在 Kotlin 层执行确定性合并、忌口冲突过滤与墓碑（用户删过的 AI 标签）拦截，彻底杜绝“静默覆盖”与“删了又长回来”。
   - 遵循 #85 Out-of-Scope（不做后台 `WorkManager` 静默偷跑），采用**前台增量水位线提示 + 用户一键触发刷新**（常规阈值：新增 ≥ 8 条有效记录，或新增 ≥ 3 条且距上次提炼 ≥ 14 天）。
3. **冷启动（< 10 条）与长期（百~数千条）分阶段演进 + 四道抗噪防线**。
   - `< 10` 条记录时**跳过 LLM 长期提炼**，直接将压缩的少量原始记录 + 用户手填初始偏好喂给**AI 每日推荐**；`≥ 10` 条后启用基于水位线的增量提炼（每次仅喂上次画像 + 最新 ≤ 30 条增量记录），避免几千条历史撑爆上下文。
   - 通过**记录级「不计入口味画像」开关**（防帮人带饭/聚餐污染）+ **跨记录证据阈值（`evidenceCount ≥ 2`）** + **90 天时间衰减淘汰** + **商家级避坑与全局忌口解耦**，防止单次偶发踩雷污染长期画像。
4. **低 Token 推荐 Prompt 与稳妥/尝鲜平衡：本地分层召回 Top 12~16 + 短码管道表压缩 + 显式槽位合同**。
   - 本地 `RecommendationEngine` 先做硬过滤并按**当日校园团餐 / 稳妥复购 / 待探尝鲜**三桶分层召回 12~16 家**商家**，用短码 `M1..M16` 替代 36 位 UUID，配合单行管道分隔表（较 JSON 省 40%~55% Token），使单次**AI 每日推荐**总输入稳定在 **1,000~1,450 tokens**。
   - 用**显式槽位配比合同**（默认 3 槽：`稳妥首选` + `场景适配` + `待探尝鲜`，随探索欲与临时需求动态切换 3:0 / 2:1 / 1:2）替代模糊自然语言提示，显著提升 DeepSeek / Qwen / GPT-4o-mini 等模型的指令遵循度并缓解 Listwise Reranking 的位置偏差。

---

## 1. 现状约束与一手代码基线分析

在对比业界方案前，必须先锚定 Campus Eats 当前代码库与 BYOK 生态的真实约束：

| 约束维度 | 一手源码 / 规范依据 | 对画像与推荐架构的硬影响 |
|---|---|---|
| **网络与模型通道** | `OpenAiCompatibleL2Client.kt:13-36`、`HttpUrlConnectionL2Transport.kt:31-67` | 仅依赖标准 `/chat/completions`（`messages: [system, user]`、`temperature: 0.1`），**未强制传 `response_format`**；用户可能填入 OpenAI、DeepSeek、阿里云 DashScope（Qwen）、硅基流动、OpenRouter 乃至本地 Ollama 等任意 OpenAI 兼容网关。 |
| **本地推荐引擎现状** | `RecommendationEngine.kt:50-165` | 已具备硬过滤（未删、未归档、日常池 `DELIVERY`/`CAMPUS_GROUP_MEAL`、排除 `AVOID`、72h 防重复且豁免当日临近截单**校园团餐**）与按日确定性抖动（`deterministicJitter`），可直接作为两阶段推荐的第一阶段召回器扩展。 |
| **用餐记录与商家数据** | `DomainModels.kt:34-82`、`MealModels.kt:17-90`、ADR-0008 | 单条**用餐记录**包含 `merchantId`、可空 `eatenAtEpochMillis`、六档**餐段**（#83）、`itemNames`、`paidPriceCents`、`couponNote`、三档体感（`GOOD`/`NEUTRAL`/`BAD`）、一句话 `reviewNote`；`MealInsights` 已在本地按商家聚合好评/踩雷品名与参考价。 |
| **模型输出格式差异** | OpenAI / DeepSeek / DashScope 官方文档（见第 6 节引用） | `json_schema` 并非所有兼容网关都支持；DeepSeek 与 Qwen 的 `json_object` 均硬要求 Prompt 中包含 `"json"` 字样；推理模型（如 `deepseek-reasoner`）会把思考过程放在 `reasoning_content` 且在格式冲突时可能返回空 `content`。 |
| **隐私与额度边界** | ADR-0002、#85 Out-of-Scope | 严禁后台 `WorkManager` 静默调 API；外发文本须脱敏且精简；无云端与向量库；口味画像须纳入 `BackupService` 本地 JSON 备份。 |

---

## 2. 问题一：三种「口味画像」记忆架构横向对比

结合业界 LLM 长期记忆代表范式——**MemGPT/Letta Core Memory Blocks**（有界文本/块内存）、**LangMem Semantic Profile & Episodic Memory**（结构化实体画像 + 情景事件记录）与 **Mem0**（增量事实抽取与 ADD/UPDATE/DELETE/NOOP 合并）——将其映射到无向量库的纯端侧个人饮食场景，对比以下三种（含混合形态）架构：

- **方案 A：纯文本 / Markdown 滚动摘要**（类似 MemGPT 的单一 `human` 文本块，每次把旧 Markdown + 新记录交给 LLM 重写为一篇 200~400 字的饮食画像）。
- **方案 B：纯结构化维度 JSON**（类似 LangMem Semantic Profile，固定 Schema：`preferences`、`hardDislikes`、`budgetBySlot`、`slotHabits`、`explorationLevel` 等，每次提炼产出结构化字段）。
- **方案 C-Hybrid：双层记忆 + 本地确定性统计底座（推荐）**
  - **底座（0 Token，本地 SQLite/Room 实时计算）**：按**餐段**统计的实付中位数/区间、近 14 天常吃商家与品名频次、`MealInsights` 单店好评/避坑品名、当前未吃过/久未吃过的**商家**列表。
  - **长期稳定层（受控浅层 JSON，分 `userLocked` + `aiInferred`）**：只存本地 SQL 算不出来的**跨店语义级偏好**（如“偏爱热汤面/酸辣口/少油清淡”）、**硬性忌口**（如“不吃香菜/海鲜过敏”）、**餐段语义习惯**（如“早餐偏快手碳水，晚餐愿等现做”）与**探索欲档位**。
  - **近期事件层（滑动窗口，0 提炼 Token）**：推荐时由本地直接取最近 14 天内最多 8~10 条有效**用餐记录**（压缩为单行事件）拼入上下文，捕捉“最近连吃了三天辣想清淡点”的短期状态。

### 2.1 五维横向对比矩阵

| 评估维度 | 方案 A：纯文本 / Markdown 滚动摘要 | 方案 B：纯结构化维度 JSON（单层） | 方案 C-Hybrid：双层记忆 + 本地统计底座（推荐） |
|---|---|---|---|
| **Token 成本（提炼端）** | 中（需反复重写整段散文；每次 ~800~1,200 in / ~300~500 out） | 中低（字段紧凑；但若让 LLM 算预算均值/频次会浪费 Token 且易算错） | **最低**（数值/餐段分布由本地算，LLM 只提炼语义标签；单次 ~900~1,300 in / ~180~280 out，且 `<10` 条记录跳过提炼） |
| **Token 成本（推荐注入端）** | 易膨胀（散文冗余修饰多，常达 350~600 tokens） | 低（~180~280 tokens，但缺失近期动态易推重复口味） | **低且可控**（长期层 ~150~220 tokens + 近期 5~8 条压缩事件 ~120~180 tokens，恒定 ≤ 400 tokens） |
| **多模型稳定性（DeepSeek / Qwen / GPT-4o-mini / 小模型）** | 输出格式最稳（纯文本几乎不解析失败），但**语义稳定性最差**（小模型滚动重写 5~10 次后极易丢掉早期忌口或产生“电话传话”式失真） | 强依赖 JSON 解析；深层嵌套 Schema 在小模型/中转网关上易出现漏键、类型错位或被 Markdown 代码块包裹 | **综合最优**：长期层采用**极浅扁平 JSON**（最多 2 层、短字符串数组）+ 宽松客户端解析器，失败直接保留旧版不损坏数据；数值不靠 LLM 计算 |
| **用户可读可编辑性** | 可读性强，但**难做精确编辑与权限隔离**（用户改了其中一句话，下次 AI 重写整段极易把用户改动润色掉或删掉） | **极高**：天然映射为设置/画像页的分组芯片（偏好标签、硬性忌口、预算滑块、探索欲三档），点选增删直观 | **极高**：既提供结构化芯片/开关（一目了然、防误改），又保留一条 `userLocked.freeNote` 自由文本备注满足长尾表达 |
| **抗噪声污染能力** | **弱**：单次情绪化长差评或帮人带饭极易在重写时被升格为“不喜欢 XX” | **中**：若无证据计数与墓碑，单次噪声仍可能写入数组 | **强**：近期偶发事件只留在滑动窗口随 14 天自然滑出；只有跨记录达证据阈值的语义模式才能进入长期 `aiInferred` |
| **防画像僵化能力** | **弱**：滚动摘要倾向于不断复述旧结论，新口味很难覆盖旧表述 | **中**：全量长期静态字段缺少“近期动向”，难以反映“这周吃腻了重口” | **强**：近期滑窗实时提供短期动向，长期层带 `lastSeenMonth` 衰减淘汰，两者天然分离“长期底色”与“短期腻味” |

### 2.2 结论与取舍说明

- **淘汰纯方案 A**：Campus Eats 的核心共识之一是「用户手改拥有最高权威，AI 提炼不得静默覆盖」（#85）。纯 Markdown 文本在 LLM 重写时无法在工程上保证确定性的字段级保留，任何“请在 Prompt 里不要改动用户写的第 3 句”的软约束在 DeepSeek / Qwen / 小模型上都会以不可忽视的概率失效。
- **在方案 B 上升级为 C-Hybrid**：纯端侧本地已有完整的 SQLite/Room 明细，**凡是本地代码能精确算出来的（预算中位数、餐段分布、近 3 天吃过什么、某家店的好评/踩雷品名），绝不花 Token 让 LLM 去“总结”或“记忆”**。LLM 只做它真正擅长的事——从短评与品名中归纳跨店语义偏好（口味、烹调方式、食材偏好/雷区）。

---

## 3. 问题二：推荐数据结构、更新时机与用户手改保护协议

### 3.1 推荐数据结构（Kotlin / JSON 逻辑模型）

数据模型严格划分为 **4 个职责正交的区块**，全部可序列化为单个轻量 JSON 对象（既可存于 Room 单行表或 DataStore，也可直接嵌入 `BackupService` 备份 Schema）：

```json
{
  "schemaVersion": 1,
  "userLocked": {
    "hardDislikes": ["香菜", "折耳根", "生冷海鲜"],
    "preferredFlavors": ["酸辣", "热汤面", "清淡少油"],
    "budgetHintBySlot": {
      "BREAKFAST": { "minYuan": 8, "maxYuan": 15 },
      "LUNCH": { "minYuan": 18, "maxYuan": 30 },
      "DINNER": { "minYuan": 20, "maxYuan": 35 }
    },
    "explorationStyle": "BALANCED",
    "freeNote": "工作日中午尽量出餐快，周末可以等现做"
  },
  "aiInferred": {
    "flavorTags": [
      { "tag": "偏爱番茄/菌菇汤底", "evidenceCount": 4, "lastSeenMonth": "2026-11" },
      { "tag": "喜欢高蛋白卤味/轻食", "evidenceCount": 3, "lastSeenMonth": "2026-12" }
    ],
    "softAvoidTags": [
      { "tag": "过油重盐盖浇饭", "evidenceCount": 2, "lastSeenMonth": "2026-10" }
    ],
    "slotHabits": {
      "BREAKFAST": "偏好豆浆包子/咖啡三明治等快手碳水",
      "LUNCH": "偏好米饭套餐或面食，注重饱腹与性价比",
      "LATE_NIGHT": "偶尔点烤串或热粥"
    },
    "summaryLine": "整体偏好微辣到酸辣与热汤类，对过油腻菜品评价偏低，午餐重效率、晚餐接受度更广。",
    "updatedAtEpochMillis": 1765200000000,
    "watermarkRecordUpdatedAt": 1765199000000,
    "processedRecordCount": 42
  },
  "suppressedTags": [
    { "tag": "爱吃重辣", "suppressedAtEpochMillis": 1764000000000 }
  ],
  "previousAiSnapshot": null
}
```

**关键设计点**：
1. **`userLocked`（用户权威区）**：承载硬性忌口（`hardDislikes`）、用户手加/锁定的偏好标签（`preferredFlavors`）、可选分**餐段**预算区间（留空时自动回退本地实付统计）、探索欲三档（`CONSERVATIVE` 保守 / `BALANCED` 均衡 / `ADVENTUROUS` 爱尝鲜）以及一条限长（如 ≤ 120 字）的自由备注 `freeNote`。
2. **`aiInferred`（AI 提炼区）**：仅包含扁平标签列表（每条最多 6~8 个，硬上限防膨胀）、分餐段短句习惯、以及一句 ≤ 80 字的 `summaryLine`；附带 `watermarkRecordUpdatedAt` 与 `processedRecordCount` 作为增量水位线。
3. **`suppressedTags`（用户删除墓碑表）**：当用户点击删除某条 AI 提炼出的标签（如删掉“爱吃重辣”）时，将其记入 `suppressedTags`（可设上限如 30 条，支持用户手动恢复）。
4. **`previousAiSnapshot`（单步回滚快照）**：每次 AI 提炼写入新 `aiInferred` 前，将旧版存入 `previousAiSnapshot`，UI 提供一键「撤销上次提炼」。
5. **与 `MealRecord` 的轻量联动（抗噪开关）**：在 `MealRecord` 上增加可选布尔字段 `excludeFromTasteProfile: Boolean = false`（UI 呈现为「不计入个人口味画像」，默认关闭），专用于「帮室友带饭」「聚餐代下单」「纯凑单」等非个人口味消费。

### 3.2 「用户手改/锁定层 vs AI 提炼层」防静默覆盖合并协议

借鉴 Mem0（arXiv:2504.19413）的受控记忆更新思想，但在无向量库端侧将**合并裁决权留在本地确定性 Kotlin 代码**而非完全交给 LLM：

1. **提炼请求单向只读边界**：
   - 发给 LLM 的提炼 Prompt 中，`userLocked` 明确标为 `[只读约束：用户已亲自确认，无需重复生成，也禁止产出与其矛盾的标签]`；
   - LLM 的输出 Schema **只包含 `aiInferred` 对应的候选字段**（`flavorTags`、`softAvoidTags`、`slotHabits`、`summaryLine`），协议层面根本不包含 `userLocked` 字段，从根源消除模型误改用户手写内容的可能。
2. **客户端确定性合并管道（4 步校验）**：
   - **Step 1 墓碑拦截**：过滤掉与 `suppressedTags`（归一化去空格/标点后精确或子串匹配）冲突的新增 AI 标签，防止“删了下次又长出来”。
   - **Step 2 忌口优先仲裁**：若 `aiInferred.flavorTags` 中包含 `userLocked.hardDislikes` 中的任一关键词，直接丢弃该偏好标签；若与 `userLocked.preferredFlavors` 重复，则去重不重复展示。
   - **Step 3 证据与容量截断**：校验 `evidenceCount >= 2`（冷启动期不执行此提炼，见第 4 节）；强制截断数组上限（`flavorTags ≤ 8`、`softAvoidTags ≤ 6`、单条标签 ≤ 16 字、`summaryLine ≤ 90` 字），防止小模型啰嗦导致 Token 膨胀。
   - **Step 4 原子替换与快照留存**：先保存旧 `aiInferred` 到 `previousAiSnapshot`，再原子写入新 `aiInferred` 与新水位线；若网络异常或 JSON 解析失败，**零改动原画像**并提示失败。
3. **用户交互动作语义**：
   - 用户点击 AI 标签「✓ 锁定」→ 移入 `userLocked.preferredFlavors`（或 `hardDislikes`），此后永久受保护；
   - 用户点击 AI 标签「× 删除」→ 从 `aiInferred` 移除并写入 `suppressedTags`；
   - 用户编辑 `userLocked` 任意项 → 即时生效、无需调 API，下一次**AI 每日推荐**立即按新约束执行。

### 3.3 提炼触发时机对比与推荐策略

遵循 #85 Out-of-Scope（**不做后台 `WorkManager` 静默调 API**），对比 4 种前台触发策略：

| 策略 | Token 消耗 | 时效性 | 用户掌控感 | 适用评估 |
|---|---|---|---|---|
| 每新增 1 条记录就触发 | 极高（高频浪费额度） | 最高 | 低（频繁请求打扰） | **不推荐** |
| 仅纯手动刷新（无提示） | 最低 | 易遗忘过期 | 高 | 需搭配提醒，否则用户数月不点 |
| **前台水位线提示 + 一键确认刷新（推荐）** | **低且完全透明** | **高** | **最高** | **推荐作为默认策略** |
| 发起「AI 每日推荐」时自动顺带先提炼 | 中（单次推荐变 2 次串行请求，延迟翻倍） | 高 | 中（延迟不可控） | **不推荐串行阻塞推荐**（耗时从 2s 变 6s+） |

**推荐触发规则**：
- 本地持续计算自上次 `watermarkRecordUpdatedAt` 以来的有效新增**用餐记录**数 `deltaRecords`（排除 `excludeFromTasteProfile == true` 且跳过无品名无短评的纯空白记录）与间隔天数 `daysSinceRefresh`。
- **提示条件**（满足任一且总有效记录 `≥ 10`）：
  1. `deltaRecords >= 8`；或
  2. `deltaRecords >= 3 && daysSinceRefresh >= 14`；或
  3. 从未提炼过且总有效记录首次达到 `10`。
- **交互表现**：在「我的 → 口味画像」页顶部与首页推荐区次要位置展示克制的提示条（如「新增 8 条用餐记录，点击更新口味画像」），用户点击后才发起 1 次 BYOK 请求；同时画像页始终提供「立即更新」手动按钮。

---

## 4. 问题三：冷启动（< 10 条）vs 长期（上百~数千条）演进策略与抗噪机制

### 4.1 三阶段演进策略

| 阶段 | 有效用餐记录数 | 长期画像提炼（LLM） | 喂给「AI 每日推荐」的个人数据 | 设计意图 |
|---|---|---|---|---|
| **Stage 0：零记录冷启动** | `0` 条 | **不触发** | 仅 `userLocked`（若用户填了快捷引导：忌口/辣度/预算/探索欲）+ 商家列表与**商家印象** | 0 门槛可用；若 `userLocked` 也为空，推荐按**商家印象**、**自定义分组**与当日**校园团餐**自然发挥。 |
| **Stage 1：低样本冷启动** | `1 ~ 9` 条 | **跳过长期提炼** | `userLocked` + **直接内联全部 1~9 条压缩用餐记录**（约 150~350 tokens） | 样本太少时强行提炼会产生严重过拟合（吃过一次牛肉面就被贴“面食死忠”）；直接内联原始记录比提炼更准且少花 1 次 API 调用。 |
| **Stage 2：成长期与长期** | `10 ~ 数千` 条 | **启用增量提炼**（O(1) 输入） | `userLocked` + `aiInferred`（≤ 220 tokens）+ **本地统计摘要**（分餐段参考价）+ **近 14 天最多 8 条近期用餐记录** | 无论历史是 50 条还是 5,000 条，提炼与推荐的 Token 消耗都保持恒定上限。 |

### 4.2 长期规模（数百~数千条）的增量提炼输入裁剪

当用户积累上千条**用餐记录**时，绝对不能全量喂给 LLM。增量提炼的输入严格控制在 **O(1) 窗口**：
1. **旧版 `aiInferred`**：作为长期记忆基底（~200 tokens）；
2. **`userLocked`（只读）**：防止矛盾与重复（~100 tokens）；
3. **本地聚合的近 90 天统计快照（0 Token 算力生成）**：按**餐段**的实付中位数、好评 Top 8 高频品名/分组、踩雷频次 ≥ 2 的品名（~150 tokens）；
4. **增量原始记录批次**：取 `watermarkRecordUpdatedAt` 之后的有效新增记录，按时间倒序**上限截断为最新 30 条**（若用户很久未刷新导致积压 100 条，优先喂最新 30 条的短评细节，旧记录已反映在近 90 天统计快照中），每条压缩为单行：
   `日期|餐段|商家名|品名|实付|体感|短评(≤30字)`（30 条约 600~800 tokens）。
- **总计输入**：约 **1,050 ~ 1,250 tokens**，即使 3 年累计 3,000 条记录也不会超窗或推高账单。

### 4.3 抗偶发踩雷与帮人带饭的四道防线

1. **防线一：记录级隔离（解决帮人带饭 / 宿舍拼单 / 聚餐）**
   - `MealRecord.excludeFromTasteProfile` 默认 `false`，用户在记一餐或编辑记录时可一键勾选「不计入口味画像」（如“帮室友带了一碗螺蛳粉”）。本地统计、近期滑窗与增量提炼均跳过该记录。
2. **防线二：商家级避坑 ≠ 全局口味忌口（解决偶发踩雷外推）**
   - 借鉴领域正交原则（#85）：某家店吃坏肚子或做得难吃，影响的是该店的**商家印象**（`StanceSuggestion` 建议流转为「避雷」）与该店的 `MealInsights.dislikedItems`，**不应直接推断用户“讨厌整个品类”**。
   - 在提炼 Prompt 中显式注入规则：`单家商家的单次差评归属店铺质量问题，不得推断为全局忌口；只有跨 ≥ 2 次记录（优选跨不同商家）反复出现的口味/食材负向反馈，才可写入 softAvoidTags`。
3. **防线三：证据阈值（`evidenceCount ≥ 2`）**
   - 长期层任何 `flavorTags` / `softAvoidTags` 必须有至少 2 条独立有效记录佐证；单次出现的新口味只停留在“近期 14 天滑窗”里短暂影响近期推荐，不晋升长期画像。
4. **防线四：时间衰减与淘汰（防画像僵化）**
   - 借鉴 *Generative Agents*（Park et al., UIST 2023）的 Recency 衰减思想：
     - 本地统计以近 90 天为高权重窗口；
     - 提炼 Prompt 要求模型对每个长期标签维护 `lastSeenMonth`：若增量批次中出现同类佐证则刷新月份并递增 `evidenceCount`；若某条 `aiInferred` 标签距当前超过 **90 天（3 个月）** 且近期记录中出现相反趋势或无任何复现，允许模型将其降权移除（`DELETE`），让口味画像随季节（冬爱热汤、夏爱冷面）和阶段自然迁移。

---

## 5. 问题四：喂给「AI 每日推荐」的低 Token Prompt 组织与稳妥/尝鲜平衡

### 5.1 两阶段协同流水线（Local Stratified Recall → LLM Listwise Rerank）

基于 Hou et al.（ECIR 2024, *Large Language Models are Zero-Shot Rankers for Recommender Systems*）的实证结论：LLM 适合在 **10~20 个候选的 Listwise Reranking** 阶段发挥语义理解与理由生成优势，但在候选过多（50~300 家）时会面临 Token 飙升、注意力稀释与显著的 **Position Bias（位置偏差）** 和 **Popularity/Frequency Bias（高频偏差）**。

因此，建议将现有 `RecommendationEngine` 扩展为**分层分桶召回器（Stratified Top-K Recall，K = 12~16）**：

1. **硬过滤（沿用并扩展 `RecommendationEngine.kt:70-82`）**：
   - 排除已删除、已归档、非日常池（排除**供给形态**=`线上团购`，仅留`常驻外卖`与`校园团餐`）、**商家印象**=`避雷`；
   - 72 小时防重复（当日临近截单的**校园团餐**豁免）；
   - 若用户在首页选择了特定**自定义分组**筛选，先按分组过滤。
2. **三桶分层召回（总计 12~16 家，去重）**：
   - **桶 A：当日急单桶（最多 3 家，必入池）**——今日在开且未截单的**校园团餐**，按截单紧迫度排序；
   - **桶 B：稳妥复购桶（最多 7 家）**——**商家印象**为`收藏`或近 30 天有好评的`一般`商家，按本地综合分（含餐段历史匹配加分 + `deterministicJitter`）取 Top 7；
   - **桶 C：待探尝鲜桶（最多 5 家）**——**商家印象**为`待探`、从未打过卡、或超过 21 天未吃过的非避雷商家，按 `deterministicJitter` 轮换抽 5 家（确保 50~300 家商家池里的长尾待探店每天都有机会曝光）。
3. **短码映射与抗位置偏差**：
   - 为召回出的 12~16 家商家分配本次请求专属短码 `M1..Mk`（本地维护 `Map<String, String>` 映射回真实 `merchantId`）。
   - **收益**：① 15 家省去 15 个 36 字符 UUID（约省 **220~300 tokens**）；② 彻底杜绝小模型抄错 UUID 导致无效 ID；③ 在同一桶内结合当日 `deterministicJitter` 轮换顺序，缓解 LLM 对列表首尾的位置偏差。

### 5.2 紧凑候选压缩格式（管线表 vs JSON 对比）

在 15 家候选**商家**下，若用标准 JSON 对象数组传参，仅重复的键名、引号、花括号就会多消耗 **40%~55%** 的输入 Token。采用**单行管道分隔表（Pipe-Delimited Table）**，空字段留空不占字符：

```text
[候选商家池] 格式：码|名|形态|印象|分组|均价|距上次|好评品|避坑品|急单/备注
M1|阿强潮汕牛肉粿条|外卖|收藏|热汤,清淡|26元|6天前|牛丸粿条|炸腐皮|
M2|川味小馆|外卖|收藏|川湘,下饭|24元|5天前|回锅肉||午间出餐快
M3|东区手抓饼团|校园团餐|一般|早餐|12元|12天前|培根蛋饼||今日11:30截单
M4|一碗鲜菌菇米线|外卖|待探|热汤|22元|未吃过|||新收藏，汤底口碑好
...（共 12~16 行）
```

**实测/估算单次推荐 Token 预算（中文按 ~1.5~1.8 字/token 估算）**：

| Prompt 区块 | 内容说明 | 估算 Token 数 |
|---|---|---|
| `System Prompt` | 角色定义、硬忌口不可违背、槽位合同、严格 JSON 输出模板 | ~240 tokens |
| `[当下上下文]` | 当前**餐段**、星期/日期、用户临时需求（可空） | ~40~80 tokens |
| `[用户锁定约束]` | `userLocked` 硬忌口、锁定偏好、本餐段预算区间、自由备注 | ~80~140 tokens |
| `[口味画像与近期动态]` | `aiInferred` 摘要（或冷启动 1~9 条原记录）+ 近 5 天已吃品名防腻味 | ~150~260 tokens |
| `[候选商家池]` | 12~16 行紧凑管道表 | ~450~680 tokens |
| **总输入（Input）** | — | **~960 ~ 1,400 tokens** |
| **总输出（Output）** | 3 条推荐（短码 + 槽位类型 + ≤35 字理由 + 推荐点单建议） | **~180 ~ 300 tokens** |

### 5.3 稳妥复购 vs 待探尝鲜：显式槽位合同（Explicit Slot Contract）

仅在 Prompt 中写“请平衡老店和新店”时，小模型与通用大模型往往仍会偏向历史好评多的老店（高确定性安全偏置）。采用**显式槽位合同**，把探索/利用比例（Exploration–Exploitation Ratio）编码为输出 JSON 的强制字段：

| 用户配置 / 临时需求场景 | 推荐槽位配比（3 卡） | 槽位分配规则 |
|---|---|---|
| **默认 / `BALANCED`（均衡）** | **2 稳妥 + 1 尝鲜** | Slot 1=`SAFE`（收藏/常吃或当日校园团餐）；Slot 2=`FIT`（最贴合当前餐段/预算/临时需求）；Slot 3=`EXPLORE`（优先`待探`/未吃过/21天未吃，无合适项则降级为`SAFE`） |
| **`CONSERVATIVE`（保守）** 或临时需求含“稳妥/不想踩雷” | **3 稳妥 + 0 尝鲜** | Slot 1~3 均为 `SAFE` / `FIT`，优先`收藏`与近期好评店 |
| **`ADVENTUROUS`（爱尝鲜）** 或临时需求含“换口味/新店/尝鲜” | **1 稳妥 + 2 尝鲜** | Slot 1=`SAFE` 保底；Slot 2~3=`EXPLORE`，优先`待探`与未打卡店 |

**推荐输出 JSON 协议（极简扁平，兼容所有主流模型）**：

```json
{
  "picks": [
    {
      "code": "M1",
      "slot": "SAFE",
      "reason": "你偏爱热汤清淡且6天没吃了，牛丸粿条稳妥不踩雷，均价26元贴合午餐预算。",
      "suggestedItem": "牛丸粿条"
    },
    {
      "code": "M3",
      "slot": "FIT",
      "reason": "今日校园团餐11:30截单，12元性价比高，适合快速解决。",
      "suggestedItem": "培根蛋饼"
    },
    {
      "code": "M4",
      "slot": "EXPLORE",
      "reason": "「待探」清单里的菌菇汤底米线，契合你的热汤偏好且还没打过卡，适合换换口味。",
      "suggestedItem": ""
    }
  ]
}
```

**客户端后校验与兜底**：
1. 校验每项 `code` 是否存在于本次召回映射表 `M1..Mk` 中，映射回真实 `merchantId`，并二次确认非`避雷`、未去重冲突；
2. 若 LLM 返回有效项不足 1 条或解析彻底失败 → 无感回退本地 `RecommendationEngine` 离线翻牌结果并给克制轻提示（完全对齐 #84 验收标准）；
3. 若返回 2 条有效 + 1 条幻觉 ID → 保留 2 条有效项（或用本地 Top 1 非重复候选补齐第 3 条），不整批作废。

---

## 6. 跨 OpenAI 兼容模型（DeepSeek / Qwen / GPT-4o-mini）工程适配清单

针对 Campus Eats 的 BYOK 场景，不同供应商的 `/chat/completions` 实现存在关键差异（基于官方文档核实）：

| 模型 / 网关 | `json_schema` 支持 | `json_object` 约束 | 特殊注意事项 |
|---|---|---|---|
| **OpenAI (`gpt-4o-mini` 等)** | 完整支持（需 `additionalProperties: false` 且全部属性列于 `required`） | 支持，但**Prompt 必须包含 JSON 指令**否则 400 报错 | 严格模式最稳，但 BYOK 无法假定所有用户都用 OpenAI |
| **DeepSeek (`deepseek-chat` / `deepseek-reasoner`)** | 不作为通用基线依赖 | 支持，但官方文档**强制要求 Prompt 含 `"json"` 字样**并附示例，且需设足 `max_tokens` | `deepseek-reasoner` 思考过程在 `reasoning_content`，若约束冲突可能返回空 `content`；部分老版本推理模型忽略 `temperature` |
| **阿里云 DashScope (`qwen-plus` / `qwen-turbo`)** | 仅部分型号支持 | 支持，同样**强制要求消息中含 `"JSON"`**（否则 400 报错） | 不同地域 `base_url` 不同，由用户 BYOK 自填 |
| **第三方中转 / 本地 Ollama / 轻量模型** | 参差不齐，传 `json_schema` 易直接 400/422 | 部分网关忽略或报错 | 常在 JSON 外包裹 ```` ```json ... ``` ```` 或夹带 `<think>...</think>` |

**推荐的最小兼容传输与解析策略（对接 `HttpUrlConnectionL2Transport`）**：
1. **默认不强制传 `response_format: json_schema`**，以保最大跨网关兼容性；在 System Prompt 中**始终显式包含 `"JSON"` 关键词与完整字段示例**（同时满足 OpenAI / DeepSeek / Qwen 的 `json_object` 要求与普通模型的格式遵循）。
2. **可选自适应 `response_format`**：若为推荐/提炼请求尝试传 `response_format: {"type": "json_object"}`，当收到 HTTP 400/422 时**自动降级为不带 `response_format` 重试一次**（或干脆默认不传、纯靠 Prompt + 客户端清洗，减少 400 往返）。
3. **客户端防御性 JSON 提取器**：
   - 先剥离 `<think>...</think>` 标签（兼容把 CoT 内联到 `content` 的开源推理模型）；
   - 再剥离 ```` ```json ... ``` ```` 代码块围栏，定位首个 `{` 到最后一个 `}` 子串；
   - 使用已有 `Json { ignoreUnknownKeys = true; isLenient = true }` 反序列化；
   - 推荐场景 `max_tokens` 建议设 `600`~`800`（若为推理模型则需留足余量或由网关默认），避免 JSON 半路截断。

---

## 7. 给后续 Spec 与 #85 决策地图的落地建议

基于以上调研，建议 #85 在后续推进中直接锁定以下决策，并将剩余细节交由设计对齐（grilling）与实现 Spec 细化：

1. **采用 C-Hybrid 架构**：`userLocked` + `aiInferred` + `suppressedTags`（含 `previousAiSnapshot`）作为长期口味画像，叠加本地 SQLite/Room 实时统计与近 14 天滑窗，不引入向量库与后台偷跑任务。
2. **明确数据演进面**：
   - `MealRecord` 补充轻量可选标记 `excludeFromTasteProfile: Boolean = false`；
   - 新增口味画像持久化存储（Room 单行表或独立 JSON / DataStore，纳入 `BackupService` 备份与恢复）。
3. **复用并扩展 `RecommendationEngine`**：新增面向**AI 每日推荐**的三桶分层召回（当日校园团餐 / 稳妥复购 / 待探尝鲜，Top 12~16）与短码映射表 `M1..Mk`。
4. **分两期平滑交付**：#84 先落地无画像/基础历史版的**AI 每日推荐**与按餐段缓存骨架；本图（#85）产出的 Spec 在其上无缝接入「口味画像数据模型 + 手改/提炼页 + 分层召回与显式槽位 Prompt」。

---

## 参考来源（Primary Sources）

1. **Campus Eats 一手源码与决策文档**：
   - [`GLOSSARY.md`](../../GLOSSARY.md)
   - [`docs/adr/0008-five-tab-ia-optional-channels-and-ai-daily-recommendation.md`](../adr/0008-five-tab-ia-optional-channels-and-ai-daily-recommendation.md)
   - [`app/src/main/java/com/campuseats/recommend/RecommendationEngine.kt`](../../app/src/main/java/com/campuseats/recommend/RecommendationEngine.kt)
   - [`app/src/main/java/com/campuseats/parser/OpenAiCompatibleL2Client.kt`](../../app/src/main/java/com/campuseats/parser/OpenAiCompatibleL2Client.kt)
   - [`app/src/main/java/com/campuseats/parser/HttpUrlConnectionL2Transport.kt`](../../app/src/main/java/com/campuseats/parser/HttpUrlConnectionL2Transport.kt)
   - [`app/src/main/java/com/campuseats/storage/MealModels.kt`](../../app/src/main/java/com/campuseats/storage/MealModels.kt) & [`DomainModels.kt`](../../app/src/main/java/com/campuseats/storage/DomainModels.kt)
2. **OpenAI Official API Documentation — Structured Outputs & JSON Mode**：`response_format` (`json_schema` vs `json_object`) prompt & strict schema constraints for `gpt-4o-mini`（`platform.openai.com/docs/guides/structured-outputs`）。
3. **DeepSeek Official API Documentation — JSON Output & Reasoning Model**：`response_format={"type":"json_object"}` prompt `"json"` requirement, `reasoning_content` separation, and empty-content caveat（`api-docs.deepseek.com/guides/json_mode` & `reasoning_model`）。
4. **Alibaba Cloud DashScope (Model Studio) Official Documentation — OpenAI-Compatible Structured Output**：`json_object` `"JSON"` keyword requirement and `json_schema` model support（`alibabacloud.com` DashScope OpenAI-compatible API docs）。
5. **Hou et al. (ECIR 2024)**, *Large Language Models are Zero-Shot Rankers for Recommender Systems*（arXiv:2305.08845）— Listwise reranking framework, position bias, popularity bias, and recency-focused prompting。
6. **Chhikara et al. (2025)**, *Mem0: Building Production-Ready AI Agents with Scalable Long-Term Memory*（arXiv:2504.19413）— ADD / UPDATE / DELETE / NOOP memory reconciliation lifecycle。
7. **Park et al. (UIST 2023)**, *Generative Agents: Interactive Simulacra of Human Behavior*（arXiv:2304.03442）— Recency decay & reflection for long-term personal memory。
8. **LangChain LangMem Conceptual Guide & MemGPT / Letta Architecture** — Semantic Profile vs Collection, Episodic Memory, and bounded Core Memory Blocks。
