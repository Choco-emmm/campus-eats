package com.campuseats.ui

import androidx.navigation.NavDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Assert.assertThrows

// Navigation 2.8.9 indexes the finished NavGraph by ID. Its iterator loses registration
// order and duplicate IDs. Keep the version-dependent access confined to this adapter.
internal fun NavGraphBuilder.registrationSnapshot(): List<NavDestination> {
    val field = NavGraphBuilder::class.java.getDeclaredField("destinations")
    field.isAccessible = true
    return (field.get(this) as List<*>).map { it as NavDestination }
}

private data class Argument(val nullable: Boolean = false, val hasDefault: Boolean = false, val value: Any? = null)
private data class Destination(val route: String, val args: Map<String, Argument> = emptyMap())
private fun required(route: String, key: String) = Destination(route, mapOf(key to Argument()))

// Literal values are independent of AppRoutes so changing both a builder and its registration fails.
private val baseline = listOf(
    Destination("home"),
    Destination("merchants"),
    Destination("favorites/import"),
    Destination("merchant/new?supplyMode={supplyMode}", mapOf("supplyMode" to Argument(hasDefault = true, value = "DELIVERY"))),
    required("merchant/{merchantId}", "merchantId"),
    required("merchant/{merchantId}/edit", "merchantId"),
    Destination("meals"),
    required("meal/new?merchantId={merchantId}", "merchantId"),
    Destination("meal/new/unbound"),
    Destination(
        "meal/{recordId}/edit?merchantId={merchantId}",
        mapOf("recordId" to Argument(), "merchantId" to Argument(nullable = true, hasDefault = true)),
    ),
    required("capture/meal?uri={uri}", "uri"),
    required("capture/groupbuy?uri={uri}", "uri"),
    Destination("share/import"),
    Destination("share/order"),
    required("pantry/import?uri={uri}", "uri"),
    Destination("group-list/import?uri={uri}", mapOf("uri" to Argument(hasDefault = true, value = ""))),
    Destination("settings/meal-planning"),
    Destination("settings/backup"),
    Destination("taste/profile"),
    Destination("settings/l2"),
    Destination("settings/update"),
    Destination("settings/notify"),
    Destination("settings/schedule"),
    Destination("settings/pickup-points"),
    Destination("settings/keywords"),
    Destination("pricecheck/new"),
    required("pricecheck/{planId}/edit", "planId"),
    Destination("groupbuy/new"),
    required("groupbuy/{activityId}", "activityId"),
    required("groupbuy/{activityId}/edit", "activityId"),
)

internal fun assertRegistrationBaseline(nodes: List<NavDestination>) {
    assertThat(nodes.map { it.id }).containsNoDuplicates()
    val routes = nodes.map { requireNotNull(it.route) }
    assertThat(routes).containsNoDuplicates()
    val paths = routes.map { it.substringBefore('?').split('/') }
    for ((index, path) in paths.withIndex()) {
        for (earlier in 0 until index) {
            val pattern = paths[earlier]
            val shadows = pattern.size == path.size && pattern.zip(path).all { (a, b) ->
                a == b || (a.startsWith('{') && a.endsWith('}'))
            }
            assertWithMessage("${routes[earlier]} shadows ${routes[index]}").that(shadows).isFalse()
        }
    }
    assertThat(routes).containsExactlyElementsIn(baseline.map { it.route }).inOrder()
    for ((node, expected) in nodes.zip(baseline)) {
        val args = node.arguments.mapValues { (key, arg) ->
            assertWithMessage("${node.route} $key").that(arg.type).isEqualTo(NavType.StringType)
            Argument(arg.isNullable, arg.isDefaultValuePresent, arg.defaultValue)
        }
        assertWithMessage(expected.route).that(args).isEqualTo(expected.args)
    }
}

internal fun assertRegistrationMutationsRejected(nodes: List<NavDestination>) {
    assertThrows(AssertionError::class.java) { assertRegistrationBaseline(nodes.dropLast(1)) }
    assertThrows(AssertionError::class.java) { assertRegistrationBaseline(nodes + nodes.first()) }
    for (prefix in listOf("merchant", "groupbuy")) {
        val swapped = nodes.toMutableList()
        val new = nodes.indexOfFirst { it.route?.substringBefore('?') == "$prefix/new" }
        val detail = nodes.indexOfFirst { it.route?.startsWith("$prefix/{") == true }
        java.util.Collections.swap(swapped, new, detail)
        val error = assertThrows(AssertionError::class.java) { assertRegistrationBaseline(swapped) }
        assertThat(error).hasMessageThat().contains("shadows")
    }
}
