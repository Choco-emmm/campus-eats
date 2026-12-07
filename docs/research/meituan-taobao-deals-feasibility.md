# 美团与淘宝闪购收藏同步、每日低价检查及一键跳转可行性调研

- **对应 Issue**：[`Choco-emmm/campus-eats#3`](https://github.com/Choco-emmm/campus-eats/issues/3)
- **约束前提**：单人开发、近零持续服务器/API 成本、低封号与低合规风险、长期可用、Android 主力机（V1 不要求 iOS）
- **业务目标**：汇总**美团**（外卖/到店团购）与**淘宝闪购**（原淘宝小时达与饿了么深度融合体系）中的收藏店铺；每日判断“今天哪家划算”（大额神券/满减、团购特价券、单品特价等方向性信号即可，不强求精确到分）；并支持一键跳回原平台下单。

---

## 一、核心结论摘要

1. **收藏店铺导出/同步（两平台均无官方 C 端 API）**：美团开放平台与淘宝开放平台均**不向第三方开放 C 端用户个人收藏店铺的导出或同步 API**。低风控、近零成本的唯一靠谱路径是 **Android 系统分享（Share Sheet `Intent.ACTION_SEND`）导入店铺分享链接/口令 + 本地清单维护**，辅以可选的**收藏页截图本地离线 OCR**批量初始化店名。
2. **每日自动检查“我收藏的任意门店今天是否划算”（纯个人开发者无法靠官方 API 全自动闭环）**：
   - **准入门槛硬阻断**：美团联盟（`union.meituan.com` / `media.meituan.com`）与淘宝开放平台本地生活/淘宝闪购联盟业务包（`alibaba.alsc.union.*`）的 **OpenAPI 权限均主要面向企业资质主体开放**，个人开发者无法直接获批企业级 API 权限；且阿里妈妈规则中心严禁无真实外部流量的高频“自推自买”与违规返利。
   - **数据覆盖硬盲区**：即便借助企业资质或第三方聚合 CPS 服务商（有持续费用/抽成），官方 CPS 接口（如美团 `query_coupon` / `SearchDeals`、淘宝闪购 `alibaba.alsc.union.eleme.promotion.storepromotion.*` / `coupon.*`）**仅覆盖主动参与 CPS 分销推广的门店与券池**，无法查询未入池的任意校门口小店，也无法获取美团/淘宝高度“千人千面”的个人膨胀神券、会员津贴与老客满减。
   - **Android 无障碍（`AccessibilityService`）自动巡检不可取**：美团、淘宝均部署成熟的终端风控（检测活跃第三方无障碍服务、机械点击轨迹与高频切换门店），易触发滑块验证、领券“黑号”或账号受限，且双周发版导致 UI 节点维护成本极高；在**路线 B（公开发布）**下更直接触碰应用商店无障碍政策及合规红线。
3. **一键跳回原平台下单（高度可行）**：独立 Android App 通过 `Intent.ACTION_VIEW`（需在 `AndroidManifest.xml` 中为 Android 11+ 配置 `<queries>`）结合**原始分享 HTTPS 链接 / H5 中转 Scheme（`imeituan://www.meituan.com/web?url=...`、`tbopen://m.taobao.com/tbopen/index.html?...&url=...`）+ 口令复制兜底**，可以长期稳定地实现 1-tap 唤起美团或淘宝闪购目标页，体验远优于易被微信拦截的 Web 网页。
4. **产品范式建议**：
   - **路线 A（个人自用）**：放弃“全自动查每家私域券”，改为 **“跨平台常吃清单 + 每日平台通用大额神券入口 + 饭点一键连跳快速人工核验（每家 3 秒）”**，0 成本、0 风控、长期不坏。
   - **路线 B（校园公开发布）**：切勿引入端上自动化巡检或私域抓取；若要提供“今日哪家划算”信号，应转为 **“校园同学众包神价/好券线报（UGC 分享链接投稿 + 失效投票）+ 通用神券入口 + 个人收藏书签”**，同时提前评估**工信部 APP/小程序 ICP 备案**及个人主体发布 UGC 社区内容的类目限制。

---

## 二、路线 A vs 路线 B 综合可行性矩阵

| 评估维度 | 技术/产品方案 | 路线 A：Android 个人自用工具 | 路线 B：面向校内同学公开发布 | 核心依据与风险说明 |
| :--- | :--- | :--- | :--- | :--- |
| **(a) 收藏导入** | 官方用户收藏同步 API | **不可行** | **不可行** | 美团开放平台与淘宝开放平台均无 C 端个人收藏列表导出 API[[1]](#ref-1)[[4]](#ref-4)。 |
| **(a) 收藏导入** | Android Share Sheet（`ACTION_SEND`）接收分享链/口令 | **强烈推荐（最佳）** | **强烈推荐（最佳）** | 系统原生能力，零敏感权限、零账号风控；直接拿到店名与可复用的原始跳转链接[[8]](#ref-8)。 |
| **(a) 收藏导入** | 收藏页截图 + 本地离线 OCR | **可行（适合初次批量建表）** | **可行（适合初次批量建表）** | 不触碰目标 App，零风控；缺点是只能提店名，拿不到 `poiId` / `store_id`，需补链或搜索跳转。 |
| **(a) 收藏导入** | `AccessibilityService` 自动滑屏采集收藏夹 | **不推荐（中~高风险）** | **严禁（红线）** | 读不到隐藏门店 ID，且易触发大厂无障碍风控；违反 Google Play 无障碍政策[[10]](#ref-10)[[11]](#ref-11)。 |
| **(b) 每日查价** | 个人直连美团联盟 + 淘宝闪购官方 CPS API | **不可行（资质受阻）** | **不可行（资质受阻）** | 美团联盟 API 与淘宝闪购联盟业务包均要求企业营业执照/资质认证；个人自推自买亦触碰阿里妈妈合规红线[[2]](#ref-2)[[4]](#ref-4)[[6]](#ref-6)。 |
| **(b) 每日查价** | 第三方聚合 CPS 服务商 API（如订单侠/聚推客） | **部分可行但不划算** | **部分可行（需成本与合规评估）** | 存在持续调用费/佣金抽成，且**依然只覆盖参与 CPS 推广的门店**，漏掉大量校门口非 CPS 小店及个人千人千面神券。 |
| **(b) 每日查价** | Android `AccessibilityService` 每日定时/半自动巡检 | **高风险、高维护（不推荐）** | **不可行（合规与风控双红线）** | 易触发终端无障碍检测、滑块验证与领券黑号；客户端频繁改版导致节点解析器极易失效[[10]](#ref-10)[[11]](#ref-11)。 |
| **(b) 每日查价** | 平台通用神券入口汇总 + 一键直达 3 秒人工核验 | **强烈推荐（零风控闭环）** | **推荐（基础功能）** | 通用大额神券对多数收藏店生效，领券后一键直达 3~5 家想吃的店看真实到手价，0 API 费、0 封号风险。 |
| **(b) 每日查价** | 校园同学 UGC“今日好价/好券线报”看板 | 不适用（仅单人） | **强烈推荐（核心差异化）** | 绕开官方 API 门槛与 CPS 覆盖盲区，用真实学生分享的限时满减/团购神券形成方向性低价信号（需注意个人备案与 UGC 审核）。 |
| **(c) 一键跳转** | 独立 Android App `Intent.ACTION_VIEW`（原始分享链 / H5 中转 Scheme + 口令兜底） | **强烈推荐** | **强烈推荐** | 需声明 `<queries>`；首次唤起有国产 ROM 授权弹窗，勾选始终允许后可稳定 1-tap 直达[[7]](#ref-7)[[9]](#ref-9)。 |
| **(c) 一键跳转** | 纯 Web/H5 网页唤起 | **可用但体验受限** | **受限（微信内拦截）** | 在微信内置浏览器内直接拉起 `imeituan://` / `tbopen://` 会被拦截，常需退回口令复制或“外部浏览器打开”。 |
| **发布与监管合规** | 工信部 APP / 小程序 ICP 备案与隐私合规 | **无（本机自用侧载不对外服务）** | **强硬门槛（必须办理）** | 工信部信管〔2023〕105 号规定境内联网 APP/小程序须先备案后上线[[13]](#ref-13)；校园公开应用还须完善隐私政策并规避个人主体受限类目。 |

---

## 三、分项一手事实调研详解

### （一）收藏店铺导入与同步

#### 1. 官方 C 端收藏导出 API 核查
- **美团（外卖 / 到店团购）**：**不存在面向第三方的 C 端收藏导出 API**。美团开放平台与美团技术服务合作中心（`open.meituan.com`）的 OAuth 2.0 授权体系主要面向 B 端商家门店管理（如商品同步、核销验券、配送履约）及 ISV 服务商[[1]](#ref-1)；美团联盟（`union.meituan.com` / `media.meituan.com`）则专注于 CPS/CPA 营销推广取链与订单归因[[2]](#ref-2)[[3]](#ref-3)。基于《个人信息保护法》与平台数据边界，C 端消费者的个人收藏夹、浏览足迹均不向第三方开放读取。
- **淘宝闪购（淘宝小时达 / 饿了么系）**：**不存在面向普通开发者的买家收藏店铺导出 API**。淘宝开放平台（`open.taobao.com`）将买家个人收藏夹视为敏感隐私数据严格隔离；文档中虽存在个别互动鉴权类接口（如 `alibaba.interact.shop.favor`），但其仅限特定手淘内部互动/ISV 活动场景使用，需企业认证及专项权限审核，且不提供通用外部应用批量导出淘宝闪购或饿了么收藏门店的能力[[4]](#ref-4)。

#### 2. 低风控替代导入方案与可提取字段对比

| 导入方式 | 用户操作成本 | 美团可提取标识 | 淘宝闪购可提取标识 | 封号/合规风险 |
| :--- | :--- | :--- | :--- | :--- |
| **Android Share Sheet（`ACTION_SEND` 接收 `text/plain`）** | 单店点“分享 → 本应用”（约 2 秒/店） | 分享文案中的**门店名称**、原始短链（`dpurl.cn/...` 或 `i.meituan.com/...`）；单次带移动端 UA 请求首跳 `Location` 可解析出长链与 `poiId` / `shopId` | 分享文案中的**店名/商品名**、原始短链（`e.tb.cn/h.xxx` / `m.tb.cn/...`）与**淘口令**；有 TOP 权限时可调 `taobao.tbk.tpwd.parse` 还原 `origin_url` 提取 `shop_id`/`item_id`；无 API 时直接存原始短链+淘口令即可跳转 | **极低（近乎为零）**。属于 Android 官方标准应用间数据分享机制[[8]](#ref-8)。 |
| **手动清单 / JSON·CSV 模板导入** | 首次整理约 5~10 分钟（校园常吃通常 15~50 家） | 店名、自定义标签（外卖/堂食/品类/距离）、手动粘贴的分享链接 | 店名、标签、手动粘贴的分享短链/淘口令 | **零风险**。 |
| **收藏页截图 + 本机离线 OCR** | 在美团/淘宝收藏页截长图，导入本机识别 | 门店名称、基础品类/距离文本（**无 `poiId` 与跳转链接**） | 门店名称、基础文本（**无 `store_id` 与跳转链接**） | **零账号风控**（纯离线读相册图片，不接触宿主 App 进程）。 |
| **`AccessibilityService` 本机自动抓取** | 需用户授予高危无障碍权限 | 仅能读取可见 UI 节点文本（店名），**通常无法读取底层隐藏的 `poiId`** | 仅能读取可见 UI 节点文本，**无法可靠获取 `store_id`** | **高风险**：触发大厂终端无障碍检测；路线 B 违反 Google Play 政策[[11]](#ref-11)。 |

> **关键工程提示**：解析 `dpurl.cn` 或 `e.tb.cn` 短链时，服务端或客户端若批量请求极易触发 403 或跳转到下载页。**实际上在“收藏导入 + 一键跳转”闭环中，并不强制要求解析出数字 `poiId` / `store_id`**：直接持久化用户分享文本中的**店名 + 原始分享短链 + 原始口令**，即可在后续零请求地完成一键跳转，仅在用户导入单店的瞬间按需做一次轻量移动端 UA 重定向探测（失败则静默回退保留原短链）。

---

### （二）每日低价/优惠检查：CPS 开放能力 vs 本机巡检 vs 替代策略

#### 1. 美团联盟（美团分销 CPS）准入与能力核查
- **主体与个人准入**：根据美团开放平台及美团联盟（`union.meituan.com` / `media.meituan.com`）规则，个人虽可通过达人/手工取链方式在官方后台或移动端进行基础推广，但**美团联盟开放平台 API（获取 `AppKey` / `Secret` 并调用接口）明确面向企业主体开放**，申请时需提交营业执照、对公与法人认证信息，个人开发者无法直接获批官方 API 权限[[1]](#ref-1)[[2]](#ref-2)[[3]](#ref-3)。
- **配额与流控**：企业主体开通 API 后，初始调用额度通常约 2000 次/天（按月有效订单量提额），且接口具备严格 QPS 流控（超限返回错误码 `711`），请求须通过网关签名头（`S-Ca-App`、`S-Ca-Timestamp`、`S-Ca-Signature`、`Content-MD5`）校验[[3]](#ref-3)。
- **接口能力与覆盖范围**：
  - 核心接口包括：商品/券查询接口（如 `/cps_open/common/api/v1/query_coupon`，可传经纬度查询附近门店的外卖隐藏券、大额满减、配送费补贴等）、到店团购搜索接口（`SearchDeals` 检索到餐/到综团购套餐），以及通用取链接口（`/cps_open/common/api/v1/get_referral_link` 或 `openapi.meituan.com/api/generateLink`）[[3]](#ref-3)。
  - **覆盖局限**：① 上述 API **仅返回已加入美团 CPS 分销池的商家、团购套餐及平台定向外卖券**，无法保证覆盖用户收藏夹里未参与 CPS 投放的任意小店；② 无法查询与用户账号实时绑定的“千人千面”私有资产（如当天神券膨胀后的实际额度、美团会员专属券、店铺老客专属满减）。

#### 2. 阿里妈妈 / 淘宝联盟 / 淘宝闪购联盟准入与能力核查
- **业务整合现状**：阿里已将即时零售（原淘宝小时达）与饿了么深度整合为**淘宝闪购**，其推广与卡券接口在淘宝开放平台（`open.taobao.com`）统一归入 **`alibaba.alsc.union.*`（淘宝闪购联盟 / 阿里本地生活联盟）** 业务包[[4]](#ref-4)。
- **代表性官方 API**：
  - 单店推广：`alibaba.alsc.union.eleme.promotion.storepromotion.query`（滚动查询参与单店推广的门店列表，支持 `session_id` 翻页及地域/类目/佣金下限筛选）、`storepromotion.get`（单店查询）、`storepromotion.batch.get`（批量查询）[[4]](#ref-4)。
  - 卡券与官方活动：`alibaba.alsc.union.eleme.coupon.store.query`（查询支持特定卡券的关联门店）、`coupon.query`、`coupon.detail.get`、`alibaba.alsc.union.eleme.promotion.officialactivity.get`（官方活动查询）[[4]](#ref-4)。
  - 报表归因：`alibaba.alsc.union.kbcpx.positive.order.get`（推广订单明细报表）[[4]](#ref-4)。
- **个人开发者准入、配额与合规红线**：
  - 个人使用淘宝/支付宝实名可注册淘宝联盟（`pub.alimama.com`）成为普通淘宝客并备案自媒体/网站以获取推广位（PID）[[5]](#ref-5)。
  - 但在 **淘宝开放平台（`open.taobao.com`）**，个人开发者仅限低频测试或极受限的基础接口；**“淘宝闪购联盟”等本地生活/即时零售专项业务包以及高阶淘宝客接口主要面向企业开发者或认证服务商开放**，通常要求企业支付宝实名认证、营业执照、业务场景审核乃至软著材料[[4]](#ref-4)。
  - 部分开放平台接口涉及调用频次阶梯限制或技术服务费，且应用长期无有效引流/成交面临权限回收风险[[4]](#ref-4)。
  - **“自买自推”合规风险**：阿里妈妈规则中心（`rule.alimama.com`）严管无真实外部推广流量的高频自买、违规现金返利与多级分销；个人自用工具若通过自己 PID 高频自我循环领券下单，可能触发佣金不结算或淘宝客账户冻结[[6]](#ref-6)。
- **覆盖局限**：`storepromotion.*` 与 `coupon.*` 接口**仅覆盖已参与单店 CPS 推广或平台卡券池的门店**，无法按任意收藏店铺 ID 查出未参与 CPS 小店的实时店内满减、单品秒杀或个人账号专属膨胀红包[[4]](#ref-4)。

#### 3. 第三方聚合 CPS 服务商评估
- 个人开发者常借道具备企业资质的第三方聚合 CPS API（如订单侠、聚推客等）以绕开官方企业主体门槛。但对照本项目约束存在三重短板：
  1. **持续成本**：通常需要按月/按年购买接口套餐或接受佣金抽成，违背“近零持续成本”。
  2. **同样存在覆盖盲区**：第三方接口底层仍是转调美团联盟与淘宝闪购联盟官方 API，**依旧查不到未入 CPS 池的校园周边小店，也查不到个人账号私有神券**。
  3. **长期可用性依赖**：上游聚合服务商关停或调整费率会直接导致应用瘫痪。

#### 4. Android 本机半自动巡检（`AccessibilityService`）真实表现评估
- **技术与风控现实**：
  - 美团与淘宝客户端均内置多层终端风控，会检测系统内活跃的非白名单 `AccessibilityService`、点击坐标机械化/直线轨迹、极速跨页面切换等异常行为。即便设为“用户手动点一次按钮后依次打开 15 家店”，短时间连续自动访问多家门店页仍极易触发滑块验证码、账号领券“黑号”（神券面额骤降或领不到券）甚至临时风控限制。
- **维护成本现实**：
  - 美团与淘宝均采用高频迭代及复杂跨端容器（如动态 H5、MRN、Weex/自研渲染组件），无障碍节点树的资源 ID 与文案层级随灰度实验随时变动，单人开发者难以长期维持可用性。
- **平台政策与合规红线**：
  - Android 官方文档明确 `AccessibilityService` 仅用于辅助残障用户[[10]](#ref-10)；Google Play 要求使用该 API 的应用通过 `isAccessibilityTool` 声明与权限表审核，明确禁止将其用于常规跨应用自动化操控[[11]](#ref-11)。在路线 B（面向校内公开发布）中，分发自动操控美团/淘宝界面的工具还存在触发《反不正当竞争法》与平台法务投诉的风险。

#### 5. 推荐的低风控替代策略
- **路线 A（Android 个人自用）**：采用 **“通用大额券先行 + 一键巡检清单 + 个人好价锚点”** 模式。
  - 外卖/闪购的实质大头优惠通常来自**平台通用神券**（美团天天神券/神抢手、淘宝闪购每日通用满减红包）叠加门店日常满减。工具在首页固定置顶“美团神券入口 / 淘宝闪购红包入口”，饭点先一键领当日通用券；
  - 下方展示跨平台整合后的常吃门店清单（支持按距离/分类/“最近常吃”/自定义参考到手价排序），点击任意门店 1-tap 跳入原 App 查看当前真实千人千面到手价（3~5 家心仪门店人工扫一眼仅需 15 秒），完全绕开 API 门槛、风控和 UI 维护成本。
- **路线 B（面向校内公开发布）**：采用 **“校园 UGC 今日神价/好券线报 + 收藏书签”** 模式。
  - 校内同一商圈（如学校东门/南门）的常吃小店高度重叠。只需少量同学在点餐时发现某店“今日有满 30 减 15 / 9.9 元团购特价券 / 闪购大额单品折扣”，通过分享链接粘贴到校内看板即可全校共享方向性低价信号，配合“已抢光/已失效”按钮与 24 小时自动过期机制，**零平台 API 依赖、零封号风险、覆盖校门口所有非 CPS 小店**。
  - 若未来项目升级为企业/工作室主体，再合规接入美团联盟与淘宝闪购官方 CPS 补充连锁品牌团购券与活动返佣即可，无需推倒重来。

---

### （三）一键跳转（Deep Link / App Links / URL Scheme / 口令）

#### 1. 美团 App 唤端方案
- **官方 CPS 链路**：美团联盟 `get_referral_link` / `generateLink` 接口支持指定 `linkType=2` 直接返回官方 `Deeplink`（`imeituan://...`），同时支持 `linkType=1`（H5 长链）、`linkType=4`（微信小程序路径）与 `linkType=5`（团口令）[[3]](#ref-3)。
- **个人无 API 时的推荐 Android 唤端层级（按长期稳定性排序）**：
  1. **原始分享链接 / H5 中转 Scheme（最稳，首选）**：
     - 直接以 `Intent.ACTION_VIEW` 打开用户分享导入保存的原始 HTTPS 链接（如 `dpurl.cn/...` 或 `i.meituan.com/...`），或采用美团通用 Web 容器 Scheme：
       `imeituan://www.meituan.com/web?url=<URLEncoded_Target_H5_URL>`
     - 即使美团客户端内部原生路由升级，Web 容器中转仍能由美团 App 内置容器自动路由至目标门店/团购页，抗改版能力最强。
  2. **原生内部 Scheme（次选，易随版本变动）**：如 `imeituan://waimai.meituan.com/...`、`imeituan://www.meituan.com/...`，因部分外卖/闪购门店原生路由带加密参数或校验版本号，硬编码构造长期易失效。
  3. **降级兜底**：捕获 `ActivityNotFoundException` 时自动回退到系统浏览器打开 H5，或一键复制美团口令引导用户打开美团 App。

#### 2. 淘宝 App（淘宝闪购 / 饿了么系）唤端方案
- **官方方案**：阿里百川及淘宝开放平台联盟链路标准唤端协议为 `tbopen://`，常见通用 H5 中转格式：
  ```text
  tbopen://m.taobao.com/tbopen/index.html?action=ali.open.nav&module=h5&url=<URLEncoded_Target_URL>
  ```
  同时官方联盟接口也返回 `click_url`、`deeplink` 及淘口令（`tpwd`）[[4]](#ref-4)。
- **个人无 API 时的推荐 Android 唤端层级**：
  1. **原始分享短链 / `tbopen://` H5 中转（首选）**：将导入的淘宝闪购门店/活动页 HTTPS 链接做 `URLEncode` 后通过 `tbopen://...&url=...`（或直接 `Intent.ACTION_VIEW` 唤起 `e.tb.cn` / `taobao://`）拉起淘宝 App。
  2. **“一键复制淘口令 + 启动淘宝 App”强兜底（极稳）**：淘宝闪购部分动态频道页在直接传递 H5 时可能因参数校验落回首页；此时若同时保存了导入时的原始淘口令，App 可先写入系统剪贴板再调用 `PackageManager.getLaunchIntentForPackage("com.taobao.taobao")` 拉起手淘，淘宝首屏会自动弹出对应店铺/券的口令浮窗（仅多点 1 次弹窗，几乎不受 Scheme 变更影响）。

#### 3. Android 系统权限与跳转体验约束
- **Android 11（API 30）及以上包可见性（Package Visibility）**：根据 Android 官方文档，目标 SDK ≥ 30 的应用默认无法查询设备上是否安装美团/淘宝或解析隐式 Intent[[7]](#ref-7)。必须在 `AndroidManifest.xml` 中显式声明 `<queries>`（不要申请受严格限制的 `QUERY_ALL_PACKAGES`[[12]](#ref-12)）：
  ```xml
  <queries>
      <package android:name="com.sankuai.meituan" />
      <package android:name="com.taobao.taobao" />
      <package android:name="me.ele" />
      <intent>
          <action android:name="android.intent.action.VIEW" />
          <data android:scheme="imeituan" />
      </intent>
      <intent>
          <action android:name="android.intent.action.VIEW" />
          <data android:scheme="tbopen" />
      </intent>
      <intent>
          <action android:name="android.intent.action.VIEW" />
          <data android:scheme="taobao" />
      </intent>
  </queries>
  ```
- **国产 Android ROM 跨应用拉起拦截**：小米 HyperOS/MIUI、华为 HarmonyOS/EMUI、OPPO ColorOS、vivo OriginOS 在外部 App 首次通过 Scheme 拉起美团或淘宝时，系统会弹出“是否允许打开美团/淘宝”安全确认框；勾选“始终允许”后即可实现真正 1-tap 无感跳转。
- **App vs Web 体验差异**：Android App Links 仅在目标 App 对对应域名完成 Digital Asset Links（`assetlinks.json`）验证时跳过选择弹窗[[9]](#ref-9)；如果做成纯 Web 页并在微信内传播，微信内置浏览器会直接封禁 `imeituan://` / `tbopen://` 唤端，只能退化为复制口令或引导外部浏览器。因此对“一键跳回”体验而言，**原生/跨端 Android App 显著优于微信内 Web**。

---

## 四、路线 B（校园公开发布）额外合规清单

若最终选择推进路线 B，除上述技术与平台接口限制外，必须满足以下硬性合规要求：
1. **工信部移动互联网应用程序（APP/小程序）备案**：根据《工业和信息化部关于开展移动互联网应用程序备案工作的通知》（工信部信管〔2023〕105 号），在境内提供联网信息服务的 Android App 与各类小程序必须依法先完成工信部备案，未备案不得提供网络接入与上架分发[[13]](#ref-13)。个人主体虽可办理基础非经营性 APP/小程序备案，但若产品包含**多用户自由发布 UGC 帖子/评论/校园论坛**功能，个人主体在多地管局与小程序审核中通常受限（往往要求企业主体或仅允许极简只读/单向审核提交）。
2. **隐私合规与最小权限**：必须提供明示的《隐私政策》与《用户协议》，绝不申请 `AccessibilityService`、`QUERY_ALL_PACKAGES` 等高危权限。
3. **严禁代客登录、抓包与自动化爬取**：不收集用户的美团/淘宝 Cookie 或登录态，不对目标平台接口发起批量未授权请求，避免触碰平台服务协议及反不正当竞争法律风险。

---

## 五、参考一手资料来源

1. <a id="ref-1"></a>美团技术服务合作中心 / 美团开放平台官网（开发者企业资质认证、OAuth 2.0 授权及商家侧 API 说明）：<https://open.meituan.com/>
2. <a id="ref-2"></a>美团联盟官网（推广者入驻规则、资质要求与联盟合作规范）：<https://union.meituan.com/>
3. <a id="ref-3"></a>美团媒体/分销开放平台（CPS OpenAPI 网关签名、`query_coupon`、`get_referral_link` 与 `linkType` 枚举、流控及企业资质规范）：<https://media.meituan.com/>
4. <a id="ref-4"></a>淘宝开放平台文档中心（个人/企业开发者权限差异、买家收藏隐私隔离及 `alibaba.alsc.union.eleme.promotion.storepromotion.*` / `coupon.*` / `taobao.tbk.tpwd.parse` 官方接口文档）：<https://open.taobao.com/>
5. <a id="ref-5"></a>阿里妈妈 / 淘宝联盟官网（淘宝客注册、媒体备案与推广位管理）：<https://pub.alimama.com/>
6. <a id="ref-6"></a>阿里妈妈规则中心（淘宝客应用开发者规范、自买与违规返利管理规则）：<https://rule.alimama.com/>
7. <a id="ref-7"></a>Android Developers — Package visibility filtering on Android（Android 11+ `<queries>` 声明规范）：<https://developer.android.com/training/package-visibility> 与 <https://developer.android.com/training/package-visibility/declaring>
8. <a id="ref-8"></a>Android Developers — Receiving simple data from other apps（Share Sheet `Intent.ACTION_SEND` 官方指南）：<https://developer.android.com/training/sharing/receive>
9. <a id="ref-9"></a>Android Developers — Handling Android App Links & Deep Links：<https://developer.android.com/training/app-links> 与 <https://developer.android.com/training/app-links/deep-linking>
10. <a id="ref-10"></a>Android Developers — `AccessibilityService` API Reference：<https://developer.android.com/reference/android/accessibilityservice/AccessibilityService>
11. <a id="ref-11"></a>Google Play Help — Use of the `AccessibilityService` API Policy（`isAccessibilityTool` 声明与自动化限制）：<https://support.google.com/googleplay/android-developer/answer/10964491>
12. <a id="ref-12"></a>Google Play Help — Use of the broad package (`App`) visibility (`QUERY_ALL_PACKAGES`) permission：<https://support.google.com/googleplay/android-developer/answer/10158779>
13. <a id="ref-13"></a>工业和信息化部 ICP/IP 地址/域名及移动互联网应用程序备案管理系统（对应《工信部信管〔2023〕105号》APP/小程序备案要求）：<https://beian.miit.gov.cn/>
