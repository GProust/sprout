package com.gproust.sprout

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gproust.sprout.data.HOME_TILE_IDS
import com.gproust.sprout.data.HomeTileIds
import com.gproust.sprout.data.moveTile
import com.gproust.sprout.data.local.Bleeding
import com.gproust.sprout.data.local.BreastSide
import com.gproust.sprout.data.local.BreastState
import com.gproust.sprout.data.local.DeliveryType
import com.gproust.sprout.data.local.DiaperEntity
import com.gproust.sprout.data.local.AllergyEntity
import com.gproust.sprout.data.local.FeedType
import com.gproust.sprout.data.local.FeedingEntity
import com.gproust.sprout.data.local.FoodPortion
import com.gproust.sprout.data.local.FoodReception
import com.gproust.sprout.data.local.GrowthEntity
import com.gproust.sprout.data.local.MedicineDoseEntity
import com.gproust.sprout.data.local.MealFood
import com.gproust.sprout.data.local.MedicineEntity
import com.gproust.sprout.data.local.MilkStorage
import com.gproust.sprout.data.local.NursingSegment
import com.gproust.sprout.data.local.ParentProfileEntity
import com.gproust.sprout.data.local.PumpingEntity
import com.gproust.sprout.data.local.Recovery
import com.gproust.sprout.data.local.SleepEntity
import com.gproust.sprout.data.local.SleepPlace
import com.gproust.sprout.data.local.SleepPosition
import com.gproust.sprout.data.local.StoolColor
import com.gproust.sprout.data.local.TreatmentEntity
import com.gproust.sprout.data.local.WellbeingEntity
import com.gproust.sprout.data.sync.Pairing
import com.gproust.sprout.data.sync.SyncInvitation
import com.gproust.sprout.data.sync.SyncInvitationCodec
import com.gproust.sprout.data.sync.SyncSecret
import com.gproust.sprout.data.sync.nearby.NearbySettings
import com.gproust.sprout.data.TourStep
import com.gproust.sprout.data.tourSteps
import com.gproust.sprout.ui.settings.CustomiseHomeScreen
import com.gproust.sprout.ui.settings.FeedingReminderSettings
import com.gproust.sprout.ui.settings.HomeLayoutSettings
import com.gproust.sprout.ui.checkin.DailyCheckInScreen
import com.gproust.sprout.ui.diaper.DiaperScreen
import com.gproust.sprout.ui.feeding.FeedingScreen
import com.gproust.sprout.ui.feeding.NursingScreen
import com.gproust.sprout.ui.foods.FoodsScreen
import com.gproust.sprout.ui.growth.GrowthScreen
import com.gproust.sprout.ui.medicines.MedicinesScreen
import com.gproust.sprout.ui.health.HealthScreen
import com.gproust.sprout.ui.baby.BabyScreen
import com.gproust.sprout.ui.home.HomeScreen
import com.gproust.sprout.ui.home.MedicineDismissals
import com.gproust.sprout.ui.whatsnew.WhatsNewSettings
import com.gproust.sprout.ui.you.YouScreen
import com.gproust.sprout.ui.onboarding.OnboardingScreen
import com.gproust.sprout.ui.profile.ProfileScreen
import com.gproust.sprout.ui.pumping.PumpingScreen
import com.gproust.sprout.ui.report.ReportScreen
import com.gproust.sprout.ui.settings.SettingsScreen
import com.gproust.sprout.ui.sleep.SleepScreen
import com.gproust.sprout.ui.stats.StatsScreen
import com.gproust.sprout.ui.sync.InvitationFileCard
import com.gproust.sprout.ui.sync.InvitationQrCard
import com.gproust.sprout.ui.sync.SyncScreen
import com.gproust.sprout.ui.sync.SyncViewModel
import com.gproust.sprout.ui.tour.LocalTourTargets
import com.gproust.sprout.ui.tour.TourOverlay
import com.gproust.sprout.ui.tour.TourTargets
import com.gproust.sprout.ui.treatments.TreatmentsScreen
import com.gproust.sprout.ui.feeding.NursingSessionStore
import com.gproust.sprout.ui.theme.SproutTheme
import com.gproust.sprout.widget.LAST_BREAST_WINDOW_MS
import com.gproust.sprout.widget.SproutWidgetUi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Renders each visual feature — clicking through the multi-step flows — and
 * writes a PNG per page to the app's internal files dir, which CI pulls off the
 * emulator and commits to the PR. Not a pass/fail test; it produces screenshots.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private val app
        get() = instrumentation.targetContext.applicationContext as SproutApplication

    private val outputDir: File
        get() = File(instrumentation.targetContext.filesDir, "screenshots").also { it.mkdirs() }

    /** Set in [seed] so captures can reference the first baby (e.g. its reminder override). */
    private var leaId = 0L

    /** Set in [seed] so the last capture can archive the twin and shoot a one-baby home. */
    private var noahId = 0L

    private fun seed() = runBlocking {
        val repo = app.repository
        val now = System.currentTimeMillis()
        val min = 60_000L
        val hour = 3_600_000L
        val day = 24L * hour
        // Twins, to show the baby switcher and the babies manager.
        val lea = repo.addBaby("Léa", now - 21 * day)
        leaId = lea
        noahId = repo.addBaby("Noah", now - 21 * day)
        repo.saveParentProfile(
            ParentProfileEntity(
                1L,
                "Marise",
                gaveBirth = true,
                breastfeeding = true,
                deliveryType = DeliveryType.CESAREAN,
                lastCheckIn = null,
                activeBabyId = lea,
            ),
        )
        // Logs are stamped with the active baby (Léa). The odd 2 h 15 min age
        // lets the widget capture show both units of its elapsed-time line.
        repo.addFeeding(FeedingEntity(type = FeedType.BREAST, side = BreastSide.LEFT, startTime = now - 2 * hour - 15 * min))
        // A completed breastfeed that switched sides twice (left → right → left)
        // — shows the per-stretch breakdown with a time range for each.
        val nurseStart = now - 4 * hour
        repo.addFeeding(
            FeedingEntity(
                type = FeedType.BREAST,
                side = BreastSide.BOTH,
                startTime = nurseStart,
                endTime = nurseStart + 13 * min,
                leftDurationMs = 9 * min,
                rightDurationMs = 4 * min,
                segments = listOf(
                    NursingSegment(BreastSide.LEFT, nurseStart, nurseStart + 6 * min),
                    NursingSegment(BreastSide.RIGHT, nurseStart + 6 * min, nurseStart + 10 * min),
                    NursingSegment(BreastSide.LEFT, nurseStart + 10 * min, nurseStart + 13 * min),
                ),
            ),
        )
        repo.addFeeding(FeedingEntity(type = FeedType.BOTTLE, amountMl = 120, startTime = now - 5 * hour))
        // One feed saved as two: the left side stopped and saved, five minutes
        // of winding, the right side started afresh. The history offers to
        // join them back into the one feed they were (BDR-19).
        val halfStart = now - 7 * hour
        repo.addFeeding(
            FeedingEntity(
                type = FeedType.BREAST,
                side = BreastSide.LEFT,
                startTime = halfStart,
                endTime = halfStart + 9 * min,
                leftDurationMs = 9 * min,
                segments = listOf(NursingSegment(BreastSide.LEFT, halfStart, halfStart + 9 * min)),
            ),
        )
        repo.addFeeding(
            FeedingEntity(
                type = FeedType.BREAST,
                side = BreastSide.RIGHT,
                startTime = halfStart + 14 * min,
                endTime = halfStart + 20 * min,
                rightDurationMs = 6 * min,
                segments = listOf(NursingSegment(BreastSide.RIGHT, halfStart + 14 * min, halfStart + 20 * min)),
            ),
        )
        // Expressed milk: a bottle in the fridge, two bags in the freezer, and
        // one already given — so the stash card shows both places and the
        // history shows a used batch alongside stored ones.
        repo.addPumping(PumpingEntity(time = now - 3 * hour, amountMl = 120, side = BreastSide.BOTH, storage = MilkStorage.FRIDGE))
        repo.addPumping(PumpingEntity(time = now - 26 * hour, amountMl = 90, side = BreastSide.LEFT, storage = MilkStorage.FREEZER))
        repo.addPumping(PumpingEntity(time = now - 30 * hour, amountMl = 110, side = BreastSide.RIGHT, storage = MilkStorage.FREEZER))
        repo.addPumping(PumpingEntity(time = now - 28 * hour, amountMl = 60, storage = MilkStorage.USED))
        // Enough sleeps, in enough places, for the statistics card to have a
        // breakdown to draw — including one that says nothing, which is what a
        // real record looks like.
        repo.addSleep(
            SleepEntity(
                startTime = now - 4 * hour,
                endTime = now - 2 * hour,
                position = SleepPosition.BACK,
                place = SleepPlace.OWN_BED,
            ),
        )
        repo.addSleep(
            SleepEntity(
                startTime = now - 16 * hour,
                endTime = now - 9 * hour,
                position = SleepPosition.BACK,
                place = SleepPlace.BEDSIDE_COT,
            ),
        )
        repo.addSleep(
            SleepEntity(
                startTime = now - 27 * hour,
                endTime = now - 26 * hour,
                place = SleepPlace.ON_A_PARENT,
            ),
        )
        repo.addSleep(SleepEntity(startTime = now - 31 * hour, endTime = now - 30 * hour))
        repo.addDiaper(DiaperEntity(time = now - hour, wet = true))
        repo.addDiaper(DiaperEntity(time = now - 3 * hour, wet = true, dirty = true, stoolColor = StoolColor.YELLOW))
        repo.addDiaper(DiaperEntity(time = now - 5 * hour, wet = true, dirty = true, stoolColor = StoolColor.GREEN))
        repo.addGrowth(GrowthEntity(time = now - 14 * day, weightGrams = 3200, heightMm = 500))
        repo.addGrowth(GrowthEntity(time = now, weightGrams = 3900, heightMm = 530))
        repo.addTreatment(
            TreatmentEntity(
                name = "Vitamin D",
                dose = "1 drop",
                intervalDays = 1,
                timesOfDay = listOf(9 * 60),
                startDate = now - 7 * day,
                endDate = now + 358 * day,
            ),
        )
        // A finished course, so the capture shows the past section too.
        repo.addTreatment(
            TreatmentEntity(
                name = "Iron",
                dose = "2 ml",
                intervalDays = 1,
                timesOfDay = listOf(8 * 60, 20 * 60),
                startDate = now - 30 * day,
                endDate = now - 3 * day,
            ),
        )
        // As-needed medicine (BDR-15), seeded into one of each state the traffic
        // light has: too soon, allowed-but-sooner-than-ideal, and ready. One
        // card would show the screen; three show what it is *for*.
        //
        // The uids are written out rather than generated, because each dose has
        // to name the medicine it was of, and the repository keeps a uid that is
        // already set. Alphabetical order is the DAO's, which puts the three
        // states in the order the colours run.
        val ibuprofen = "screenshot-medicine-ibuprofen"
        repo.addMedicine(
            MedicineEntity(
                name = "Ibuprofen",
                dose = "1.25 ml",
                minIntervalMinutes = 6 * 60,
                comfortIntervalMinutes = 8 * 60,
                maxPerDay = 3,
                remindWhenDue = true,
                uid = ibuprofen,
            ),
        )
        // Two hours ago: four of the six still to wait.
        repo.addMedicineDose(MedicineDoseEntity(medicineUid = ibuprofen, time = now - 2 * hour))

        val paracetamol = "screenshot-medicine-paracetamol"
        repo.addMedicine(
            MedicineEntity(
                name = "Paracetamol",
                dose = "2.5 ml",
                minIntervalMinutes = 6 * 60,
                comfortIntervalMinutes = 8 * 60,
                maxPerDay = 4,
                remindWhenDue = true,
                uid = paracetamol,
            ),
        )
        // Seven hours ago: past the minimum, an hour short of the usual gap —
        // and a second dose inside the day, so the count reads "2 of 4".
        repo.addMedicineDose(MedicineDoseEntity(medicineUid = paracetamol, time = now - 7 * hour))
        repo.addMedicineDose(MedicineDoseEntity(medicineUid = paracetamol, time = now - 16 * hour))

        val teething = "screenshot-medicine-teething"
        repo.addMedicine(
            MedicineEntity(
                name = "Teething gel",
                dose = "0.25 cm",
                // The other shape a leaflet comes in (BDR-18): no gap at all,
                // held by how many and how much in a day. It reads "No set gap"
                // where the others read "Every 6 h to 8 h", and carries the
                // running quantity beside the count.
                minIntervalMinutes = 0,
                maxPerDay = 6,
                doseAmount = 0.25,
                doseUnit = "cm",
                maxAmountPerDay = 1.5,
                uid = teething,
            ),
        )
        // Three applications inside the day: "3 of 6 in the last 24 h" and
        // three quarters of a centimetre of the allowed centimetre and a half.
        listOf(10 * hour, 6 * hour, 2 * hour).forEach { ago ->
            repo.addMedicineDose(
                MedicineDoseEntity(medicineUid = teething, time = now - ago, amount = 0.25),
            )
        }

        repo.addWellbeing(
            WellbeingEntity(
                time = now - day,
                mood = 4,
                bleeding = Bleeding.LIGHT,
                recovery = Recovery.GOOD,
                breast = BreastState.TENDER,
                notes = "Feeling a bit more like myself today",
            ),
        )
        // Feeding reminders are off by default; the Settings captures toggle them
        // on explicitly (see captureScreens) to show both states honestly.
        FeedingReminderSettings.setEnabled(app, false)
        // Nothing put away from the dashboard: the three medicines above are
        // seeded to show all three states of the card, and a dismissal left
        // behind by an earlier run would photograph two of them (BDR-16).
        MedicineDismissals.clear(app)
        // The "what's new" card is for a phone that has just updated. These
        // captures show the dashboard as it is every other day (BDR-22).
        WhatsNewSettings.markAllSeen(app)
        // The grid as a phone nobody has arranged draws it (BDR-25): every
        // tile, today's order, no More — whatever an earlier run left behind.
        HomeLayoutSettings.clear(app)
    }

    private val slot = mutableStateOf<@Composable () -> Unit>({})

    /**
     * A fortnight of first foods (BDR-20): some tasted once, some come back to,
     * one refused before it was liked — what a real list looks like, rather
     * than a row of foods that all went well.
     *
     * Seeded just for its own captures and deleted straight after, because the
     * meals are feeds: left in place they would move the history, the
     * statistics and the record every other capture was taken from.
     */
    private fun seedMeals() = runBlocking {
        val repo = app.repository
        val day = 24L * 3_600_000L
        val noon = System.currentTimeMillis() - 2 * 3_600_000L
        fun meal(daysAgo: Int, grams: Int?, vararg foods: MealFood) = FeedingEntity(
            type = FeedType.SOLID,
            amountGrams = grams,
            startTime = noon - daysAgo * day,
            foods = foods.toList(),
        )
        // From Sprout's list, by id — the names are this phone's language.
        fun listed(id: String, name: String, portion: FoodPortion, reception: FoodReception? = null) =
            MealFood(name, portion, reception, ref = id)
        repo.addFeeding(meal(12, null, listed("carrot", "Carrot", FoodPortion.TASTE, FoodReception.LIKED)))
        repo.addFeeding(meal(10, 40, listed("carrot", "Carrot", FoodPortion.SERVING, FoodReception.LIKED)))
        repo.addFeeding(meal(8, null, listed("courgette", "Courgette", FoodPortion.TASTE, FoodReception.REFUSED)))
        repo.addFeeding(
            meal(
                6, 60,
                listed("carrot", "Carrot", FoodPortion.SERVING),
                listed("courgette", "Courgette", FoodPortion.TASTE, FoodReception.MIXED),
            ),
        )
        repo.addFeeding(meal(4, null, listed("sweet_potato", "Sweet potato", FoodPortion.TASTE, FoodReception.LIKED)))
        repo.addFeeding(
            meal(
                2, 80,
                listed("courgette", "Courgette", FoodPortion.SERVING, FoodReception.LIKED),
                listed("salmon", "Salmon", FoodPortion.TASTE),
            ),
        )
        // One allergy, noted by the family, so the page's allergy card and the
        // marker on its food are in the capture (BDR-21).
        repo.addAllergy(AllergyEntity(name = "Salmon", ref = "salmon", noticedAt = noon - 2 * day))
        // And one the household added itself, which is not on any list.
        repo.addFeeding(meal(1, null, MealFood("Ratatouille", FoodPortion.TASTE, FoodReception.MIXED)))
    }

    private fun clearMeals() = runBlocking {
        val repo = app.repository
        repo.feedings.first().filter { it.type == FeedType.SOLID }.forEach { repo.deleteFeeding(it) }
        repo.allergies.first().forEach { repo.deleteAllergy(it) }
    }

    private fun settle() {
        rule.waitForIdle()
        Thread.sleep(400)
        rule.waitForIdle()
    }

    private fun show(content: @Composable () -> Unit) {
        rule.runOnUiThread { slot.value = content }
        settle()
    }

    private fun tap(text: String) {
        rule.onNodeWithText(text).performClick()
        settle()
    }

    private fun tapDesc(description: String) {
        rule.onNodeWithContentDescription(description).performClick()
        settle()
    }

    /**
     * Scrolls the Settings list down to the daily check-in section, which sits
     * below the eight language rows and so never fits on a first screenful.
     */
    private fun scrollToCheckInSection() {
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Daily check-in"))
        settle()
    }

    /** Scrolls the current screen's list until [text] is on it. */
    private fun scrollTo(text: String) {
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(text))
        settle()
    }

    private fun type(text: String) {
        rule.onNode(hasSetTextAction()).performTextInput(text)
        rule.waitForIdle()
    }

    /**
     * A sync ViewModel reading whatever pairing the store holds right now.
     *
     * `nearbySupported` is forced on: the emulator these captures run on is
     * older than the API 31 floor the automatic exchange has (ADR-0010), so
     * leaving it to answer for itself would photograph a screen missing a
     * section that every phone new enough to install this actually shows.
     */
    private fun syncViewModel() = SyncViewModel(
        app.repository,
        app.syncEngine,
        app.pairingStore,
        app.householdDevices,
        app,
        nearbySupported = true,
    )

    private fun save(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File(outputDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * Full-screen capture via UiAutomation. Needed when a modal bottom sheet is
     * open: the sheet lives in its own window, which [save]'s onRoot() capture
     * can't see (and with two compose roots onRoot() isn't even unique).
     */
    private fun saveScreen(name: String) {
        val bmp = instrumentation.uiAutomation.takeScreenshot()
        File(outputDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * Renders the home-screen widget's Glance content to RemoteViews (the same
     * path the launcher uses), inflates them off-screen at a 2x1-ish widget
     * size, and saves the result — no launcher automation needed. Shows the
     * live nursing session when one is in the store, like the real widget.
     */
    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private fun saveWidget(name: String) {
        val context = instrumentation.targetContext
        val sessions = NursingSessionStore.loadAll(context)
        val babyNames = runBlocking { app.repository.babyNamesByUid() }
        val feed = runBlocking { app.repository.lastFeedForActiveBaby() }
        val lastBreast = runBlocking {
            app.repository.lastBreastFeedForActiveBaby(
                System.currentTimeMillis() - LAST_BREAST_WINDOW_MS,
            )
        }
        val babyName = runBlocking { app.repository.activeBabyName() }
        val size = DpSize(180.dp, 110.dp)
        val remoteViews = runBlocking {
            GlanceRemoteViews().compose(context, size) {
                GlanceTheme { SproutWidgetUi(sessions, babyNames, feed, lastBreast, babyName) }
            }.remoteViews
        }
        val density = context.resources.displayMetrics.density
        val w = (size.width.value * density).toInt()
        val h = (size.height.value * density).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        instrumentation.runOnMainSync {
            val view = remoteViews.apply(context, FrameLayout(context))
            view.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, w, h)
            view.draw(Canvas(bmp))
        }
        File(outputDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun captureScreens() {
        seed()
        rule.setContent { SproutTheme { slot.value() } }

        // Onboarding — step through the whole flow.
        show { OnboardingScreen { _, _, _, _, _, _, _ -> } }
        save("01-onboarding-1-welcome")
        tap("Get started")
        save("01-onboarding-2-about-you")
        type("Marise")
        tap("Next")
        save("01-onboarding-3-baby")
        type("Léa")
        tap("Next")
        save("01-onboarding-4-care")

        // Daily check-in for a birthing, breastfeeding parent (all questions).
        show {
            DailyCheckInScreen(
                profile = ParentProfileEntity(
                    1L,
                    "Marise",
                    gaveBirth = true,
                    breastfeeding = true,
                    deliveryType = DeliveryType.CESAREAN,
                ),
                onSubmit = {},
                onSkip = {},
                onOptOut = {},
            )
        }
        save("02-checkin-birthing-1-intro")
        tap("Begin")
        save("02-checkin-birthing-2-mood")
        tap("Next")
        save("02-checkin-birthing-3-healing")
        tap("Next")
        save("02-checkin-birthing-4-bleeding")
        tap("Next")
        save("02-checkin-birthing-5-breasts")
        tap("Next")
        save("02-checkin-birthing-6-notes")

        // Daily check-in for a non-birthing parent (just mood + notes).
        show {
            DailyCheckInScreen(
                profile = ParentProfileEntity(
                    1L,
                    "Tom",
                    gaveBirth = false,
                    breastfeeding = false,
                    deliveryType = null,
                ),
                onSubmit = {},
                onSkip = {},
                onOptOut = {},
            )
        }
        save("03-checkin-partner-1-intro")
        tap("Begin")
        save("03-checkin-partner-2-mood")
        tap("Next")
        save("03-checkin-partner-3-notes")

        // Single-page screens. Two babies are seeded, so Home is the household
        // dashboard: a card each for Léa and Noah, carrying their own numbers
        // and their own feed button.
        show { HomeScreen(onNavigate = {}, onQuickFeed = { _, _ -> }) }
        save("04-home")
        // The picked baby's own tab — the same pane the dashboard shows in
        // place when a family has only one child.
        show { BabyScreen(onNavigate = {}, onQuickFeed = { _, _ -> }) }
        save("04-baby")
        // The parent's tab: the two logs that belong to a person rather than to
        // a child, plus the daily check-in.
        show { YouScreen(onNavigate = {}) }
        save("04-you")
        // The feeding history now fills the screen, newest first with day
        // headers; the log form lives in a bottom sheet behind the "+" button.
        show { FeedingScreen() }
        save("05-feeding")
        // The completed switched breastfeed (left → right → left) shows a light
        // preview (per-side + total); "Details" expands the per-stretch
        // breakdown. Captured before any live session so the list is idle.
        rule.onNodeWithTag("feedingList").performScrollToNode(hasText("Details"))
        // The first of several: the two halves further down have one each.
        rule.onAllNodesWithText("Details").onFirst().performClick()
        settle()
        save("05-feeding-6-history-details")
        // Two breastfeeds five minutes apart (BDR-19): the later one carries a
        // quiet "Join with previous" beside its Details, the confirmation shows
        // the feed they would make, and the joined feed keeps the five minutes
        // as a break. The dialog is its own window, so it goes through the
        // full-screen path.
        rule.onNodeWithTag("feedingList").performScrollToNode(hasText("Join with previous"))
        settle()
        save("05-feeding-8-join-1-offered")
        tap("Join with previous")
        saveScreen("05-feeding-8-join-2-confirm")
        tap("Join")
        // The join is a database write the list then observes, which the
        // compose clock knows nothing about — so wait for the offer to go,
        // which is the list redrawn with one feed where there were two.
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithText("Join with previous").fetchSemanticsNodes().isEmpty()
        }
        rule.onNodeWithTag("feedingList").performScrollToNode(hasText("Paused 5m", substring = true))
        settle()
        // The joined feed is the oldest on the list, so its Details is the last.
        rule.onAllNodesWithText("Details").onLast().performClick()
        settle()
        // Opened, its timeline runs below the fold; the list is short, so one
        // swipe reaches the end and shows the break where it happened.
        rule.onNodeWithTag("feedingList").performTouchInput { swipeUp() }
        settle()
        save("05-feeding-8-join-3-joined")
        // Widget (idle): captured before any live session starts, so it shows
        // the last logged breastfeed. Named 13-* to sort with the widget shots.
        saveWidget("13-widget-last-breastfeed")
        // Manual log: open the sheet and add two more sides so the form shows a
        // left → right → left entry. The sheet is its own window, so captures go
        // through the full-screen path.
        tapDesc("Log a feeding")
        rule.onNodeWithText("Add a side").performScrollTo().performClick()
        settle()
        rule.onNodeWithText("Add a side").performScrollTo().performClick()
        settle()
        saveScreen("05-feeding-5-manual-lrl")
        // Live breastfeeding timer, now its own screen: start on the left, let it
        // run, then switch sides. The ticking LaunchedEffect never completes, so we
        // stop the test clock auto-advancing (which would spin waitForIdle) and
        // drive frames by hand around each capture.
        rule.mainClock.autoAdvance = false
        show { NursingScreen(side = BreastSide.LEFT) }
        rule.mainClock.advanceTimeByFrame() // let the start-session effect run
        Thread.sleep(2200)
        rule.mainClock.advanceTimeBy(1000) // let the per-second tick fire
        save("05-feeding-2-nursing")
        rule.onNodeWithText("Switch to right").performClick()
        rule.mainClock.advanceTimeByFrame()
        Thread.sleep(1500)
        rule.mainClock.advanceTimeBy(1000)
        save("05-feeding-3-switched")
        // Switch back to the left, so the session lists two left stretches and one
        // right — the per-stretch breakdown building up live.
        rule.onNodeWithText("Switch to left").performClick()
        rule.mainClock.advanceTimeByFrame()
        Thread.sleep(1500)
        rule.mainClock.advanceTimeBy(1000)
        save("05-feeding-4-two-left-one-right")
        // A break in the middle of the feed (BDR-17): winding for a burp, with
        // the clock at the breast stopped and the break running one of its own.
        rule.onNodeWithText("Pause").performClick()
        rule.mainClock.advanceTimeByFrame()
        Thread.sleep(1500)
        rule.mainClock.advanceTimeBy(1000)
        save("05-feeding-7-paused")
        // Back on the left, so the widget capture further down still finds a
        // session that is actually nursing.
        rule.onNodeWithText("Resume left").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.autoAdvance = true

        // Pumping: the milk stash on top of the session history. The log form
        // opens in a bottom sheet, like the other tracking screens.
        show { PumpingScreen {} }
        save("05-pumping")
        tapDesc("Log a pumping")
        saveScreen("05-pumping-2-log")

        show { SleepScreen() }
        save("06-sleep")
        show { DiaperScreen() }
        save("07-diaper")
        // The change form opens in a bottom sheet: tick "Stool" to reveal the
        // predefined stool-colour scale, then pick one.
        tapDesc("Log a change")
        tap("Stool")
        saveScreen("07-diaper-2-stool-colour")
        tapDesc("Brown")
        saveScreen("07-diaper-3-colour-picked")
        show { GrowthScreen() }
        save("08-growth")
        // Statistics: the week's averages, and the weight curve over the WHO band.
        show { StatsScreen() }
        save("08-stats")
        // The sleep card's own breakdown — where the sleeps happened and how the
        // baby was lying — which sits below the fold on a phone. Scrolled to the
        // card *after* it: performScrollToNode stops as soon as its target is on
        // screen, so scrolling to the breakdown itself leaves it on the bottom
        // edge with every one of its rows still below.
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Diapers"))
        settle()
        save("08-stats-2-sleep")
        show { HealthScreen {} }
        save("09-wellbeing")
        // Babies manager: both babies, the active marker, and add/track/delete actions.
        show { ProfileScreen {} }
        save("10-profile-babies")
        // Same manager after giving Léa a custom feeding-reminder override (every
        // 2h) while Noah keeps following the app default — shows the per-baby
        // summary line and the reminder action. (The override dialog itself is an
        // AlertDialog popup, which onRoot() can't capture.)
        runBlocking {
            app.repository.activeBaby(leaId)?.let {
                app.repository.updateBaby(
                    it.copy(feedingReminderEnabled = true, feedingReminderIntervalMinutes = 120),
                )
            }
        }
        show { ProfileScreen {} }
        save("10-profile-babies-2-reminder-override")
        // Settings with feeding reminders OFF — the real default (opt-in).
        FeedingReminderSettings.setEnabled(app, false)
        show { SettingsScreen {} }
        save("11-settings")
        // Same screen with reminders turned ON, to show the interval options.
        FeedingReminderSettings.setEnabled(app, true)
        FeedingReminderSettings.setIntervalMinutes(app, 180)
        show { SettingsScreen {} }
        save("11-settings-2-feeding-on")
        // The daily check-in section lives below the language list, so scroll
        // down to it: the master switch on, with a toggle per body question.
        show { SettingsScreen {} }
        scrollToCheckInSection()
        save("11-settings-3-checkin")
        // Same section with wellbeing tracking switched off — the check-in
        // leaves the dashboard and the per-question toggles fold away with it.
        // Restored afterwards so later captures see the normal state.
        runBlocking { app.repository.setTrackWellbeing(false) }
        show { SettingsScreen {} }
        scrollToCheckInSection()
        save("11-settings-4-checkin-off")
        runBlocking { app.repository.setTrackWellbeing(true) }
        // Customise home (BDR-25): every log with its switch and its two
        // arrows, in the order the dashboard draws them — all on, as every
        // phone starts.
        show { CustomiseHomeScreen(onBack = {}) }
        save("11-settings-5-customise-home")
        // The same list as a family that bottle-feeds and has no treatment
        // running might leave it: nappies moved up beside feeds, pumping and
        // treatments put away. Then the baby's own tab drawing that, with the
        // two waiting behind More, and the menu that lists them — a popup, so
        // through the full-screen path. Put back afterwards, so every capture
        // after these shows the grid every phone starts with.
        HomeLayoutSettings.setOrder(
            app,
            moveTile(HOME_TILE_IDS, emptyList(), HomeTileIds.DIAPER, -2, tracksWellbeing = true),
        )
        HomeLayoutSettings.setShown(app, HomeTileIds.PUMPING, false)
        HomeLayoutSettings.setShown(app, HomeTileIds.TREATMENTS, false)
        show { CustomiseHomeScreen(onBack = {}) }
        save("11-settings-6-customise-home-arranged")
        show { BabyScreen(onNavigate = {}, onQuickFeed = { _, _ -> }) }
        scrollTo("More")
        save("04-baby-2-arranged")
        tap("More")
        saveScreen("04-baby-3-more")
        HomeLayoutSettings.clear(app)
        show { TreatmentsScreen {} }
        save("12-treatments")

        // As-needed medicine beside it, sharing the number the way the feeding
        // and pumping captures already do — the two are different questions
        // asked at different moments (BDR-15).
        show { MedicinesScreen {} }
        save("12-medicines")
        // And the form a new one starts in: paracetamol at six-to-eight hours is
        // a prefilled, editable starting point sitting under the line that says
        // where the right numbers come from. It is not a recommendation, and the
        // capture is the place that is easiest to misread — so it shows the
        // sentence as well as the fields.
        tapDesc("Add a medicine")
        save("12-medicines-2-new")
        // And the page's help, opened from the ? in its top bar (BDR-26): the
        // sheet with the most to say about what Sprout does *not* do — the
        // light as arithmetic on the parent's own figures, and "No set gap"
        // as no gap rule at all. Shown afresh so the editor above is gone; the
        // sheet is its own window, so it goes through the full-screen path.
        show { MedicinesScreen {} }
        tapDesc("Help")
        saveScreen("12-medicines-3-help")

        // First foods (BDR-20): each food with its own count, tastes and
        // servings apart, and how it went where that was noted. Then the meal
        // form, offering the household's own foods back — the ratatouille
        // among them, which is on no list — and one shelf of Sprout's.
        seedMeals()
        show { FoodsScreen(onBack = {}) }
        save("12-foods")
        tapDesc("Log a meal")
        saveScreen("12-foods-2-log")
        // One of the shelves open: Sprout's list of plain names, to browse
        // without knowing what to type.
        tap("Vegetables")
        saveScreen("12-foods-3-vegetables")
        clearMeals()

        // Partner sync: before pairing, after, and with the stash held back.
        // The ViewModel is built by hand rather than through viewModel(),
        // because each capture needs a different pairing and the activity's
        // ViewModelStore would hand every one of them the first instance.
        app.pairingStore.unpair()
        show { SyncScreen(onBack = {}, vm = syncViewModel()) }
        save("13-sync")
        // Paired: the verification code, the exchange, and the stash switch.
        // The secret is fixed, not random, so the code renders the same every
        // run — a random one would make this capture churn on every build.
        app.pairingStore.save(
            Pairing(
                householdId = "screenshot-household",
                secret = SyncSecret(ByteArray(SyncSecret.SIZE_BYTES) { it.toByte() }),
                // Never rendered, so a fixed value keeps the capture stable.
                pairedAt = 1_700_000_000_000,
                shareStash = true,
            ),
        )
        // A household with someone else in it, so the list has something to
        // show — the common case being a co-parent, with a grandparent just as
        // ordinary (ADR-0009).
        app.householdDevices.seen("screenshot-device-1", "Aurélien", 1_700_000_100_000)
        app.householdDevices.seen("screenshot-device-2", "Mamie", 1_700_000_200_000)
        // Switched on for the capture so the automatic exchange is visible with
        // its *Sync now* (ADR-0010). It is off by default in the app, and no
        // radio is touched here: the screen only ever looks when asked, and the
        // window on opening the app belongs to MainActivity, not to this screen.
        NearbySettings.setEnabled(app, true)
        show { SyncScreen(onBack = {}, vm = syncViewModel()) }
        save("13-sync-2-paired")
        NearbySettings.setEnabled(app, false)
        // Same screen with the stash left at home, which adds the note about
        // what turning it off can and cannot take back.
        app.pairingStore.setShareStash(false)
        show { SyncScreen(onBack = {}, vm = syncViewModel()) }
        save("13-sync-3-stash-off")
        // The invitation QR code (ADR-0022), drawn without its dialog: that
        // window refuses screenshots, this one included. A fixed text, so the
        // capture does not change with every run — and a key that opens nothing.
        show {
            InvitationQrCard(
                SyncInvitationCodec.encodeForQr(
                    SyncInvitation(
                        householdId = "screenshot-household",
                        secret = SyncSecret(ByteArray(SyncSecret.SIZE_BYTES) { it.toByte() }),
                        createdAt = 1_700_000_000_000,
                        fromName = "Camille",
                    ),
                ),
                onDismiss = {},
            )
        }
        save("13-sync-4-qr")
        // The code of an invitation file (ADR-0023), without its dialog for the
        // same reason.
        show { InvitationFileCard("K7QMX2WD9RTBH4YP", onSend = {}, onDismiss = {}) }
        save("13-sync-5-file-code")
        app.pairingStore.unpair()
        app.householdDevices.clear()

        // Widget (live): the nursing session started for the timer captures is
        // still running (back on the left), so the widget shows the ongoing
        // side with its ticking chronometer.
        saveWidget("14-widget-nursing")

        // Sharing a record with a doctor (BDR-12). Léa is three weeks old, so
        // the 30-day preset shows the clamp doing its work: the summary reads
        // the range that will actually be covered, not the one asked for.
        show { ReportScreen(babyId = leaId, onBack = {}) }
        save("15-report")
        // The same screen with a custom range picked, which is where the two
        // date fields appear.
        tap("Custom")
        save("15-report-2-custom")
        // And with a password on it: both files go out as one encrypted zip,
        // so the two buttons become one (BDR-13). The protection section sits
        // below the fold, so scroll to it first — a tap on a node that is off
        // screen throws, and `am instrument` exits 0 when it does, which is how
        // this capture went missing without the job going red.
        tap("30 days")
        scrollTo("Protect with a password")
        tap("Protect with a password")
        type("clinic-2026")
        save("15-report-3-protected")

        // Last, because it changes the data every other capture was taken
        // from: the same dashboard for a family with one baby, which is most
        // of them. There are no cards to choose between, so the baby's own
        // pane is shown in place — and this is the arrangement that has to
        // carry the way out to the doctor's record, because a family with one
        // baby has no baby tab to find it on. Scrolled to the foot of the
        // pane, where that button and "See the statistics" sit.
        runBlocking { app.repository.archiveBaby(noahId) }
        show { HomeScreen(onNavigate = {}, onQuickFeed = { _, _ -> }) }
        scrollTo("Share a record")
        save("04-home-2-one-baby")

        // The guided tour's first step over that same dashboard (BDR-27). The
        // shell draws it, and this run never launches the shell, so it is put
        // together here the way MainScaffold does it: the dashboard reporting
        // to the targets, and the overlay on top of it.
        val tourTargets = TourTargets()
        show {
            Box(Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalTourTargets provides tourTargets) {
                    HomeScreen(onNavigate = {}, onQuickFeed = { _, _ -> })
                }
                TourOverlay(
                    step = TourStep.LOG_TILES,
                    position = 1,
                    count = tourSteps(1).size,
                    isLast = false,
                    target = tourTargets[TourStep.LOG_TILES],
                    onNext = {},
                    onSkip = {},
                )
            }
        }
        save("04-home-3-tour")
    }
}
