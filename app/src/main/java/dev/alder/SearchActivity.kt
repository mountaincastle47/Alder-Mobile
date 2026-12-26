package dev.alder

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.alder.ui.AlderColors
import dev.alder.ui.AlderTheme
import dev.alder.ui.PosterCard
import dev.alder.ui.initAlderNetworkAndCache
import dev.alder.ui.setupEdgeToEdgeDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.text.Normalizer
import java.util.Locale

internal fun <T> rankSearchTitles(items: List<T>, query: String, rating: (T) -> Double? = { null }, title: (T) -> String): List<T> {
    fun words(s: String) = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
    val wanted = words(query)
    if (wanted.isEmpty()) return items
    val articles = setOf("the", "a", "an")
    return items.sortedWith(compareBy<T> { item ->
        val actual = words(title(item)).let { if (wanted.first() !in articles && it.firstOrNull() in articles) it.drop(1) else it }
        when {
            actual == wanted -> 0
            actual.take(wanted.size) == wanted -> 1
            wanted.all { it in actual } -> 2
            actual.joinToString(" ").contains(wanted.joinToString(" ")) -> 3
            else -> 4
        }
    }.thenByDescending { rating(it) ?: 0.0 })
}

internal fun searchRenderKey(sections: Map<String, List<String>>, query: String): String =
    query + "|" + sections.entries.joinToString("|") { (label, cards) -> label + ":" + cards.joinToString(",") }

internal fun <T> searchAnswersInAddonOrder(answers: Array<List<T>?>): List<T> = answers.filterNotNull().flatten()

class SearchActivity : AppCompatActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupEdgeToEdgeDark()
        initAlderNetworkAndCache(this)
        val authKey = Profiles.active(this)?.authKey ?: return finish()

        setContent {
            AlderTheme {
                Scaffold(
                    containerColor = AlderColors.Base,
                    topBar = {
                        TopAppBar(
                            title = { Text(stringResource(R.string.nav_search)) },
                            navigationIcon = {
                                IconButton(onClick = ::finish) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.key_back))
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = AlderColors.Base,
                                titleContentColor = AlderColors.TextPrimary,
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxSize().systemBarsPadding(),
                ) { padding ->
                    SearchScreen(authKey = authKey, contentPadding = padding)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    authKey: String,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val profileId = remember { Profiles.active(context)?.id.orEmpty() }
    val searchPrefs = remember { context.getSharedPreferences("search", Context.MODE_PRIVATE) }

    var query by rememberSaveable { mutableStateOf("") }
    var typeFilter by rememberSaveable { mutableStateOf("all") }
    var results by remember { mutableStateOf<List<Meta>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var recents by remember {
        mutableStateOf(
            runCatching {
                JSONArray(searchPrefs.getString("recent:$profileId", "[]")).strings()
            }.getOrDefault(emptyList())
        )
    }

    fun saveRecent(q: String) {
        val clean = q.trim()
        if (clean.length < 2) return
        val updated = (listOf(clean) + recents.filterNot { it.equals(clean, ignoreCase = true) }).take(8)
        recents = updated
        searchPrefs.edit().putString("recent:$profileId", JSONArray(updated).toString()).apply()
    }

    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                query = spoken
                saveRecent(spoken)
            }
        }
    }

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            results = emptyList()
            loading = false
            error = null
            return@LaunchedEffect
        }
        delay(350)
        loading = true
        error = null
        val res = withContext(Dispatchers.IO) {
            runCatching {
                val addons = Stremio.addons(authKey)
                val answers = coroutineScope {
                    addons.map { addon ->
                        async { runCatching { addon.search(q) }.getOrNull() }
                    }.awaitAll()
                }.toTypedArray()
                val combined = searchAnswersInAddonOrder(answers).distinctBy { it.id }
                rankSearchTitles(
                    items = combined,
                    query = q,
                    rating = { it.rating?.toDoubleOrNull() },
                    title = { it.name },
                )
            }
        }
        loading = false
        res.onSuccess { list ->
            results = list
        }.onFailure {
            error = it.message ?: "Search failed"
        }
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
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.search_placeholder)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = AlderColors.TextSecondary) },
            trailingIcon = {
                Row {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Clear, contentDescription = stringResource(R.string.search_clear), tint = AlderColors.TextSecondary)
                        }
                    } else {
                        IconButton(
                            onClick = {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                }
                                runCatching { voiceLauncher.launch(intent) }
                            },
                        ) {
                            Icon(Icons.Rounded.Mic, contentDescription = stringResource(R.string.search_voice), tint = AlderColors.Tungsten)
                        }
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = AlderColors.SurfaceElevated,
                unfocusedContainerColor = AlderColors.SurfaceElevated,
                focusedBorderColor = AlderColors.Tungsten,
                unfocusedBorderColor = AlderColors.Outline,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    saveRecent(query)
                    focusManager.clearFocus()
                },
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(14.dp))

        when {
            query.trim().length < 2 -> {
                if (recents.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.search_recent),
                        style = MaterialTheme.typography.titleSmall,
                        color = AlderColors.TextSecondary,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        recents.forEach { term ->
                            AssistChip(
                                onClick = { query = term },
                                label = { Text(term) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                            )
                        }
                    }
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.search_empty_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = AlderColors.TextTertiary,
                        )
                    }
                }
            }
            loading && results.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AlderColors.Tungsten)
                }
            }
            error != null && results.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(error ?: "", color = AlderColors.Error)
                }
            }
            results.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.search_no_results, query), color = AlderColors.TextSecondary)
                }
            }
            else -> {
                val filteredResults = remember(results, typeFilter) {
                    if (typeFilter == "all") results
                    else results.filter { it.type == typeFilter }
                }
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 12.dp),
                    ) {
                        listOf(
                            "all" to "${stringResource(R.string.filter_all)} (${results.size})",
                            "movie" to "${stringResource(R.string.filter_movies)} (${results.count { it.type == "movie" }})",
                            "series" to "${stringResource(R.string.filter_shows)} (${results.count { it.type == "series" }})",
                        ).forEach { (key, label) ->
                            FilterChip(
                                selected = typeFilter == key,
                                onClick = { typeFilter = key },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AlderColors.Tungsten,
                                    selectedLabelColor = AlderColors.Base,
                                ),
                            )
                        }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 108.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filteredResults, key = { "${it.type}:${it.id}" }) { item ->
                            PosterCard(
                                title = item.name,
                                posterUrl = item.poster,
                                metaId = item.id,
                                mediaType = item.type,
                                subtitle = item.year,
                                onClick = {
                                    saveRecent(query)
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
