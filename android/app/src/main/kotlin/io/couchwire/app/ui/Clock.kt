package io.couchwire.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.couchwire.core.house.Scheduled
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The time now, in this tablet's zone, updated every second (on the second). */
@Composable
fun rememberNow(): ZonedDateTime {
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000 - System.currentTimeMillis() % 1_000 + 5)
            now = ZonedDateTime.now()
        }
    }
    return now
}

val ClockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
/** "Sunday 20 December". */
val DateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)

fun greeting(now: ZonedDateTime) = when (now.hour) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

/** "12:40" or "1:02:05", for a timer's time left. */
fun countdown(left: Duration): String {
    val total = left.seconds.coerceAtLeast(0)
    val h = total / 3600
    return if (h > 0) "%d:%02d:%02d".format(h, total / 60 % 60, total % 60) else "%d:%02d".format(total / 60, total % 60)
}

/** What's coming on the Echos, soonest first: [limit] of them. */
fun upcoming(schedule: List<Scheduled>?, now: Instant, limit: Int = 2): List<Scheduled> =
    schedule.orEmpty().filter { it.at.isAfter(now) }.sortedBy { it.at }.take(limit)

/** Echo alarms, timers and reminders as chips: "12:40 Kitchen timer", "07:30 Alarm tomorrow". */
@Composable
fun EchoChips(schedule: List<Scheduled>?, now: ZonedDateTime, limit: Int = 2, modifier: Modifier = Modifier) {
    val items = upcoming(schedule, now.toInstant(), limit)
    if (items.isEmpty()) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (item in items) {
            val at = item.at.atZone(ZoneId.systemDefault())
            val day = dayWord(at.toLocalDate(), now.toLocalDate())
            when (item.kind) {
                Scheduled.Kind.TIMER -> InfoChip(
                    Icons.Outlined.Timer, palette.actionText, countdown(Duration.between(now.toInstant(), item.at)),
                    item.label?.takeIf { it.isNotBlank() } ?: item.device?.let { "$it timer" } ?: "Timer",
                )
                Scheduled.Kind.ALARM -> InfoChip(
                    Icons.Outlined.Alarm, palette.sage, at.format(ClockFormat),
                    listOfNotNull(item.label?.takeIf { it.isNotBlank() } ?: "Alarm", day).joinToString(" "),
                )
                Scheduled.Kind.REMINDER -> InfoChip(
                    Icons.Outlined.NotificationsNone, palette.sage, at.format(ClockFormat),
                    listOfNotNull(item.label?.takeIf { it.isNotBlank() } ?: "Reminder", day).joinToString(" "),
                )
            }
        }
    }
}

/** null for today, "tomorrow", else the weekday ("on Tuesday"). */
fun dayWord(date: LocalDate, today: LocalDate): String? = when (date) {
    today -> null
    today.plusDays(1) -> "tomorrow"
    else -> "on " + date.format(DateTimeFormatter.ofPattern("EEEE", Locale.UK))
}
