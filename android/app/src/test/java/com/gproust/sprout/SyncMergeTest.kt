package com.gproust.sprout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gproust.sprout.data.SproutRepository
import com.gproust.sprout.data.foodHistories
import com.gproust.sprout.data.local.AllergyEntity
import com.gproust.sprout.data.local.FeedType
import com.gproust.sprout.data.local.FeedingEntity
import com.gproust.sprout.data.local.FoodPortion
import com.gproust.sprout.data.local.FoodReception
import com.gproust.sprout.data.local.MealFood
import com.gproust.sprout.data.local.MedicineDoseEntity
import com.gproust.sprout.data.local.MedicineEntity
import com.gproust.sprout.data.local.MilkStorage
import com.gproust.sprout.data.local.ParentProfileEntity
import com.gproust.sprout.data.local.PumpingEntity
import com.gproust.sprout.data.local.SproutDatabase
import com.gproust.sprout.data.sync.SyncEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Two phones, one baby.
 *
 * Each test runs two real databases side by side and moves replicas between
 * them, because the properties worth having are properties of the pair:
 * applying the same replica twice must change nothing, exchanging in either
 * order must converge, and a deletion must stay deleted — the failure this
 * whole design exists to prevent is the partner's copy quietly resurrecting
 * what someone deleted (ADR-0007).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncMergeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val household = "household-1"

    /** One phone: its database, the repository that writes to it, and its engine. */
    private inner class Phone(val name: String) {
        var clock = 1_000_000L
        val db: SproutDatabase = Room.inMemoryDatabaseBuilder(context, SproutDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repository = SproutRepository(db, now = { clock })
        val engine = SyncEngine(db, now = { clock })

        suspend fun replica(includePumping: Boolean = true) = engine.buildPayload(
            householdId = household,
            deviceId = name,
            deviceName = name,
            includePumping = includePumping,
        )

        suspend fun feedings() = db.feedingDao().observeForBaby(babyId()).first()
        suspend fun babyId() = db.babyDao().allForSync().first { it.deletedAt == null }.id
        suspend fun feedingUids() = feedings().map { it.uid }.toSet()

        suspend fun seedParent() = repository.saveParentProfile(ParentProfileEntity(name = name))

        /** Adds an as-needed medicine and hands back the stamped row. */
        suspend fun addMedicine(name: String): MedicineEntity {
            val id = repository.addMedicine(
                MedicineEntity(name = name, minIntervalMinutes = 6 * 60),
            )
            return db.medicineDao().allForSync().first { it.id == id }
        }

        suspend fun liveMedicines() = db.medicineDao().allForSync().filter { it.deletedAt == null }

        suspend fun liveDoses() = db.medicineDoseDao().allForSync().filter { it.deletedAt == null }

        /** What the First foods form offers back here: the household's own foods (BDR-20). */
        suspend fun knownFoods() = foodHistories(db.feedingDao().observeMealsWithFoods().first())
    }

    private val phones = mutableListOf<Phone>()

    private fun phone(name: String) = Phone(name).also { phones += it }

    @After
    fun tearDown() = phones.forEach { it.db.close() }

    private suspend fun Phone.logFeed(amountMl: Int, at: Long) {
        repository.addFeeding(FeedingEntity(type = FeedType.BOTTLE, amountMl = amountMl, startTime = at))
    }

    @Test
    fun `a phone with no history of its own adopts the other's`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.logFeed(90, at = 1_700_000_100_000)
        alex.logFeed(80, at = 1_700_000_200_000)

        val sam = phone("sam")
        sam.seedParent()
        assertFalse("the fresh phone has nothing yet", sam.engine.hasOwnHistory())

        val summary = sam.engine.merge(alex.replica())

        assertEquals("one baby and two feeds", 3, summary.added)
        assertEquals(0, summary.skipped)
        assertEquals("Léa", sam.db.babyDao().allForSync().single().name)
        assertEquals(listOf(80, 90), sam.feedings().mapNotNull { it.amountMl }.sorted())
    }

    @Test
    fun `merging the same replica twice changes nothing the second time`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.logFeed(90, at = 1_700_000_100_000)
        val replica = alex.replica()

        val sam = phone("sam")
        sam.seedParent()
        val first = sam.engine.merge(replica)
        val second = sam.engine.merge(replica)

        assertEquals(2, first.added)
        assertEquals("idempotent: nothing new the second time", 0, second.added)
        assertEquals(0, second.updated)
        assertEquals(2, second.alreadyKnown)
        assertEquals(1, sam.feedings().size)
    }

    @Test
    fun `each phone's own entries survive an exchange in either direction`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.logFeed(90, at = 1_700_000_100_000)

        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica())
        // Adopting a baby doesn't select it — the import flow does that; here it
        // is done by hand so this phone can log something of its own.
        sam.repository.setActiveBaby(sam.babyId())
        sam.clock += 1_000
        sam.logFeed(70, at = 1_700_000_300_000)

        // Both directions, and then both again: convergence, not ping-pong.
        alex.engine.merge(sam.replica())
        sam.engine.merge(alex.replica())
        alex.engine.merge(sam.replica())

        assertEquals("both phones hold the same entries", alex.feedingUids(), sam.feedingUids())
        assertEquals(2, alex.feedings().size)
        assertEquals(listOf(70, 90), alex.feedings().mapNotNull { it.amountMl }.sorted())
    }

    @Test
    fun `the later edit is the one that wins`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.logFeed(90, at = 1_700_000_100_000)

        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica())

        alex.clock += 5_000
        val corrected = alex.feedings().single().copy(amountMl = 120)
        alex.repository.addFeeding(corrected)

        val summary = sam.engine.merge(alex.replica())

        assertEquals(1, summary.updated)
        assertEquals(0, summary.added)
        assertEquals("the correction, not a second feed", 120, sam.feedings().single().amountMl)
    }

    @Test
    fun `a deletion reaches the other phone`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.logFeed(90, at = 1_700_000_100_000)
        alex.logFeed(80, at = 1_700_000_200_000)

        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica())

        alex.clock += 5_000
        alex.repository.deleteFeeding(alex.feedings().first())
        val summary = sam.engine.merge(alex.replica())

        assertEquals(1, summary.deleted)
        assertEquals(1, sam.feedings().size)
    }

    @Test
    fun `a deletion is not undone by a copy that predates it`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.logFeed(90, at = 1_700_000_100_000)
        val staleReplica = alex.replica()

        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(staleReplica)
        sam.clock += 5_000
        sam.repository.deleteFeeding(sam.feedings().single())

        // Alex's phone still holds the entry and offers it back.
        val summary = sam.engine.merge(staleReplica)

        assertEquals("resurrecting it would undo what the parent asked for", 0, summary.added)
        assertTrue(sam.feedings().isEmpty())
    }

    @Test
    fun `an erased baby is not restored by the other phone's copy`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.logFeed(90, at = 1_700_000_100_000)
        val replica = alex.replica()

        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(replica)
        sam.clock += 5_000
        sam.repository.deleteBaby(sam.babyId())

        val summary = sam.engine.merge(replica)

        assertEquals(0, summary.added)
        assertEquals("both the baby and its feed stay gone", 2, summary.skipped)
        assertTrue(sam.db.babyDao().allForSync().isEmpty())
        assertTrue(sam.db.feedingDao().allForSync().isEmpty())
    }

    @Test
    fun `the erasure travels, so the other phone lets it go too`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.logFeed(90, at = 1_700_000_100_000)

        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica())

        alex.clock += 5_000
        alex.repository.deleteBaby(alex.babyId())
        val summary = sam.engine.merge(alex.replica())

        assertEquals("the baby and its feed", 2, summary.deleted)
        assertTrue(sam.db.babyDao().allForSync().isEmpty())
        assertTrue(sam.db.feedingDao().allForSync().isEmpty())
    }

    @Test
    fun `the stash switch keeps expressed milk at home`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.repository.addPumping(
            PumpingEntity(time = 1_700_000_100_000, amountMl = 120, storage = MilkStorage.FRIDGE),
        )

        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica(includePumping = false))

        assertTrue("a replica without the stash merges like any other", sam.db.pumpingDao().allForSync().isEmpty())
        assertEquals("the rest still arrives", 1, sam.db.babyDao().allForSync().size)

        // And turning it back on shares it, without any special handling.
        sam.engine.merge(alex.replica(includePumping = true))
        assertEquals(120, sam.db.pumpingDao().allForSync().single().amountMl)
    }

    @Test
    fun `sharing from the pairing forward leaves the earlier entries at home`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.logFeed(90, at = 1_700_000_100_000)

        val pairedAt = alex.clock + 1
        alex.clock += 10_000
        alex.logFeed(80, at = 1_700_000_200_000)

        val sam = phone("sam")
        sam.seedParent()
        val summary = sam.engine.merge(alex.replica(), since = pairedAt)

        assertEquals("the baby, and only what was logged after pairing", 2, summary.added)
        assertEquals(1, summary.skipped)
        assertEquals(listOf(80), sam.db.feedingDao().allForSync().map { it.amountMl })
    }

    /**
     * A dose still points at its medicine after the trip (BDR-15).
     *
     * The one row in Sprout that names another row rather than a baby. Local ids
     * count from 1 on both phones, so a dose that travelled as `medicineId`
     * would land on whichever medicine happened to be first on the other
     * handset — and with one medicine each side, it would look right.
     *
     * So the medicines are deliberately created in a different order on the two
     * phones: if the link were positional, this is the test that would catch it.
     */
    @Test
    fun `a dose still names its own medicine after a merge`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        val ibuprofen = alex.addMedicine("Ibuprofen")
        val paracetamol = alex.addMedicine("Paracetamol")
        alex.repository.addMedicineDose(
            MedicineDoseEntity(medicineUid = paracetamol.uid, time = 1_700_000_100_000),
        )

        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica())

        val samsMedicines = sam.db.medicineDao().allForSync().associateBy { it.uid }
        val samsDose = sam.db.medicineDoseDao().allForSync().single()

        assertEquals("both medicines arrived", 2, samsMedicines.size)
        assertEquals("Paracetamol", samsMedicines.getValue(samsDose.medicineUid).name)
        // Not the other one, which is what a positional link would have given.
        assertTrue(samsDose.medicineUid != ibuprofen.uid)
    }

    /**
     * Removing a medicine takes its doses with it, and the other phone agrees.
     *
     * A dose left behind is a row naming a medicine nothing points at — and the
     * merge would hand it back at the next exchange, which is the resurrection
     * ADR-0007's tombstones exist to prevent.
     */
    @Test
    fun `removing a medicine removes its doses on both phones`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        val paracetamol = alex.addMedicine("Paracetamol")
        alex.repository.addMedicineDose(
            MedicineDoseEntity(medicineUid = paracetamol.uid, time = 1_700_000_100_000),
        )

        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica())
        assertEquals(1, sam.liveDoses().size)

        alex.clock += 10_000
        alex.repository.deleteMedicine(alex.db.medicineDao().allForSync().single())
        sam.engine.merge(alex.replica())

        assertTrue("the medicine is gone here too", sam.liveMedicines().isEmpty())
        assertTrue("and so is the dose that was of it", sam.liveDoses().isEmpty())
    }

    // --- First foods (BDR-20) ---------------------------------------------

    private val carrotInFrench = MealFood("Carotte", FoodPortion.SERVING, FoodReception.LIKED, ref = "carrot")
    private val ratatouille = MealFood("Ratatouille", FoodPortion.TASTE)

    private suspend fun Phone.logMeal(at: Long, vararg foods: MealFood) {
        repository.addFeeding(FeedingEntity(type = FeedType.SOLID, startTime = at, foods = foods.toList()))
    }

    /**
     * A meal's foods travel with the meal, the household's own included — and a
     * food the other phone added by hand is one this phone's form now offers
     * too, because the suggestions are read from the meals and not kept apart.
     */
    @Test
    fun `a meal's foods reach the other phone whole, the household's own ones included`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.logMeal(1_700_000_100_000, carrotInFrench, ratatouille)

        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica())

        assertEquals(listOf(carrotInFrench, ratatouille), sam.feedings().single().foods)
        assertEquals(setOf("ref:carrot", "ratatouille"), sam.knownFoods().map { it.key }.toSet())
    }

    /** A correction to a meal's list is a correction on both phones, not an addition. */
    @Test
    fun `a food taken off a meal is taken off on the other phone too`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.logMeal(1_700_000_100_000, carrotInFrench, ratatouille)
        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica())

        alex.clock += 5_000
        alex.repository.addFeeding(alex.feedings().single().copy(foods = listOf(carrotInFrench)))
        sam.engine.merge(alex.replica())

        assertEquals(listOf(carrotInFrench), sam.feedings().single().foods)
        assertEquals("nothing names the ratatouille any more", listOf("ref:carrot"), sam.knownFoods().map { it.key })
    }

    /**
     * Two parents, two languages, one carrot: a food from the list is counted by
     * its id on both phones, whatever each was called where it was logged.
     */
    @Test
    fun `a carrot logged in two languages is one food on both phones`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.logMeal(1_700_000_100_000, carrotInFrench)

        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica())
        sam.repository.setActiveBaby(sam.babyId())
        sam.clock += 1_000
        sam.logMeal(1_700_000_200_000, MealFood("Carrot", FoodPortion.TASTE, ref = "carrot"))
        alex.engine.merge(sam.replica())

        for (phone in listOf(alex, sam)) {
            val carrot = foodHistories(phone.feedings()).single()
            assertEquals(phone.name, "ref:carrot", carrot.key)
            assertEquals(phone.name, 2, carrot.timesOffered)
        }
    }

    // --- allergies (BDR-21) ------------------------------------------------

    private suspend fun Phone.liveAllergies() = db.allergyDao().allForSync().filter { it.deletedAt == null }

    /** Two parents each noting one on the same day keep both: each is its own row. */
    @Test
    fun `allergies noted on both phones are both kept`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica())
        sam.repository.setActiveBaby(sam.babyId())

        alex.clock += 1_000
        alex.repository.addAllergy(AllergyEntity(name = "Œuf"))
        sam.clock += 1_000
        sam.repository.addAllergy(AllergyEntity(name = "Carrot", ref = "carrot", confirmed = true))
        alex.engine.merge(sam.replica())
        sam.engine.merge(alex.replica())

        for (phone in listOf(alex, sam)) {
            assertEquals(phone.name, setOf("Œuf", "Carrot"), phone.liveAllergies().map { it.name }.toSet())
            assertTrue(phone.name, phone.liveAllergies().single { it.ref == "carrot" }.confirmed)
        }
    }

    /**
     * "Share from the pairing forward" leaves earlier entries at home, but not
     * an allergy: it is about who the baby is, like the baby itself, and the
     * parent pairing later is the one who most needs to know it.
     */
    @Test
    fun `an allergy noted before pairing still reaches the other phone`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.repository.addAllergy(AllergyEntity(name = "Cow's milk protein"))
        alex.logFeed(90, at = 1_700_000_100_000)
        val pairedAt = alex.clock + 1
        alex.clock += 10_000

        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica(), since = pairedAt)

        assertTrue("the feed stayed at home", sam.db.feedingDao().allForSync().isEmpty())
        assertEquals(listOf("Cow's milk protein"), sam.liveAllergies().map { it.name })
    }

    @Test
    fun `an allergy taken off on one phone is taken off on the other`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.repository.addAllergy(AllergyEntity(name = "Kiwi", ref = "kiwi"))
        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica())

        alex.clock += 5_000
        alex.repository.deleteAllergy(alex.liveAllergies().single())
        sam.engine.merge(alex.replica())

        assertTrue(sam.liveAllergies().isEmpty())
    }

    /** Erasing a baby erases its allergies, and the erasure travels with the rest. */
    @Test
    fun `an erased baby's allergies go with it on both phones`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.repository.addAllergy(AllergyEntity(name = "Kiwi", ref = "kiwi"))
        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica())

        alex.clock += 5_000
        alex.repository.deleteBaby(alex.babyId())
        sam.engine.merge(alex.replica())

        assertTrue(alex.db.allergyDao().allForSync().isEmpty())
        assertTrue(sam.db.allergyDao().allForSync().isEmpty())
    }

    /** The erasing phone can only name the entries it had. */
    @Test
    fun `entries logged since go with an erased baby`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        val sam = phone("sam")
        sam.seedParent()
        sam.engine.merge(alex.replica())
        sam.logFeed(90, at = 1_700_000_100_000)
        assertEquals(1, sam.db.feedingDao().allForSync().size)

        alex.clock += 5_000
        alex.repository.deleteBaby(alex.babyId())
        sam.engine.merge(alex.replica())

        assertTrue(sam.db.feedingDao().allForSync().isEmpty())
        assertEquals(null, sam.repository.ensureActiveBaby())
    }

    /** A merge archives the baby without touching this phone's selection. */
    @Test
    fun `an entry is not filed under a baby nobody tracks any more`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        val lea = alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        val noah = alex.repository.addBaby("Noah", birthDate = 1_699_000_000_000)
        alex.db.babyDao().setArchived(lea, true, 2_000_000)

        alex.logFeed(90, at = 1_700_000_100_000)

        assertEquals(noah, alex.repository.activeBabyIdNow())
        assertEquals(noah, alex.db.feedingDao().allForSync().single().babyId)
    }

    @Test
    fun `restoring the only baby selects it again`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        val lea = alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        alex.repository.archiveBaby(lea)
        assertEquals(null, alex.repository.activeBabyIdNow())

        alex.repository.restoreBaby(lea)

        assertEquals(lea, alex.repository.activeBabyIdNow())
    }

    @Test
    fun `a baby put away has no reminders to arm`() = runBlocking {
        val alex = phone("alex")
        alex.seedParent()
        val lea = alex.repository.addBaby("Léa", birthDate = 1_699_000_000_000)
        val medicine = alex.addMedicine("Paracetamol")
        alex.repository.updateMedicine(medicine.copy(remindWhenDue = true))
        assertEquals(1, alex.repository.medicinesWithReminders().size)

        alex.repository.archiveBaby(lea)

        assertTrue(alex.repository.medicinesWithReminders().isEmpty())
    }
}
