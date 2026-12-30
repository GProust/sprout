package com.gproust.sprout.notifications

import android.content.Context
import com.gproust.sprout.data.SproutRepository
import com.gproust.sprout.widget.updateSproutWidget

/**
 * Every reminder at once, for the moments when no single screen knows what
 * moved: the app starting, a baby coming back, another phone's entries arriving.
 */
object Reminders {

    fun ensureChannels(context: Context) {
        TreatmentReminders.ensureChannel(context)
        FeedingReminders.ensureChannel(context)
        GrowthSpurtReminders.ensureChannel(context)
        MedicineReminders.ensureChannel(context)
        NursingNotifications.ensureChannel(context)
    }

    /** Arms every alarm from what the database says now. */
    suspend fun rearmAll(context: Context, repository: SproutRepository) {
        TreatmentReminders.scheduleAll(context, repository.treatmentsWithReminders())
        // Not the overdue ones: that nudge is given once, and a parent who has
        // just opened the app is not to be given it again.
        FeedingReminders.rescheduleAll(context, repository, includeOverdue = false)
        GrowthSpurtReminders.rescheduleAll(context, repository)
        for (medicine in repository.medicinesWithReminders()) {
            MedicineReminders.schedule(context, medicine, repository.recentDosesOf(medicine))
        }
    }

    /**
     * After a merge that changed something. The merge writes rows and nothing
     * else, so what follows from them is done here: a baby to log against, the
     * alarms the new entries move, and the widget.
     */
    suspend fun afterMerge(context: Context, repository: SproutRepository) {
        repository.ensureActiveBaby()
        rearmAll(context, repository)
        updateSproutWidget(context)
    }
}
