import Foundation

/// The thing one parent sends the other to pair (ADR-0008).
///
/// It is shown as a QR code when both phones are in the same room (ADR-0022), or
/// sent as a file when they are not — and the file is the one moment where the
/// secret is only as private as the channel the user picked. Two things narrow
/// that window: it **expires**, and it is **accepted once**, after which both
/// phones show a verification code to check.
///
/// Deliberately *not* encrypted: there is no shared key yet — that is the whole
/// point of it — so pretending otherwise would only be theatre.
public struct SyncInvitation: Equatable, Sendable {

    /// Long enough for "I'll send it when I'm home", short enough that a stale
    /// invitation in a chat history is worthless.
    public static let validForMs: Int64 = 24 * 60 * 60 * 1000
    /// The same invitation as a QR code (ADR-0022). The other phone is in the
    /// room, so minutes are plenty, and a photo of the code found tomorrow is
    /// refused.
    public static let qrValidForMs: Int64 = 10 * 60 * 1000
    /// The most of a name a QR code carries: a long one makes it too dense to
    /// read.
    public static let qrMaxNameUnits = 24
    public static let formatVersion = 1

    public let householdId: String
    public let secret: SyncSecret
    public let createdAt: Int64
    /// Who is inviting, so the other phone can say "paired with Alex's phone".
    public let fromName: String

    public init(householdId: String, secret: SyncSecret, createdAt: Int64, fromName: String) {
        self.householdId = householdId
        self.secret = secret
        self.createdAt = createdAt
        self.fromName = fromName
    }

    /// Outside its window, on either side. A date further ahead than two phones'
    /// clocks can disagree is not a fresh invitation: it is one that would stay
    /// valid for as long as its author liked. Compared this way round because
    /// `createdAt` is the file's to choose, and subtracting it could overflow,
    /// which here ends the app.
    ///
    /// `validForMs` depends on how it arrived: a day for a file, minutes for a
    /// QR code.
    public func isExpired(now: Int64, validForMs: Int64 = SyncInvitation.validForMs) -> Bool {
        createdAt < now - validForMs || createdAt > now + validForMs
    }
}

/// Raised when an invitation cannot be used, with the reason the UI has to
/// explain — "update Sprout" and "ask for a new one" are different sentences.
public enum SyncInvitationError: Error, Equatable {
    case unreadable
    case tooNew(formatVersion: Int)
    case expired
}

public enum SyncInvitationCodec {

    public static func encode(_ invitation: SyncInvitation) throws -> Data {
        let document: [String: Any] = [
            "formatVersion": SyncInvitation.formatVersion,
            "householdId": invitation.householdId,
            "secret": invitation.secret.bytes.base64EncodedString(),
            "createdAt": invitation.createdAt,
            "fromName": invitation.fromName,
        ]
        return try JSONSerialization.data(withJSONObject: document, options: [.sortedKeys])
    }

    /// The same document as the text of a QR code (`spec/wire-format.md` §4).
    ///
    /// Printable ASCII only, so no reader has to guess a character set, and with
    /// the name cut short. Not a link, deliberately: another app can claim a link
    /// (ADR-0022).
    public static func encodeForQr(_ invitation: SyncInvitation) throws -> String {
        let json = try encode(SyncInvitation(
            householdId: invitation.householdId,
            secret: invitation.secret,
            createdAt: invitation.createdAt,
            fromName: shortName(invitation.fromName)
        ))
        var text = ""
        for unit in String(decoding: json, as: UTF8.self).utf16 {
            if (0x20...0x7e).contains(unit) {
                text.unicodeScalars.append(Unicode.Scalar(UInt8(unit)))
            } else {
                text += String(format: "\\u%04x", Int(unit))
            }
        }
        return text
    }

    /// Reads the text of a scanned QR code. Throws what ``decode(_:now:validForMs:)``
    /// throws.
    public static func decodeQr(_ text: String, now: Int64) throws -> SyncInvitation {
        try decode(Data(text.utf8), now: now, validForMs: SyncInvitation.qrValidForMs)
    }

    /// Cut at the same UTF-16 unit as Android, without leaving half of a
    /// surrogate pair behind.
    private static func shortName(_ name: String) -> String {
        let units = Array(name.utf16)
        guard units.count > SyncInvitation.qrMaxNameUnits else { return name }
        var cut = units.prefix(SyncInvitation.qrMaxNameUnits)
        if let last = cut.last, UTF16.isLeadSurrogate(last) { cut = cut.dropLast() }
        return String(decoding: cut, as: UTF16.self)
    }

    public static func decode(
        _ bytes: Data,
        now: Int64,
        validForMs: Int64 = SyncInvitation.validForMs
    ) throws -> SyncInvitation {
        guard bytes.count <= SyncLimits.maxFileBytes else { throw SyncInvitationError.unreadable }
        guard let text = String(data: bytes, encoding: .utf8) else {
            throw SyncInvitationError.unreadable
        }
        // Before parsing, not around it — see SyncLimits.exceedsMaxJsonDepth.
        // An invitation is three levels deep.
        guard !SyncLimits.exceedsMaxJsonDepth(text) else { throw SyncInvitationError.unreadable }

        guard let root = try? JSONSerialization.jsonObject(with: bytes) as? [String: Any] else {
            throw SyncInvitationError.unreadable
        }

        guard let formatVersion = (root["formatVersion"] as? NSNumber)?.intValue, formatVersion >= 0 else {
            throw SyncInvitationError.unreadable
        }
        guard formatVersion <= SyncInvitation.formatVersion else {
            throw SyncInvitationError.tooNew(formatVersion: formatVersion)
        }

        guard
            let householdId = root["householdId"] as? String,
            let encodedSecret = root["secret"] as? String,
            let secretBytes = Data(base64Encoded: encodedSecret),
            let secret = try? SyncSecret(bytes: secretBytes),
            let createdAt = (root["createdAt"] as? NSNumber)?.int64Value
        else {
            throw SyncInvitationError.unreadable
        }

        let invitation = SyncInvitation(
            householdId: householdId,
            secret: secret,
            createdAt: createdAt,
            // Android writes this with optString, so an absent name is "" and
            // not a refusal. A missing name is a nameless phone, not a bad file.
            fromName: root["fromName"] as? String ?? ""
        )
        guard !invitation.isExpired(now: now, validForMs: validForMs) else { throw SyncInvitationError.expired }
        return invitation
    }
}
