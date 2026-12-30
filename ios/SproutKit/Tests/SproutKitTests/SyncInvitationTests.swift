import XCTest
@testable import SproutKit

final class SyncInvitationTests: XCTestCase {

    private func vectorFields() throws -> [String: Any] {
        try XCTUnwrap(Vectors.load("invitation.json")["fields"] as? [String: Any])
    }

    func testReadsAnInvitationThisAppDidNotWrite() throws {
        let fields = try vectorFields()
        let createdAt = try XCTUnwrap((fields["createdAt"] as? NSNumber)?.int64Value)
        let bytes = try JSONSerialization.data(withJSONObject: fields)

        let invitation = try SyncInvitationCodec.decode(bytes, now: createdAt + 1000)

        XCTAssertEqual(invitation.householdId, fields["householdId"] as? String)
        XCTAssertEqual(invitation.fromName, fields["fromName"] as? String)
        XCTAssertEqual(invitation.createdAt, createdAt)
        XCTAssertEqual(invitation.secret.bytes.base64EncodedString(), fields["secret"] as? String)
    }

    /// Every expiry and version case the vector lists, so the boundary is
    /// checked as the format states it rather than as this file remembers it.
    func testHonoursEveryCaseInTheVector() throws {
        let fields = try vectorFields()
        let createdAt = try XCTUnwrap((fields["createdAt"] as? NSNumber)?.int64Value)

        for testCase in try Vectors.cases(in: "invitation.json") {
            let name = try XCTUnwrap(testCase["name"] as? String)
            let now = try XCTUnwrap((testCase["now"] as? NSNumber)?.int64Value)
            let expect = try XCTUnwrap(testCase["expect"] as? String)

            var document = fields
            if let override = testCase["formatVersion"] { document["formatVersion"] = override }
            let bytes = try JSONSerialization.data(withJSONObject: document)

            switch expect {
            case "accepted":
                XCTAssertNoThrow(try SyncInvitationCodec.decode(bytes, now: now), name)
            case "expired":
                XCTAssertThrowsError(try SyncInvitationCodec.decode(bytes, now: now), name) {
                    XCTAssertEqual($0 as? SyncInvitationError, .expired, name)
                }
            case "tooNew":
                XCTAssertThrowsError(try SyncInvitationCodec.decode(bytes, now: now), name) {
                    XCTAssertEqual($0 as? SyncInvitationError, .tooNew(formatVersion: 3), name)
                }
            default:
                XCTFail("unknown expectation \(expect) in case \(name)")
            }
            _ = createdAt
        }
    }

    func testRoundTrip() throws {
        let invitation = SyncInvitation(
            householdId: "household-1",
            secret: .random(),
            createdAt: 1_757_400_000_000,
            fromName: "Alex"
        )

        let decoded = try SyncInvitationCodec.decode(
            try SyncInvitationCodec.encode(invitation),
            now: invitation.createdAt + 60_000
        )

        XCTAssertEqual(decoded, invitation)
    }

    /// Android writes the name with `optString`, so an absent one is empty
    /// rather than a refusal — a nameless phone is not a bad file.
    func testAMissingNameIsNotAFailure() throws {
        var fields = try vectorFields()
        let createdAt = try XCTUnwrap((fields["createdAt"] as? NSNumber)?.int64Value)
        fields.removeValue(forKey: "fromName")

        let invitation = try SyncInvitationCodec.decode(
            try JSONSerialization.data(withJSONObject: fields),
            now: createdAt + 1000
        )

        XCTAssertEqual(invitation.fromName, "")
    }

    func testRefusesThingsThatAreNotInvitations() throws {
        let now: Int64 = 1_757_400_000_000

        for bytes in [
            Data("not json at all".utf8),
            Data("[]".utf8),
            Data("{}".utf8),                                  // no formatVersion
            Data(#"{"formatVersion":1}"#.utf8),               // nothing else
            Data(),
        ] {
            XCTAssertThrowsError(try SyncInvitationCodec.decode(bytes, now: now)) { error in
                XCTAssertEqual(error as? SyncInvitationError, .unreadable, String(decoding: bytes, as: UTF8.self))
            }
        }
    }

    /// A secret of the wrong length is not a secret, however well-formed the
    /// document around it is.
    func testRefusesAMisSizedSecret() throws {
        var fields = try vectorFields()
        let createdAt = try XCTUnwrap((fields["createdAt"] as? NSNumber)?.int64Value)
        fields["secret"] = Data(repeating: 1, count: 16).base64EncodedString()

        XCTAssertThrowsError(
            try SyncInvitationCodec.decode(
                try JSONSerialization.data(withJSONObject: fields), now: createdAt + 1000
            )
        ) { XCTAssertEqual($0 as? SyncInvitationError, .unreadable) }
    }

    /// Nesting deep enough to trouble a parser is refused by the depth scan
    /// before the parser ever sees it (ADR-0014).
    func testRefusesSomethingDeeplyNested() {
        let deep = Data((String(repeating: "[", count: 20_000) + String(repeating: "]", count: 20_000)).utf8)

        XCTAssertThrowsError(try SyncInvitationCodec.decode(deep, now: 0)) { error in
            XCTAssertEqual(error as? SyncInvitationError, .unreadable)
        }
    }

    // MARK: - As a file, locked by a code (ADR-0023)

    func testOpensTheLockedFileInTheVector() throws {
        let vector = try Vectors.load("invitation-locked.json")
        let fields = try XCTUnwrap(vector["fields"] as? [String: Any])
        let fresh = try XCTUnwrap((fields["createdAt"] as? NSNumber)?.int64Value) + 1000
        let file = try JSONSerialization.data(withJSONObject: XCTUnwrap(vector["document"]))
        XCTAssertEqual((vector["codeLength"] as? NSNumber)?.intValue, InvitationCode.length)
        XCTAssertEqual(vector["alphabet"] as? String, String(decoding: InvitationCode.alphabet, as: UTF8.self))

        XCTAssertThrowsError(try SyncInvitationCodec.decode(file, now: fresh)) {
            XCTAssertEqual($0 as? SyncInvitationError, .locked)
        }

        let codes = try XCTUnwrap(vector["codes"] as? [[String: Any]])
        XCTAssertFalse(codes.isEmpty)
        for testCase in codes {
            let name = try XCTUnwrap(testCase["name"] as? String)
            let typed = try XCTUnwrap(testCase["typed"] as? String)
            if testCase["expect"] as? String == "accepted" {
                let invitation = try SyncInvitationCodec.unlock(file, code: typed, now: fresh)
                XCTAssertEqual(invitation.fromName, fields["fromName"] as? String, name)
                XCTAssertEqual(invitation.householdId, fields["householdId"] as? String, name)
                XCTAssertEqual(invitation.secret.bytes.base64EncodedString(), fields["secret"] as? String, name)
            } else {
                XCTAssertThrowsError(try SyncInvitationCodec.unlock(file, code: typed, now: fresh), name) {
                    XCTAssertEqual($0 as? SyncInvitationError, .wrongCode, name)
                }
            }
        }

        let code = try XCTUnwrap(vector["code"] as? String)
        for testCase in try Vectors.cases(in: "invitation-locked.json") {
            let name = try XCTUnwrap(testCase["name"] as? String)
            let now = try XCTUnwrap((testCase["now"] as? NSNumber)?.int64Value)
            if testCase["expect"] as? String == "accepted" {
                XCTAssertNoThrow(try SyncInvitationCodec.unlock(file, code: code, now: now), name)
            } else {
                XCTAssertThrowsError(try SyncInvitationCodec.unlock(file, code: code, now: now), name) {
                    XCTAssertEqual($0 as? SyncInvitationError, .expired, name)
                }
            }
        }
    }

    func testALockedFileOpensWithItsOwnCodeAndGivesNothingAway() throws {
        let invitation = SyncInvitation(
            householdId: "household-1",
            secret: .random(),
            createdAt: 1_757_400_000_000,
            fromName: "Alex"
        )
        let code = InvitationCode.random()
        XCTAssertEqual(code.count, InvitationCode.length)
        XCTAssertEqual(InvitationCode.normalised(InvitationCode.grouped(code).lowercased()), code)

        let file = try SyncInvitationCodec.lock(invitation, code: code)
        let text = String(decoding: file, as: UTF8.self)
        XCTAssertFalse(text.contains("household-1"))
        XCTAssertFalse(text.contains(code))

        let read = try SyncInvitationCodec.unlock(file, code: code, now: invitation.createdAt)
        XCTAssertEqual(read, invitation)
        // Only a file is ever locked.
        XCTAssertThrowsError(try SyncInvitationCodec.decodeQr(text, now: invitation.createdAt)) {
            XCTAssertEqual($0 as? SyncInvitationError, .unreadable)
        }
    }

    func testRefusesALockedFileNoCodeCouldOpen() {
        let file = Data(#"{"formatVersion":2,"salt":"AA==","nonce":"","sealed":""}"#.utf8)
        XCTAssertThrowsError(try SyncInvitationCodec.decode(file, now: 0)) {
            XCTAssertEqual($0 as? SyncInvitationError, .unreadable)
        }
    }

    // MARK: - As a QR code (ADR-0022)

    /// The text a code carries, written by neither app.
    func testReadsTheQrTextInTheVector() throws {
        let vector = try Vectors.load("invitation-qr.json")
        let text = try XCTUnwrap(vector["text"] as? String)
        let fields = try XCTUnwrap(vector["fields"] as? [String: Any])
        XCTAssertEqual((vector["validForMs"] as? NSNumber)?.int64Value, SyncInvitation.qrValidForMs)
        XCTAssertEqual((vector["maxNameUnits"] as? NSNumber)?.intValue, SyncInvitation.qrMaxNameUnits)

        for testCase in try Vectors.cases(in: "invitation-qr.json") {
            let name = try XCTUnwrap(testCase["name"] as? String)
            let now = try XCTUnwrap((testCase["now"] as? NSNumber)?.int64Value)
            if testCase["expect"] as? String == "accepted" {
                let invitation = try SyncInvitationCodec.decodeQr(text, now: now)
                XCTAssertEqual(invitation.fromName, fields["fromName"] as? String, name)
                XCTAssertEqual(invitation.householdId, fields["householdId"] as? String, name)
                XCTAssertEqual(invitation.secret.bytes.base64EncodedString(), fields["secret"] as? String, name)
            } else {
                XCTAssertThrowsError(try SyncInvitationCodec.decodeQr(text, now: now), name) {
                    XCTAssertEqual($0 as? SyncInvitationError, .expired, name)
                }
            }
        }
    }

    func testWritesPrintableAsciiAndCutsALongName() throws {
        let vector = try Vectors.load("invitation-qr.json")
        let names = try XCTUnwrap(vector["names"] as? [[String: Any]])
        XCTAssertFalse(names.isEmpty)
        for testCase in names + [["name": "accents", "fromName": "Zoé 🌱", "expect": "Zoé 🌱"]] {
            let invitation = SyncInvitation(
                householdId: "household-1",
                secret: .random(),
                createdAt: 1_757_400_000_000,
                fromName: try XCTUnwrap(testCase["fromName"] as? String)
            )
            let text = try SyncInvitationCodec.encodeForQr(invitation)
            XCTAssertTrue(text.utf8.allSatisfy { (0x20...0x7e).contains($0) })

            let read = try SyncInvitationCodec.decodeQr(text, now: invitation.createdAt)
            XCTAssertEqual(read.fromName, testCase["expect"] as? String)
            XCTAssertEqual(read.secret, invitation.secret)
        }
    }
}
