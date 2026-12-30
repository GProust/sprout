package com.gproust.sprout

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.util.Base64
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gproust.sprout.data.SproutRepository
import com.gproust.sprout.data.local.SproutDatabase
import com.gproust.sprout.data.sync.HouseholdDevices
import com.gproust.sprout.data.sync.PairingStore
import com.gproust.sprout.data.sync.QrCode
import com.gproust.sprout.data.sync.SecretVault
import com.gproust.sprout.data.sync.SyncEngine
import com.gproust.sprout.data.sync.SyncFiles
import com.gproust.sprout.data.sync.SyncInvitation
import com.gproust.sprout.data.sync.SyncInvitationCodec
import com.gproust.sprout.data.sync.SyncSecret
import com.gproust.sprout.ui.sync.SyncOutcome
import com.gproust.sprout.ui.sync.SyncUiState
import com.gproust.sprout.ui.sync.SyncViewModel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Random

/**
 * Joining a household by QR code: the code drawn on one phone, photographed by
 * the other, read, and the photo gone (ADR-0022).
 *
 * The photos here are drawn rather than taken — turned, small in the frame,
 * grainy, compressed — which is what CI can prove. What it cannot is a real lens
 * pointed at a real screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InvitationQrTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = 1_757_400_000_000
    private val secret = SyncSecret(ByteArray(SyncSecret.SIZE_BYTES) { (it * 7).toByte() })
    private val invitation = SyncInvitation(
        householdId = "3f2b9c10-5d7a-4e21-8b6f-0a1c2d3e4f50",
        secret = secret,
        createdAt = now,
        fromName = "Zoé 🌱",
    )
    private val text = SyncInvitationCodec.encodeForQr(invitation)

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
        SyncFiles.qrPhoto(context).delete()
    }

    // --- the picture --------------------------------------------------------

    @Test
    fun `a code photographed straight on is read`() {
        assertEquals(text, QrCode.read(photograph(text)))
    }

    @Test
    fun `a code that is turned, small in the frame and grainy is read`() {
        assertEquals(text, QrCode.read(photograph(text, share = 0.45f, degrees = 17f, noise = 40)))
    }

    @Test
    fun `the photo of a big sensor is read`() {
        assertEquals(text, QrCode.read(photograph(text, width = 4000, height = 3000, degrees = 90f)))
    }

    /** The longest name a code can carry, in the characters that take most room. */
    @Test
    fun `the densest code an invitation makes is still read`() {
        val dense = SyncInvitationCodec.encodeForQr(invitation.copy(fromName = "🌱".repeat(40)))
        assertEquals(dense, QrCode.read(photograph(dense, share = 0.6f, degrees = 5f, noise = 25)))
    }

    @Test
    fun `a photo with no code in it, and a file that is no photo, are nothing`() {
        val file = SyncFiles.qrPhoto(context)
        file.outputStream().use {
            Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
                .compress(Bitmap.CompressFormat.JPEG, 80, it)
        }
        assertNull(QrCode.read(file))
        file.writeText("not a photo")
        assertNull(QrCode.read(file))
        file.delete()
        assertNull(QrCode.read(file))
    }

    // --- joining ------------------------------------------------------------

    @Test
    fun `scanning asks first, then joins, and the photo is gone`() {
        val vm = viewModel()
        val photo = photograph(text)

        vm.openQrPhoto(taken = true)
        val asked = vm.settled().outcome as SyncOutcome.ConfirmJoin

        assertEquals("Zoé 🌱", asked.invitation.fromName)
        assertNull("nothing changes before the parent accepts (ADR-0021)", pairingStore.current())
        assertFalse("the photo shows the household's key", photo.exists())

        vm.join(asked.invitation)

        assertEquals(SyncOutcome.Paired("Zoé 🌱", secret.verificationCode()), vm.settled().outcome)
        assertArrayEquals(secret.bytes, pairingStore.current()?.secret?.bytes)
    }

    @Test
    fun `a code for something else pairs nobody, and its photo goes too`() {
        val vm = viewModel()
        val photo = photograph("https://example.org/menu")

        vm.openQrPhoto(taken = true)

        assertEquals(SyncOutcome.Failed(R.string.sync_qr_error_unreadable), vm.settled().outcome)
        assertNull(pairingStore.current())
        assertFalse(photo.exists())
    }

    @Test
    fun `a photo of yesterday's code pairs nobody`() {
        val vm = viewModel(at = now + 24 * 60 * 60 * 1000 - 1)
        photograph(text)

        vm.openQrPhoto(taken = true)

        assertEquals(SyncOutcome.Failed(R.string.sync_error_invitation_expired), vm.settled().outcome)
        assertNull(pairingStore.current())
    }

    @Test
    fun `backing out of the camera says nothing and leaves nothing`() {
        val vm = viewModel()
        val photo = photograph(text)

        vm.openQrPhoto(taken = false)

        assertNull(vm.settled().outcome)
        assertNull(pairingStore.current())
        assertFalse(photo.exists())
    }

    @Test
    fun `the code on screen is this phone's own household`() {
        val vm = viewModel()

        vm.showInvitationQr(shareStash = true)
        val shown = SyncInvitationCodec.decodeQr(checkNotNull(vm.settled().invitationQr), now)

        assertArrayEquals(pairingStore.current()?.secret?.bytes, shown.secret.bytes)
        vm.hideInvitationQr()
        assertNull(vm.state.value.invitationQr)
    }

    // --- helpers ------------------------------------------------------------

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

    /** What the camera app would leave behind: [text]'s code, somewhere in a grey room. */
    private fun photograph(
        text: String,
        width: Int = 1600,
        height: Int = 1200,
        share: Float = 0.8f,
        degrees: Float = 0f,
        noise: Int = 0,
    ): File {
        val code = QrCode.encode(text)
        val photo = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(photo)
        canvas.drawColor(Color.rgb(110, 105, 100))
        val side = height * share
        val module = side / (code.width + 8)
        canvas.concat(
            Matrix().apply {
                postTranslate(-side / 2, -side / 2)
                postRotate(degrees)
                postTranslate(width / 2f, height / 2f)
            },
        )
        val paint = Paint().apply { color = Color.rgb(235, 238, 240) }
        canvas.drawRect(0f, 0f, side, side, paint)
        paint.color = Color.rgb(25, 25, 30)
        for (y in 0 until code.height) for (x in 0 until code.width) {
            if (code[x, y]) {
                val left = (x + 4) * module
                val top = (y + 4) * module
                canvas.drawRect(left, top, left + module + 0.5f, top + module + 0.5f, paint)
            }
        }
        if (noise > 0) photo.addNoise(noise)
        return SyncFiles.qrPhoto(context).also { file ->
            file.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            assertTrue(file.length() > 0)
        }
    }

    private fun Bitmap.addNoise(amount: Int) {
        val random = Random(20261230)
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        for (i in pixels.indices) {
            val shift = random.nextInt(2 * amount + 1) - amount
            fun nudge(channel: Int) = (channel + shift).coerceIn(0, 255)
            val p = pixels[i]
            pixels[i] = Color.rgb(nudge(Color.red(p)), nudge(Color.green(p)), nudge(Color.blue(p)))
        }
        setPixels(pixels, 0, width, 0, 0, width, height)
    }
}
