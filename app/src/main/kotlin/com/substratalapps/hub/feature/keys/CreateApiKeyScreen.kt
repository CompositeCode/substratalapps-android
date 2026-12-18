package com.substratalapps.hub.feature.keys

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.substratalapps.hub.data.CapabilitiesRepository
import com.substratalapps.hub.data.SessionRepository
import com.substratalapps.hub.designsystem.Metrics
import com.substratalapps.hub.designsystem.SectionCard
import com.substratalapps.hub.navigation.ScreenContext
import com.substratalapps.hub.network.ApiKey
import com.substratalapps.hub.network.ApiKeyCreate
import com.substratalapps.hub.network.Permission
import com.substratalapps.hub.network.SubstratalApi
import com.substratalapps.hub.network.apiCall
import com.substratalapps.hub.ui.common.ConfirmItsYouDialog
import com.substratalapps.hub.ui.common.ScreenScaffold
import com.substratalapps.hub.ui.common.SecretRevealDialog
import com.substratalapps.hub.ui.common.StepUpController
import com.substratalapps.hub.ui.common.errorMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import javax.inject.Inject

data class KeyForm(
    val name: String = "",
    val scope: String? = null,
    val mode: String = "live",
    val intendedUse: String = "service",
    val restrictDestructive: Boolean = false,
    val permissions: Set<String> = emptySet(),
    val expiresInDays: Int? = null,
    val rateLimit: String = "",
) {
    val rateLimitValue: Int? get() = rateLimit.toIntOrNull()
    val valid: Boolean
        get() = name.isNotBlank() && scope != null && permissions.isNotEmpty() &&
            (rateLimit.isBlank() || rateLimitValue in 1..10_000)
}

data class CreateKeyState(
    val scopes: List<Pair<String, String>> = emptyList(),
    val permissions: List<Permission> = emptyList(),
    val busy: Boolean = false,
    /** The new key, with its secret, until the reveal is closed. Never stored anywhere else. */
    val created: ApiKey? = null,
)

/** KEY-02 Create API key: least-privilege by default; the secret appears once (KEY-03). */
@HiltViewModel
class CreateApiKeyViewModel @Inject constructor(
    private val api: SubstratalApi,
    private val capabilities: CapabilitiesRepository,
    sessions: SessionRepository,
) : ViewModel() {
    val stepUp = StepUpController(viewModelScope, sessions)
    val form = MutableStateFlow(KeyForm())
    private val state = MutableStateFlow(CreateKeyState())
    val ui: StateFlow<CreateKeyState> = state.asStateFlow()
    private val messages = Channel<String>(Channel.BUFFERED)
    val snackbar = messages.receiveAsFlow()

    /** Only platform `api_keys.manage` may create platform keys or set a rate limit. */
    val isPlatformAdmin: Boolean get() = capabilities.capabilities.value.canManageApiKeys

    init {
        // Rights decide which scopes are offered. Follow them rather than reading once: a cold-start
        // link can open this screen while they're still loading.
        viewModelScope.launch {
            capabilities.capabilities
                .filter { it.loaded }
                .map { it.canManageApiKeys to it.ownedAppIds }
                .distinctUntilChanged()
                .collectLatest { (platformAdmin, _) ->
                    val apps = runCatching {
                        apiCall { api.listApplications(limit = 100, owned = if (platformAdmin) null else true) }.data
                    }.getOrDefault(emptyList())
                    val scopes = (if (platformAdmin) listOf("platform" to "Platform (every app)") else emptyList()) + apps.map { it.id to it.name }
                    state.value = state.value.copy(scopes = scopes)
                    if (form.value.scope !in scopes.map { it.first }) scopes.firstOrNull()?.let { setScope(it.first) }
                }
        }
    }

    fun setScope(scope: String) {
        form.value = form.value.copy(scope = scope, permissions = emptySet())
        viewModelScope.launch {
            val permissions = runCatching { apiCall { api.listPermissions(scope) }.data }.getOrDefault(emptyList())
            state.value = state.value.copy(permissions = permissions)
        }
    }

    /** Agent keys default to blocking destructive operations (API Keys → restrict_destructive). */
    fun setIntendedUse(use: String) {
        form.value = form.value.copy(intendedUse = use, restrictDestructive = use == "agent")
    }

    fun create() {
        val f = form.value
        if (!f.valid || state.value.busy) return
        state.value = state.value.copy(busy = true)
        val body = ApiKeyCreate(
            name = f.name.trim(),
            scope = checkNotNull(f.scope),
            permissions = f.permissions.sorted(),
            mode = f.mode,
            intendedUse = f.intendedUse,
            restrictDestructive = f.restrictDestructive,
            expiresAt = f.expiresInDays?.let { Instant.now().plus(Duration.ofDays(it.toLong())).toString() },
            rateLimitPerMinute = f.rateLimitValue.takeIf { isPlatformAdmin },
        )
        viewModelScope.launch {
            // A platform-scoped key needs step-up; if asked, the dialog retries this same request.
            runCatching { stepUp.run { state.value = state.value.copy(created = apiCall { api.createApiKey(body) }) } }
                .onFailure { messages.send(errorMessage(it)) }
            state.value = state.value.copy(busy = false)
        }
    }

    fun onStepUpFailed(error: Throwable) {
        viewModelScope.launch { messages.send(errorMessage(error)) }
    }

    /** After the reveal: forget the secret, hand back the key's id. */
    fun revealDone(): String? {
        val id = state.value.created?.id
        state.value = state.value.copy(created = null)
        return id
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateApiKeyScreen(screen: ScreenContext, viewModel: CreateApiKeyViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val form by viewModel.form.collectAsStateWithLifecycle()
    val capabilities by screen.appViewModel.capabilities.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val update = { change: (KeyForm) -> KeyForm -> viewModel.form.value = change(viewModel.form.value) }
    LaunchedEffect(Unit) { viewModel.snackbar.collect { snackbar.showSnackbar(it) } }

    ScreenScaffold(screen, snackbarHostState = snackbar) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(Metrics.marginCompact),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = form.name,
                onValueChange = { v -> update { it.copy(name = v.take(100)) } },
                label = { Text("Name") },
                supportingText = { Text("What uses it, e.g. \"TimeTrack backend\"") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            var scopeOpen by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(expanded = scopeOpen, onExpandedChange = { scopeOpen = it }) {
                OutlinedTextField(
                    value = ui.scopes.firstOrNull { it.first == form.scope }?.second ?: "",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Scope") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(scopeOpen) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(expanded = scopeOpen, onDismissRequest = { scopeOpen = false }) {
                    ui.scopes.forEach { (id, label) ->
                        DropdownMenuItem(text = { Text(label) }, onClick = { scopeOpen = false; viewModel.setScope(id) })
                    }
                }
            }

            SectionCard("Mode") {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val modes = listOf("live" to "Live", "test" to "Test")
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        modes.forEachIndexed { i, (v, label) ->
                            SegmentedButton(form.mode == v, { update { it.copy(mode = v) } }, SegmentedButtonDefaults.itemShape(i, modes.size)) { Text(label) }
                        }
                    }
                    Text("Fixed once the key is created. Test keys only see test data.", style = MaterialTheme.typography.bodySmall)
                }
            }

            SectionCard("Used by") {
                Column {
                    listOf("service" to "A service (a backend or job)", "agent" to "An AI agent").forEach { (v, label) ->
                        Row(
                            Modifier.fillMaxWidth().selectable(form.intendedUse == v, role = Role.RadioButton) { viewModel.setIntendedUse(v) }.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = form.intendedUse == v, onClick = null)
                            Text(label, Modifier.padding(start = 12.dp))
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().toggleable(form.restrictDestructive, role = Role.Switch) { on -> update { it.copy(restrictDestructive = on) } }.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Block destructive operations")
                            Text("Deleting, revoking and suspending are refused for this key.", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = form.restrictDestructive, onCheckedChange = null)
                    }
                }
            }

            SectionCard("Permissions") {
                Column {
                    if (ui.permissions.isEmpty()) Text("Choose a scope to see its permissions.", Modifier.padding(16.dp))
                    ui.permissions.forEach { permission ->
                        val checked = permission.key in form.permissions
                        Row(
                            Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) { on ->
                                update { it.copy(permissions = if (on) it.permissions + permission.key else it.permissions - permission.key) }
                            }.padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(permission.key, style = MaterialTheme.typography.bodyMedium)
                                permission.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                }
            }

            SectionCard("Expires") {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(null to "Never", 30 to "30 days", 90 to "90 days", 365 to "1 year").forEach { (days, label) ->
                        androidx.compose.material3.FilterChip(form.expiresInDays == days, { update { it.copy(expiresInDays = days) } }, label = { Text(label) })
                    }
                }
            }

            if (capabilities.canManageApiKeys) {
                OutlinedTextField(
                    value = form.rateLimit,
                    onValueChange = { v -> update { it.copy(rateLimit = v.filter(Char::isDigit).take(5)) } },
                    label = { Text("Rate limit per minute (optional)") },
                    supportingText = { Text("1–10,000. Empty uses the default of 100.") },
                    isError = form.rateLimit.isNotBlank() && form.rateLimitValue !in 1..10_000,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                Button(onClick = viewModel::create, enabled = form.valid && !ui.busy) { Text("Create key") }
            }
        }
    }

    ConfirmItsYouDialog(viewModel.stepUp, viewModel::onStepUpFailed)
    ui.created?.let { key ->
        SecretRevealDialog(
            title = "Your new key",
            secret = checkNotNull(key.secret),
            explanation = "Copy this secret now and store it in your secret manager. You won't be able to see it again.",
            onDone = {
                viewModel.revealDone()?.let { id ->
                    screen.back()
                    screen.navigate("KEY-04", "keyId" to id)
                }
            },
        )
    }
}
