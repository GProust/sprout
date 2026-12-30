# Wire format

Byte-level description of everything that crosses between two phones. Sizes are
in bytes, integers are **big-endian**, and strings are **UTF-8** unless a section
says otherwise.

Vectors for each section are in [`vectors/`](vectors/).

---

## 1. The household secret

32 random bytes, generated once by the phone that starts the pairing
([ADR-0008](../docs/adr/0008-pairing-by-invitation-and-the-first-merge.md)). It
is the AES key directly — there is no derivation step between the secret and the
key.

### Verification code

Six characters both phones show after pairing, for the parents to read to each
other.

```
digest = SHA-256(secret)
code[i] = ALPHABET[digest[i] mod 32]   for i in 0..5
ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
```

`digest[i]` is an **unsigned** byte. Kotlin needs `and 0xFF` for this; Swift's
`UInt8` is already unsigned. Getting it wrong changes the code on roughly half
of all secrets, and the two phones then disagree about a string whose entire job
is to agree.

The alphabet omits `0`/`O` and `1`/`I` deliberately: it gets read aloud at 3 a.m.

**Vector:** `secret.json`

---

## 2. Row identifiers

Every row that syncs carries a `uid` — the name it goes by on every phone, since
the local `id` is a per-device counter.

```
uid = UUID v4, lowercase, hyphenated   e.g. "3f2b9c10-5d7a-4e21-8b6f-0a1c2d3e4f50"
```

**Lowercase is load-bearing.** The merge matches rows by exact string comparison,
so a uid that differs only in case is a different row: every merge would
duplicate instead of update, silently, for as long as the two phones keep
meeting. Android gets this free from `UUID.randomUUID().toString()`; Swift's
`UUID().uuidString` is uppercase and must be lowered.

---

## 3. A sealed replica

What leaves the phone, whatever carries it — a messaging app, Quick Share, or
the direct exchange in §5.

```
"SPRT" | version:1 | nonce:12 | AES-256-GCM(gzip(plaintext)) || tag:16
└──── header, 5 ────┘
```

| Field | Size | Value |
|---|---|---|
| magic | 4 | ASCII `SPRT` |
| version | 1 | `0x01` |
| nonce | 12 | fresh from a CSPRNG on every seal |
| body | rest | ciphertext with the 128-bit tag appended |

- **Key**: the 32-byte secret, used raw.
- **Associated data**: the 5-byte header. So the version byte cannot be rewritten
  to talk an older reader into a different interpretation — altering it fails the
  tag.
- **Order**: gzip *then* encrypt. Compressing afterwards would achieve nothing,
  and doing both in the other order on one platform produces a file the other
  cannot read.
- **Tag placement**: appended to the ciphertext, which is what Java's
  `Cipher.doFinal` returns. Swift's `CryptoKit` keeps `.ciphertext` and `.tag`
  separate — concatenate on seal, split the last 16 bytes on open.

A reader must refuse, distinguishably: bytes too short to hold a header and
nonce, a wrong magic, a version above its own, a tag that does not verify, and
gzip that does not inflate. From outside these are all the same event; they are
told apart for the user's sake, not the attacker's.

**Vector:** `sealed.json` — includes a tampered copy and a copy with the version
byte rewritten. Both must fail the tag.

---

## 4. The invitation

A JSON document. How it travels decides what is around it: it is sealed under a
code when it leaves as a file, and shown as it is in a QR code. Both are below.

```json
{
  "formatVersion": 1,
  "householdId": "…",
  "secret": "base64, unwrapped, padded",
  "createdAt": 1757400000000,
  "fromName": "Alex"
}
```

- `createdAt` is epoch milliseconds. Valid for **24 h**, inclusive at the
  boundary: `now - createdAt > 86400000` is expired. So is a date more than 24 h
  *ahead* of the reader, `createdAt - now > 86400000`: two clocks disagree by
  minutes, and an invitation dated next year would otherwise be valid until then.
  Compare without subtracting from `createdAt`, which is the file's to choose
  and can be made to overflow.
- `formatVersion` above the reader's own is *tooNew*, and must be reported as
  such rather than as an unreadable file — the user can act on "update Sprout".
- `fromName` is optional and may be empty.
- Key order is not significant.

**Vector:** `invitation.json`

### Sent as a file

The file leaves through someone else's app, so the document above is sealed under
a code that travels another way
([ADR-0023](../docs/adr/0023-the-invitation-file-is-locked-by-a-code.md)):

```json
{
  "formatVersion": 2,
  "salt": "base64, 16 bytes",
  "nonce": "base64, 12 bytes",
  "sealed": "base64, AES-256-GCM(document, formatVersion 1) || tag:16"
}
```

- **The code** is 16 characters drawn uniformly from §1's alphabet with a CSPRNG:
  80 bits. It is shown as four groups of four. A reader upper-cases ASCII letters,
  drops every character that is not in the alphabet, and refuses anything that is
  not then 16 long, without deriving a key.
- **Key** = PBKDF2-HMAC-SHA256(ASCII code without spaces, salt, **200 000**
  iterations, 32 bytes). The count belongs to `formatVersion` 2 and is not in the
  file: a reader that took it from the file would let a stranger choose how long
  the phone is busy.
- **Associated data**: the ASCII bytes `sprout-invitation:2`.
- Salt, nonce and code are fresh for every file.
- **A tag that does not verify is *wrongCode***, and the parent may try again. An
  altered file looks the same.
- What is inside is a `formatVersion` 1 document and nothing else, with the same
  24 h window, which can only be checked once it is open.
- It is JSON with a higher `formatVersion` so that a Sprout from before this says
  "update Sprout" rather than "this is not a Sprout file".
- **A reader still accepts a `formatVersion` 1 document as a file**, which is what
  a phone that has not updated sends. A writer no longer produces one.

**Vector:** `invitation-locked.json`

### Shown as a QR code

Two phones in the same room pass the same document as a QR code instead of a file
([ADR-0022](../docs/adr/0022-pairing-by-qr-code-when-together.md)). The code
encodes the `formatVersion` 1 JSON above, with four differences:

- **The text is printable ASCII.** Every character outside `0x20`–`0x7e` is
  written as a JSON `\uXXXX` escape (UTF-16 units, lowercase hex), so no reader
  has to guess which character set the code was written in.
- **`fromName` is at most 24 UTF-16 units**, cut without splitting a surrogate
  pair, so that a long name cannot make the code too dense to read.
- **It is never locked.** A `formatVersion` 2 document in a QR code is unreadable.
- **It is valid for 10 min** on either side of the reader's clock, inclusive at
  the boundary, rather than 24 h. The reader applies the window of the way the
  document arrived.

It is **not a link**, and must not become one: a link can be claimed by another
app, or end up in a browser's history, with the household's key inside it.

**Vector:** `invitation-qr.json`

---

## 5. The direct exchange

Once two phones are connected, over any stream (see
[ADR-0016](../docs/adr/0016-a-transport-both-platforms-can-speak.md) for what
carries it):

```
"SPRTS" | version:1 | length:int32 | payload
```

The payload is exactly a sealed replica from §3 — this layer has no crypto of
its own to get wrong.

- `length` is a **big-endian signed** int32. A negative value, or one above
  8 MiB, is refused before a buffer is allocated.
- The exchange is **symmetric**: both ends write their frame and read the
  other's. Both must write before either reads, so an implementation has to
  send on a separate thread, task, or non-blocking write — a straightforward
  write-then-read deadlocks both phones on any link whose buffer is smaller than
  a replica.

**Vector:** `session-frame.json`

---

## 6. The advertisement

How a phone recognises its own household over the air, without broadcasting
anything an onlooker could follow from one week to the next
([ADR-0010](../docs/adr/0010-automatic-exchange-over-bluetooth-when-the-app-is-open.md),
amended by [ADR-0016](../docs/adr/0016-a-transport-both-platforms-can-speak.md)).

```
window = floor(epochMillis / 1800000)          // 30 minutes
beacon = HMAC-SHA256(secret, ascii(decimal window))[0..8]
advertUuid = HMAC-SHA256(secret, ascii("sprout-adv-v1:" + window))[0..16]
```

The message is the window number written as a **decimal ASCII string**, not its
bytes — `"1"`, not `0x0000000000000001`.

- `beacon` is the 8-byte value Android advertises today as BLE service data.
- `advertUuid` is the 128-bit service UUID that replaces it, because iOS cannot
  advertise service data at all. Raw bits, with no RFC-4122 version or variant
  forced: `CBUUID` and `java.util.UUID` both take an arbitrary 128-bit value, and
  spending six bits to look like a v4 buys nothing.

A listener accepts **the current window and the previous one**, so two phones a
few minutes apart, or meeting either side of a boundary, still recognise each
other. Comparison is constant-time; a timing oracle here would leak whether a
guess is close.

**Vector:** `beacon.json`

### Finding the channel

Recognising the advertisement says *which* phone to talk to; it does not say
where. RFCOMM needed no answer to that — a service record carries a fixed UUID
and the stack looks the channel up — but an L2CAP connection-oriented channel is
reached by a **PSM**, a number the listener's Bluetooth stack picks when it opens
the socket. So the listener publishes it, over GATT
([ADR-0016](../docs/adr/0016-a-transport-both-platforms-can-speak.md)).

- The listener exposes a **primary GATT service whose UUID is the `advertUuid`
  it is advertising**, so the service a caller was told about is the service it
  finds.
- That service carries **one readable characteristic**,
  `5f9b3a70-6d1e-4b6a-9c4e-2f7d8a1b0c34`, whose value is the PSM as an
  **unsigned 16-bit big-endian** integer — two bytes, most significant first.
  Zero is not a PSM.
- The read needs **no pairing, bonding or link encryption**. What it discloses
  is a channel number on a phone the reader has already proved it can recognise,
  and everything that then crosses that channel is sealed (§3).
- A caller may look the characteristic up **by its own UUID across every service
  offered**, rather than inside the advertised one: a phone found on the
  previous window's UUID is by then advertising the current one.

Nothing fixed reaches the air because of any of this. A GATT service is only
visible to a phone that has already connected, and connecting means having
matched the rotating `advertUuid` first.

**Vector:** `l2cap.json`

---

## 7. The replica document

The plaintext inside §3 — what one phone actually sends the other. UTF-8 JSON.

```json
{
  "formatVersion": 1,
  "schemaVersion": 17,
  "householdId": "…", "deviceId": "…", "deviceName": "…",
  "createdAt": 1757400000000,
  "babies": [], "feedings": [], "sleeps": [], "diapers": [],
  "growth": [], "treatments": [], "medicines": [], "medicineDoses": [],
  "allergies": [], "pumpings": [], "tombstones": []
}
```

- **`formatVersion` is this document's, `schemaVersion` is the sender's
  database.** A reader refuses either being above its own — distinguishably,
  because "your partner's phone is newer than yours" is a different sentence from
  "this file is damaged". Both missing is unreadable, not version 0.
- **Local ids never travel.** `id` is a per-device counter and would mean
  something else on the other phone. Rows are named by `uid` and nothing else,
  and a baby-scoped row carries `babyUid` — resolved to a local id at merge time.
- **The parent's own data never travels.** No `wellbeing`, no `parent_profile`.
  `pumpings` is present only when the sender's stash switch is on.
- **Soft-deleted rows are included, flagged.** That is how a deletion reaches the
  other phone instead of being undone by it. `tombstones` carries `uid`, `entity`
  and `deletedAt` for rows that were erased outright.
- **A null is an absent key.** `org.json`'s `put(key, null)` removes the key, so
  a writer must omit rather than write `null`, and a reader must treat absent and
  null alike. An implementation that writes `"deletedAt": null` produces a
  document Android reads identically — but one that *requires* the key does not.
- **Unknown keys are ignored and absent lists are empty.** That is what lets a
  field be added without a version bump: a replica written before sleeps recorded
  a position merges exactly as it did, as a sleep with nothing noted.
- **Enums travel as their names**, upper-case, exactly as the database stores
  them: `BREAST`, `OWN_BED`, `FRIDGE`. Never an ordinal — a reordered enum would
  silently rewrite history.
- **Two fields are packed strings, not arrays**, because that is how Room stores
  them: a treatment's `timesOfDay` is minutes joined by `,`, and a feeding's
  `segments` is `SIDE,start,end` triples joined by `;`. Empty is `""`.
- **A solid meal's `foods` is an array of objects**, because a food is the
  parent's own words and no separator is safe inside them
  ([BDR-20](../docs/decisions/0020-a-solid-meal-says-what-was-in-it.md)).
  Each is `{"name": "…", "portion": "TASTE" | "SERVING", "reception": "LIKED" |
  "MIXED" | "REFUSED", "ref": "carrot"}`, in the order the parent listed them;
  `reception` is absent when nothing was noted, which is "not noted" and not a
  fourth answer. `ref` is the food's id on Sprout's list
  ([`vectors/food-catalog.json`](vectors/food-catalog.json)) and absent for a
  food the household typed in; `name` is always present, as the food read on the
  phone that logged it, so a reader that does not know a `ref` still has
  something to show. The key itself is absent on a feeding that named no foods —
  every feed that is not a solid meal, and every meal written before foods
  existed — and a reader treats that as an empty list.
- **Two foods are the same food** when they carry the same `ref`, whatever their
  names — "Carotte" and "Carrot" are one carrot — and, for foods without one,
  when their names match after trimming, collapsing runs of whitespace (Unicode's
  own) to one space and lower-casing without regard to locale. A food with a
  `ref` and one without are never the same food. Nothing is stored for any of
  this; it is how a reader counts, and both readers must count alike.
- **A row points at another row by that row's `uid`.** A baby-scoped row carries
  `babyUid`, as above; a `medicineDoses` entry also carries `medicineUid`, the
  `uid` of the `medicines` row it was a dose of. Unlike `babyUid` this one is
  *stored* as a uid on both platforms rather than resolved to a local id at
  merge time, so a dose that arrives before its medicine is kept as it is and
  simply has nothing to show until the medicine turns up — rather than being
  dropped, or attached to whichever medicine happened to exist
  ([BDR-15](../docs/decisions/0015-medicine-given-when-needed-and-the-wait-between-doses.md)).
- **An amount is a JSON number in the parent's own unit.** A `medicines` entry
  may carry `doseAmount` (what one application uses), `doseUnit` (`"cm"`,
  `"ml"` — free text the parent typed, never a list either app ships) and
  `maxAmountPerDay`; a `medicineDoses` entry may carry the `amount` it actually
  used. All four are absent on a replica written before they existed, which
  reads back as a medicine that was never measured in anything — not as one
  measured in zero.
- **`minIntervalMinutes` of `0` means there is no gap rule**, not a gap of no
  length. Such a medicine is held only by its daily ceilings
  ([BDR-18](../docs/decisions/0018-a-medicine-measured-by-amount.md)); a reader
  that treats zero as "give it now" is already right, which is why this needed
  no new key.
- **An allergy is a row of its own**, baby-scoped like a medicine
  ([BDR-21](../docs/decisions/0021-a-babys-allergies-as-the-household-knows-them.md)):
  `name` always, `confirmed` always (`false` is "noted by the parents", not
  "doubtful"), and `ref` (an id from the food list, read as foods are),
  `noticedAt` (epoch milliseconds) and `notes` when given. A replica written
  before allergies existed has no `allergies` key, which is a household that
  noted none. A reader applying a pairing cut-off ("share from the pairing
  forward") does not apply it to allergies, as it does not to babies.
- **A tombstone's `entity` is the table name**, so the newer ones are
  `medicine`, `medicine_dose` and `allergy` — underscored, because that is what
  the table is called. Both readers hold a closed list of names and ignore any other, so a
  table from a newer Sprout leaves the tombstone in place and touches nothing.

**Vector:** `replica.json` — a document with one of every row type, and the
absent-versus-null cases spelled out.

---

## 8. What a document may not do

Checked **before** parsing, not around it
([ADR-0014](../docs/adr/0014-the-way-in-is-an-allow-list.md)):

| Limit | Value |
|---|---|
| largest file read into memory | 8 MiB |
| largest frame on the wire | 8 MiB |
| deepest nesting | 32 |

Depth is counted by scanning brackets, not by parsing — brackets inside a
double-quoted string do not count, and a backslash escapes whatever follows.
Everything outside such a string counts, including brackets in the places a
lenient parser also allows. Over-counting refuses a file no Sprout ever wrote;
under-counting hands the parser the input this exists to keep away from it.

The reason this is a pre-check is platform-specific but the rule is not: on
Android, exhausting the stack raises `StackOverflowError`, an `Error` that
`catch (e: Exception)` lets straight through. A Swift parser fails differently
and just as fatally. Neither can catch it after the fact.

**Vector:** `json-depth.json`
