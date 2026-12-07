# 微信生态团餐/面包开团信息采集、时间解析与跳转可行性调研

- **关联 Issue**：`Choco-emmm/campus-eats#2`
- **调研约束**：单人开发、近零持续服务器/API 成本、低封号与合规风险、长期稳定运行、Android 主力机（V1 不考虑 iOS）。
- **目标场景**：
  1. 校园团餐微信群 + 线上面包店开团微信群（以微信小程序卡片为主，辅以图片 + 文字接龙，常伴随 `@所有人`）。
  2. 仅发微信朋友圈、不建群聊的线上面包店开团通知。
  3. 最终下单跳转渠道：**快团团小程序**、**群接龙小程序**、**微店 App**。
- **评估双路线**：
  - **路线 A（Android 个人自用工具）**：仅装在开发者自己的 Android 主力机上，不上架应用商店，核心诉求是省心、零封号风险、长期可用。
  - **路线 B（面向校内同学公开发布）**：向校内同学分发使用，必须同时过审/合规（Android 应用商店隐私审查或小程序审核、工信部 APP/小程序备案、《个人信息保护法》）。

---

## 核心结论摘要

1. **封号红线必须一票否决**：任何微信非官方协议（iPad 协议、Wechaty 非官方 Puppet）、Xposed/LSPosed Hook 或无障碍模拟自动翻群抓取，均直接违反《腾讯微信软件许可及服务协议》与《微信个人账号使用规范》，**路线 A 与路线 B 均不可采用**。
2. **微信群捕获（路线 A 可自动捕获触发信号，但拿不到小程序卡片链接）**：
   - Android `NotificationListenerService` 是**路线 A 唯一零封号风险的自动捕获手段**。配合微信新版群设置的「消息免打扰 + 以下消息仍通知（保留 `@所有人` + 最多 4 位『关注的群成员』放团长/店主）」，既不被水群打扰又能精准收到开团通知。
   - **硬局限**：通知栏对群内小程序卡片仅能拿到标题文本（如 `[小程序] xxx开团`），**拿不到小程序 AppID、页面 `path` 或跳转链接**；对图片消息仅能拿到 `[图片]`。因此必须辅以「截图/分享 + 端侧离线 OCR + 时间解析」作为半自动补全通道。
   - **路线 B 不适合做 Android 通知栏监听**：监听微信聊天通知极易被国内应用商店与《个人信息保护法》合规审查拒审，且 Android 13+ 侧载受限设置（Restricted Settings）与国产 ROM 后台杀进程会导致普通同学使用流失率极高。
3. **微信朋友圈捕获（无安全自动路径，必须“半自动 + 绕道平台订阅”）**：
   - 微信无朋友圈公开 API，好友发新朋友圈也**不触发** Android 系统通知栏推送（仅有微信内“发现”红点）。在低封号风险约束下，**不存在安全可靠的自动采集朋友圈方案**。
   - 可行策略为两条腿走路：① 对预告排期图采用**截图分享 / 相册新截图感知 + 离线 OCR**半自动入库；② **绕过朋友圈**，直接在微店 App 关注店铺开启“上新/开售提醒”（产生 `com.koudai.weidian.buyer` 原生通知）及在快团团/群接龙内关注团长开启“开团提醒”（产生微信「服务通知」系统通知），用 `NotificationListenerService` 合规自动捕获开团信号。
4. **三大平台开放能力与跳转（外部 App 跳第三方小程序受重重锁死，微店最友好，微信小程序互跳是路线 B 的破局点）**：
   - **开放 API**：快团团（拼多多开放平台）、群接龙、微店开放平台均实行严格的**商家/团长 OAuth 授权隔离（一店/一团一授权）**，均**没有**面向买家侧公开拉取任意商家开团/上新列表的 API。
   - **外部 Android App 跳快团团/群接龙**：微信 OpenSDK 的 `WXLaunchMiniProgram` 强制要求移动 App 与目标小程序在开放平台绑定关联，**个人 App 无法拉起任意第三方小程序**；明文 URL Scheme 需目标小程序管理员在后台加白名单；加密 URL Scheme / URL Link 只能由目标小程序服务端生成，且**最长 30 天有效 + 微信外“一人一链”**；用户手动复制的 `#小程序://...` Short Link 仅限微信内点击生效。因此外部 Android App 仅在拿到平台分享的 `wxaurl.cn` / H5 中转外链时可一键直达，否则需降级为「复制短链 + 唤起微信」或「提醒到点后一键打开微信进群」。
   - **微店跳转最稳定**：微店具备永久公开的 Web 店铺/商品链接（`https://weidian.com/?userid=...`、`https://weidian.com/item.html?itemID=...`），外部 Android App 通过 `Intent.ACTION_VIEW` 即可稳定拉起微店买家版 App（`com.koudai.weidian.buyer`）或 H5 落地页。
   - **路线 B 架构拐点**：若路线 B 采用 **微信小程序** 而非 Android App，自 2020 年 4 月起 `wx.navigateToMiniProgram` 已取消关联与数量限制，用户点击按钮即可合法直跳快团团/群接龙/微店小程序（前提是获取合法 `appId`/`path` 且不做成纯导流盒子）。

---

## 一、微信群消息捕获技术路径评估

### 1.1 Android `NotificationListenerService`（通知栏监听）

#### 官方机制与可提取字段
Android 原生提供 [`NotificationListenerService`](https://developer.android.com/reference/android/service/notification/NotificationListenerService)，应用声明 `BIND_NOTIFICATION_LISTENER_SERVICE` 并经用户在系统「通知使用权」手动授权后，可在 `onNotificationPosted(StatusBarNotification sbn)` 回调中读取系统状态栏通知。根据 [`Notification`](https://developer.android.com/reference/android/app/Notification) 官方文档，可从 `sbn.notification.extras`（`Bundle`）获取的核心字段如下：

| 字段 / 属性 | Android API 常量 | 微信（`com.tencent.mm`）实际表现与局限 |
|---|---|---|
| 来源包名 | `sbn.packageName` | 微信固定为 `com.tencent.mm`；微店买家版为 `com.koudai.weidian.buyer`。 |
| 投递时间戳 | `sbn.postTime` | 毫秒级精确时间，适合作为相对时间解析（如“今晚8点”）的基准锚点。 |
| 通知标题 | `Notification.EXTRA_TITLE` | 微信群聊中通常为**群聊名称**（私聊为好友昵称；服务通知为「服务通知」或对应服务主体）。 |
| 通知正文 | `Notification.EXTRA_TEXT` | 群聊中通常为 `发言人昵称: 消息正文`（或含未读条数前缀如 `[2条] 昵称: ...`）。长消息可能被截断。 |
| 长文本 / 多行 | `EXTRA_BIG_TEXT` / `EXTRA_TEXT_LINES` | 部分多条聚合通知或展开态文本会落在 `EXTRA_BIG_TEXT` 或 `EXTRA_TEXT_LINES`，需做兼容回退读取。 |
| 会话消息结构 | `EXTRA_CONVERSATION_TITLE` / `EXTRA_MESSAGES` | 仅当发信 App 使用 `Notification.MessagingStyle` 时填充；微信在不同版本及国产 ROM 上样式存在差异，不能假设必然存在，应以 `EXTRA_TITLE` + `EXTRA_TEXT` 为主。 |

#### 微信特定业务场景的真实表现
1. **「消息免打扰」与 `@所有人` / 团长精准放行（路线 A 的核心技巧）**：
   - 当微信群开启「消息免打扰」后，普通群聊消息**不会**生成 Android 系统状态栏通知，`NotificationListenerService` 完全无法感知。
   - 但微信已将「消息免打扰」升级为**精细化通知管理（“以下消息仍通知”）**：在开启免打扰的同时，用户可独立开启 **`@我`、`@所有人`、`群公告`**，并可设置最多 **4 位「关注的群成员」**（官方规则支持每群关注最多 4 人）。
   - **实操价值**：把校园团餐群和面包群全部设为「消息免打扰」，同时保留 `@所有人` 提醒，并把群主/团长/店主加入「关注的群成员」。这样日常水群完全静音，而团长一发开团消息或 `@所有人`，微信必定投递 Android 系统通知，`NotificationListenerService` 即可**高信噪比、近零漏报地自动捕获**。
2. **小程序卡片与图片消息的硬天花板**：
   - 当团长在群内发送**快团团 / 群接龙小程序卡片**时，Android 通知栏仅能看到纯文本摘要（典型格式为 `团长昵称: [小程序] <卡片标题>`）。**通知 Bundle 中绝对不包含小程序的 `appId`、`path`、团购 ID 或任何可点击的外部 URL**。
   - 当团长发送**开团海报/菜单图片**时，通知栏仅显示 `团长昵称: [图片]`，无法获取图片文件或文字。
   - 当团长发送**文字接龙**（如 `#接龙 ... 今晚20:00截单`）或附带 H5 链接（如微店链接 `https://weidian.com/...`）时，通知栏可直接拿到文字正文（若消息过长存在截断风险）。
3. **微信「服务通知」的副产品价值**：
   - 用户在快团团、群接龙小程序内主动点击「开团提醒 / 订阅消息」后，微信会通过内置的「服务通知」频道下发系统通知（包名仍为 `com.tencent.mm`）。若用户未关闭服务通知推送，这类开团提醒同样能被 `NotificationListenerService` 捕获。

#### Android 13/14/15 受限设置（Restricted Settings）与保活
- 自 **Android 13** 起（延续至 Android 14/15），Google 引入 **Restricted Settings（受限设置）** 安全机制（见 [Android 帮助：允许受限设置](https://support.google.com/android/answer/12623953)）：通过非商店渠道直接侧载安装（非 session-based 安装器）的 APK，在尝试开启 `NotificationListenerService` 或 `AccessibilityService` 时会被系统置灰拦截。
  - **个人自用（路线 A）绕过成本极低**：通过 `adb install` 安装可直接豁免；即使直接传 APK 安装，也只需先点击一次触发拦截，再进入「设置 -> 应用信息 -> 右上角三点 -> 允许受限设置」验证指纹即可一次性解锁。
  - **公开发布（路线 B）影响极大**：普通同学侧载 APK 遇到“为了您的安全，此设置目前不可用”的强警告弹窗，绝大多数会直接放弃安装；且华为/小米/OPPO/vivo 等国产 ROM 对后台常驻服务查杀严格，个人开发者难以维护全机型保活。

#### 封号与合规评估
- **微信封号风险**：**极低 / 接近于零**。`NotificationListenerService` 仅读取 Android 系统通知管理器公开分发的通知摘要，不注入微信进程、不读取微信本地数据库、不模拟点击操作、不触碰微信网络协议。
- **应用商店与隐私合规（路线 B 致命短板）**：监听 `com.tencent.mm` 相当于具备读取用户全部微信通知的能力，依据《中华人民共和国个人信息保护法》“最小必要”原则及国内主流应用商店隐私审核规范，面向大众上架的通用消费类 App 申请 `BIND_NOTIFICATION_LISTENER_SERVICE` 读取第三方聊天软件内容**极难过审**。

---

### 1.2 Android Share Sheet（`ACTION_SEND`）与截图 OCR + 剪贴板（半自动捕获）

#### 官方机制与微信分享行为事实
- Android 应用可通过在 `AndroidManifest.xml` 中注册 `Intent.ACTION_SEND` / `Intent.ACTION_SEND_MULTIPLE` 成为系统分享面板（Share Sheet）的目标应用（见 [Android Developers: Receive simple data from other apps](https://developer.android.com/training/sharing/receive)）。
- **关键局限（微信生态封闭性）**：
  - 微信聊天界面的**小程序卡片**与**单条聊天消息**不支持直接调用 Android 系统 Share Sheet 转发给外部第三方 App（卡片仅能在微信内部转发好友/群，或进入小程序右上角点击「复制链接」获得 `#小程序://...` 短链）。
  - 只有在系统相册查看已保存图片/截屏时，或使用微信内置浏览器「在默认浏览器打开」H5 链接时，才能顺畅通过 Android 系统分享面板（`ACTION_SEND`）把**图片**或 **URL 文本**一键送入自研 App。
- **剪贴板读取限制（Android 10+ / 12+）**：
  - 自 Android 10 起，应用处于后台无焦点时**禁止读取系统剪贴板**；自 Android 12 起，每次读取剪贴板系统会弹出底部 Toast 提示“XX 正在读取您的剪贴板”（见 [Android Developers: Privacy changes in Android 10](https://developer.android.com/about/versions/10/privacy/changes) 与 [Android 12 Clipboard access notifications](https://developer.android.com/about/versions/12/behavior-changes-all#clipboard-access-notifications)）。
  - 因此正确交互应为：用户在微信内复制接龙文案/链接后，切回自研 App（获得前台焦点）并点击「粘贴导入」或仅在剪贴板内容变化且前台可见时弹窗确认导入。

#### 截图监听 + 端侧离线 OCR（低成本且体验顺滑）
- **零侵入触发方式**：
  1. **系统截屏后点「分享」**：几乎所有国产 Android ROM 截屏后右下角均悬浮“分享”按钮，点击即可通过 `ACTION_SEND` 直接送入自研 App 解析，**无需申请任何相册常驻权限**，路线 A / 路线 B 均完全合规。
  2. **相册新截屏感知（可选增强，适合路线 A）**：申请 `READ_MEDIA_IMAGES` 权限，在 App 回到前台或轻量监听 `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` 时检测 `Screenshots` 目录最新截图，提示“检测到新开团截图，是否一键解析入库？”（注：Android 14 的 `Activity.ScreenCaptureCallback` 仅检测对*本应用自身界面*的截屏，不能用于检测在微信里的截屏）。
- **零服务器成本端侧 OCR**：
  - **Google ML Kit Text Recognition v2 中文离线打包版**（`com.google.mlkit:text-recognition-chinese`，见 [ML Kit Android 官方文档](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)）：选择 Bundled 依赖会将中英文模型直接打包进 APK（增加数 MB 体积），**完全离线运行、免费、不依赖 Google Play 服务**，天然兼容国内无 GMS 的 Android 手机。
  - 备选：**PaddleOCR**（Apache 2.0 开源，端侧推理，对中文复杂排版和海报艺术字精度更高）。

---

### 1.3 Android `AccessibilityService`（无障碍服务）

- **官方定位与商店政策**：
  - [`AccessibilityService`](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService) 允许读取屏幕上任意应用的视图树（`AccessibilityNodeInfo`）并模拟点击/滑动。
  - **Google Play 严厉限制**：根据 [Google Play AccessibilityService API 政策](https://support.google.com/googleplay/android-developer/answer/10964491)，仅真正服务残障人士的工具可设置 `isAccessibilityTool="true"`；非残障工具必须在 Play Console 单独提交声明与演示视频、在应用内做显著隐私披露与明确授权，且**严禁用于自主规划/执行自动化操作**。国内各大安卓应用商店同样将无障碍服务列为最高危权限，非明确合规场景直接拒审。
- **微信侧风控与工程脆弱性**：
  - 微信 Android 客户端长期对视图 ID 进行混淆且随版本迭代频繁变动，基于节点树的解析脚本维护成本极高。
  - 若使用无障碍服务自动在微信前台翻群、点击小程序卡片、抓取文本，不仅会抢占用户手机屏幕、耗电发热，还极易被微信安全风控识别为“外挂/自动化模拟点击”。
- **结论**：**路线 B 明确否决**；路线 A 在已有 `NotificationListenerService + 截图 OCR` 组合下**强烈不建议使用**。

---

### 1.4 微信非官方协议 / Hook / 外挂机器人（封号与合规红线）

- **官方协议红线**：
  - 根据 [《腾讯微信软件许可及服务协议》](https://weixin.qq.com/cgi-bin/readtemplate?lang=zh_CN&t=weixin_agreement&s=default) 及微信安全中心发布的《微信个人账号使用规范》：
    - 严禁使用未经腾讯开发、授权的第三方软件、插件、外挂或非官方客户端（包括但不限于 iPad 协议逆向登录、Wechaty 非官方 Puppet、PC 微信内存 Hook、Android Xposed/LSPosed 插件、多开修改版客户端及自动化群控脚本）登录或操作微信。
    - 违规后果包括警告、限制功能（封禁群聊/限制登录）、**临时封号乃至永久封号**。
- **企业微信（WeCom）能否作为替代？**
  - 企业微信提供合法的自建应用回调与群机器人 Webhook，但**前提是商家/团长愿意把群建在企业微信内部**，且个人自建企业微信群机器人仅支持被动推送或 `@机器人` 触发，无法读取外部普通个人微信群消息。校园团餐与线上面包店绝大多数仍在个人微信生态内，此路不通。
- **结论**：非官方协议/Hook 在**路线 A（主力微信封号损失不可承受）** 与 **路线 B（违法违规与集体封号连带责任）** 中均为**绝对禁区**。

---

## 二、微信朋友圈开团信息捕获分析（仅发朋友圈不开群的面包店）

### 2.1 为什么不存在安全的全自动捕获方案？
1. **无官方 API**：微信开放平台与公众平台从未向个人或第三方开放读取好友朋友圈动态的接口。
2. **无系统通知触发**：好友发布新朋友圈时，微信客户端仅在 App 内「发现」Tab 展示红点/头像角标（见微信「设置 -> 隐私 -> 朋友圈更新提醒」），**不会**向 Android 状态栏发送系统通知（Android 通知栏仅会在他人评论/点赞/提及*你本人*的朋友圈互动时才可能产生提示）。因此 `NotificationListenerService` 对面包店的新朋友圈动态**完全盲区**。
3. **绕道抓屏/Hook 均踩红线**：定时用无障碍模拟刷朋友圈或用非官方协议拉取朋友圈 Timeline，前者侵入性强且极易触发异常行为风控，后者直接违反微信用户协议导致封号。

### 2.2 两条低风险可行路径（建议组合使用）

| 路径 | 机制说明 | 覆盖场景 | 封号/合规风险 | 推荐度 |
|---|---|---|---|---|
| **路径 1：绕过朋友圈，直连下单平台侧订阅（自动）** | 仅发朋友圈的面包店，实际下单仍落在 **微店 / 快团团 / 群接龙**。<br>1. **微店**：在微店买家版 App（`com.koudai.weidian.buyer`）关注面包店并开启「上新提醒 / 开售提醒」，上新或定时开拍前微店 App 会下发原生 Android 推送通知 -> 被 `NotificationListenerService` 自动捕获。<br>2. **快团团 / 群接龙**：在小程序内关注该面包店团长并订阅「开团提醒」，开团时微信「服务通知」下发系统通知 -> 被 `NotificationListenerService` 自动捕获。 | 实际开团/上新/开拍时刻的自动入库与提醒（覆盖大部分真实下单节点）。 | **极低**（纯 OS 公开通知回调，不碰朋友圈）。 | **路线 A 强烈推荐** |
| **路径 2：刷朋友圈时一键截屏 + 离线 OCR（半自动）** | 针对“提前几天只在朋友圈发文字/海报预告排期（此时商品尚未在微店/快团团上架）”的场景：用户刷到后随手截屏 -> 点击悬浮“分享”送入工具（或回到工具自动识别最新截图）-> 端侧离线 OCR + 时间解析 -> 生成“周四晚 20:00 微店抢购”提醒。 | 提前预告排期、纯图片菜单、手工接龙规则。 | **零**（用户主动提交单张图片）。 | **路线 A / B 均推荐** |

---

## 三、中文自然语言时间解析方案（近零成本约束）

校园团餐与面包开团文本通常包含密集的口语化相对时间与多阶段时间点（例如：“`@所有人 今晚8点截单，明天中午12:15西门取餐`”、“`本周五晚20:00微店上新，4.18发货`”）。结合“单人低成本 + 离线可用”约束，推荐**两级混合解析流水线**：

1. **基准锚点确立**：
   - 来自通知栏的文本：以 `StatusBarNotification.postTime` 作为 `anchor_time`。
   - 来自截图 OCR 的文本：优先取截图 EXIF/MediaStore `DATE_TAKEN`，若图片内包含微信聊天时间条或朋友圈发布时间（如“昨天 18:30”“2小时前”），先反推消息基准时间。
2. **L1 离线规则引擎（零成本、毫秒级，覆盖 ~70%-80% 通知）**：
   - 正则 + 中文时间词典解析绝对日期（`4.15`、`4月15日`、`19:30`）与相对日期（`今早/今晚/明早/后天/本周五/下周二`），结合触发词分类为三类标准事件槽位：
     - `open_at`（开团 / 开拍 / 上新 / 准点抢）
     - `cutoff_at`（截单 / 截止 / 结束）
     - `pickup_at`（取餐 / 自提 / 到货 / 发货）
3. **L2 端侧 OCR + 低成本轻量 LLM 兜底（仅对复杂海报/低置信度文本触发）**：
   - 先用本地离线 OCR（Google ML Kit `com.google.mlkit:text-recognition-chinese`）把海报转为纯文本（避免直接传多模态大图产生高昂 Token 成本）。
   - 仅当 L1 规则置信度低或属于复杂海报文本时，调用极低单价文本模型（或由路线 A 开发者自配免费额度/个人 API Key）提取结构化 JSON（商家名、平台、三个时间点、取餐地点、核心品项）。单次纯文本抽取仅消耗数百 Token，单人月度成本趋近于 **¥0**。
4. **人工快速确认 + 系统级提醒落盘**：
   - 自动抽取结果弹出轻量确认卡片（支持一键修改时间），确认后写入 Android 原生提醒通道（`CalendarContract` 系统日历日程或 `AlarmManager` 精准闹钟），确保不被国产 ROM 杀后台漏提醒。

---

## 四、快团团 / 群接龙 / 微店的开放能力与跳转机制

### 4.1 三大平台官方开放 API 边界（买家侧聚合是否可行？）

| 平台 | 官方开放入口 | 授权模式与目标受众 | 能否直接通过官方 API 抓取任意商家开团/上新？ |
|---|---|---|---|
| **快团团**（拼多多旗下） | 拼多多开放平台（`open.pinduoduo.com`），团长专属 OAuth 授权入口：`https://oauth.pinduoduo.com/authorize/ktt` | **OAuth 2.0 团长/帮卖/ERP 授权**（一团长一授权），支持订单、商品、售后及 PMC 消息推送。 | **不能**。无面向买家侧的公开查询/订阅接口；必须由每个团长逐一扫码授权才可读其数据。 |
| **群接龙** | 群接龙官方平台与帮助中心（`qunjielong.com`） | 面向**团长/商家**的社群团购与活动管理工具，提供团长后台活动路径复制、微信订阅消息推送与企业级对接。 | **不能**。无面向第三方买家聚合的公开开团抓取 API。 |
| **微店** | 微店开放平台（`open.weidian.com`），统一网关 `https://api.weidian.com/router` | **OAuth 2.0 卖家授权**（一店一授权，HMAC-SHA256 签名），提供店铺商品管理及商品上架 SPI/Webhook 推送。 | **不能**。仅在每个面包店店主主动为你的应用完成 OAuth 授权后才能接收其上新 Webhook；无公开买家聚合 API。 |

> **事实小结**：三家平台的开放平台均定位为 **B 端商家/团长工具生态**，而非 C 端买家聚合生态。除非在路线 B 中发展出足够规模后邀请校内团餐团长主动入驻授权，否则 V1 阶段不能指望官方 API 自动拉取全校开团信息。

---

### 4.2 外部 Android App 跳回微信小程序（快团团 / 群接龙）的官方机制与硬限制

根据微信开放平台与微信小程序官方文档，从**外部 Android App 或浏览器**拉起微信小程序共有 4 种官方通道，但其限制对本场景影响极大：

| 跳转机制 | 官方格式与文档 | 核心限制与实测可行性 | 对本项目的实际结论 |
|---|---|---|---|
| **1. App 拉起小程序**（`WXLaunchMiniProgram`） | 微信 Android OpenSDK，传入 `userName`（`gh_` 原始 ID）与 `path`。<br>[官方文档](https://developers.weixin.qq.com/doc/oplatform/Mobile_App/Launching_a_Mini_Program/Launching_a_Mini_Program.html) | **必须关联绑定**：发起拉起的移动 App 与目标小程序必须在微信开放平台完成关联绑定，且非同主体绑定配额极少并需对方主体同意。 | **不可用于快团团/群接龙**。个人开发者不可能拿到拼多多/群接龙的开放平台跨主体绑定授权。 |
| **2. 明文 URL Scheme** | `weixin://dl/business/?appid=*APPID*&path=*PATH*&query=*QUERY*`<br>[官方文档](https://developers.weixin.qq.com/miniprogram/dev/framework/open-ability/url-scheme.html) | ① 仅对**非个人主体**小程序开放；<br>② **必须在目标小程序 MP 后台预先声明允许的 `path` 白名单**（`账号设置 -> 基本设置 -> 隐私与安全 -> 明文Scheme拉起此小程序`）；<br>③ Android 端常需通过 H5 中转页触发。 | **高度受限**。除非快团团/群接龙官方已在后台主动把团购详情页/首页放进明文 Scheme 白名单，否则自行拼接将被微信拦截。 |
| **3. 加密 URL Scheme / URL Link** | `weixin://dl/business/?t=*` / `https://wxaurl.cn/*`<br>[URL Link 官方文档](https://developers.weixin.qq.com/miniprogram/dev/framework/open-ability/url-link.html) | ① **必须由目标小程序自己的服务端**调用 `generatescheme` / `generate_urllink` 生成；<br>② **最长有效期 30 天**（不支持永久有效）；<br>③ **微信外“一人一链”**：外部浏览器/App 点击拉起后绑定首个用户，其他人不可复用同一链接（适合路线 A 单人用，**路线 B 多人共享同一 URL Link 会失效**）。 | **有条件可用**。若商家/平台本身发出了 `https://wxaurl.cn/...` 或 `ktt.pinduoduo.com` H5 跳转外链，路线 A 可直接 `Intent.ACTION_VIEW` 打开拉起；但路线 B 不能把一条 URL Link 分发给全校同学点。 |
| **4. Short Link（短链）** | `#小程序://快团团/xxx`<br>[Short Link 官方文档](https://developers.weixin.qq.com/miniprogram/dev/framework/open-ability/short-link.html) | 微信内点小程序右上角「复制链接」通常得到此格式。但官方文档明确其**仅用于微信生态内部（聊天/朋友圈）点击拉起**，不属于 Android 标准可解析 URI Scheme，外部 App 无法直接通过 `Intent` 打开具体页面。 | **仅能半自动辅助**：外部 App 可一键将 `#小程序://...` 复制到剪贴板并拉起微信，由用户粘贴至「文件传输助手」或任意聊天点击直达。 |

#### 路线 B 的破局点：用「微信小程序」替代「Android App」实现合法跳转
根据微信小程序官方接口 [`wx.navigateToMiniProgram`](https://developers.weixin.qq.com/miniprogram/dev/api/navigate/wx.navigateToMiniProgram.html) 文档（2020 年 4 月规则升级后）：
- **取消关联限制**：不同主体小程序之间互跳，**不再要求关联同一公众号或同主体**。
- **取消数量限制**：不再限制 `app.json` 最多声明 10 个目标 `appId`，可直接传入目标小程序的 `appId` 和可选 `path` 进行跳转。
- **保留的合规约束**：① 必须由用户主动点击按钮触发；② 微信统一弹出「即将打开“XX”小程序」二次确认弹窗；③ 必须遵守《微信小程序平台运营规范》，**禁止做成纯“小程序盒子 / 导流导航站”**，必须承载实质工具内容（如校内团餐时间表、截单倒计时、自提备忘）。
- **结论**：若路线 B 选择以**微信小程序**作为载体，跳往快团团、群接龙、微店小程序的技术障碍将大幅消除（只需收集对应小程序 `appId` 与商家主页/具体团购页 `path`，或直接跳目标小程序首页）。

---

### 4.3 微店 App 的开放链接与跳转（三者中最友好）

与封闭在微信内的快团团/群接龙不同，微店拥有独立的 Web 域与原生 Android 客户端，外部跳转链路最稳定：
- **标准公开 URL 结构**：
  - 店铺首页：`https://weidian.com/?userid=<shopId>`
  - 商品详情页：`https://weidian.com/item.html?itemID=<itemId>`
  - 特点：**长期有效**、**无“一人一链”限制**、**无需商家 OAuth 授权**。
- **Android 端跳转实操**：
  - 外部 Android App 直接通过 `Intent(Intent.ACTION_VIEW, Uri.parse(url))` 打开上述 `https://weidian.com/...` 链接，若用户手机已安装微店买家版（`com.koudai.weidian.buyer`）且命中系统 App Links，或通过 H5 落地页顶部“打开微店 App”触发微店原生 URL Scheme，均可直接进入对应面包店店铺或商品详情页下单。
  - 同时，微店也提供微店微信小程序，因此路线 B 若走微信小程序载体也可通过 `wx.navigateToMiniProgram` 覆盖。

---

## 五、路线 A vs 路线 B 综合可行性对比矩阵

| 评估维度 | 路线 A：Android 个人自用工具（不公开发布） | 路线 B：面向校内同学公开发布 |
|---|---|---|
| **微信群开团捕获** | **高可行（推荐）**：`NotificationListenerService` + 微信群「免打扰 + 保留 `@所有人` + 关注团长（≤4人）」精准捕抓文本与小程序卡片标题；不足之处用「截图分享 + 离线 OCR」补全。 | **Android 通知监听不可行（高拒审/高流失）**：国内商店隐私审核 + Android 13+ 侧载受限设置 + 国产 ROM 杀后台。<br>**可行替代**：转为「用户主动提交截图/链接 + 校内众包共享开团日历」或「邀请校内团餐团长直接同步开团信息」。 |
| **朋友圈面包店捕获** | **中高可行（绕道 + 半自动）**：① 关注微店 App 店铺开“上新提醒” + 关注快团团/群接龙开“服务通知”，经 `NotificationListenerService` 自动捕获；② 预告排期海报随手截屏分享 -> 端侧 OCR 入库。 | **中可行（半自动 + 众包）**：纯半自动截屏/贴图 OCR 入库；因为全校同学关注的面包店高度重叠，采用“一人截图解析、全校订阅日程”的 UGC 众包模式即可大幅摊薄个人操作成本。 |
| **中文时间解析** | **高可行（近零成本）**：`postTime` 锚点 + 离线正则规则引擎（L1） + 端侧 ML Kit 中文 OCR（离线免费） + 个人免费额度 LLM 兜底（L2） + 写入系统日历/闹钟。 | **高可行（低成本）**：端侧或轻量化云函数解析；由于校内团餐/面包开团信息高度复用，**一次解析、多端共享**，API 成本极低。 |
| **跳回快团团 / 群接龙** | **中低（受微信外链限制）**：① 有 `wxaurl.cn` / H5 外链时直接拉起；② 有 `#小程序://...` 时“一键复制 + 唤起微信”；③ 仅从通知栏抓到标题时只能到点一键唤起微信进群/最近小程序。无法用 `WXLaunchMiniProgram` 直跳。 | **若做 Android App：低**（外部 URL Link“一人一链”导致无法多人共用同一链接，且无法 `WXLaunchMiniProgram`）。<br>**若做微信小程序：高**（`wx.navigateToMiniProgram` 无需关联、无数量限制，用户点击即可合法跳入目标小程序）。 |
| **跳回微店 App** | **高可行**：保存 `https://weidian.com/?userid=...` 或 `item.html?itemID=...`，`Intent.ACTION_VIEW` 稳定拉起微店 App 或 H5 落地页。 | **高可行**：Android App/H5 可直接用微店 Web 链接跳转；微信小程序可通过 `wx.navigateToMiniProgram` 跳微店小程序。 |
| **封号风险** | **极低 / 零**（严禁接入非官方协议、Hook 及无障碍模拟操作微信）。 | **极低 / 零**（完全不触碰用户个人微信客户端）。 |
| **上架与法规合规门槛** | **极低**：纯单机自用不联网公开发布，免应用商店审核与工信部 APP 备案；Android 13+ 受限设置通过 `adb install` 或手工允许一次即可。 | **中高（硬门槛）**：依据工信部《关于开展移动互联网应用程序备案工作的通知》（工信部信管〔2023〕105号），**面向中国大陆联网提供服务的 Android App 或微信小程序均须先完成 ICP 备案**（个人开发者可备案，但严禁涉及前置审批及敏感社交/隐私越界类目，管局审核周期约 1~20 个工作日）。 |

---

## 六、对后续架构与原型验证的建议

1. **明确产品路线优先级（先 A 后 B，形态不要强行统一）**：
   - **路线 A（个人自用 MVP）**：最适合做 **轻量原生 Android App**（Kotlin + `NotificationListenerService` + `ACTION_SEND` 截屏接收 + Bundled ML Kit 中文 OCR + 规则/LLM 时间抽取 + `CalendarContract`/闹钟提醒）。
   - **路线 B（校内公开发布）**：**切忌直接把路线 A 的 Android 通知监听 APK 打包发给同学**。若走向公开发布，应切换为 **「微信小程序 + 极简云端（如微信云开发/Cloudflare/免费额度）+ 截图 OCR & 校内众包日历」** 架构——既彻底规避 Android 13+ 受限设置、ROM 保活与隐私拒审问题，又能合法使用 `wx.navigateToMiniProgram` 解决快团团/群接龙跳转难题，并满足零维护多端覆盖（顺带天然兼容校内 iOS 同学）。
2. **路线 A 原型验证（下一步建议实测项）**：
   - 在主力机上跑一个极简 `NotificationListenerService` 探针，实录一周真实的**校园团餐群（含 `@所有人`、小程序卡片、接龙文本）、微店上新通知、微信服务通知**的原始 `StatusBarNotification` Bundle（`EXTRA_TITLE`、`EXTRA_TEXT`、`EXTRA_BIG_TEXT`、`tag`），确认真实截断长度与字段格式，再定型 L1 时间解析正则与去重规则。
   - 实测快团团与群接龙常用团购页是否已被其官方加入**明文 URL Scheme 白名单**，以及从群内点开小程序复制出的实际链接格式（确认是 `#小程序://...` 还是 `https://wxaurl.cn/...`），明确最终跳转降级策略。

---

## 七、主要一手参考来源

1. **Android Developers — `NotificationListenerService` API Reference**：  
   https://developer.android.com/reference/android/service/notification/NotificationListenerService
2. **Android Developers — `Notification` Extras Constants**：  
   https://developer.android.com/reference/android/app/Notification
3. **Android Developers — Receive simple data from other apps (`ACTION_SEND` / Share Sheet)**：  
   https://developer.android.com/training/sharing/receive
4. **Android Developers — Privacy changes in Android 10 (Clipboard background restriction)**：  
   https://developer.android.com/about/versions/10/privacy/changes
5. **Android Developers — Behavior changes: all apps (Android 12 Clipboard access notifications)**：  
   https://developer.android.com/about/versions/12/behavior-changes-all
6. **Google Android Help — Allow restricted settings (Android 13+ Sideloaded Apps)**：  
   https://support.google.com/android/answer/12623953
7. **Android Developers — `AccessibilityService` API Reference**：  
   https://developer.android.com/reference/android/accessibilityservice/AccessibilityService
8. **Google Play Console Help — Use of the AccessibilityService API Policy**：  
   https://support.google.com/googleplay/android-developer/answer/10964491
9. **Google ML Kit — Recognize text in images with ML Kit on Android (v2 Bundled Chinese Model)**：  
   https://developers.google.com/ml-kit/vision/text-recognition/v2/android
10. **腾讯微信 — 《腾讯微信软件许可及服务协议》**：  
    https://weixin.qq.com/cgi-bin/readtemplate?lang=zh_CN&t=weixin_agreement&s=default
11. **微信开放文档 — 移动应用拉起小程序功能（`WXLaunchMiniProgram`）**：  
    https://developers.weixin.qq.com/doc/oplatform/Mobile_App/Launching_a_Mini_Program/Launching_a_Mini_Program.html
12. **微信开放文档 — 获取 URL Scheme（含加密与明文 URL Scheme 规范）**：  
    https://developers.weixin.qq.com/miniprogram/dev/framework/open-ability/url-scheme.html
13. **微信开放文档 — 获取 URL Link（有效期与一人一链限制）**：  
    https://developers.weixin.qq.com/miniprogram/dev/framework/open-ability/url-link.html
14. **微信开放文档 — 获取 Short Link**：  
    https://developers.weixin.qq.com/miniprogram/dev/framework/open-ability/short-link.html
15. **微信开放文档 — 小程序互跳 `wx.navigateToMiniProgram`**：  
    https://developers.weixin.qq.com/miniprogram/dev/api/navigate/wx.navigateToMiniProgram.html
16. **拼多多开放平台（快团团团长 OAuth 授权体系）**：  
    https://open.pinduoduo.com/
17. **群接龙官方平台**：  
    https://www.qunjielong.com/
18. **微店开放平台（卖家 OAuth 2.0 授权体系）**：  
    https://open.weidian.com/
19. **工业和信息化部 — 《关于开展移动互联网应用程序备案工作的通知》（工信部信管〔2023〕105号）与全国 ICP/APP 备案管理系统**：  
    https://beian.miit.gov.cn/
