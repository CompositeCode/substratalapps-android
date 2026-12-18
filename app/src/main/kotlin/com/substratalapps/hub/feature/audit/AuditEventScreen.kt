package com.substratalapps.hub.feature.audit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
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
import com.substratalapps.hub.network.AuditEvent
import com.substratalapps.hub.network.SubstratalApi
import com.substratalapps.hub.network.apiCall
import com.substratalapps.hub.ui.common.ScreenScaffold
import com.substratalapps.hub.ui.common.errorMessage
import com.substratalapps.hub.ui.common.formatTimestamp
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject

data class AuditEventState(val event: AuditEvent? = null, val loading: Boolean = true, val error: Throwable? = null)

/** AUD-02 Audit event: the facts, each id linking to its screen, and a before/after diff. */
@HiltViewModel
class AuditEventViewModel @Inject constructor(private val api: SubstratalApi, savedState: SavedStateHandle) : ViewModel() {
    private val id: String = checkNotNull(savedState["eventId"])
    private val state = MutableStateFlow(AuditEventState())
    val ui: StateFlow<AuditEventState> = state.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            state.value = runCatching { apiCall { api.getAuditEvent(id) } }
                .fold({ AuditEventState(it, loading = false) }, { AuditEventState(loading = false, error = it) })
        }
    }
}

/** A changed key in the diff; null means absent on that side. */
data class FieldChange(val key: String, val before: JsonElement?, val after: JsonElement?)

/** Keys whose values differ between [before] and [after], sorted. */
fun diff(before: JsonObject?, after: JsonObject?): List<FieldChange> =
    ((before?.keys.orEmpty()) + (after?.keys.orEmpty())).toSortedSet()
        .map { FieldChange(it, before?.get(it), after?.get(it)) }
        .filter { it.before != it.after }

/** Where an id of a given type opens in the app: screen id and its path parameter. */
private val targetScreens = mapOf(
    "user" to ("USR-03" to "userId"),
    "entitlement" to ("ACX-03" to "entId"),
    "role" to ("ROL-02" to "roleId"),
    "application" to ("APL-03" to "appId"),
    "api_key" to ("KEY-04" to "keyId"),
    "webhook" to ("WHK-03" to "hookId"),
    "organization" to ("ORG-03" to "orgId"),
)

@Composable
fun AuditEventScreen(screen: ScreenContext, viewModel: AuditEventViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val event = ui.event
    ScreenScaffold(screen, title = event?.let { actionLabel(it.action) } ?: screen.spec.title) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                ui.loading -> LoadingState()
                event == null -> ErrorState("Couldn't load this event", errorMessage(ui.error ?: Exception()), viewModel::load)
                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Metrics.marginCompact),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    SectionCard(null) {
                        Column {
                            LinkFact("When", formatTimestamp(event.timestamp))
                            LinkFact("Action", event.action)
                            LinkFact("By", event.actor?.let { "${actorLabel(it.type)} ${it.id}" }) {
                                event.actor?.let { a -> open(screen, a.type, a.id) }
                            }
                            LinkFact("On", event.target?.let { "${it.type.replace('_', ' ')} ${it.id}" }) {
                                event.target?.let { t -> open(screen, t.type, t.id) }
                            }
                            LinkFact("Person affected", event.targetUserId) { event.targetUserId?.let { open(screen, "user", it) } }
                            LinkFact("App", event.applicationId) { event.applicationId?.let { open(screen, "application", it) } }
                            LinkFact("Organization", event.organizationId) { event.organizationId?.let { open(screen, "organization", it) } }
                            LinkFact("Tenant", event.tenantId)
                            LinkFact("Request ID", event.requestId)
                            IdText(event.id, Modifier.padding(16.dp))
                        }
                    }
                    event.requestId?.let { requestId ->
                        TextButton(onClick = { screen.navigate("AUD-01", "request_id" to requestId) }) {
                            Text("Show all changes from this request")
                        }
                    }
                    val changes = diff(event.before, event.after)
                    if (changes.isNotEmpty()) {
                        SectionCard("What changed") {
                            Column {
                                changes.forEachIndexed { i, change ->
                                    if (i > 0) HorizontalDivider()
                                    ListItem(
                                        headlineContent = { Text(change.key, fontFamily = FontFamily.Monospace) },
                                        supportingContent = {
                                            Column {
                                                Text("Before: ${render(change.before)}", style = MaterialTheme.typography.bodySmall)
                                                Text("After: ${render(change.after)}", style = MaterialTheme.typography.bodySmall)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    } else if (event.before == null && event.after == null) {
                        Text(
                            "No snapshot: archived events keep only who, what and when.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private fun render(value: JsonElement?): String = when (value) {
    null, JsonNull -> "—"
    is JsonPrimitive -> if (value.isString) value.content else value.toString()
    else -> value.toString()
}

private fun open(screen: ScreenContext, type: String, id: String) {
    val (screenId, param) = targetScreens[type] ?: return
    screen.navigate(screenId, param to id)
}

@Composable
private fun LinkFact(label: String, value: String?, onClick: (() -> Unit)? = null) {
    if (value.isNullOrBlank()) return
    ListItem(
        overlineContent = { Text(label) },
        headlineContent = { Text(value, color = if (onClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}
