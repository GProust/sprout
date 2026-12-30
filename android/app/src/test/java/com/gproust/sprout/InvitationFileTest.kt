package com.gproust.sprout

import android.content.Context
import android.util.Base64
import androidx.core.net.toUri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gproust.sprout.data.SproutRepository
import com.gproust.sprout.data.local.SproutDatabase
import com.gproust.sprout.data.sync.HouseholdDevices
import com.gproust.sprout.data.sync.InvitationCode
import com.gproust.sprout.data.sync.PairingStore
import com.gproust.sprout.data.sync.SecretVault
import com.gproust.sprout.data.sync.SyncEngine
import com.gproust.sprout.data.sync.SyncInvitation
import com.gproust.sprout.data.sync.SyncInvitationCodec
import com.gproust.sprout.data.sync.SyncInvitationException
import com.gproust.sprout.data.sync.SyncSecret
import com.gproust.sprout.ui.sync.AskCode
import com.gproust.sprout.ui.sync.SyncOutcome
import com.gproust.sprout.ui.sync.SyncUiState
import com.gproust.sprout.ui.sync.SyncViewModel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Joining a household by a file that a code locks (ADR-0023). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InvitationFileTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = 1_757_400_000_000
    private val secret = SyncSecret(ByteArray(SyncSecret.SIZE_BYTES) { (it * 7).toByte() })
    private val invitation = SyncInvitation("household-1", secret, createdAt = now, fromName = "Zoé 🌱")
    private val code = "K7QMX2WD9RTBH4YP"

    private val db = Room.inMemoryDatabaseBuilder(context, SproutDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    private val pairingStore = PairingStore(context, PlainVault)

    /** The Keystore is not there to be had in a unit test; this stands in for it. */
    private object PlainVault : SecretVault {
        override fun wrap(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
        override fun unwrap(blob: String): ByteArray = Base64.decode(blob, Base64.NO_WRAP)
    }

    @After
    fun tearDown() {
        db.close()
        pairingStore.unpair()
    }

    @Test
    fun `the file made here gives away nothing without its code`() {
        val vm = viewModel()

        vm.createInvitation(shareStash = true)
        val made = checkNotNull(vm.settled().invitationFile)
        assertNull("nothing is shared before the parent asks", vm.state.value.fileToShare)
        vm.shareInvitationFile()
        assertEquals(made.uri, vm.state.value.fileToShare?.uri)

        val bytes = context.contentResolver.openInputStream(made.uri)!!.use { it.readBytes() }
        val text = String(bytes, Charsets.UTF_8)
        val pairing = checkNotNull(pairingStore.current())
        assertFalse(text.contains(Base64.encodeToString(pairing.secret.bytes, Base64.NO_WRAP)))
        assertFalse(text.contains(pairing.householdId))
        assertFalse(text.contains(made.code))
        assertArrayEquals(pairing.secret.bytes, SyncInvitationCodec.unlock(bytes, made.code, now).secret.bytes)

        vm.hideInvitationFile()
        assertNull(vm.state.value.invitationFile)
    }

    @Test
    fun `a locked file asks for its code, again if it is wrong, then asks to join`() {
        val vm = viewModel()

        vm.open(file(SyncInvitationCodec.lock(invitation, code)))
        assertEquals(AskCode(wrong = false), vm.settled().askCode)

        vm.unlockInvitation("K7QM X2WD 9RTB H4YQ")
        assertEquals(AskCode(wrong = true), vm.settled().askCode)
        assertNull(pairingStore.current())

        vm.unlockInvitation("k7qm x2wd 9rtb h4yp")
        val asked = vm.settled().outcome as SyncOutcome.ConfirmJoin
        assertNull(vm.state.value.askCode)
        assertEquals("Zoé 🌱", asked.invitation.fromName)
        assertNull("nothing changes before the parent accepts (ADR-0021)", pairingStore.current())

        vm.join(asked.invitation)
        vm.settled()
        assertArrayEquals(secret.bytes, pairingStore.current()?.secret?.bytes)
    }

    @Test
    fun `the right code on an old file says it has expired`() {
        val vm = viewModel(at = now + SyncInvitation.VALID_FOR_MS + 1)

        vm.open(file(SyncInvitationCodec.lock(invitation, code)))
        vm.settled()
        vm.unlockInvitation(code)

        assertEquals(SyncOutcome.Failed(R.string.sync_error_invitation_expired), vm.settled().outcome)
        assertNull(vm.state.value.askCode)
    }

    @Test
    fun `giving up on the code leaves nothing to unlock`() {
        val vm = viewModel()
        vm.open(file(SyncInvitationCodec.lock(invitation, code)))
        vm.settled()

        vm.cancelUnlock()
        vm.unlockInvitation(code)

        assertNull(vm.settled().askCode)
        assertNull(vm.state.value.outcome)
    }

    @Test
    fun `a file from a Sprout that has not updated still opens`() {
        val vm = viewModel()

        vm.open(file(SyncInvitationCodec.encode(invitation)))

        assertTrue(vm.settled().outcome is SyncOutcome.ConfirmJoin)
        assertNull(vm.state.value.askCode)
    }

    @Test
    fun `an altered file, and one locked twice over, are refused`() {
        val altered = String(SyncInvitationCodec.lock(invitation, code), Charsets.UTF_8)
            .replaceFirst("\"formatVersion\":2", "\"formatVersion\":1")
        assertThrows(SyncInvitationException.Unreadable::class.java) {
            SyncInvitationCodec.decode(altered.toByteArray(), now)
        }
        assertThrows(SyncInvitationException.Unreadable::class.java) {
            SyncInvitationCodec.decode("""{"formatVersion":2,"salt":"AA==","nonce":"","sealed":""}""".toByteArray(), now)
        }
        // Only a file is ever locked.
        assertThrows(SyncInvitationException.Unreadable::class.java) {
            SyncInvitationCodec.decodeQr(String(SyncInvitationCodec.lock(invitation, code), Charsets.UTF_8), now)
        }
    }

    @Test
    fun `codes are sixteen characters of the alphabet and never the same twice`() {
        val made = List(200) { InvitationCode.random() }
        assertEquals(made.size, made.toSet().size)
        made.forEach {
            assertEquals(InvitationCode.LENGTH, it.length)
            assertEquals(it, InvitationCode.normalised(InvitationCode.grouped(it).lowercase()))
        }
        assertNotEquals(
            String(SyncInvitationCodec.lock(invitation, code), Charsets.UTF_8),
            String(SyncInvitationCodec.lock(invitation, code), Charsets.UTF_8),
        )
    }

    // --- helpers ------------------------------------------------------------

    private fun file(bytes: ByteArray) =
        File(context.cacheDir, "received.sprout").apply { writeBytes(bytes) }.toUri()

    private fun viewModel(at: Long = now) = SyncViewModel(
        repository = SproutRepository(db),
        engine = SyncEngine(db),
        pairingStore = pairingStore,
        householdDevices = HouseholdDevices(context),
        context = context,
        now = { at },
    )

    /** Runs the main looper until the work handed to a background thread has come back. */
    private fun SyncViewModel.settled(): SyncUiState {
        val deadline = System.nanoTime() + 20_000_000_000
        do {
            shadowOf(context.mainLooper).idle()
            Thread.sleep(10)
        } while (state.value.busy && System.nanoTime() < deadline)
        assertFalse("still working after twenty seconds", state.value.busy)
        return state.value
    }
}
