import GRDB
import XCTest
@testable import SproutData

/// The rules `SproutRepository` exists to enforce, checked here rather than
/// trusted: every one of them is invisible until a merge goes wrong.
final class SproutRepositoryTests: XCTestCase {

    private var queue: DatabaseQueue!
    private var clock: Int64 = 1_757_400_000_000
    private var repository: SproutRepository!

    override func setUpWithError() throws {
        queue = try SproutDatabase.inMemory()
        let start = clock
        repository = SproutRepository(database: queue, now: { start })
        try repository.saveParentProfile(
            ParentProfile(name: "Alex", gaveBirth: true, breastfeeding: true)
        )
    }

    private func makeBaby(_ name: String = "Robin") throws -> Int64 {
        try repository.addBaby(name: name, birthDate: clock - 20 * 24 * 60 * 60 * 1000)
    }

    /// GRDB has both a sync and an async `read`, and inside an `async` test the
    /// compiler reaches for the async one. Going through a non-async function
    /// leaves only one candidate, so the tests read the same whether or not they
    /// are async.
    private func read<T>(_ block: (Database) throws -> T) throws -> T {
        try queue.read(block)
    }

    // MARK: - Stamping

    func testAddingABabyStampsAUidAndTimestamp() throws {
        _ = try makeBaby()

        let baby = try XCTUnwrap(try repository.activeBabies().first)

        XCTAssertFalse(baby.uid.isEmpty)
        XCTAssertEqual(baby.updatedAt, clock)
    }

    /// Android generates uids with `UUID.randomUUID().toString()`, and the merge
    /// matches rows by exact string. An uppercase uid is a row no Android phone
    /// recognises as the same entry.
    func testUidsAreLowercase() throws {
        _ = try makeBaby()
        let baby = try XCTUnwrap(try repository.activeBabies().first)

        XCTAssertEqual(baby.uid, baby.uid.lowercased())
        XCTAssertEqual(baby.uid.count, 36, "a UUID string, hyphens included")
    }

    func testEveryLogIsStampedWithTheActiveBaby() throws {
        let babyId = try makeBaby()

        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 90, startTime: clock))
        try repository.addSleep(Sleep(startTime: clock))
        try repository.addDiaper(Diaper(time: clock, wet: true))
        try repository.addGrowth(Growth(time: clock, weightGrams: 4200))

        try read { db in
            XCTAssertEqual(try Feeding.fetchOne(db)?.babyId, babyId)
            XCTAssertEqual(try Sleep.fetchOne(db)?.babyId, babyId)
            XCTAssertEqual(try Diaper.fetchOne(db)?.babyId, babyId)
            XCTAssertEqual(try Growth.fetchOne(db)?.babyId, babyId)
            for uid in [
                try Feeding.fetchOne(db)?.uid, try Sleep.fetchOne(db)?.uid,
                try Diaper.fetchOne(db)?.uid, try Growth.fetchOne(db)?.uid,
            ] {
                XCTAssertFalse(uid?.isEmpty ?? true)
            }
        }
    }

    /// With no baby there is nothing to stamp, and a row stamped with 0 would be
    /// a row that belongs to nobody and syncs to nobody.
    func testALogWithoutAnActiveBabyIsNotWritten() throws {
        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 90, startTime: clock))

        try read { db in XCTAssertEqual(try Feeding.fetchCount(db), 0) }
    }

    // MARK: - Soft deletes

    func testDeletingFlagsTheRowRatherThanRemovingIt() throws {
        _ = try makeBaby()
        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 90, startTime: clock))
        let stored = try read { db in try Feeding.fetchOne(db) }
        let feeding = try XCTUnwrap(stored)

        try repository.deleteFeeding(feeding)

        try read { db in
            let row = try XCTUnwrap(try Feeding.fetchOne(db))
            XCTAssertNotNil(row.deletedAt, "the row must stay, flagged")
            XCTAssertEqual(row.updatedAt, clock, "or the deletion loses to an older edit")
        }
    }

    func testDeletedRowsAreNotRead() async throws {
        _ = try makeBaby()
        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 90, startTime: clock))
        let stored = try read { db in try Feeding.fetchOne(db) }
        let feeding = try XCTUnwrap(stored)
        try repository.deleteFeeding(feeding)

        for try await feedings in repository.feedings {
            XCTAssertTrue(feedings.isEmpty, "a forgotten deletedAt filter shows deleted entries again")
            break
        }
    }

    // MARK: - Joining two breastfeeds (BDR-19)

    /// The left side, then the right five minutes later; returned earlier first.
    private func twoHalves() throws -> (earlier: Feeding, later: Feeding) {
        func half(_ side: BreastSide, from: Int64, to: Int64) -> Feeding {
            Feeding(
                type: .BREAST,
                side: side,
                startTime: from,
                endTime: to,
                segments: [NursingSegment(side: side, startTime: from, endTime: to)]
            )
        }
        let minute: Int64 = 60_000
        try repository.addFeeding(half(.LEFT, from: clock, to: clock + 9 * minute))
        try repository.addFeeding(half(.RIGHT, from: clock + 14 * minute, to: clock + 20 * minute))
        let feeds = try read { db in try Feeding.order(Column("startTime")).fetchAll(db) }
        XCTAssertEqual(feeds.count, 2)
        return (feeds[0], feeds[1])
    }

    /// One act, not two: the other phone must never be handed a joined feed
    /// beside the half that was folded into it.
    func testJoiningLeavesOneFeedAndFlagsTheOther() throws {
        _ = try makeBaby()
        let (earlier, later) = try twoHalves()

        XCTAssertTrue(try repository.joinBreastfeeds(earlier, later))

        try read { db in
            let live = try Feeding.filter(Column("deletedAt") == nil).fetchAll(db)
            XCTAssertEqual(live.count, 1)
            let joined = try XCTUnwrap(live.first)
            XCTAssertEqual(joined.uid, earlier.uid)
            XCTAssertEqual(joined.startTime, earlier.startTime)
            XCTAssertEqual(joined.endTime, later.endTime)
            XCTAssertEqual(joined.side, .BOTH)
            XCTAssertEqual(joined.nursingSegments.count, 2)
            XCTAssertEqual(joined.updatedAt, clock, "stamped, so the join wins the merge")

            // Flagged rather than erased, so the deletion travels too.
            let gone = try XCTUnwrap(
                try Feeding.filter(Column("uid") == later.uid).fetchOne(db)
            )
            XCTAssertEqual(gone.deletedAt, clock)
            XCTAssertEqual(gone.updatedAt, clock)
        }
    }

    func testAFeedDeletedWhileTheConfirmationWasOpenIsNotJoined() throws {
        _ = try makeBaby()
        let (earlier, later) = try twoHalves()
        try repository.deleteFeeding(later)

        XCTAssertFalse(try repository.joinBreastfeeds(earlier, later))

        let kept = try read { db in try Feeding.filter(Column("uid") == earlier.uid).fetchOne(db) }
        XCTAssertEqual(kept, earlier, "nothing was written")
    }

    /// Joined from what the database holds, not from the copies the
    /// confirmation was opened on.
    func testTheJoinReadsTheFeedsAsTheyAreNow() throws {
        _ = try makeBaby()
        let (earlier, later) = try twoHalves()
        // Edited on the other phone and merged in while the dialog was up.
        var edited = later
        edited.notes = "Hiccups"
        try repository.addFeeding(edited)

        XCTAssertTrue(try repository.joinBreastfeeds(earlier, later))

        let joined = try read { db in try Feeding.filter(Column("uid") == earlier.uid).fetchOne(db) }
        XCTAssertEqual(joined?.notes, "Hiccups")
    }

    func testFeedsThatNoLongerQualifyAreLeftAlone() throws {
        _ = try makeBaby()
        let (earlier, later) = try twoHalves()
        // Moved an hour later by an edit: no longer a burp apart.
        let hour: Int64 = 60 * 60_000
        var moved = later
        moved.startTime += hour
        moved.endTime = (later.endTime ?? 0) + hour
        moved.segments = NursingSegmentCoding.encode(
            later.nursingSegments.map {
                NursingSegment(side: $0.side, startTime: $0.startTime + hour, endTime: $0.endTime + hour)
            }
        )
        try repository.addFeeding(moved)

        XCTAssertFalse(try repository.joinBreastfeeds(earlier, later))

        try read { db in
            XCTAssertEqual(try Feeding.filter(Column("deletedAt") == nil).fetchCount(db), 2)
        }
    }

    // MARK: - The active baby

    func testTheFirstBabyBecomesActiveAndLaterOnesDoNot() throws {
        let first = try makeBaby("Robin")
        let second = try makeBaby("Sam")

        XCTAssertEqual(try repository.activeBabyIdNow(), first)
        XCTAssertNotEqual(try repository.activeBabyIdNow(), second)
    }

    func testLogsFollowTheActiveBaby() async throws {
        let robin = try makeBaby("Robin")
        let sam = try makeBaby("Sam")

        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 90, startTime: clock))
        try repository.setActiveBaby(id: sam)
        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 120, startTime: clock))

        for try await feedings in repository.feedings {
            XCTAssertEqual(feedings.map(\.amountMl), [120], "Sam's feed only")
            break
        }

        try repository.setActiveBaby(id: robin)
        for try await feedings in repository.feedings {
            XCTAssertEqual(feedings.map(\.amountMl), [90], "Robin's feed only")
            break
        }
    }

    /// Archiving whoever is selected has to hand the selection on, or the app
    /// opens on a baby nobody is tracking.
    func testArchivingTheActiveBabyPassesTheSelectionOn() throws {
        let robin = try makeBaby("Robin")
        let sam = try makeBaby("Sam")

        try repository.archiveBaby(id: robin)

        XCTAssertEqual(try repository.activeBabyIdNow(), sam)
        XCTAssertEqual(try repository.activeBabies().map(\.name), ["Sam"])
    }

    /// Restoring the only baby there is used to leave nobody selected, and every
    /// entry after that was dropped without a word.
    func testRestoringTheOnlyBabySelectsItAgain() throws {
        let robin = try makeBaby("Robin")
        try repository.archiveBaby(id: robin)
        XCTAssertNil(try repository.activeBabyIdNow())

        try repository.restoreBaby(id: robin)

        XCTAssertEqual(try repository.activeBabyIdNow(), robin)
    }

    /// A merge archives the baby without touching this phone's selection.
    func testAnEntryIsNotFiledUnderABabyNobodyTracks() throws {
        let robin = try makeBaby("Robin")
        let sam = try makeBaby("Sam")
        try repository.database.write { db in
            try db.execute(sql: "UPDATE baby SET archived = 1 WHERE id = ?", arguments: [robin])
        }

        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 90, startTime: clock))

        XCTAssertEqual(try repository.activeBabyIdNow(), sam)
        XCTAssertEqual(try repository.feedingsForBabyOnce(sam).count, 1)
    }

    func testArchivingKeepsTheHistory() throws {
        let robin = try makeBaby("Robin")
        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 90, startTime: clock))

        try repository.archiveBaby(id: robin)

        try read { db in
            XCTAssertEqual(try Feeding.fetchCount(db), 1, "stop tracking is not delete")
        }
        try repository.restoreBaby(id: robin)
        XCTAssertEqual(try repository.activeBabies().map(\.name), ["Robin"])
    }

    // MARK: - A timed feed stays with its baby (#115)

    /// A breastfeed from the timer, as `stopNursing` saves it.
    private func timedFeed() -> Feeding {
        let minute: Int64 = 60_000
        return Feeding(
            type: .BREAST,
            side: .LEFT,
            startTime: clock,
            endTime: clock + 9 * minute,
            segments: [NursingSegment(side: .LEFT, startTime: clock, endTime: clock + 9 * minute)]
        )
    }

    private func savedTo() throws -> Int64? {
        try read { db in try Feeding.fetchAll(db) }.first?.babyId
    }

    /// Léa's feed started from her card, Noah's card tapped a minute later: the
    /// selection is Noah's by the time the feed is saved, and the feed is still
    /// Léa's. The same cases as `TimedFeedRepositoryTest.kt`.
    func testTheFeedGoesToTheBabyItWasStartedFor() throws {
        let lea = try makeBaby("Léa")
        let noah = try makeBaby("Noah")
        let startedFor = try repository.activeBabyUidNow()
        try repository.setActiveBaby(id: noah)

        XCTAssertEqual(try repository.addTimedFeeding(timedFeed(), startedFor: startedFor), lea)
        XCTAssertEqual(try savedTo(), lea)
    }

    func testTheSelectedBabyIsTheOneAFeedStartsFor() throws {
        _ = try makeBaby("Léa")
        let noah = try makeBaby("Noah")
        try repository.setActiveBaby(id: noah)

        let uid = try read { db in try Baby.fetchOne(db, key: noah)?.uid }
        XCTAssertEqual(try repository.activeBabyUidNow(), uid)
    }

    /// A session left running by the version before, which named no baby.
    func testASessionThatNamesNoBabyGoesToTheSelectedOne() throws {
        _ = try makeBaby("Léa")
        let noah = try makeBaby("Noah")
        try repository.setActiveBaby(id: noah)

        XCTAssertEqual(try repository.addTimedFeeding(timedFeed(), startedFor: nil), noah)
        XCTAssertEqual(try savedTo(), noah)
    }

    /// A baby that is no longer here: the feed is kept, on the selected baby.
    func testABabyNoLongerHereLeavesTheFeedToTheSelectedOne() throws {
        _ = try makeBaby("Léa")
        let noah = try makeBaby("Noah")
        try repository.setActiveBaby(id: noah)

        XCTAssertEqual(
            try repository.addTimedFeeding(timedFeed(), startedFor: "not-a-baby-any-more"),
            noah
        )
        XCTAssertEqual(try savedTo(), noah)
    }

    // MARK: - Pumping belongs to the parent

    func testPumpingIsNotScopedToABaby() async throws {
        let robin = try makeBaby("Robin")
        let sam = try makeBaby("Sam")
        try repository.addPumping(Pumping(time: clock, amountMl: 60, storage: .FRIDGE))

        for babyId in [robin, sam] {
            try repository.setActiveBaby(id: babyId)
            for try await pumpings in repository.pumpings {
                XCTAssertEqual(pumpings.count, 1, "the same session, whoever is selected (BDR-0007)")
                break
            }
        }
    }

    /// Moving a batch of milk to `USED` hands the *same* row back, and it has to
    /// stay one row.
    ///
    /// Room's DAO inserts with `OnConflictStrategy.REPLACE`, so on Android this
    /// is an update; a plain GRDB `insert` would collide on the primary key
    /// instead, the write would be dropped, and the stash would keep counting
    /// milk the parent had already given.
    func testMarkingMilkUsedEditsTheBatchRatherThanAddingOne() throws {
        _ = try makeBaby()
        try repository.addPumping(Pumping(time: clock, amountMl: 120, storage: .FRIDGE))
        var stored = try XCTUnwrap(try read { db in try Pumping.fetchOne(db) })
        let uid = stored.uid

        stored.storage = .USED
        try repository.addPumping(stored)

        try read { db in
            XCTAssertEqual(try Pumping.fetchCount(db), 1, "an edit, not a second session")
            let after = try XCTUnwrap(try Pumping.fetchOne(db))
            XCTAssertEqual(after.storage, .USED)
            XCTAssertEqual(after.amountMl, 120, "only where it went changed")
            XCTAssertEqual(after.uid, uid, "the same row keeps its identity across a merge")
        }
    }

    // MARK: - Permanently deleting a baby

    /// The second of the two deletion paths (ADR-0007): the rows go, their uids
    /// stay. Without the tombstones a partner's copy resurrects every one of them
    /// at the next merge, forever.
    func testPermanentlyDeletingABabyLeavesTombstonesAndNoRows() throws {
        let robin = try makeBaby("Robin")
        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 90, startTime: clock))
        try repository.addSleep(Sleep(startTime: clock))
        try repository.addDiaper(Diaper(time: clock, wet: true))
        try repository.addGrowth(Growth(time: clock, weightGrams: 4200))

        let babyUid = try XCTUnwrap(try repository.activeBabies().first?.uid)
        let feedingUid = try XCTUnwrap(try read { db in try Feeding.fetchOne(db)?.uid })

        try repository.deleteBaby(id: robin)

        try read { db in
            XCTAssertEqual(try Baby.fetchCount(db), 0, "the rows are gone, not flagged")
            XCTAssertEqual(try Feeding.fetchCount(db), 0)
            XCTAssertEqual(try Sleep.fetchCount(db), 0)
            XCTAssertEqual(try Diaper.fetchCount(db), 0)
            XCTAssertEqual(try Growth.fetchCount(db), 0)

            let tombstones = try Tombstone.fetchAll(db)
            XCTAssertEqual(tombstones.count, 5, "one per erased row, the baby included")
            XCTAssertTrue(tombstones.contains { $0.uid == babyUid && $0.entity == "baby" })
            XCTAssertTrue(tombstones.contains { $0.uid == feedingUid && $0.entity == "feeding" })
            XCTAssertTrue(tombstones.allSatisfy { $0.deletedAt == self.clock })
        }
    }

    /// Erasing whoever is selected has to hand the selection on, or the app opens
    /// on a baby that no longer exists.
    func testPermanentlyDeletingTheActiveBabyPassesTheSelectionOn() throws {
        let robin = try makeBaby("Robin")
        let sam = try makeBaby("Sam")

        try repository.deleteBaby(id: robin)

        XCTAssertEqual(try repository.activeBabyIdNow(), sam)
        XCTAssertEqual(try repository.activeBabies().map(\.name), ["Sam"])
    }

    /// Deleting the last baby leaves no selection rather than a stale one.
    func testDeletingTheLastBabyLeavesNoSelection() throws {
        let robin = try makeBaby("Robin")

        try repository.deleteBaby(id: robin)

        XCTAssertNil(try repository.activeBabyIdNow())
    }

    /// One baby's deletion must not take another's history with it.
    func testAnotherBabysHistorySurvives() throws {
        let robin = try makeBaby("Robin")
        let sam = try makeBaby("Sam")
        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 90, startTime: clock))
        try repository.setActiveBaby(id: sam)
        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 120, startTime: clock))

        try repository.deleteBaby(id: robin)

        try read { db in
            XCTAssertEqual(try Feeding.fetchAll(db).map(\.amountMl), [120], "Sam's feed only")
            XCTAssertEqual(try Baby.fetchAll(db).map(\.name), ["Sam"])
        }
    }

    // MARK: - Tombstones

    func testCompactionErasesRowsPastTheRetentionWindow() throws {
        _ = try makeBaby()
        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 90, startTime: clock))
        let stored = try read { db in try Feeding.fetchOne(db) }
        let feeding = try XCTUnwrap(stored)
        try repository.deleteFeeding(feeding)

        // A repository whose clock is well past the retention window.
        let later = clock + SproutRepository.tombstoneRetentionMs + 1
        let future = SproutRepository(database: queue, now: { later })
        try future.compactTombstones()

        try read { db in
            XCTAssertEqual(try Feeding.fetchCount(db), 0, "past retention the row goes for good")
        }
    }

    func testCompactionLeavesRecentDeletionsAlone() throws {
        _ = try makeBaby()
        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 90, startTime: clock))
        let stored = try read { db in try Feeding.fetchOne(db) }
        let feeding = try XCTUnwrap(stored)
        try repository.deleteFeeding(feeding)

        try repository.compactTombstones()

        try read { db in
            XCTAssertEqual(
                try Feeding.fetchCount(db), 1,
                "a partner who has not synced this week still needs to hear about it"
            )
        }
    }

    // MARK: - Reminder queries

    func testLastFeedTimeIgnoresDeletedFeeds() throws {
        let babyId = try makeBaby()
        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 90, startTime: clock - 10_000))
        try repository.addFeeding(Feeding(type: .BOTTLE, amountMl: 90, startTime: clock))
        let latest = try read { db in try Feeding.order(Column("startTime").desc).fetchOne(db) }
        let newest = try XCTUnwrap(latest)

        XCTAssertEqual(try repository.lastFeedTime(babyId: babyId), clock)

        try repository.deleteFeeding(newest)

        XCTAssertEqual(
            try repository.lastFeedTime(babyId: babyId), clock - 10_000,
            "a deleted feed must not hold off the reminder"
        )
    }

    func testTreatmentsWithRemindersExcludesStoppedAndSilentOnes() throws {
        _ = try makeBaby()
        try repository.addTreatment(Treatment(name: "Vitamin D", startDate: clock))
        try repository.addTreatment(
            Treatment(name: "Finished course", startDate: clock, active: false)
        )
        try repository.addTreatment(
            Treatment(name: "No reminder", startDate: clock, remindersEnabled: false)
        )

        XCTAssertEqual(try repository.treatmentsWithReminders().map(\.name), ["Vitamin D"])
    }

    // MARK: - Correcting a food (BDR-20)

    private func meal(_ at: Int64, _ foods: MealFood...) -> Feeding {
        Feeding(type: .SOLID, startTime: at, foods: foods)
    }

    /// Every meal that named the food is corrected and stamped, so the
    /// correction travels; a meal that never named it is not rewritten.
    func testEveryMealThatNamedTheFoodIsCorrectedAndStamped() throws {
        let sam = try makeBaby("Sam")
        let hour: Int64 = 60 * 60_000
        try repository.addFeeding(meal(clock, MealFood(name: "carottes", portion: .SERVING, reception: .LIKED)), for: sam)
        try repository.addFeeding(meal(clock + hour, MealFood(name: "Pea"), MealFood(name: "carottes")), for: sam)
        try repository.addFeeding(meal(clock + 2 * hour, MealFood(name: "Pea")), for: sam)
        let before = try read { db in try Feeding.fetchAll(db) }
        let later = clock + 24 * hour
        repository = SproutRepository(database: queue, now: { later })

        XCTAssertEqual(
            try repository.relabelFood(babyId: sam, from: "carottes", to: MealFood(name: "Carotte", ref: "carrot")),
            2
        )

        let after = try read { db in try Feeding.fetchAll(db) }
        XCTAssertEqual(after.filter { $0.updatedAt == later }.count, 2)
        let first = try XCTUnwrap(after.first { $0.startTime == clock })
        XCTAssertEqual(first.mealFoods, [MealFood(name: "Carotte", portion: .SERVING, reception: .LIKED, ref: "carrot")])
        let untouched = try XCTUnwrap(after.first { $0.mealFoods == [MealFood(name: "Pea")] })
        XCTAssertEqual(untouched.updatedAt, before.first { $0.uid == untouched.uid }?.updatedAt)

        XCTAssertEqual(foodHistories(after).map(\.key).sorted(), ["pea", "ref:carrot"])
        XCTAssertEqual(Set(after.map(\.uid)), Set(before.map(\.uid)), "the same meals, corrected")
    }

    func testATwinsMealsAndDeletedMealsAreLeftAlone() throws {
        let sam = try makeBaby("Sam")
        let robin = try makeBaby("Robin")
        try repository.addFeeding(meal(clock, MealFood(name: "carottes")), for: robin)
        try repository.addFeeding(meal(clock, MealFood(name: "carottes")), for: sam)
        let gone = try XCTUnwrap(try read { db in try Feeding.filter(Column("babyId") == sam).fetchOne(db) })
        try repository.deleteFeeding(gone)

        XCTAssertEqual(
            try repository.relabelFood(babyId: sam, from: "carottes", to: MealFood(name: "Carotte", ref: "carrot")),
            0
        )

        let names = try read { db in try Feeding.fetchAll(db) }.map { $0.mealFoods.first?.name }
        XCTAssertEqual(names, ["carottes", "carottes"])
    }

    /// An allergy noted against the food follows it, so the mark stays on the
    /// line the parent sees (BDR-21).
    func testAnAllergyNotedAgainstTheFoodFollowsTheCorrection() throws {
        let sam = try makeBaby("Sam")
        try repository.addFeeding(meal(clock, MealFood(name: "carottes")), for: sam)
        try repository.saveAllergy(Allergy(name: "carottes", confirmed: true))
        let later = clock + 60 * 60_000
        repository = SproutRepository(database: queue, now: { later })

        try repository.relabelFood(babyId: sam, from: "carottes", to: MealFood(name: "Carotte", ref: "carrot"))

        let allergy = try XCTUnwrap(try read { db in try Allergy.fetchOne(db) })
        XCTAssertEqual(allergy.name, "Carotte")
        XCTAssertEqual(allergy.ref, "carrot")
        XCTAssertTrue(allergy.confirmed, "still the parent's own statement")
        XCTAssertEqual(allergy.updatedAt, later, "stamped, so it travels")
    }
}
