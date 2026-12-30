package com.gproust.sprout.ui.sync

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gproust.sprout.R
import com.gproust.sprout.data.sync.HouseholdDevice
import com.gproust.sprout.data.sync.MergeSummary
import com.gproust.sprout.data.sync.SyncFiles
import com.gproust.sprout.data.sync.SyncInvitation
import com.gproust.sprout.data.sync.nearby.NearbyPermissions
import com.gproust.sprout.ui.common.SproutTopBar
import com.gproust.sprout.ui.help.HelpButton
import com.gproust.sprout.ui.help.HelpPage
import com.gproust.sprout.ui.rememberSproutViewModelFactory

/**
 * Sharing one baby's record with everyone looking after them (ADR-0007,
 * ADR-0008, ADR-0009, ADR-0010).
 *
 * Usually that is the other parent; it can equally be a grandparent who has the
 * baby twice a week. There is still no account and no server — two ways of
 * moving the same sealed replica meet here. By hand, through whatever channel
 * the parents already use, which always works; and, on a phone new enough for
 * it, by Bluetooth when they are in the same room with the app open. What this
 * screen mostly does is explain, because the honest version of "no server" is
 * that the data goes directly from one phone to the other.
 */
@Composable
fun SyncScreen(
    onBack: () -> Unit,
    /** A file another app just handed to Sprout, if the screen was opened that way. */
    incomingFile: Uri? = null,
    onIncomingFileHandled: () -> Unit = {},
    vm: SyncViewModel = viewModel(factory = rememberSproutViewModelFactory()),
) {
    val context = LocalContext.current
    val state by vm.state.collectAsState()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.open(uri)
    }

    // Turning the switch on is the only thing that asks for Bluetooth. Refuse
    // the permissions and the switch goes back off, rather than sitting on
    // while nothing works.
    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        val ok = granted.values.all { it }
        vm.setNearbyEnabled(ok)
        if (ok) vm.syncNearby(userAsked = true)
    }

    // An invitation is the household's key, by file as much as by QR code, so
    // neither leaves before the phone has recognised its owner (ADR-0022).
    val shareStash = state.pairing?.shareStash ?: true
    val inviteBy = rememberOwnerCheck { by ->
        when (by) {
            InviteBy.QR -> vm.showInvitationQr(shareStash)
            InviteBy.FILE -> vm.createInvitation(shareStash)
        }
    }
    val scanQr = rememberQrPhoto(onPhoto = vm::openQrPhoto, onNoCamera = vm::noCamera)

    // No automatic window here: that one belongs to the app coming to the
    // foreground (MainActivity), so it happens wherever in the app the parents
    // are. This screen only carries the explicit ask, *Sync now*.

    // A file that arrived from another app opens the same way a picked one does.
    LaunchedEffect(incomingFile) {
        incomingFile?.let {
            vm.open(it)
            onIncomingFileHandled()
        }
    }

    // Read in composition, not inside the effect: a Context captured by a
    // coroutine doesn't see a configuration change, so the subject could be
    // left in the language the app started in.
    val invitationSubject = stringResource(R.string.sync_share_invitation_subject)
    val dataSubject = stringResource(R.string.sync_share_data_subject)

    // The share sheet is the whole transport: hand the file over and let the
    // parent choose who carries it.
    LaunchedEffect(state.fileToShare) {
        state.fileToShare?.let { request ->
            val subject = if (request.isInvitation) invitationSubject else dataSubject
            context.startActivity(SyncFiles.shareIntent(request.uri, subject))
            vm.shareHandled()
        }
    }

    Scaffold(
        topBar = {
            SproutTopBar(
                stringResource(R.string.screen_sync),
                onBack = onBack,
                actions = { HelpButton(HelpPage.SHARING) },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

            val pairing = state.pairing
            if (pairing == null) {
                NotPairedSection(
                    onShowQr = { inviteBy(InviteBy.QR) },
                    onScanQr = scanQr,
                    onInvite = { inviteBy(InviteBy.FILE) },
                    onOpenFile = { picker.launch(arrayOf("*/*")) },
                )
            } else {
                PairedSection(
                    code = pairing.verificationCode(),
                    shareStash = pairing.shareStash,
                    devices = state.devices,
                    nearbyEnabled = state.nearbyEnabled,
                    nearbySupported = state.nearbySupported,
                    onNearby = { on ->
                        if (on && !NearbyPermissions.granted(context)) {
                            permissions.launch(NearbyPermissions.REQUIRED)
                        } else {
                            vm.setNearbyEnabled(on)
                        }
                    },
                    onSyncNow = { vm.syncNearby(userAsked = true) },
                    onSend = { vm.exportReplica() },
                    onReceive = { picker.launch(arrayOf("*/*")) },
                    onShowQr = { inviteBy(InviteBy.QR) },
                    onScanQr = scanQr,
                    onInviteAgain = { inviteBy(InviteBy.FILE) },
                    onShareStash = vm::setShareStash,
                    onRemoveDevice = { vm.removeDevice(it) },
                    onUnpair = vm::unpair,
                )
            }
        }
    }

    state.invitationQr?.let { InvitationQrDialog(it, onDismiss = vm::hideInvitationQr) }

    state.invitationFile?.let {
        InvitationFileDialog(it.code, onSend = vm::shareInvitationFile, onDismiss = vm::hideInvitationFile)
    }

    state.askCode?.let {
        AskCodeDialog(
            wrong = it.wrong,
            busy = state.busy,
            onCode = vm::unlockInvitation,
            onDismiss = vm::cancelUnlock,
        )
    }

    state.outcome?.let { outcome ->
        OutcomeDialog(
            outcome = outcome,
            onDismiss = vm::dismissOutcome,
            onHistoryChoice = { uri, choice ->
                vm.dismissOutcome()
                vm.open(uri, choice)
            },
            onJoin = vm::join,
        )
    }
}

@Composable
private fun NotPairedSection(
    onShowQr: () -> Unit,
    onScanQr: () -> Unit,
    onInvite: () -> Unit,
    onOpenFile: () -> Unit,
) {
    Text(stringResource(R.string.sync_intro_title), style = MaterialTheme.typography.titleMedium)
    Text(
        stringResource(R.string.sync_intro_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(4.dp))
    Text(stringResource(R.string.sync_together_title), style = MaterialTheme.typography.titleSmall)
    Button(onClick = onShowQr, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.sync_qr_show))
    }
    OutlinedButton(onClick = onScanQr, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.sync_qr_scan))
    }
    Text(
        stringResource(R.string.sync_qr_scan_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.sync_apart_title), style = MaterialTheme.typography.titleSmall)
    OutlinedButton(onClick = onInvite, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.sync_invite))
    }
    OutlinedButton(onClick = onOpenFile, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.sync_open_invitation))
    }
    Text(
        stringResource(R.string.sync_channel_warning),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun PairedSection(
    code: String,
    shareStash: Boolean,
    devices: List<HouseholdDevice>,
    nearbyEnabled: Boolean,
    nearbySupported: Boolean,
    onNearby: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onSend: () -> Unit,
    onReceive: () -> Unit,
    onShowQr: () -> Unit,
    onScanQr: () -> Unit,
    onInviteAgain: () -> Unit,
    onShareStash: (Boolean) -> Unit,
    onRemoveDevice: (String) -> Unit,
    onUnpair: () -> Unit,
) {
    var confirmUnpair by remember { mutableStateOf(false) }
    var deviceToRemove by remember { mutableStateOf<HouseholdDevice?>(null) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.sync_code_title), style = MaterialTheme.typography.titleSmall)
            Text(
                code,
                style = MaterialTheme.typography.headlineMedium,
                fontSize = 32.sp,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            Text(
                stringResource(R.string.sync_code_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }

    if (nearbySupported) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(stringResource(R.string.sync_nearby_title))
                Text(
                    stringResource(R.string.sync_nearby_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = nearbyEnabled, onCheckedChange = onNearby)
        }
        if (nearbyEnabled) {
            OutlinedButton(onClick = onSyncNow, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.sync_nearby_now))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.sync_by_hand_title), style = MaterialTheme.typography.titleSmall)
    }

    Button(onClick = onSend, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.sync_send))
    }
    OutlinedButton(onClick = onReceive, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.sync_receive))
    }
    Text(
        stringResource(R.string.sync_exchange_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(R.string.sync_stash_title))
            Text(
                stringResource(R.string.sync_stash_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = shareStash, onCheckedChange = onShareStash)
    }
    if (!shareStash) {
        Text(
            stringResource(R.string.sync_stash_off_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    // The household's other phones, as they have introduced themselves. A list
    // of who has been heard from — not who is allowed in; the key is what
    // decides that (ADR-0009).
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.sync_devices_title), style = MaterialTheme.typography.titleSmall)
    if (devices.isEmpty()) {
        Text(
            stringResource(R.string.sync_devices_empty),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        devices.forEach { device ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    device.name.ifBlank { stringResource(R.string.sync_device_unnamed) },
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                TextButton(onClick = { deviceToRemove = device }) {
                    Text(stringResource(R.string.sync_device_remove))
                }
            }
        }
    }

    Spacer(Modifier.height(8.dp))
    TextButton(onClick = onShowQr) { Text(stringResource(R.string.sync_qr_show)) }
    TextButton(onClick = onScanQr) { Text(stringResource(R.string.sync_qr_scan)) }
    TextButton(onClick = onInviteAgain) { Text(stringResource(R.string.sync_invite_again)) }
    TextButton(onClick = { confirmUnpair = true }) { Text(stringResource(R.string.sync_unpair)) }

    deviceToRemove?.let { device ->
        AlertDialog(
            onDismissRequest = { deviceToRemove = null },
            title = { Text(stringResource(R.string.sync_remove_title)) },
            text = { Text(stringResource(R.string.sync_remove_body)) },
            confirmButton = {
                TextButton(onClick = { deviceToRemove = null; onRemoveDevice(device.deviceId) }) {
                    Text(stringResource(R.string.sync_device_remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { deviceToRemove = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (confirmUnpair) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            title = { Text(stringResource(R.string.sync_unpair)) },
            text = { Text(stringResource(R.string.sync_unpair_confirm)) },
            confirmButton = {
                TextButton(onClick = { confirmUnpair = false; onUnpair() }) {
                    Text(stringResource(R.string.sync_unpair))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnpair = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun OutcomeDialog(
    outcome: SyncOutcome,
    onDismiss: () -> Unit,
    onHistoryChoice: (Uri, HistoryChoice) -> Unit,
    onJoin: (SyncInvitation) -> Unit,
) {
    when (outcome) {
        is SyncOutcome.ConfirmJoin -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(outcomeTitle(outcome)) },
            text = {
                Text(outcomeBody(outcome), Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = { onJoin(outcome.invitation) }) {
                    Text(stringResource(R.string.sync_confirm_accept))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            },
        )

        is SyncOutcome.AskAboutHistories -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.sync_histories_title)) },
            text = { Text(stringResource(R.string.sync_histories_body)) },
            confirmButton = {
                TextButton(onClick = { onHistoryChoice(outcome.uri, HistoryChoice.KEEP_EVERYTHING) }) {
                    Text(stringResource(R.string.sync_histories_keep_all))
                }
            },
            dismissButton = {
                TextButton(onClick = { onHistoryChoice(outcome.uri, HistoryChoice.FROM_PAIRING) }) {
                    Text(stringResource(R.string.sync_histories_from_pairing))
                }
            },
        )

        else -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(outcomeTitle(outcome)) },
            text = { Text(outcomeBody(outcome)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } },
        )
    }
}

@Composable
private fun outcomeTitle(outcome: SyncOutcome): String = when (outcome) {
    is SyncOutcome.Paired -> stringResource(R.string.sync_paired_title)
    is SyncOutcome.Merged -> stringResource(R.string.sync_merged_title)
    is SyncOutcome.Failed -> stringResource(R.string.sync_failed_title)
    is SyncOutcome.NobodyNearby -> stringResource(R.string.sync_nearby_nobody_title)
    is SyncOutcome.SecretRotated -> stringResource(R.string.sync_rotated_title)
    is SyncOutcome.AskAboutHistories -> ""
    is SyncOutcome.ConfirmJoin -> stringResource(
        when (outcome.change) {
            PairingChange.JOIN -> R.string.sync_confirm_join_title
            PairingChange.RENEW -> R.string.sync_confirm_renew_title
            PairingChange.REPLACE -> R.string.sync_confirm_replace_title
        },
    )
}

@Composable
private fun outcomeBody(outcome: SyncOutcome): String = when (outcome) {
    is SyncOutcome.Paired -> if (outcome.partnerName.isBlank()) {
        stringResource(R.string.sync_paired_body, outcome.code)
    } else {
        stringResource(R.string.sync_paired_body_named, outcome.partnerName, outcome.code)
    }

    is SyncOutcome.Merged -> mergeSummaryText(outcome.summary)
    is SyncOutcome.Failed -> stringResource(outcome.message)
    is SyncOutcome.NobodyNearby -> stringResource(R.string.sync_nearby_nobody_body)
    is SyncOutcome.SecretRotated -> stringResource(R.string.sync_rotated_body, outcome.code)
    is SyncOutcome.AskAboutHistories -> ""
    is SyncOutcome.ConfirmJoin -> {
        val code = outcome.invitation.secret.verificationCode()
        val from = if (outcome.invitation.fromName.isBlank()) {
            stringResource(R.string.sync_confirm_code, code)
        } else {
            stringResource(R.string.sync_confirm_code_named, outcome.invitation.fromName, code)
        }
        val what = stringResource(
            when (outcome.change) {
                PairingChange.JOIN -> R.string.sync_confirm_join_body
                PairingChange.RENEW -> R.string.sync_confirm_renew_body
                PairingChange.REPLACE -> R.string.sync_confirm_replace_body
            },
        )
        "$from\n\n$what"
    }
}

/**
 * What the merge did, in a sentence.
 *
 * "Nothing new" is a real and frequent outcome — the parents exchange files more
 * often than they both log — and saying it plainly is what distinguishes a merge
 * that worked from one that silently failed.
 */
@Composable
fun mergeSummaryText(summary: MergeSummary): String {
    if (!summary.changed) return stringResource(R.string.sync_merged_nothing_new)
    val parts = buildList {
        if (summary.added > 0) {
            add(pluralStringResource(R.plurals.sync_merged_added, summary.added, summary.added))
        }
        if (summary.updated > 0) {
            add(pluralStringResource(R.plurals.sync_merged_updated, summary.updated, summary.updated))
        }
        if (summary.deleted > 0) {
            add(pluralStringResource(R.plurals.sync_merged_deleted, summary.deleted, summary.deleted))
        }
    }
    return parts.joinToString(", ")
}
