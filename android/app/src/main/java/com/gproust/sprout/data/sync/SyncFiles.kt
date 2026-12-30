package com.gproust.sprout.data.sync

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/**
 * Getting a replica — or an invitation — from one phone to the other, without a
 * server, a cloud folder, or a permission (ADR-0007, ADR-0008).
 *
 * Sprout writes the file and hands it to Android's share sheet; the user picks
 * the channel they already trust. Nothing is uploaded by the app itself, and
 * the file never leaves its private cache until the user chooses where it goes.
 *
 * Invitations and replicas share one extension on purpose. The receiving phone
 * can tell them apart by looking (a replica starts with a magic header, an
 * invitation is JSON), so the parents only ever deal with "a Sprout file"
 * instead of having to know which of two kinds they were sent.
 */
object SyncFiles {

    const val EXTENSION = "sprout"

    /**
     * A type of our own rather than `application/octet-stream`, so that opening
     * one of these files offers Sprout instead of every app that handles bytes.
     */
    const val MIME_TYPE = "application/vnd.sprout.sync"

    private const val SHARE_DIR = "sync"

    /**
     * Writes [bytes] where the share sheet can reach them and returns the
     * `content://` URI to hand out.
     *
     * The cache is deliberate: the file is a courier, not a copy to keep. Each
     * write replaces the previous one, and Android reclaims the directory when
     * it needs the space.
     */
    fun stage(context: Context, bytes: ByteArray, fileName: String): Uri {
        val dir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
        // The other kind of file too: an invitation carries the household's key,
        // locked or not, and has no business outliving the share it was made for.
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "$fileName.$EXTENSION")
        file.writeBytes(bytes)
        return FileProvider.getUriForFile(context, authority(context), file)
    }

    /**
     * Where the camera app writes the one photo of an invitation QR code
     * (ADR-0022). The same staging directory, so the FileProvider reaches
     * nothing new, and a fixed name, so there is never more than one.
     */
    fun qrPhoto(context: Context): File =
        File(File(context.cacheDir, SHARE_DIR).apply { mkdirs() }, "qr-photo.jpg")

    fun qrPhotoUri(context: Context): Uri =
        FileProvider.getUriForFile(context, authority(context), qrPhoto(context))

    /** The share sheet, with read access granted to whichever app the user picks. */
    fun shareIntent(uri: Uri, subject: String): Intent = Intent.createChooser(
        Intent(Intent.ACTION_SEND).apply {
            type = MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },
        subject,
    )

    /**
     * Reads a file the user picked, or that another app sent us.
     *
     * Capped rather than read whole. The intent filters that bring a file here
     * are broad by necessity, so any app on the phone can hand Sprout a URI and
     * the size behind it is theirs to choose — and `readBytes` on a stream that
     * never ends is an out-of-memory kill dressed up as a tap on a file. The
     * ceiling is [SyncLimits.MAX_FILE_BYTES]; the caller turns anything thrown
     * here into "this file is not one Sprout can open", which is what it is.
     */
    fun read(context: Context, uri: Uri): ByteArray {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("cannot read $uri")
        return stream.use { readCapped(it) }
    }

    /**
     * The cap itself, kept apart from the resolver so it can be tested without
     * standing up a content provider to be tested against.
     */
    internal fun readCapped(input: InputStream, limit: Int = SyncLimits.MAX_FILE_BYTES): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (out.size() + read > limit) {
                throw IllegalArgumentException(
                    "a Sprout file is at most $limit bytes",
                )
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /**
     * The URI carried by an intent that opened or shared a file with Sprout.
     *
     * Null for everything else, and the scheme check is the part that matters:
     * `ACTION_VIEW` is a broad action, so an intent wearing it is not evidence
     * of a file. Only something we could actually open — a `content://` from a
     * share sheet or the document picker, or a `file://` — is treated as one.
     * Anything else belongs to somebody other than the sync screen.
     */
    fun incomingUri(intent: Intent?): Uri? = when (intent?.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
        else -> null
    }?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT || it.scheme == ContentResolver.SCHEME_FILE }

    private fun authority(context: Context) = "${context.packageName}.sync"
}
