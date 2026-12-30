package com.gproust.sprout.ui.sync

import android.app.Activity
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.gproust.sprout.R
import com.gproust.sprout.data.sync.QrCode
import com.gproust.sprout.data.sync.SyncFiles
import com.gproust.sprout.data.sync.SyncInvitation
import kotlinx.coroutines.delay

/**
 * The invitation as a QR code, on the phone that invites (ADR-0022).
 *
 * What is on screen is the household's key, so it is on screen for as short a
 * time as possible: never in a screenshot or the recent-apps preview, gone when
 * Sprout leaves the foreground, and gone when the code has expired.
 */
@Composable
fun InvitationQrDialog(text: String, onDismiss: () -> Unit) {
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { onDismiss() }
    LaunchedEffect(text) {
        delay(SyncInvitation.QR_VALID_FOR_MS)
        onDismiss()
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        InvitationQrCard(text, onDismiss)
    }
}

@Composable
fun InvitationQrCard(text: String, onDismiss: () -> Unit) {
    val code = remember(text) { QrCode.encode(text) }
    val description = stringResource(R.string.sync_qr_description)
    Card {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.sync_qr_title),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            // Black on white whatever the theme: a reader expects dark modules on
            // a light ground, with a light margin all round.
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(Color.White)
                    .padding(20.dp)
                    .semantics { contentDescription = description },
            ) {
                val module = size.minDimension / code.width
                // A hair wider than the module, or the seams between
                // neighbours show as light lines.
                val cell = Size(module + 0.5f, module + 0.5f)
                for (y in 0 until code.height) {
                    for (x in 0 until code.width) {
                        if (code[x, y]) drawRect(Color.Black, Offset(x * module, y * module), cell)
                    }
                }
            }
            Text(
                stringResource(R.string.sync_qr_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.sync_qr_done)) }
        }
    }
}

/** What to do once the phone's owner has been recognised. Saved by name while the system asks. */
enum class InviteBy { QR, FILE }

/**
 * Asks the phone to recognise its owner before an invitation leaves it — a
 * fingerprint or a face where one is set up, or the phone's own code.
 *
 * Android's own confirmation screen rather than `BiometricPrompt`: it offers the
 * same two ways, works back to API 26, and needs no permission — where
 * `BiometricPrompt` would add `USE_BIOMETRIC` to the list ADR-0014 pins. A phone
 * with no lock at all has no owner to recognise, so nothing is asked.
 */
@Composable
fun rememberOwnerCheck(onConfirmed: (InviteBy) -> Unit): (InviteBy) -> Unit {
    val context = LocalContext.current
    val title = stringResource(R.string.sync_unlock_title)
    val reason = stringResource(R.string.sync_unlock_reason)
    var pending by rememberSaveable { mutableStateOf<InviteBy?>(null) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val wanted = pending
        pending = null
        if (result.resultCode == Activity.RESULT_OK && wanted != null) onConfirmed(wanted)
    }
    return { by ->
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        @Suppress("DEPRECATION")
        val ask = keyguard?.createConfirmDeviceCredentialIntent(title, reason)
        if (ask == null) {
            onConfirmed(by)
        } else {
            pending = by
            launcher.launch(ask)
        }
    }
}

/**
 * Takes one photo of the other phone's code, with the phone's own camera app.
 *
 * No `CAMERA` permission: the camera app is the one holding the camera, and it
 * writes the photo to the one address it is handed. From Android 11 only the
 * camera app the phone shipped with can answer.
 */
private class TakeQrPhoto : ActivityResultContract<Uri, Boolean>() {
    override fun createIntent(context: Context, input: Uri): Intent =
        Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            .putExtra(MediaStore.EXTRA_OUTPUT, input)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)

    override fun parseResult(resultCode: Int, intent: Intent?): Boolean = resultCode == Activity.RESULT_OK
}

/** Opens the camera app on a QR code; [onPhoto] is told whether a photo was taken. */
@Composable
fun rememberQrPhoto(onPhoto: (Boolean) -> Unit, onNoCamera: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(TakeQrPhoto(), onPhoto)
    return {
        try {
            launcher.launch(SyncFiles.qrPhotoUri(context))
        } catch (e: ActivityNotFoundException) {
            onNoCamera()
        }
    }
}
