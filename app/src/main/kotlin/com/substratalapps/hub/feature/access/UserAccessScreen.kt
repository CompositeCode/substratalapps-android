package com.substratalapps.hub.feature.access

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.substratalapps.hub.data.CapabilitiesRepository
import com.substratalapps.hub.designsystem.EmptyState
import com.substratalapps.hub.designsystem.ErrorState
import com.substratalapps.hub.designsystem.LoadingState
import com.substratalapps.hub.designsystem.StatusBadge
import com.substratalapps.hub.feature.users.UserTabs
import com.substratalapps.hub.navigation.ScreenContext
import com.substratalapps.hub.network.Entitlement
import com.substratalapps.hub.network.SubstratalApi
import com.substratalapps.hub.network.apiCall
import com.substratalapps.hub.ui.common.ScreenScaffold
import com.substratalapps.hub.ui.common.errorMessage
import com.substratalapps.hub.ui.common.formatTimestamp
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class UserAccessState(
    val apps: List<AppAccess> = emptyList(),
    val personName: String? = null,
    val loading: Boolean = true,
    val error: Throwable? = null,
)

/** Messages for the screen's snackbar; [undo] is offered for 10 s after turning access off. */
data class AccessMessage(val text: String, val undo: Entitlement? = null)

/** ACX-01 User — Access: one row per app, the switch on the personal path, and every path. */
@HiltViewModel
class UserAccessViewModel @Inject constructor(
    private val api: SubstratalApi,
    private val access: EntitlementSwitch,
    private val capabilities: CapabilitiesRepository,
    savedState: SavedStateHandle,
) : ViewModel() {
    val userId: String = checkNotNull(savedState["userId"])
    private val state = MutableStateFlow(UserAccessState())
    val ui: StateFlow<UserAccessState> = state.asStateFlow()
    private val messages = Channel<AccessMessage>(Channel.BUFFERED)
    val snackbar = messages.receiveAsFlow()

    init { load() }

    fun load() {
        state.value = state.value.copy(loading = state.value.apps.isEmpty(), error = null)
        viewModelScope.launch {
            runCatching {
                val entitlements = allPages { cursor -> api.listUserEntitlements(userId, cursor = cursor) }
                val names = runCatching { allPages { cursor -> api.listApplications(limit = 100, cursor = cursor) } }
                    .getOrDefault(emptyList()).associate { it.id to it.name }
                val person = runCatching { apiCall { api.getUser(userId) }.email }.getOrNull()
                val apps = entitlements.groupBy { it.applicationId }
                    .map { (appId, paths) -> AppAccess(appId, names[appId] ?: appId, paths) }
                    .sortedBy { it.appName.lowercase() }
                UserAccessState(apps, person, loading = false)
            }.onSuccess { state.value = it }
                .onFailure { state.value = state.value.copy(loading = false, error = it) }
        }
    }

    /** Can the caller flip this app's switch? `entitlements.manage`, or owning the app. */
    fun canManage(app: AppAccess): Boolean = capabilities.capabilities.value.let {
        it.canManageEntitlements || app.applicationId in it.ownedAppIds
    }

    fun turnOff(entitlement: Entitlement, reason: String?) = change(entitlement, "disabled", reason) {
        AccessMessage("Turned off.", undo = it)
    }

    fun turnOn(entitlement: Entitlement) = change(entitlement, "active", null) { AccessMessage("Turned on.") }

    private fun change(entitlement: Entitlement, status: String, reason: String?, done: (Entitlement) -> AccessMessage) {
        replace(entitlement.copy(status = status, disabledReason = reason)) // Optimistic.
        viewModelScope.launch {
            runCatching { access.set(entitlement.id, status, reason) }
                .onSuccess { replace(it); messages.send(done(it)) }
                .onFailure {
                    replace(entitlement) // Revert.
                    messages.send(AccessMessage(errorMessage(it)))
                }
        }
    }

    private fun replace(updated: Entitlement) {
        state.value = state.value.copy(
            apps = state.value.apps.map { app ->
                if (app.applicationId != updated.applicationId) app
                else app.copy(paths = app.paths.map { if (it.id == updated.id) updated else it })
            },
        )
    }
}

internal suspend fun <T> allPages(fetch: suspend (String?) -> com.substratalapps.hub.network.Page<T>): List<T> {
    val out = mutableListOf<T>()
    var cursor: String? = null
    do {
        val page = apiCall { fetch(cursor) }
        out += page.data
        cursor = page.page.nextCursor
    } while (page.page.hasMore && cursor != null)
    return out
}

@Composable
fun UserAccessScreen(screen: ScreenContext, viewModel: UserAccessViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirming by remember { mutableStateOf<Pair<AppAccess, Entitlement>?>(null) }

    LaunchedEffect(Unit) {
        viewModel.snackbar.collect { message ->
            val result = snackbar.showSnackbar(
                message.text,
                actionLabel = if (message.undo != null) "Undo" else null,
                duration = if (message.undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed && message.undo != null) viewModel.turnOn(message.undo)
        }
    }

    ScreenScaffold(
        screen,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { screen.navigate("ACX-02", "userId" to viewModel.userId) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Grant access") },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                ui.loading -> LoadingState()
                ui.error != null && ui.apps.isEmpty() -> ErrorState("Couldn't load their access", errorMessage(ui.error!!), viewModel::load)
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    item { UserTabs(screen, viewModel.userId, selected = "ACX-01") }
                    if (ui.apps.isEmpty()) {
                        item { EmptyState("No apps yet", "They don't have access to any app. Grant access to add one.", Modifier.padding(top = 48.dp)) }
                    }
                    items(ui.apps, key = { it.applicationId }) { app ->
                        AccessRow(
                            app = app,
                            canManage = viewModel.canManage(app),
                            onSwitch = { entitlement, on -> if (on) viewModel.turnOn(entitlement) else confirming = app to entitlement },
                            onWhy = { screen.navigate("ACX-04", "userId" to viewModel.userId, "appId" to app.applicationId) },
                        )
                        HorizontalDivider()
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }

    confirming?.let { (app, entitlement) ->
        TurnOffDialog(
            appName = app.appName,
            personName = ui.personName ?: "this person",
            onConfirm = { reason -> confirming = null; viewModel.turnOff(entitlement, reason) },
            onDismiss = { confirming = null },
        )
    }
}

@Composable
private fun AccessRow(
    app: AppAccess,
    canManage: Boolean,
    onSwitch: (Entitlement, Boolean) -> Unit,
    onWhy: () -> Unit,
) {
    var expanded by rememberSaveable(app.applicationId) { mutableStateOf(false) }
    val personal = app.personal
    val switchable = personal != null && canManage && personal.status in setOf("active", "disabled")
    Column {
        ListItem(
            headlineContent = { Text(app.appName) },
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StatusBadge("entitlement.resolved_status", app.resolvedStatus)
                    when {
                        personal == null && app.orgPaths.isNotEmpty() -> Text("Via an organization")
                        personal?.platformManaged == true -> Text("Managed by Substratal")
                    }
                }
            },
            trailingContent = {
                if (personal != null) {
                    val on = personal.status == "active"
                    Switch(
                        checked = on,
                        onCheckedChange = null,
                        enabled = switchable,
                        modifier = Modifier.semantics { contentDescription = "Access to ${app.appName}" },
                    )
                }
            },
            modifier = Modifier
                .then(
                    if (switchable && personal != null) {
                        Modifier.toggleable(value = personal.status == "active", role = Role.Switch) { onSwitch(personal, it) }
                            .semantics { stateDescription = if (personal.status == "active") "On" else "Off" }
                    } else {
                        Modifier.clickable { expanded = !expanded }
                    },
                ),
        )
        Row(Modifier.padding(start = 8.dp)) {
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide paths" else "Paths (${app.paths.size})") }
            TextButton(onClick = onWhy) { Text("Why?") }
        }
        AnimatedVisibility(expanded) { PathList(app.paths) }
    }
}

/** Every path to the app: source, status, organization and member decision, dates, reason. */
@Composable
private fun PathList(paths: List<Entitlement>) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        paths.forEach { path ->
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(sourceLabel(path.source), style = MaterialTheme.typography.bodyMedium)
                    StatusBadge("entitlement.resolved_status", path.status)
                }
                val details = listOfNotNull(
                    path.organizationId?.let { "Organization $it" + (path.grantedVia?.memberDecision?.let { d -> " ($d)" } ?: "") },
                    formatTimestamp(path.startsAt)?.let { "from $it" },
                    formatTimestamp(path.endsAt)?.let { "until $it" },
                    path.disabledReason?.let { "Reason: $it" },
                )
                if (details.isNotEmpty()) {
                    Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
