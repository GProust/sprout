import CommonCrypto
import CryptoKit
import Foundation

/// The thing one parent sends the other to pair (ADR-0008).
///
/// It is shown as a QR code when both phones are in the same room (ADR-0022), or
/// sent as a file when they are not. The file goes through somebody else's app and
/// stays in the conversation, so it is locked by a code that travels another way
/// (ADR-0023, ``InvitationCode``). Either way it **expires**, nothing changes
/// until the parent accepts it, and both phones then show the same verification
/// code.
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
    /// The same document locked by a code: what an invitation file holds
    /// (ADR-0023).
    public static let lockedFormatVersion = 2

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
    /// A locked file, to be opened with ``SyncInvitationCodec/unlock(_:code:now:)``.
    case locked
    /// Or an altered file: the seal cannot tell the two apart.
    case wrongCode
}

/// The code that locks an invitation file (ADR-0023).
///
/// Made up by the phone and never chosen by a parent: whoever finds the file can
/// try codes for years without anyone noticing, and only a random one this long
/// holds. Not to be confused with ``SyncSecret/verificationCode()``, which is six
/// characters, opens nothing, and is compared rather than typed.
public enum InvitationCode {
    public static let length = 16
    static let group = 4
    static let alphabet = Array("ABCDEFGHJKLMNPQRSTUVWXYZ23456789".utf8)

    public static func random() -> String {
        // The system generator is a cryptographic one, and `randomElement` draws
        // uniformly from it.
        var generator = SystemRandomNumberGenerator()
        let units = (0..<length).map { _ in alphabet[Int.random(in: 0..<alphabet.count, using: &generator)] }
        return String(decoding: units, as: UTF8.self)
    }

    /// Four groups of four, which is how it is read aloud and typed.
    public static func grouped(_ code: String) -> String {
        let units = Array(code.utf8)
        return stride(from: 0, to: units.count, by: group)
            .map { String(decoding: units[$0..<min($0 + group, units.count)], as: UTF8.self) }
            .joined(separator: " ")
    }

    /// What a parent typed, without the spaces and the capitals they may have
    /// missed. ASCII only, as on Android.
    public static func normalised(_ typed: String) -> String {
        let units = typed.utf8
            .map { (0x61...0x7a).contains($0) ? $0 - 0x20 : $0 }
            .filter { alphabet.contains($0) }
        return String(decoding: units, as: UTF8.self)
    }
}

public enum SyncInvitationCodec {

    // Fixed by `lockedFormatVersion` and never read from the file: a stranger's
    // file would otherwise choose how long this phone is busy.
    static let lockIterations: UInt32 = 200_000
    private static let lockSaltBytes = 16
    private static let lockNonceBytes = 12
    private static let lockTagBytes = 16
    private static let lockAssociatedData = Data("sprout-invitation:2".utf8)

    private struct Failure: Error {}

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

    /// The invitation as a file, which only `code` opens (`spec/wire-format.md` §4).
    public static func lock(_ invitation: SyncInvitation, code: String) throws -> Data {
        var generator = SystemRandomNumberGenerator()
        let salt = Data((0..<lockSaltBytes).map { _ in UInt8.random(in: .min ... .max, using: &generator) })
        let nonce = AES.GCM.Nonce()
        let box = try AES.GCM.seal(
            encode(invitation),
            using: lockKey(code: code, salt: salt),
            nonce: nonce,
            authenticating: lockAssociatedData
        )
        let document: [String: Any] = [
            "formatVersion": SyncInvitation.lockedFormatVersion,
            "salt": salt.base64EncodedString(),
            "nonce": Data(nonce).base64EncodedString(),
            "sealed": (box.ciphertext + box.tag).base64EncodedString(),
        ]
        return try JSONSerialization.data(withJSONObject: document, options: [.sortedKeys])
    }

    /// Opens what ``lock(_:code:)`` wrote with the code as the parent typed it.
    ///
    /// Slow on purpose, so never on the main actor. Throws what
    /// ``decode(_:now:validForMs:)`` throws, and ``SyncInvitationError/wrongCode``.
    public static func unlock(_ bytes: Data, code typed: String, now: Int64) throws -> SyncInvitation {
        let root = try parse(bytes)
        guard (root["formatVersion"] as? NSNumber)?.intValue == SyncInvitation.lockedFormatVersion else {
            throw SyncInvitationError.unreadable
        }
        let envelope = try self.envelope(root)
        let code = InvitationCode.normalised(typed)
        guard code.utf8.count == InvitationCode.length else { throw SyncInvitationError.wrongCode }

        let key = try lockKey(code: code, salt: envelope.salt)
        guard
            let nonce = try? AES.GCM.Nonce(data: envelope.nonce),
            let box = try? AES.GCM.SealedBox(
                nonce: nonce,
                ciphertext: envelope.sealed.dropLast(lockTagBytes),
                tag: envelope.sealed.suffix(lockTagBytes)
            ),
            let document = try? AES.GCM.open(box, using: key, authenticating: lockAssociatedData)
        else {
            throw SyncInvitationError.wrongCode
        }
        do {
            return try decode(document, now: now)
        } catch SyncInvitationError.locked {
            throw SyncInvitationError.unreadable
        }
    }

    private static func envelope(_ root: [String: Any]) throws -> (salt: Data, nonce: Data, sealed: Data) {
        guard
            let salt = (root["salt"] as? String).flatMap({ Data(base64Encoded: $0) }),
            let nonce = (root["nonce"] as? String).flatMap({ Data(base64Encoded: $0) }),
            let sealed = (root["sealed"] as? String).flatMap({ Data(base64Encoded: $0) }),
            salt.count == lockSaltBytes,
            nonce.count == lockNonceBytes,
            sealed.count > lockTagBytes
        else {
            throw SyncInvitationError.unreadable
        }
        return (salt, nonce, sealed)
    }

    /// CommonCrypto's own derivation, unlike `EncryptedZip`'s: a code is plain
    /// ASCII, so there is no character set to disagree about.
    private static func lockKey(code: String, salt: Data) throws -> SymmetricKey {
        let password = Array(code.utf8).map { CChar(bitPattern: $0) }
        let saltBytes = [UInt8](salt)
        var derived = [UInt8](repeating: 0, count: SyncSecret.sizeBytes)
        let status = CCKeyDerivationPBKDF(
            CCPBKDFAlgorithm(kCCPBKDF2),
            password, password.count,
            saltBytes, saltBytes.count,
            CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256),
            lockIterations,
            &derived, derived.count
        )
        guard status == Int32(kCCSuccess) else { throw Failure() }
        return SymmetricKey(data: derived)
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
        do {
            return try decode(Data(text.utf8), now: now, validForMs: SyncInvitation.qrValidForMs)
        } catch SyncInvitationError.locked {
            // Only a file is ever locked.
            throw SyncInvitationError.unreadable
        }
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
        let root = try parse(bytes)

        guard let formatVersion = (root["formatVersion"] as? NSNumber)?.intValue, formatVersion >= 0 else {
            throw SyncInvitationError.unreadable
        }
        guard formatVersion <= SyncInvitation.lockedFormatVersion else {
            throw SyncInvitationError.tooNew(formatVersion: formatVersion)
        }
        if formatVersion == SyncInvitation.lockedFormatVersion {
            // Nobody is asked for a code that could not open the file anyway.
            _ = try envelope(root)
            throw SyncInvitationError.locked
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

    private static func parse(_ bytes: Data) throws -> [String: Any] {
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
        return root
    }
}
