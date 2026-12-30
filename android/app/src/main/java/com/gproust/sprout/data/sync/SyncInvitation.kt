package com.gproust.sprout.data.sync

import android.util.Base64
import org.json.JSONObject
import java.util.Locale

/**
 * The thing one parent sends the other to pair (ADR-0008).
 *
 * It is shown as a QR code when both phones are in the same room (ADR-0022), or
 * sent as a file when they are not — and the file is the one moment where the
 * secret is only as private as the channel the user picked. Two things narrow
 * that window:
 *
 * - it **expires**, so an invitation found in an old conversation pairs nobody;
 * - it is **accepted once**, and the phone that accepted it shows a
 *   verification code its partner can check.
 *
 * Deliberately *not* encrypted: there is no shared key yet — that is the whole
 * point of it — so pretending otherwise would only be theatre.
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
    }
}

/** Raised when an invitation cannot be used, with the reason the UI has to explain. */
sealed class SyncInvitationException(message: String) : Exception(message) {
    class Unreadable : SyncInvitationException("this file is not a Sprout invitation")
    class TooNew(val formatVersion: Int) : SyncInvitationException("invitation written by a newer Sprout")
    class Expired : SyncInvitationException("this invitation has expired")
}

object SyncInvitationCodec {

    fun encode(invitation: SyncInvitation): ByteArray = JSONObject().apply {
        put("formatVersion", SyncInvitation.FORMAT_VERSION)
        put("householdId", invitation.householdId)
        put("secret", Base64.encodeToString(invitation.secret.bytes, Base64.NO_WRAP))
        put("createdAt", invitation.createdAt)
        put("fromName", invitation.fromName)
    }.toString().toByteArray(Charsets.UTF_8)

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
    fun decodeQr(text: String, now: Long): SyncInvitation =
        decode(text.toByteArray(Charsets.UTF_8), now, SyncInvitation.QR_VALID_FOR_MS)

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
     */
    fun decode(
        bytes: ByteArray,
        now: Long,
        validForMs: Long = SyncInvitation.VALID_FOR_MS,
    ): SyncInvitation {
        val text = String(bytes, Charsets.UTF_8)
        // Before parsing, not around it: nesting deep enough to exhaust the
        // stack raises an Error, which the catch below would not hold (see
        // SyncLimits.MAX_JSON_DEPTH). An invitation is three levels deep.
        if (SyncLimits.exceedsMaxJsonDepth(text)) throw SyncInvitationException.Unreadable()
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw SyncInvitationException.Unreadable()
        }
        val formatVersion = root.optInt("formatVersion", -1)
        if (formatVersion < 0) throw SyncInvitationException.Unreadable()
        if (formatVersion > SyncInvitation.FORMAT_VERSION) {
            throw SyncInvitationException.TooNew(formatVersion)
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
}
