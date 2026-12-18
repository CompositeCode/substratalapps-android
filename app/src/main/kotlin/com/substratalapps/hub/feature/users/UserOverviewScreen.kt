package com.substratalapps.hub.feature.users

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.substratalapps.hub.network.ApiException
import com.substratalapps.hub.network.Profile
import com.substratalapps.hub.network.SubstratalApi
import com.substratalapps.hub.network.User
import com.substratalapps.hub.network.UserPatch
import com.substratalapps.hub.network.Versioned
import com.substratalapps.hub.network.apiCall
import com.substratalapps.hub.network.noContent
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

data class UserOverviewState(
    val user: Versioned<User>? = null,
    val profile: Profile? = null,
    val loading: Boolean = true,
    val error: Throwable? = null,
    val busy: Boolean = false,
)

/** USR-03 User — Overview: one person's account state and the everyday administrative actions. */
@HiltViewModel
class UserOverviewViewModel @Inject constructor(
    private val api: SubstratalApi,
    savedState: SavedStateHandle,
) : ViewModel() {
    val userId: String = checkNotNull(savedState["userId"])
    private val state = MutableStateFlow(UserOverviewState())
    val ui: StateFlow<UserOverviewState> = state.asStateFlow()
    private val messages = Channel<String>(Channel.BUFFERED)
    val snackbar = messages.receiveAsFlow()

    init { load() }

    fun load() {
        state.value = state.value.copy(loading = state.value.user == null, error = null)
        viewModelScope.launch {
            runCatching { versioned { api.getUserVersioned(userId) } }
                .onSuccess { user ->
                    // A User without a Profile yet is normal; the header falls back to the email.
                    val profile = runCatching { apiCall { api.getProfile(userId) } }.getOrNull()
                    state.value = UserOverviewState(user = user, profile = profile, loading = false)
                }
                .onFailure { state.value = state.value.copy(loading = false, error = it) }
        }
    }

    /** Reactivate a suspended User, or restore a deleted one (`PATCH status=active` with `If-Match`). */
    fun reactivate() = act("Reactivated.") {
        val current = checkNotNull(state.value.user)
        val updated = versioned { api.patchUser(userId, current.etag, UserPatch(status = "active")) }
        state.value = state.value.copy(user = updated)
    }

    fun resendInvitation() = act("Invitation sent.") { noContent { api.resendInvitation(userId) } }

    fun resetTwoFactor() = act("Two-factor reset. They'll set it up again at their next sign-in.") {
        noContent { api.resetMfa(userId) }
        load()
    }

    private fun act(success: String, block: suspend () -> Unit) {
        if (state.value.busy) return
        state.value = state.value.copy(busy = true)
        viewModelScope.launch {
            val error = runCatching { block() }.exceptionOrNull()
            state.value = state.value.copy(busy = false)
            if (error == null) {
                messages.send(success)
            } else {
                messages.send(
                    when ((error as? ApiException)?.code) {
                        "mfa_not_enabled" -> "Two-factor is already off."
                        "invalid_status_transition" -> "They're not waiting on an invitation any more."
                        else -> errorMessage(error)
                    },
                )
                // A stale ETag means someone else changed them: show the current state (Reload).
                if ((error as? ApiException)?.code == "version_conflict") load()
            }
        }
    }
}

/** The person's tabs (USR-03): each is its own screen, so it has its own link. */
private val userTabs = listOf(
    "USR-03" to "Overview", "ACX-01" to "Access", "ROL-04" to "Roles",
    "USR-04" to "Sessions", "NTF-05" to "Notifications", "AUD-01" to "Activity",
)

@Composable
internal fun UserTabs(screen: ScreenContext, userId: String, selected: String) {
    val capabilities by screen.appViewModel.capabilities.collectAsStateWithLifecycle()
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Metrics.marginCompact, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        userTabs.filter { (id, _) -> capabilities.screenEnabled(id) }.forEach { (id, label) ->
            FilterChip(
                selected = id == selected,
                onClick = { if (id != selected) screen.navigate(id, "userId" to userId) },
                label = { Text(label) },
            )
        }
    }
}

@Composable
fun UserOverviewScreen(screen: ScreenContext, viewModel: UserOverviewViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val capabilities by screen.appViewModel.capabilities.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmResetMfa by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.snackbar.collect { snackbar.showSnackbar(it) } }

    val user = ui.user?.value
    val name = ui.profile?.displayName ?: user?.email ?: viewModel.userId
    val canManage = capabilities.canManageUsers

    ScreenScaffold(
        screen,
        title = name,
        actions = {
            if (canManage && user != null) {
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More actions") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (user.status == "active") {
                            DropdownMenuItem(text = { Text("Suspend") }, onClick = {
                                menuOpen = false
                                screen.navigate("USR-05", "userId" to user.id)
                            })
                        }
                        if (user.status == "suspended" || user.status == "deleted") {
                            DropdownMenuItem(text = { Text(if (user.status == "deleted") "Restore" else "Reactivate") }, onClick = {
                                menuOpen = false
                                viewModel.reactivate()
                            })
                        }
                        if (user.status == "invited") {
                            DropdownMenuItem(text = { Text("Resend invitation") }, onClick = {
                                menuOpen = false
                                viewModel.resendInvitation()
                            })
                        }
                        if (user.mfaEnabled) {
                            DropdownMenuItem(text = { Text("Reset two-factor") }, onClick = {
                                menuOpen = false
                                confirmResetMfa = true
                            })
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                ui.loading -> LoadingState()
                user == null -> ErrorState("Couldn't load this person", errorMessage(ui.error ?: Exception()), viewModel::load)
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    UserTabs(screen, user.id, selected = "USR-03")
                    Column(Modifier.padding(Metrics.marginCompact), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        SectionCard(null) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(name, style = MaterialTheme.typography.titleLarge)
                                if (ui.profile?.displayName != null) Text(user.email.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    StatusBadge("user.status", user.status)
                                    IdText(user.id)
                                }
                                if (user.mfaEnrollmentRequired) {
                                    AssistChip(onClick = {}, label = { Text("Staff access starts once they turn on two-step verification") })
                                }
                            }
                        }
                        SectionCard("Account") {
                            Column {
                                Fact("Email", user.email?.let { it + if (user.emailVerified) " (verified)" else " (not verified)" })
                                Fact("Changing email to", user.pendingEmail)
                                Fact("Two-factor", if (user.mfaEnabled) "On" else "Off")
                                Fact("Plan", user.plan?.replaceFirstChar { it.uppercase() })
                                Fact("Plan from", user.planSources.joinToString { if (it.type == "user") "Their own subscription" else "Organization ${it.id}" }.ifBlank { null })
                                HorizontalDivider()
                                Fact("Created", formatTimestamp(user.createdAt))
                                Fact("Last sign-in", formatTimestamp(user.lastLoginAt) ?: "Never")
                                Fact("Signed up through", user.signupApplicationId)
                                if (user.testMode) Fact("Test account, expires", formatTimestamp(user.expiresAt))
                            }
                        }
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }

    if (confirmResetMfa) {
        AlertDialog(
            onDismissRequest = { confirmResetMfa = false },
            title = { Text("Reset two-factor for $name?") },
            text = { Text("This removes their authenticator app and every passkey. Make sure you've confirmed who they are.") },
            confirmButton = {
                TextButton(onClick = { confirmResetMfa = false; viewModel.resetTwoFactor() }) { Text("Reset two-factor") }
            },
            dismissButton = { TextButton(onClick = { confirmResetMfa = false }) { Text("Cancel") } },
        )
    }
}
