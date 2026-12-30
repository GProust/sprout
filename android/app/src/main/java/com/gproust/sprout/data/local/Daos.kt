package com.gproust.sprout.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/*
 * Deleting a syncable row is a two-step business since ADR-0007.
 *
 * `softDelete` is the ordinary one: the row stays, stamped with `deletedAt`, so
 * the deletion can be told to the partner's phone instead of being silently
 * undone by it at the next merge. Every read therefore filters
 * `deletedAt IS NULL` — a missing filter shows deleted entries again.
 *
 * `purge*` is the permanent one, behind "delete a baby and all of their logs":
 * the rows really are erased, and `SproutRepository` records their uids in
 * `tombstone` first so the deletion still travels.
 *
 * `compact` finishes both off once the retention window has passed.
 */

@Dao
interface BabyDao {
    /** Babies still being tracked, in birth order (oldest first). */
    @Query("SELECT * FROM baby WHERE archived = 0 AND deletedAt IS NULL ORDER BY birthDate ASC, id ASC")
    fun observeActiveBabies(): Flow<List<BabyEntity>>

    /** Babies the user has stopped tracking. */
    @Query("SELECT * FROM baby WHERE archived = 1 AND deletedAt IS NULL ORDER BY birthDate ASC, id ASC")
    fun observeArchivedBabies(): Flow<List<BabyEntity>>

    @Query("SELECT * FROM baby WHERE id = :id AND deletedAt IS NULL LIMIT 1")
    fun observeBaby(id: Long): Flow<BabyEntity?>

    @Query("SELECT * FROM baby WHERE archived = 0 AND deletedAt IS NULL ORDER BY birthDate ASC, id ASC LIMIT 1")
    suspend fun firstActiveBaby(): BabyEntity?

    /** All tracked babies, as a one-shot list (for (re)scheduling reminders). */
    @Query("SELECT * FROM baby WHERE archived = 0 AND deletedAt IS NULL")
    suspend fun activeBabiesOnce(): List<BabyEntity>

    /** A baby by id, only if it still exists and is being tracked. */
    @Query("SELECT * FROM baby WHERE id = :id AND archived = 0 AND deletedAt IS NULL LIMIT 1")
    suspend fun activeBabyById(id: Long): BabyEntity?

    @Query("SELECT name FROM baby WHERE id = :id AND deletedAt IS NULL LIMIT 1")
    suspend fun nameById(id: Long): String?

    @Query("SELECT uid FROM baby WHERE id = :id LIMIT 1")
    suspend fun uidById(id: Long): String?

    @Insert
    suspend fun insert(baby: BabyEntity): Long

    @Upsert
    suspend fun upsert(baby: BabyEntity)

    @Query("UPDATE baby SET archived = :archived, updatedAt = :now WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean, now: Long)

    /** Erase a baby for good — the deletion is carried by a `tombstone` row instead. */
    @Query("DELETE FROM baby WHERE id = :id")
    suspend fun purgeById(id: Long)
    // --- Partner sync (ADR-0007).

    @Query("SELECT * FROM baby")
    suspend fun allForSync(): List<BabyEntity>

    @Query("SELECT * FROM baby WHERE uid = :uid LIMIT 1")
    suspend fun findByUid(uid: String): BabyEntity?

    @Query("SELECT COUNT(*) FROM baby")
    suspend fun countForSync(): Int

    @Query("DELETE FROM baby WHERE uid = :uid")
    suspend fun purgeByUid(uid: String)

}

@Dao
interface ParentProfileDao {
    @Query("SELECT * FROM parent_profile WHERE id = 1 LIMIT 1")
    fun observeProfile(): Flow<ParentProfileEntity?>

    @Query("SELECT * FROM parent_profile WHERE id = 1 LIMIT 1")
    suspend fun profileOnce(): ParentProfileEntity?

    @Upsert
    suspend fun upsert(profile: ParentProfileEntity)

    @Query("UPDATE parent_profile SET lastCheckIn = :time WHERE id = 1")
    suspend fun updateLastCheckIn(time: Long)

    @Query("UPDATE parent_profile SET activeBabyId = :babyId WHERE id = 1")
    suspend fun updateActiveBaby(babyId: Long?)

    @Query("UPDATE parent_profile SET askHealing = :ask WHERE id = 1")
    suspend fun updateAskHealing(ask: Boolean)

    @Query("UPDATE parent_profile SET askBleeding = :ask WHERE id = 1")
    suspend fun updateAskBleeding(ask: Boolean)

    @Query("UPDATE parent_profile SET askBreasts = :ask WHERE id = 1")
    suspend fun updateAskBreasts(ask: Boolean)

    @Query("UPDATE parent_profile SET trackWellbeing = :track WHERE id = 1")
    suspend fun updateTrackWellbeing(track: Boolean)
}

@Dao
interface FeedingDao {
    @Query("SELECT * FROM feeding WHERE babyId = :babyId AND deletedAt IS NULL ORDER BY startTime DESC")
    fun observeForBaby(babyId: Long): Flow<List<FeedingEntity>>

    /** Epoch millis of the most recent feed for a baby, or null if none yet. */
    @Query("SELECT MAX(startTime) FROM feeding WHERE babyId = :babyId AND deletedAt IS NULL")
    suspend fun lastFeedTime(babyId: Long): Long?

    /** The most recent feed of any kind for a baby, or null if none yet (for the widget). */
    @Query(
        "SELECT * FROM feeding WHERE babyId = :babyId AND deletedAt IS NULL " +
            "ORDER BY startTime DESC LIMIT 1",
    )
    suspend fun lastFeed(babyId: Long): FeedingEntity?

    /**
     * The most recent breastfeed started at or after [since], or null. Kept
     * apart from [lastFeed] because a bottle in between must not hide which
     * breast the next feed should start on (for the widget).
     */
    @Query(
        "SELECT * FROM feeding WHERE babyId = :babyId AND type = 'BREAST' " +
            "AND startTime >= :since AND deletedAt IS NULL ORDER BY startTime DESC LIMIT 1",
    )
    suspend fun lastBreastFeedSince(babyId: Long, since: Long): FeedingEntity?

    /**
     * Every tracked baby's feeds since [since], newest first.
     *
     * The one read that deliberately crosses babies: the dashboard summarises
     * the whole household at once, so it cannot go through the active-baby
     * flows ([BDR-9](docs/decisions/0009-the-dashboard-is-the-household.md)).
     * Bounded by a window rather than unbounded — it is a summary, not a log.
     */
    @Query("SELECT * FROM feeding WHERE startTime >= :since AND deletedAt IS NULL ORDER BY startTime DESC")
    fun observeAllSince(since: Long): Flow<List<FeedingEntity>>

    /**
     * Every baby's solid meals that listed a food, newest first — the
     * household's own list of foods, which the meal form offers back (BDR-20).
     *
     * Unbounded, unlike [observeAllSince]: a food first logged in March is
     * still one tap away in June. It stays small because it is only the meals
     * that named something.
     */
    @Query(
        "SELECT * FROM feeding WHERE type = 'SOLID' AND foods != '' AND deletedAt IS NULL " +
            "ORDER BY startTime DESC",
    )
    fun observeMealsWithFoods(): Flow<List<FeedingEntity>>

    /** One baby's meals that named any food, for correcting one of them everywhere (BDR-20). */
    @Query(
        "SELECT * FROM feeding WHERE babyId = :babyId AND type = 'SOLID' AND foods != '' " +
            "AND deletedAt IS NULL",
    )
    suspend fun mealsWithFoods(babyId: Long): List<FeedingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: FeedingEntity)

    @Query("UPDATE feeding SET deletedAt = :now, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: Long, now: Long)

    @Query("SELECT uid FROM feeding WHERE babyId = :babyId")
    suspend fun uidsForBaby(babyId: Long): List<String>

    @Query("DELETE FROM feeding WHERE babyId = :babyId")
    suspend fun purgeForBaby(babyId: Long)

    @Query("DELETE FROM feeding WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun compact(cutoff: Long)

    // --- Partner sync (ADR-0007). `allForSync` deliberately does *not* filter
    // `deletedAt`: a soft-deleted row is how the deletion travels.

    @Query("SELECT * FROM feeding")
    suspend fun allForSync(): List<FeedingEntity>

    @Query("SELECT * FROM feeding WHERE uid = :uid LIMIT 1")
    suspend fun findByUid(uid: String): FeedingEntity?

    @Update
    suspend fun update(entity: FeedingEntity)

    @Query("DELETE FROM feeding WHERE uid = :uid")
    suspend fun purgeByUid(uid: String)

}

@Dao
interface SleepDao {
    @Query("SELECT * FROM sleep WHERE babyId = :babyId AND deletedAt IS NULL ORDER BY startTime DESC")
    fun observeForBaby(babyId: Long): Flow<List<SleepEntity>>

    /** Every tracked baby's sleeps since [since] — see [FeedingDao.observeAllSince]. */
    @Query("SELECT * FROM sleep WHERE startTime >= :since AND deletedAt IS NULL ORDER BY startTime DESC")
    fun observeAllSince(since: Long): Flow<List<SleepEntity>>

    /**
     * Sleeps that have started and not yet ended, for any baby.
     *
     * Deliberately unwindowed: a nap someone forgot to close is exactly the
     * one the dashboard has to surface, however long ago it began.
     */
    @Query("SELECT * FROM sleep WHERE endTime IS NULL AND deletedAt IS NULL ORDER BY startTime DESC")
    fun observeOngoing(): Flow<List<SleepEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SleepEntity)

    @Query("UPDATE sleep SET deletedAt = :now, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: Long, now: Long)

    @Query("SELECT uid FROM sleep WHERE babyId = :babyId")
    suspend fun uidsForBaby(babyId: Long): List<String>

    @Query("DELETE FROM sleep WHERE babyId = :babyId")
    suspend fun purgeForBaby(babyId: Long)

    @Query("DELETE FROM sleep WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun compact(cutoff: Long)

    // --- Partner sync (ADR-0007). `allForSync` deliberately does *not* filter
    // `deletedAt`: a soft-deleted row is how the deletion travels.

    @Query("SELECT * FROM sleep")
    suspend fun allForSync(): List<SleepEntity>

    @Query("SELECT * FROM sleep WHERE uid = :uid LIMIT 1")
    suspend fun findByUid(uid: String): SleepEntity?

    @Update
    suspend fun update(entity: SleepEntity)

    @Query("DELETE FROM sleep WHERE uid = :uid")
    suspend fun purgeByUid(uid: String)

}

@Dao
interface DiaperDao {
    @Query("SELECT * FROM diaper WHERE babyId = :babyId AND deletedAt IS NULL ORDER BY time DESC")
    fun observeForBaby(babyId: Long): Flow<List<DiaperEntity>>

    /** Every tracked baby's nappies since [since] — see [FeedingDao.observeAllSince]. */
    @Query("SELECT * FROM diaper WHERE time >= :since AND deletedAt IS NULL ORDER BY time DESC")
    fun observeAllSince(since: Long): Flow<List<DiaperEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DiaperEntity)

    @Query("UPDATE diaper SET deletedAt = :now, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: Long, now: Long)

    @Query("SELECT uid FROM diaper WHERE babyId = :babyId")
    suspend fun uidsForBaby(babyId: Long): List<String>

    @Query("DELETE FROM diaper WHERE babyId = :babyId")
    suspend fun purgeForBaby(babyId: Long)

    @Query("DELETE FROM diaper WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun compact(cutoff: Long)

    // --- Partner sync (ADR-0007). `allForSync` deliberately does *not* filter
    // `deletedAt`: a soft-deleted row is how the deletion travels.

    @Query("SELECT * FROM diaper")
    suspend fun allForSync(): List<DiaperEntity>

    @Query("SELECT * FROM diaper WHERE uid = :uid LIMIT 1")
    suspend fun findByUid(uid: String): DiaperEntity?

    @Update
    suspend fun update(entity: DiaperEntity)

    @Query("DELETE FROM diaper WHERE uid = :uid")
    suspend fun purgeByUid(uid: String)

}

@Dao
interface GrowthDao {
    @Query("SELECT * FROM growth WHERE babyId = :babyId AND deletedAt IS NULL ORDER BY time DESC")
    fun observeForBaby(babyId: Long): Flow<List<GrowthEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: GrowthEntity)

    @Query("UPDATE growth SET deletedAt = :now, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: Long, now: Long)

    @Query("SELECT uid FROM growth WHERE babyId = :babyId")
    suspend fun uidsForBaby(babyId: Long): List<String>

    @Query("DELETE FROM growth WHERE babyId = :babyId")
    suspend fun purgeForBaby(babyId: Long)

    @Query("DELETE FROM growth WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun compact(cutoff: Long)

    // --- Partner sync (ADR-0007). `allForSync` deliberately does *not* filter
    // `deletedAt`: a soft-deleted row is how the deletion travels.

    @Query("SELECT * FROM growth")
    suspend fun allForSync(): List<GrowthEntity>

    @Query("SELECT * FROM growth WHERE uid = :uid LIMIT 1")
    suspend fun findByUid(uid: String): GrowthEntity?

    @Update
    suspend fun update(entity: GrowthEntity)

    @Query("DELETE FROM growth WHERE uid = :uid")
    suspend fun purgeByUid(uid: String)

}

@Dao
interface TreatmentDao {
    /** Active treatments for a baby. */
    @Query(
        "SELECT * FROM treatment WHERE babyId = :babyId AND active = 1 " +
            "AND deletedAt IS NULL ORDER BY name ASC",
    )
    fun observeForBaby(babyId: Long): Flow<List<TreatmentEntity>>

    @Query("SELECT * FROM treatment WHERE id = :id AND deletedAt IS NULL LIMIT 1")
    suspend fun getById(id: Long): TreatmentEntity?

    /** Every active treatment with reminders on — used to (re)schedule alarms, e.g. after a reboot. */
    @Query(
        "SELECT * FROM treatment WHERE active = 1 AND remindersEnabled = 1 AND deletedAt IS NULL " +
            "AND babyId IN (SELECT id FROM baby WHERE archived = 0 AND deletedAt IS NULL)",
    )
    suspend fun activeWithReminders(): List<TreatmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TreatmentEntity): Long

    @Update
    suspend fun update(entity: TreatmentEntity)

    @Query("UPDATE treatment SET deletedAt = :now, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: Long, now: Long)

    @Query("SELECT uid FROM treatment WHERE babyId = :babyId")
    suspend fun uidsForBaby(babyId: Long): List<String>

    @Query("DELETE FROM treatment WHERE babyId = :babyId")
    suspend fun purgeForBaby(babyId: Long)

    @Query("DELETE FROM treatment WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun compact(cutoff: Long)

    // --- Partner sync (ADR-0007). `allForSync` deliberately does *not* filter
    // `deletedAt`: a soft-deleted row is how the deletion travels.

    @Query("SELECT * FROM treatment")
    suspend fun allForSync(): List<TreatmentEntity>

    @Query("SELECT * FROM treatment WHERE uid = :uid LIMIT 1")
    suspend fun findByUid(uid: String): TreatmentEntity?

    @Query("DELETE FROM treatment WHERE uid = :uid")
    suspend fun purgeByUid(uid: String)

}

@Dao
interface MedicineDao {
    /** Active as-needed medicines for a baby (BDR-15). */
    @Query(
        "SELECT * FROM medicine WHERE babyId = :babyId AND active = 1 " +
            "AND deletedAt IS NULL ORDER BY name ASC",
    )
    fun observeForBaby(babyId: Long): Flow<List<MedicineEntity>>

    /**
     * Every tracked baby's active medicines at once — what the dashboard reads,
     * because it summarises the whole household rather than the active baby
     * (BDR-9). Rows belonging to a baby the dashboard is not showing are
     * dropped when the summaries are folded, as the other household reads do.
     */
    @Query("SELECT * FROM medicine WHERE active = 1 AND deletedAt IS NULL ORDER BY name ASC")
    fun observeAllActive(): Flow<List<MedicineEntity>>

    /**
     * Every as-needed medicine of a baby, the retired ones included — what the
     * doctor's record reads (BDR-18). A medicine stopped last week was still
     * given last week, and a document that quietly dropped it would be wrong
     * about the very period it covers.
     */
    @Query("SELECT * FROM medicine WHERE babyId = :babyId AND deletedAt IS NULL ORDER BY name ASC")
    suspend fun allForBabyOnce(babyId: Long): List<MedicineEntity>

    @Query("SELECT * FROM medicine WHERE id = :id AND deletedAt IS NULL LIMIT 1")
    suspend fun getById(id: Long): MedicineEntity?

    /**
     * Every active medicine that wants a reminder — what the alarms are
     * (re)built from, after a reboot or after a dose is logged.
     */
    @Query(
        "SELECT * FROM medicine WHERE active = 1 AND remindWhenDue = 1 AND deletedAt IS NULL " +
            "AND babyId IN (SELECT id FROM baby WHERE archived = 0 AND deletedAt IS NULL)",
    )
    suspend fun activeWithReminders(): List<MedicineEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: MedicineEntity): Long

    @Update
    suspend fun update(entity: MedicineEntity)

    @Query("UPDATE medicine SET deletedAt = :now, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: Long, now: Long)

    @Query("SELECT uid FROM medicine WHERE babyId = :babyId")
    suspend fun uidsForBaby(babyId: Long): List<String>

    @Query("DELETE FROM medicine WHERE babyId = :babyId")
    suspend fun purgeForBaby(babyId: Long)

    @Query("DELETE FROM medicine WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun compact(cutoff: Long)

    // --- Partner sync (ADR-0007). `allForSync` deliberately does *not* filter
    // `deletedAt`: a soft-deleted row is how the deletion travels.

    @Query("SELECT * FROM medicine")
    suspend fun allForSync(): List<MedicineEntity>

    @Query("SELECT * FROM medicine WHERE uid = :uid LIMIT 1")
    suspend fun findByUid(uid: String): MedicineEntity?

    @Query("DELETE FROM medicine WHERE uid = :uid")
    suspend fun purgeByUid(uid: String)

}

@Dao
interface MedicineDoseDao {
    /**
     * Every dose of a baby's medicines, newest first.
     *
     * All of them in one stream rather than one query per medicine: the screen
     * shows every medicine's state at once, and a dozen flows that all change
     * together is a dozen recompositions where one will do.
     */
    @Query("SELECT * FROM medicine_dose WHERE babyId = :babyId AND deletedAt IS NULL ORDER BY time DESC")
    fun observeForBaby(babyId: Long): Flow<List<MedicineDoseEntity>>

    /**
     * The doses of one medicine since [since], newest first — what the traffic
     * light and the daily count are computed from.
     */
    @Query(
        "SELECT * FROM medicine_dose WHERE medicineUid = :medicineUid AND time >= :since " +
            "AND deletedAt IS NULL ORDER BY time DESC",
    )
    suspend fun recentFor(medicineUid: String, since: Long): List<MedicineDoseEntity>

    /** Every baby's doses since [since] — the dashboard's read. */
    @Query("SELECT * FROM medicine_dose WHERE time >= :since AND deletedAt IS NULL ORDER BY time DESC")
    fun observeAllSince(since: Long): Flow<List<MedicineDoseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: MedicineDoseEntity): Long

    @Update
    suspend fun update(entity: MedicineDoseEntity)

    @Query("UPDATE medicine_dose SET deletedAt = :now, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: Long, now: Long)

    /**
     * Soft-deletes every dose of a medicine, so that removing the medicine does
     * not leave its doses behind for a merge to reattach to a medicine created
     * later under the same name.
     */
    @Query("UPDATE medicine_dose SET deletedAt = :now, updatedAt = :now WHERE medicineUid = :medicineUid AND deletedAt IS NULL")
    suspend fun softDeleteForMedicine(medicineUid: String, now: Long)

    /** Every dose of a baby's medicines, oldest first — the doctor's record's read. */
    @Query(
        "SELECT * FROM medicine_dose WHERE babyId = :babyId AND deletedAt IS NULL ORDER BY time ASC",
    )
    suspend fun allForBabyOnce(babyId: Long): List<MedicineDoseEntity>

    @Query("SELECT uid FROM medicine_dose WHERE babyId = :babyId")
    suspend fun uidsForBaby(babyId: Long): List<String>

    @Query("DELETE FROM medicine_dose WHERE babyId = :babyId")
    suspend fun purgeForBaby(babyId: Long)

    @Query("DELETE FROM medicine_dose WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun compact(cutoff: Long)

    // --- Partner sync (ADR-0007).

    @Query("SELECT * FROM medicine_dose")
    suspend fun allForSync(): List<MedicineDoseEntity>

    @Query("SELECT * FROM medicine_dose WHERE uid = :uid LIMIT 1")
    suspend fun findByUid(uid: String): MedicineDoseEntity?

    @Query("DELETE FROM medicine_dose WHERE uid = :uid")
    suspend fun purgeByUid(uid: String)

}

@Dao
interface AllergyDao {
    /** A baby's allergies, by name (BDR-21). */
    @Query("SELECT * FROM allergy WHERE babyId = :babyId AND deletedAt IS NULL ORDER BY name COLLATE NOCASE ASC")
    fun observeForBaby(babyId: Long): Flow<List<AllergyEntity>>

    /** The same, once — what the documents that leave read. */
    @Query("SELECT * FROM allergy WHERE babyId = :babyId AND deletedAt IS NULL ORDER BY name COLLATE NOCASE ASC")
    suspend fun allForBabyOnce(babyId: Long): List<AllergyEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: AllergyEntity): Long

    @Update
    suspend fun update(entity: AllergyEntity)

    @Query("UPDATE allergy SET deletedAt = :now, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: Long, now: Long)

    @Query("SELECT uid FROM allergy WHERE babyId = :babyId")
    suspend fun uidsForBaby(babyId: Long): List<String>

    @Query("DELETE FROM allergy WHERE babyId = :babyId")
    suspend fun purgeForBaby(babyId: Long)

    @Query("DELETE FROM allergy WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun compact(cutoff: Long)

    // --- Partner sync (ADR-0007).

    @Query("SELECT * FROM allergy")
    suspend fun allForSync(): List<AllergyEntity>

    @Query("SELECT * FROM allergy WHERE uid = :uid LIMIT 1")
    suspend fun findByUid(uid: String): AllergyEntity?

    @Query("DELETE FROM allergy WHERE uid = :uid")
    suspend fun purgeByUid(uid: String)
}

@Dao
interface PumpingDao {
    /** Every pumping session, newest first (the parent's, not a baby's). */
    @Query("SELECT * FROM pumping WHERE deletedAt IS NULL ORDER BY time DESC")
    fun observeAll(): Flow<List<PumpingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: PumpingEntity)

    @Query("UPDATE pumping SET deletedAt = :now, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: Long, now: Long)

    @Query("DELETE FROM pumping WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun compact(cutoff: Long)

    // --- Partner sync (ADR-0007). `allForSync` deliberately does *not* filter
    // `deletedAt`: a soft-deleted row is how the deletion travels.

    @Query("SELECT * FROM pumping")
    suspend fun allForSync(): List<PumpingEntity>

    @Query("SELECT * FROM pumping WHERE uid = :uid LIMIT 1")
    suspend fun findByUid(uid: String): PumpingEntity?

    @Update
    suspend fun update(entity: PumpingEntity)

    @Query("DELETE FROM pumping WHERE uid = :uid")
    suspend fun purgeByUid(uid: String)

}

/**
 * The parent's own check-ins. Never synced (ADR-0007), so no uid, no tombstone:
 * a delete here is a plain delete.
 */
@Dao
interface WellbeingDao {
    @Query("SELECT * FROM wellbeing ORDER BY time DESC")
    fun observeAll(): Flow<List<WellbeingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: WellbeingEntity)

    @Delete
    suspend fun delete(entity: WellbeingEntity)
}

@Dao
interface TombstoneDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tombstones: List<TombstoneEntity>)

    /** Whether a row is known to be deleted — asked before merging one in (phase 1). */
    @Query("SELECT EXISTS(SELECT 1 FROM tombstone WHERE uid = :uid)")
    suspend fun exists(uid: String): Boolean

    @Query("SELECT * FROM tombstone")
    suspend fun all(): List<TombstoneEntity>

    @Query("DELETE FROM tombstone WHERE deletedAt < :cutoff")
    suspend fun compact(cutoff: Long)
}
