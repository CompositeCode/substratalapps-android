package com.substratalapps.hub.feature.roles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.substratalapps.hub.data.CapabilitiesRepository
import com.substratalapps.hub.designsystem.IdText
import com.substratalapps.hub.designsystem.Metrics
import com.substratalapps.hub.navigation.ScreenContext
import com.substratalapps.hub.network.Role
import com.substratalapps.hub.network.SubstratalApi
import com.substratalapps.hub.network.apiCall
import com.substratalapps.hub.ui.common.CursorListContent
import com.substratalapps.hub.ui.common.CursorPager
import com.substratalapps.hub.ui.common.ScreenScaffold
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/** ROL-01 Roles: platform roles, or one application's roles. */
@HiltViewModel
class RolesViewModel @Inject constructor(
    private val api: SubstratalApi,
    capabilities: CapabilitiesRepository,
) : ViewModel() {
    /** "platform" or an application id. */
    val scope = MutableStateFlow<String?>(null)
    val apps = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val total = MutableStateFlow<Pair<Int?, Boolean>>(null to false)

    val pager = CursorPager(viewModelScope) { cursor ->
        api.listRoles(scope = checkNotNull(scope.value), limit = 50, cursor = cursor, include = if (cursor == null) "total" else null)
            .also { if (cursor == null) total.value = it.page.total to it.page.totalCapped }
    }

    init {
        // An owner without platform rights sees only App, with their own apps (ROL-01).
        viewModelScope.launch {
            capabilities.capabilities.filter { it.loaded }
                .map { (it.canListUsers || it.canManageRoles) to it.ownedAppIds }
                .distinctUntilChanged()
                .collectLatest { (platformReader, _) ->
                    apps.value = runCatching {
                        apiCall { api.listApplications(limit = 100, owned = if (platformReader) null else true) }.data
                    }.getOrDefault(emptyList()).map { it.id to it.name }
                    if (scope.value == null) setScope(if (platformReader) "platform" else apps.value.firstOrNull()?.first ?: return@collectLatest)
                }
        }
    }

    fun setScope(value: String) {
        scope.value = value
        pager.reload()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RolesScreen(screen: ScreenContext, viewModel: RolesViewModel = hiltViewModel()) {
    val state by viewModel.pager.state.collectAsStateWithLifecycle()
    val scope by viewModel.scope.collectAsStateWithLifecycle()
    val apps by viewModel.apps.collectAsStateWithLifecycle()
    val total by viewModel.total.collectAsStateWithLifecycle()
    val capabilities by screen.appViewModel.capabilities.collectAsStateWithLifecycle()
    val platformReader = capabilities.canListUsers || capabilities.canManageRoles

    ScreenScaffold(screen) { padding ->
        CursorListContent(
            state = state,
            padding = padding,
            emptyTitle = "No roles",
            emptyBody = if (scope == "platform") "There are no platform roles." else "This app hasn't declared any roles.",
            onRetry = { viewModel.pager.reload() },
            onRefresh = { viewModel.pager.reload(pullToRefresh = true) },
            onLoadMore = viewModel.pager::loadMore,
            header = {
                item {
                    Column(Modifier.padding(horizontal = Metrics.marginCompact, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (platformReader) {
                            val options = listOf("platform" to "Platform", "app" to "App")
                            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                options.forEachIndexed { i, (v, label) ->
                                    SegmentedButton(
                                        selected = if (v == "platform") scope == "platform" else scope != "platform",
                                        onClick = { if (v == "platform") viewModel.setScope("platform") else apps.firstOrNull()?.let { viewModel.setScope(it.first) } },
                                        shape = SegmentedButtonDefaults.itemShape(i, options.size),
                                    ) { Text(label) }
                                }
                            }
                        }
                        if (scope != "platform" && apps.isNotEmpty()) {
                            var open by remember { mutableStateOf(false) }
                            ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
                                OutlinedTextField(
                                    value = apps.firstOrNull { it.first == scope }?.second.orEmpty(),
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Application") },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
                                    modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                                )
                                ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                    apps.forEach { (id, name) -> DropdownMenuItem(text = { Text(name) }, onClick = { open = false; viewModel.setScope(id) }) }
                                }
                            }
                        }
                        total.first?.let { n ->
                            Text(if (total.second) "10,000+ roles" else if (n == 1) "1 role" else "%,d roles".format(n), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            },
        ) { roles ->
            items(roles, key = { it.id }) { role ->
                RoleRow(role) { screen.navigate("ROL-02", "roleId" to role.id) }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun RoleRow(role: Role, onClick: () -> Unit) {
    ListItem(
        leadingContent = { if (role.seed) Icon(Icons.Filled.Lock, contentDescription = "Built-in role") },
        headlineContent = { Text(role.name) },
        supportingContent = {
            Column {
                role.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                IdText(role.id)
            }
        },
        trailingContent = { Text(if (role.assignmentCount == 1) "1 person" else "${role.assignmentCount} people", style = MaterialTheme.typography.labelMedium) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
