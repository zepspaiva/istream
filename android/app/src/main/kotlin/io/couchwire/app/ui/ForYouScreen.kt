package io.couchwire.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.couchwire.app.model.AppModel
import io.couchwire.core.model.MediaType
import io.couchwire.core.recommend.Recommender

/**
 * For you: titles from the add-ons' trending lists that the people watching have reason to like (they share cast,
 * directors, writers or genres with titles rated well), best first. Each row says why. Swipe a row right to save it to
 * the Library; left, or tap ×, to take it off (for everyone watching).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForYouScreen(model: AppModel, open: (Route) -> Unit) {
    val picks by model.recommendations.picks.collectAsState()
    val loading by model.recommendations.loading.collectAsState()
    val profiles by model.taste.profiles.collectAsState()
    val names = profiles.associate { it.id to it.name }
    var pulled by remember { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf(MediaType.MOVIE) }
    LaunchedEffect(loading) { if (!loading) pulled = false }

    // No top bar: who's watching is in the sidebar.
    Scaffold { padding ->
        PullToRefreshBox(
            isRefreshing = pulled && loading,
            onRefresh = { pulled = true; model.refreshRecommendations(reload = true) },
            modifier = Modifier.padding(padding),
        ) {
            val all = picks
            val list = all?.filter { it.card.type == kind }
            Column(Modifier.fillMaxSize()) {
            if (!all.isNullOrEmpty()) {
                SingleChoiceSegmentedButtonRow(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)) {
                    listOf(MediaType.MOVIE to "Movies", MediaType.SERIES to "Series").forEachIndexed { index, (type, label) ->
                        SegmentedButton(
                            selected = kind == type,
                            onClick = { kind = type },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                        ) { Text("$label (${all.count { it.card.type == type }})") }
                    }
                }
            }
            when {
                list.isNullOrEmpty() && loading -> Loading()
                list.isNullOrEmpty() && !all.isNullOrEmpty() -> EmptyState(
                    Icons.Outlined.AutoAwesome, "None right now",
                    if (kind == MediaType.MOVIE) "No movies to suggest. Try Series." else "No series to suggest. Try Movies.",
                )
                list.isNullOrEmpty() -> EmptyState(
                    Icons.Outlined.AutoAwesome, "Nothing to suggest yet",
                    "Suggestions are titles from your add-ons' \"trending\" catalogs that share actors, directors, writers or " +
                        "genres with titles the people watching rated well. Rate a few titles to get some.",
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = BottomBarRoom),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(list.orEmpty(), key = { "${it.card.type.raw}:${it.card.id}" }) { pick ->
                        PickRow(
                            pick, names,
                            open = { open(Route.Title(pick.card)) },
                            dismiss = {
                                model.recommendations.dismiss(pick.card.id)
                                model.notify("${pick.card.name} hidden from For you")
                            },
                            save = {
                                // Saved: it's in the Library now, so it leaves For you.
                                model.addToLibrary(pick.card)
                                model.recommendations.dismiss(pick.card.id)
                            },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
            }
        }
    }
}

/** One suggestion; swiping it left dismisses it. */
@Composable
private fun PickRow(
    pick: Recommender.Pick,
    names: Map<String, String>,
    open: () -> Unit,
    dismiss: () -> Unit,
    save: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = state,
        onDismiss = { direction -> if (direction == SwipeToDismissBoxValue.StartToEnd) save() else dismiss() },
        modifier = modifier,
        backgroundContent = {
            // Right: into the Library. Left: not interested.
            val saving = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val colors = MaterialTheme.colorScheme
            val container = if (saving) colors.primaryContainer else colors.errorContainer
            val content = if (saving) colors.onPrimaryContainer else colors.onErrorContainer
            Row(
                Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).background(container).padding(horizontal = 24.dp),
                horizontalArrangement = if (saving) Arrangement.Start else Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (saving) {
                    Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, tint = content)
                    Spacer(Modifier.width(10.dp))
                    Text("Add to Library", color = content, style = MaterialTheme.typography.titleMedium)
                } else {
                    Text("Not interested", color = content, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.width(10.dp))
                    Icon(Icons.Outlined.VisibilityOff, contentDescription = null, tint = content)
                }
            }
        },
    ) {
        Surface(onClick = open, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Artwork(pick.card.posterUrl, Modifier.width(190.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)), pick.card.name)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            pick.card.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = dismiss) {
                            Icon(Icons.Filled.Close, contentDescription = "Not interested", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val facts = listOfNotNull(
                            pick.card.year,
                            if (pick.card.type == MediaType.SERIES) "Series" else "Movie",
                        ).joinToString(" · ")
                        Text(facts, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        pick.imdb?.let {
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Filled.Star, contentDescription = null, tint = palette.actionText, modifier = Modifier.size(20.dp))
                            Text("IMDb $it", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    for (reason in pick.reasons) ReasonLine(reason, names)
                    pick.card.description?.let {
                        Text(
                            it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 5, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** "Sam Holt · in Made Up One ★5 (Ana), Made Up Two ★4 (Ben)", or for a genre "Thriller · like Made Up One ★5 (Ana)". */
@Composable
private fun ReasonLine(reason: Recommender.Reason, names: Map<String, String>) {
    val text = buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = Accent)) {
            append(if (reason.isGenre) reason.label.replaceFirstChar { it.uppercase() } else reason.label)
        }
        val from = reason.from.take(3)
        if (from.isNotEmpty()) {
            append(if (reason.isGenre) " · like " else " · in ")
            from.forEachIndexed { index, rated ->
                if (index > 0) append(", ")
                append(rated.name.ifEmpty { "a title you rated" })
                append(" ★${rated.stars}")
                names[rated.profileId]?.let { append(" ($it)") }
            }
        }
    }
    Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
