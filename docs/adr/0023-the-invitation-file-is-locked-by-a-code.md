# 23. The invitation file is locked by a code

Date: 2026-12-30

## Status

Accepted.

Amends [ADR-0008](0008-pairing-by-invitation-and-the-first-merge.md), which sent
the invitation file in the clear, and answers the question
[ADR-0022](0022-pairing-by-qr-code-when-together.md) left open. The QR code, the
owner check, the 24 hours, the verification code and the confirmation of
[ADR-0021](0021-joining-a-household-is-confirmed.md) are unchanged.

## Context

Parents who are together pair by QR code, and the key goes through nobody's
servers. Parents who are apart still sent a file with the household's key
readable inside. That file stays in the conversation, in its backups and on its
linked computers, and so do the sealed replicas sent after it. Whoever gets into
the conversation later has both the box and its key.

ADR-0008 turned down a *typed pairing code* because one short enough to type
holds too little to be the whole secret. That still holds. This is something
else: the code does not replace the key, it locks the file that carries it.

## Decision

**An invitation file is sealed under a code, and the code travels another way.**
Sprout shows the code beside the button that sends the file, and asks the parent
to give it by phone or by text message. The other phone asks for it when the file
is opened.

- **Sprout makes the code up.** Sixteen characters, 80 bits, from the alphabet
  that leaves out `0`/`O` and `1`/`I`. A password a parent chose would be tried
  offline by whoever holds the file, as fast as their computer goes and with
  nobody to notice. There is no field to choose one.
- **The key is derived slowly**, with PBKDF2-HMAC-SHA256 and 200 000 iterations,
  and the file is sealed with AES-256-GCM. Both come with the two systems. The
  random code is what holds; the slowness is a margin.
- **The code is kept nowhere.** Closed or lost, it takes another invitation, which
  costs one tap. It stays on screen while the parent goes to the messaging app
  and back, unlike the QR code, which has no reason to.
- **It can be copied**, because nobody carries sixteen characters from one app to
  another in their head. The copy is marked sensitive on Android, and stays on the
  phone for ten minutes on iOS.
- **There is no way to send the file unlocked**, and no switch for it.
- **A file from a Sprout that has not updated still opens**, without a code.
  Refusing it would protect nothing: that file has already been sent. The other
  way round, an older Sprout says it needs updating.

## Consequences

- **Reading the conversation is no longer enough.** Someone needs the file and
  the code, which went two ways.
- **A parent can still send both in the same conversation**, and then nothing is
  gained. The screen says not to. Sprout has no way to check.
- **One more step, for parents who are apart.** Those together have the QR code,
  which asks for no typing.
- **A wrong code and a damaged file look the same.** The message talks about the
  code, which is by far the likelier of the two.
- **The two codes must not be confused.** This one has sixteen characters, is
  typed, and opens the file. The household's has six, is read aloud, and opens
  nothing. They are worded apart.

## Alternatives considered

- **Removing the file.** Pairing would then need both phones in one room, and a
  parent who is away, or a grandparent in another town, could not join.
- **A shorter code.** Easier to say, but the file can be attacked offline for
  years, and the key inside does not change on its own.
- **Exchanging public keys**, so that nothing secret is ever sent. It takes a file
  in each direction and a comparison that has to be made rather than offered,
  because skipping it is what lets someone in between. Better cryptography, for
  more steps than parents would follow.
- **A memory-hard derivation such as Argon2.** Neither system has one, and it is
  chosen passwords that need it.
