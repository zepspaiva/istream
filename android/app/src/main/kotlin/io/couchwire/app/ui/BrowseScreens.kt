package io.couchwire.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.couchwire.app.model.AppModel
import io.couchwire.core.model.Card
import io.couchwire.core.model.MediaType
import io.couchwire.core.model.Home
import io.couchwire.core.model.Resume
import io.couchwire.core.model.Row
import io.couchwire.core.model.SearchResults
import kotlinx.coroutines.delay

/** What a tab keeps while its deeper screens are open: what it loaded and where it was scrolled. */
class HomeState {
    var home by mutableStateOf<Home?>(null)
    var error by mutableStateOf<String?>(null)
    val list = LazyListState()
}

class SearchState {
    var text by mutableStateOf("")
    var results by mutableStateOf<SearchResults?>(null)
    var error by mutableStateOf<String?>(null)
    val grid = LazyGridState()
}

// MARK: Home

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(model: AppModel, state: HomeState, open: (Route) -> Unit, resume: (Resume) -> Unit) {
    var refreshing by remember { mutableStateOf(false) }
    suspend fun load() {
        runCatching { model.content.home() }
            .onSuccess { state.home = it; state.error = null }
            .onFailure { state.error = it.message ?: "Couldn't load" }
    }
    LaunchedEffect(Unit) { if (state.home == null) load() }
    // A saved place changes Continue watching only: no need to ask the add-ons again.
    val progressVersion by model.store.progressVersion.collectAsState()
    LaunchedEffect(progressVersion) {
        val home = state.home ?: return@LaunchedEffect
        state.home = home.copy(continueWatching = model.store.continueWatching())
    }
    LaunchedEffect(refreshing) {
        if (refreshing) {
            load()
            refreshing = false
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { WhoIsWatchingHeader(model) },
            actions = {
                IconButton(onClick = { open(Route.Addons) }) { Icon(Icons.Outlined.Extension, contentDescription = "Add-ons") }
                IconButton(onClick = { open(Route.Settings) }) { Icon(Icons.Outlined.Settings, contentDescription = "Settings") }
            },
        )
    }) { padding ->
        // Room on the left for the floating tabs (the rows keep their own 16 dp).
        PullToRefreshBox(
            isRefreshing = refreshing, onRefresh = { refreshing = true },
            modifier = Modifier.padding(padding).padding(start = TABS_ROOM - 16.dp),
        ) {
            val home = state.home
            when {
                home == null && state.error != null -> ErrorState(state.error!!) { refreshing = true }
                home == null -> Loading()
                else -> LazyColumn(
                    state = state.list,
                    contentPadding = PaddingValues(top = 16.dp, bottom = BottomBarRoom),
                    verticalArrangement = Arrangement.spacedBy(28.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (home.continueWatching.isNotEmpty()) {
                        item { ContinueRow(home.continueWatching, resume) { open(Route.Title(it.card)) } }
                    }
                    val rows = home.rows
                    if (rows == null) {
                        item { ErrorState("Your add-ons didn't answer.") { refreshing = true } }
                    } else {
                        if (rows.isEmpty() && home.continueWatching.isEmpty()) {
                            item {
                                EmptyState(Icons.Outlined.ViewModule, "Nothing here yet",
                                    "Your add-ons have nothing to show on Home. Add one with catalogs from the add-ons button above.")
                            }
                        }
                        items(rows, key = { it.id }) { row -> CardRow(row, open) }
                    }
                }
            }
        }
    }
}

/** Continue watching: a tap resumes on the TV; a long press opens the title. */
@Composable
private fun ContinueRow(items: List<Resume>, resume: (Resume) -> Unit, details: (Resume) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Continue watching", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.id }) { item ->
                var menu by remember { mutableStateOf(false) }
                Column(
                    modifier = Modifier.width(260.dp).combinedClickableRow(onClick = { resume(item) }, onLongClick = { menu = true }),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))) {
                        Artwork(item.backgroundUrl ?: item.posterUrl, Modifier.fillMaxSize(), item.name)
                        Icon(
                            Icons.Filled.PlayCircle, contentDescription = null, tint = Color.White,
                            modifier = Modifier.align(Alignment.Center).size(40.dp),
                        )
                        ProgressStripe(item.progress, Modifier.align(Alignment.BottomStart))
                    }
                    Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(detail(item), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Resume on the TV") }, onClick = { menu = false; resume(item) })
                        DropdownMenuItem(text = { Text("Details") }, onClick = { menu = false; details(item) })
                    }
                }
            }
        }
    }
}

private fun detail(item: Resume): String {
    val parts = mutableListOf<String>()
    if (item.season != null && item.episode != null) parts += "S${item.season} E${item.episode}"
    val minutes = (item.remainingMs / 60_000).toInt()
    if (minutes > 0) parts += "$minutes min left"
    return parts.joinToString(" · ")
}

/** How far along: a thin bar along the bottom of an image. */
@Composable
fun ProgressStripe(fraction: Double, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.4f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.toFloat().coerceIn(0f, 1f)).background(Accent))
    }
}

/** A row of posters with its name; the name opens the whole catalog. */
@Composable
private fun CardRow(row: Row, open: (Route) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable { open(Route.Catalog(row)) }.padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            Text(row.title, style = MaterialTheme.typography.titleLarge)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(row.items, key = { "${it.type.raw}:${it.id}" }) { card ->
                PosterView(card, Modifier.width(128.dp)) { open(Route.Title(card)) }
            }
        }
    }
}

/** A poster and its name. */
@Composable
fun PosterView(card: Card, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier = modifier.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Artwork(card.posterUrl, Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)), card.name)
        Text(card.name, style = MaterialTheme.typography.bodySmall, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Posters in as many columns as fit; [header] items span the width. */
@Composable
fun CardGrid(
    cards: List<Card>,
    open: (Route) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyGridState = remember { LazyGridState() },
    onLast: () -> Unit = {},
    footer: @Composable () -> Unit = {},
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(130.dp),
        state = state,
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = BottomBarRoom),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        items(cards, key = { "${it.type.raw}:${it.id}" }) { card ->
            if (card === cards.lastOrNull()) LaunchedEffect(card.id) { onLast() }
            PosterView(card) { open(Route.Title(card)) }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { footer() }
    }
}

// MARK: A whole catalog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(model: AppModel, row: Row, open: (Route) -> Unit, onBack: () -> Unit) {
    var items by remember(row.id) { mutableStateOf(row.items) }
    var loading by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var asked by remember { mutableIntStateOf(0) }
    LaunchedEffect(asked) {
        if (loading || finished) return@LaunchedEffect
        loading = true
        val page = runCatching { model.content.catalog(row, skip = items.size) }.getOrNull()
        val known = items.map { "${it.type.raw}:${it.id}" }.toSet()
        val fresh = page.orEmpty().filter { "${it.type.raw}:${it.id}" !in known }
        if (fresh.isEmpty()) finished = true
        items = items + fresh
        loading = false
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(row.title) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { padding ->
        CardGrid(items, open, Modifier.padding(padding), onLast = { asked++ }) {
            if (loading) Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
}

// MARK: Search

@Composable
fun SearchScreen(model: AppModel, state: SearchState, open: (Route) -> Unit) {
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(state.text) {
        val query = state.text.trim()
        if (query.length < 2) {
            state.results = null
            state.error = null
            return@LaunchedEffect
        }
        delay(400)
        searching = true
        runCatching { model.content.search(query) }
            .onSuccess { state.results = it; state.error = null }
            .onFailure { state.error = it.message }
        searching = false
    }
    // Straight to typing: the empty field takes focus (and the keyboard comes up) when the tab opens.
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (state.text.isEmpty()) focus.requestFocus() }
    // Room on the left for the floating tabs (the field and the grid keep their own 16 dp).
    Column(modifier = Modifier.fillMaxSize().statusBarsPadding().padding(start = TABS_ROOM - 16.dp)) {
        OutlinedTextField(
            value = state.text, onValueChange = { state.text = it }, singleLine = true,
            placeholder = { Text("Movies and series") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            modifier = Modifier.fillMaxWidth().padding(16.dp).focusRequester(focus),
        )
        val results = state.results
        when {
            results != null && results.movies.isEmpty() && results.series.isEmpty() ->
                EmptyState(Icons.Outlined.Search, "No results", "Nothing for \"${state.text.trim()}\" in your add-ons.")
            results != null -> {
                val cards = results.series + results.movies
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(130.dp), state = state.grid,
                    contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = BottomBarRoom),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (results.series.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) { Text("Series", style = MaterialTheme.typography.titleLarge) }
                        items(results.series, key = { "s:${it.id}" }) { PosterView(it) { open(Route.Title(it)) } }
                    }
                    if (results.movies.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) { Text("Movies", style = MaterialTheme.typography.titleLarge) }
                        items(results.movies, key = { "m:${it.id}" }) { PosterView(it) { open(Route.Title(it)) } }
                    }
                }
                if (cards.isEmpty()) Unit
            }
            searching -> Loading()
            state.error != null -> ErrorState(state.error!!) { state.text = state.text.trim() + " " }
            else -> EmptyState(Icons.Outlined.Search, "Search", "Movies and series from your add-ons.")
        }
    }
}

// MARK: Library

/** The Library's sections: what's saved, then what was rated, best first. */
private data class LibrarySections(val saved: List<Card>, val rated: List<Pair<Int, List<Card>>>)

/**
 * Saved titles, then rated ones grouped by stars (5 first). The profile pills filter both: saved by any of them, and
 * rated by all of them (each title under the lowest of their stars). It starts on the people watching.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(model: AppModel, open: (Route) -> Unit) {
    val libraryVersion by model.store.libraryVersion.collectAsState()
    val ratingsVersion by model.taste.ratingsVersion.collectAsState()
    val profiles by model.taste.profiles.collectAsState()
    val watching by model.watching.collectAsState()
    var picked by remember { mutableStateOf(watching) }
    val all = profiles.map { it.id }
    val chosen = picked.filter { it in all }.ifEmpty { all }.ifEmpty { listOf("") }
    var sections by remember { mutableStateOf<LibrarySections?>(null) }
    LaunchedEffect(libraryVersion, ratingsVersion, chosen) {
        val saved = model.store.libraryOf(chosen).map { it.card }
        val byTitle = model.taste.allRatings().filter { it.profileId in chosen && it.stars in 1..5 }.groupBy { it.contentId }
        val rated = byTitle.values
            .filter { ratings -> ratings.map { it.profileId }.toSet().containsAll(chosen) }
            .map { ratings ->
                val first = ratings.maxBy { it.updatedAt }
                ratings.minOf { it.stars } to Card(first.contentId, MediaType.of(first.type), first.name, poster = first.poster)
            }
            .groupBy({ it.first }, { it.second })
            .toSortedMap(reverseOrder())
            .map { (stars, cards) -> stars to cards.sortedBy { it.name.lowercase() } }
        sections = LibrarySections(saved, rated)
    }
    Scaffold(topBar = {
        TopAppBar(title = {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Library")
                if (profiles.size > 1) {
                    Spacer(Modifier.width(8.dp))
                    profiles.forEach { profile ->
                        ProfilePill(profile, on = profile.id in picked) {
                            picked = if (profile.id in picked) picked - profile.id else picked + profile.id
                        }
                    }
                }
            }
        })
    }) { padding ->
        Box(Modifier.padding(padding)) {
            val shown = sections
            when {
                shown == null -> Loading()
                shown.saved.isEmpty() && shown.rated.isEmpty() ->
                    EmptyState(Icons.Outlined.BookmarkBorder, "Your library is empty", "Tap the bookmark on a title to keep it here, or rate it with stars.")
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(130.dp),
                    contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = BottomBarRoom),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (shown.saved.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "saved") { SectionTitle("Saved") }
                        items(shown.saved, key = { "saved:${it.id}" }) { card -> PosterView(card) { open(Route.Title(card)) } }
                    }
                    for ((stars, cards) in shown.rated) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "stars:$stars") {
                            SectionTitle("★".repeat(stars) + "☆".repeat(5 - stars), if (stars == 1) "1 star" else "$stars stars")
                        }
                        items(cards, key = { "rated:${it.id}" }) { card -> PosterView(card) { open(Route.Title(card)) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, description: String? = null) {
    Text(
        text, style = MaterialTheme.typography.titleLarge,
        color = if (description != null) Color(0xFFFFCC00) else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 8.dp).then(
            if (description != null) Modifier.semantics { contentDescription = description } else Modifier,
        ),
    )
}

// MARK: Shared

@Composable
fun Loading() {
    Box(Modifier.fillMaxSize().padding(top = 80.dp), contentAlignment = Alignment.TopCenter) { CircularProgressIndicator() }
}

/** Something went wrong, with a way to try again. */
@Composable
fun ErrorState(message: String, retry: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
            Text("Couldn't load", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = retry) { Text("Try again") }
        }
    }
}
