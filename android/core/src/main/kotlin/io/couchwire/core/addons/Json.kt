package io.couchwire.core.addons

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

// Add-ons are written by many people: everything they send is read leniently, and anything odd is skipped, never
// fatal. These read one value of an unknown shape.

internal val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false }

internal val JsonElement?.obj: JsonObject? get() = this as? JsonObject
internal val JsonElement?.arr: List<JsonElement> get() = (this as? JsonArray) ?: emptyList()

/** A non-empty string, or null (numbers and booleans aren't strings here). */
internal fun string(value: JsonElement?): String? {
    val primitive = value as? JsonPrimitive ?: return null
    if (primitive is JsonNull || !primitive.isString) return null
    return primitive.content.ifEmpty { null }
}

/** A list of strings, each once; a comma-separated string counts too. */
internal fun strings(value: JsonElement?): List<String> {
    if (value is JsonArray) return value.mapNotNull { string(it) }.distinct()
    val text = string(value) ?: return emptyList()
    return text.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}

/** A whole number, from a number or a string of digits. */
internal fun int(value: JsonElement?): Int? {
    val primitive = value as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null
    return if (primitive.isString) primitive.content.trim().toIntOrNull() else primitive.doubleOrNull?.toInt()
}

internal fun number(value: JsonElement?): Double? {
    val primitive = value as? JsonPrimitive ?: return null
    if (primitive is JsonNull || primitive.isString) return null
    return primitive.doubleOrNull
}

internal fun bool(value: JsonElement?): Boolean? {
    val primitive = value as? JsonPrimitive ?: return null
    if (primitive is JsonNull || primitive.isString) return null
    return primitive.booleanOrNull
}
