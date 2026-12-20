package io.couchwire.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.couchwire.app.model.AppModel
import io.couchwire.core.model.MediaType
import io.couchwire.core.model.Resume
import io.couchwire.core.recommend.Recommender

/** Watch's shelves. */
enum class Shelf(val label: String) { FOR_YOU("For you"), CONTINUE("Continue"), LIBRARY("Library"), TO_WATCH("To watch"), BROWSE("Browse") }

/** What Watch keeps while a title's page is open on top: the shelf, the search, the browsing, where they were. */
class WatchState {
    var shelf by mutableStateOf(Shelf.FOR_YOU)
    val search = SearchState()
    val browse = SearchState()
    val catalogs = HomeState()
}

/**
 * Watch: the search field and who's watching at the top; then the shelves For you, Continue, Library, To watch and
 * Browse, with Tonight's pick (the best suggestion for the people watching) on the right of For you. Typing a search
 * shows its results in their place.
 */
@Composable
fun WatchScreen(model: AppModel, state: WatchState, open: (Route) -> Unit, resume: (Resume) -> Unit) {
    val search = state.search
    val searching = search.text.isNotBlank()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Watch", fontFamily = Outfit, fontWeight = FontWeight.Light, fontSize = 44.sp, letterSpacing = (-1).sp, color = palette.text)
            SearchField(search, Modifier.weight(1f).padding(start = 10.dp), remember = { model.rememberSearch(search.text) })
            WhoIsWatching(model)
        }
        val recent by model.recentSearches.collectAsState()
        if (search.focused && !searching && recent.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                items(recent, key = { it }) { query ->
                    PillButton(query, { search.text = query }, tone = Tone.CARD, icon = Icons.Outlined.History, iconTint = palette.muted, height = 52.dp, bold = false)
                }
                item(key = "clear") { TextButton(onClick = model::forgetSearches) { Text("Clear", color = palette.actionText) } }
            }
        }
        if (searching) {
            Box(Modifier.weight(1f)) { SearchBody(model, search, open) }
            return@Column
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            val picks by model.recommendations.picks.collectAsState()
            val pick = picks?.firstOrNull()
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    Modifier.horizontalScrollIfNeeded().semantics { role = Role.Tab },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Shelf.entries.forEach { shelf ->
                        val on = state.shelf == shelf
                        PillButton(
                            shelf.label, { state.shelf = shelf }, tone = if (on) Tone.SOLID else Tone.CARD, height = 52.dp,
                            modifier = Modifier.semantics { selected = on },
                        )
                    }
                }
                Box(Modifier.weight(1f)) {
                    when (state.shelf) {
                        Shelf.FOR_YOU -> ForYouShelf(model, picks?.drop(if (pick != null) 1 else 0), open)
                        Shelf.CONTINUE -> ContinueShelf(model, resume, open)
                        Shelf.LIBRARY -> LibraryScreen(model, open, saved = false)
                        Shelf.TO_WATCH -> LibraryScreen(model, open, saved = true)
                        Shelf.BROWSE -> BrowseShelf(model, state, open)
                    }
                }
            }
            // On the right, and only on For you: the other shelves get the whole width, and the pills stay put.
            if (pick != null && state.shelf == Shelf.FOR_YOU) TonightsPick(model, pick, open, Modifier.width(388.dp).fillMaxHeight())
        }
    }
}

@Composable
private fun Modifier.horizontalScrollIfNeeded() = this.then(Modifier.horizontalScroll(rememberScrollState()))

/** The search pill: films and series from the add-ons. */
@Composable
private fun SearchField(state: SearchState, modifier: Modifier, remember: () -> Unit) {
    val focus = androidx.compose.runtime.remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(state.focusAsked) {
        if (state.focusAsked == 0) return@LaunchedEffect
        if (state.focused) focusManager.clearFocus() else focus.requestFocus()
    }
    Row(
        modifier.height(56.dp).clip(CircleShape).background(palette.card).clickable { focus.requestFocus() }.padding(start = 22.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, contentDescription = null, tint = palette.muted, modifier = Modifier.size(22.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (state.text.isEmpty()) Text("Search films and series", fontSize = 17.sp, color = palette.muted)
            BasicTextField(
                value = state.text, onValueChange = { state.text = it }, singleLine = true,
                textStyle = TextStyle(fontFamily = Inter, fontSize = 17.sp, color = palette.text),
                cursorBrush = SolidColor(palette.actionText),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { remember(); focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { state.focused = it.isFocused }
                    .semantics { },
            )
        }
        if (state.text.isNotEmpty()) {
            RoundIconButton(Icons.Filled.Close, "Clear the search", { state.text = ""; focus.requestFocus() }, tone = Tone.CLEAR, size = 44.dp, iconTint = palette.muted)
        }
    }
}

/** "Who's watching" and one pill per profile: terracotta circle when on the couch. Tap to toggle, several at once. */
@Composable
private fun WhoIsWatching(model: AppModel) {
    val profiles by model.taste.profiles.collectAsState()
    val watching by model.watching.collectAsState()
    val haptics = LocalHapticFeedback.current
    if (profiles.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Who's watching", fontSize = 15.sp, color = palette.muted, modifier = Modifier.padding(end = 4.dp))
        profiles.forEach { profile ->
            val on = profile.id in watching
            Surface(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    model.toggleWatching(profile.id)
                },
                shape = CircleShape,
                color = if (on) palette.card else androidx.compose.ui.graphics.Color.Transparent,
                contentColor = if (on) palette.text else palette.muted,
                modifier = Modifier.height(56.dp).semantics { selected = on; role = Role.Switch },
            ) {
                Row(Modifier.padding(start = 8.dp, end = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProfileAvatar(profile, size = 40.dp, on = on)
                    Text(profile.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

/** The best suggestion, big, on the dark card: why it was picked, Play on TV, save, not interested. */
@Composable
private fun TonightsPick(model: AppModel, pick: Recommender.Pick, open: (Route) -> Unit, modifier: Modifier) {
    val card = pick.card
    val profiles by model.taste.profiles.collectAsState()
    val names = profiles.associate { it.id to it.name }
    CwCard(modifier, color = palette.darkCard, padding = 12.dp, onClick = { open(Route.Title(card)) }) {
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(24.dp))) {
            Artwork(card.backgroundUrl ?: card.posterUrl, Modifier.fillMaxSize(), card.name)
            Text(
                "Tonight's pick", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.text,
                modifier = Modifier.padding(14.dp).clip(RoundedCornerShape(16.dp)).background(palette.card).padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
        Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(card.name, fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 34.sp, lineHeight = 36.sp, color = palette.onDarkCard, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val facts = listOfNotNull(card.year, card.genres.firstOrNull(), pick.imdb?.let { "IMDb $it" }).joinToString(" · ")
            if (facts.isNotEmpty()) Text(facts, fontSize = 16.sp, color = palette.onDarkCardMuted)
            pick.reasons.firstOrNull()?.let { reason ->
                Text(because(reason, names), fontSize = 16.sp, lineHeight = 22.sp, color = palette.onDarkCard.copy(alpha = 0.92f), maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.padding(horizontal = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(
                if (card.type == MediaType.MOVIE) "Play on TV" else "Choose an episode",
                onClick = {
                    if (card.type == MediaType.MOVIE) model.playback.play(MediaType.MOVIE, card.id, card.name, artwork = card.backgroundUrl ?: card.posterUrl)
                    else open(Route.Title(card))
                },
                modifier = Modifier.weight(1f), tone = Tone.ACTION, icon = Icons.Filled.PlayArrow, height = 60.dp,
            )
            RoundIconButton(Icons.Outlined.BookmarkAdd, "Save to To watch", {
                model.addToLibrary(card)
                model.recommendations.dismiss(card.id)
            }, tone = Tone.ON_DARK, size = 60.dp)
            RoundIconButton(Icons.Outlined.VisibilityOff, "Not interested", {
                model.recommendations.dismiss(card.id)
                model.notify("${card.name} hidden from For you")
            }, tone = Tone.ON_DARK, size = 60.dp)
        }
    }
}

/** "Picked because José gave Big Buck Bunny five stars", or the actor or genre in common. */
private fun because(reason: Recommender.Reason, names: Map<String, String>): String {
    val from = reason.from.firstOrNull()
    val who = from?.let { names[it.profileId] }
    val title = from?.name?.ifEmpty { null }
    return when {
        title == null -> "Picked for ${reason.label}."
        reason.isGenre -> "${reason.label.replaceFirstChar { it.uppercase() }}, like $title" + (who?.let { ", which $it gave ${from.stars} stars." } ?: ".")
        else -> "With ${reason.label}, from $title" + (who?.let { ", which $it gave ${from.stars} stars." } ?: ".")
    }
}

/** The other suggestions as posters. A long press saves one to To watch or hides it. */
@Composable
private fun ForYouShelf(model: AppModel, picks: List<Recommender.Pick>?, open: (Route) -> Unit) {
    val loading by model.recommendations.loading.collectAsState()
    when {
        picks.isNullOrEmpty() && loading -> Loading()
        picks.isNullOrEmpty() -> EmptyState(
            Icons.Outlined.AutoAwesome, "Nothing to suggest yet",
            "Suggestions come from your add-ons' trending catalogs and share actors, directors or genres with titles the people watching rated well. Rate a few to get some.",
        )
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            contentPadding = PaddingValues(bottom = BottomBarRoom),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(picks, key = { "${it.card.type.raw}:${it.card.id}" }) { pick ->
                var menu by remember { mutableStateOf(false) }
                Box(Modifier.animateItem()) {
                    val facts = listOfNotNull(pick.card.year, pick.card.genres.firstOrNull() ?: if (pick.card.type == MediaType.SERIES) "Series" else "Film").joinToString(" · ")
                    PosterView(pick.card, facts = facts, onLongClick = { menu = true }) { open(Route.Title(pick.card)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = palette.card, shape = RoundedCornerShape(24.dp)) {
                        DropdownMenuItem(text = { Text("Save to To watch") }, onClick = {
                            menu = false
                            model.addToLibrary(pick.card)
                            model.recommendations.dismiss(pick.card.id)
                        })
                        DropdownMenuItem(text = { Text("Not interested") }, onClick = {
                            menu = false
                            model.recommendations.dismiss(pick.card.id)
                            model.notify("${pick.card.name} hidden from For you")
                        })
                    }
                }
            }
        }
    }
}

/** Everything half-watched. */
@Composable
private fun ContinueShelf(model: AppModel, resume: (Resume) -> Unit, open: (Route) -> Unit) {
    val version by model.store.progressVersion.collectAsState()
    var items by remember { mutableStateOf<List<Resume>?>(null) }
    LaunchedEffect(version) { items = runCatching { model.store.continueWatching() }.getOrDefault(emptyList()) }
    val list = items
    when {
        list == null -> Loading()
        list.isEmpty() -> EmptyState(Icons.Outlined.Movie, "Nothing half-watched", "Films and episodes stopped part way show here, to carry on.")
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(240.dp),
            contentPadding = PaddingValues(bottom = BottomBarRoom),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(list, key = { it.id }) { item -> ResumeTile(item, resume, open) }
        }
    }
}

/** The add-ons' catalogs, row by row, with genre pills on top; a genre shows that genre's titles across them. */
@Composable
private fun BrowseShelf(model: AppModel, state: WatchState, open: (Route) -> Unit) {
    val browse = state.browse
    var genres by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) { genres = runCatching { model.content.browsableGenres() }.getOrDefault(emptyList()) }
    if (browse.genre != null) {
        SearchBody(model, browse, open)
        return
    }
    CatalogRows(model, state.catalogs, open) {
        if (genres.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(genres, key = { it }) { name -> PillButton(name, { browse.genre = name }, tone = Tone.CARD, height = 52.dp) }
            }
        }
    }
}
