# AI vision: capability, modes & failures

识图能力的判定、入口可用性与排障顺序。改提示词或解析器前，先确认这里的三层判定没有被绕过。

## 能力判定优先级

从高到低，先命中先返回：

1. **人工手改标记**（`vision_override`，设置页「支持识图 / 不支持识图」）——用户显式判断，永不被实测覆盖。
2. **实测缓存**（`vision_probe_cache`，键后缀 `|probe:vN`）——「测试识图」点一次得到的结论；探测算法版本升级会换键，旧结论自然失效。
3. **模型预设**——当前预设不声明能力，恒为 `UNKNOWN`。

`UNKNOWN` 不等于「不支持」：自动档回落本地规则，仅 AI 档仍直传尝试。只有明确报文（`does not support image` / `不支持图片` 等完整短语）才判 `NOT_SUPPORTED`；`invalid image`、截断、解码失败属于探测图自身故障，必须归 `UNKNOWN` 且不写缓存。

## 三档模式与入口

| 模式 | 联网 + 支持 | 离线 / 不支持 / 未知 |
|---|---|---|
| 自动 `AUTO` | 直传 AI，失败回落本地 | 直接走本地 OCR / 规则，不阻断 |
| 仅本地 `OFFLINE_ONLY` | 不走 AI | 本地 OCR / 规则 |
| 仅 AI `AI_ONLY` | 直传 AI，失败如实报错 | 未配置 / 明确不支持时**禁用入口**并给「去配置」引导；未知 / 离线仍尝试直传 |

## 失败信号速查

| 界面信号 | 先查什么 |
|---|---|
| 「图片读取失败」 | URI scheme：照片选择器返回 `content://…`，必须用 `ContentResolver.openInputStream` 读取，不能只判 `File(path).exists()`。查看 logcat 中 `AndroidImageDataUrlProvider`。 |
| 「模型不支持」/ 入口禁用 | 先看设置页手改标记是否停在「不支持识图」；再看 `vision_probe_cache` 是否有旧的 `NOT_SUPPORTED`。清除标记后点「测试识图」重新实测。 |
| 识别成功但商家 / 实付 / 品名为空 | 提示词与 `BillParser` 契约漂移。模型应按「商家：/ 实付：/ 品名：」标签逐行输出；`MealCaptureContractTest` 锁住该格式与原始票据两条链路。 |
| 测试连接成功、测试识图失败 | 看失败报文是否含 `invalid image` / `truncated`：这是探测图坏了，不是模型不支持。`ArchitectureGuardrailTest` 会校验内嵌 PNG 可解码、≥16×16、含 IEND。 |

## 设备侧排障

```powershell
# 读取当前生效的识图判定、手改标记与实测缓存
.\scripts\vision-diag.ps1 -Serial 10.126.126.3:39537

# 只清手改标记（保留实测缓存；会先停应用并备份 DataStore）
.\scripts\vision-diag.ps1 -Serial 10.126.126.3:39537 -ClearOverride
```

清标记也可以走界面：设置 → AI 模型 → 「识图能力」→ 清除标记。清除后必须点一次「测试识图」，让实测缓存重新写入；仅升级 APK 不会推翻已有的手改标记。

设备实验室的私有地址与个人路径不写入本文件，见未入库的 `docs/agents/device-lab.local.md`。
