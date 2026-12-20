package io.couchwire.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.couchwire.app.model.AppModel
import io.couchwire.core.recommend.Recommender

/**
 * For you: the add-ons' trending titles, best IMDb score first, lifted by the cast and crew of what the people watching
 * rated well. The × takes a title off (for everyone watching).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForYouScreen(model: AppModel, open: (Route) -> Unit) {
    val picks by model.recommendations.picks.collectAsState()
    val loading by model.recommendations.loading.collectAsState()
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(loading) { if (!loading) pulled = false }

    Scaffold(topBar = { TopAppBar(title = { WhoIsWatchingHeader(model) }) }) { padding ->
        PullToRefreshBox(
            isRefreshing = pulled && loading,
            onRefresh = { pulled = true; model.refreshRecommendations(reload = true) },
            modifier = Modifier.padding(padding),
        ) {
            val list = picks
            when {
                list == null -> Loading()
                list.isEmpty() && loading -> Loading()
                list.isEmpty() -> EmptyState(
                    Icons.Outlined.AutoAwesome, "Nothing to suggest",
                    "Suggestions come from your add-ons' catalogs with \"trending\" in their name. None of them has one, or you've gone through them all.",
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(140.dp),
                    contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = BottomBarRoom),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "Trending in your add-ons, ranked by IMDb score and the people you rated well.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(list, key = { "${it.card.type.raw}:${it.card.id}" }) { pick ->
                        PickView(pick, Modifier.animateItem(), open = { open(Route.Title(pick.card)) }) {
                            model.recommendations.dismiss(pick.card.id)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickView(pick: Recommender.Pick, modifier: Modifier, open: () -> Unit, dismiss: () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box {
            PosterView(pick.card, onClick = open)
            FilledIconButton(
                onClick = dismiss,
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.Black.copy(alpha = 0.6f), contentColor = Color.White),
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(32.dp),
            ) { Icon(Icons.Filled.Close, contentDescription = "Not interested", modifier = Modifier.size(18.dp)) }
        }
        Text(
            listOfNotNull(pick.imdb?.let { "IMDb $it" }, pick.because?.let { "with $it" }).joinToString(" · "),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
