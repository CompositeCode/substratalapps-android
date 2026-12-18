package com.substratalapps.hub.feature.keys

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.substratalapps.hub.data.SessionRepository
import com.substratalapps.hub.designsystem.ErrorState
import com.substratalapps.hub.designsystem.IdText
import com.substratalapps.hub.designsystem.LoadingState
import com.substratalapps.hub.designsystem.Metrics
import com.substratalapps.hub.designsystem.SectionCard
import com.substratalapps.hub.designsystem.StatusBadge
import com.substratalapps.hub.navigation.ScreenContext
import com.substratalapps.hub.network.ApiKey
import com.substratalapps.hub.network.ApiKeyPatch
import com.substratalapps.hub.network.SubstratalApi
import com.substratalapps.hub.network.apiCall
import com.substratalapps.hub.network.noContent
import com.substratalapps.hub.ui.common.ConfirmItsYouDialog
import com.substratalapps.hub.ui.common.Fact
import com.substratalapps.hub.ui.common.ScreenScaffold
import com.substratalapps.hub.ui.common.SecretRevealDialog
import com.substratalapps.hub.ui.common.StepUpController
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

data class KeyDetailState(
    val key: ApiKey? = null,
    val loading: Boolean = true,
    val error: Throwable? = null,
    val busy: Boolean = false,
    /** The rotated secret until the reveal closes. */
    val newSecret: String? = null,
)

/** KEY-04 API key detail: edit name and destructive-operation blocking, rotate, revoke. */
@HiltViewModel
class ApiKeyDetailViewModel @Inject constructor(
    private val api: SubstratalApi,
    sessions: SessionRepository,
    savedState: SavedStateHandle,
) : ViewModel() {
    val keyId: String = checkNotNull(savedState["keyId"])
    val stepUp = StepUpController(viewModelScope, sessions)
    private val state = MutableStateFlow(KeyDetailState())
    val ui: StateFlow<KeyDetailState> = state.asStateFlow()
    private val messages = Channel<String>(Channel.BUFFERED)
    val snackbar = messages.receiveAsFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            state.value = runCatching { apiCall { api.getApiKey(keyId) } }
                .fold({ KeyDetailState(it.withoutSecret(), loading = false) }, { KeyDetailState(loading = false, error = it) })
        }
    }

    fun save(name: String, restrictDestructive: Boolean) {
        val key = state.value.key ?: return
        val patch = ApiKeyPatch(
            name = name.trim().takeIf { it != key.name && it.isNotBlank() },
            restrictDestructive = restrictDestructive.takeIf { it != key.restrictDestructive },
        )
        if (patch == ApiKeyPatch()) return
        act("Saved.") { state.value = state.value.copy(key = apiCall { api.patchApiKey(keyId, patch) }.withoutSecret()) }
    }

    /** Rotation has no overlap: the old secret stops working at once. The new one is shown once. */
    fun rotate() = act(null) {
        val rotated = apiCall { api.rotateApiKey(keyId) }
        state.value = state.value.copy(key = rotated.withoutSecret(), newSecret = rotated.secret)
    }

    fun revoke() = act("Revoked. Calls with this key now fail.") {
        noContent { api.revokeApiKey(keyId) }
        load()
    }

    fun secretShown() {
        state.value = state.value.copy(newSecret = null)
    }

    fun onStepUpFailed(error: Throwable) {
        viewModelScope.launch { messages.send(errorMessage(error)) }
    }

    private fun act(success: String?, block: suspend () -> Unit) {
        if (state.value.busy) return
        state.value = state.value.copy(busy = true)
        viewModelScope.launch {
            runCatching { stepUp.run { block(); success?.let { messages.send(it) } } }
                .onFailure { messages.send(errorMessage(it)) }
            state.value = state.value.copy(busy = false)
        }
    }
}

@Composable
fun ApiKeyDetailScreen(screen: ScreenContext, viewModel: ApiKeyDetailViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirm by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { viewModel.snackbar.collect { snackbar.showSnackbar(it) } }
    val key = ui.key

    ScreenScaffold(screen, title = key?.name ?: screen.spec.title, snackbarHostState = snackbar) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                ui.loading -> LoadingState()
                key == null -> ErrorState("Couldn't load this key", errorMessage(ui.error ?: Exception()), viewModel::load)
                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Metrics.marginCompact),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusBadge("api_key.status", if (key.revoked) "revoked" else "active")
                        if (key.mode == "test") StatusBadge("mode", "Test")
                        IdText(key.id)
                    }
                    if (!key.revoked) EditableFields(key, ui.busy, viewModel::save)
                    SectionCard("Details") {
                        Column {
                            Fact("Scope", if (key.scope == "platform") "Platform (every app)" else key.scope)
                            Fact("Mode", if (key.mode == "test") "Test" else "Live")
                            Fact("Used by", if (key.intendedUse == "agent") "An AI agent" else "A service")
                            Fact("Secret ends in", key.secretHint)
                            Fact("Permissions", key.permissions.joinToString("\n").ifBlank { "None" })
                            Fact("Rate limit", key.rateLimitPerMinute?.let { "$it per minute" } ?: "Default (100 per minute)")
                            Fact("Created", formatTimestamp(key.createdAt))
                            Fact("Created by", key.createdBy?.id)
                            Fact("Last used", formatTimestamp(key.lastUsedAt) ?: "Never")
                            Fact("Expires", formatTimestamp(key.expiresAt) ?: "Never")
                            Fact("Revoked", formatTimestamp(key.revokedAt))
                        }
                    }
                    TextButton(onClick = { screen.navigate("AUD-01", "actor_id" to key.id) }) { Text("Recent activity by this key") }
                    if (!key.revoked) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(onClick = { confirm = "rotate" }, enabled = !ui.busy) { Text("Rotate secret") }
                            OutlinedButton(onClick = { confirm = "revoke" }, enabled = !ui.busy) {
                                Text("Revoke", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    when (confirm) {
        "rotate" -> AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Rotate the secret for ${key?.name}?") },
            text = { Text("The current secret stops working immediately; there's no overlap. Update everything that uses it with the new secret straight away.") },
            confirmButton = { TextButton(onClick = { confirm = null; viewModel.rotate() }) { Text("Rotate") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
        "revoke" -> AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Revoke ${key?.name}?") },
            text = { Text("Every call with this key fails from now on. This can't be undone; create a new key if you need one.") },
            confirmButton = {
                TextButton(onClick = { confirm = null; viewModel.revoke() }) { Text("Revoke", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
    ConfirmItsYouDialog(viewModel.stepUp, viewModel::onStepUpFailed)
    ui.newSecret?.let { secret ->
        SecretRevealDialog(
            title = "New secret for ${key?.name}",
            secret = secret,
            explanation = "The old secret no longer works. Copy this one now; you won't be able to see it again.",
            onDone = viewModel::secretShown,
        )
    }
}

@Composable
private fun EditableFields(key: ApiKey, busy: Boolean, onSave: (String, Boolean) -> Unit) {
    var name by rememberSaveable(key.name) { mutableStateOf(key.name) }
    var restrict by rememberSaveable(key.restrictDestructive) { mutableStateOf(key.restrictDestructive) }
    SectionCard("Settings") {
        Column(Modifier.padding(vertical = 8.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(100) },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            Row(
                Modifier.fillMaxWidth().toggleable(restrict, role = Role.Switch) { restrict = it }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Block destructive operations")
                    Text("Deleting, revoking and suspending are refused for this key.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = restrict, onCheckedChange = null)
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterEnd) {
                Button(
                    onClick = { onSave(name, restrict) },
                    enabled = !busy && name.isNotBlank() && (name.trim() != key.name || restrict != key.restrictDestructive),
                ) { Text("Save") }
            }
        }
    }
}
