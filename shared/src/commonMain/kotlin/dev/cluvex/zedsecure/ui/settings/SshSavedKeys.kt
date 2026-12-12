package dev.cluvex.zedsecure.ui.settings

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.cluvex.zedsecure.core.SshHostKeys
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SshSavedKeys() {
    val keys by SshHostKeys.trusted.collectAsState()
    var asking by remember { mutableStateOf(false) }
    SettingsGroup {
        SettingsActionRow(
            title = stringResource(Res.string.ssh_saved_keys),
            summary = if (keys.isEmpty()) {
                stringResource(Res.string.ssh_saved_keys_none)
            } else {
                stringResource(Res.string.ssh_saved_keys_count, keys.size)
            },
            enabled = keys.isNotEmpty(),
            onClick = { asking = true },
        )
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(Res.string.ssh_saved_keys_forget_title)) },
            text = { Text(stringResource(Res.string.ssh_saved_keys_forget_body)) },
            confirmButton = {
                TextButton(onClick = {
                    SshHostKeys.forgetAll()
                    asking = false
                }) { Text(stringResource(Res.string.ssh_server_key_forget)) }
            },
            dismissButton = {
                TextButton(onClick = { asking = false }) { Text(stringResource(Res.string.action_cancel)) }
            },
        )
    }
}
