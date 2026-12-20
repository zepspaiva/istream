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
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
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
 * directors or writers with titles rated well), best first. Each row says why. Swipe a row left, or tap ×, to take it
 * off (for everyone watching).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForYouScreen(model: AppModel, open: (Route) -> Unit) {
    val picks by model.recommendations.picks.collectAsState()
    val loading by model.recommendations.loading.collectAsState()
    val profiles by model.taste.profiles.collectAsState()
    val names = profiles.associate { it.id to it.name }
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
                list.isNullOrEmpty() && loading -> Loading()
                list.isNullOrEmpty() -> EmptyState(
                    Icons.Outlined.AutoAwesome, "Nothing to suggest yet",
                    "Suggestions are titles from your add-ons' \"trending\" catalogs that share actors, directors or writers " +
                        "with titles the people watching rated 4 or 5 stars. Rate a few titles to get some.",
                )
                else -> LazyColumn(
                    // Room on the right for the floating tabs, at the bottom for the playback bar.
                    contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 104.dp, bottom = BottomBarRoom),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(list, key = { "${it.card.type.raw}:${it.card.id}" }) { pick ->
                        PickRow(
                            pick, names,
                            open = { open(Route.Title(pick.card)) },
                            dismiss = { model.recommendations.dismiss(pick.card.id) },
                            modifier = Modifier.animateItem(),
                        )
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
    modifier: Modifier = Modifier,
) {
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        onDismiss = { dismiss() },
        modifier = modifier,
        backgroundContent = {
            Row(
                Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Not interested", color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(10.dp))
                Icon(Icons.Outlined.VisibilityOff, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) {
        Surface(onClick = open, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Artwork(pick.card.posterUrl, Modifier.width(132.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)), pick.card.name)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            pick.card.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = dismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = "Not interested", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val facts = listOfNotNull(
                            pick.card.year,
                            if (pick.card.type == MediaType.SERIES) "Series" else "Movie",
                        ).joinToString(" · ")
                        Text(facts, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        pick.imdb?.let {
                            Icon(Icons.Filled.Star, contentDescription = null, tint = Color(0xFFFFCC00), modifier = Modifier.size(16.dp))
                            Text("IMDb $it", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    for (reason in pick.reasons) ReasonLine(reason, names)
                    pick.card.description?.let {
                        Text(
                            it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** "Sam Holt · in Made Up One ★5 (Ana), Made Up Two ★4 (Ben)" */
@Composable
private fun ReasonLine(reason: Recommender.Reason, names: Map<String, String>) {
    val text = buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = Accent)) { append(reason.person) }
        val from = reason.from.take(3)
        if (from.isNotEmpty()) {
            append(" · in ")
            from.forEachIndexed { index, rated ->
                if (index > 0) append(", ")
                append(rated.name.ifEmpty { "a title you rated" })
                append(" ★${rated.stars}")
                names[rated.profileId]?.let { append(" ($it)") }
            }
        }
    }
    Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
