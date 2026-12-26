package dev.alder.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import dev.alder.Settings
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.alder.Addon
import dev.alder.DetailsActivity
import dev.alder.Library
import dev.alder.Meta
import dev.alder.PlayerActivity
import dev.alder.Profiles
import dev.alder.ProfilesActivity
import dev.alder.R
import dev.alder.StreamsActivity
import dev.alder.Stremio
import dev.alder.episodeNumber
import dev.alder.homeRowName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private data class CatalogRowData(
    val title: String,
    val type: String,
    val items: List<Meta>,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    authKey: String,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val profile = remember { Profiles.active(context) }

    var selectedType by remember { mutableStateOf("all") } // "all", "movie", "series"
    var allLibraryItems by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var continueItems by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var catalogRows by remember { mutableStateOf<List<CatalogRowData>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var continueActionItem by remember { mutableStateOf<JSONObject?>(null) }

    LaunchedEffect(authKey, reloadTick) {
        loading = true
        error = null
        withContext(Dispatchers.IO) {
            suspend fun loadCatalogs(list: List<Addon>): List<CatalogRowData> {
                val cats = list.flatMap { it.catalogs }
                    .filter { it.type in listOf("movie", "series") }
                    .take(12)
                return coroutineScope {
                    cats.map { cat ->
                        async {
                            runCatching { cat.addon.catalog(cat) }.getOrNull()
                                ?.takeIf { it.isNotEmpty() }
                                ?.let { metas -> CatalogRowData(homeRowName(cat.name), cat.type, metas) }
                        }
                    }.awaitAll().filterNotNull()
                }
            }

            fun handleNoSession(err: Throwable?): Boolean {
                if (err is Stremio.ApiException && err.code == Stremio.NO_SESSION && profile != null) {
                    Profiles.markSignedOut(context, profile.id)
                    context.startActivity(
                        Intent(context, ProfilesActivity::class.java)
                            .putExtra("signIn", profile.id)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    )
                    return true
                }
                return false
            }

            val savedLib = Stremio.savedLibrary(authKey)
            if (savedLib != null) {
                val cw = Library.continueWatching(savedLib)
                withContext(Dispatchers.Main) {
                    allLibraryItems = savedLib
                    continueItems = cw
                }
            }

            val savedAddons = Stremio.savedAddons(authKey).orEmpty()
            var loadedAnyRows = false
            if (savedAddons.isNotEmpty()) {
                val catalogs = savedAddons.flatMap { it.catalogs }
                    .filter { it.type in listOf("movie", "series") }
                    .take(12)
                val cachedRows = catalogs.mapNotNull { cat ->
                    cat.addon.savedCatalog(cat)?.takeIf { it.isNotEmpty() }?.let { metas ->
                        CatalogRowData(homeRowName(cat.name), cat.type, metas)
                    }
                }
                if (cachedRows.isNotEmpty()) {
                    loadedAnyRows = true
                    withContext(Dispatchers.Main) {
                        catalogRows = cachedRows
                        loading = false
                    }
                }
            }

            // Run savedAddons catalogs, fresh library, and fresh addons in parallel so slow/blocked api.strem.io never blocks Home catalogs.
            coroutineScope {
                val savedCatalogsJob = if (savedAddons.isNotEmpty()) {
                    async { loadCatalogs(savedAddons) }
                } else null
                val libJob = async { runCatching { Stremio.library(authKey) } }
                val addonsJob = async { runCatching { Stremio.addons(authKey, refresh = true) } }

                if (savedCatalogsJob != null) {
                    val liveRows = savedCatalogsJob.await()
                    if (liveRows.isNotEmpty()) {
                        loadedAnyRows = true
                        withContext(Dispatchers.Main) {
                            catalogRows = liveRows
                            loading = false
                        }
                    }
                }

                val libResult = libJob.await()
                val addonsResult = addonsJob.await()

                val noSessionErr = listOfNotNull(libResult.exceptionOrNull(), addonsResult.exceptionOrNull())
                    .firstOrNull { it is Stremio.ApiException && it.code == Stremio.NO_SESSION }
                if (noSessionErr != null) {
                    withContext(Dispatchers.Main) {
                        loading = false
                        handleNoSession(noSessionErr)
                    }
                    return@coroutineScope
                }

                libResult.getOrNull()?.let { freshLib ->
                    val cw = Library.continueWatching(freshLib)
                    withContext(Dispatchers.Main) {
                        allLibraryItems = freshLib
                        continueItems = cw
                    }
                }

                addonsResult.getOrNull()?.let { freshAddons ->
                    if (freshAddons.isNotEmpty()) {
                        val freshRows = loadCatalogs(freshAddons)
                        if (freshRows.isNotEmpty()) {
                            loadedAnyRows = true
                            withContext(Dispatchers.Main) {
                                catalogRows = freshRows
                                loading = false
                            }
                        }
                    }
                }

                withContext(Dispatchers.Main) {
                    loading = false
                    if (!loadedAnyRows && catalogRows.isEmpty() && continueItems.isEmpty()) {
                        error = context.getString(R.string.home_connection_error)
                    }
                }
            }
        }
    }

    val filteredRows = remember(catalogRows, selectedType) {
        if (selectedType == "all") catalogRows
        else catalogRows.filter { it.type == selectedType }
    }
    val heroEnabled = Settings.heroEnabled(context)
    val heroItem = remember(filteredRows, heroEnabled) {
        if (heroEnabled) filteredRows.firstOrNull()?.items?.firstOrNull() else null
    }

    fun openDetails(id: String, type: String, name: String, poster: String?, background: String?) {
        context.startActivity(
            Intent(context, DetailsActivity::class.java)
                .putExtra("id", id)
                .putExtra("type", type)
                .putExtra("name", name)
                .putExtra("poster", poster)
                .putExtra("background", background)
        )
    }

    fun playContinueItem(item: JSONObject, pickSource: Boolean = false) {
        val id = item.optString("_id")
        val type = item.optString("type", "movie")
        val name = item.optString("name")
        val videoId = Library.savedVideoId(item)
        val resumeMs = Library.resumeAt(item, videoId)
        val target = if (pickSource) StreamsActivity::class.java else PlayerActivity::class.java
        context.startActivity(
            Intent(context, target)
                .putExtra("id", id)
                .putExtra("type", type)
                .putExtra("videoId", videoId)
                .putExtra("name", name)
                .putExtra("poster", item.optString("poster"))
                .putExtra("background", item.optString("background").ifEmpty { item.optString("poster") })
                .apply {
                    if (resumeMs > 0L) putExtra("resumeAt", resumeMs)
                    if (pickSource) putExtra("pick", true)
                }
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        modifier = Modifier.fillMaxSize(),
    ) {
        // Top Header + Type Chips
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    text = "Alder",
                    style = MaterialTheme.typography.headlineMedium,
                    color = AlderColors.Tungsten,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { reloadTick++ }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.action_refresh), tint = AlderColors.TextSecondary)
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(profile?.color ?: Profiles.COLORS[0]))
                        .clickable {
                            context.startActivity(Intent(context, ProfilesActivity::class.java).putExtra("pick", true))
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = profile?.name?.take(1)?.uppercase() ?: "A",
                        style = MaterialTheme.typography.titleSmall,
                        color = AlderColors.Base,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                listOf(
                    "all" to stringResource(R.string.filter_all),
                    "movie" to stringResource(R.string.filter_movies),
                    "series" to stringResource(R.string.filter_shows),
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = selectedType == key,
                        onClick = { selectedType = key },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AlderColors.Tungsten,
                            selectedLabelColor = AlderColors.Base,
                        ),
                    )
                }
            }
        }

        // Featured Hero Banner
        if (heroItem != null) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .aspectRatio(16f / 10f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(AlderColors.SurfaceElevated)
                        .clickable {
                            openDetails(heroItem.id, heroItem.type, heroItem.name, heroItem.poster, heroItem.background)
                        }
                        .border(0.5.dp, AlderColors.Outline, RoundedCornerShape(18.dp)),
                ) {
                    AsyncImage(
                        model = heroItem.background ?: heroItem.poster,
                        contentDescription = heroItem.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.25f to Color.Transparent,
                                    1f to AlderColors.Base.copy(alpha = 0.94f),
                                )
                            ),
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(16.dp),
                    ) {
                        Text(
                            text = heroItem.name,
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (heroItem.info.isNotBlank()) {
                            Text(
                                text = heroItem.info,
                                style = MaterialTheme.typography.bodySmall,
                                color = AlderColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    context.startActivity(
                                        Intent(context, PlayerActivity::class.java)
                                            .putExtra("id", heroItem.id)
                                            .putExtra("type", heroItem.type)
                                            .putExtra("videoId", heroItem.id)
                                            .putExtra("name", heroItem.name)
                                            .putExtra("poster", heroItem.poster)
                                            .putExtra("background", heroItem.background)
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AlderColors.Tungsten,
                                    contentColor = AlderColors.Base,
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.action_play))
                            }
                            OutlinedButton(
                                onClick = {
                                    openDetails(heroItem.id, heroItem.type, heroItem.name, heroItem.poster, heroItem.background)
                                },
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            ) {
                                Text(stringResource(R.string.action_details), color = AlderColors.TextPrimary)
                            }
                        }
                    }
                }
            }
        }

        // Continue Watching Carousel
        if (continueItems.isNotEmpty() && selectedType == "all") {
            item {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    Text(
                        text = stringResource(R.string.row_continue),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(continueItems, key = { it.optString("_id") }) { item ->
                            val state = item.optJSONObject("state")
                            val offset = state?.optLong("timeOffset") ?: 0L
                            val duration = state?.optLong("duration") ?: 0L
                            val fraction = if (duration > 0L) (offset.toFloat() / duration.toFloat()) else 0.1f
                            val vid = Library.savedVideoId(item)
                            val epLabel = dev.alder.episodeNumbers(vid)?.let { (s, e) -> episodeNumber(s, e) }
                            val itemId = item.optString("_id")
                            val itemType = item.optString("type", "movie")
                            val bg = item.optString("background").trim()
                            val rawPoster = item.optString("poster").trim().ifEmpty { null }
                            val showRatings = Settings.showPosterRatings(context)
                            val rpdbKey = Settings.rpdbKey(context)
                            val (resolvedPoster, fallbackPoster) = remember(itemId, itemType, rawPoster, showRatings, rpdbKey) {
                                dev.alder.Images.resolvePosterUrls(itemId, itemType, rawPoster, showRatings, rpdbKey)
                            }
                            ContinueWatchingCard(
                                title = item.optString("name"),
                                subtitle = epLabel ?: itemType.replaceFirstChar { it.uppercase() },
                                imageUrl = bg.ifEmpty { resolvedPoster },
                                fallbackImageUrl = if (bg.isNotEmpty()) resolvedPoster ?: fallbackPoster else fallbackPoster,
                                progressFraction = fraction,
                                onClick = { playContinueItem(item) },
                                onMoreClick = { continueActionItem = item },
                            )
                        }
                    }
                }
            }
        }

        if (loading && filteredRows.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AlderColors.Tungsten)
                }
            }
        } else if (error != null && filteredRows.isEmpty()) {
            item {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                ) {
                    Text(error ?: "", color = AlderColors.Error)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { reloadTick++ }) { Text(stringResource(R.string.action_try_again)) }
                }
            }
        } else {
            items(filteredRows, key = { "${it.type}:${it.title}" }) { row ->
                Column(modifier = Modifier.padding(top = 16.dp)) {
                    Text(
                        text = row.title,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(row.items, key = { "${row.title}:${it.id}" }) { meta ->
                            PosterCard(
                                title = meta.name,
                                posterUrl = meta.poster,
                                metaId = meta.id,
                                mediaType = meta.type,
                                modifier = Modifier.width(116.dp),
                                onClick = {
                                    openDetails(meta.id, meta.type, meta.name, meta.poster, meta.background)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    continueActionItem?.let { item ->
        ModalBottomSheet(
            onDismissRequest = { continueActionItem = null },
            containerColor = AlderColors.Surface,
        ) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                Text(
                    text = item.optString("name"),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.action_details)) },
                    leadingContent = { Icon(Icons.Rounded.Info, null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        continueActionItem = null
                        openDetails(
                            item.optString("_id"),
                            item.optString("type", "movie"),
                            item.optString("name"),
                            item.optString("poster"),
                            item.optString("background"),
                        )
                    },
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.action_choose_source)) },
                    leadingContent = { Icon(Icons.Rounded.Tune, null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        continueActionItem = null
                        playContinueItem(item, pickSource = true)
                    },
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.action_mark_watched)) },
                    leadingContent = { Icon(Icons.Rounded.CheckCircle, null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        continueActionItem = null
                        Library.markTitleWatched(item)
                        val dupes = Library.staleDuplicatesToClear(allLibraryItems, item)
                        val updatedById = (listOf(item) + dupes).associateBy { it.optString("_id") }
                        allLibraryItems = allLibraryItems.map { updatedById[it.optString("_id")] ?: it }
                        continueItems = Library.continueWatching(allLibraryItems)
                        scope.launch(Dispatchers.IO) { runCatching { Stremio.saveLibrary(authKey, listOf(item) + dupes) } }
                    },
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.action_remove_from_continue), color = AlderColors.Error) },
                    leadingContent = { Icon(Icons.Rounded.Delete, null, tint = AlderColors.Error) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        continueActionItem = null
                        val updated = Library.hideMatchingFromContinueWatching(allLibraryItems, item).map { it.first }
                        val updatedById = updated.associateBy { it.optString("_id") }
                        allLibraryItems = allLibraryItems.map { updatedById[it.optString("_id")] ?: it }
                        continueItems = Library.continueWatching(allLibraryItems)
                        scope.launch(Dispatchers.IO) { runCatching { Stremio.saveLibrary(authKey, updated) } }
                    },
                )
            }
        }
    }
}

@Composable
fun LibraryScreen(
    authKey: String,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var filterType by remember { mutableStateOf("all") }

    LaunchedEffect(authKey) {
        loading = true
        withContext(Dispatchers.IO) {
            Stremio.savedLibrary(authKey)?.let { saved ->
                val list = saved.filter { Library.inList(it) }
                withContext(Dispatchers.Main) {
                    items = list
                    loading = false
                }
            }
            runCatching { Stremio.library(authKey) }.onSuccess { fresh ->
                val list = fresh.filter { Library.inList(it) }
                withContext(Dispatchers.Main) {
                    items = list
                    loading = false
                }
            }.onFailure {
                withContext(Dispatchers.Main) { loading = false }
            }
        }
    }

    val filtered = remember(items, filterType) {
        when (filterType) {
            "movie" -> items.filter { it.optString("type") == "movie" }
            "series" -> items.filter { it.optString("type") == "series" }
            else -> items
        }.sortedByDescending { it.optString("_mtime") }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding(),
                start = 16.dp,
                end = 16.dp,
            ),
    ) {
        Text(stringResource(R.string.tab_my_list), style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "all" to stringResource(R.string.filter_all),
                "movie" to stringResource(R.string.filter_movies),
                "series" to stringResource(R.string.filter_shows),
            ).forEach { (key, label) ->
                FilterChip(
                    selected = filterType == key,
                    onClick = { filterType = key },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AlderColors.Tungsten,
                        selectedLabelColor = AlderColors.Base,
                    ),
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        when {
            loading && items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AlderColors.Tungsten)
                }
            }
            filtered.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.library_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AlderColors.TextSecondary,
                    )
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 108.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(filtered, key = { it.optString("_id") }) { item ->
                        val state = item.optJSONObject("state")
                        val watched = state?.optInt("timesWatched", 0)?.let { it > 0 } ?: false
                        PosterCard(
                            title = item.optString("name"),
                            posterUrl = item.optString("poster").ifEmpty { null },
                            metaId = item.optString("_id"),
                            mediaType = item.optString("type", "movie"),
                            watched = watched,
                            onClick = {
                                context.startActivity(
                                    Intent(context, DetailsActivity::class.java)
                                        .putExtra("id", item.optString("_id"))
                                        .putExtra("type", item.optString("type", "movie"))
                                        .putExtra("name", item.optString("name"))
                                        .putExtra("poster", item.optString("poster"))
                                        .putExtra("background", item.optString("background"))
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}
