package com.substratalapps.hub.feature.users

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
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
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.substratalapps.hub.navigation.ScreenContext
import com.substratalapps.hub.network.Session
import com.substratalapps.hub.network.SubstratalApi
import com.substratalapps.hub.network.apiCall
import com.substratalapps.hub.network.noContent
import com.substratalapps.hub.ui.common.CursorListContent
import com.substratalapps.hub.ui.common.CursorPager
import com.substratalapps.hub.ui.common.ScreenScaffold
import com.substratalapps.hub.ui.common.errorMessage
import com.substratalapps.hub.ui.common.formatTimestamp
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** USR-04 User — Sessions: where they're signed in; revoke one, or sign them out everywhere. */
@HiltViewModel
class UserSessionsViewModel @Inject constructor(
    private val api: SubstratalApi,
    savedState: SavedStateHandle,
) : ViewModel() {
    val userId: String = checkNotNull(savedState["userId"])
    val pager = CursorPager(viewModelScope) { cursor -> api.listSessions(userId, cursor = cursor) }
    private val messages = Channel<String>(Channel.BUFFERED)
    val snackbar = messages.receiveAsFlow()

    init { pager.reload() }

    fun revoke(session: Session) = act { noContent { api.revokeSession(userId, session.id) }; "Session ended." }

    /** COPY "Sign out everywhere (staff)": their account stays active; every session ends. */
    fun revokeAll() = act {
        val revoked = apiCall { api.revokeAllSessions(userId) }.revoked
        if (revoked == 1) "1 session ended." else "$revoked sessions ended."
    }

    private fun act(block: suspend () -> String) {
        viewModelScope.launch {
            messages.send(runCatching { block() }.getOrElse(::errorMessage))
            pager.reload()
        }
    }
}

@Composable
fun UserSessionsScreen(screen: ScreenContext, viewModel: UserSessionsViewModel = hiltViewModel()) {
    val state by viewModel.pager.state.collectAsStateWithLifecycle()
    val capabilities by screen.appViewModel.capabilities.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirmAll by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.snackbar.collect { snackbar.showSnackbar(it) } }

    ScreenScaffold(
        screen,
        floatingActionButton = {
            if (capabilities.canManageUsers && state.items.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { confirmAll = true },
                    icon = { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null) },
                    text = { Text("Sign out everywhere") },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            CursorListContent(
                state = state,
                padding = padding,
                emptyTitle = "No active sessions",
                emptyBody = "They aren't signed in anywhere.",
                onRetry = { viewModel.pager.reload() },
                onRefresh = { viewModel.pager.reload(pullToRefresh = true) },
                onLoadMore = viewModel.pager::loadMore,
                header = { item { UserTabs(screen, viewModel.userId, selected = "USR-04") } },
            ) { sessions ->
                items(sessions, key = { it.id }) { session ->
                    ListItem(
                        headlineContent = { Text(session.userAgent ?: "Unknown device") },
                        supportingContent = {
                            Text(
                                listOfNotNull(
                                    session.ipAddress,
                                    formatTimestamp(session.lastSeenAt)?.let { "last active $it" },
                                    session.amr.takeIf { it.isNotEmpty() }?.joinToString(prefix = "signed in with "),
                                ).joinToString(" · "),
                            )
                        },
                        trailingContent = {
                            if (capabilities.canManageUsers) TextButton(onClick = { viewModel.revoke(session) }) { Text("Revoke") }
                        },
                    )
                    HorizontalDivider()
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(padding))
        }
    }

    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text("Sign them out everywhere?") },
            text = {
                Text("Every session they have ends now, on every device, and their push notifications stop until they sign in again. Their account stays active.")
            },
            confirmButton = { TextButton(onClick = { confirmAll = false; viewModel.revokeAll() }) { Text("Sign out everywhere") } },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("Cancel") } },
        )
    }
}
