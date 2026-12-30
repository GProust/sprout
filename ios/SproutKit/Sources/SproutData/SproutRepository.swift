import Foundation
import GRDB
import SproutKit

/// Single point of access to persisted data, backing every screen.
///
/// Mirrors `data/SproutRepository.kt`, and keeps its two load-bearing rules:
///
/// - **The baby-scoped logs always follow the *active* baby.** Reads filter by
///   it and writes are stamped with it, so no screen has to thread a baby id
///   around and none can forget to.
/// - **This is the only place that stamps `uid` and `updatedAt`.** A record
///   written straight to the database is an unstamped row, which then loses
///   every merge. Keep it that way.
///
/// Reads are `AsyncSequence`s from GRDB's observation, which is what Room's
/// `Flow` is on the other side: the screen gets the current value and then every
/// change to it.
public final class SproutRepository: @unchecked Sendable {

    public let database: DatabaseQueue

    /// Called after any write that can change what the widget shows. Wired by
    /// the app; a no-op in tests.
    private let onWidgetDataChanged: @Sendable () async -> Void

    /// The clock, injectable so tests are not at the mercy of one.
    private let now: @Sendable () -> Int64

    public static let tombstoneRetentionMs = SproutKit.tombstoneRetentionMs

    public init(
        database: DatabaseQueue,
        now: @escaping @Sendable () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000) },
        onWidgetDataChanged: @escaping @Sendable () async -> Void = {}
    ) {
        self.database = database
        self.now = now
        self.onWidgetDataChanged = onWidgetDataChanged
    }

    // MARK: - Parent profile

    public var parentProfile: AsyncValueObservation<ParentProfile?> {
        observe { db in try ParentProfile.fetchOne(db, key: ParentProfile.singletonId) }
    }

    public func parentProfileOnce() throws -> ParentProfile? {
        try database.read { db in try ParentProfile.fetchOne(db, key: ParentProfile.singletonId) }
    }

    public func saveParentProfile(_ profile: ParentProfile) throws {
        try database.write { db in try profile.save(db) }
    }

    public func updateParentLastCheckIn(_ time: Int64) throws {
        try updateProfile { $0.lastCheckIn = time }
    }

    public func setAskHealing(_ ask: Bool) throws { try updateProfile { $0.askHealing = ask } }
    public func setAskBleeding(_ ask: Bool) throws { try updateProfile { $0.askBleeding = ask } }
    public func setAskBreasts(_ ask: Bool) throws { try updateProfile { $0.askBreasts = ask } }

    /// Turn the parent's own wellbeing tracking on or off; kept history is
    /// untouched, so switching it back on finds everything still there.
    public func setTrackWellbeing(_ track: Bool) throws {
        try updateProfile { $0.trackWellbeing = track }
    }

    private func updateProfile(_ change: (inout ParentProfile) -> Void) throws {
        try database.write { db in
            guard var profile = try ParentProfile.fetchOne(db, key: ParentProfile.singletonId) else { return }
            change(&profile)
            try profile.update(db)
        }
    }

    // MARK: - Babies

    /// Babies currently being tracked, in birth order.
    public var babies: AsyncValueObservation<[Baby]> {
        observe { db in
            try Baby
                .filter(Column("archived") == false && Column("deletedAt") == nil)
                .order(Column("birthDate"))
                .fetchAll(db)
        }
    }

    /// Babies the user has stopped tracking — kept, but out of the rotation.
    public var archivedBabies: AsyncValueObservation<[Baby]> {
        observe { db in
            try Baby
                .filter(Column("archived") == true && Column("deletedAt") == nil)
                .order(Column("birthDate"))
                .fetchAll(db)
        }
    }

    /// The active baby, or `nil` before onboarding has run.
    public var baby: AsyncValueObservation<Baby?> {
        observe { db in try Self.activeBaby(db) }
    }

    public func activeBabies() throws -> [Baby] {
        try database.read { db in
            try Baby
                .filter(Column("archived") == false && Column("deletedAt") == nil)
                .order(Column("birthDate"))
                .fetchAll(db)
        }
    }

    public func activeBaby(id: Int64) throws -> Baby? {
        try database.read { db in
            try Baby
                .filter(Column("id") == id && Column("archived") == false && Column("deletedAt") == nil)
                .fetchOne(db)
        }
    }

    public func activeBabyIdNow() throws -> Int64? {
        try parentProfileOnce()?.activeBabyId
    }

    public func babyName(id: Int64) throws -> String? {
        try database.read { db in try Baby.fetchOne(db, key: id)?.name }
    }

    public func activeBabyName() throws -> String? {
        try database.read { db in try Self.activeBaby(db)?.name }
    }

    @discardableResult
    public func addBaby(name: String, birthDate: Int64) throws -> Int64 {
        let timestamp = now()
        return try database.write { db in
            var baby = Baby(name: name.trimmingCharacters(in: .whitespacesAndNewlines), birthDate: birthDate)
            baby.uid = newUid()
            baby.updatedAt = timestamp
            try baby.insert(db)
            let id = baby.id ?? 0

            // The first baby becomes the active one; later ones do not steal
            // the selection from whoever is being tracked right now.
            if var profile = try ParentProfile.fetchOne(db, key: ParentProfile.singletonId),
               profile.activeBabyId == nil {
                profile.activeBabyId = id
                try profile.update(db)
            }
            return id
        }
    }

    public func updateBaby(_ baby: Baby) throws {
        let timestamp = now()
        try database.write { db in
            var copy = baby
            copy.updatedAt = timestamp
            if copy.uid.isEmpty { copy.uid = newUid() }
            try copy.update(db)
        }
    }

    public func setActiveBaby(id: Int64) throws {
        try updateProfile { $0.activeBabyId = id }
        Task { await onWidgetDataChanged() }
    }

    /// "Stop tracking": the baby leaves the rotation and the history stays.
    public func archiveBaby(id: Int64) throws {
        try setArchived(id: id, archived: true)
    }

    public func restoreBaby(id: Int64) throws {
        try setArchived(id: id, archived: false)
        try ensureActiveBaby()
    }

    /// Makes sure the selected baby is one that can be logged against, and
    /// returns it: `nil` only when no baby is tracked at all. From Android's
    /// `ensureActiveBaby`.
    ///
    /// The selection is this phone's, but what it points at is not. A merge can
    /// archive the selected baby or erase it, and a restore can bring back the
    /// only one there is; none of those touch the selection. Left pointing at
    /// nobody, or at a baby no card shows, every entry made afterwards vanished
    /// behind a form that closed as if it had saved. Called after a merge, on
    /// launch, and before anything is written.
    @discardableResult
    public func ensureActiveBaby() throws -> Int64? {
        let (id, moved) = try database.write { db -> (Int64?, Bool) in
            var profile = try ParentProfile.fetchOne(db, key: ParentProfile.singletonId)
            let tracked = Column("archived") == false && Column("deletedAt") == nil
            let selected = profile?.activeBabyId
            if let selected,
               try Baby.filter(Column("id") == selected && tracked).fetchCount(db) > 0 {
                return (selected, false)
            }
            let fallback = try Baby.filter(tracked).order(Column("birthDate")).fetchOne(db)?.id
            guard fallback != selected else { return (fallback, false) }
            profile?.activeBabyId = fallback
            try profile?.update(db)
            return (fallback, true)
        }
        if moved { Task { await onWidgetDataChanged() } }
        return id
    }

    private func setArchived(id: Int64, archived: Bool) throws {
        let timestamp = now()
        try database.write { db in
            guard var baby = try Baby.fetchOne(db, key: id) else { return }
            baby.archived = archived
            baby.updatedAt = timestamp
            try baby.update(db)

            // Archiving the active baby has to hand the selection to someone,
            // or the app opens on a baby nobody is tracking.
            if archived,
               var profile = try ParentProfile.fetchOne(db, key: ParentProfile.singletonId),
               profile.activeBabyId == id {
                profile.activeBabyId = try Baby
                    .filter(Column("archived") == false && Column("deletedAt") == nil)
                    .order(Column("birthDate"))
                    .fetchOne(db)?.id
                try profile.update(db)
            }
        }
        Task { await onWidgetDataChanged() }
    }

    // MARK: - Logs

    public var feedings: AsyncValueObservation<[Feeding]> {
        observeForActiveBaby { db, babyId in
            try Feeding
                .filter(Column("babyId") == babyId && Column("deletedAt") == nil)
                .order(Column("startTime").desc)
                .fetchAll(db)
        }
    }

    public var sleeps: AsyncValueObservation<[Sleep]> {
        observeForActiveBaby { db, babyId in
            try Sleep
                .filter(Column("babyId") == babyId && Column("deletedAt") == nil)
                .order(Column("startTime").desc)
                .fetchAll(db)
        }
    }

    public var diapers: AsyncValueObservation<[Diaper]> {
        observeForActiveBaby { db, babyId in
            try Diaper
                .filter(Column("babyId") == babyId && Column("deletedAt") == nil)
                .order(Column("time").desc)
                .fetchAll(db)
        }
    }

    public var growth: AsyncValueObservation<[Growth]> {
        observeForActiveBaby { db, babyId in
            try Growth
                .filter(Column("babyId") == babyId && Column("deletedAt") == nil)
                .order(Column("time").desc)
                .fetchAll(db)
        }
    }

    public var treatments: AsyncValueObservation<[Treatment]> {
        observeForActiveBaby { db, babyId in
            try Treatment
                .filter(Column("babyId") == babyId && Column("deletedAt") == nil)
                .order(Column("name"))
                .fetchAll(db)
        }
    }

    /// The active baby's as-needed medicines (BDR-15).
    public var medicines: AsyncValueObservation<[Medicine]> {
        observeForActiveBaby { db, babyId in
            try Medicine
                .filter(Column("babyId") == babyId && Column("deletedAt") == nil)
                .filter(Column("active") == true)
                .order(Column("name"))
                .fetchAll(db)
        }
    }

    /// Every dose of the active baby's medicines, newest first.
    ///
    /// All of them in one stream rather than one per medicine: the screen draws
    /// every medicine's state at once, and the traffic light is computed from
    /// this list rather than queried per row.
    public var medicineDoses: AsyncValueObservation<[MedicineDose]> {
        observeForActiveBaby { db, babyId in
            try MedicineDose
                .filter(Column("babyId") == babyId && Column("deletedAt") == nil)
                .order(Column("time").desc)
                .fetchAll(db)
        }
    }

    /// Pumping belongs to the parent, not to a baby (BDR-0007), so it is not
    /// scoped by the active one.
    public var pumpings: AsyncValueObservation<[Pumping]> {
        observe { db in
            try Pumping
                .filter(Column("deletedAt") == nil)
                .order(Column("time").desc)
                .fetchAll(db)
        }
    }

    public var wellbeing: AsyncValueObservation<[Wellbeing]> {
        observe { db in try Wellbeing.order(Column("time").desc).fetchAll(db) }
    }

    // MARK: - The whole household

    // The dashboard summarises every tracked baby at once (BDR-0009), so these
    // are not scoped to the active one. They are summaries rather than logs, so
    // they are bounded by a window instead of returning a baby's whole history
    // — the log screens are still where that lives.

    /// Every tracked baby's feeds since `since`.
    public func householdFeedings(since: Int64) -> AsyncValueObservation<[Feeding]> {
        observe { db in
            try Feeding
                .filter(Column("startTime") >= since && Column("deletedAt") == nil)
                .order(Column("startTime").desc)
                .fetchAll(db)
        }
    }

    /// Every tracked baby's sleeps since `since`.
    public func householdSleeps(since: Int64) -> AsyncValueObservation<[Sleep]> {
        observe { db in
            try Sleep
                .filter(Column("startTime") >= since && Column("deletedAt") == nil)
                .order(Column("startTime").desc)
                .fetchAll(db)
        }
    }

    /// Every tracked baby's nappies since `since`.
    public func householdDiapers(since: Int64) -> AsyncValueObservation<[Diaper]> {
        observe { db in
            try Diaper
                .filter(Column("time") >= since && Column("deletedAt") == nil)
                .order(Column("time").desc)
                .fetchAll(db)
        }
    }

    /// Every solid meal in the household that named its foods (BDR-20). The meal
    /// form's suggestions come from here rather than from the active baby, so
    /// twins starting solids together are offered the same carrot.
    ///
    /// Unbounded, unlike the summaries above: a food first logged in March is
    /// still one tap away in June. It stays small because it is only the meals
    /// that named something.
    public var householdMealsWithFoods: AsyncValueObservation<[Feeding]> {
        observe { db in
            try Feeding
                .filter(Column("type") == FeedType.SOLID.rawValue && Column("foods") != "" && Column("deletedAt") == nil)
                .order(Column("startTime").desc)
                .fetchAll(db)
        }
    }

    /// Every tracked baby's as-needed medicines (BDR-15).
    public var householdMedicines: AsyncValueObservation<[Medicine]> {
        observe { db in
            try Medicine
                .filter(Column("active") == true && Column("deletedAt") == nil)
                .order(Column("name"))
                .fetchAll(db)
        }
    }

    /// Every tracked baby's doses since `windowStart`, or since earlier when a
    /// medicine has a wait that reaches further back than the household's week.
    ///
    /// The window has to be wider than the daily maximum's, not equal to it: a
    /// medicine whose minimum wait is longer than a day would otherwise read as
    /// never given, and so as ready, on the one screen that says whether it is.
    public func householdMedicineDoses(windowStart: Int64) -> AsyncValueObservation<[MedicineDose]> {
        observe { db in
            let lookback = try Medicine
                .filter(Column("active") == true && Column("deletedAt") == nil)
                .fetchAll(db)
                .map(medicineLookbackMs)
                .max() ?? 0
            let since = windowStart - max(0, lookback - householdWindowMs)
            return try MedicineDose
                .filter(Column("time") >= since && Column("deletedAt") == nil)
                .order(Column("time").desc)
                .fetchAll(db)
        }
    }

    /// Sleeps still running, across every tracked baby — the dashboard shows
    /// them whichever baby is selected.
    public var ongoingSleeps: AsyncValueObservation<[Sleep]> {
        observe { db in
            try Sleep
                .filter(Column("endTime") == nil && Column("deletedAt") == nil)
                .order(Column("startTime").desc)
                .fetchAll(db)
        }
    }

    // MARK: - Writes

    public func addFeeding(_ feeding: Feeding) throws {
        guard let babyId = try ensureActiveBaby() else { return }
        try addFeeding(feeding, for: babyId)
    }

    public func addFeeding(_ feeding: Feeding, for babyId: Int64) throws {
        try upsert(feeding, babyId: babyId)
        Task { await onWidgetDataChanged() }
    }

    /// The uid of the selected baby, read once: the baby a timed feed is started for.
    public func activeBabyUidNow() throws -> String? {
        try database.read { db in try Self.activeBaby(db)?.uid }
    }

    /// Save a breastfeed timed on the nursing screen to the baby it was started
    /// for (`babyUid`), not to whichever one is selected by the time it is saved.
    /// From Android's `addTimedFeeding`.
    ///
    /// With twins the selection is a mode: a feed started from one baby's card,
    /// then the other's card tapped, used to be saved to the second baby. A
    /// session from before the baby was recorded has no `babyUid`, and a baby
    /// that is no longer here leaves nothing to resolve it to. Both go to the
    /// selected baby, as every timed feed used to, because keeping the feed is
    /// the lesser surprise. Returns the baby the feed went to, or nil if there
    /// was none.
    @discardableResult
    public func addTimedFeeding(_ feeding: Feeding, startedFor babyUid: String?) throws -> Int64? {
        let startedForId = try babyUid.flatMap { uid in
            try database.read { db in
                try Baby.filter(Column("uid") == uid && Column("deletedAt") == nil).fetchOne(db)?.id
            }
        }
        guard let babyId = try startedForId ?? ensureActiveBaby() else { return nil }
        try addFeeding(feeding, for: babyId)
        return babyId
    }

    public func deleteFeeding(_ feeding: Feeding) throws {
        try softDelete(feeding)
        Task { await onWidgetDataChanged() }
    }

    /// Joins two breastfeeds saved apart into the one feed they were (BDR-19):
    /// `earlier` gains `later`'s stretches, with the minutes between them kept
    /// as a break, and `later` is deleted. Returns whether anything was written.
    ///
    /// Both rows are read again inside the transaction rather than trusted from
    /// the screen. The confirmation can sit open while an exchange with another
    /// phone edits or deletes one of them, and joining a copy that has since
    /// changed would quietly undo that edit — or bring a deleted feed back
    /// inside another one.
    ///
    /// One transaction, so no phone is ever left holding a joined feed while the
    /// later one still exists — which would count its stretches twice.
    @discardableResult
    public func joinBreastfeeds(_ earlier: Feeding, _ later: Feeding) throws -> Bool {
        let timestamp = now()
        let joined = try database.write { db -> Bool in
            func current(_ feeding: Feeding) throws -> Feeding? {
                try Feeding
                    .filter(Column("uid") == feeding.uid && Column("deletedAt") == nil)
                    .fetchOne(db)
            }
            guard let first = try current(earlier),
                  let second = try current(later),
                  breastfeedJoinGap(first, second) != nil
            else { return false }

            var merged = joinedBreastfeed(first, second)
            merged.updatedAt = timestamp
            try merged.update(db)

            var gone = second
            gone.deletedAt = timestamp
            gone.updatedAt = timestamp
            try gone.update(db)
            return true
        }
        if joined { Task { await onWidgetDataChanged() } }
        return joined
    }

    /// Corrects one food on every meal of `babyId`'s that names it (BDR-20): the
    /// food whose ``foodIdentity(_:)`` is `from` becomes `to` — "carottes" typed
    /// by hand made into the carrot from the list, or merged into a food the
    /// household already has. How each meal gave it and how it went are kept.
    /// Returns how many meals were rewritten.
    ///
    /// The meals are read inside the transaction rather than taken from the
    /// screen, for the reason ``joinBreastfeeds(_:_:)`` gives: a meal that arrived
    /// from the other phone while the dialog was open is corrected too, and an
    /// edit that arrived is not undone. Each rewritten meal is stamped, so the
    /// correction reaches the other phone as the meals it changed.
    ///
    /// An allergy noted against the food follows it (BDR-21): leaving it on a
    /// name no meal uses any more would take the mark off every line the parent
    /// can see.
    @discardableResult
    public func relabelFood(babyId: Int64, from: String, to: MealFood) throws -> Int {
        let timestamp = now()
        return try database.write { db -> Int in
            let meals = try Feeding
                .filter(
                    Column("babyId") == babyId && Column("type") == FeedType.SOLID.rawValue
                        && Column("foods") != "" && Column("deletedAt") == nil
                )
                .fetchAll(db)
            var changed = 0
            for var meal in meals {
                guard let foods = relabelledFoods(meal.mealFoods, from: from, to: to) else { continue }
                meal.mealFoods = foods
                meal.updatedAt = timestamp
                try meal.update(db)
                changed += 1
            }
            let allergies = try Allergy
                .filter(Column("babyId") == babyId && Column("deletedAt") == nil)
                .fetchAll(db)
            for var allergy in allergies where allergyIdentity(allergy) == from {
                allergy.name = to.name
                allergy.ref = to.ref
                allergy.updatedAt = timestamp
                try allergy.update(db)
            }
            return changed
        }
    }

    public func addSleep(_ sleep: Sleep) throws {
        guard let babyId = try ensureActiveBaby() else { return }
        try upsert(sleep, babyId: babyId)
    }

    public func updateSleep(_ sleep: Sleep) throws {
        let timestamp = now()
        try database.write { db in
            var copy = sleep
            copy.updatedAt = timestamp
            try copy.update(db)
        }
    }

    public func deleteSleep(_ sleep: Sleep) throws { try softDelete(sleep) }

    public func addDiaper(_ diaper: Diaper) throws {
        guard let babyId = try ensureActiveBaby() else { return }
        try upsert(diaper, babyId: babyId)
    }

    public func deleteDiaper(_ diaper: Diaper) throws { try softDelete(diaper) }

    public func addGrowth(_ growth: Growth) throws {
        guard let babyId = try ensureActiveBaby() else { return }
        try upsert(growth, babyId: babyId)
    }

    public func deleteGrowth(_ growth: Growth) throws { try softDelete(growth) }

    @discardableResult
    public func addTreatment(_ treatment: Treatment) throws -> Int64? {
        guard let babyId = try ensureActiveBaby() else { return nil }
        let timestamp = now()
        return try database.write { db in
            var copy = treatment
            copy.babyId = babyId
            copy.uid = copy.uid.isEmpty ? newUid() : copy.uid
            copy.updatedAt = timestamp
            try copy.insert(db)
            return copy.id
        }
    }

    public func updateTreatment(_ treatment: Treatment) throws {
        let timestamp = now()
        try database.write { db in
            var copy = treatment
            copy.updatedAt = timestamp
            try copy.update(db)
        }
    }

    public func deleteTreatment(_ treatment: Treatment) throws { try softDelete(treatment) }

    @discardableResult
    public func addMedicine(_ medicine: Medicine) throws -> Int64? {
        guard let babyId = try ensureActiveBaby() else { return nil }
        let timestamp = now()
        return try database.write { db in
            var copy = medicine
            copy.babyId = babyId
            copy.uid = copy.uid.isEmpty ? newUid() : copy.uid
            copy.updatedAt = timestamp
            try copy.insert(db)
            return copy.id
        }
    }

    public func updateMedicine(_ medicine: Medicine) throws {
        let timestamp = now()
        try database.write { db in
            var copy = medicine
            copy.updatedAt = timestamp
            try copy.update(db)
        }
    }

    /// Removes a medicine and, with it, the doses that were of it.
    ///
    /// Both in one transaction. Leaving the doses would leave rows naming a
    /// medicine nothing points at any more — and a merge carrying the old uid
    /// back would resurrect a history the parent thought they had removed.
    public func deleteMedicine(_ medicine: Medicine) throws {
        let timestamp = now()
        try database.write { db in
            try db.execute(
                sql: """
                UPDATE medicine_dose SET deletedAt = ?, updatedAt = ?
                WHERE medicineUid = ? AND deletedAt IS NULL
                """,
                arguments: [timestamp, timestamp, medicine.uid]
            )
            try db.execute(
                sql: "UPDATE medicine SET deletedAt = ?, updatedAt = ? WHERE id = ?",
                arguments: [timestamp, timestamp, medicine.id]
            )
        }
    }

    public func medicine(id: Int64) throws -> Medicine? {
        try database.read { db in try Medicine.fetchOne(db, key: id) }
    }

    /// Records a dose as given.
    @discardableResult
    public func addMedicineDose(_ dose: MedicineDose) throws -> Int64? {
        guard let babyId = try ensureActiveBaby() else { return nil }
        let timestamp = now()
        return try database.write { db in
            var copy = dose
            copy.babyId = babyId
            copy.uid = copy.uid.isEmpty ? newUid() : copy.uid
            copy.updatedAt = timestamp
            try copy.insert(db)
            return copy.id
        }
    }

    /// Records a dose of `medicine`, on the baby the medicine belongs to rather
    /// than on whichever one is selected.
    ///
    /// The dashboard offers a dose for every baby in the household at once
    /// (BDR-16), and with twins the selected baby and the card that was touched
    /// are not the same thing — resolving the baby from the selection is how a
    /// sibling's paracetamol ends up in the wrong history.
    @discardableResult
    public func giveMedicineDose(_ medicine: Medicine, at time: Int64) throws -> Int64? {
        let timestamp = now()
        return try database.write { db in
            var dose = MedicineDose(
                babyId: medicine.babyId,
                medicineUid: medicine.uid,
                time: time,
                // The medicine's own per-application amount, copied onto the
                // dose so that editing the medicine later cannot rewrite what
                // was given last night (BDR-18).
                amount: medicine.doseAmount
            )
            dose.uid = newUid()
            dose.updatedAt = timestamp
            try dose.insert(db)
            return dose.id
        }
    }

    public func updateMedicineDose(_ dose: MedicineDose) throws {
        let timestamp = now()
        try database.write { db in
            var copy = dose
            copy.updatedAt = timestamp
            try copy.update(db)
        }
    }

    public func deleteMedicineDose(_ dose: MedicineDose) throws { try softDelete(dose) }

    /// The doses of `medicine` that can still count for something — everything
    /// the traffic light and the daily count need, and nothing more. How far
    /// back that goes depends on its own waits (``medicineLookbackMs(_:)``).
    public func recentDoses(of medicine: Medicine) throws -> [MedicineDose] {
        let since = now() - medicineLookbackMs(medicine)
        let medicineUid = medicine.uid
        return try database.read { db in
            try MedicineDose
                .filter(Column("medicineUid") == medicineUid)
                .filter(Column("time") >= since && Column("deletedAt") == nil)
                .order(Column("time").desc)
                .fetchAll(db)
        }
    }

    /// The active baby's medicines, read once — what the reminder scheduler
    /// plans from.
    public func medicinesForBabyOnce(_ babyId: Int64) throws -> [Medicine] {
        try database.read { db in
            try Medicine
                .filter(Column("babyId") == babyId && Column("deletedAt") == nil)
                .filter(Column("active") == true)
                .order(Column("name"))
                .fetchAll(db)
        }
    }

    public func treatment(id: Int64) throws -> Treatment? {
        try database.read { db in try Treatment.fetchOne(db, key: id) }
    }

    /// Active treatments that want a reminder — what the scheduler re-arms from.
    public func treatmentsWithReminders() throws -> [Treatment] {
        try database.read { db in
            try Treatment
                .filter(
                    Column("active") == true
                        && Column("remindersEnabled") == true
                        && Column("deletedAt") == nil
                )
                .fetchAll(db)
        }
    }

    public func addPumping(_ pumping: Pumping) throws {
        try upsert(pumping)
    }

    public func deletePumping(_ pumping: Pumping) throws { try softDelete(pumping) }

    public func addWellbeing(_ entry: Wellbeing) throws {
        try database.write { db in
            var copy = entry
            try copy.insert(db)
        }
    }

    public func deleteWellbeing(_ entry: Wellbeing) throws {
        guard let id = entry.id else { return }
        _ = try database.write { db in try Wellbeing.deleteOne(db, key: id) }
    }

    // MARK: - Queries the reminders and the widget need

    public func lastFeedTime(babyId: Int64) throws -> Int64? {
        try database.read { db in
            try Feeding
                .filter(Column("babyId") == babyId && Column("deletedAt") == nil)
                .order(Column("startTime").desc)
                .fetchOne(db)?.startTime
        }
    }

    public func lastFeedForActiveBaby() throws -> Feeding? {
        guard let babyId = try activeBabyIdNow() else { return nil }
        return try database.read { db in
            try Feeding
                .filter(Column("babyId") == babyId && Column("deletedAt") == nil)
                .order(Column("startTime").desc)
                .fetchOne(db)
        }
    }

    /// The most recent breastfeed since `since`, for the widget's "which side
    /// next" line.
    public func lastBreastFeed(babyId: Int64, since: Int64) throws -> Feeding? {
        try database.read { db in
            try Feeding
                .filter(
                    Column("babyId") == babyId
                        && Column("type") == FeedType.BREAST.rawValue
                        && Column("startTime") >= since
                        && Column("deletedAt") == nil
                )
                .order(Column("startTime").desc)
                .fetchOne(db)
        }
    }

    public func lastBreastFeedForActiveBaby(since: Int64) throws -> Feeding? {
        guard let babyId = try activeBabyIdNow() else { return nil }
        return try lastBreastFeed(babyId: babyId, since: since)
    }

    /// **Permanently delete a baby**: the second of the two deletion paths.
    ///
    /// An ordinary delete flags the row and keeps it. This erases the rows and
    /// keeps only their uids in `tombstone`, so the deletion still travels to the
    /// other phones without the data lingering on this one — which is the whole
    /// point of the pair. A partner's copy would otherwise resurrect every row at
    /// the next merge, forever.
    ///
    /// One transaction, tombstones written before the purge: a crash between the
    /// two would otherwise erase rows nothing remembers deleting.
    public func deleteBaby(id: Int64) throws {
        let timestamp = now()
        try database.write { db in
            func uids(_ table: String) throws -> [String] {
                try String.fetchAll(db, sql: "SELECT uid FROM \(table) WHERE babyId = ?", arguments: [id])
            }

            var tombstones: [Tombstone] = []
            for table in ["feeding", "sleep", "diaper", "growth", "treatment", "medicine", "medicine_dose", "allergy"] {
                tombstones += try uids(table).map {
                    Tombstone(uid: $0, entity: table, deletedAt: timestamp)
                }
            }
            if let babyUid = try String.fetchOne(
                db, sql: "SELECT uid FROM baby WHERE id = ?", arguments: [id]
            ) {
                tombstones.append(Tombstone(uid: babyUid, entity: "baby", deletedAt: timestamp))
            }
            for tombstone in tombstones { try tombstone.insert(db) }

            for table in ["feeding", "sleep", "diaper", "growth", "treatment", "medicine", "medicine_dose", "allergy"] {
                try db.execute(sql: "DELETE FROM \(table) WHERE babyId = ?", arguments: [id])
            }
            try db.execute(sql: "DELETE FROM baby WHERE id = ?", arguments: [id])

            // The selection has to go somewhere, or the app opens on a baby that
            // no longer exists.
            if var profile = try ParentProfile.fetchOne(db, key: ParentProfile.singletonId),
               profile.activeBabyId == id {
                profile.activeBabyId = try Baby
                    .filter(Column("archived") == false && Column("deletedAt") == nil)
                    .order(Column("birthDate"))
                    .fetchOne(db)?.id
                try profile.update(db)
            }
        }
        Task { await onWidgetDataChanged() }
    }

    // MARK: - One baby's whole history, read once

    /// The report needs every row for one named baby, not a stream and not the
    /// active one.
    ///
    /// **By id rather than by the active selection**, because the export is
    /// reached from a particular baby's page and a menu left on the wrong name
    /// must not be able to send the wrong child's record.
    public func feedingsForBabyOnce(_ babyId: Int64) throws -> [Feeding] {
        try allForBaby(babyId, ordered: "startTime")
    }

    public func sleepsForBabyOnce(_ babyId: Int64) throws -> [Sleep] {
        try allForBaby(babyId, ordered: "startTime")
    }

    public func diapersForBabyOnce(_ babyId: Int64) throws -> [Diaper] {
        try allForBaby(babyId, ordered: "time")
    }

    public func growthForBabyOnce(_ babyId: Int64) throws -> [Growth] {
        try allForBaby(babyId, ordered: "time")
    }

    public func treatmentsForBabyOnce(_ babyId: Int64) throws -> [Treatment] {
        try allForBaby(babyId, ordered: "startDate")
    }

    /// Every as-needed medicine of a baby, the retired ones included — unlike
    /// ``medicinesForBabyOnce(_:)``, which is the live list a screen draws.
    ///
    /// A medicine stopped last week was still given last week, and a document
    /// that quietly dropped it would be wrong about the very period it covers
    /// (BDR-18).
    public func allMedicinesForBabyOnce(_ babyId: Int64) throws -> [Medicine] {
        try allForBaby(babyId, ordered: "name")
    }

    public func medicineDosesForBabyOnce(_ babyId: Int64) throws -> [MedicineDose] {
        try allForBaby(babyId, ordered: "time")
    }

    // MARK: - Allergies (BDR-21)

    /// The active baby's allergies, as the household noted them, by name.
    public var allergies: AsyncValueObservation<[Allergy]> {
        observeForActiveBaby { db, babyId in
            try Allergy
                .filter(Column("babyId") == babyId && Column("deletedAt") == nil)
                .order(Column("name").collating(.nocase))
                .fetchAll(db)
        }
    }

    /// Notes an allergy on the active baby, or saves a correction to one.
    public func saveAllergy(_ allergy: Allergy) throws {
        if allergy.id == nil {
            guard let babyId = try ensureActiveBaby() else { return }
            try upsert(allergy, babyId: babyId)
        } else {
            try upsert(allergy, babyId: allergy.babyId)
        }
    }

    public func deleteAllergy(_ allergy: Allergy) throws { try softDelete(allergy) }

    public func allergiesForBabyOnce(_ babyId: Int64) throws -> [Allergy] {
        try allForBaby(babyId, ordered: "name")
    }

    private func allForBaby<T: FetchableRecord & TableRecord>(
        _ babyId: Int64,
        ordered column: String
    ) throws -> [T] {
        try database.read { db in
            try T
                .filter(Column("babyId") == babyId && Column("deletedAt") == nil)
                .order(Column(column))
                .fetchAll(db)
        }
    }

    // MARK: - Tombstones

    /// Erases tombstones past the retention window, and with them the soft-deleted
    /// rows they stand for.
    public func compactTombstones() throws {
        let cutoff = now() - Self.tombstoneRetentionMs
        try database.write { db in
            try db.execute(sql: "DELETE FROM tombstone WHERE deletedAt < ?", arguments: [cutoff])
            for table in [
                "baby", "feeding", "sleep", "diaper", "growth", "treatment",
                "medicine", "medicine_dose", "allergy", "pumping",
            ] {
                try db.execute(
                    sql: "DELETE FROM \(table) WHERE deletedAt IS NOT NULL AND deletedAt < ?",
                    arguments: [cutoff]
                )
            }
        }
    }

    // MARK: - Plumbing

    /// Stamps and writes a row that belongs to a baby.
    ///
    /// This is the only place `babyId`, `uid` and `updatedAt` are set. A record
    /// written anywhere else is an unstamped row, which then loses every merge.
    ///
    /// `save` and not `insert`, for the same reason as the parent-scoped one
    /// below: the Android DAO this mirrors is `OnConflictStrategy.REPLACE`, so a
    /// record handed back with its `id` already set is an edit of that row rather
    /// than a second row. `insert` would collide on the primary key — and every
    /// caller writes `try? repository.addFeeding(…)`, so the correction would go
    /// nowhere and say nothing.
    ///
    /// The uid is kept when there is one, so an edit stays the same row to the
    /// other phone and merges as the later write.
    private func upsert<T: SyncableRecord & BabyScoped>(_ record: T, babyId: Int64) throws {
        let timestamp = now()
        try database.write { db in
            var copy = record
            copy.babyId = babyId
            if copy.uid.isEmpty { copy.uid = newUid() }
            copy.updatedAt = timestamp
            try copy.save(db)
        }
    }

    /// The same, for a row that belongs to the parent rather than to a baby.
    ///
    /// `save` and not `insert`, matching Room's `OnConflictStrategy.REPLACE` on
    /// the Android DAO: a record handed back with its `id` already set is an
    /// edit of that row, not a second row. Moving a batch of milk to `USED` is
    /// exactly that, and `insert` would collide on the primary key and lose it.
    private func upsert<T: SyncableRecord>(_ record: T) throws {
        let timestamp = now()
        try database.write { db in
            var copy = record
            if copy.uid.isEmpty { copy.uid = newUid() }
            copy.updatedAt = timestamp
            try copy.save(db)
        }
    }

    /// Soft delete: flag the row, keep it (see ``Syncable``).
    ///
    /// `updatedAt` moves too, or the deletion loses to an older edit on the
    /// other phone and the row comes back.
    private func softDelete<T: SyncableRecord>(_ record: T) throws {
        guard record.id != nil else { return }
        let timestamp = now()
        try database.write { db in
            var copy = record
            copy.deletedAt = timestamp
            copy.updatedAt = timestamp
            try copy.update(db)
        }
    }

    private static func activeBaby(_ db: Database) throws -> Baby? {
        guard let activeId = try ParentProfile.fetchOne(db, key: ParentProfile.singletonId)?.activeBabyId
        else { return nil }
        return try Baby
            .filter(Column("id") == activeId && Column("deletedAt") == nil)
            .fetchOne(db)
    }

    private func observe<T>(
        _ fetch: @escaping @Sendable (Database) throws -> T
    ) -> AsyncValueObservation<T> {
        ValueObservation.tracking(fetch).values(in: database)
    }

    /// Reads that follow the active baby, and yield an empty result when there
    /// isn't one — before onboarding, or after the last baby is archived.
    private func observeForActiveBaby<T>(
        _ fetch: @escaping @Sendable (Database, Int64) throws -> [T]
    ) -> AsyncValueObservation<[T]> {
        observe { db in
            guard let babyId = try Self.activeBaby(db)?.id else { return [] }
            return try fetch(db, babyId)
        }
    }
}
