package io.couchwire.core.wall

import io.couchwire.core.addons.fetchBytes
import io.couchwire.core.addons.lenientJson
import io.couchwire.core.addons.number
import io.couchwire.core.addons.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.LocalDateTime
import java.time.ZoneId

// The resting screen's weather, from Open-Meteo (https://open-meteo.com/en/docs), called from the tablet: no key, no
// server of ours. Free for non-commercial use (https://open-meteo.com/en/terms); the data is CC BY 4.0, so Settings
// credits Open-Meteo.com. Units: °C, km/h and mm (Open-Meteo's defaults).

/** A place picked in Settings, from Open-Meteo's geocoding. */
data class Place(val name: String, val area: String?, val country: String?, val latitude: Double, val longitude: Double, val timezone: String?) {
    /** "Barcelona, Catalonia, Spain". */
    val description get() = listOfNotNull(name, area, country).distinct().joinToString(", ")
}

data class Hour(val at: LocalDateTime, val temperature: Double, val rainChance: Int?, val rain: Double?)

data class Weather(
    val temperature: Double,
    /** WMO weather code. */
    val code: Int,
    val windSpeed: Double,
    /** Degrees, where the wind comes from. */
    val windFrom: Double,
    val high: Double,
    val low: Double,
    /** Today's total, mm. */
    val rainToday: Double,
    val sunrise: LocalDateTime?,
    val sunset: LocalDateTime?,
    /** From the current hour on, in the place's own time. */
    val hours: List<Hour>,
    val zone: ZoneId,
    /** The place's time now, from Open-Meteo's current block. */
    val now: LocalDateTime,
) {
    /** Chance of rain in the next 12 hours, at most. */
    val rainChance get() = hours.take(12).mapNotNull { it.rainChance }.maxOrNull() ?: 0
    /** Rain expected in the next 12 hours, mm. */
    val rainExpected get() = hours.take(12).sumOf { it.rain ?: 0.0 }
    val condition get() = condition(code)
    val isNight get() = sunrise != null && sunset != null && (now.isBefore(sunrise) || now.isAfter(sunset))
    val sky get() = sky(code, isNight)
}

/** What the drawing shows. */
enum class Sky { CLEAR, PARTLY_CLOUDY, CLOUDY, FOG, RAIN, SNOW, STORM, CLEAR_NIGHT, PARTLY_CLOUDY_NIGHT }

/** WMO codes in words, as Open-Meteo documents them. */
fun condition(code: Int): String = when (code) {
    0 -> "Clear"
    1 -> "Mainly clear"
    2 -> "Partly cloudy"
    3 -> "Overcast"
    45, 48 -> "Fog"
    51, 53, 55 -> "Drizzle"
    56, 57 -> "Freezing drizzle"
    61 -> "Light rain"
    63 -> "Rain"
    65 -> "Heavy rain"
    66, 67 -> "Freezing rain"
    71, 73, 75, 77 -> "Snow"
    80, 81 -> "Showers"
    82 -> "Heavy showers"
    85, 86 -> "Snow showers"
    95 -> "Thunderstorm"
    96, 99 -> "Thunderstorm with hail"
    else -> "Unknown"
}

fun sky(code: Int, night: Boolean): Sky = when (code) {
    0, 1 -> if (night) Sky.CLEAR_NIGHT else Sky.CLEAR
    2 -> if (night) Sky.PARTLY_CLOUDY_NIGHT else Sky.PARTLY_CLOUDY
    3 -> Sky.CLOUDY
    45, 48 -> Sky.FOG
    71, 73, 75, 77, 85, 86 -> Sky.SNOW
    95, 96, 99 -> Sky.STORM
    in 51..67, 80, 81, 82 -> Sky.RAIN
    else -> Sky.CLOUDY
}

/** "north-west": where the wind comes from, in eight points. */
fun compass(degrees: Double): String {
    val points = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")
    val i = Math.floorMod(Math.round(degrees / 45.0).toInt(), 8)
    return points[i]
}

class OpenMeteo(
    private val http: OkHttpClient,
    private val forecastBase: String = "https://api.open-meteo.com/v1/forecast",
    private val geocodingBase: String = "https://geocoding-api.open-meteo.com/v1/search",
) {
    /** Places matching what was typed, best first. */
    suspend fun search(name: String, count: Int = 8): List<Place> {
        val url = geocodingBase.toHttpUrl().newBuilder()
            .addQueryParameter("name", name.trim())
            .addQueryParameter("count", count.toString())
            .addQueryParameter("language", "en")
            .addQueryParameter("format", "json")
            .build()
        return places(http.fetchBytes(Request.Builder().url(url).build()).decodeToString())
    }

    suspend fun forecast(place: Place): Weather {
        val url = forecastBase.toHttpUrl().newBuilder()
            .addQueryParameter("latitude", place.latitude.toString())
            .addQueryParameter("longitude", place.longitude.toString())
            .addQueryParameter("current", "temperature_2m,weather_code,wind_speed_10m,wind_direction_10m")
            .addQueryParameter("hourly", "temperature_2m,precipitation_probability,precipitation")
            .addQueryParameter("daily", "temperature_2m_max,temperature_2m_min,precipitation_sum,sunrise,sunset")
            .addQueryParameter("timezone", "auto")
            .addQueryParameter("forecast_days", "2")
            .build()
        return weather(http.fetchBytes(Request.Builder().url(url).build()).decodeToString())
    }

    companion object {
        fun places(text: String): List<Place> {
            val root = lenientJson.parseToJsonElement(text).jsonObject
            val results = root["results"] as? JsonArray ?: return emptyList()
            return results.mapNotNull { item ->
                val o = item as? JsonObject ?: return@mapNotNull null
                Place(
                    name = string(o["name"]) ?: return@mapNotNull null,
                    area = string(o["admin1"]),
                    country = string(o["country"]),
                    latitude = number(o["latitude"]) ?: return@mapNotNull null,
                    longitude = number(o["longitude"]) ?: return@mapNotNull null,
                    timezone = string(o["timezone"]),
                )
            }
        }

        fun weather(text: String): Weather {
            val root = lenientJson.parseToJsonElement(text).jsonObject
            val current = root["current"]?.jsonObject ?: error("No current weather")
            val hourly = root["hourly"]?.jsonObject ?: error("No hourly weather")
            val daily = root["daily"]?.jsonObject ?: error("No daily weather")
            fun col(o: JsonObject, key: String) = (o[key] as? JsonArray).orEmpty()
            val now = LocalDateTime.parse(string(current["time"]) ?: error("No time"))
            val zone = runCatching { ZoneId.of(string(root["timezone"])) }.getOrDefault(ZoneId.systemDefault())
            val times = col(hourly, "time").map { LocalDateTime.parse(string(it)) }
            val temps = col(hourly, "temperature_2m")
            val chances = col(hourly, "precipitation_probability")
            val rains = col(hourly, "precipitation")
            val thisHour = now.withMinute(0).withSecond(0).withNano(0)
            val hours = times.indices.mapNotNull { i ->
                val t = number(temps.getOrNull(i)) ?: return@mapNotNull null
                Hour(times[i], t, number(chances.getOrNull(i))?.toInt(), number(rains.getOrNull(i)))
            }.filter { !it.at.isBefore(thisHour) }
            val today = 0
            fun day(key: String) = number(col(daily, key).getOrNull(today))
            fun dayTime(key: String) = string(col(daily, key).getOrNull(today))?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
            return Weather(
                temperature = number(current["temperature_2m"]) ?: error("No temperature"),
                code = number(current["weather_code"])?.toInt() ?: 0,
                windSpeed = number(current["wind_speed_10m"]) ?: 0.0,
                windFrom = number(current["wind_direction_10m"]) ?: 0.0,
                high = day("temperature_2m_max") ?: hours.take(24).maxOfOrNull { it.temperature } ?: 0.0,
                low = day("temperature_2m_min") ?: hours.take(24).minOfOrNull { it.temperature } ?: 0.0,
                rainToday = day("precipitation_sum") ?: 0.0,
                sunrise = dayTime("sunrise"),
                sunset = dayTime("sunset"),
                hours = hours,
                zone = zone,
                now = now,
            )
        }
    }
}

