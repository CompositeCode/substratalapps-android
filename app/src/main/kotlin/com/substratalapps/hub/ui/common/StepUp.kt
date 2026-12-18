package com.substratalapps.hub.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.substratalapps.hub.data.SessionRepository
import com.substratalapps.hub.network.ApiException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Step-up for operations the API marks `x-substratal-step-up` (GLB-03 "Confirm it's you"). Run the
 * operation through [run]: on `403 reauthentication_required` it holds the operation, the screen
 * shows [ConfirmItsYouDialog], and a successful [confirm] retries it with the fresh token.
 */
class StepUpController(private val scope: CoroutineScope, private val sessions: SessionRepository) {
    private val pending = MutableStateFlow<(suspend () -> Unit)?>(null)
    val awaiting: StateFlow<(suspend () -> Unit)?> = pending.asStateFlow()
    private val errorState = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = errorState.asStateFlow()

    /** Runs [block]; returns false when it's waiting for step-up instead. Other errors are rethrown. */
    suspend fun run(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: ApiException) {
        if (e.code != "reauthentication_required") throw e
        errorState.value = null
        pending.value = block
        false
    }

    fun confirm(code: String, useRecoveryCode: Boolean, onFailure: (Throwable) -> Unit) {
        val retry = pending.value ?: return
        scope.launch {
            runCatching {
                if (useRecoveryCode) sessions.reauthenticate(null, code.trim()) else sessions.reauthenticate(code.trim(), null)
            }.onSuccess {
                pending.value = null
                runCatching { retry() }.onFailure(onFailure)
            }.onFailure {
                errorState.value = when ((it as? ApiException)?.code) {
                    "invalid_mfa_code" -> "That code didn't work. Check your authenticator app and try again."
                    "mfa_not_enabled" -> "Turn on two-factor in Account › Security first, then try again."
                    else -> errorMessage(it)
                }
            }
        }
    }

    fun cancel() {
        pending.value = null
    }
}

/** GLB-03 "Confirm it's you": shown while [controller] is holding an operation. */
@Composable
fun ConfirmItsYouDialog(controller: StepUpController, onFailure: (Throwable) -> Unit) {
    val awaiting by controller.awaiting.collectAsStateWithLifecycle()
    val error by controller.error.collectAsStateWithLifecycle()
    if (awaiting == null) return
    var code by rememberSaveable { mutableStateOf("") }
    var recovery by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = controller::cancel,
        title = { Text("Confirm it's you") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (recovery) "Enter one of your recovery codes." else "Enter the 6-digit code from your authenticator app to continue.")
                OutlinedTextField(
                    value = code,
                    onValueChange = { v -> code = if (recovery) v else v.filter(Char::isDigit).take(6) },
                    label = { Text(if (recovery) "Recovery code" else "Code") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = if (recovery) KeyboardType.Ascii else KeyboardType.NumberPassword),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = { recovery = !recovery; code = "" }) {
                    Text(if (recovery) "Use authenticator code" else "Use a recovery code")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { controller.confirm(code, recovery, onFailure) },
                enabled = if (recovery) code.isNotBlank() else code.length == 6,
            ) { Text("Confirm") }
        },
        dismissButton = { TextButton(onClick = controller::cancel) { Text("Cancel") } },
    )
}
