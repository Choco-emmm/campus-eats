# 发版与静态分发

面向单开发者的发版流程：一次改 `CHANGELOG.md` + 一条命令，其余全部由 CI 完成（ADR-0005）。

## 单一数据源

| 内容 | 位置 | 谁读它 |
|---|---|---|
| 版本号 / 版本名 / minSdk | `app/version.properties` | Android 构建、清单生成器、发版脚本 |
| 中文更新日志 | `CHANGELOG.md`（最新版本在最上方） | 清单生成器、Release 说明、静态下载页、端内更新历史 |
| 更新源地址 | 构建参数 `campusEatsUpdateManifestUrl` / 环境变量 `CAMPUS_EATS_UPDATE_MANIFEST_URL` | 端内检查（默认 `https://jinchi.choconote.cn/latest.json`，置空即关闭） |

`CHANGELOG.md` 的版本段格式固定为：

```markdown
## [0.2.0] - 2026-12-20

- 第一条更新说明。
- 第二条更新说明。
```

## 本地发版

```powershell
# 1. 先把本次更新写到 CHANGELOG.md 顶部，提交并推送到 master
# 2. 一键发版（校验工作区干净、日志顶部版本匹配、自动递增 versionCode、提交、打标签并推送）
.\scripts\release.ps1 0.2.0

# 只校验不落盘（本地演练）
.\scripts\release.ps1 0.2.0 -DryRun
```

推送 `v0.2.0` 标签后，`.github/workflows/release.yml` 会依次：

1. 校验 4 项 Release 签名 Secrets 齐全（缺一直接失败，绝不回退 debug 签名）；
2. 跑 `testDebugUnitTest`、`:release-tools:test`、`lintDebug` 门禁；
3. 打包 `arm64-v8a` Release APK；
4. 生成 `latest.json`、`index.html`、`apk/jinchi-v<版本名>.apk` 与 `release-notes.md`；
5. 配置了部署凭证时通过 SSH/rsync 同步到个人子域名，并只保留最近 5 个 APK；
6. 上传 APK 与本次更新说明到 GitHub Release 归档。

## 本地复现清单产物

```powershell
.\scripts\gradle.ps1 :release-tools:generateDistribution `
  -PapkPath=app/build/outputs/apk/debug/app-debug.apk `
  -PoutDir=build\release-dist
```

产物结构与服务器目录一致：

```
latest.json            # schemaVersion / latest / history
index.html             # 纯相对路径读取 ./latest.json 的自适应下载页
apk/jinchi-v0.2.0.apk  # 带版本号的 APK
release-notes.md       # 本次更新说明（GitHub Release 正文）
```

## GitHub Secrets 清单

| Secret | 用途 |
|---|---|
| `KEYSTORE_BASE64` | Release keystore 的 base64（`base64 -w0 release.jks`） |
| `STORE_PASSWORD` | keystore 密码 |
| `KEY_ALIAS` | 签名密钥别名 |
| `KEY_PASSWORD` | 密钥密码 |
| `DEPLOY_HOST` | 服务器地址（如 `jinchi.choconote.cn`；留空则跳过同步） |
| `DEPLOY_USER` | SSH 用户名 |
| `DEPLOY_SSH_KEY` | 该用户可写入静态目录的私钥 |
| `DEPLOY_PATH` | 静态根目录，如 `/srv/jinchi/site` |

仓库中不存放任何 keystore、密码、服务器地址或私钥。

## 服务器一次性配置（腾讯云 · Docker + Nginx）

```nginx
server {
    listen 80;
    server_name jinchi.choconote.cn;

    root /srv/jinchi/site;
    index index.html;

    # 清单与下载页必须每次回源，才能尽快看到新版本。
    location = /latest.json {
        add_header Cache-Control "no-cache, must-revalidate";
        default_type application/json;
        try_files $uri =404;
    }

    location = /index.html {
        add_header Cache-Control "no-cache";
        try_files $uri =404;
    }

    # 带版本号的 APK 内容永不变化，可长缓存。
    location /apk/ {
        add_header Cache-Control "public, max-age=31536000, immutable";
        types { application/vnd.android.package-archive apk; }
        default_type application/vnd.android.package-archive;
        try_files $uri =404;
    }
}
```

`docker-compose.yml` 片段：

```yaml
services:
  jinchi-site:
    image: nginx:1.27-alpine
    restart: unless-stopped
    volumes:
      - /srv/jinchi/site:/usr/share/nginx/html:ro
      - /srv/jinchi/nginx.conf:/etc/nginx/conf.d/default.conf:ro
```

HTTPS 证书（腾讯云免费证书或 certbot）签发后把 80 跳转到 443 即可；`UPDATE_MANIFEST_URL` 应指向 HTTPS 地址。

## 校验方式

- `latest.json` 的 `sha256` 必须与下载到的 APK 一致（端内更新会在安装前强制比对）。
- 同一把 Release keystore 必须长期沿用，否则已安装设备无法覆盖安装。
- 旧版本客户端只忽略未知字段，因此清单字段只能向后兼容新增。

## 真机联调更新链路

不依赖线上域名也能完整验证「检查 → 下载 → 校验 → 安装」：

1. 用当前版本构建并安装：`.\scripts\gradle.ps1 assembleDebug '-PcampusEatsUpdateManifestUrl=http://127.0.0.1:8777/latest.json'`。
2. 临时提升 `app/version.properties` 的 `VERSION_CODE`/`VERSION_NAME` 并补一条 `CHANGELOG.md`，构建出「新版本」APK 后执行 `:release-tools:generateDistribution` 得到 `dist/`，随后还原这两个文件。
3. `python -m http.server 8777 --bind 127.0.0.1 --directory dist` 提供清单与 APK，`adb reverse tcp:8777 tcp:8777` 让手机访问本机回环。
4. 打开 App：首页出现更新横幅，进入「版本与更新」下载后应看到系统安装器，安装完成后版本号变为新版本，再手动检查应提示「已是最新版本」。

debug 构建通过 `app/src/debug/res/xml/network_security_config_debug.xml` 只对 `127.0.0.1`/`localhost` 放行明文，Release 仍强制 HTTPS；`adb reverse` 在断线重连后会失效，需要重新执行。