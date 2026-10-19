package com.project.paperclip.wear

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Watch face complications with live data from the phone (`WearSyncService.glance`): the
 * progress of the checklist on top of the feed, and the next reminder. Tapping one opens that
 * item in the app. They refresh when the phone reports a change (WearChangeListenerService) and
 * periodically, for reminders that pass without changing anything.
 */
object GlanceComplications {

    /** Asks the watch face to refresh both complications. */
    fun requestUpdate(context: Context) {
        listOf(ChecklistComplicationService::class.java, ReminderComplicationService::class.java).forEach {
            ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, it)).requestUpdateAll()
        }
    }

    internal fun text(value: String): ComplicationText = PlainComplicationText.Builder(value).build()

    internal fun icon(context: Context): MonochromaticImage =
        MonochromaticImage.Builder(Icon.createWithResource(context, R.drawable.ic_complication)).build()

    /** Opens the item's detail in a fresh task, like the app's own complication opens the feed. */
    internal fun openItemIntent(context: Context, itemId: Long?, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        Intent(context, WearMainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .apply { if (itemId != null) putExtra(WearMainActivity.EXTRA_OPEN_ITEM, itemId) },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** Shown while the archive is behind the PIN and the watch isn't trusted. */
    internal fun locked(context: Context, type: ComplicationType): ComplicationData? {
        val description = text("Archivio protetto da PIN")
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text("—"), description)
                .setTitle(text("PIN"))
                .setMonochromaticImage(icon(context))
                .setTapAction(openItemIntent(context, null, LOCKED_REQUEST))
                .build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(text("Archivio protetto"), description)
                .setMonochromaticImage(icon(context))
                .setTapAction(openItemIntent(context, null, LOCKED_REQUEST))
                .build()
            else -> NoDataComplicationData()
        }
    }

    private const val LOCKED_REQUEST = 100
}

/** "3/7": entries done in the checklist on top of the feed (pinned first). */
class ChecklistComplicationService : SuspendingComplicationDataSourceService() {

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        build(type, GlanceChecklist(0, "Spesa", 3, 7), tapAction = null)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        when (val glance = PhoneClient(this).loadGlance()) {
            is GlanceResult.Data -> glance.checklist?.let {
                build(request.complicationType, it, GlanceComplications.openItemIntent(this, it.id, REQUEST_CODE))
            } ?: NoDataComplicationData()
            GlanceResult.Locked -> GlanceComplications.locked(this, request.complicationType)
            // Phone out of reach: the last data stays on the watch face instead of going blank
            GlanceResult.Unavailable -> null
        }

    private fun build(type: ComplicationType, checklist: GlanceChecklist, tapAction: PendingIntent?): ComplicationData? {
        val progress = "${checklist.done}/${checklist.total}"
        val description = GlanceComplications.text("${checklist.title}: ${checklist.done} di ${checklist.total} completati")
        val title = GlanceComplications.text(checklist.title)
        val icon = GlanceComplications.icon(this)
        return when (type) {
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(
                value = checklist.done.toFloat(),
                min = 0f,
                // An empty list would make an empty range
                max = checklist.total.coerceAtLeast(1).toFloat(),
                contentDescription = description
            )
                .setText(GlanceComplications.text(progress))
                .setTitle(title)
                .setMonochromaticImage(icon)
                .setTapAction(tapAction)
                .build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(GlanceComplications.text(progress), description)
                .setTitle(title)
                .setMonochromaticImage(icon)
                .setTapAction(tapAction)
                .build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                GlanceComplications.text("${checklist.title}: $progress"),
                description
            )
                .setMonochromaticImage(icon)
                .setTapAction(tapAction)
                .build()
            else -> null
        }
    }

    private companion object {
        const val REQUEST_CODE = 101
    }
}

/** "18:30": the next reminder, with the day when it isn't today. */
class ReminderComplicationService : SuspendingComplicationDataSourceService() {

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        val inAnHour = System.currentTimeMillis() + 60 * 60 * 1000L
        return build(type, GlanceReminder(0, "Chiamare Marco", inAnHour), tapAction = null)
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        when (val glance = PhoneClient(this).loadGlance()) {
            is GlanceResult.Data -> glance.reminder?.let {
                build(request.complicationType, it, GlanceComplications.openItemIntent(this, it.id, REQUEST_CODE))
            } ?: NoDataComplicationData()
            GlanceResult.Locked -> GlanceComplications.locked(this, request.complicationType)
            GlanceResult.Unavailable -> null
        }

    private fun build(type: ComplicationType, reminder: GlanceReminder, tapAction: PendingIntent?): ComplicationData? {
        val time = TIME_FORMAT.format(Date(reminder.at))
        val day = dayLabel(reminder.at)
        val description = GlanceComplications.text("Promemoria: ${reminder.title}, ${day ?: "oggi"} alle $time")
        val icon = GlanceComplications.icon(this)
        return when (type) {
            // The day replaces the title when the reminder isn't today: the time alone would mislead
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(GlanceComplications.text(time), description)
                .setTitle(GlanceComplications.text(day ?: reminder.title))
                .setMonochromaticImage(icon)
                .setTapAction(tapAction)
                .build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                GlanceComplications.text(listOfNotNull(day, time).joinToString(" ") + " · " + reminder.title),
                description
            )
                .setTitle(GlanceComplications.text("Promemoria"))
                .setMonochromaticImage(icon)
                .setTapAction(tapAction)
                .build()
            else -> null
        }
    }

    /** Null for today, "Domani" for tomorrow, otherwise the weekday ("Mer"). */
    private fun dayLabel(at: Long): String? {
        val target = Calendar.getInstance().apply { timeInMillis = at }
        val today = Calendar.getInstance()
        val days = target.get(Calendar.DAY_OF_YEAR) - today.get(Calendar.DAY_OF_YEAR) +
            (target.get(Calendar.YEAR) - today.get(Calendar.YEAR)) * today.getActualMaximum(Calendar.DAY_OF_YEAR)
        return when (days) {
            0 -> null
            1 -> "Domani"
            else -> DAY_FORMAT.format(Date(at)).replaceFirstChar { it.uppercase() }
        }
    }

    private companion object {
        const val REQUEST_CODE = 102
        val TIME_FORMAT = SimpleDateFormat("HH:mm", Locale.ITALIAN)
        val DAY_FORMAT = SimpleDateFormat("EEE", Locale.ITALIAN)
    }
}
