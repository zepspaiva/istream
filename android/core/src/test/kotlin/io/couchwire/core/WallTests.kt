package io.couchwire.core

import io.couchwire.core.wall.CalendarReader
import io.couchwire.core.wall.OpenMeteo
import io.couchwire.core.wall.Sky
import io.couchwire.core.wall.compass
import io.couchwire.core.wall.offsetWords
import io.couchwire.core.wall.whenWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The resting screen's readers: Open-Meteo's answers, iCal calendars (made-up events), the second clock's words. */
class WallTests {
    private val madrid = ZoneId.of("Europe/Madrid")

    // MARK: Weather

    private val forecast = """{"latitude":41.39,"longitude":2.16,"timezone":"Europe/Madrid","utc_offset_seconds":3600,
        "current":{"time":"2026-12-20T18:45","interval":900,"temperature_2m":17.2,"weather_code":2,"wind_speed_10m":14.0,"wind_direction_10m":315},
        "hourly":{"time":["2026-12-20T17:00","2026-12-20T18:00","2026-12-20T19:00","2026-12-20T20:00"],
          "temperature_2m":[18.0,17.0,15.5,14.0],"precipitation_probability":[0,5,30,10],"precipitation":[0.0,0.0,0.3,0.1]},
        "daily":{"time":["2026-12-20","2026-12-21"],"temperature_2m_max":[18.4,16.0],"temperature_2m_min":[9.1,8.0],
          "precipitation_sum":[0.4,0.0],"sunrise":["2026-12-20T08:14","2026-12-21T08:15"],"sunset":["2026-12-20T17:26","2026-12-21T17:27"]}}"""

    @Test fun readsForecast() {
        val w = OpenMeteo.weather(forecast)
        assertEquals(17.2, w.temperature, 0.01)
        assertEquals("Partly cloudy", w.condition)
        assertEquals(18.4, w.high, 0.01)
        assertEquals(9.1, w.low, 0.01)
        // From this hour on: 17:00 is gone.
        assertEquals(LocalDateTime.parse("2026-12-20T18:00"), w.hours.first().at)
        assertEquals(30, w.rainChance)
        assertEquals(0.4, w.rainExpected, 0.001)
        assertEquals(LocalDateTime.parse("2026-12-20T17:26"), w.sunset)
        // After sunset: the night drawing.
        assertTrue(w.isNight)
        assertEquals(Sky.PARTLY_CLOUDY_NIGHT, w.sky)
        assertEquals(madrid, w.zone)
    }

    @Test fun readsPlaces() {
        val places = OpenMeteo.places("""{"results":[{"id":1,"name":"Salvador","latitude":-12.97,"longitude":-38.51,
            "country":"Brazil","admin1":"Bahia","timezone":"America/Bahia"},{"id":2,"name":"Nowhere"}]}""")
        assertEquals(1, places.size)
        assertEquals("Salvador, Bahia, Brazil", places[0].description)
        assertEquals("America/Bahia", places[0].timezone)
        assertEquals(emptyList<Any>(), OpenMeteo.places("""{"generationtime_ms":0.1}"""))
    }

    @Test fun windInWords() {
        assertEquals("north-west", compass(315.0))
        assertEquals("north", compass(355.0))
        assertEquals("south", compass(180.0))
    }

    // MARK: Calendar

    private val ics = """BEGIN:VCALENDAR
VERSION:2.0
PRODID:-//Made up//EN
BEGIN:VTIMEZONE
TZID:Europe/Madrid
BEGIN:STANDARD
DTSTART:19701025T030000
TZOFFSETFROM:+0200
TZOFFSETTO:+0100
RRULE:FREQ=YEARLY;BYMONTH=10;BYDAY=-1SU
END:STANDARD
BEGIN:DAYLIGHT
DTSTART:19700329T020000
TZOFFSETFROM:+0100
TZOFFSETTO:+0200
RRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU
END:DAYLIGHT
END:VTIMEZONE
BEGIN:VEVENT
UID:dinner@test
DTSTART;TZID=Europe/Madrid:20261220T193000
DTEND;TZID=Europe/Madrid:20261220T213000
SUMMARY:Dinner with a friend
END:VEVENT
BEGIN:VEVENT
UID:utc@test
DTSTART:20261221T080000Z
DTEND:20261221T090000Z
SUMMARY:Dentist
END:VEVENT
BEGIN:VEVENT
UID:allday@test
DTSTART;VALUE=DATE:20261222
DTEND;VALUE=DATE:20261223
SUMMARY:Holiday
END:VEVENT
BEGIN:VEVENT
UID:gone@test
DTSTART:20261220T200000Z
DTEND:20261220T210000Z
STATUS:CANCELLED
SUMMARY:Cancelled thing
END:VEVENT
BEGIN:VEVENT
UID:past@test
DTSTART:20261220T100000Z
DTEND:20261220T110000Z
SUMMARY:This morning
END:VEVENT
BEGIN:VEVENT
UID:weekly@test
DTSTART;TZID=Europe/Madrid:20261201T210000
DTEND;TZID=Europe/Madrid:20261201T220000
RRULE:FREQ=WEEKLY;BYDAY=TU,SA
EXDATE;TZID=Europe/Madrid:20261222T210000
SUMMARY:Film night
END:VEVENT
BEGIN:VEVENT
UID:weekly@test
RECURRENCE-ID;TZID=Europe/Madrid:20261226T210000
DTSTART;TZID=Europe/Madrid:20261226T223000
DTEND;TZID=Europe/Madrid:20261226T233000
SUMMARY:Film night (late)
END:VEVENT
END:VCALENDAR"""

    private val now = ZonedDateTime.of(2026, 12, 20, 18, 42, 0, 0, madrid).toInstant()

    @Test fun readsUpcomingEvents() {
        val events = CalendarReader.upcoming(ics, now, days = 7, zone = madrid, calendar = "Home")
        val names = events.map { it.title to it.start.atZone(madrid).toLocalDateTime().toString() }
        assertEquals(
            listOf(
                "Dinner with a friend" to "2026-12-20T19:30",
                "Dentist" to "2026-12-21T09:00",
                "Holiday" to "2026-12-22T00:00",
                // Tuesday the 22nd is an EXDATE; Saturday the 26th moved to 22:30.
                "Film night (late)" to "2026-12-26T22:30",
            ),
            names,
        )
        assertTrue(events.first { it.title == "Holiday" }.allDay)
        assertEquals(LocalDate.of(2026, 12, 22), events.first { it.title == "Holiday" }.day)
        assertFalse(events.first().allDay)
        assertEquals("Home", events.first().calendar)
    }

    @Test fun repeatsAcrossDaylightSaving() {
        val weekly = """BEGIN:VCALENDAR
VERSION:2.0
PRODID:-//Made up//EN
BEGIN:VEVENT
UID:yoga@test
DTSTART;TZID=Europe/Madrid:20270320T090000
DTEND;TZID=Europe/Madrid:20270320T100000
RRULE:FREQ=WEEKLY
SUMMARY:Yoga
END:VEVENT
END:VCALENDAR"""
        val from = ZonedDateTime.of(2027, 3, 21, 12, 0, 0, 0, madrid).toInstant()
        val events = CalendarReader.upcoming(weekly, from, days = 7, zone = madrid)
        // Still 09:00 local after the clocks go forward on 28 March.
        assertEquals(listOf("2027-03-27T09:00"), events.map { it.start.atZone(madrid).toLocalDateTime().toString() })
    }

    @Test fun saysWhen() {
        val events = CalendarReader.upcoming(ics, now, days = 7, zone = madrid)
        val at = now.atZone(madrid)
        assertEquals("In 48 minutes", whenWords(events[0], at))
        assertEquals("Tomorrow", whenWords(events[1], at))
        assertEquals("Tuesday, all day", whenWords(events[2], at))
    }

    // MARK: Second clock

    @Test fun offsetInWords() {
        val winter = Instant.parse("2026-12-20T17:42:00Z")
        val summer = Instant.parse("2027-07-01T12:00:00Z")
        val bahia = ZoneId.of("America/Bahia")
        assertEquals("4 hours behind", offsetWords(bahia, madrid, winter))
        assertEquals("5 hours behind", offsetWords(bahia, madrid, summer))
        assertEquals("4 hours 30 minutes ahead", offsetWords(ZoneId.of("Asia/Kolkata"), madrid, winter))
        assertEquals("1 hour behind", offsetWords(ZoneId.of("Europe/London"), madrid, winter))
        assertEquals("Same time", offsetWords(ZoneId.of("Europe/Paris"), madrid, winter))
    }
}
