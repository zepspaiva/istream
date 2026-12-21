package io.couchwire.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.couchwire.app.model.AppModel
import io.couchwire.core.model.Card
import io.couchwire.core.model.MediaType
import io.couchwire.core.model.StreamOption
import io.couchwire.core.model.Streams
import io.couchwire.core.model.Title
import io.couchwire.core.model.Video
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** What to choose a source for: a movie, or one episode. */
data class SourcesRequest(
    val type: MediaType,
    val videoId: String,
    val name: String,
    val subtitle: String,
    val artwork: String?,
)

/** A title's page: details, Play on the TV, sources, library, and a series' episodes. Mirrors TitleView.swift. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TitleScreen(model: AppModel, card: Card, open: (Route) -> Unit, onBack: () -> Unit) {
    var title by remember(card.id) { mutableStateOf<Title?>(null) }
    var error by remember(card.id) { mutableStateOf<String?>(null) }
    var season by remember(card.id) { mutableIntStateOf(1) }
    // Who saved it to To watch; the bookmark is filled when someone watching did.
    var savers by remember(card.id) { mutableStateOf<Set<String>>(emptySet()) }
    var choosingSavers by remember { mutableStateOf(false) }
    val libraryVersion by model.store.libraryVersion.collectAsState()
    var sources by remember { mutableStateOf<SourcesRequest?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val haptics = LocalHapticFeedback.current
    val profiles by model.taste.profiles.collectAsState()
    val progressVersion by model.store.progressVersion.collectAsState()

    LaunchedEffect(card.id, attempt, progressVersion) {
        try {
            val loaded = model.content.title(card.type, card.id)
            val first = title == null
            title = loaded
            if (first) season = loaded.nextEpisode?.season ?: loaded.seasons.firstOrNull() ?: 1
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (title == null) error = e.message ?: "Couldn't load this title"
        }
    }

    val ids = listOfNotNull(card.id, title?.id).distinct()
    LaunchedEffect(ids, libraryVersion) { savers = runCatching { model.store.savers(ids) }.getOrDefault(savers) }
    val inLibrary = savers.any { it in model.store.who }

    fun episodeLabel(video: Video) = "S${video.season} E${video.episode}" + (video.title?.let { " · $it" } ?: "")

    fun play(video: Video, title: Title) = model.playback.play(
        MediaType.SERIES, video.id, title.name, episodeLabel(video),
        video.thumbnailUrl ?: title.backgroundUrl ?: title.posterUrl,
    )

    fun chooseSource(video: Video, title: Title) {
        sources = SourcesRequest(MediaType.SERIES, video.id, title.name, episodeLabel(video), video.thumbnailUrl ?: title.backgroundUrl)
    }

    fun playMain() {
        val t = title ?: return
        if (t.type == MediaType.MOVIE) model.playback.play(MediaType.MOVIE, t.id, t.name, artwork = t.backgroundUrl ?: t.posterUrl)
        else t.nextEpisode?.let { play(it, t) }
    }

    fun chooseSourceMain() {
        val t = title ?: return
        if (t.type == MediaType.MOVIE) sources = SourcesRequest(MediaType.MOVIE, t.id, t.name, "", t.backgroundUrl ?: t.posterUrl)
        else t.nextEpisode?.let { chooseSource(it, t) }
    }

    fun toggleLibrary() {
        val t = title ?: return
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        // With several profiles, a menu asks whose To watch; with one or none, there's nothing to ask.
        if (profiles.size > 1) choosingSavers = true
        else if (inLibrary) model.removeFromLibrary(ids, t.name)
        else model.addToLibrary(t.card)
    }

    // No header: Back is at the bottom of the sidebar.
    Scaffold { padding ->
        val t = title
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(bottom = BottomBarRoom),
        ) {
            item { Header(card, t) }
            item {
                Column(
                    // Room between the image and the facts line under it.
                    modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth().padding(start = 16.dp, top = 18.dp, end = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(facts(card, t), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = ::playMain, enabled = t != null, modifier = Modifier.weight(1f).height(56.dp)) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(playLabel(t))
                        }
                        FilledTonalIconButton(onClick = ::chooseSourceMain, enabled = t != null, modifier = Modifier.size(56.dp)) {
                            Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Choose source")
                        }
                        Box {
                            FilledTonalIconButton(onClick = ::toggleLibrary, enabled = t != null, modifier = Modifier.size(56.dp)) {
                                Icon(
                                    if (inLibrary) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                    contentDescription = when {
                                        profiles.size > 1 -> "Choose whose To watch it's in"
                                        inLibrary -> "Remove from To watch"
                                        else -> "Save to To watch"
                                    },
                                )
                            }
                            DropdownMenu(
                                expanded = choosingSavers, onDismissRequest = { choosingSavers = false },
                                containerColor = palette.card, shape = RoundedCornerShape(24.dp),
                            ) {
                                Text("To watch for", fontSize = 14.sp, color = palette.muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                                if (t != null) ProfileChecks(profiles, savers) { profile, on ->
                                    if (on) model.addToLibrary(t.card, listOf(profile.id)) else model.removeFromLibrary(ids, t.name, listOf(profile.id))
                                }
                            }
                        }
                    }
                    (t?.description ?: card.description)?.takeIf { it.isNotBlank() }?.let { Text(it) }
                    if (t != null && profiles.isNotEmpty()) {
                        RatingsFor(model, t.id, t.type.raw, t.name, t.poster)
                    }
                    if (t != null && t.cast.isNotEmpty()) {
                        // Each actor opens their page (who they are, what else they were in).
                        Text("Cast", style = MaterialTheme.typography.titleMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            t.cast.take(12).forEach { name ->
                                SuggestionChip(
                                    onClick = { open(Route.Person(name, fromImdbId = t.id.takeIf { it.startsWith("tt") })) },
                                    label = { Text(name) },
                                )
                            }
                        }
                    }
                    error?.let { message ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            if (t == null) TextButton(onClick = { attempt++ }) { Text("Try again") }
                        }
                    }
                    if (t == null && error == null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    if (t != null && t.type == MediaType.SERIES && t.videos.isNotEmpty()) {
                        SeasonPicker(t.seasons, season) { season = it }
                    }
                }
            }
            if (t != null && t.type == MediaType.SERIES) {
                items(t.videos.filter { it.season == season }, key = { it.id }) { video ->
                    var menu by remember { mutableStateOf(false) }
                    Box(Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                        EpisodeRow(
                            video,
                            Modifier.then(
                                if (video.hasAired) Modifier.combinedClickableRow(onClick = { play(video, t) }, onLongClick = { menu = true })
                                else Modifier,
                            ).padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Play on the TV") }, onClick = { menu = false; play(video, t) },
                                leadingIcon = { Icon(Icons.Filled.PlayArrow, null) })
                            DropdownMenuItem(text = { Text("Choose source") }, onClick = { menu = false; chooseSource(video, t) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.List, null) })
                        }
                    }
                }
            }
        }
    }

    sources?.let { request -> SourcesSheet(model, request) { sources = null } }
}

@Composable
private fun Header(card: Card, title: Title?) {
    // Rounded like the cards; a dark shade at the bottom keeps the name or logo readable.
    Box(Modifier.widthIn(max = 840.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(30.dp))) {
        Artwork(title?.backgroundUrl ?: card.backgroundUrl ?: card.posterUrl, Modifier.fillMaxSize(), title?.name ?: card.name)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))))
        val name = title?.name ?: card.name
        val logo = title?.logoUrl ?: card.logoUrl
        Box(Modifier.align(Alignment.BottomStart).padding(16.dp).widthIn(max = 300.dp).heightIn(max = 90.dp)) {
            var logoFailed by remember(logo) { mutableStateOf(logo == null) }
            if (logoFailed) {
                Text(name, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, color = Color.White)
            } else {
                AsyncImage(
                    model = logo, contentDescription = name, contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart, onError = { logoFailed = true },
                )
            }
        }
    }
}

private fun facts(card: Card, title: Title?): String {
    val parts = mutableListOf<String>()
    (title?.year ?: card.year)?.let { parts += it }
    title?.runtime?.let { parts += it }
    (title?.rating ?: card.rating)?.let { parts += "★ $it" }
    title?.certification?.let { parts += it }
    title?.genres?.takeIf { it.isNotEmpty() }?.let { parts += it.take(2).joinToString(", ") }
    return parts.joinToString(" · ")
}

private fun playLabel(title: Title?): String {
    if (title == null) return "Play on TV"
    if (title.type == MediaType.MOVIE) return if ((title.progress ?: 0.0) > 0.02) "Resume on TV" else "Play on TV"
    val next = title.nextEpisode ?: return "Play on TV"
    return "${if (next.progress > 0.02) "Resume" else "Play"} S${next.season} E${next.episode}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeasonPicker(seasons: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    fun name(number: Int) = if (number == 0) "Specials" else "Season $number"
    if (seasons.size <= 1) {
        Text("Episodes", style = MaterialTheme.typography.titleLarge)
        return
    }
    var open by remember { mutableStateOf(false) }
    Box {
        FilledTonalButton(onClick = { open = true }) { Text(name(selected)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            seasons.forEach { number ->
                DropdownMenuItem(text = { Text(name(number)) }, onClick = { open = false; onSelect(number) })
            }
        }
    }
}

private val airDate = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

/** An episode: its picture with progress, its name, and what it's about (or when it airs). */
@Composable
fun EpisodeRow(video: Video, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth().alpha(if (video.hasAired) 1f else 0.5f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.width(144.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(18.dp))) {
            Artwork(video.thumbnailUrl, Modifier.fillMaxSize())
            if (video.progress > 0.02 && !video.watched) ProgressStripe(video.progress, Modifier.align(Alignment.BottomStart))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    "${video.episode}. ${video.title ?: "Episode ${video.episode}"}",
                    style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (video.watched) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "Watched", tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp))
                }
            }
            val date = video.releaseDate
            if (!video.hasAired && date != null) {
                Text("Airs ${airDate.format(date.atZone(ZoneId.systemDefault()))}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                video.overview?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Every stream the add-ons have that the TV can play; picking one plays it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesSheet(model: AppModel, request: SourcesRequest, onDismiss: () -> Unit) {
    var result by remember(request.videoId) { mutableStateOf<Streams?>(null) }
    var error by remember(request.videoId) { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(request.videoId, attempt) {
        try {
            result = model.content.streams(request.type, request.videoId)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Couldn't ask your add-ons"
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            request.subtitle.ifEmpty { request.name }, style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        val loaded = result
        Box(Modifier.fillMaxWidth().heightIn(min = 240.dp)) {
            when {
                loaded != null && loaded.streams.isEmpty() ->
                    EmptyState(Icons.Outlined.SearchOff, "No streams", "None of your add-ons has a link the TV can play.")
                loaded != null -> LazyColumn(contentPadding = PaddingValues(bottom = BottomBarRoom)) {
                    items(loaded.streams, key = { it.url }) { stream ->
                        StreamRow(stream, best = stream.url == loaded.best, modifier = Modifier.clickable {
                            model.playback.play(request.type, request.videoId, request.name, request.subtitle, request.artwork, stream)
                            onDismiss()
                        })
                        HorizontalDivider()
                    }
                }
                error != null -> ErrorState(error!!) { attempt++ }
                else -> Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator()
                    Text("Asking your add-ons…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** One stream: quality, HDR, size, its name, and which add-on, codecs and languages. */
@Composable
fun StreamRow(stream: StreamOption, best: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            stream.quality?.let {
                Surface(color = palette.actionText.copy(alpha = 0.18f), shape = RoundedCornerShape(50)) {
                    Text(it, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                }
            }
            stream.hdr?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (best) Text("Best", style = MaterialTheme.typography.labelMedium, color = palette.actionText, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            stream.size?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text(stream.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val details = (listOfNotNull(stream.addon, stream.videoCodec, stream.audioCodec) + stream.languages)
            .filter { it.isNotEmpty() }.joinToString(" · ")
        if (details.isNotEmpty()) {
            Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}
