package com.gproust.sprout.data.sync

import android.util.Base64
import org.json.JSONObject
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The thing one parent sends the other to pair (ADR-0008).
 *
 * It is shown as a QR code when both phones are in the same room (ADR-0022), or
 * sent as a file when they are not. The file goes through somebody else's app
 * and stays in the conversation, so it is locked by a code that travels another
 * way (ADR-0023, [InvitationCode]). Either way it **expires**, nothing changes
 * until the parent accepts it, and both phones then show the same verification
 * code.
 */
data class SyncInvitation(
    val householdId: String,
    val secret: SyncSecret,
    val createdAt: Long,
    /** Who is inviting, so the other phone can say "paired with Alex's phone". */
    val fromName: String,
) {
    /**
     * Outside its window, on either side. A date further ahead than two phones'
     * clocks can disagree is not a fresh invitation: it is one that would stay
     * valid for as long as its author liked. Compared this way round because
     * [createdAt] is the file's to choose, and subtracting it could overflow.
     *
     * [validForMs] depends on how it arrived: a day for a file, minutes for a
     * QR code.
     */
    fun isExpired(now: Long, validForMs: Long = VALID_FOR_MS): Boolean =
        createdAt < now - validForMs || createdAt > now + validForMs

    companion object {
        /**
         * Long enough for "I'll send it when I'm home", short enough that a
         * stale invitation in a chat history is worthless.
         */
        const val VALID_FOR_MS: Long = 24 * 60 * 60 * 1000

        /**
         * The same invitation as a QR code (ADR-0022). The other phone is in the
         * room, so minutes are plenty, and a photo of the code found tomorrow is
         * refused.
         */
        const val QR_VALID_FOR_MS: Long = 10 * 60 * 1000

        /** The most of a name a QR code carries: a long one makes it too dense to read. */
        const val QR_MAX_NAME_UNITS = 24

        const val FORMAT_VERSION = 1

        /** The same document locked by a code: what an invitation file holds (ADR-0023). */
        const val LOCKED_FORMAT_VERSION = 2
    }
}

/** Raised when an invitation cannot be used, with the reason the UI has to explain. */
sealed class SyncInvitationException(message: String) : Exception(message) {
    class Unreadable : SyncInvitationException("this file is not a Sprout invitation")
    class TooNew(val formatVersion: Int) : SyncInvitationException("invitation written by a newer Sprout")
    class Expired : SyncInvitationException("this invitation has expired")

    /** A locked file, to be opened with [SyncInvitationCodec.unlock]. */
    class Locked : SyncInvitationException("this invitation is locked by a code")

    /** Or an altered file: the seal cannot tell the two apart. */
    class WrongCode : SyncInvitationException("this code does not open the invitation")
}

/**
 * The code that locks an invitation file (ADR-0023).
 *
 * Made up by the phone and never chosen by a parent: whoever finds the file can
 * try codes for years without anyone noticing, and only a random one this long
 * holds. Not to be confused with [SyncSecret.verificationCode], which is six
 * characters, opens nothing, and is compared rather than typed.
 */
object InvitationCode {
    const val LENGTH = 16
    private const val GROUP = 4

    fun random(): String {
        val bytes = ByteArray(LENGTH).also(SecureRandom()::nextBytes)
        // 256 is a multiple of the 32 characters, so none comes up more often.
        return bytes.map { SyncSecret.CODE_ALPHABET[(it.toInt() and 0xFF) % SyncSecret.CODE_ALPHABET.length] }
            .joinToString("")
    }

    /** Four groups of four, which is how it is read aloud and typed. */
    fun grouped(code: String): String = code.chunked(GROUP).joinToString(" ")

    /** What a parent typed, without the spaces and the capitals they may have missed. */
    fun normalised(typed: String): String = buildString {
        typed.forEach { char ->
            // ASCII only: upper-casing by locale turns a Turkish i into another letter.
            val upper = if (char in 'a'..'z') char - ('a' - 'A') else char
            if (upper in SyncSecret.CODE_ALPHABET) append(upper)
        }
    }
}

object SyncInvitationCodec {

    // Fixed by LOCKED_FORMAT_VERSION and never read from the file: a stranger's
    // file would otherwise choose how long this phone is busy.
    internal const val LOCK_ITERATIONS = 200_000
    private const val LOCK_SALT_BYTES = 16
    private const val LOCK_NONCE_BYTES = 12
    private const val LOCK_TAG_BYTES = 16
    private const val LOCK_AAD = "sprout-invitation:2"

    fun encode(invitation: SyncInvitation): ByteArray = JSONObject().apply {
        put("formatVersion", SyncInvitation.FORMAT_VERSION)
        put("householdId", invitation.householdId)
        put("secret", Base64.encodeToString(invitation.secret.bytes, Base64.NO_WRAP))
        put("createdAt", invitation.createdAt)
        put("fromName", invitation.fromName)
    }.toString().toByteArray(Charsets.UTF_8)

    /** The invitation as a file, which only [code] opens (`spec/wire-format.md` §4). */
    fun lock(invitation: SyncInvitation, code: String): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(LOCK_SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(LOCK_NONCE_BYTES).also(random::nextBytes)
        val sealed = lockCipher(Cipher.ENCRYPT_MODE, code, salt, nonce).doFinal(encode(invitation))
        return JSONObject().apply {
            put("formatVersion", SyncInvitation.LOCKED_FORMAT_VERSION)
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("nonce", Base64.encodeToString(nonce, Base64.NO_WRAP))
            put("sealed", Base64.encodeToString(sealed, Base64.NO_WRAP))
        }.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * Opens what [lock] wrote with the code as the parent typed it.
     *
     * Slow on purpose, so never on the main thread. Throws what [decode] throws,
     * and [SyncInvitationException.WrongCode].
     */
    fun unlock(bytes: ByteArray, typed: String, now: Long): SyncInvitation {
        val root = parse(bytes)
        if (root.optInt("formatVersion", -1) != SyncInvitation.LOCKED_FORMAT_VERSION) {
            throw SyncInvitationException.Unreadable()
        }
        val envelope = envelope(root)
        val code = InvitationCode.normalised(typed)
        if (code.length != InvitationCode.LENGTH) throw SyncInvitationException.WrongCode()
        val cipher = lockCipher(Cipher.DECRYPT_MODE, code, envelope.salt, envelope.nonce)
        val document = try {
            cipher.doFinal(envelope.sealed)
        } catch (e: GeneralSecurityException) {
            throw SyncInvitationException.WrongCode()
        }
        return try {
            decode(document, now)
        } catch (e: SyncInvitationException.Locked) {
            throw SyncInvitationException.Unreadable()
        }
    }

    private class Envelope(val salt: ByteArray, val nonce: ByteArray, val sealed: ByteArray)

    private fun envelope(root: JSONObject): Envelope {
        val envelope = try {
            Envelope(
                salt = Base64.decode(root.getString("salt"), Base64.NO_WRAP),
                nonce = Base64.decode(root.getString("nonce"), Base64.NO_WRAP),
                sealed = Base64.decode(root.getString("sealed"), Base64.NO_WRAP),
            )
        } catch (e: Exception) {
            throw SyncInvitationException.Unreadable()
        }
        if (envelope.salt.size != LOCK_SALT_BYTES ||
            envelope.nonce.size != LOCK_NONCE_BYTES ||
            envelope.sealed.size <= LOCK_TAG_BYTES
        ) {
            throw SyncInvitationException.Unreadable()
        }
        return envelope
    }

    private fun lockCipher(mode: Int, code: String, salt: ByteArray, nonce: ByteArray): Cipher {
        // The provider's own derivation, unlike EncryptedZip's: a code is plain
        // ASCII, so there is no character set to disagree about.
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(code.toCharArray(), salt, LOCK_ITERATIONS, SyncSecret.SIZE_BYTES * 8))
            .encoded
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(LOCK_TAG_BYTES * 8, nonce))
            updateAAD(LOCK_AAD.toByteArray(Charsets.US_ASCII))
        }
    }

    /**
     * The same document as the text of a QR code (`spec/wire-format.md` §4).
     *
     * Printable ASCII only, so no reader has to guess a character set, and with
     * the name cut short. Not a link, deliberately: another app can claim a link
     * (ADR-0022).
     */
    fun encodeForQr(invitation: SyncInvitation): String {
        val json = String(encode(invitation.copy(fromName = shortName(invitation.fromName))), Charsets.UTF_8)
        return buildString(json.length) {
            json.forEach { char ->
                if (char in ' '..'~') append(char) else append("\\u%04x".format(Locale.ROOT, char.code))
            }
        }
    }

    /** Reads the text of a scanned QR code. Throws what [decode] throws. */
    fun decodeQr(text: String, now: Long): SyncInvitation = try {
        decode(text.toByteArray(Charsets.UTF_8), now, SyncInvitation.QR_VALID_FOR_MS)
    } catch (e: SyncInvitationException.Locked) {
        // Only a file is ever locked.
        throw SyncInvitationException.Unreadable()
    }

    /** Cut without leaving half of a surrogate pair behind. */
    private fun shortName(name: String): String {
        if (name.length <= SyncInvitation.QR_MAX_NAME_UNITS) return name
        val cut = name.take(SyncInvitation.QR_MAX_NAME_UNITS)
        return if (cut.last().isHighSurrogate()) cut.dropLast(1) else cut
    }

    /**
     * @throws SyncInvitationException.Unreadable if this isn't an invitation.
     * @throws SyncInvitationException.TooNew if a newer Sprout wrote it.
     * @throws SyncInvitationException.Expired if it is past its window.
     * @throws SyncInvitationException.Locked if it takes a code to open.
     */
    fun decode(
        bytes: ByteArray,
        now: Long,
        validForMs: Long = SyncInvitation.VALID_FOR_MS,
    ): SyncInvitation {
        val root = parse(bytes)
        val formatVersion = root.optInt("formatVersion", -1)
        if (formatVersion < 0) throw SyncInvitationException.Unreadable()
        if (formatVersion > SyncInvitation.LOCKED_FORMAT_VERSION) {
            throw SyncInvitationException.TooNew(formatVersion)
        }
        if (formatVersion == SyncInvitation.LOCKED_FORMAT_VERSION) {
            // Nobody is asked for a code that could not open the file anyway.
            envelope(root)
            throw SyncInvitationException.Locked()
        }
        val invitation = try {
            SyncInvitation(
                householdId = root.getString("householdId"),
                secret = SyncSecret(Base64.decode(root.getString("secret"), Base64.NO_WRAP)),
                createdAt = root.getLong("createdAt"),
                fromName = root.optString("fromName"),
            )
        } catch (e: Exception) {
            throw SyncInvitationException.Unreadable()
        }
        if (invitation.isExpired(now, validForMs)) throw SyncInvitationException.Expired()
        return invitation
    }

    private fun parse(bytes: ByteArray): JSONObject {
        val text = String(bytes, Charsets.UTF_8)
        // Before parsing, not around it: nesting deep enough to exhaust the
        // stack raises an Error, which the catch below would not hold (see
        // SyncLimits.MAX_JSON_DEPTH). An invitation is three levels deep.
        if (SyncLimits.exceedsMaxJsonDepth(text)) throw SyncInvitationException.Unreadable()
        return try {
            JSONObject(text)
        } catch (e: Exception) {
            throw SyncInvitationException.Unreadable()
        }
    }
}
