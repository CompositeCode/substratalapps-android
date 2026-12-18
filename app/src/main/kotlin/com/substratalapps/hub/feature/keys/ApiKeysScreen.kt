package com.substratalapps.hub.feature.keys

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.substratalapps.hub.designsystem.IdText
import com.substratalapps.hub.designsystem.Metrics
import com.substratalapps.hub.designsystem.StatusBadge
import com.substratalapps.hub.navigation.ScreenContext
import com.substratalapps.hub.network.ApiKey
import com.substratalapps.hub.network.SubstratalApi
import com.substratalapps.hub.ui.common.CursorListContent
import com.substratalapps.hub.ui.common.CursorPager
import com.substratalapps.hub.ui.common.ScreenScaffold
import com.substratalapps.hub.ui.common.formatTimestamp
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import javax.inject.Inject

data class KeyFilters(val query: String = "", val mode: String? = null, val intendedUse: String? = null, val includeRevoked: Boolean = false)

/** KEY-01 API keys: service and agent credentials the caller can manage. */
@HiltViewModel
class ApiKeysViewModel @Inject constructor(private val api: SubstratalApi) : ViewModel() {
    val filters = MutableStateFlow(KeyFilters())
    val total = MutableStateFlow<Pair<Int?, Boolean>>(null to false)

    val pager = CursorPager(viewModelScope) { cursor ->
        val f = filters.value
        api.listApiKeys(
            cursor = cursor,
            include = if (cursor == null) "total" else null,
            query = f.query.trim().ifBlank { null },
            mode = f.mode,
            intendedUse = f.intendedUse,
            includeInactive = f.includeRevoked.takeIf { it },
        ).also { if (cursor == null) total.value = it.page.total to it.page.totalCapped }
    }

    init {
        pager.reload()
        @OptIn(FlowPreview::class)
        viewModelScope.launch { filters.drop(1).debounce(300).collect { pager.reload() } }
    }
}

@Composable
fun ApiKeysScreen(screen: ScreenContext, viewModel: ApiKeysViewModel = hiltViewModel()) {
    val state by viewModel.pager.state.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val total by viewModel.total.collectAsStateWithLifecycle()
    val update = { change: (KeyFilters) -> KeyFilters -> viewModel.filters.value = change(viewModel.filters.value) }

    ScreenScaffold(
        screen,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { screen.navigate("KEY-02") },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Create key") },
            )
        },
    ) { padding ->
        CursorListContent(
            state = state,
            padding = padding,
            emptyTitle = if (filters == KeyFilters()) "No API keys yet" else "No matching keys",
            emptyBody = "Keys let a server or an agent call the API. Create one for each service.",
            onRetry = { viewModel.pager.reload() },
            onRefresh = { viewModel.pager.reload(pullToRefresh = true) },
            onLoadMore = viewModel.pager::loadMore,
            header = {
                item {
                    Column(Modifier.padding(horizontal = Metrics.marginCompact, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = filters.query,
                            onValueChange = { v -> update { it.copy(query = v) } },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            placeholder = { Text("Search by name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("live" to "Live", "test" to "Test").forEach { (v, label) ->
                                FilterChip(filters.mode == v, { update { it.copy(mode = if (it.mode == v) null else v) } }, label = { Text(label) })
                            }
                            listOf("service" to "Services", "agent" to "Agents").forEach { (v, label) ->
                                FilterChip(filters.intendedUse == v, { update { it.copy(intendedUse = if (it.intendedUse == v) null else v) } }, label = { Text(label) })
                            }
                            FilterChip(filters.includeRevoked, { update { it.copy(includeRevoked = !it.includeRevoked) } }, label = { Text("Include revoked") })
                        }
                        total.first?.let { n ->
                            Text(if (total.second) "10,000+ keys" else if (n == 1) "1 key" else "%,d keys".format(n), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            },
        ) { keys ->
            items(keys, key = { it.id }) { key ->
                KeyRow(key) { screen.navigate("KEY-04", "keyId" to key.id) }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun KeyRow(key: ApiKey, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(key.name) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    listOfNotNull(
                        if (key.scope == "platform") "Platform" else key.scope,
                        if (key.intendedUse == "agent") "Agent" else "Service",
                        key.secretHint,
                        formatTimestamp(key.lastUsedAt)?.let { "used $it" } ?: "never used",
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                )
                IdText(key.id)
            }
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (key.revoked) StatusBadge("api_key.status", "revoked") else StatusBadge("api_key.status", "active")
                if (key.mode == "test") StatusBadge("mode", "Test")
            }
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
