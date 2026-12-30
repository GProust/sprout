# 22. Pairing by QR code when the phones are together

Date: 2026-12-30

## Status

Accepted.

Amends [ADR-0008](0008-pairing-by-invitation-and-the-first-merge.md), which
rejected a QR code and sent every invitation as a file, and the camera line of
the refusal list iOS keeps for
[ADR-0014](0014-the-way-in-is-an-allow-list.md). What an invitation carries, the
verification code, the first merge and the confirmation of
[ADR-0021](0021-joining-a-household-is-confirmed.md) are unchanged.

## Context

An invitation carries the household's key in the clear. Sent as a file, it goes
through a messaging app and stays in the conversation, its backups and its linked
computers, long after it has expired. The expiry is a rule Sprout follows, not a
property of the file: whoever finds it can read the key out of it, and with it
every replica sent through the same conversation.

ADR-0008 accepted that because the parents already trusted the same app with the
baby's data. That reason does not hold: the data travels sealed, and the
invitation is what opens it.

It rejected the QR code for its cost, not its security: `CAMERA` on the Play
listing of every install, and a scanner built on CameraX. That cost was real for
the way it imagined building it. There is another.

## Decision

**When the phones are together, one shows a QR code and the other scans it from
inside Sprout.** The key goes from one screen to one camera and through nobody's
servers. The file stays, for a parent who is somewhere else.

- **The code carries the invitation and never the record.** A QR code holds
  under 3 KB; a year of entries is hundreds. The key by QR code and the data by
  Bluetooth or by file is the division of work.
- **It is the same document as the file**, written so that every reader agrees on
  it (`spec/wire-format.md` §4), and valid for ten minutes rather than a day. It
  goes through the same decoder and the same confirmation.
- **It is not a link.** Scanning with the phone's camera app and having it open
  Sprout would need no scanner at all. But a link of our own scheme can be
  claimed by any app installed on the phone, which would then be handed the key,
  and a web address needs a site, puts the key in a browser when Sprout is not
  installed, and is a new way in besides.
- **Android takes one photo with the phone's own camera app** and reads it. That
  needs no permission: the camera app holds the camera, and writes the photo to
  the one address it is given, inside the staging directory the FileProvider
  already serves. `CAMERA` stays on the refused list. Sprout deletes the photo as
  soon as it is read, and whatever it held. From Android 11, only a camera app
  that came with the phone can answer.
- **iOS scans live, and asks for the camera** on the first tap on *Scan*, never
  before. It has no equivalent of the above. Nothing is recorded. The two keys
  this adds to the app's Info.plist, `NSCameraUsageDescription` and
  `NSFaceIDUsageDescription`, are pinned like the others.
- **ZXing's core draws and reads the code on Android.** Plain Java, no manifest,
  no permission, no dependency of its own. Writing a reader of photographed codes
  by hand is not [ADR-0013](0013-writing-the-pdf-and-the-workbook-by-hand.md)'s
  trade: that record was about writing two formats, and this is about recognising
  one in a bad picture. iOS uses its own.

**The phone recognises its owner before an invitation leaves it**, as a QR code
or as a file, with a fingerprint or a face, or the phone's own code.

- **Both ways out, or neither.** A check on the code alone would be walked around
  by the button beside it.
- **It guards against someone holding the phone unlocked**, who could otherwise
  join the household from their own phone in ten seconds. It is not what keeps
  the key encrypted: the Keystore and the keychain already do that.
- **The key itself is not bound to the check.** The exchange over Bluetooth reads
  it with nobody at the screen, and a key bound to biometrics is destroyed when a
  finger is added.
- **Android asks through `KeyguardManager`**, which is deprecated in favour of
  `BiometricPrompt` and still the right one here: it offers the same choices, and
  `BiometricPrompt` would add a permission to the list.
- **A phone with no lock asks nothing**, since it has no owner to recognise.

**The code is on screen as briefly as possible**: gone when Sprout leaves the
foreground and after ten minutes. Android also keeps it out of screenshots. iOS
offers no way to.

## Consequences

- **A household that pairs in one room never sends its key anywhere.** The
  common case, two parents at home, is now also the safest one.
- **Someone who photographs the code has the key**, for good. The ten minutes are
  Sprout's rule, as the day was. That takes being in the room.
- **The invitation file is still in the clear.** What becomes of it for parents
  who are apart is left open: locking it with a code the app generates, sent
  another way, is the direction considered.
- **On Android the photo passes through the camera app.** One that keeps its own
  copy of what it takes for others would keep a picture of the key.
- **iPhone still exchanges by file after pairing**, until the radio of
  [ADR-0016](0016-a-transport-both-platforms-can-speak.md) is written.
- **CI proves the reading, not the camera.** The tests read codes drawn turned,
  small, grainy and compressed. A real lens on a real screen is a check to make
  by hand before a release.

## Alternatives considered

- **`CAMERA` and a live scanner on Android.** Smoother by one tap, for a
  permission on every install's listing.
- **Google's code scanner.** No permission, but it is Play Services, which
  ADR-0007 rules out.
- **Two codes, one each way, exchanging public keys**, so that a photograph of
  either screen is worth nothing. Better cryptography, four steps instead of two,
  to stop someone who is standing in the room. Worth reopening if pairing ever
  has to work in front of strangers.
- **The record as a series of moving codes.** Dozens to hundreds of them, filmed
  without missing one.
