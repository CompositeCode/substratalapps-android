package com.substratalapps.hub.feature.access

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.substratalapps.hub.designsystem.StatusBadge
import com.substratalapps.hub.navigation.ScreenContext
import com.substratalapps.hub.network.Entitlement
import com.substratalapps.hub.network.SubstratalApi
import com.substratalapps.hub.network.versioned
import com.substratalapps.hub.ui.common.Fact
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

data class EntitlementState(val entitlement: Entitlement? = null, val loading: Boolean = true, val error: Throwable? = null, val busy: Boolean = false)

/** ACX-03 Turn off / edit access, opened by its own link (`/admin/entitlements/:entId`). */
@HiltViewModel
class EntitlementViewModel @Inject constructor(
    private val api: SubstratalApi,
    private val access: EntitlementSwitch,
    savedState: SavedStateHandle,
) : ViewModel() {
    private val id: String = checkNotNull(savedState["entId"])
    private val state = MutableStateFlow(EntitlementState())
    val ui: StateFlow<EntitlementState> = state.asStateFlow()
    private val messages = Channel<String>(Channel.BUFFERED)
    val snackbar = messages.receiveAsFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            state.value = runCatching { versioned { api.getEntitlementVersioned(id) }.value }
                .fold({ EntitlementState(it, loading = false) }, { EntitlementState(loading = false, error = it) })
        }
    }

    fun set(status: String, reason: String?) {
        state.value = state.value.copy(busy = true)
        viewModelScope.launch {
            runCatching { access.set(id, status, reason) }
                .onSuccess { state.value = EntitlementState(it, loading = false); messages.send(if (status == "active") "Turned on." else "Turned off.") }
                .onFailure { state.value = state.value.copy(busy = false); messages.send(errorMessage(it)) }
        }
    }
}

@Composable
fun EntitlementScreen(screen: ScreenContext, viewModel: EntitlementViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var reason by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { viewModel.snackbar.collect { snackbar.showSnackbar(it) } }

    ScreenScaffold(screen, title = "Access") { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val entitlement = ui.entitlement
            when {
                ui.loading -> LoadingState()
                entitlement == null -> ErrorState("Couldn't load this access", errorMessage(ui.error ?: Exception()), viewModel::load)
                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Metrics.marginCompact),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    SectionCard(null) {
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusBadge("entitlement.resolved_status", entitlement.status)
                                IdText(entitlement.id)
                            }
                            Fact("App", entitlement.applicationId)
                            Fact("Person", entitlement.userId)
                            Fact("Organization", entitlement.organizationId)
                            Fact("Source", sourceLabel(entitlement.source))
                            Fact("Order", entitlement.orderId)
                            Fact("Starts", formatTimestamp(entitlement.startsAt))
                            Fact("Ends", formatTimestamp(entitlement.endsAt))
                            Fact("Turned off because", entitlement.disabledReason)
                        }
                    }
                    when (entitlement.status) {
                        "active" -> {
                            OutlinedTextField(
                                value = reason,
                                onValueChange = { reason = it.take(255) },
                                label = { Text("Reason (optional, for the audit log)") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(onClick = { viewModel.set("disabled", reason.trim().ifBlank { null }) }, enabled = !ui.busy) { Text("Turn off") }
                        }
                        "disabled" -> Button(onClick = { viewModel.set("active", null) }, enabled = !ui.busy) { Text("Turn on") }
                        else -> Text("This access has ${entitlement.status}, so it can't be switched. Grant access again instead.")
                    }
                    if (entitlement.platformManaged) {
                        Text("Managed by Substratal. You can only turn it off or back on.")
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}
