package com.gproust.sprout.ui.sync

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.gproust.sprout.R
import com.gproust.sprout.data.sync.InvitationCode

/**
 * The code that opens an invitation file, and the button that sends the file
 * (ADR-0023).
 *
 * Unlike the QR code it stays while Sprout is in the background: sending the file
 * and then the code means leaving for two other apps in turn. Only a tap on
 * *Done* or back closes it, never one that lands beside it, because the code is
 * not shown again.
 */
@Composable
fun InvitationFileDialog(code: String, onSend: () -> Unit, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            securePolicy = SecureFlagPolicy.SecureOn,
        ),
    ) {
        InvitationFileCard(code, onSend, onDismiss)
    }
}

@Composable
fun InvitationFileCard(code: String, onSend: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    Card {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.sync_file_title),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                InvitationCode.grouped(code),
                style = MaterialTheme.typography.titleLarge,
                fontFamily = FontFamily.Monospace,
                textAlign = TextAlign.Center,
                // Letter by letter to a screen reader, not as four odd words.
                modifier = Modifier.semantics { contentDescription = code.toList().joinToString(" ") },
            )
            Text(
                stringResource(R.string.sync_file_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onSend, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.sync_file_send))
            }
            OutlinedButton(
                onClick = { copyCode(context, InvitationCode.grouped(code)) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.sync_file_copy))
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.sync_qr_done)) }
        }
    }
}

/** Marked as sensitive, so Android 13 and later leave it out of the preview it shows. */
private fun copyCode(context: Context, code: String) {
    val clip = ClipData.newPlainText("", code)
    clip.description.extras = PersistableBundle().apply {
        // ClipDescription.EXTRA_IS_SENSITIVE, a constant only from API 33.
        putBoolean("android.content.extra.IS_SENSITIVE", true)
    }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
}

/** Asks for the code of an invitation file that was just opened. */
@Composable
fun AskCodeDialog(wrong: Boolean, busy: Boolean, onCode: (String) -> Unit, onDismiss: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.sync_file_ask_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.sync_file_ask_body))
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    label = { Text(stringResource(R.string.sync_file_ask_field)) },
                    singleLine = true,
                    isError = wrong,
                    supportingText = if (wrong) {
                        { Text(stringResource(R.string.sync_file_ask_wrong)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onCode(typed) }, enabled = !busy && typed.isNotBlank()) {
                Text(stringResource(R.string.sync_file_ask_open))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
