package com.rangelreale.multimed.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.rangelreale.multimed.MainActivity
import com.rangelreale.multimed.R
import com.rangelreale.multimed.data.usualDose
import com.rangelreale.multimed.ui.Countdown
import com.rangelreale.multimed.ui.format
import com.rangelreale.multimed.ui.formatDue
import com.rangelreale.multimed.ui.formatDueInSentence
import com.rangelreale.multimed.ui.formatTime

/**
 * The widget of one medicine, chosen when it is placed ([MedicineWidgetConfigActivity]; long-press
 * → reconfigure to change it). Shows its status for its kind of schedule (an AfterDose medicine:
 * not started, time left until the next dose with a progress bar, effect ends; fixed rules: the
 * next dose), its last dose and the course, with more details as it grows ([MedicineLayout]).
 */
class MedicineWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(SIZES)

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = WidgetTicker.load(context)
        WidgetTicker.schedule(context, initial)
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        provideContent {
            val data by remember { WidgetTicker.states(context) }.collectAsState(initial)
            val medicineId = currentState(MEDICINE_ID)
            MedicineContent(context, medicineId?.let { data.medicine(it) }, appWidgetId)
        }
    }

    companion object {
        private val MEDICINE_ID = longPreferencesKey("medicine_id")

        /** One cell wide, then 2x1 (one row), then taller sizes with more details, narrow and wide. */
        val SIZES = setOf(
            DpSize(60.dp, 40.dp),
            DpSize(60.dp, 110.dp),
        ) + setOf(110, WidgetLogic.WIDE_MIN_WIDTH_DP).flatMap { width ->
            listOf(40, 110, MedicineWidgetLogic.LARGE_MIN_HEIGHT_DP).map { height -> DpSize(width.dp, height.dp) }
        }

        /** A widget state showing [medicineId] (for previews and tests). */
        fun stateFor(medicineId: Long): Preferences = mutablePreferencesOf(MEDICINE_ID to medicineId)

        /** The medicine every placed medicine widget shows (those not configured yet left out). */
        suspend fun medicineIds(context: Context): List<Long> {
            val manager = GlanceAppWidgetManager(context)
            return manager.getGlanceIds(MedicineWidget::class.java).mapNotNull { id ->
                getAppWidgetState<Preferences>(context, PreferencesGlanceStateDefinition, id)[MEDICINE_ID]
            }.distinct()
        }

        /** Shows [medicineId] on the widget [appWidgetId] and redraws it. */
        suspend fun choose(context: Context, appWidgetId: Int, medicineId: Long) {
            val glanceId = GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId)
            updateAppWidgetState(context, glanceId) { it[MEDICINE_ID] = medicineId }
            MedicineWidget().update(context, glanceId)
            WidgetTicker.refresh(context)
        }

        /** Opens the medicine picker for the widget [appWidgetId]. */
        fun configureIntent(context: Context, appWidgetId: Int): Intent =
            Intent(context, MedicineWidgetConfigActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/** The texts of a state, from the pure [MedicineWidgetState]. */
private class Texts(
    /** The main line: "in 1h 23m", "5m late", "Effect ends 14:30", "Not started". */
    val headline: String,
    /** The main value alone, for a one-cell widget: "1h 23m", "5m late", "Start". */
    val short: String,
    /** Red: a dose is due or late, or the countdown is near. */
    val alert: Boolean,
    /** When: "Next 14:30", "Due 11:50", "Resumes tomorrow at 08:00", or null. */
    val detail: String?,
    /** "Last 08:15 · 2h 10m ago", "No dose taken yet", or null (removed / inactive). */
    val last: String?,
    /** "3 of 10 doses", or null without a dose count. */
    val course: String?,
)

private fun texts(context: Context, state: MedicineWidgetState): Texts {
    val now = state.now
    val zone = state.zone
    fun label(label: DoseLabel): Pair<String, Boolean> = when (label) {
        is DoseLabel.In -> context.getString(R.string.countdown_in, label.remaining) to label.urgent
        DoseLabel.DueNow -> context.getString(R.string.countdown_due_now) to true
        is DoseLabel.Late -> context.getString(R.string.countdown_late, label.late) to true
        is DoseLabel.Snoozed -> context.getString(R.string.snoozed_until, formatTime(context, label.until)) to false
    }
    fun short(label: DoseLabel): String = when (label) {
        is DoseLabel.In -> label.remaining
        DoseLabel.DueNow -> context.getString(R.string.countdown_due_now)
        is DoseLabel.Late -> context.getString(R.string.countdown_late, label.late)
        is DoseLabel.Snoozed -> formatTime(context, label.until)
    }
    val last = when {
        state.medicine == null || state.status == MedicineWidgetStatus.Inactive -> null
        state.lastTakenAt == null -> context.getString(R.string.widget_never_taken)
        else -> context.getString(
            R.string.widget_last_taken,
            formatDue(context, state.lastTakenAt, now, zone),
            Countdown.formatDuration(now - state.lastTakenAt),
        )
    }
    val total = state.medicine?.totalDoses
    val course = total?.let { context.resources.getQuantityString(R.plurals.widget_course, it, state.takenCount, it) }
    return when (val s = state.status) {
        MedicineWidgetStatus.Removed -> {
            val text = context.getString(R.string.widget_medicine_removed)
            Texts(text, context.getString(R.string.widget_choose_short), false, context.getString(R.string.widget_tap_to_choose), null, null)
        }
        MedicineWidgetStatus.Inactive -> {
            val text = context.getString(R.string.widget_inactive)
            Texts(text, text, false, null, last, course)
        }
        MedicineWidgetStatus.NotStarted -> {
            val text = context.getString(if (state.afterDose) R.string.widget_not_started else R.string.section_not_scheduled)
            Texts(text, context.getString(R.string.start), false, context.getString(R.string.widget_tap_to_start), last, course)
        }
        is MedicineWidgetStatus.Due -> {
            val (text, alert) = label(s.label)
            Texts(text, short(s.label), alert, context.getString(R.string.widget_due_at, formatDue(context, s.dueAt, now, zone)), last, course)
        }
        is MedicineWidgetStatus.Next -> {
            val (text, alert) = label(s.label)
            Texts(text, short(s.label), alert, context.getString(R.string.widget_next_at, formatDue(context, s.dueAt, now, zone)), last, course)
        }
        is MedicineWidgetStatus.Stopped -> {
            val ends = s.effectEndsAt
            val stopped = context.getString(R.string.section_stopped)
            when {
                ends != null && ends > now -> Texts(
                    context.getString(R.string.effect_ends_at, formatDueInSentence(context, ends, now, zone)),
                    formatTime(context, ends),
                    false,
                    stopped,
                    last,
                    course,
                )
                ends != null -> Texts(
                    context.getString(R.string.effect_ended_ago, Countdown.formatDuration(now - ends)),
                    context.getString(R.string.widget_stopped_short),
                    false,
                    stopped,
                    last,
                    course,
                )
                else -> Texts(
                    stopped,
                    context.getString(R.string.widget_stopped_short),
                    false,
                    if (state.afterDose) {
                        context.getString(R.string.stopped_until_next_dose)
                    } else {
                        s.resumesAt?.let { context.getString(R.string.resumes_at, formatDueInSentence(context, it, now, zone)) }
                    },
                    last,
                    course,
                )
            }
        }
    }
}

/**
 * Tapping the widget: the take sheet when a dose is due or the medicine waits to be started, the
 * picker when its medicine is gone, else Home.
 */
private fun tapAction(context: Context, state: MedicineWidgetState?, appWidgetId: Int): Action {
    val medicine = state?.medicine
    return when {
        medicine == null -> actionStartActivity(MedicineWidget.configureIntent(context, appWidgetId))
        state.takeOnTap -> actionStartActivity(MainActivity.takeIntent(context, medicine.id, silenceAlarm = false))
        else -> actionStartActivity(MainActivity.homeIntent(context))
    }
}

@Composable
private fun MedicineContent(context: Context, state: MedicineWidgetState?, appWidgetId: Int) {
    val size = LocalSize.current
    val layout = MedicineWidgetLogic.layout(size.width.value, size.height.value)
    val tiny = layout == MedicineLayout.TINY
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ImageProvider(R.drawable.widget_background))
            .cornerRadius(16.dp)
            .padding(horizontal = if (tiny) 6.dp else 12.dp, vertical = if (layout == MedicineLayout.COMPACT || tiny) 4.dp else 10.dp)
            .clickable(tapAction(context, state, appWidgetId)),
        verticalAlignment = if (layout == MedicineLayout.COMPACT || tiny || state == null) Alignment.CenterVertically else Alignment.Top,
        horizontalAlignment = if (tiny) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        if (state == null) {
            Text(
                text = context.getString(if (tiny) R.string.widget_choose_short else R.string.widget_tap_to_choose),
                style = TextStyle(color = ColorProvider(PRIMARY_TEXT), fontSize = 14.sp, fontWeight = FontWeight.Bold),
                maxLines = 2,
            )
            return@Column
        }
        val texts = texts(context, state)
        when (layout) {
            MedicineLayout.TINY -> Tiny(state, texts, size.height.value >= MedicineWidgetLogic.MEDIUM_MIN_HEIGHT_DP)
            MedicineLayout.COMPACT -> Compact(context, state, texts)
            MedicineLayout.MEDIUM -> Detailed(context, state, texts, large = false)
            MedicineLayout.LARGE -> Detailed(context, state, texts, large = true)
        }
    }
}

/** One cell: name over the main value; taller, the time and the progress bar too. */
@Composable
private fun Tiny(state: MedicineWidgetState, texts: Texts, tall: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        state.medicine?.let {
            Dot(it.color)
            Spacer(GlanceModifier.width(4.dp))
        }
        Text(
            text = state.medicine?.name.orEmpty(),
            style = TextStyle(color = ColorProvider(PRIMARY_TEXT), fontSize = 12.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
    Text(
        text = texts.short,
        style = TextStyle(
            color = ColorProvider(if (texts.alert) ALERT_TEXT else SECONDARY_TEXT),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        ),
        maxLines = 2,
    )
    if (tall) {
        state.progress?.let {
            Spacer(GlanceModifier.height(6.dp))
            Progress(it, state.medicine?.color)
        }
    }
}

/**
 * One row (2x1): name and the status line. No pill: the name's tinted dot is enough, and a tinted
 * image left from another size could tint the pill too (Glance reuses the views).
 */
@Composable
private fun Compact(context: Context, state: MedicineWidgetState, texts: Texts) {
    Name(state, 16.sp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Line(texts.headline, if (texts.alert) ALERT_TEXT else SECONDARY_TEXT, 14.sp, bold = true)
        val time = compactTime(context, state)
        if (time != null) {
            Line(context.getString(R.string.widget_separator), SECONDARY_TEXT, 14.sp)
            Line(time, SECONDARY_TEXT, 14.sp)
        }
    }
}

/** The due time after a countdown on one row, when it says something the headline does not. */
private fun compactTime(context: Context, state: MedicineWidgetState): String? = when (val s = state.status) {
    is MedicineWidgetStatus.Next -> formatTime(context, s.dueAt).takeIf { s.label is DoseLabel.In }
    is MedicineWidgetStatus.Due -> formatTime(context, s.dueAt).takeIf { s.label !is DoseLabel.Snoozed }
    else -> null
}

/**
 * Two rows or more: name and dose, the big status, when, the last dose and the AfterDose progress;
 * [large] adds the course and a Take / Start button. Overlapping doses replace the last dose: a line
 * each when [large] (the next time then left out, being one of them), else when each one ends.
 */
@Composable
private fun ColumnScope.Detailed(context: Context, state: MedicineWidgetState, texts: Texts, large: Boolean) {
    // Glance columns hold at most ten children: the header and the progress are grouped.
    Column(modifier = GlanceModifier.padding(bottom = 4.dp)) {
        Name(state, 16.sp)
        state.medicine?.usualDose?.format(context.resources)?.let { Line(it, SECONDARY_TEXT, 13.sp) }
    }
    Line(texts.headline, if (texts.alert) ALERT_TEXT else PRIMARY_TEXT, 20.sp, bold = true, maxLines = 2)
    val doseLines = MedicineWidgetLogic.doseLines(state, if (large) MedicineLayout.LARGE else MedicineLayout.MEDIUM)
    texts.detail?.takeUnless { doseLines && MedicineWidgetLogic.nextIsListed(state) }?.let { Line(it, SECONDARY_TEXT, 13.sp) }
    state.progress?.let {
        Column(modifier = GlanceModifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp)) {
            Progress(it, state.medicine?.color)
        }
    }
    if (state.overlapping.isEmpty()) {
        texts.last?.let { Line(it, SECONDARY_TEXT, 13.sp) }
    } else {
        Overlapping(context, state, doseLines)
    }
    if (large) {
        texts.course?.let { Line(it, SECONDARY_TEXT, 13.sp) }
        val medicine = state.medicine
        val action = when {
            medicine == null || state.status == MedicineWidgetStatus.Inactive -> null
            state.status == MedicineWidgetStatus.NotStarted -> R.string.start
            state.status is MedicineWidgetStatus.Due -> R.string.take
            else -> R.string.take_now
        }
        if (medicine != null && action != null) {
            Spacer(GlanceModifier.defaultWeight())
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(ColorProvider(if (texts.alert) ALERT_TEXT else PRIMARY_TEXT))
                    .cornerRadius(12.dp)
                    .padding(vertical = 6.dp)
                    .clickable(actionStartActivity(MainActivity.takeIntent(context, medicine.id, silenceAlarm = false))),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = context.getString(action),
                    style = TextStyle(color = ColorProvider(Color.White), fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * The overlapping doses still in effect: a line each ([lines]; shorter on a narrow widget, which
 * would cut off when they end), or one saying when each ends.
 */
@Composable
private fun Overlapping(context: Context, state: MedicineWidgetState, lines: Boolean) {
    fun due(at: Long) = formatDue(context, at, state.now, state.zone)
    if (lines) {
        val wide = LocalSize.current.width.value >= WidgetLogic.WIDE_MIN_WIDTH_DP
        val text = if (wide) R.string.active_dose else R.string.widget_active_dose_short
        Column {
            state.overlapping.forEach {
                Line(context.getString(text, due(it.takenAt), due(it.endsAt)), SECONDARY_TEXT, 13.sp, maxLines = 2)
            }
        }
    } else {
        val ends = state.overlapping.map { it.endsAt }.sorted().joinToString(", ") { due(it) }
        Line(context.getString(R.string.widget_active_until, ends), SECONDARY_TEXT, 13.sp, maxLines = 2)
    }
}

@Composable
private fun Name(state: MedicineWidgetState, size: TextUnit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        state.medicine?.let {
            Dot(it.color)
            Spacer(GlanceModifier.width(6.dp))
        }
        Text(
            text = state.medicine?.name.orEmpty(),
            style = TextStyle(color = ColorProvider(PRIMARY_TEXT), fontSize = size, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

@Composable
private fun Line(text: String, color: Color, size: TextUnit, bold: Boolean = false, maxLines: Int = 1) {
    Text(
        text = text,
        style = TextStyle(color = ColorProvider(color), fontSize = size, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal),
        maxLines = maxLines,
    )
}

/** How much of the time until the next dose has passed, in the medicine's color. */
@Composable
private fun Progress(progress: Float, color: Int?) {
    LinearProgressIndicator(
        progress = progress,
        modifier = GlanceModifier.fillMaxWidth().height(6.dp),
        color = ColorProvider(color?.let { Color(it) } ?: SECONDARY_TEXT),
        backgroundColor = ColorProvider(PROGRESS_TRACK),
    )
}

@Composable
private fun Dot(color: Int) {
    Image(
        provider = ImageProvider(R.drawable.widget_dot),
        contentDescription = null,
        modifier = GlanceModifier.size(10.dp),
        colorFilter = ColorFilter.tint(ColorProvider(Color(color))),
    )
}

private val PROGRESS_TRACK = Color(0x33004D40)

class MedicineWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MedicineWidget()

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        // The list widget may still need the ticker.
        if (WidgetTicker.hasListWidgets(context)) WidgetTicker.refreshAsync(context) else WidgetTicker.cancel(context)
    }
}
