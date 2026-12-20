package io.couchwire.core.wall

import java.time.Instant
import java.time.ZoneId

/**
 * How far another time zone is from this one at [at], in words: "4 hours behind", "1 hour ahead",
 * "3 hours 30 minutes ahead", "Same time". Follows daylight saving changes on both sides.
 */
fun offsetWords(other: ZoneId, here: ZoneId, at: Instant): String {
    val diff = other.rules.getOffset(at).totalSeconds - here.rules.getOffset(at).totalSeconds
    if (diff == 0) return "Same time"
    val minutes = Math.abs(diff) / 60
    val h = minutes / 60
    val m = minutes % 60
    val parts = buildList {
        if (h > 0) add(if (h == 1) "1 hour" else "$h hours")
        if (m > 0) add("$m minutes")
    }
    return parts.joinToString(" ") + if (diff > 0) " ahead" else " behind"
}
