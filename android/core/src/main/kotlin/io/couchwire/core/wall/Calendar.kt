package io.couchwire.core.wall

import io.couchwire.core.addons.fetchBytes
import net.fortuna.ical4j.data.CalendarBuilder
import net.fortuna.ical4j.model.Component
import net.fortuna.ical4j.model.Period
import net.fortuna.ical4j.model.Property
import net.fortuna.ical4j.model.component.VEvent
import net.fortuna.ical4j.model.property.Status
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.StringReader
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.Temporal

// The resting screen's calendar: Google Calendar's secret address in iCal format, pasted in Settings (no sign-in).
// The address is a secret: it's never logged and never leaves the tablet. Repeats, time zones and all-day events are
// ical4j's work (https://github.com/ical4j/ical4j), not ours.

/** One occurrence of an event. All-day ones start at the day's start in [zone] and carry [day]. */
data class CalendarEvent(
    val title: String,
    val start: Instant,
    val end: Instant?,
    /** The day, for an all-day event; null for one with a time. */
    val day: LocalDate?,
    /** Which calendar (its name in Settings). */
    val calendar: String,
) {
    val allDay get() = day != null
}

object CalendarReader {
    init {
        // ical4j's default time zone cache needs Caffeine, which the app leaves out.
        System.setProperty("net.fortuna.ical4j.timezone.cache.impl", "net.fortuna.ical4j.util.MapTimeZoneCache")
    }

    /**
     * The events of [ics] that are on between [from] and [days] later, one per occurrence, soonest first. Cancelled
     * ones are left out; a moved occurrence shows at its new time.
     */
    fun upcoming(ics: String, from: Instant, days: Long, zone: ZoneId, calendar: String = ""): List<CalendarEvent> {
        val cal = CalendarBuilder().build(StringReader(ics.replace("\r\n", "\n").replace("\n", "\r\n")))
        val events = cal.getComponents<VEvent>(Component.VEVENT)
        val window = Period(from.atZone(zone), from.atZone(zone).plusDays(days))
        // Occurrences moved or cancelled on their own: "uid|original start".
        val overridden = events.mapNotNull { e ->
            val uid = e.uid.orElse(null)?.value ?: return@mapNotNull null
            val id = e.getRecurrenceId<Temporal>()?.date ?: return@mapNotNull null
            "$uid|${instant(id, zone)}"
        }.toSet()
        val out = mutableListOf<CalendarEvent>()
        for (e in events) {
            if (e.getProperty<Status>(Property.STATUS).orElse(null)?.value == Status.VALUE_CANCELLED) continue
            val title = e.summary?.value?.trim()?.ifEmpty { null } ?: "Busy"
            val uid = e.uid.orElse(null)?.value
            val isOverride = e.getRecurrenceId<Temporal>() != null
            val start = e.getDateTimeStart<Temporal>()?.date ?: continue
            val allDay = start is LocalDate
            val periods: Set<Period<ZonedDateTime>> = runCatching { e.calculateRecurrenceSet<ZonedDateTime>(window) }.getOrElse { emptySet() }
            for (p in periods) {
                val s = instant(p.start, zone)
                if (!isOverride && uid != null && "$uid|$s" in overridden) continue
                val end = runCatching { instant(p.end, zone) }.getOrNull()
                // On now or later: an event that already ended is gone.
                if ((end ?: s) <= from && !(allDay && end != null && end > from)) continue
                out += CalendarEvent(title, s, end?.takeIf { it > s }, if (allDay) s.atZone(zone).toLocalDate() else null, calendar)
            }
        }
        return out.distinctBy { Triple(it.title, it.start, it.calendar) }.sortedBy { it.start }
    }

    private fun instant(t: Temporal, zone: ZoneId): Instant = when (t) {
        is Instant -> t
        is ZonedDateTime -> t.toInstant()
        is OffsetDateTime -> t.toInstant()
        is LocalDateTime -> t.atZone(zone).toInstant()
        is LocalDate -> t.atStartOfDay(zone).toInstant()
        else -> Instant.from(t)
    }

    /** Downloads one calendar. Google's addresses start with webcal:// or https://. */
    suspend fun fetch(http: OkHttpClient, address: String): String {
        val url = address.trim().replaceFirst(Regex("^webcals?://", RegexOption.IGNORE_CASE), "https://")
        return http.fetchBytes(Request.Builder().url(url).build()).decodeToString()
    }
}

/** "In 48 minutes", "Tonight", "Tomorrow", "Tuesday": when an event is, from [now]. */
fun whenWords(event: CalendarEvent, now: ZonedDateTime): String {
    val start = event.start.atZone(now.zone)
    val today = now.toLocalDate()
    val day = event.day ?: start.toLocalDate()
    if (event.allDay) return when (day) {
        today -> "Today, all day"
        today.plusDays(1) -> "Tomorrow, all day"
        else -> day.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() } + ", all day"
    }
    val until = Duration.between(now.toInstant(), event.start)
    return when {
        until.isNegative -> "On now"
        until.toMinutes() < 60 -> if (until.toMinutes() <= 1) "Starting now" else "In ${until.toMinutes()} minutes"
        day == today && until.toHours() < 3 -> "In ${until.toHours()} hour" + (if (until.toHours() > 1) "s" else "")
        day == today && start.hour >= 18 -> "Tonight"
        day == today -> "Today"
        day == today.plusDays(1) -> "Tomorrow"
        else -> day.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }
    }
}
