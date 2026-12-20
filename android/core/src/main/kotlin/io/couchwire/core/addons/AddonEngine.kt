package io.couchwire.core.addons

import io.couchwire.core.model.Card
import io.couchwire.core.model.MediaType
import io.couchwire.core.model.Row
import io.couchwire.core.model.SearchResults
import io.couchwire.core.model.StreamOption
import io.couchwire.core.model.Title
import io.couchwire.core.model.Video
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

/** A subtitle an add-on offers. */
data class SubtitleOption(val lang: String, val url: String, val sdh: Boolean, val addon: String)

/**
 * The add-ons, from the device: catalogs, search, a title's details, streams and subtitles, straight from each
 * add-on. Manifests are kept for 30 minutes. Mirrors ios/CouchwireKit/Sources/CouchwireKit/Addons/AddonEngine.swift.
 */
class AddonEngine(private val client: OkHttpClient = defaultClient()) {
    private val manifests = mutableMapOf<String, Pair<Manifest, Long>>()
    private val lock = Mutex()

    // MARK: Add-ons

    /** What an add-on is (its manifest), for adding it or showing the list. */
    suspend fun manifest(url: AddonUrl, fresh: Boolean = false): Manifest {
        if (!fresh) {
            lock.withLock { manifests[url.base] }?.let { (manifest, at) ->
                if (System.currentTimeMillis() - at < MANIFEST_TTL_MS) return manifest
            }
        }
        val json = runCatching { fetch(url.manifest) }.getOrElse { throw AddonException("That address didn't answer") }
        val manifest = Manifest.from(json) ?: throw AddonException("That address doesn't answer like an add-on")
        lock.withLock { manifests[url.base] = manifest to System.currentTimeMillis() }
        return manifest
    }

    /** The add-ons in this order, the ones that answer (the others are left out until they do). */
    suspend fun load(urls: List<AddonUrl>): List<InstalledAddon> = coroutineScope {
        urls.map { url -> async { runCatching { InstalledAddon(url, manifest(url)) }.getOrNull() } }
            .awaitAll().filterNotNull()
    }

    // MARK: Browsing

    /** Home's rows: the first catalogs that need nothing extra, at most `limit`, each with its first page. */
    suspend fun homeRows(addons: List<InstalledAddon>, limit: Int = 8, hidden: Set<String> = emptySet()): List<Row> {
        val picks = addons.flatMap { addon ->
            addon.manifest.catalogs.filter { it.required.isEmpty() }
                .filter { "${addon.manifest.id}/${it.type}/${it.id}" !in hidden }
                .map { addon to it }
        }.take(limit)
        return coroutineScope {
            picks.map { (addon, catalog) ->
                async {
                    val items = runCatching { catalog(addon, catalog) }.getOrDefault(emptyList())
                    if (items.isEmpty()) null
                    else Row(
                        addon = addon.manifest.id, addonName = addon.manifest.name, type = catalog.type,
                        catalog = catalog.id, title = catalog.name ?: addon.manifest.name, items = items.take(20),
                    )
                }
            }.awaitAll().filterNotNull()
        }
    }

    /**
     * The first page of every catalog whose name matches [wanted] (and needs nothing extra), together; each title once,
     * in catalog order.
     */
    suspend fun catalogsNamed(addons: List<InstalledAddon>, wanted: (String) -> Boolean): List<Card> {
        val picks = addons.flatMap { addon ->
            addon.manifest.catalogs.filter { it.required.isEmpty() && wanted(it.name ?: it.id) }.map { addon to it }
        }
        val batches = coroutineScope {
            picks.map { (addon, catalog) ->
                async { runCatching { catalog(addon, catalog) }.getOrDefault(emptyList()) }
            }.awaitAll().flatten()
        }
        val seen = mutableSetOf<String>()
        return batches.filter { seen.add("${it.type.raw}:${it.id}") }
    }

    /** One catalog's page (`skip` items in), optionally a genre or a search. */
    suspend fun catalog(
        addon: InstalledAddon,
        catalog: CatalogDef,
        skip: Int = 0,
        genre: String? = null,
        search: String? = null,
    ): List<Card> {
        val extra = buildList {
            if (search != null) add("search" to search)
            if (genre != null) add("genre" to genre)
            if (skip > 0) add("skip" to skip.toString())
        }
        val json = request(addon, "catalog", catalog.type, catalog.id, extra)
        val seen = mutableSetOf<String>()
        return json.obj?.get("metas").arr.mapNotNull(::card).filter { seen.add("${it.type.raw}:${it.id}") }
    }

    /** More of a home row. */
    suspend fun more(row: Row, addons: List<InstalledAddon>, skip: Int): List<Card> {
        val addon = addons.firstOrNull { it.manifest.id == row.addon } ?: return emptyList()
        val catalog = addon.manifest.catalogs.firstOrNull { it.type == row.type && it.id == row.catalog }
            ?: return emptyList()
        return catalog(addon, catalog, skip = skip)
    }

    /** The genres the add-ons' catalogs can be browsed by, in the order they first appear. */
    fun browsableGenres(addons: List<InstalledAddon>): List<String> =
        addons.flatMap { addon ->
            addon.manifest.catalogs.filter { it.supports("genre") && it.required.all { r -> r == "genre" } }.flatMap { it.genres }
        }.distinctBy { it.lowercase() }

    /**
     * Browsing without a search: the first page of every catalog that needs nothing extra (at most [limit]), or, for a
     * [genre], of every catalog that can be browsed by it. Each title once.
     */
    suspend fun browse(addons: List<InstalledAddon>, genre: String?, limit: Int = 16): SearchResults {
        val picks = addons.flatMap { addon ->
            addon.manifest.catalogs.filter { catalog ->
                if (genre == null) catalog.required.isEmpty()
                else catalog.supports("genre") && catalog.required.all { it == "genre" } &&
                    catalog.genres.any { it.equals(genre, ignoreCase = true) }
            }.map { addon to it }
        }.take(limit)
        val batches = coroutineScope {
            picks.map { (addon, catalog) ->
                async {
                    val name = catalog.genres.firstOrNull { it.equals(genre, ignoreCase = true) }
                    runCatching { catalog(addon, catalog, genre = name) }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten()
        }
        val seen = mutableSetOf<String>()
        val items = batches.filter { seen.add("${it.type.raw}:${it.id}") }
        return SearchResults(items.filter { it.type == MediaType.MOVIE }, items.filter { it.type == MediaType.SERIES })
    }

    /** Every catalog that searches, together; each title once. */
    suspend fun search(term: String, addons: List<InstalledAddon>): SearchResults {
        val searchable = addons.flatMap { addon ->
            addon.manifest.catalogs.filter { it.supports("search") }.map { addon to it }
        }
        val batches = coroutineScope {
            searchable.map { (addon, catalog) ->
                async { runCatching { catalog(addon, catalog, search = term) }.getOrDefault(emptyList()) }
            }.awaitAll().flatten()
        }
        val seen = mutableSetOf<String>()
        val items = batches.filter { seen.add("${it.type.raw}:${it.id}") }
        return SearchResults(items.filter { it.type == MediaType.MOVIE }, items.filter { it.type == MediaType.SERIES })
    }

    /** A title's page: the first add-on (in the list's order) that knows it, and isn't describing another title. */
    suspend fun title(type: MediaType, id: String, addons: List<InstalledAddon>): Title? = coroutineScope {
        val providers = addons.filter { it.manifest.serves("meta", type.raw, id) }
        val tasks = providers.map { addon -> async { runCatching { request(addon, "meta", type.raw, id) }.getOrNull() } }
        var fallback: Title? = null
        for ((index, task) in tasks.withIndex()) {
            val meta = task.await().obj?.get("meta").obj ?: continue
            val title = title(meta, type, requested = id, addonName = providers[index].manifest.name)
            if (!contradicts(meta, requested = id)) {
                tasks.forEach { it.cancel() }
                return@coroutineScope title
            }
            if (fallback == null) fallback = title
        }
        fallback
    }

    /** The streams the TV can open (a web link), in the add-ons' order, and the one Play would pick. */
    suspend fun streams(
        type: MediaType,
        videoId: String,
        addons: List<InstalledAddon>,
        quality: String = "auto",
    ): Pair<List<StreamOption>, StreamOption?> {
        val raw = fanOut(addons, "stream", type, videoId) { json, addon ->
            json.obj?.get("streams").arr.mapNotNull { RawStream.from(it, addon.name) }
        }.filter { it.url != null }
        return raw.mapNotNull { it.option } to pickPreferred(raw, quality)?.option
    }

    /** Every subtitle on offer, one per address; `forTv` keeps at most 3 per language and 40 in all. */
    suspend fun subtitles(
        type: MediaType,
        videoId: String,
        addons: List<InstalledAddon>,
        forTv: Boolean = false,
    ): List<SubtitleOption> {
        val all = fanOut(addons, "subtitles", type, videoId) { json, addon ->
            json.obj?.get("subtitles").arr.mapNotNull { entry ->
                val item = entry.obj ?: return@mapNotNull null
                val url = string(item["url"]) ?: return@mapNotNull null
                val lang = string(item["lang"]) ?: "und"
                val label = "$lang ${string(item["id"]) ?: ""}"
                SubtitleOption(lang, url, sdh = sdhPattern.containsMatchIn(label), addon = addon.name)
            }
        }
        val seen = mutableSetOf<String>()
        val perLanguage = mutableMapOf<String, Int>()
        val out = mutableListOf<SubtitleOption>()
        for (option in all) {
            if (!seen.add(option.url)) continue
            val count = perLanguage[option.lang] ?: 0
            if (forTv && (count >= 3 || out.size >= 40)) continue
            perLanguage[option.lang] = count + 1
            out += option
        }
        return out
    }

    // MARK: Requests

    private suspend fun <T> fanOut(
        addons: List<InstalledAddon>,
        resource: String,
        type: MediaType,
        id: String,
        map: (JsonElement, InstalledAddon) -> List<T>,
    ): List<T> = coroutineScope {
        addons.filter { it.manifest.serves(resource, type.raw, id) }.map { addon ->
            async {
                val json = runCatching { request(addon, resource, type.raw, id) }.getOrNull()
                if (json == null) emptyList() else map(json, addon)
            }
        }.awaitAll().flatten()
    }

    private suspend fun request(
        addon: InstalledAddon,
        resource: String,
        type: String,
        id: String,
        extra: List<Pair<String, String>> = emptyList(),
    ): JsonElement = fetch(resourceUrl(addon.url.base, resource, type, id, extra))

    private suspend fun fetch(address: String): JsonElement {
        val request = runCatching { Request.Builder().url(address).header("Accept", "application/json").build() }
            .getOrElse { throw AddonException("Bad address") }
        val bytes = client.fetchBytes(request)
        return lenientJson.parseToJsonElement(bytes.decodeToString())
    }

    companion object {
        private const val MANIFEST_TTL_MS = 30 * 60 * 1000L
        private const val TIMEOUT_SECONDS = 15L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        private val sdhPattern = Regex("""\b(sdh|cc|hi|hearing[- ]impaired)\b|\[cc\]""", RegexOption.IGNORE_CASE)

        /** `<base>/<resource>/<type>/<id>[/<key=value&...>].json`, each part percent-encoded. */
        fun resourceUrl(
            base: String,
            resource: String,
            type: String,
            id: String,
            extra: List<Pair<String, String>> = emptyList(),
        ): String {
            val path = "$base/$resource/${encode(type)}/${encode(id)}"
            val extras = extra.filter { it.second.isNotEmpty() }.joinToString("&") { "${it.first}=${encode(it.second)}" }
            return if (extras.isEmpty()) "$path.json" else "$path/$extras.json"
        }

        /** As JavaScript's encodeURIComponent: ASCII letters and digits and -_.!~*'() stay, the rest is encoded. */
        fun encode(text: String): String {
            val out = StringBuilder()
            for (byte in text.toByteArray(Charsets.UTF_8)) {
                val c = byte.toInt() and 0xff
                val ch = c.toChar()
                if (c < 0x80 && (ch.isLetterOrDigit() || ch in "-_.!~*'()")) out.append(ch)
                else out.append('%').append(String.format(Locale.ROOT, "%02X", c))
            }
            return out.toString()
        }

        // MARK: Reading what add-ons send

        internal fun kind(type: JsonElement?) = if (string(type) == "series") MediaType.SERIES else MediaType.MOVIE

        internal fun rating(value: JsonElement?): String? {
            val primitive = value as? JsonPrimitive
            if (primitive != null && !primitive.isString) {
                primitive.doubleOrNull?.let { return String.format(Locale.US, "%.1f", it) }
            }
            return string(value)
        }

        fun card(json: JsonElement): Card? {
            val meta = json.obj ?: return null
            val id = string(meta["id"]) ?: return null
            val name = string(meta["name"]) ?: return null
            return Card(
                id = id, type = kind(meta["type"]), name = name, poster = string(meta["poster"]),
                posterShape = string(meta["posterShape"]), background = string(meta["background"]),
                logo = string(meta["logo"]), year = string(meta["releaseInfo"]) ?: string(meta["year"]),
                rating = rating(meta["imdbRating"]), description = string(meta["description"]),
                people = (people(meta, "cast", "Cast") + people(meta, "director", "Directors") + people(meta, "writer", "Writers"))
                    .distinct(),
                genres = strings(meta["genres"]).ifEmpty { strings(meta["genre"]) },
            )
        }

        internal fun people(meta: JsonObject, key: String, linkCategory: String): List<String> {
            val direct = strings(meta[key])
            if (direct.isNotEmpty()) return direct
            return meta["links"].arr.mapNotNull { it.obj }
                .filter { (string(it["category"]) ?: "").equals(linkCategory, ignoreCase = true) }
                .mapNotNull { string(it["name"])?.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        }

        fun title(meta: JsonObject, type: MediaType, requested: String, addonName: String): Title {
            val seen = mutableSetOf<String>()
            val seenEpisodes = mutableSetOf<String>()
            val videos = meta["videos"].arr.mapNotNull { entry ->
                val video = entry.obj ?: return@mapNotNull null
                val id = string(video["id"]) ?: return@mapNotNull null
                val season = int(video["season"]) ?: return@mapNotNull null
                val episode = int(video["episode"]) ?: int(video["number"]) ?: return@mapNotNull null
                if (!seen.add(id) || !seenEpisodes.add("$season:$episode")) return@mapNotNull null
                Video(
                    id = id, season = season, episode = episode,
                    title = string(video["title"]) ?: string(video["name"]),
                    overview = string(video["overview"]) ?: string(video["description"]),
                    thumbnail = string(video["thumbnail"]),
                    released = string(video["released"]) ?: string(video["firstAired"]),
                )
            }.sortedWith(compareBy({ it.season }, { it.episode }))
            val hints = meta["behaviorHints"].obj
            val trailer = meta["trailerStreams"].arr.firstNotNullOfOrNull { string(it.obj?.get("ytId")) }
            return Title(
                id = string(meta["id"]) ?: requested, type = type, name = string(meta["name"]) ?: requested,
                poster = string(meta["poster"]), background = string(meta["background"]), logo = string(meta["logo"]),
                year = string(meta["releaseInfo"]) ?: string(meta["year"]), rating = rating(meta["imdbRating"]),
                description = string(meta["description"]), addonName = addonName, runtime = string(meta["runtime"]),
                released = string(meta["released"]), country = string(meta["country"]), genres = strings(meta["genres"]),
                cast = people(meta, "cast", "Cast"), director = people(meta, "director", "Directors"),
                writer = people(meta, "writer", "Writers"),
                certification = string(meta["certification"]) ?: if (bool(hints?.get("adult")) == true) "18+" else null,
                status = string(meta["status"]), trailer = trailer,
                videos = if (type == MediaType.SERIES) videos else emptyList(),
            )
        }

        private val idKey = Regex("""^(tt\d+|(?:tmdb|kitsu):\d+)(?=:|$)""")

        /**
         * An add-on answering with another title's details (some return their best guess): an IMDb, TMDB or Kitsu id
         * that doesn't match the one asked for.
         */
        fun contradicts(meta: JsonObject, requested: String): Boolean {
            fun key(value: String?): String? = value?.let { idKey.find(it)?.value }
            fun scheme(key: String) = if (key.startsWith("tt")) "tt" else key.substringBefore(":")
            val wanted = key(requested) ?: return false
            val keys = listOf(string(meta["id"]), string(meta["imdb_id"])).mapNotNull(::key)
                .filter { scheme(it) == scheme(wanted) }
            return keys.isNotEmpty() && wanted !in keys
        }
    }
}
