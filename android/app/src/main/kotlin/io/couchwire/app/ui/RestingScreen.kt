package io.couchwire.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Umbrella
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.couchwire.app.model.AppModel
import io.couchwire.core.wall.CalendarEvent
import io.couchwire.core.wall.Sky
import io.couchwire.core.wall.Weather
import io.couchwire.core.wall.compass
import io.couchwire.core.wall.offsetWords
import io.couchwire.core.wall.whenWords
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The resting screen, when nobody has touched the tablet for a while: the clock and the second clock, the Echos'
 * alarms and timers, the music strip (its pause works without waking), and the framed panel with the weather and
 * what's coming up. Any other touch wakes the tablet to Home.
 */
@Composable
fun RestingScreen(model: AppModel, wake: () -> Unit) {
    val now = rememberNow()
    val house by model.house.state.collectAsState()
    val wall by model.wall.state.collectAsState()
    Row(
        Modifier.fillMaxSize().background(palette.ground)
            // A tap or swipe anywhere wakes; a button's own tap (the pause) doesn't.
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    if (waitForUpOrCancellation() != null) wake()
                }
            }
            .semantics { contentDescription = "Resting screen. Touch to wake." }
            .padding(EdgeRoom),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 30.dp, top = 26.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(now.format(DateFormat), fontSize = 18.sp, color = palette.muted)
                Text(
                    now.format(ClockFormat), fontFamily = Outfit, fontWeight = FontWeight.ExtraLight, fontSize = 236.sp,
                    lineHeight = 200.sp, letterSpacing = (-8).sp, color = palette.text, maxLines = 1, softWrap = false,
                )
                wall.second?.let { zone -> SecondClock(now, zone, wall.secondLabel) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                EchoChips(house.house?.schedule, now)
                MusicStrip(model, Modifier.fillMaxWidth())
            }
        }
        Panel(model, now, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun SecondClock(now: ZonedDateTime, zone: ZoneId, label: String) {
    val there = now.withZoneSameInstant(zone)
    Row(Modifier.padding(start = 8.dp, top = 22.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(there.format(ClockFormat), fontFamily = Outfit, fontWeight = FontWeight.ExtraLight, fontSize = 84.sp, lineHeight = 76.sp, letterSpacing = (-2).sp, color = palette.text)
        Box(Modifier.width(3.dp).height(56.dp).clip(RoundedCornerShape(2.dp)).background(if (palette.dark) palette.track else palette.card))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 22.sp, color = palette.text)
            Text(offsetWords(zone, now.zone, now.toInstant()), fontSize = 16.sp, color = palette.muted)
        }
    }
}

/** The walnut frame: the weather and the calendar, whichever is set up; with neither, abstract art. */
@Composable
private fun Panel(model: AppModel, now: ZonedDateTime, modifier: Modifier) {
    val wall by model.wall.state.collectAsState()
    val weather by model.wall.weather.collectAsState()
    val events by model.wall.events.collectAsState()
    val coming = events.orEmpty().filter { (it.end ?: it.start) > now.toInstant() }.take(3)
    val hasWeather = wall.place != null
    val hasCalendar = wall.calendars.any { it.shown }
    Box(modifier.clip(RoundedCornerShape(34.dp)).background(palette.walnut).padding(10.dp)) {
        if (!hasWeather && !hasCalendar) {
            AbstractArt("resting", Modifier.fillMaxSize().clip(RoundedCornerShape(26.dp)))
            return@Box
        }
        Column(
            Modifier.fillMaxSize().clip(RoundedCornerShape(26.dp)).background(palette.panel).padding(start = 30.dp, end = 30.dp, top = 30.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            val w = weather
            if (hasWeather) {
                if (w != null) WeatherPart(wall.place!!.name, w) else Text("Getting the weather for ${wall.place!!.name}…", fontSize = 16.sp, color = palette.panelMuted)
            }
            if (hasWeather && w != null) HourlyLine(w)
            if (hasCalendar) ComingUp(coming, events == null, now)
        }
    }
}

// MARK: Weather

@Composable
private fun WeatherPart(city: String, w: Weather) {
    Box(Modifier.fillMaxWidth()) {
        SkyDrawing(w.sky, Modifier.align(Alignment.TopEnd).offset(x = 30.dp, y = (-30).dp).size(width = 320.dp, height = 250.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SectionLabel(city, color = palette.panelMuted)
            Text("${w.temperature.roundToInt()}°", fontFamily = Outfit, fontWeight = FontWeight.ExtraLight, fontSize = 112.sp, lineHeight = 112.sp, letterSpacing = (-4).sp, color = palette.text)
            Text(w.condition, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = palette.text)
            Text("High ${w.high.roundToInt()}° · Low ${w.low.roundToInt()}°", fontSize = 16.sp, color = palette.panelMuted)
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                Stat(Icons.Outlined.Air, "${w.windSpeed.roundToInt()} km/h", "Wind, ${compass(w.windFrom)}")
                Stat(Icons.Outlined.Umbrella, "${w.rainChance}%", "Chance of rain")
                Stat(Icons.Outlined.WaterDrop, String.format(Locale.UK, "%.1f mm", w.rainExpected), "Next 12 hours")
            }
        }
    }
}

@Composable
private fun Stat(icon: ImageVector, value: String, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = palette.panelSage, modifier = Modifier.size(26.dp))
        Column {
            Text(value, fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 23.sp, color = palette.text)
            Text(label, fontSize = 14.sp, color = palette.panelMuted)
        }
    }
}

/** The sun, clouds, rain or night, from the same circles and rounded outlines as the rest. */
@Composable
private fun SkyDrawing(sky: Sky, modifier: Modifier) {
    val p = palette
    val sun = p.gold
    val moon = if (p.dark) p.onDarkCardMuted else p.sand
    val cloud = if (p.dark) p.darkChip else Color(0xFFE9E0D0)
    val line = p.panelLine
    Canvas(modifier) {
        val u = size.width / 320f
        fun pill(x: Float, y: Float, w: Float, h: Float, color: Color, outline: Boolean = false) {
            if (outline) drawRoundRect(color, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(h * u / 2), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            else drawRoundRect(color, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(h * u / 2))
        }
        fun disc(x: Float, y: Float, r: Float, color: Color, outline: Boolean = false) {
            if (outline) drawCircle(color, r * u, Offset(x * u, y * u), style = Stroke(3.dp.toPx()))
            else drawCircle(color, r * u, Offset(x * u, y * u))
        }
        when (sky) {
            Sky.CLEAR -> { disc(200f, 112f, 88f, sun); disc(212f, 100f, 88f, line, true) }
            Sky.CLEAR_NIGHT -> { disc(200f, 112f, 70f, moon); disc(232f, 92f, 58f, p.panel); disc(212f, 100f, 70f, line, true) }
            Sky.PARTLY_CLOUDY, Sky.PARTLY_CLOUDY_NIGHT -> {
                if (sky == Sky.PARTLY_CLOUDY) disc(214f, 112f, 88f, sun) else { disc(214f, 112f, 70f, moon); disc(244f, 92f, 58f, p.panel) }
                pill(36f, 128f, 236f, 96f, cloud)
                disc(226f, 100f, 88f, line, true)
                pill(20f, 114f, 236f, 96f, line, true)
                pill(96f, 150f, 210f, 84f, line, true)
            }
            Sky.CLOUDY, Sky.FOG -> {
                pill(60f, 70f, 220f, 92f, cloud)
                pill(20f, 130f, 260f, 96f, cloud)
                pill(44f, 58f, 220f, 92f, line, true)
                pill(96f, 150f, 210f, 84f, line, true)
                if (sky == Sky.FOG) { pill(40f, 230f, 200f, 10f, line); pill(90f, 250f, 180f, 10f, line) }
            }
            Sky.RAIN, Sky.STORM, Sky.SNOW -> {
                pill(36f, 60f, 250f, 100f, cloud)
                pill(20f, 46f, 250f, 100f, line, true)
                val drop = if (sky == Sky.SNOW) line else p.sageArt
                for (i in 0 until 5) {
                    val x = 70f + i * 42f
                    if (sky == Sky.SNOW) disc(x, 196f + (i % 2) * 22f, 8f, drop)
                    else pill(x, 180f + (i % 2) * 20f, 10f, 40f, drop)
                }
                if (sky == Sky.STORM) {
                    val path = Path().apply {
                        moveTo(170f * u, 160f * u); lineTo(145f * u, 215f * u); lineTo(172f * u, 215f * u); lineTo(150f * u, 260f * u)
                    }
                    drawPath(path, sun, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                }
            }
        }
    }
}

/** The next hours as a soft line, a dot on now, and five stops: time, temperature, chance of rain. */
@Composable
private fun HourlyLine(w: Weather) {
    val stops = w.hours.filterIndexed { i, _ -> i % 3 == 0 }.take(5)
    if (stops.size < 2) return
    val fill = if (palette.dark) palette.darkCard else Color(0xFFE4D9C6)
    val line = palette.panelLine
    val dot = palette.action
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 0.dp)) {
            val temps = stops.map { it.temperature }
            val hi = temps.max()
            val lo = temps.min()
            val span = (hi - lo).coerceAtLeast(1.0)
            // Each stop sits over its column of words below.
            val points = temps.mapIndexed { i, t ->
                Offset(size.width * (i + 0.5f) / stops.size, size.height * 0.15f + ((hi - t) / span).toFloat() * size.height * 0.55f)
            }
            val path = Path().apply {
                moveTo(0f, points.first().y)
                lineTo(points.first().x, points.first().y)
                for (i in 1 until points.size) {
                    val a = points[i - 1]
                    val b = points[i]
                    val mid = (a.x + b.x) / 2
                    cubicTo(mid, a.y, mid, b.y, b.x, b.y)
                }
                lineTo(size.width, points.last().y)
            }
            val area = Path().apply { addPath(path); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
            drawPath(area, fill)
            drawPath(path, line, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(dot, 7.dp.toPx(), points.first())
        }
        Row(Modifier.fillMaxWidth()) {
            stops.forEachIndexed { i, hour ->
                val first = i == 0
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(if (first) "Now" else hour.at.format(ClockFormat), fontSize = 15.sp, fontWeight = if (first) FontWeight.SemiBold else FontWeight.Normal, color = if (first) palette.text else palette.panelMuted)
                    Text("${hour.temperature.roundToInt()}°", fontSize = 15.sp, fontWeight = if (first) FontWeight.SemiBold else FontWeight.Normal, color = if (first) palette.text else palette.panelMuted)
                    Text("${hour.rainChance ?: 0}% rain", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = palette.panelSage)
                }
            }
        }
    }
}

// MARK: Calendar

/** The next three events: the nearest in terracotta with how long until it starts. */
@Composable
private fun ComingUp(events: List<CalendarEvent>, loading: Boolean, now: ZonedDateTime) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Coming up", color = palette.panelMuted)
        if (events.isEmpty()) {
            Text(if (loading) "Reading your calendars…" else "Nothing in the coming week.", fontSize = 16.sp, color = palette.panelMuted)
        }
        events.forEachIndexed { i, event ->
            val p = palette
            val shape = RoundedCornerShape(34.dp)
            val (start, end) = when (i) { 0 -> 0.dp to 56.dp; 1 -> 56.dp to 0.dp; else -> 24.dp to 24.dp }
            val base = Modifier.padding(start = start, end = end).fillMaxWidth().height(68.dp).clip(shape)
            val look = when (i) {
                0 -> base.background(p.action)
                1 -> base.background(p.panelChip)
                else -> base.border(3.dp, p.panelLine, shape)
            }
            val ink = if (i == 0) p.onAction else p.text
            val soft = if (i == 0) p.onAction else p.panelMuted
            Row(look.padding(horizontal = 26.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (event.allDay) "All day" else event.start.atZone(now.zone).format(ClockFormat),
                    fontFamily = Outfit, fontWeight = FontWeight.Light, fontSize = if (event.allDay) 20.sp else 28.sp, color = ink, modifier = Modifier.width(86.dp), maxLines = 1,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(event.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(whenWords(event, now), fontSize = 14.sp, color = soft, maxLines = 1)
                }
            }
        }
    }
}
