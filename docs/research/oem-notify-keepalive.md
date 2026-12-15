# 国产 Android 机型通知监听保活与权限引导实践调研

- **关联 Issue**：`Choco-emmm/jinchi#288`（父地图 `#287`，下游阻塞 `#290`）
- **调研范围**：小米 HyperOS / MIUI、华为 HarmonyOS / EMUI（附荣耀 MagicOS）、OPPO ColorOS（含一加 / realme）、vivo OriginOS / Funtouch OS（含 iQOO）；Android 13–15 官方权限与前台服务规范；业界开源通知监听类 Android App 的实操引导模式。
- **代码仓基线**（经检查当前 `master`）：
  - `minSdk = 29`（Android 10，见 `app/version.properties`），`compileSdk = targetSdk = 35`（Android 15，见 `app/build.gradle.kts`）。
  - 分发方式：自建静态站 APK 侧载 + 端内 `FileProvider` / `REQUEST_INSTALL_PACKAGES` 更新（`https://jinchi.choconote.cn/latest.json`，见 `app/src/main/AndroidManifest.xml`），**无官方应用商店分发**。
  - 现有通知监听与保活实现位于 `app/src/main/java/com/campuseats/notify/`、`app/src/main/java/com/campuseats/core/BatteryOptimizationPort.kt`、`app/src/main/java/com/campuseats/reminder/ReminderReceivers.kt` 与 `app/src/main/java/com/campuseats/ui/settings/NotificationHealthBanner.kt`。

---

## 核心结论摘要

1. **Android 13–15 侧载「受限设置（Restricted Settings / ECM）」是大众冷启动的头号断点**：因为本项目走官网/端内 APK 侧载而非官方应用商店安装，Android 13+ 系统（HyperOS、ColorOS 13–15、OriginOS 3–5、MagicOS 7–9 等）默认灰锁「通知使用权」开关。系统要求用户**先点一次被拦弹窗，再去「应用信息页 → 允许受限设置」解锁**，返回后才能打开开关。冷启动引导必须把它当作一级必经分支，不能假设一次跳转即可授权。
2. **厂商私有自启动/省电 Intent 持续收紧，必须坚持“标准 API 优先 + 品牌候选链 + 兜底应用详情页 + 品牌中文路径文案”**：小米 `PowerKeeper`、华为/荣耀 `systemmanager`、ColorOS `com.oplus.*`（`oplus.permission.OPLUS_COMPONENT_SAFE`）、vivo `com.vivo.abe` 的内部 Activity 在 Android 12–15 上频繁改名或抛 `SecurityException`。代码层应先走标准系统 Intent，再按品牌遍历候选组件并捕获 `SecurityException | ActivityNotFoundException`，失败时稳定降级到 `ACTION_APPLICATION_DETAILS_SETTINGS`，配合命中品牌的 2–3 行中文点选路径。
3. **当前代码仓存在 4 处与一线实践脱节的实现缺口（可直接作为后续改造清单）**：
   - **伪常驻保活**：`AndroidKeepAlivePort.kt` 仅调用普通 `NotificationManager.notify(..., setOngoing(true))`，**并非 Foreground Service（未调用 `startForeground()`）**；它既不提升进程 OOM 优先级，在 Android 14+ 还可被用户直接划掉，但 UI 文案仍向用户承诺“保持后台监听”。
   - **通知权限查询与跳转过旧**：`AndroidNotificationGateway.kt` 仍解析非公开 `Settings.Secure("enabled_notification_listeners")` 字符串，未用 API 27+ 官方 `NotificationManager.isNotificationListenerAccessGranted(ComponentName)`；跳转也未优先尝试 API 30+ `ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS` 及 `:settings:fragment_args_key` 列表高亮提示。
   - **电池优化二次跳转闪退与状态回检竞态**：`AndroidBatteryOptimizationPort.kt` 在已豁免状态下点击「调整电池设置」仍调用 `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`，在原生/MIUI/ColorOS 上会静默秒 `finish()`；且未处理 MIUI（Android 11+）/ HyperOS 1.0 返回后约 1000 ms 的状态延迟。
   - **开机/更新未顺手重绑**：`BootCompletedReceiver` 仅重排闹钟，未在已授权时顺手调用一次轻量级 `NotificationListenerService.requestRebind()`。
4. **合规纯本地监听的真实能力上限**：在不采用黑产保活（1 像素、无声音乐、双进程拉活）且严格遵守 `targetSdk = 35`（Android 14/15 FGS 规范）的前提下，国产 ROM **不存在“100% 永不被杀”的方案**（华为 PowerGenie、HyperOS 夜间深度清理、手动“一键清理/强制停止”均可能断连；HarmonyOS NEXT 5.0+ 则完全不运行 APK）。做满一次性引导（通知使用权 + 电池无限制 + 品牌自启动 + 最近任务加锁）后，日常亮屏与数小时息屏可达到“大众用户基本不用天天折腾”的可用基线；产品上必须把**断连自愈（`requestRebind`）+ 顶部状态灯提醒 + 截图/分享半自动补录**视为常驻容错层，而非承诺永不漏单。
5. **开源通知监听 App 的冷启动共识**：对照 `Gadgetbridge`、`KDE Connect`、`SmsForwarder`、`XXPermissions`、`AutoStarter` 与 `DontKillMyApp`，面向非极客大众最稳的引导结构是**「分步权限清单向导（而非设置页堆叠多张诊断卡）+ 仅在需要时触发展开 + 命中机型的受限设置解锁抽屉 + 返回前台自动回检 + 允许跳过降级到手动导入」**。

---

## 一、Android 13–15 通知监听与侧载「受限设置」官方机制

### 1.1 权限检测与系统跳转的标准 API

| 能力 | 推荐标准 API（`minSdk = 29` 可用性） | 说明与一手来源 |
|---|---|---|
| 检测通知使用权 | `NotificationManager.isNotificationListenerAccessGranted(ComponentName)`（API 27+） | Android 官方公开方法，精确校验到指定 `NotificationListenerService` 组件，替代解析隐藏字符串 `Settings.Secure.ENABLED_NOTIFICATION_LISTENERS`。[`NotificationManager` 文档](https://developer.android.com/reference/android/app/NotificationManager#isNotificationListenerAccessGranted(android.content.ComponentName))、[`XXPermissions` `BindNotificationListenerServicePermission.java`](https://github.com/getActivity/XXPermissions/blob/master/library/src/main/java/com/hjq/permissions/permission/special/BindNotificationListenerServicePermission.java) |
| 直达本应用通知使用权详情页 | `Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS` + `Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME`（API 30+ / Android 11+） | 一步直达本应用的开关页，省去用户在长列表里翻找应用；部分定制 ROM 未实现此 Action，必须 `try-catch` 降级到列表页。[`Settings` 文档](https://developer.android.com/reference/android/provider/Settings#ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)、[`XXPermissions`](https://github.com/getActivity/XXPermissions/blob/master/library/src/main/java/com/hjq/permissions/permission/special/BindNotificationListenerServicePermission.java) |
| 打开通知使用权列表并高亮定位 | `Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS`（API 22+）+ `:settings:fragment_args_key` / `:settings:show_fragment_args` | AOSP Settings 及多数接近原生的 ROM 支持传入 `pkg/serviceClassName` 自动滚动并高亮目标条目，不支持的 ROM 会安全忽略该 Extra。[`Gadgetbridge` `PermissionsUtils.java`](https://github.com/Freeyourgadget/Gadgetbridge/blob/master/app/src/main/java/nodomain/freeyourgadget/gadgetbridge/util/PermissionsUtils.java) |
| 查询电池优化白名单 | `PowerManager.isIgnoringBatteryOptimizations(packageName)`（API 23+） | 仅反映 AOSP Doze 白名单状态，**不等同于**小米 PowerKeeper / 华为启动管理 / ColorOS 耗电保护 / vivo 后台高耗电均已放行。[`PowerManager` 文档](https://developer.android.com/reference/android/os/PowerManager#isIgnoringBatteryOptimizations(java.lang.String)) |
| 申请 / 调整电池策略 | 未豁免时：`Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`；<br>**已豁免时**：优先 `android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL`（API 31+ / Android 12+）→ `Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` → `ACTION_APPLICATION_DETAILS_SETTINGS` | `XXPermissions` 实测确认：除 HyperOS 外，在 AOSP 原生与 MIUI 等系统上，**已授权后再次拉起 `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 会立刻 `finish()`，用户体感为“点按钮没反应”**。[`XXPermissions` `RequestIgnoreBatteryOptimizationsPermission.java`](https://github.com/getActivity/XXPermissions/blob/master/library/src/main/java/com/hjq/permissions/permission/special/RequestIgnoreBatteryOptimizationsPermission.java) |

### 1.2 侧载 APK 的「受限设置（Restricted Settings）」与 Android 15 ECM

1. **触发根因**：
   - 从 Android 13（API 33）起，系统将通过非官方商店（浏览器下载、聊天软件接收、文件管理器直接安装、自建静态站端内 `ACTION_VIEW` 安装 APK 等非受信任商店来源）安装的应用标记为受限来源，默认禁止其开启 **`NotificationListenerService`** 与 **`AccessibilityService`**（Android 15 进一步升级为 **Enhanced Confirmation Mode / ECM**，由系统服务 `android.app.ecm.EnhancedConfirmationManager` 统一管控，并覆盖到设备管理器、悬浮窗等更多高危权限）。[Android 13 行为变更 / Restricted Settings](https://developer.android.com/about/versions/13/behavior-changes-all)、[AOSP `EnhancedConfirmationManager`](https://android.googlesource.com/platform/packages/modules/Permission/+/refs/heads/main/PermissionController/src/com/android/permissioncontroller/ecm/)、[Android 15 CDD / ECM 说明](https://developer.android.com/about/versions/15/behavior-changes-all)
   - **对本项目的直接影响**：本项目通过静态站 APK 下载与端内 `REQUEST_INSTALL_PACKAGES` 更新分发，**所有 Android 13+ 设备首次安装都会命中受限设置**（第三方应用即使改用 `PackageInstaller` Session API，只要不具备系统级商店安装器权限与 `PACKAGE_SOURCE_STORE` 信任来源，仍会被判定为受限）。
2. **标准解锁链路（含关键前置坑）**：
   - **前置坑**：在原生 Android 13/14 及部分国产 ROM 上，**如果用户从未点击过灰色的「通知使用权」开关并触发一次「受限设置 / 出于安全考虑，此设置目前不可用」弹窗，应用信息页里根本不会出现「允许受限设置」入口**。
   - **完整 4 步**：
     1. 跳转系统「通知使用权」页，点击本应用灰色开关，看到系统拦截弹窗后点「确定」；
     2. 回到本应用，点击按钮跳转本应用的系统**应用信息页**（`Settings.ACTION_APPLICATION_DETAILS_SETTINGS`）；
     3. 找到并开启**「允许受限设置 / 允许受限制的设置」**（需验证锁屏密码/指纹）；
     4. 返回「通知使用权」页，重新打开开关（部分国产 ROM 还会弹出 5–10 秒危险权限倒计时确认）。
3. **各国产 ROM「允许受限设置」入口差异**：
   - **AOSP 原生 / 类原生**：应用信息页**右上角 `⋮`（三个点）→「允许受限设置」**。
   - **小米 HyperOS（Android 14/15）/ MIUI 14（Android 13）**：常见位于应用信息页**最底部直接展示「允许受限制的设置」开关**，部分版本位于右上角菜单或「应用权限」扩展项中；同时在勾选通知使用权时会触发 **10 秒安全警告倒计时**。
   - **OPPO ColorOS 13–15（含一加 / realme）**：位于应用信息页**右上角 `⋮` →「允许受限制的设置」**，部分机型在应用信息主列表直接展示。
   - **vivo OriginOS 3–5（含 iQOO）**：位于应用信息页主列表或**右上角菜单 →「允许受限制的设置 / 解除受限设置」**。
   - **华为 HarmonyOS 3 / 4**：基于 Android 12（API 31）兼容层，**通常不触发 Android 13+ AOSP 受限设置**（但仍受华为安全管家风险扫描提示与严格后台启动管控）；**荣耀 MagicOS 7/8/9** 基于 Android 13–15，**会触发**受限设置。
   - **华为 HarmonyOS NEXT（5.0+）**：纯血鸿蒙架构，**不支持安装和运行 Android APK**，不存在 `NotificationListenerService` 适配空间，需在官网下载页与 FAQ 明确声明不兼容。

### 1.3 Android 15 敏感通知打码（OTP Redaction）

Android 15（API 35）引入了面向 `NotificationListenerService` 的敏感通知保护：系统启发式识别出包含一次性验证码（OTP）的通知时，会对不持有 `RECEIVE_SENSITIVE_NOTIFICATIONS` 权限的第三方监听器自动隐藏正文（替换为类似 `Sensitive notification content hidden` 的占位文案）。[`RECEIVE_SENSITIVE_NOTIFICATIONS` API 文档](https://developer.android.com/reference/android/Manifest.permission#RECEIVE_SENSITIVE_NOTIFICATIONS)、[Android 15 安全与隐私变更](https://developer.android.com/about/versions/15/behavior-changes-all)

- 该权限保护级别为 `signature|role`，**普通第三方 App 无法申请**（仅限系统应用、手表伴侣角色等）。
- **对本应用影响评估**：校园团餐/面包开团通知属于普通微信群聊文本（非短信/登录 OTP），正常情况下**不会被误判为 OTP**；但如果某条通知恰好带 4–6 位纯数字取餐码且含“验证码/取件码”等敏感词特征，理论上可能触发打码。现有 `NotificationHealthStatus.needsVisibilityHint` 已能捕获空正文/异常正文信号，只需在排查文案中避免把偶发单条打码误判为全局权限失效。

---

## 二、国产四大主流 ROM 权限与保活实践（Intent、兼容性与常见坑）

> **重要工程原则**：以下所有厂商私有组件名（`ComponentName`）均来自开源维护库（`judemanutd/AutoStarter`、`getActivity/XXPermissions`、`urbandroid-team/dont-kill-my-app`）及一线开发者实测。因为国产 ROM 在大版本升级时会重命名包名（如 ColorOS `com.coloros.*` → `com.oplus.*`、荣耀 `com.huawei.*` → `com.hihonor.*`）或给 Activity 加上系统签名权限，**任何私有 Intent 必须先经 `packageManager.queryIntentActivities` 校验 + `try-catch(SecurityException | ActivityNotFoundException)`，失败后无缝降级到 `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`**。

### 2.1 四大品牌（含荣耀）核心对照总表

| 品牌与系统 | 识别字段（`Build.MANUFACTURER` / `BRAND`） | 最小化推荐跳转链（按优先级） | 实测高频坑与失败模式 | 无法靠代码自动完成、必须引导用户的操作 |
|---|---|---|---|---|
| **小米**<br>HyperOS 1–2 / MIUI 12–14<br>（含 Redmi / POCO） | `xiaomi` / `redmi` / `poco` | **通知使用权**：`ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS` → `ACTION_NOTIFICATION_LISTENER_SETTINGS`<br>**电池策略**：`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`（HyperOS 已授权仍可进；MIUI 需走应用详情）→ `ACTION_APPLICATION_DETAILS_SETTINGS`<br>**自启动候选**：`com.miui.securitycenter` / `com.miui.permcenter.autostart.AutoStartManagementActivity` → `ACTION_APPLICATION_DETAILS_SETTINGS` | 1. **PowerKeeper 独立于 AOSP Doze**：仅过 `IGNORE_BATTERY_OPTIMIZATIONS` 不一定把 MIUI/HyperOS 设为「无限制」；<br>2. **1000 ms 状态回检延迟**：MIUI（Android 11+）与 HyperOS 1.0 返回后立即查 `isIgnoringBatteryOptimizations()` 会误报 `false`（HyperOS 2.0 已修复至 200 ms 内，见 `XXPermissions` 实测）；<br>3. **菜单改名**：MIUI 叫「省电策略」，HyperOS 改叫「电量消耗」；<br>4. **10 秒危险权限倒计时** + Android 13+「允许受限制的设置」；<br>5. 私有 `HiddenAppsConfigActivity` / `AutoStartManagementActivity` 在部分 HyperOS 抛 `SecurityException`。 | 1. 应用信息页开启「允许受限制的设置」（侧载）；<br>2. 应用信息页开启「自启动」；<br>3. 「电量消耗 / 省电策略」选「无限制」；<br>4. 多任务页长按卡片「加锁」。 |
| **华为**<br>EMUI / HarmonyOS 2–4<br>（附**荣耀** MagicOS） | `huawei`（荣耀为 `honor`） | **通知使用权**：`ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS` → `ACTION_NOTIFICATION_LISTENER_SETTINGS`<br>**启动管理候选（华为）**：<br>① `com.huawei.systemmanager` / `.startupmgr.ui.StartupNormalAppListActivity`<br>② `com.huawei.systemmanager` / `.appcontrol.activity.StartupAppControlActivity`<br>③ `com.huawei.systemmanager` / `.optimize.process.ProtectActivity`<br>**（荣耀）**：将包名替换为 `com.hihonor.systemmanager` 同路径<br>**统一兜底**：`ACTION_APPLICATION_DETAILS_SETTINGS` | 1. **DontKillMyApp 排名第 1 严苛**：PowerGenie 会忽略 AOSP 电池白名单，按后台唤醒频率硬杀进程；<br>2. Android 12+ / HarmonyOS 4 / MagicOS 8+ 对 `StartupNormalAppListActivity` 校验签名权限（`USE_COMPONENT` / `START_MODULE_UI`），**直接跳转常抛 `SecurityException`**；<br>3. HarmonyOS 3/4（API 31）一般不触发 Android 13 受限设置，但荣耀 MagicOS 7–9 会触发；<br>4. **HarmonyOS NEXT（5.0+）不运行 APK**。 | 1. 「设置 → 电池 / 应用 → 应用启动管理」找到本应用，**关闭「自动管理」**，在弹窗中同时打开**允许自启动 + 允许关联启动 + 允许后台活动**；<br>2. 多任务页下拉卡片「加锁」。 |
| **OPPO**<br>ColorOS 11–15<br>（含一加 / realme） | `oppo` / `oneplus` / `realme` | **通知使用权**：`ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS` → `ACTION_NOTIFICATION_LISTENER_SETTINGS`<br>**自启动候选**：<br>① `com.oplus.safecenter` / `com.oplus.startupapp.view.StartupAppListActivity`<br>② `com.coloros.safecenter` / `.startupapp.StartupAppListActivity`<br>③ `com.coloros.safecenter` / `.permission.startup.StartupAppListActivity`<br>**耗电管理候选**：<br>① `com.oplus.battery` / `com.oplus.powermanager.fuelgaue.PowerControlActivity`<br>② `ACTION_VIEW_ADVANCED_POWER_USAGE_DETAIL`（API 31+）<br>**统一兜底**：`ACTION_APPLICATION_DETAILS_SETTINGS` | 1. **包名重构 + 签名拦截**：ColorOS 12+ 从 `com.coloros.*` 迁往 `com.oplus.*`，且对多数内部页强制校验系统级 `oplus.permission.OPLUS_COMPONENT_SAFE`，第三方直跳抛 `SecurityException`；<br>2. **息屏即速冻**：DontKillMyApp 记录 ColorOS 息屏后极快冻结未放行后台应用，导致 `NotificationListenerService` 静默收不到回调；<br>3. ColorOS 15 将 `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 改为不透明全屏页（`XXPermissions` 实测）；<br>4. Android 13–15 侧载命中「允许受限制的设置」，且老版本存在自启动应用数量上限（如 5 个）。 | 1. 应用信息页（或右上角 `⋮`）开启「允许受限制的设置」；<br>2. 「耗电管理」开启「允许完全后台行为 / 允许后台运行」；<br>3. 开启「应用自启动」；<br>4. 多任务页点右上角 `⋮` 选择「锁定」。 |
| **vivo**<br>OriginOS 3–5 / Funtouch OS<br>（含 iQOO） | `vivo` / `iqoo` | **通知使用权**：`ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS` → `ACTION_NOTIFICATION_LISTENER_SETTINGS`<br>**自启动候选**：<br>① `com.vivo.permissionmanager` / `.activity.BgStartUpManagerActivity`<br>② `com.iqoo.secure` / `.ui.phoneoptimize.BgStartUpManager`<br>③ `com.iqoo.secure` / `.ui.phoneoptimize.AddWhiteListActivity`<br>**后台高耗电候选**：<br>① `com.vivo.abe` / `com.vivo.applicationbehaviorengine.ui.ExcessivePowerManagerActivity`<br>② `ACTION_VIEW_ADVANCED_POWER_USAGE_DETAIL`（API 31+）<br>**统一兜底**：`ACTION_APPLICATION_DETAILS_SETTINGS` | 1. **“自启动”与“允许后台高耗电”分属两个独立开关**：只开自启动不开「允许后台高耗电」，夜间睡眠期间仍会被 `com.vivo.abe` 冻结；<br>2. `com.vivo.abe` 高耗电页在部分 OriginOS 新版本受签名权限保护会抛 `SecurityException`；<br>3. Android 13–15 侧载命中「允许受限制的设置」。 | 1. 应用信息页（或右上角菜单）开启「允许受限制的设置」；<br>2. 应用信息 →「耗电」选「允许后台高耗电」；<br>3. 权限管理开启「自启动」；<br>4. 多任务页下拉/菜单「加锁」。 |

### 2.2 实测共性高频坑（跨品牌）

1. **微信自身“不显示消息详情”导致的假失灵**：即使系统通知使用权和后台保活全绿，若用户未在微信内开启「我 → 设置 → 新消息通知 → 通知显示消息详情」，通知正文只会收到“你收到了一条消息”，无法提取开团信息。（本仓 `NotificationHealthStatus.needsVisibilityHint` 已覆盖此检测，值得保留并前置到引导验证环节。）
2. **用户手动“划掉卡片 / 强制停止（Force Stop）”后的语义不可逆**：在 Android 系统定义中，用户手动强制停止（`FLAG_STOPPED`）后，系统**不会**再向应用派发隐式广播，也会解绑 `NotificationListenerService`，直到用户再次手动点开 App；在小米/OPPO/华为/vivo 上，**未加锁时在多任务列表一键清理往往等价于强杀进程**。
3. **静默“已授权但未绑定（Zombie Listener）”现象**：系统设置中「通知使用权」开关显示开启，但进程被 OEM 清理重启后 `NotificationManagerService` 未及时重新绑定，表现为 `isPermissionGranted() == true` 但 `boundService == null`。打开 App 时若检测到此状态，应自动调用一次 `NotificationListenerService.requestRebind(component)`，无需等用户手动开关权限。

### 2.3 最小化安全跳转与回检工程模式

```kotlin
// 1. 通知使用权跳转优先级（API 30+ 详情页 -> 列表页+高亮 -> 应用详情页）
fun buildNotificationListenerIntents(context: Context, serviceClass: Class<*>): List<Intent> {
    val component = ComponentName(context, serviceClass).flattenToString()
    return buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            add(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                    putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }
        add(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                // AOSP Settings 高亮定位参数（不支持的 ROM 会安全忽略）
                putExtra(":settings:fragment_args_key", component)
                putExtra(":settings:show_fragment_args", Bundle().apply {
                    putString(":settings:fragment_args_key", component)
                })
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
        add(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

// 2. 品牌候选 Intent 安全发射器：必须同时捕获 SecurityException 与 ActivityNotFoundException
fun launchFirstAvailable(context: Context, candidates: List<Intent>): Boolean {
    for (intent in candidates) {
        val resolvable = context.packageManager
            .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .isNotEmpty()
        if (!resolvable) continue
        val launched = runCatching { context.startActivity(intent) }.isSuccess
        if (launched) return true
    }
    return false
}
```

> **回检时序要点**：从系统电池设置页返回前台（`ON_RESUME`）时，在小米 MIUI（Android 11+）与 HyperOS 1.0 上 `PowerManager.isIgnoringBatteryOptimizations()` 需要等待约 **1000 ms** 才能拿到最新值（`XXPermissions` 实测 800 ms 仍可能返回旧值，HyperOS 2.0 为 200 ms）。因此在 `ON_RESUME` 立即刷新一次的同时，对小米设备额外做一次 1000 ms 延迟二次刷新，可彻底消除“用户明明点了无限制，回到 App 还显示待设置”的困惑。

---

## 三、Android 14 / 15 合规保活边界与真实能力上限

### 3.1 `NotificationListenerService` 本身的系统绑定优先级

在 AOSP `services/core/java/com/android/server/notification/ManagedServices.java` 中，`NotificationManagerService` 通过 `bindServiceAsUser` 以 `BIND_AUTO_CREATE` 等系统服务标志主动绑定已授权的 `NotificationListenerService`。[AOSP `ManagedServices.java`](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/notification/ManagedServices.java)

- **这意味着什么**：
  1. 在**原生 Android（Pixel / 类原生）**上，只要授予通知使用权并避免进入受限待机桶，**完全不需要额外起前台服务**，系统会在应用存活时维持绑定，进程被 LMK 回收后也会由系统按需拉起并回调 `onListenerConnected()`。
  2. 在**国产定制 ROM**上，厂商自研的后台清理器（MIUI PowerKeeper、华为 PowerGenie、ColorOS 速冻、vivo ABE）在未手动加白名单时会绕过或切断系统重绑，导致进程被杀后迟迟不恢复绑定。
  3. **断连恢复 API**：官方标准路径是 `NotificationListenerService.requestRebind(ComponentName)`（API 24+），由 `NotificationManagerService` 处理，**不受 Android 12–15 后台 `startService` / `startForegroundService` 启动限制约束**。[`NotificationListenerService.requestRebind`](https://developer.android.com/reference/android/service/notification/NotificationListenerService#requestRebind(android.content.ComponentName))
  4. **慎用老式 `PackageManager.setComponentEnabledSetting` 禁启切换技巧**：`Gadgetbridge` 等老牌项目曾在 `NotificationCollectorMonitorService` 中使用先 `COMPONENT_ENABLED_STATE_DISABLED` 再 `ENABLED` 强刷系统重绑（源自 2017 年社区方案），但在现代 Android 13–15 与国产 ROM 上频繁动态禁用组件可能触发系统重置监听器绑定或异常状态，只宜在 `requestRebind()` 确认无效后作为用户手动点击「尝试重置监听」时的低频兜底，绝不自动轮询调用。

### 3.2 Android 14 / 15 前台服务（FGS）类型规范与合规红线

本项目 `targetSdk = 35`（Android 15），若考虑将当前的伪常驻通知升级为真正的 Foreground Service，必须严格满足 Android 14/15 的强制规则（[Foreground service types 官方文档](https://developer.android.com/develop/background-work/services/fg-service-types)、[Android 15 FGS 变更](https://developer.android.com/about/versions/15/changes/foreground-service-changes)）：

| FGS 类型 | 权限与声明要求 | 对本应用（纯本地微信通知捕获）的适用性结论 |
|---|---|---|
| `dataSync` | `FOREGROUND_SERVICE_DATA_SYNC` | **严禁使用**：Android 15 对 `dataSync` 施加 **每 24 小时最多运行 6 小时** 的硬上限，超时回调 `Service.onTimeout()` 后未在数秒内 `stopSelf()` 会直接触发系统 ANR；且 Android 15 **禁止在 `BOOT_COMPLETED` 广播接收器中启动 `dataSync` FGS**。 |
| `systemExempted` | `FOREGROUND_SERVICE_SYSTEM_EXEMPTED` | **不具备资格**：仅限系统应用、Device/Profile Owner、活跃 VPN、`ROLE_EMERGENCY` 等特权场景。文档明确说明普通 App 持有 `SCHEDULE_EXACT_ALARM` **并不自动获得** `systemExempted` 资格，强用会抛 `ForegroundServiceTypeNotAllowedException` 或被商店拒审。 |
| `connectedDevice` | `FOREGROUND_SERVICE_CONNECTED_DEVICE` + 蓝牙/USB/网络外设权限 | **不适用**：适用于手表/PC 伴侣（如 `Gadgetbridge`、`KDE Connect`），本应用无外设连接，强用属声明不符。 |
| `specialUse` | `FOREGROUND_SERVICE_SPECIAL_USE` + `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="..." />` | **唯一合规的可选类型（有明确边界）**：无 Android 15 6 小时超时限制，允许用于无法归类到其他 FGS 类型的核心用户可见功能（`Gadgetbridge` 的 `NotificationListener` 即声明为此类型）。<br>**注意两项边界**：① 若未来上架 Google Play 或国内应用商店，`specialUse` 会进入人工复核，需要充分说明为何 `NotificationListenerService` 本身不足以维持体验；② Android 14+ 起，带有 `FLAG_ONGOING_EVENT` 的常驻通知（含 FGS 通知）**用户可手动划掉**（划掉不停止 FGS，但不要再向用户宣传“不可清除的常驻通知”）。[Android 14 非不可清除通知变更](https://developer.android.com/about/versions/14/behavior-changes-all#non-dismissible-notifications) |

**后台启动 FGS 限制（Android 12–15）**：
- `targetSdk >= 31` 禁止在后台任意调用 `startForegroundService()`（会直接抛 `ForegroundServiceStartNotAllowedException`），仅允许在应用处于前台可见、用户点击通知/小组件、或极少数系统豁免场景下启动。[后台启动 FGS 限制文档](https://developer.android.com/develop/background-work/services/restrictions-bg-start)
- **Android 15 新增收紧**：即使持有 `SYSTEM_ALERT_WINDOW` 悬浮窗权限，也必须当前有**真实可见悬浮窗**才豁免后台启动；且禁止在 `BOOT_COMPLETED` 中启动 `dataSync`、`mediaPlayback` 等 FGS。因此开机/更新广播 `BootCompletedReceiver` **只做闹钟重排 + 轻量 `requestRebind()`，不尝试强拉 FGS**。

### 3.3 明确排除的黑产 / 灰产保活手段

以国内广泛使用的开源项目 `pppscn/SmsForwarder` 为反面参照：其 `app/build.gradle` 集成 `Cactus` 保活库（双进程前台服务、1 像素透明 Activity、无声音乐循环播放、WorkManager 互拉），且 `versions.gradle` 将 `target_sdk` 停留在 **33（Android 13）** 以规避 Android 14/15 的 FGS 类型与超时强校验。

本项目明确**不采用**以下手段：
- **1 像素 Activity**：高版本 Android 后台启动 Activity 已被完全拦截，且严重损害隐私与合规审查；
- **无声音乐播放（`mediaPlayback` FGS 滥用）**：抢占用户音频焦点、打断蓝牙耳机/音乐播放、在 Android 15 `BOOT_COMPLETED` 被禁，且明显违反平台政策；
- **双进程互拉 / 账号同步高频唤醒**：显著增加耗电并会直接触发华为 PowerGenie 与小米 PowerKeeper 的异常耗电惩罚（反而更容易被强杀）。

### 3.4 面向普通大众用户的真实能力上限与合理预期

在**完全合规（无黑产 + `targetSdk = 35`）**的前提下，纯本地通知监听在不同配置与使用状态下的真实表现边界如下：

| 配置档位 | 典型国产机日常表现（亮屏 / 日间息屏 1–4h） | 整夜息屏 / 内存吃紧 / 重启后 | 真实结论与产品预期 |
|---|---|---|---|
| **仅开通知使用权**（未改电池/自启动） | 亮屏可用；锁屏 10–30 分钟内常被 ColorOS / 华为 / 小米冻结或杀掉 | 高概率断连且不会自动恢复 | **不可用于大众主力体验**，必须引导至少完成电源豁免。 |
| **标准合规基线**：通知使用权 + 电池无限制 + 品牌自启动 + 多任务加锁（**推荐默认**） | 小米/OPPO/vivo/华为日间通常可稳定存活，开团消息捕获率高 | 多数机型次日仍在线；但在华为 PowerGenie、HyperOS 深度省电或大型游戏挤占内存后仍可能偶发断连；重启后依赖自启动 + `BootCompletedReceiver.requestRebind()` | **大众可接受的“不用天天折腾”甜点区**——一次配置后通常数天至数周无需干预，但绝不能向用户承诺 100% 永不漏抓。 |
| **进阶可选**：在标准基线上额外叠加用户主动开启的 `specialUse` FGS（真前台服务） | 进一步抬高进程 OOM 优先级，降低低内存/中度清理误杀概率 | 对抗部分中度 LMK 清理有效，但**仍无法对抗**华为 PowerGenie 强杀、用户手动强制停止或未开自启动时的重启 | 仅适合作为“高可靠模式”可选开关（且必须做成真 `startForeground(specialUse)`，不能继续用当前伪常驻通知）；开启前需明确告知会常驻一条状态栏通知。 |

### 3.5 当前代码仓实现诊断（供后续开发票直接对照）

经检查仓库源码，现有 4 处实现与上述一手事实存在偏差：

1. **`app/src/main/java/com/campuseats/notify/KeepAlivePort.kt`（高优先级）**：`AndroidKeepAlivePort.setKeepAliveNotification()` 目前只调用 `notificationManager.notify(2001, ...)`，既未声明 `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE`，也未通过 `Service.startForeground()` 绑定前台服务。建议二选一：**要么改造成真正可选的 `specialUse` FGS，要么下线该伪保活开关**，避免用无效通知打扰用户并造成错误预期。
2. **`app/src/main/java/com/campuseats/notify/AndroidNotificationGateway.kt`**：
   - `isPermissionGranted()` 应升级为 `NotificationManager.isNotificationListenerAccessGranted(ComponentName(context, CampusEatsNotificationListenerService::class.java))`（`minSdk = 29` 无需兼容分支）；
   - `openPermissionSettings()` 应按「API 30+ `ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS` → `ACTION_NOTIFICATION_LISTENER_SETTINGS`（附 `:settings:fragment_args_key` 高亮）→ `ACTION_APPLICATION_DETAILS_SETTINGS`」降级链实现。
3. **`app/src/main/java/com/campuseats/core/BatteryOptimizationPort.kt`**：
   - 当 `isIgnoringBatteryOptimizations() == true` 时（UI 文案为「调整电池设置」），非 HyperOS 机型不要再发 `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`，应改走 `VIEW_ADVANCED_POWER_USAGE_DETAIL`（API 31+）→ `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` → `ACTION_APPLICATION_DETAILS_SETTINGS`；
   - 补齐品牌检测与厂商自启动/耗电设置候选跳转链 + 小米 MIUI/HyperOS 1.0 返回 1000 ms 延迟复查。
4. **`app/src/main/java/com/campuseats/reminder/ReminderReceivers.kt`（`BootCompletedReceiver`）**：在 `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` 重排闹钟时，若 `notificationGateway.isPermissionGranted()` 为真且监听未连接，顺手触发一次 `notificationReconnectPort.requestRebind(component)`。

---

## 四、业界开源通知监听 App 引导模式对比与冷启动事实清单

### 4.1 业界开源项目实操模式对比

| 开源项目（一手源码） | `targetSdk` 与保活架构 | 通知使用权跳转与检测 | 受限设置 / OEM 保活引导方式 | 值得借鉴与规避之处 |
|---|---|---|---|---|
| **[Gadgetbridge](https://github.com/Freeyourgadget/Gadgetbridge)**<br>（开源手环/手表伴侣） | `NotificationListener` + `NotificationCollectorMonitorService` 声明 `foregroundServiceType="specialUse"`（含 `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`），主通信服务用 `connectedDevice`。 | 优先 API 30+ `ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS`，附带 `:settings:fragment_args_key` 高亮定位；用 `NotificationManagerCompat.getEnabledListenerPackages()` 检测。 | 独立冷启动向导页 `WelcomeFragmentPermissions`（`RecyclerView` 权限清单 + 每项状态勾 + 逐项引导 + `onResume` 自动刷新状态并推进下一项），文档/帮助内链 Android 13 受限设置解锁步骤与 DontKillMyApp。 | **借鉴**：分步清单 + 返回自动复查推进 + `DETAIL_SETTINGS` + 高亮参数。<br>**规避**：老式 `setComponentEnabledSetting` 禁启切换不建议作为自动后台轮询。 |
| **[KDE Connect Android](https://github.com/KDE/kdeconnect-android)**<br>（开源跨设备互联） | 主后台 `BackgroundService` 声明 `connectedDevice`；`NotificationReceiver` 纯靠系统绑定 + 无监听时主动 `requestUnbind()`，需要时再 `requestRebind()`。 | **按需触发（Just-in-time）**：不强迫冷启动一口气开完所有权限，启用通知同步插件时才弹 `StartActivityAlertDialogFragment` 解释用途并跳 `ACTION_NOTIFICATION_LISTENER_SETTINGS`。 | 文档明确给出侧载版本 Android 13+「长按图标 → 应用信息 → 右上角 `⋮` → 允许受限设置」四步指引；电池优化引导作为独立提示项。 | **借鉴**：按场景解释“为什么需要此权限”后再跳转 + `onResume` 自动重检；无订阅群时不空转监听。<br>**局限**：未针对国产 ROM 私有路径做精细适配。 |
| **[SmsForwarder](https://github.com/pppscn/SmsForwarder)**<br>（国内高星短信/通知转发器） | `target_sdk = 33`；强依赖前台常驻通知 + `Cactus` 灰产保活（1 像素 / 无声音乐 / 双进程），仍需在 Wiki 反复要求用户手动开自启动+电池无限制+多任务锁。 | 跳转系统通知使用权页，并明确提醒国产 ROM 可能出现“系统显示已开但实际未收到通知”的假死状态。 | Wiki / FAQ 按小米、华为、OPPO、vivo 分机型图文讲解「自启动 + 关联启动 + 后台运行 + 锁定多任务」，并在应用内直连电池白名单。 | **借鉴**：直面国产 ROM 必须手配的现实，按品牌给出中文步骤。<br>**规避**：停在 `targetSdk 33` + 灰产保活与本项目合规红线冲突，不可效仿。 |
| **[XXPermissions](https://github.com/getActivity/XXPermissions)** & **[AutoStarter](https://github.com/judemanutd/AutoStarter)**<br>（底层权限/自启动开源库） | 不做进程保活，专注真机兼容矩阵。 | `XXPermissions` 优先 `NotificationManager.isNotificationListenerAccessGranted`，跳转按 `DETAIL_SETTINGS` → `LISTENER_SETTINGS` → 系统设置兜底；电池优化精确处理已授权闪退与 HyperOS/MIUI 1000 ms 延迟。 | `AutoStarter` 维护四大国产 ROM 自启动组件表；`XXPermissions` 明确通过 `DeviceOs` 区分 MIUI 与 HyperOS 文案及行为差异，所有不可直达页优雅降级到 `ACTION_APPLICATION_DETAILS_SETTINGS`。 | **借鉴**：最硬核的一手国产机实测细节，可直接转化为本应用薄适配层（无需整包引入重依赖）。 |

### 4.2 供下游 `#290` 冷启动引导决策使用的事实清单

以下 6 条事实可直接作为后续冷启动引导与交互设计的约束输入：

1. **必须先区分“必选能力”与“可跳过降级”**：通知监听的授权门槛在 Android 13+ 侧载场景下高达 4–6 次点击。冷启动绝不能把「通知使用权」设为硬阻断（Wall），必须明确允许用户先跳过，通过「截图/分享导入」立刻体验核心价值，在用户真正决定“帮我盯微信群”时再进入引导流。
2. **冷启动引导应是“最多 3 步的分步清单”，而非把 5 张诊断卡一次性铺开**：
   - **第 1 步：开启通知使用权**（附内联折叠抽屉：「开关是灰色的/提示受限设置？点这里 2 步解锁」，提供直达 `ACTION_APPLICATION_DETAILS_SETTINGS` 按钮 + 命中当前机型的“顶部 `⋮` / 页面底部”提示）；
   - **第 2 步：放行后台防杀**（先点一次系统「不限制电池」，再用机型命中卡片展示当前品牌专属的 2–3 步中文路径：如小米「自启动 + 电量消耗选无限制」、华为「应用启动管理关自动开三项」、OPPO「允许完全后台行为 + 自启动」、vivo「允许后台高耗电 + 自启动」，并附「一键前往应用详情/品牌设置页」）；
   - **第 3 步：微信侧验证**（提醒打开微信「通知显示消息详情」，并可直接复用现有 `NotificationHealthCard` 作为“收到第一条微信通知即自动打绿勾”的闭环验收，不再让用户盲猜有没有配好）。
3. **品牌感知必须做减法，只显示用户手头这一台手机的步骤**：通过 `Build.MANUFACTURER` / `Build.BRAND`（以及 `ro.miui.ui.version.name` / `ro.build.version.magic` / HarmonyOS 特征属性区分 MIUI vs HyperOS、华为 vs 荣耀）仅渲染当前品牌的一张卡片，避免向普通用户一次性抛出“小米/华为/OPPO/vivo 请分别……”的长墙文案。
4. **必须处理“已授权但没绑定”与“返回延迟”两类假失败**：
   - `ON_RESUME` 返回 App 时自动复查全部状态（对小米 MIUI Android 11+ / HyperOS 1.0 追加 1000 ms 二次复查）；
   - 若检测到 `isPermissionGranted == true && !listenerConnected`，静默自动调一次 `requestRebind()`，仅在仍未恢复时再展开异常提示条。
5. **诚实处理「常驻保活通知」开关**：在把 `AndroidKeepAlivePort` 改造成真正的 `specialUse` FGS 之前，**不应**在冷启动向导里诱导普通用户打开一个实际不保活的常驻通知开关；即使后续改造成真 FGS，也应放在「高级/仍频繁掉线时开启」的二层选项，而不是默认打扰所有大众用户。
6. **平台硬边界前置告知**：对于 **HarmonyOS NEXT（5.0+）** 设备无法安装 APK 的事实，应在静态下载页明确说明支持范围（Android 10–15 及 HarmonyOS 2–4）；对于手机重启或手动“一键清理”后的偶发断连，通过 App 首页轻量健康灯（非弹窗骚扰）提醒一键重连。

---

## 五、主要一手来源索引

1. Android Developers — [`NotificationListenerService` API Reference](https://developer.android.com/reference/android/service/notification/NotificationListenerService)（含 `requestRebind`）
2. Android Developers — [`Settings` API Reference](https://developer.android.com/reference/android/provider/Settings)（`ACTION_NOTIFICATION_LISTENER_SETTINGS`、`ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS`、`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`、`ACTION_APPLICATION_DETAILS_SETTINGS`）
3. Android Developers — [`NotificationManager.isNotificationListenerAccessGranted`](https://developer.android.com/reference/android/app/NotificationManager#isNotificationListenerAccessGranted(android.content.ComponentName))
4. Android Developers — [Android 13 Behavior Changes（Restricted Settings）](https://developer.android.com/about/versions/13/behavior-changes-all)
5. Android Developers — [Android 14 Behavior Changes（Non-dismissible notifications & FGS types）](https://developer.android.com/about/versions/14/behavior-changes-all)
6. Android Developers — [Foreground Service Types（`specialUse` / `systemExempted` / `dataSync`）](https://developer.android.com/develop/background-work/services/fg-service-types)
7. Android Developers — [Android 15 Foreground Service Changes（`dataSync` 6h timeout & `BOOT_COMPLETED` restrictions）](https://developer.android.com/about/versions/15/changes/foreground-service-changes)
8. Android Developers — [Restrictions on starting a foreground service from the background](https://developer.android.com/develop/background-work/services/restrictions-bg-start)
9. Android Developers — [`Manifest.permission.RECEIVE_SENSITIVE_NOTIFICATIONS`](https://developer.android.com/reference/android/Manifest.permission#RECEIVE_SENSITIVE_NOTIFICATIONS)
10. AOSP — [`ManagedServices.java`](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/notification/ManagedServices.java)
11. GitHub `getActivity/XXPermissions` — [`BindNotificationListenerServicePermission.java`](https://github.com/getActivity/XXPermissions/blob/master/library/src/main/java/com/hjq/permissions/permission/special/BindNotificationListenerServicePermission.java) 与 [`RequestIgnoreBatteryOptimizationsPermission.java`](https://github.com/getActivity/XXPermissions/blob/master/library/src/main/java/com/hjq/permissions/permission/special/RequestIgnoreBatteryOptimizationsPermission.java)
12. GitHub `judemanutd/AutoStarter` — [`AutoStartPermissionHelper.kt`](https://github.com/judemanutd/AutoStarter/blob/master/autostarter/src/main/java/com/judemanutd/autostarter/AutoStartPermissionHelper.kt)
13. GitHub `urbandroid-team/dont-kill-my-app` — [DontKillMyApp 厂商评级与配置指南（Xiaomi / Huawei / Oppo / Vivo）](https://github.com/urbandroid-team/dont-kill-my-app/tree/master/_vendors)
14. GitHub `Freeyourgadget/Gadgetbridge` — [`AndroidManifest.xml`](https://github.com/Freeyourgadget/Gadgetbridge/blob/master/app/src/main/AndroidManifest.xml)、[`PermissionsUtils.java`](https://github.com/Freeyourgadget/Gadgetbridge/blob/master/app/src/main/java/nodomain/freeyourgadget/gadgetbridge/util/PermissionsUtils.java)、[`WelcomeFragmentPermissions.java`](https://github.com/Freeyourgadget/Gadgetbridge/blob/master/app/src/main/java/nodomain/freeyourgadget/gadgetbridge/activities/welcome/WelcomeFragmentPermissions.java)
15. GitHub `KDE/kdeconnect-android` — [`AndroidManifest.xml`](https://github.com/KDE/kdeconnect-android/blob/master/src/main/AndroidManifest.xml)、[`NotificationsPlugin.kt`](https://github.com/KDE/kdeconnect-android/blob/master/src/main/java/org/kde/kdeconnect/plugins/notifications/NotificationsPlugin.kt)、[`NotificationReceiver.kt`](https://github.com/KDE/kdeconnect-android/blob/master/src/main/java/org/kde/kdeconnect/plugins/notifications/NotificationReceiver.kt)
16. GitHub `pppscn/SmsForwarder` — [`AndroidManifest.xml`](https://github.com/pppscn/SmsForwarder/blob/master/app/src/main/AndroidManifest.xml)、[`app/build.gradle`](https://github.com/pppscn/SmsForwarder/blob/master/app/build.gradle)、[`versions.gradle`](https://github.com/pppscn/SmsForwarder/blob/master/versions.gradle)
