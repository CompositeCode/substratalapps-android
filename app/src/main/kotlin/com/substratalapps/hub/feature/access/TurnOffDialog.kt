package com.substratalapps.hub.feature.access

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * ACX-03's confirm: "Turn off {app} for {name}?" with a reason for the audit log. The API requires
 * one (`422 disabled_reason_required`), although SCREEN-SPECS calls it optional.
 */
@Composable
fun TurnOffDialog(appName: String, personName: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var reason by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Turn off $appName for $personName?") },
        text = {
            Column {
                Text("They lose access right away. The app is told to end their session, and you can turn it back on.")
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it.take(255) },
                    label = { Text("Reason (for the audit log)") },
                    singleLine = true,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(reason.trim()) }, enabled = reason.isNotBlank()) { Text("Turn off") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
