# 测试健康看板（ADR-0016 系列）

数据全部由 OrganizerAgent 在本机 `.\scripts\gradle.ps1` 实跑得出，不转述子代理结果。

命令口径：`.\scripts\gradle.ps1` = `testDebugUnitTest` + `:release-tools:test` + `lintDebug` + `assembleDebug`。

## 全量回归趋势

| 轮次 | 基线 commit | 用例数 | 失败 | 错误 | 跳过 | 耗时 | 新增失败 | 备注 |
|---|---|---|---|---|---|---|---|---|
| R0 | `8a1d68f`（master，ADR-0017 合并后） | 1830 | 0 | 0 | 4 | 8m54s（冷构建，61 任务全执行） | — | 本轮基线 |

## 已知 flaky（20 次重跑统计）

| 用例 | 失败率 | 根因判定 | 处置 | 状态 |
|---|---|---|---|---|
| `PurchaseAdviceUiTest`（Windows DataStore 原子替换 `AccessDeniedException`） | 待填 | 待填 | 待填 | 待填 |
| `MerchantQuickCreateRetractionUiTest` | 待填 | 待填 | 待填 | 待填 |

## 迁移链路

| 迁移 | 测试类#方法 | 状态 |
|---|---|---|
| 29→30（推测规律表 + `merchants.ruleNote`） | 待填 | 待填 |
| 30→31（`durable_inbox`） | 待填 | 待填 |
| 31→32（`merchant_learning_samples`） | 待填 | 待填 |
| 全量备份往返（33 商家 / 38 活动 / 12 用餐 / 19 来源 / 4 囤货 / 2 取餐点 / 1 tracked） | 待填 | 待填 |
| 旧 `signalCreatesActivity` 导入兼容（#236） | 待填 | 待填 |

## CI 状态

| workflow | 结论 | 说明 |
|---|---|---|
| `ci` | 待填 | |
| `release.yml` | 每次 push failure 且无 job 产出（run 49041413331 / 49039940491 / 49011168305） | 根因：两个 step 用了 `if: ${{ secrets.DEPLOY_HOST != '' }}`。GitHub 校验阶段不允许在 `if:` 里引用 `secrets`（Unrecognized named-value），整个 workflow 判定为无效 → 不生成任何 job，只在默认分支每次 push 留一条 failure run。已改为 `env.DEPLOY_HOST` + `if: env.DEPLOY_HOST != ''`（本分支提交）。 |

## 静态巡检

| 项目 | 上轮 | 本轮 | 备注 |
|---|---|---|---|
| `lintDebug` 告警数 | 待填 | 待填 | |
| detekt（如有） | 待填 | 待填 | |
| `@Suppress` 数量 | 待填 | 待填 | |
| 硬编码中文漏 `strings.xml` | 待填 | 待填 | |
