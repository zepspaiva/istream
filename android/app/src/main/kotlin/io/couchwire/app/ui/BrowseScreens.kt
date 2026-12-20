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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.History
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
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

enum class SearchSort(val label: String) { IMDB("IMDb rating"), YEAR("Newest") }

class SearchState {
    var text by mutableStateOf("")
    /** Only results in this genre (null: all). */
    var genre by mutableStateOf<String?>(null)
    var sort by mutableStateOf(SearchSort.IMDB)
    /** Bumped by a second tap on the Search tab: the field takes focus (keyboard up), or gives it up (keyboard down). */
    var focusAsked by mutableIntStateOf(0)
    var focused by mutableStateOf(false)
    var results by mutableStateOf<SearchResults?>(null)
    var error by mutableStateOf<String?>(null)
    val grid = LazyGridState()
}

// MARK: Home

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogRows(model: AppModel, state: HomeState, open: (Route) -> Unit, resume: (Resume) -> Unit) {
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

    // No top bar: settings, add-ons and who's watching are in the sidebar.
    Scaffold { padding ->
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = { refreshing = true }, modifier = Modifier.padding(padding)) {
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
    // Without a search, the catalogs are browsed: all of them, or those that can show the picked genre.
    val browsing = state.text.trim().length < 2
    var browseGenres by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) { browseGenres = runCatching { model.content.browsableGenres() }.getOrDefault(emptyList()) }
    LaunchedEffect(state.text.trim(), if (browsing) state.genre else Unit) {
        val query = state.text.trim()
        if (query.isNotEmpty()) delay(400)
        searching = true
        runCatching { if (query.length < 2) model.content.browse(state.genre) else model.content.search(query) }
            .onSuccess { state.results = it; state.error = null }
            .onFailure { state.error = it.message }
        searching = false
    }
    // The filters come first; the field takes focus on a tap, or on a second tap on the Search tab.
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(state.focusAsked) {
        if (state.focusAsked == 0) return@LaunchedEffect
        if (state.focused) focusManager.clearFocus() else focus.requestFocus()
    }
    val recent by model.recentSearches.collectAsState()
    // Opening a result keeps the search for next time.
    val openResult: (Card) -> Unit = { card ->
        model.rememberSearch(state.text)
        open(Route.Title(card))
    }
    Box(Modifier.fillMaxSize()) {
    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        OutlinedTextField(
            value = state.text, onValueChange = { state.text = it }, singleLine = true,
            placeholder = { Text("Movies and series") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (state.text.isNotEmpty()) {
                    IconButton(onClick = { state.text = ""; focus.requestFocus() }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear")
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { model.rememberSearch(state.text) }),
            modifier = Modifier.fillMaxWidth().padding(16.dp).focusRequester(focus).onFocusChanged { state.focused = it.isFocused },
        )
        val results = state.results
        when {
            results != null && results.movies.isEmpty() && results.series.isEmpty() -> {
                if (browsing && browseGenres.isNotEmpty()) {
                    SearchFilters(browseGenres, state.genre, state.sort, pickGenre = { state.genre = it }, pickSort = { state.sort = it })
                }
                if (searching) Loading()
                else if (browsing) EmptyState(Icons.Outlined.Search, "Nothing here", "Your add-ons' catalogs had nothing to show.")
                else EmptyState(Icons.Outlined.Search, "No results", "Nothing for \"${state.text.trim()}\" in your add-ons.")
            }
            results != null -> {
                // The genres the results have, most common first; the filter and the order apply to both sections.
                val found = (results.series + results.movies).flatMap { it.genres.distinct() }
                    .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
                // Browsing: the catalogs' genres (the picked one fetched from the add-ons); searching: the results'.
                val genres = if (browsing) browseGenres.ifEmpty { found } else found
                val genre = state.genre?.takeIf { it in genres }
                fun shown(cards: List<Card>) = cards
                    .filter { genre == null || (browsing && browseGenres.isNotEmpty()) || it.genres.any { g -> g.equals(genre, ignoreCase = true) } }
                    .sortedWith(
                        if (state.sort == SearchSort.IMDB) compareByDescending { it.rating?.toDoubleOrNull() ?: -1.0 }
                        else compareByDescending { yearOf(it) ?: -1 },
                    )
                val series = shown(results.series)
                val movies = shown(results.movies)
                SearchFilters(genres, genre, state.sort, pickGenre = { state.genre = it }, pickSort = { state.sort = it })
                if (series.isEmpty() && movies.isEmpty()) {
                    EmptyState(Icons.Outlined.Search, "No ${genre.orEmpty().lowercase()} results", "Try another genre.")
                    return@Column
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(130.dp), state = state.grid,
                    contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = BottomBarRoom + RECENT_ROW_ROOM),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (series.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) { Text("Series", style = MaterialTheme.typography.titleLarge) }
                        items(series, key = { "s:${it.id}" }) { SearchPoster(it) { openResult(it) } }
                    }
                    if (movies.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) { Text("Movies", style = MaterialTheme.typography.titleLarge) }
                        items(movies, key = { "m:${it.id}" }) { SearchPoster(it) { openResult(it) } }
                    }
                }
            }
            searching -> Loading()
            state.error != null -> ErrorState(state.error!!) { state.text = state.text.trim() + " " }
            else -> EmptyState(Icons.Outlined.Search, "Search", "Movies and series from your add-ons.")
        }
    }
    // Recent searches, as pills just above the keyboard (or at the bottom when it's down), within thumb's reach.
    if (recent.isNotEmpty()) {
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding().navigationBarsPadding(),
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(recent, key = { it }) { query ->
                    SuggestionChip(
                        onClick = { state.text = query },
                        label = { Text(query, maxLines = 1) },
                        icon = { Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.height(40.dp).animateItem(),
                    )
                }
                item(key = "clear") {
                    TextButton(onClick = model::forgetSearches) { Text("Clear") }
                }
            }
        }
    }
    }
}

/** The year a title came out: the first four digits of "2019" or "2019–2022". */
private fun yearOf(card: Card): Int? = card.year?.let { Regex("\\d{4}").find(it)?.value?.toIntOrNull() }

/** Sort (IMDb rating or newest) and the genres in the results, as one scrolling row of pills. */
@Composable
private fun SearchFilters(
    genres: List<String>,
    genre: String?,
    sort: SearchSort,
    pickGenre: (String?) -> Unit,
    pickSort: (SearchSort) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "sort") {
            SingleChoiceSegmentedButtonRow {
                SearchSort.entries.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = sort == option,
                        onClick = { pickSort(option) },
                        shape = SegmentedButtonDefaults.itemShape(index, SearchSort.entries.size),
                    ) { Text(option.label) }
                }
            }
        }
        if (genres.isNotEmpty()) {
            item(key = "all") {
                FilterChip(selected = genre == null, onClick = { pickGenre(null) }, label = { Text("All genres") })
            }
            items(genres, key = { "g:$it" }) { name ->
                FilterChip(selected = genre == name, onClick = { pickGenre(if (genre == name) null else name) }, label = { Text(name) })
            }
        }
    }
}

/** A result's poster with its year and IMDb score under the name. */
@Composable
private fun SearchPoster(card: Card, onClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        PosterView(card, onClick = onClick)
        val facts = listOfNotNull(yearOf(card)?.toString(), card.rating?.let { "★ $it" }).joinToString(" · ")
        if (facts.isNotEmpty()) {
            Text(facts, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** How tall the recent-searches row is, so the results can scroll clear of it. */
private val RECENT_ROW_ROOM = 56.dp

// MARK: Library

/** The Library's sections: what's saved and not yet rated, then what was rated, best first. */
private data class LibrarySections(val saved: List<Card>, val rated: List<Pair<Int, List<Card>>>)

/**
 * Saved titles not rated yet ("To watch"), then rated ones grouped by stars (5 first). The profile pills filter both: saved by any of them, and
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
        // To watch: saved and not yet rated (by the picked profiles); rated ones are in the groups below.
        val ratedIds = rated.flatMap { (_, cards) -> cards.map { it.id } }.toSet()
        sections = LibrarySections(saved.filter { it.id !in ratedIds }, rated)
    }
    // No top bar: when there's more than one profile, whose stars to show is a row of pills above the grid.
    Scaffold { padding ->
        Column(Modifier.padding(padding)) {
            if (profiles.size > 1) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Ratings of", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    profiles.forEach { profile ->
                        ProfilePill(profile, on = profile.id in picked) {
                            picked = if (profile.id in picked) picked - profile.id else picked + profile.id
                        }
                    }
                }
            }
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
                        item(span = { GridItemSpan(maxLineSpan) }, key = "saved") { SectionTitle("To watch") }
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
        color = if (description != null) palette.actionText else MaterialTheme.colorScheme.onSurface,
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
