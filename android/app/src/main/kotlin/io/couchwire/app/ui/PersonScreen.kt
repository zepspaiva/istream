package io.couchwire.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.couchwire.app.model.AppModel
import io.couchwire.core.model.Card
import io.couchwire.core.people.Credit
import io.couchwire.core.people.Person
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** An actor: photo, who they are, best known for, and everything they acted in. From TMDB, with the person's key. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonScreen(model: AppModel, route: Route.Person, open: (Route) -> Unit, onBack: () -> Unit) {
    val key by model.tmdbKey.collectAsState()
    var person by remember(route) { mutableStateOf<Person?>(null) }
    var error by remember(route) { mutableStateOf<String?>(null) }
    var opening by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(route, key, attempt) {
        val people = model.people() ?: return@LaunchedEffect
        try {
            val id = route.tmdbId ?: people.find(route.name, route.fromImdbId)
            person = people.person(id)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Couldn't load ${route.name}"
        }
    }

    /** A credit opens as a title through the add-ons, which know titles by their IMDb id. */
    fun openCredit(credit: Credit) {
        val people = model.people() ?: return
        opening = credit.key
        scope.launch {
            val imdb = runCatching { people.imdbId(credit) }.getOrNull()
            opening = null
            if (imdb == null) error = "TMDB has no IMDb id for ${credit.title}, so your add-ons can't find it."
            else open(Route.Title(Card(id = imdb, type = credit.type, name = credit.title, poster = credit.posterUrl, year = credit.year)))
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(person?.name ?: route.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { padding ->
        val p = person
        when {
            key == null -> Box(Modifier.padding(padding)) {
                EmptyState(Icons.Outlined.Person, route.name, "Actor pages come from TMDB. Add your TMDB key in Settings (the gear on Home) to see them.")
            }
            p == null && error != null -> Box(Modifier.padding(padding)) { ErrorState(error!!) { attempt++ } }
            p == null -> Box(Modifier.padding(padding)) { Loading() }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(130.dp),
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = BottomBarRoom),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(padding).fillMaxSize(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { Header(p, error) }
                if (p.knownFor.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Known for", style = MaterialTheme.typography.titleLarge)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(p.knownFor, key = { it.key }) { credit ->
                                    CreditPoster(credit, opening == credit.key, Modifier.width(128.dp)) { openCredit(credit) }
                                }
                            }
                        }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) { Text("Filmography", style = MaterialTheme.typography.titleLarge) }
                items(p.credits, key = { "all:" + it.key }) { credit ->
                    CreditPoster(credit, opening == credit.key) { openCredit(credit) }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("Details and photos from TMDB (themoviedb.org). This app isn't endorsed or certified by TMDB.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Header(person: Person, error: String?) {
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Artwork(person.photoUrl, Modifier.width(160.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)), person.name)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(person.name, style = MaterialTheme.typography.headlineMedium)
            val facts = listOfNotNull(
                person.knownForDepartment,
                person.birthday?.let { "Born $it" + (person.placeOfBirth?.let { place -> " in $place" } ?: "") },
                person.deathday?.let { "Died $it" },
            )
            facts.forEach { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            var expanded by remember { mutableStateOf(false) }
            person.biography?.let { bio ->
                Text(bio, maxLines = if (expanded) Int.MAX_VALUE else 8, overflow = TextOverflow.Ellipsis)
                if (!expanded && bio.length > 400) TextButton(onClick = { expanded = true }) { Text("More") }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun CreditPoster(credit: Credit, opening: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier = modifier.clickableRow(onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp))) {
            Artwork(credit.posterUrl, Modifier.fillMaxSize(), credit.title)
            if (opening) CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp))
        }
        Text(credit.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            listOfNotNull(credit.year, credit.character?.takeIf { it.isNotBlank() }).joinToString(" · "),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
