package com.substratalapps.hub.feature.audit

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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.substratalapps.hub.designsystem.IdText
import com.substratalapps.hub.designsystem.Metrics
import com.substratalapps.hub.navigation.ScreenContext
import com.substratalapps.hub.network.AuditEvent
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
import retrofit2.HttpException
import java.time.Duration
import java.time.Instant
import javax.inject.Inject

/** Time-range presets (AUD-01 filters). null = no lower bound. */
enum class AuditRange(val label: String, val duration: Duration?) {
    HOUR("1 h", Duration.ofHours(1)),
    DAY("24 h", Duration.ofDays(1)),
    WEEK("7 days", Duration.ofDays(7)),
    ALL("All", null),
}

data class AuditFilters(
    val range: AuditRange = AuditRange.ALL,
    val actorType: String? = null,
    val action: String = "",
    val requestId: String = "",
    /** From the link (`?target_user_id=`, the person's Activity tab) or "Show all changes from this request". */
    val targetUserId: String? = null,
    val actorId: String? = null,
    val applicationId: String? = null,
)

/** AUD-01 Audit log: who changed what, when. */
@HiltViewModel
class AuditLogViewModel @Inject constructor(
    private val api: SubstratalApi,
    savedState: SavedStateHandle,
) : ViewModel() {
    val filters = MutableStateFlow(
        AuditFilters(
            targetUserId = savedState["target_user_id"],
            actorId = savedState["actor_id"],
            applicationId = savedState["application_id"],
            requestId = savedState.get<String>("request_id").orEmpty(),
        ),
    )

    /** `page.total` of the first page and the `Audit-Hot-Window-Start` header. */
    val total = MutableStateFlow<Pair<Int?, Boolean>>(null to false)
    val hotWindowStart = MutableStateFlow<String?>(null)

    val pager = CursorPager(viewModelScope) { cursor ->
        val f = filters.value
        val response = api.listAuditEvents(
            cursor = cursor,
            include = if (cursor == null) "total" else null,
            since = f.range.duration?.let { Instant.now().minus(it).toString() },
            actorType = f.actorType,
            actorId = f.actorId,
            action = f.action.trim().ifBlank { null },
            targetUserId = f.targetUserId,
            applicationId = f.applicationId,
            requestId = f.requestId.trim().ifBlank { null },
        )
        if (!response.isSuccessful) throw HttpException(response)
        val page = checkNotNull(response.body())
        if (cursor == null) {
            total.value = page.page.total to page.page.totalCapped
            hotWindowStart.value = response.headers()["Audit-Hot-Window-Start"]
        }
        page
    }

    init {
        pager.reload()
        @OptIn(FlowPreview::class)
        viewModelScope.launch { filters.drop(1).debounce(300).collect { pager.reload() } }
    }

    fun update(change: (AuditFilters) -> AuditFilters) {
        filters.value = change(filters.value)
    }
}

/** Plain-language label for an audit action, e.g. `entitlement.disabled` → "Entitlement disabled". */
internal fun actionLabel(action: String) = action.replace('.', ' ').replace('_', ' ').replaceFirstChar { it.uppercase() }

@Composable
fun AuditLogScreen(screen: ScreenContext, viewModel: AuditLogViewModel = hiltViewModel()) {
    val state by viewModel.pager.state.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val total by viewModel.total.collectAsStateWithLifecycle()
    val hotWindow by viewModel.hotWindowStart.collectAsStateWithLifecycle()

    ScreenScaffold(screen) { padding ->
        CursorListContent(
            state = state,
            padding = padding,
            emptyTitle = "No events",
            emptyBody = "Nothing matches these filters.",
            onRetry = { viewModel.pager.reload() },
            onRefresh = { viewModel.pager.reload(pullToRefresh = true) },
            onLoadMore = viewModel.pager::loadMore,
            header = { item { AuditFiltersBar(filters, total, hotWindow, viewModel::update) } },
        ) { events ->
            items(events, key = { it.id }) { event ->
                AuditRow(event) { screen.navigate("AUD-02", "eventId" to event.id) }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun AuditFiltersBar(
    filters: AuditFilters,
    total: Pair<Int?, Boolean>,
    hotWindowStart: String?,
    update: ((AuditFilters) -> AuditFilters) -> Unit,
) {
    Column(Modifier.padding(horizontal = Metrics.marginCompact, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = filters.action,
            onValueChange = { v -> update { it.copy(action = v) } },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            label = { Text("Action") },
            placeholder = { Text("e.g. entitlement.* or role.assigned") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AuditRange.entries.forEach { r ->
                FilterChip(selected = filters.range == r, onClick = { update { it.copy(range = r) } }, label = { Text(r.label) })
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("user" to "People", "api_key" to "API keys", "system" to "Substratal").forEach { (type, label) ->
                FilterChip(
                    selected = filters.actorType == type,
                    onClick = { update { it.copy(actorType = if (it.actorType == type) null else type) } },
                    label = { Text(label) },
                )
            }
            listOfNotNull(
                filters.targetUserId?.let { "Person $it" to { f: AuditFilters -> f.copy(targetUserId = null) } },
                filters.actorId?.let { "Actor $it" to { f: AuditFilters -> f.copy(actorId = null) } },
                filters.applicationId?.let { "App $it" to { f: AuditFilters -> f.copy(applicationId = null) } },
            ).forEach { (label, clear) ->
                FilterChip(selected = true, onClick = { update(clear) }, label = { Text("$label ✕") })
            }
        }
        OutlinedTextField(
            value = filters.requestId,
            onValueChange = { v -> update { it.copy(requestId = v.take(128)) } },
            label = { Text("Request ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        val (count, capped) = total
        if (count != null) {
            Text(
                if (capped) "10,000+ events" else "%,d events".format(count),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        formatTimestamp(hotWindowStart)?.let {
            Text(
                "Events before $it are archived. Support can retrieve them if needed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AuditRow(event: AuditEvent, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(actionLabel(event.action)) },
        supportingContent = {
            Column {
                Text(
                    listOfNotNull(
                        event.actor?.let { "by ${actorLabel(it.type)} ${it.id}" },
                        event.target?.let { "on ${it.type.replace('_', ' ')} ${it.id}" },
                    ).joinToString(" "),
                    style = MaterialTheme.typography.bodySmall,
                )
                IdText(event.id)
            }
        },
        trailingContent = { Text(formatTimestamp(event.timestamp).orEmpty(), style = MaterialTheme.typography.labelSmall) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

internal fun actorLabel(type: String) = when (type) {
    "user" -> "person"
    "api_key" -> "API key"
    "system" -> "Substratal"
    else -> type
}
