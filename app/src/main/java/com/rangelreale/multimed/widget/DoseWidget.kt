package com.rangelreale.multimed.widget

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.rangelreale.multimed.MainActivity
import com.rangelreale.multimed.R
import com.rangelreale.multimed.ui.Countdown
import com.rangelreale.multimed.ui.formatDue
import com.rangelreale.multimed.ui.formatTime
import com.rangelreale.multimed.ui.home.HomeRow
import java.time.ZoneId

/**
 * The home-screen widget: the next doses due, as many as fit (Home's list and order), with the
 * first one's countdown. Fixed colors on its own background, so it reads on any wallpaper.
 */
class DoseWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(SIZES)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = WidgetTicker.load(context)
        WidgetTicker.schedule(context, initial)
        provideContent {
            // Live while the Glance session is open; WidgetTicker redraws it afterwards.
            val data by remember { WidgetTicker.states(context) }.collectAsState(initial)
            WidgetContent(context, data.list)
        }
    }

    companion object {
        /** 2x1 (compact, one dose), then taller sizes listing more doses, narrow and wide. */
        val SIZES = setOf(110, WidgetLogic.WIDE_MIN_WIDTH_DP).flatMap { width ->
            listOf(40, 110, 180, 260).map { height -> DpSize(width.dp, height.dp) }
        }.toSet()
    }
}

@Composable
private fun WidgetContent(context: Context, state: WidgetState) {
    val size = LocalSize.current
    val compact = WidgetLogic.isCompact(size.height.value)
    val wide = size.width.value >= WidgetLogic.WIDE_MIN_WIDTH_DP
    val empty = state.empty
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ImageProvider(R.drawable.widget_background))
            .cornerRadius(16.dp)
            .padding(horizontal = 12.dp, vertical = if (compact) 4.dp else 10.dp)
            .clickable(actionStartActivity(MainActivity.homeIntent(context))),
        verticalAlignment = if (compact || empty != null) Alignment.CenterVertically else Alignment.Top,
    ) {
        if (empty != null) {
            EmptyContent(context, empty)
        } else {
            val rows = WidgetLogic.visibleRows(state, size.height.value)
            FirstRow(context, rows.first(), state.now, state.zone, wide)
            rows.drop(1).forEach { OtherRow(context, it, state.now, state.zone, wide) }
        }
    }
}

@Composable
private fun EmptyContent(context: Context, empty: WidgetEmpty) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Pill()
        Spacer(GlanceModifier.width(8.dp))
        Text(
            text = context.getString(if (empty == WidgetEmpty.NO_MEDICINES) R.string.widget_add_medicine else R.string.widget_no_doses),
            style = TextStyle(color = ColorProvider(PRIMARY_TEXT), fontSize = 15.sp, fontWeight = FontWeight.Bold),
            maxLines = 2,
        )
    }
}

/**
 * The next dose: medicine, its countdown (or late / snoozed) and its due time, on the right when
 * [wide], else after the countdown (a narrow widget has no room beside a long name).
 */
@Composable
private fun FirstRow(context: Context, row: HomeRow, now: Long, zone: ZoneId, wide: Boolean) {
    val label = WidgetLogic.label(row, now)
    val (text, alert) = when (label) {
        is DoseLabel.In -> context.getString(R.string.countdown_in, label.remaining) to label.urgent
        DoseLabel.DueNow -> context.getString(R.string.countdown_due_now) to true
        is DoseLabel.Late -> context.getString(R.string.countdown_late, label.late) to true
        is DoseLabel.Snoozed -> context.getString(R.string.snoozed_until, formatTime(context, label.until)) to false
    }
    // A snoozed dose's line already says until when: its past due time is left out.
    val showTime = label !is DoseLabel.Snoozed
    Row(modifier = rowModifier(context, row), verticalAlignment = Alignment.CenterVertically) {
        Pill()
        Spacer(GlanceModifier.width(8.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(row.medicine.color)
                Spacer(GlanceModifier.width(6.dp))
                Text(
                    text = row.medicine.name,
                    style = TextStyle(color = ColorProvider(PRIMARY_TEXT), fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
            }
            // Glance cannot style part of a text: the line is split into pieces.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = text,
                    style = TextStyle(color = ColorProvider(if (alert) ALERT_TEXT else SECONDARY_TEXT), fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                if (showTime && !wide) {
                    Text(
                        text = context.getString(R.string.widget_separator),
                        style = TextStyle(color = ColorProvider(SECONDARY_TEXT), fontSize = 14.sp),
                        maxLines = 1,
                    )
                    DueTime(context, row, now, zone, short = true, bold = false)
                }
            }
        }
        if (showTime && wide) {
            Spacer(GlanceModifier.width(6.dp))
            DueTime(context, row, now, zone, short = false, bold = true)
        }
    }
}

/** A later dose: color dot, medicine and due time (snooze time when snoozed). */
@Composable
private fun OtherRow(context: Context, row: HomeRow, now: Long, zone: ZoneId, wide: Boolean) {
    Row(modifier = rowModifier(context, row).padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        // Wide: under the first row's pill, so the dots line up with its name.
        if (wide) Spacer(GlanceModifier.width(PILL_SIZE + 8.dp))
        Dot(row.medicine.color)
        Spacer(GlanceModifier.width(6.dp))
        Text(
            text = row.medicine.name,
            style = TextStyle(color = ColorProvider(PRIMARY_TEXT), fontSize = 14.sp),
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight(),
        )
        Spacer(GlanceModifier.width(6.dp))
        DueTime(context, row, now, zone, short = !wide, bold = false)
    }
}

/**
 * A dose's due time ("Tomorrow 08:00"; [short]: "Thu 08:00", for narrow widgets), or its snooze
 * time when snoozed. Red while overdue.
 */
@Composable
private fun DueTime(context: Context, row: HomeRow, now: Long, zone: ZoneId, short: Boolean, bold: Boolean) {
    val snoozed = row.snoozedUntil?.takeIf { it > now }
    val text = when {
        snoozed != null -> context.getString(R.string.widget_snoozed_time, formatTime(context, snoozed))
        short && Countdown.daysFromToday(row.dueAt, now, zone) != 0L -> context.getString(
            R.string.due_on_day,
            DateUtils.formatDateTime(context, row.dueAt, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY),
            formatTime(context, row.dueAt),
        )
        else -> formatDue(context, row.dueAt, now, zone)
    }
    Text(
        text = text,
        style = TextStyle(
            color = ColorProvider(if (row.overdue && snoozed == null) ALERT_TEXT else SECONDARY_TEXT),
            fontSize = 14.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        ),
        maxLines = 1,
    )
}

/** Tapping an overdue dose opens its take sheet; any other row opens Home (the widget's tap). */
private fun rowModifier(context: Context, row: HomeRow): GlanceModifier {
    val modifier = GlanceModifier.fillMaxWidth()
    return if (row.overdue) {
        modifier.clickable(actionStartActivity(MainActivity.takeIntent(context, row.medicine.id, silenceAlarm = false)))
    } else {
        modifier
    }
}

@Composable
private fun Pill() {
    Image(
        provider = ImageProvider(R.drawable.ic_widget_pill),
        contentDescription = null,
        modifier = GlanceModifier.size(PILL_SIZE),
    )
}

/** The medicine's color as a small dot. */
@Composable
private fun Dot(color: Int) {
    Image(
        provider = ImageProvider(R.drawable.widget_dot),
        contentDescription = null,
        modifier = GlanceModifier.size(10.dp),
        colorFilter = ColorFilter.tint(ColorProvider(Color(color))),
    )
}

private val PILL_SIZE = 26.dp

// Fixed colors on the light teal background (the launcher icon's palette), in every theme.
internal val PRIMARY_TEXT = Color(0xFF004D40)
internal val SECONDARY_TEXT = Color(0xFF00695C)
internal val ALERT_TEXT = Color(0xFFC62828)

class DoseWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DoseWidget()

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        // Medicine widgets may still need the ticker.
        if (WidgetTicker.hasMedicineWidgets(context)) WidgetTicker.refreshAsync(context) else WidgetTicker.cancel(context)
    }
}
