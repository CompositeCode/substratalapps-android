package com.substratalapps.hub.feature.roles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.semantics.Role as SemanticRole
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.substratalapps.hub.designsystem.ErrorState
import com.substratalapps.hub.designsystem.IdText
import com.substratalapps.hub.designsystem.LoadingState
import com.substratalapps.hub.designsystem.Metrics
import com.substratalapps.hub.designsystem.SectionCard
import com.substratalapps.hub.navigation.ScreenContext
import com.substratalapps.hub.network.ApiException
import com.substratalapps.hub.network.Permission
import com.substratalapps.hub.network.Role
import com.substratalapps.hub.network.RolePatch
import com.substratalapps.hub.network.SubstratalApi
import com.substratalapps.hub.network.Versioned
import com.substratalapps.hub.network.apiCall
import com.substratalapps.hub.network.noContent
import com.substratalapps.hub.network.versioned
import com.substratalapps.hub.ui.common.ScreenScaffold
import com.substratalapps.hub.ui.common.errorMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RoleDetailState(
    val role: Versioned<Role>? = null,
    val permissions: List<Permission> = emptyList(),
    val loading: Boolean = true,
    val error: Throwable? = null,
    val busy: Boolean = false,
    val deleted: Boolean = false,
)

/** ROL-02 Role detail: description and permissions (If-Match), holders, delete. */
@HiltViewModel
class RoleDetailViewModel @Inject constructor(private val api: SubstratalApi, savedState: SavedStateHandle) : ViewModel() {
    val roleId: String = checkNotNull(savedState["roleId"])
    private val state = MutableStateFlow(RoleDetailState())
    val ui: StateFlow<RoleDetailState> = state.asStateFlow()
    private val messages = Channel<String>(Channel.BUFFERED)
    val snackbar = messages.receiveAsFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            runCatching {
                val role = versioned { api.getRoleVersioned(roleId) }
                val permissions = runCatching { apiCall { api.listPermissions(role.value.scope) }.data }.getOrDefault(emptyList())
                RoleDetailState(role, permissions, loading = false)
            }.onSuccess { state.value = it }.onFailure { state.value = RoleDetailState(loading = false, error = it) }
        }
    }

    fun save(description: String, permissions: Set<String>) {
        val current = state.value.role ?: return
        state.value = state.value.copy(busy = true)
        viewModelScope.launch {
            runCatching {
                versioned { api.patchRole(roleId, current.etag, RolePatch(description = description.trim(), permissions = permissions.sorted())) }
            }.onSuccess {
                state.value = state.value.copy(role = it, busy = false)
                messages.send("Saved. It applies to everyone with this role on their next request.")
            }.onFailure { e ->
                state.value = state.value.copy(busy = false)
                messages.send(
                    when ((e as? ApiException)?.code) {
                        "role_escalation_forbidden" -> "You can't give a role a permission you don't have yourself."
                        "seed_role_immutable" -> "Built-in roles can't be edited."
                        else -> errorMessage(e)
                    },
                )
                if ((e as? ApiException)?.code == "version_conflict") load()
            }
        }
    }

    fun delete() {
        viewModelScope.launch {
            runCatching { noContent { api.deleteRole(roleId) } }
                .onSuccess { state.value = state.value.copy(deleted = true) }
                .onFailure { e ->
                    messages.send(if ((e as? ApiException)?.code == "role_in_use") "Remove everyone from this role first." else errorMessage(e))
                }
        }
    }
}

/** Groups permission keys by their prefix (`users.list` → "users"; `app.timetrack.export` → "app.timetrack"). */
internal fun groupByPrefix(keys: List<Permission>): Map<String, List<Permission>> =
    keys.groupBy { it.key.substringBeforeLast('.', it.key) }.toSortedMap()

@Composable
fun RoleDetailScreen(screen: ScreenContext, viewModel: RoleDetailViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val capabilities by screen.appViewModel.capabilities.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.snackbar.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(ui.deleted) { if (ui.deleted) screen.back() }

    val role = ui.role?.value
    val canEdit = role != null && !role.seed &&
        (capabilities.canManageRoles || (role.scope != "platform" && role.scope in capabilities.ownedAppIds))

    ScreenScaffold(screen, title = role?.name ?: screen.spec.title, snackbarHostState = snackbar) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                ui.loading -> LoadingState()
                role == null -> ErrorState("Couldn't load this role", errorMessage(ui.error ?: Exception()), viewModel::load)
                else -> {
                    var description by rememberSaveable(ui.role?.etag) { mutableStateOf(role.description.orEmpty()) }
                    var selected by rememberSaveable(ui.role?.etag) { mutableStateOf(role.permissions.toSet()) }
                    // Keys the role holds that the scope's list doesn't (yet) describe still show.
                    val known = ui.permissions.map { it.key }.toSet()
                    val all = ui.permissions + role.permissions.filter { it !in known }.map { Permission(it) }
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Metrics.marginCompact),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            IdText(role.id)
                            Text(
                                listOf(
                                    if (role.scope == "platform") "Platform role" else "Role in ${role.scope}",
                                    if (role.assignmentCount == 1) "1 person" else "${role.assignmentCount} people",
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (role.seed) Text("Built-in role: it can't be edited or deleted.", style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { screen.navigate("USR-01", "role_id" to role.id) }) { Text("See who holds this role") }
                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it.take(2000) },
                            label = { Text("Description") },
                            readOnly = !canEdit,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        groupByPrefix(all).forEach { (prefix, permissions) ->
                            SectionCard(prefix) {
                                Column {
                                    permissions.forEach { permission ->
                                        val checked = permission.key in selected
                                        Row(
                                            Modifier.fillMaxWidth()
                                                .toggleable(checked, enabled = canEdit, role = SemanticRole.Checkbox) { on ->
                                                    selected = if (on) selected + permission.key else selected - permission.key
                                                }
                                                .padding(horizontal = 16.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Checkbox(checked = checked, onCheckedChange = null, enabled = canEdit)
                                            Column(Modifier.padding(start = 12.dp)) {
                                                Text(permission.key, style = MaterialTheme.typography.bodyMedium)
                                                permission.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (canEdit) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button(
                                    onClick = { viewModel.save(description, selected) },
                                    enabled = !ui.busy && (description.trim() != role.description.orEmpty() || selected != role.permissions.toSet()),
                                ) { Text("Save") }
                                if (role.assignmentCount == 0) {
                                    OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete role", color = MaterialTheme.colorScheme.error) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${role?.name}?") },
            text = { Text("No one holds it, so nothing changes for anyone. This can't be undone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.delete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
