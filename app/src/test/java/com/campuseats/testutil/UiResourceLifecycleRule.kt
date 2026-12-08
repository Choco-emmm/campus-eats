package com.campuseats.testutil

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import com.campuseats.storage.db.CampusEatsDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.rules.RuleChain
import org.junit.rules.TemporaryFolder
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * 把单条用例持有的内存库与偏好作用域的收尾，排到 Compose 规则销毁 composition 之后。
 *
 * JUnit4 的 `@After` 方法先于 TestRule 的 after 回调执行；若在 `@After` 里直接关闭数据库，
 * 仍挂在 composition 上的 Room Flow 收集协程尚未被取消，可能在连接池关闭后继续访问，
 * 偶发抛出 "connection pool has been closed"。将本规则挂为外层规则（`RuleChain.outerRule`），
 * 收尾回调在 Compose 规则之后运行，确定顺序为：
 *
 * 测试结束 → Compose 规则销毁 composition → 取消偏好作用域并排空 → 关闭数据库。
 */
class UiResourceLifecycleRule : TestRule {

    /** 当前用例创建的内存库；在 `@Before` 构建完成后赋值。 */
    var database: CampusEatsDatabase? = null

    /** 当前用例的偏好 / DataStore 作用域；在 `@Before` 构建完成后赋值。 */
    var prefsScope: CoroutineScope? = null

    override fun apply(base: Statement, description: Description): Statement =
        object : Statement() {
            override fun evaluate() {
                try {
                    base.evaluate()
                } finally {
                    prefsScope?.let { scope ->
                        scope.cancel()
                        runBlocking { scope.coroutineContext[Job]?.join() }
                    }
                    database?.close()
                }
            }
        }
}

/**
 * 组装「外层资源收尾规则 → 临时目录 → Compose 规则」的规则链。
 *
 * 执行顺序（外层到内层 before 在前，after 逆序）：
 * 临时目录 before → 资源收尾规则 before → Compose 规则 before → 测试
 * → Compose 规则 after（销毁 composition）→ 资源收尾规则 after（取消偏好作用域、关库）→ 临时目录 after。
 */
fun uiTestRuleChain(
    resourceRule: UiResourceLifecycleRule,
    composeRule: ComposeContentTestRule,
    tempFolder: TemporaryFolder,
): RuleChain = RuleChain
    .outerRule(tempFolder)
    .around(resourceRule)
    .around(composeRule)
