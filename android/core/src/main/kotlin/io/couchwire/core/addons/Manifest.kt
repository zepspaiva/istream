package io.couchwire.core.addons

import kotlinx.serialization.json.JsonElement

// Stremio's add-on protocol (stremio-addon-sdk, docs/protocol.md): an add-on is a base URL; `<base>/manifest.json`
// says what it serves, and `<base>/<resource>/<type>/<id>[/<extra>].json` serves it.

/** An add-on's address as people paste it ("…/manifest.json", trailing slashes, stremio:// links). */
class AddonUrl private constructor(val base: String) {
    val manifest: String get() = "$base/manifest.json"

    /** Just the host, for logs: the rest of an address can hold a personal key. */
    val host: String get() = runCatching { java.net.URI(base).host }.getOrNull() ?: "add-on"

    override fun equals(other: Any?) = other is AddonUrl && other.base == base
    override fun hashCode() = base.hashCode()
    override fun toString() = "AddonUrl($host)"

    companion object {
        fun parse(raw: String): AddonUrl? {
            var url = raw.trim()
            if (url.startsWith("stremio://")) url = "https://" + url.removePrefix("stremio://")
            url = url.trimEnd('/')
            url = url.removeSuffix("/manifest.json")
            val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
            if (uri.scheme !in setOf("http", "https") || uri.host.isNullOrEmpty()) return null
            return AddonUrl(url)
        }
    }
}

data class CatalogDef(
    val type: String,
    val id: String,
    val name: String?,
    val genres: List<String>,
    /** Extras the catalog takes (search, genre, skip). */
    val extras: List<String>,
    /** Extras it can't do without: such a catalog isn't a home row. */
    val required: List<String>,
) {
    fun supports(extra: String) = extra in extras
}

data class ResourceDef(val name: String, val types: List<String>?, val idPrefixes: List<String>?)

data class Manifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String?,
    val logo: String?,
    val types: List<String>,
    val idPrefixes: List<String>?,
    val resources: List<ResourceDef>,
    val catalogs: List<CatalogDef>,
    val configurationRequired: Boolean,
) {
    /** Whether it answers `resource` for this type and id (its types and id prefixes, per resource or overall). */
    fun serves(resource: String, type: String, id: String): Boolean {
        val match = resources.firstOrNull { it.name == resource } ?: return false
        val types = match.types ?: this.types
        val prefixes = match.idPrefixes ?: idPrefixes
        if (types.isNotEmpty() && type !in types) return false
        if (!prefixes.isNullOrEmpty() && prefixes.none { id.startsWith(it) }) return false
        return true
    }

    companion object {
        private val resourceNames = setOf("catalog", "meta", "stream", "subtitles", "addon_catalog")

        /** Null when it isn't a manifest (no id, no name, nothing it serves). */
        fun from(json: JsonElement?): Manifest? {
            val obj = json.obj ?: return null
            val id = string(obj["id"]) ?: return null
            val name = string(obj["name"]) ?: return null
            val resources = obj["resources"].arr.mapNotNull { entry ->
                val plain = string(entry)
                when {
                    plain != null -> if (plain in resourceNames) ResourceDef(plain, null, null) else null
                    else -> {
                        val record = entry.obj ?: return@mapNotNull null
                        val resource = string(record["name"]) ?: return@mapNotNull null
                        if (resource !in resourceNames) return@mapNotNull null
                        ResourceDef(
                            resource,
                            types = strings(record["types"]),
                            idPrefixes = if (record["idPrefixes"] == null) null else strings(record["idPrefixes"]),
                        )
                    }
                }
            }
            if (resources.isEmpty()) return null
            val catalogs = obj["catalogs"].arr.mapNotNull { entry ->
                val record = entry.obj ?: return@mapNotNull null
                val type = string(record["type"]) ?: return@mapNotNull null
                val catalogId = string(record["id"]) ?: return@mapNotNull null
                val extra = record["extra"].arr.mapNotNull { it.obj }
                val extras = if (record["extraSupported"] != null) strings(record["extraSupported"])
                else extra.mapNotNull { string(it["name"]) }
                val required = if (record["extraRequired"] != null) strings(record["extraRequired"])
                else extra.filter { bool(it["isRequired"]) == true }.mapNotNull { string(it["name"]) }
                var genres = strings(record["genres"])
                if (genres.isEmpty()) {
                    extra.firstOrNull { string(it["name"]) == "genre" }?.let { genres = strings(it["options"]) }
                }
                CatalogDef(type, catalogId, string(record["name"]), genres, extras, required)
            }
            val hints = obj["behaviorHints"].obj
            return Manifest(
                id = id,
                name = name,
                version = string(obj["version"]) ?: "0.0.0",
                description = string(obj["description"]),
                logo = string(obj["logo"]),
                types = strings(obj["types"]),
                idPrefixes = if (obj["idPrefixes"] == null) null else strings(obj["idPrefixes"]),
                resources = resources,
                catalogs = catalogs,
                configurationRequired = bool(hints?.get("configurationRequired")) == true,
            )
        }
    }
}

/** An add-on someone added: its address and what its manifest said. */
data class InstalledAddon(val url: AddonUrl, val manifest: Manifest) {
    val id: String get() = url.base
    val name: String get() = manifest.name
}

/** Something went wrong with an add-on: kept short, for people. */
class AddonException(message: String) : Exception(message)
