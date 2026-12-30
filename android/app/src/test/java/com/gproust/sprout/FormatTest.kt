package com.gproust.sprout

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.gproust.sprout.ui.common.babyAge
import com.gproust.sprout.ui.common.formatClock
import com.gproust.sprout.ui.common.formatDuration
import com.gproust.sprout.ui.common.formatRelative
import com.gproust.sprout.ui.common.pickerMillis
import com.gproust.sprout.ui.common.withPickedDay
import com.gproust.sprout.ui.growth.millimetresFromCm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

// Robolectric supplies a real Context so the localized (default = English)
// resources resolve in plain JVM unit tests.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en")
class FormatTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun duration_formatsHoursAndMinutes() {
        assertEquals("1h 30m", formatDuration(context, 90L * 60_000))
        assertEquals("45m", formatDuration(context, 45L * 60_000))
        assertEquals("2h", formatDuration(context, 120L * 60_000))
        assertEquals("30s", formatDuration(context, 30L * 1000))
    }

    @Test
    fun clock_formatsRunningTimer() {
        assertEquals("0:00", formatClock(0L))
        assertEquals("0:05", formatClock(5L * 1000))
        assertEquals("1:30", formatClock(90L * 1000))
        assertEquals("12:00", formatClock(12L * 60_000))
        assertEquals("1:05:09", formatClock(60L * 60_000 + 5L * 60_000 + 9L * 1000))
    }

    @Test
    fun relative_formatsElapsedTime() {
        val now = 1_700_000_000_000L
        assertEquals("just now", formatRelative(context, now, now))
        assertEquals("5m ago", formatRelative(context, now - 5L * 60_000, now))
        assertEquals("2h ago", formatRelative(context, now - 2L * 60 * 60_000, now))
        assertEquals("3d ago", formatRelative(context, now - 3L * 24 * 60 * 60_000, now))
    }

    @Test
    fun age_handlesUnbornAndYoung() {
        val birth = 1_700_000_000_000L
        assertEquals("not born yet", babyAge(context, birth, birth - 24L * 60 * 60_000))
    }

    private fun at(iso: String) = Instant.parse(iso).toEpochMilli()

    // 00:30 in Paris is still yesterday in UTC, and the picker thinks in UTC:
    // it used to open on the day before and save that one.
    @Test
    fun picker_opensOnTheLocalDay_justAfterMidnight() {
        val paris = ZoneId.of("Europe/Paris")
        val instant = at("2026-01-14T23:30:00Z")
        assertEquals(at("2026-01-15T00:00:00Z"), pickerMillis(instant, paris))
        assertEquals(instant, withPickedDay(instant, pickerMillis(instant, paris), paris))
    }

    @Test
    fun picker_opensOnTheLocalDay_onAnEveningWestOfUtc() {
        val newYork = ZoneId.of("America/New_York")
        val instant = at("2026-01-16T02:00:00Z")
        assertEquals(at("2026-01-15T00:00:00Z"), pickerMillis(instant, newYork))
        assertEquals(instant, withPickedDay(instant, pickerMillis(instant, newYork), newYork))
    }

    @Test
    fun lengths_areReadToTheMillimetre_withEitherSeparator() {
        assertEquals(525, millimetresFromCm("52.5"))
        assertEquals(525, millimetresFromCm("52,5"))
        assertEquals(520, millimetresFromCm("52"))
        assertEquals(363, millimetresFromCm("36.3"))
        assertNull(millimetresFromCm(""))
        assertNull(millimetresFromCm(","))
    }
}
