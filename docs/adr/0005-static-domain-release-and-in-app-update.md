# 0005. 采用个人子域名纯静态分发与带 SHA-256 校验的应用内自更新

在延续 [ADR-0001](0001-local-first-opensource-android-app.md)「零中心化后端、开源可复用」边界的前提下，为解决国内熟人直连 GitHub Release 下载慢/不稳定、手动搬运 APK 繁琐、以及难以追踪新版与更新日志的问题，我们采用**个人子域名纯静态分发 + GitHub Actions 全自动发布 + 应用内流式下载自更新**方案：

1. **纯静态分发与单文件元协议**：在个人自有服务器（腾讯云 + Nginx/Caddy）的独立子域名（`https://jinchi.choconote.cn/`）下，由 GitHub Actions 发版流水线自动同步三类静态产物——`latest.json`（含最新版本元数据与完整历史版本更新日志 `history`、`Cache-Control: no-cache`）、自适应静态下载页 `index.html`（纯相对路径读取同源 `latest.json`）以及带版本号的 APK（`apk/jinchi-v<versionName>.apk`，服务端保留最近 5 个历史版本），GitHub Release 同步保留归档。
2. **中英文名定稿与更新源配置**：项目正式中英文名定为 **今吃 / Jinchi**，默认公开更新源为 `https://jinchi.choconote.cn/latest.json`；`BuildConfig.UPDATE_MANIFEST_URL` 默认指向该公开地址，同时始终支持通过 Gradle 属性 / CI 环境变量覆盖以兼容社区 fork；当更新源显式置空时静默关闭网络检查，不破坏离线体验。
3. **单源自动化发版与签名门禁**：以仓库根目录 `CHANGELOG.md` 作为更新日志单一数据源、`app/version.properties` 统一管理单调递增 `VERSION_CODE` 与 `VERSION_NAME`，配合本地一键脚本 `scripts/release.ps1` 自动递增版本号并推送 `v*` tag。GitHub Actions 在发版前必须通过 `testDebugUnitTest` + `lintDebug` 门禁，且强制校验 4 项 Release 签名 Secrets 齐全（绝不静默回退 debug 签名导致覆盖安装冲突）。
4. **应用内检查与带校验安装**：App 启动时按 24 小时冷却静默检查 `latest.json`（断网/超时静默失败），发现新版时在首页展示同版本可忽略的轻提示横幅并在「我的」显示更新标记；「我的 → 版本与更新」支持随时手动检查与离线回看缓存的历史更新日志。点击更新后，由应用内协程流式下载到私有缓存目录（`cacheDir/updates/`，自动清理旧包），展示实时进度并支持取消/重试；下载完成后强制执行 **SHA-256 完整性校验**，校验通过后检查 `canRequestPackageInstalls()` 引导授权，并通过 `FileProvider` 调起系统安装器；同时保留「用浏览器下载」作为国产 ROM 兜底。

## Considered Options

- **仅提供 GitHub Release 链接，或个人域名只放下载页并外链 GitHub APK**：无需占用自有服务器磁盘与带宽，但国内熟人直连 GitHub 下载成功率低、速度慢，且 App 内静默检查易超时。
- **点击更新后仅跳转系统浏览器下载（不申请 `REQUEST_INSTALL_PACKAGES`）**：实现更轻、无需 `FileProvider` 与未知来源权限引导，但用户每次需在浏览器与系统下载管理间跳转，无法做应用内下载进度与强制 SHA-256 校验；最终选择在应用内实现流式下载与校验，同时保留浏览器下载入口作为兜底。
- **委托系统 `DownloadManager` 后台下载**：代码表面较短，但国产 ROM 对 `DownloadManager` 限流与静默失败率较高，且不便提供精确的取消/重试控制与校验闭环。
- **使用主域名子路径（`/campus-eats/`）而非独立子域名**：零新增 DNS/证书配置，但后续若需将大文件下载切流至对象存储（COS/R2）或 CDN 时难以单独改 CNAME；选用独立子域名（且静态页仍坚持相对路径）兼顾了隔离性与未来无缝切流。

## Consequences

- **发版极简、零手工搬运**：一次配好服务器目录、Nginx 缓存头与 GitHub Secrets 后，每次发版只需核对 `CHANGELOG.md` 并执行一次 `scripts/release.ps1 <version>`，其余全部由 CI 自动完成。
- **严格签名与协议向后兼容约束**：面向熟人分发的 Release APK 必须长期保持同一把 Release Keystore 签名，且 `latest.json` 字段升级只能向后兼容新增字段，不能破坏旧版本 App 的反序列化。
- **新增最小权限边界**：需在 `AndroidManifest.xml` 显式声明 `INTERNET`、`REQUEST_INSTALL_PACKAGES` 并配置 `FileProvider`（仅暴露 `cache-path` 下的 `updates/` 子目录），且网络访问仍可通过 `AppContainer` 注入的 `AppUpdateTransport` seam 在单测中完全隔离。
- **项目更名零返工**：在最终中英文名及子域名定稿前，服务端目录、CI 部署目标与 App 内 `UPDATE_MANIFEST_URL` 全部通过变量注入，定稿后仅改配置即可平滑切换。
