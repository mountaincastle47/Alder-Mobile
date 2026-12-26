package dev.alder

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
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
import dev.alder.ui.AlderColors
import dev.alder.ui.AlderTheme
import dev.alder.ui.PosterCard
import dev.alder.ui.RatingChip
import dev.alder.ui.StreamPickerSheet
import dev.alder.ui.initAlderNetworkAndCache
import dev.alder.ui.setupEdgeToEdgeDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class DetailsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupEdgeToEdgeDark()
        initAlderNetworkAndCache(this)

        val key = Profiles.active(this)?.authKey ?: return finish()
        val type = intent.getStringExtra("type") ?: "movie"
        val metaId = intent.getStringExtra("id") ?: return finish()
        val initialName = intent.getStringExtra("name") ?: ""
        val initialPoster = intent.getStringExtra("poster")
        val initialArt = intent.getStringExtra("background")

        setContent {
            AlderTheme {
                DetailsScreen(
                    authKey = key,
                    type = type,
                    metaId = metaId,
                    initialName = initialName,
                    initialPoster = initialPoster,
                    initialArt = initialArt,
                    onBack = ::finish,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailsScreen(
    authKey: String,
    type: String,
    metaId: String,
    initialName: String,
    initialPoster: String?,
    initialArt: String?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var meta by remember { mutableStateOf<Meta?>(null) }
    var libraryItem by remember { mutableStateOf<JSONObject?>(null) }
    var letterboxdRating by remember { mutableStateOf<String?>(null) }
    var cast by remember { mutableStateOf<List<CastMember>>(emptyList()) }
    var similar by remember { mutableStateOf<List<Meta>>(emptyList()) }
    var loadingMeta by remember { mutableStateOf(true) }
    var expandSynopsis by remember { mutableStateOf(false) }
    var selectedSeason by remember { mutableIntStateOf(1) }

    // Stream picker bottom sheet state
    var streamPickerTarget by remember { mutableStateOf<Pair<String, String?>?>(null) } // (videoId, episodeLabel)
    var streams by remember { mutableStateOf<List<Stream>>(emptyList()) }
    var loadingStreams by remember { mutableStateOf(false) }
    var streamsError by remember { mutableStateOf<String?>(null) }

    // Filmography bottom sheet state
    var selectedCast by remember { mutableStateOf<CastMember?>(null) }
    var filmography by remember { mutableStateOf<List<Meta>>(emptyList()) }
    var loadingFilmography by remember { mutableStateOf(false) }

    LaunchedEffect(metaId) {
        loadingMeta = true
        withContext(Dispatchers.IO) {
            val addons = runCatching { Stremio.savedAddons(authKey) ?: Stremio.addons(authKey) }.getOrDefault(emptyList())
            val metaAddons = addons.filter { it.serves("meta", type, metaId) }
            val loadedMeta = metaAddons.firstNotNullOfOrNull { runCatching { it.savedMeta(type, metaId) }.getOrNull() }
                ?: metaAddons.firstNotNullOfOrNull { runCatching { it.meta(type, metaId) }.getOrNull() }
            val lib = runCatching {
                Stremio.library(authKey, listOf(metaId)).firstOrNull()
                    ?: Stremio.savedLibrary(authKey)?.firstOrNull { it.optString("_id") == metaId }
            }.getOrNull()

            withContext(Dispatchers.Main) {
                meta = loadedMeta
                libraryItem = lib
                loadingMeta = false
                if (loadedMeta != null) {
                    val videos = loadedMeta.videos
                    val savedVid = lib?.let { Library.savedVideoId(it) }
                    val savedSeason = videos.firstOrNull { it.id == savedVid }?.season
                    val firstRegular = videos.firstOrNull { it.season > 0 }?.season ?: videos.firstOrNull()?.season ?: 1
                    selectedSeason = savedSeason ?: firstRegular
                }
            }

            if (loadedMeta != null && loadedMeta.castMembers.isNotEmpty()) {
                withContext(Dispatchers.Main) { cast = loadedMeta.castMembers }
            }
            if (metaId.startsWith("tt")) {
                val tmdbCast = runCatching { Tmdb.cast(metaId, type) }.getOrDefault(emptyList())
                if (tmdbCast.isNotEmpty()) {
                    withContext(Dispatchers.Main) { cast = tmdbCast }
                }
                val sim = runCatching { Tmdb.similar(metaId, type) }.getOrDefault(emptyList())
                if (sim.isNotEmpty()) {
                    withContext(Dispatchers.Main) { similar = sim }
                }
                if (Settings.wantsLetterboxd(context, type, metaId)) {
                    val lb = runCatching { letterboxd(metaId, Settings.mdblistKey(context), fresh = true) }.getOrNull()
                    if (lb != null) withContext(Dispatchers.Main) { letterboxdRating = lb }
                }
            }
        }
    }

    fun openPlayer(videoId: String, episodeLabel: String?, resumeMs: Long, pickSource: Boolean = false, sourcesJson: String? = null) {
        val m = meta
        val title = m?.name ?: initialName
        val intent = Intent(context, if (pickSource) StreamsActivity::class.java else PlayerActivity::class.java).apply {
            putExtra("id", metaId)
            putExtra("type", type)
            putExtra("videoId", videoId)
            putExtra("name", title)
            putExtra("poster", m?.poster ?: initialPoster)
            putExtra("background", m?.background ?: initialArt)
            putExtra("logo", m?.logo)
            if (episodeLabel != null) putExtra("episode", episodeLabel)
            if (resumeMs > 0L) putExtra("resumeAt", resumeMs)
            if (pickSource) putExtra("pick", true)
            if (sourcesJson != null) putExtra("sources", sourcesJson)
            m?.videos?.let { vids ->
                if (vids.isNotEmpty()) {
                    val arr = JSONArray(vids.map { v ->
                        JSONObject().put("id", v.id).put("title", v.title).put("season", v.season)
                            .put("episode", v.episode).put("thumbnail", v.thumbnail ?: "")
                            .put("released", v.released ?: "")
                    })
                    putExtra("videos", arr.toString())
                }
            }
        }
        context.startActivity(intent)
    }

    fun openSourceSheet(videoId: String, episodeLabel: String?) {
        streamPickerTarget = videoId to episodeLabel
        streams = emptyList()
        streamsError = null
        loadingStreams = true
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val own = Stremio.addons(authKey)
                    val lent = Profiles.streamLenders(context).flatMap { Stremio.addons(it.authKey) }
                    val addons = StreamsResolver.mergeStreamAddons(own, lent, type, videoId)
                    val tv = Device.of(context)
                    val found = addons.flatMap { addon ->
                        runCatching { addon.streams(type, videoId, supportsTorrentPlayback).playable }.getOrDefault(emptyList())
                    }.filter { it.isVideo && it.playableOn(tv) }
                    StreamsResolver.rank(context, found, videoId, metaId, titleName = meta?.name ?: initialName)
                }
            }
            loadingStreams = false
            res.onSuccess { list ->
                streams = list
                if (list.isEmpty()) streamsError = context.getString(R.string.streams_none_playable)
            }.onFailure {
                streamsError = failureReason(it)
            }
        }
    }

    val m = meta
    val title = m?.name ?: initialName
    val backdropUrl = m?.background ?: initialArt ?: m?.poster ?: initialPoster
    val posterUrl = m?.poster ?: initialPoster
    val inList = Library.inList(libraryItem)
    val videos = m?.videos.orEmpty()

    val primaryVideo = remember(m, libraryItem) {
        if (videos.isEmpty()) null
        else {
            val savedId = libraryItem?.let { Library.savedVideoId(it) }
            videos.firstOrNull { it.id == savedId } ?: videos.firstOrNull { it.season > 0 } ?: videos.firstOrNull()
        }
    }
    val primaryVideoId = primaryVideo?.id ?: metaId
    val resumeMs = remember(libraryItem, primaryVideoId) {
        libraryItem?.let { Library.resumeAt(it, primaryVideoId) } ?: 0L
    }
    val primaryEpisodeLabel = primaryVideo?.let { v ->
        listOfNotNull(episodeNumber(v.season, v.episode), v.title.takeIf { it.isNotBlank() }).joinToString(" · ")
    }

    val seasons = remember(videos) {
        videos.map { it.season }.distinct().sortedWith(compareBy { if (it == 0) Int.MAX_VALUE else it })
    }
    var episodeQuery by rememberSaveable { mutableStateOf("") }
    val seasonVideos = remember(videos, selectedSeason, episodeQuery) {
        val q = episodeQuery.trim().lowercase()
        if (q.isEmpty()) videos.filter { it.season == selectedSeason }
        else videos.filter {
            it.title.lowercase().contains(q) ||
                "s${it.season}e${it.episode}".contains(q) ||
                "e${it.episode}".contains(q) ||
                it.episode.toString() == q
        }
    }
    val blurThumbnails = remember { Settings.blurThumbnails(context) }
    val watchedIds = remember(libraryItem, videos) { Library.watched(libraryItem, videos) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AlderColors.Base)
            .navigationBarsPadding(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            // Backdrop Hero Header
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp),
                ) {
                    if (!backdropUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = backdropUrl,
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to AlderColors.Base.copy(alpha = 0.45f),
                                    0.45f to Color.Transparent,
                                    0.85f to AlderColors.Base.copy(alpha = 0.9f),
                                    1f to AlderColors.Base,
                                )
                            ),
                    )
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .statusBarsPadding()
                            .padding(12.dp)
                            .clip(CircleShape)
                            .background(AlderColors.Base.copy(alpha = 0.55f)),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.key_back), tint = AlderColors.TextPrimary)
                    }

                    Row(
                        verticalAlignment = Alignment.Bottom,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        if (!posterUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = posterUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .width(104.dp)
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(0.5.dp, AlderColors.Outline, RoundedCornerShape(10.dp)),
                            )
                            Spacer(Modifier.width(14.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.headlineMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (m != null && m.info.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = m.info,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AlderColors.TextSecondary,
                                    maxLines = 2,
                                )
                            }
                            val ratings = shownRatings(Settings.ratings(context), m?.rating, letterboxdRating)
                            if (ratings.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ratings.forEach { (src, score) -> RatingChip(src, score) }
                                }
                            }
                        }
                    }
                }
            }

            // Action Buttons
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Button(
                            onClick = { openPlayer(primaryVideoId, primaryEpisodeLabel, resumeMs) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AlderColors.Tungsten,
                                contentColor = AlderColors.Base,
                            ),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (resumeMs > 0L) stringResource(R.string.action_resume) else stringResource(R.string.action_play),
                                maxLines = 1,
                            )
                        }
                        OutlinedButton(
                            onClick = { openSourceSheet(primaryVideoId, primaryEpisodeLabel) },
                            modifier = Modifier.height(48.dp),
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.details_sources), maxLines = 1)
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                val current = libraryItem ?: Library.newItem(metaId, type, title, posterUrl)
                                val nextInList = !Library.inList(current)
                                Library.setInList(current, nextInList)
                                libraryItem = JSONObject(current.toString())
                                scope.launch(Dispatchers.IO) {
                                    runCatching { Stremio.saveLibrary(authKey, listOf(current)) }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = if (inList) Icons.Rounded.Check else Icons.Rounded.Add,
                                contentDescription = null,
                                tint = if (inList) AlderColors.Tungsten else AlderColors.TextPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (inList) stringResource(R.string.details_in_list) else stringResource(R.string.details_add_list),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (resumeMs > 0L) {
                            OutlinedButton(
                                onClick = { openPlayer(primaryVideoId, primaryEpisodeLabel, 0L) },
                            ) {
                                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.action_start_over), maxLines = 1)
                            }
                        }

                        val currentLib = libraryItem
                        if (resumeMs > 0L || (currentLib != null && Library.nextEpisodePending(currentLib))) {
                            OutlinedButton(
                                onClick = {
                                    val target = libraryItem ?: return@OutlinedButton
                                    val clone = JSONObject(target.toString()).also { Library.hideFromContinueWatching(it) }
                                    libraryItem = clone
                                    scope.launch(Dispatchers.IO) {
                                        val all = Stremio.savedLibrary(authKey).orEmpty()
                                        val updated = Library.hideMatchingFromContinueWatching(all, target).map { it.first }
                                        runCatching { Stremio.saveLibrary(authKey, updated) }
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.action_remove_from_continue), maxLines = 1)
                            }
                        }

                        val trailerStream = m?.trailerStreams?.firstOrNull()
                        val trailerYt = m?.trailerYtId
                        if (trailerStream != null || trailerYt != null) {
                            OutlinedButton(
                                onClick = {
                                    if (trailerStream != null) {
                                        val arr = JSONArray(listOf(trailerStream.toJson())).toString()
                                        context.startActivity(
                                            Intent(context, PlayerActivity::class.java)
                                                .putExtra("id", metaId)
                                                .putExtra("type", type)
                                                .putExtra("videoId", metaId)
                                                .putExtra("name", "$title — ${context.getString(R.string.action_trailer)}")
                                                .putExtra("trailer", true)
                                                .putExtra("sources", arr)
                                        )
                                    } else if (trailerYt != null) {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$trailerYt")))
                                        }
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.Movie, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.action_trailer), maxLines = 1)
                            }
                        }
                    }

                    if (loadingMeta && m == null) {
                        Spacer(Modifier.height(16.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = AlderColors.Tungsten)
                    }

                    val desc = m?.description
                    if (!desc.isNullOrBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = AlderColors.TextSecondary,
                            maxLines = if (expandSynopsis) Int.MAX_VALUE else 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { expandSynopsis = !expandSynopsis },
                        )
                    }
                }
            }

            // Seasons & Episodes
            if (seasons.isNotEmpty()) {
                item {
                    Column(modifier = Modifier.padding(top = 8.dp)) {
                        Text(
                            text = stringResource(R.string.action_episodes),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(seasons) { s ->
                                FilterChip(
                                    selected = s == selectedSeason,
                                    onClick = { selectedSeason = s },
                                    label = {
                                        Text(
                                            if (s == 0) stringResource(R.string.season_specials)
                                            else stringResource(R.string.season_number, s)
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AlderColors.Tungsten,
                                        selectedLabelColor = AlderColors.Base,
                                    ),
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = episodeQuery,
                            onValueChange = { episodeQuery = it },
                            placeholder = { Text("Search episodes…") },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = AlderColors.TextSecondary) },
                            trailingIcon = {
                                if (episodeQuery.isNotEmpty()) {
                                    IconButton(onClick = { episodeQuery = "" }) {
                                        Icon(Icons.Rounded.Clear, contentDescription = null, tint = AlderColors.TextSecondary)
                                    }
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AlderColors.Tungsten,
                                unfocusedBorderColor = AlderColors.Outline,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                }

                items(seasonVideos, key = { it.id }) { ep ->
                    val watched = ep.id in watchedIds
                    val epResume = libraryItem?.let { Library.resumeAt(it, ep.id) } ?: 0L
                    val epLabel = listOfNotNull(episodeNumber(ep.season, ep.episode), ep.title.takeIf { it.isNotBlank() }).joinToString(" · ")
                    Surface(
                        color = AlderColors.SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { openPlayer(ep.id, epLabel, epResume) }
                            .border(0.5.dp, AlderColors.Outline, RoundedCornerShape(12.dp)),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(120.dp)
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(AlderColors.SurfaceHighlight),
                            ) {
                                val thumb = ep.thumbnail ?: backdropUrl
                                if (!thumb.isNullOrBlank()) {
                                    AsyncImage(
                                        model = thumb,
                                        contentDescription = ep.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(if (blurThumbnails && !watched) Modifier.blur(12.dp) else Modifier),
                                    )
                                }
                                if (watched) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = stringResource(R.string.card_watched),
                                        tint = AlderColors.Tungsten,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(16.dp)
                                            .background(AlderColors.Base.copy(alpha = 0.7f), CircleShape),
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${ep.episode}. ${ep.title.ifBlank { "Episode ${ep.episode}" }}",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                episodeDate(ep.released)?.let { date ->
                                    Text(
                                        text = date,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AlderColors.TextTertiary,
                                    )
                                }
                                if (!ep.overview.isNullOrBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = ep.overview,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AlderColors.TextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            IconButton(onClick = { openSourceSheet(ep.id, epLabel) }) {
                                Icon(Icons.Rounded.Tune, contentDescription = stringResource(R.string.details_sources), tint = AlderColors.TextSecondary)
                            }
                        }
                    }
                }
            }

            // Cast
            if (cast.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.details_cast_crew),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(cast.take(15)) { member ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(84.dp)
                                    .clickable {
                                        selectedCast = member
                                        filmography = emptyList()
                                        loadingFilmography = true
                                        scope.launch {
                                            val credits = withContext(Dispatchers.IO) {
                                                val titles = Tmdb.personCredits(member.tmdbId, member.name, member.isDirector)
                                                if (titles.isEmpty()) emptyList()
                                                else {
                                                    val addons = Stremio.addons(authKey)
                                                    addons.firstNotNullOfOrNull { a ->
                                                        runCatching { a.search(member.name) }.getOrNull()?.takeIf { it.isNotEmpty() }
                                                            ?.filter { it.name.lowercase() in titles }
                                                    }.orEmpty()
                                                }
                                            }
                                            loadingFilmography = false
                                            filmography = credits
                                        }
                                    }
                                    .padding(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(AlderColors.SurfaceElevated),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (!member.photo.isNullOrBlank()) {
                                        AsyncImage(
                                            model = member.photo,
                                            contentDescription = member.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Text(
                                            text = member.initials,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = AlderColors.Tungsten,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = member.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!member.character.isNullOrBlank()) {
                                    Text(
                                        text = member.character,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AlderColors.TextTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Similar Titles
            if (similar.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.details_more_like_this),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(similar, key = { it.id }) { item ->
                            PosterCard(
                                title = item.name,
                                posterUrl = item.poster,
                                metaId = item.id,
                                mediaType = item.type,
                                modifier = Modifier.width(114.dp),
                                onClick = {
                                    context.startActivity(
                                        Intent(context, DetailsActivity::class.java)
                                            .putExtra("id", item.id)
                                            .putExtra("type", item.type)
                                            .putExtra("name", item.name)
                                            .putExtra("poster", item.poster)
                                            .putExtra("background", item.background)
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    streamPickerTarget?.let { (videoId, epLabel) ->
        StreamPickerSheet(
            title = title,
            subtitle = epLabel,
            streams = streams,
            loading = loadingStreams,
            error = streamsError,
            onDismiss = { streamPickerTarget = null },
            onSelect = { selected ->
                val prefs = context.getSharedPreferences("sources", Context.MODE_PRIVATE).edit()
                selected.filename?.let { prefs.putString("file:$videoId", it) }
                if (selected.bingeGroup != null) prefs.putString("binge:$metaId", selected.bingeGroup)
                prefs.apply()

                val ordered = listOf(selected) + streams.filter { it !== selected }
                val sourcesJson = JSONArray(ordered.take(10).map { it.toJson() }).toString()
                val epResume = libraryItem?.let { Library.resumeAt(it, videoId) } ?: 0L
                streamPickerTarget = null
                openPlayer(videoId, epLabel, epResume, pickSource = false, sourcesJson = sourcesJson)
            },
        )
    }

    selectedCast?.let { member ->
        ModalBottomSheet(
            onDismissRequest = { selectedCast = null },
            containerColor = AlderColors.Surface,
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 28.dp)) {
                Text(member.name, style = MaterialTheme.typography.headlineSmall)
                if (!member.character.isNullOrBlank()) {
                    Text(member.character, style = MaterialTheme.typography.bodySmall, color = AlderColors.TextSecondary)
                }
                Spacer(Modifier.height(14.dp))
                when {
                    loadingFilmography -> {
                        Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = AlderColors.Tungsten)
                        }
                    }
                    filmography.isEmpty() -> {
                        Text(stringResource(R.string.details_no_cast_titles), color = AlderColors.TextSecondary)
                    }
                    else -> {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(filmography, key = { it.id }) { item ->
                                PosterCard(
                                    title = item.name,
                                    posterUrl = item.poster,
                                    metaId = item.id,
                                    mediaType = item.type,
                                    modifier = Modifier.width(110.dp),
                                    onClick = {
                                        selectedCast = null
                                        context.startActivity(
                                            Intent(context, DetailsActivity::class.java)
                                                .putExtra("id", item.id)
                                                .putExtra("type", item.type)
                                                .putExtra("name", item.name)
                                                .putExtra("poster", item.poster)
                                                .putExtra("background", item.background)
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
