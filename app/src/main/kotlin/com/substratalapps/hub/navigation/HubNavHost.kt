package com.substratalapps.hub.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import com.substratalapps.hub.feature.access.EntitlementScreen
import com.substratalapps.hub.feature.access.UserAccessScreen
import com.substratalapps.hub.feature.account.AccountScreen
import com.substratalapps.hub.feature.audit.AuditEventScreen
import com.substratalapps.hub.feature.audit.AuditLogScreen
import com.substratalapps.hub.feature.apps.ApplicationsScreen
import com.substratalapps.hub.feature.help.HelpScreen
import com.substratalapps.hub.feature.keys.ApiKeyDetailScreen
import com.substratalapps.hub.feature.keys.ApiKeysScreen
import com.substratalapps.hub.feature.keys.CreateApiKeyScreen
import com.substratalapps.hub.feature.manage.ManageHubScreen
import com.substratalapps.hub.feature.roles.RoleDetailScreen
import com.substratalapps.hub.feature.roles.RolesScreen
import com.substratalapps.hub.feature.settings.SettingsScreen
import com.substratalapps.hub.feature.users.UserOverviewScreen
import com.substratalapps.hub.feature.users.UserSessionsScreen
import com.substratalapps.hub.feature.users.UsersScreen
import com.substratalapps.hub.model.ScreenCatalog
import com.substratalapps.hub.model.ScreenSpec
import com.substratalapps.hub.ui.AppViewModel
import com.substratalapps.hub.ui.common.FeatureOffScreen
import com.substratalapps.hub.ui.common.PlaceholderScreen
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Everything a screen needs from the shell. */
class ScreenContext(
    val spec: ScreenSpec,
    val entry: NavBackStackEntry,
    val navController: NavHostController,
    val appViewModel: AppViewModel,
    /** True when the screen is a top-level destination (no back arrow). */
    val isRoot: Boolean,
) {
    fun arg(name: String): String? = entry.arguments?.getString(name)
    fun navigate(id: String, vararg args: Pair<String, String>) = navController.navigateToScreen(ScreenCatalog.byId(id), *args)
    fun back() = navController.popBackStack()
}

/**
 * Screens built so far, by design-package id. Every other catalog screen gets [PlaceholderScreen],
 * which shows its spec, so the whole app is navigable and deep-linkable from day one.
 * Must match ImplementationStatus (ImplementedScreensTest); AUTH-01/02 render outside the shell.
 */
val implementedScreens: Map<String, @Composable (ScreenContext) -> Unit> = mapOf(
    "ACC-01" to { AccountScreen(it) },
    "SET-01" to { SettingsScreen(it) },
    "GLB-02" to { ManageHubScreen(it) },
    "USR-01" to { UsersScreen(it) },
    "USR-03" to { UserOverviewScreen(it) },
    "USR-04" to { UserSessionsScreen(it) },
    "ACX-01" to { UserAccessScreen(it) },
    "ACX-03" to { EntitlementScreen(it) },
    "AUD-01" to { AuditLogScreen(it) },
    "AUD-02" to { AuditEventScreen(it) },
    "APL-01" to { ApplicationsScreen(it) },
    "ROL-01" to { RolesScreen(it) },
    "ROL-02" to { RoleDetailScreen(it) },
    "KEY-01" to { ApiKeysScreen(it) },
    "KEY-02" to { CreateApiKeyScreen(it) },
    "KEY-04" to { ApiKeyDetailScreen(it) },
)

/** Built screens that aren't destinations: sign-in renders outside the shell, KEY-03 is a modal (SecretRevealDialog). */
val screensOutsideShell = setOf("AUTH-01", "AUTH-02", "KEY-03")

private const val DASHBOARD_HOST = "https://dashboard.substratalapps.com"

/**
 * Optional query arguments a screen accepts, encoded in its link as the spec asks ("filters encoded
 * in URL/state for sharing"), e.g. `/admin/audit?target_user_id=usr_1`.
 */
val screenQueryArgs: Map<String, List<String>> = mapOf(
    "AUD-01" to listOf("target_user_id", "request_id", "actor_id", "application_id"),
    "USR-01" to listOf("role_id"),
)

/** The navigation route pattern: path params from the catalog, plus any optional query args. */
private fun routePattern(spec: ScreenSpec): String {
    val query = screenQueryArgs[spec.id].orEmpty()
    return if (query.isEmpty()) spec.navRoute else spec.navRoute + query.joinToString("&", prefix = "?") { "$it={$it}" }
}

@Composable
fun HubNavHost(
    navController: NavHostController,
    appViewModel: AppViewModel,
    rootScreenIds: Set<String>,
    modifier: Modifier = Modifier,
) {
    NavHost(navController, startDestination = ScreenCatalog.byId("APP-01").navRoute, modifier = modifier) {
        ScreenCatalog.all.forEach { spec ->
            val pattern = routePattern(spec)
            composable(
                route = pattern,
                arguments = spec.pathParameters.map { navArgument(it) { type = NavType.StringType } } +
                    screenQueryArgs[spec.id].orEmpty().map {
                        navArgument(it) { type = NavType.StringType; nullable = true; defaultValue = null }
                    },
                deepLinks = if (spec.isOverlay) emptyList() else listOf(
                    // substratal://admin/users/usr_123 ; the root route is substratal://home
                    navDeepLink { uriPattern = "substratal://$pattern" },
                    navDeepLink { uriPattern = "$DASHBOARD_HOST${if (spec.route == "/") "/" else "/$pattern"}" },
                ),
            ) { entry ->
                val context = ScreenContext(spec, entry, navController, appViewModel, spec.id in rootScreenIds)
                val capabilities by appViewModel.capabilities.collectAsStateWithLifecycle()
                val content = implementedScreens[spec.id]
                when {
                    !capabilities.screenEnabled(spec.id) -> FeatureOffScreen(context)
                    content != null -> content(context)
                    else -> PlaceholderScreen(context)
                }
            }
        }
        composable(HELP_ROUTE) { HelpScreen(onBack = { navController.popBackStack() }) }
    }
}

/** Fills `{param}` placeholders, adds any query args the screen accepts, and navigates. */
fun NavHostController.navigateToScreen(spec: ScreenSpec, vararg args: Pair<String, String>) {
    var route = spec.navRoute
    val query = mutableListOf<String>()
    args.forEach { (k, v) ->
        when (k) {
            in spec.pathParameters -> route = route.replace("{$k}", Uri.encode(v))
            in screenQueryArgs[spec.id].orEmpty() -> query += "$k=${Uri.encode(v)}"
        }
    }
    navigate(if (query.isEmpty()) route else route + query.joinToString("&", prefix = "?"))
}

/** Switches top-level destination, keeping each destination's back stack (Material guidance). */
fun NavHostController.switchTo(spec: ScreenSpec) {
    navigate(spec.navRoute) {
        popUpTo(graph.startDestinationId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
