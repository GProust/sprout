import SproutKit

/// What accepting an invitation would do to this phone's pairing. From
/// `ui/sync/SyncViewModel.kt`.
public enum PairingChange: Equatable, Sendable {
    /// It is in no household yet.
    case join
    /// The same household with another key: what follows a phone being removed.
    case renew
    /// Another household, instead of the one it is in.
    case replace
}

/// Which of the three `invitation` is, or `nil` when it would change nothing.
///
/// ``PairingChange/renew`` is asked about like the others. Knowing a household's
/// id proves nothing: a phone that was removed from it still does.
public func pairingChange(from current: Pairing?, accepting invitation: SyncInvitation) -> PairingChange? {
    guard let current else { return .join }
    guard current.householdId == invitation.householdId else { return .replace }
    return current.secret == invitation.secret ? nil : .renew
}
