# 21. Joining a household is confirmed, and the first answer is kept

Date: 2026-12-30

## Status

Accepted.

Amends [ADR-0008](0008-pairing-by-invitation-and-the-first-merge.md) on three
points: what opening an invitation does, how long the answer about histories
holds, and which dates an invitation may carry. Everything else in ADR-0008
stands, the invitation file included.

## Context

ADR-0008 made accepting an invitation a matter of opening it, and offered the
verification code afterwards. Three things follow from that which it did not
intend.

**Opening a file changed the household.** Any app on the phone can offer Sprout
a file ([ADR-0014](0014-the-way-in-is-an-allow-list.md)), and an invitation
proves nothing about who wrote it. One opened by mistake, or sent by someone who
is not the other parent, replaced this phone's household on the spot, and the
next exchange handed over the whole record. The code was shown once it was done.

**"Only from now on" held for one exchange.** The parent's answer was applied to
the first merge and then forgotten. The other phone sends its whole record every
time, so the second exchange brought in the history that had just been declined.

**An expiry only looked one way.** An invitation dated a year ahead was not
expired, and would not be for a year and a day.

## Decision

- **Nothing is saved until the parent accepts.** Opening an invitation shows who
  it says it is from and the six-character code, and says which of three things
  accepting would do: join a household, take a new key for the one this phone is
  in, or leave that one for another. Declining changes nothing.
- **A new key for the same household is asked about too.** The household's id is
  not proof: a phone that was removed ([ADR-0009](0009-the-household-is-a-group-not-a-pair.md))
  still knows it.
- **An invitation that changes nothing asks nothing.**
- **The answer about histories is kept** with the pairing and applied to every
  later merge, by file or over Bluetooth. It is forgotten when the household
  changes or is left.
- **An invitation dated more than 24 hours ahead is refused**, by the same
  message as an old one. The day of margin is for two phones whose clocks
  disagree. The cases are in `spec/vectors/invitation.json`.

## Consequences

- One more tap to join, on something a parent does once per phone. This is not
  the ceremony ADR-0008 declined: comparing the code is still not enforced.
- **A phone that already chose "only from now on" before this has lost the
  answer**, and whatever a second exchange brought in stays. It cannot be told
  apart from what was logged since.
- **The invitation still carries the household's key in the clear**, so it is
  still only as private as the channel it goes through. Confirming protects the
  phone that opens one, not the household whose invitation leaks. That is a
  separate decision.
