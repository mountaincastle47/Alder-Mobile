package dev.alder

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.alder.ui.AlderColors
import dev.alder.ui.AlderTheme
import dev.alder.ui.initAlderNetworkAndCache
import dev.alder.ui.setupEdgeToEdgeDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AddonsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupEdgeToEdgeDark()
        initAlderNetworkAndCache(this)
        if (Profiles.active(this)?.authKey == null) {
            finish()
            return
        }
        setContent {
            AlderTheme {
                AddonsScreen(onBack = ::finish)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddonsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val authKey = remember { Profiles.active(context)?.authKey }
    var addons by remember { mutableStateOf<List<Addon>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var removeTarget by remember { mutableStateOf<Addon?>(null) }

    fun reload() {
        val key = authKey ?: return
        loading = true
        error = null
        scope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { Stremio.addons(key, refresh = true) } }
            loading = false
            res.onSuccess { addons = it }.onFailure { error = it.message ?: context.getString(R.string.addons_load_failed) }
        }
    }

    fun persist(updated: List<Addon>) {
        val key = authKey ?: return
        val previous = addons
        addons = updated
        saving = true
        scope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { Stremio.setAddons(key, updated) } }
            saving = false
            res.onFailure {
                addons = previous
                Toast.makeText(context, context.getString(R.string.addons_save_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(Unit) { reload() }

    Scaffold(
        containerColor = AlderColors.Base,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.my_addons), style = MaterialTheme.typography.headlineSmall) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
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
        when {
            loading && addons.isEmpty() -> {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AlderColors.Tungsten)
                }
            }
            error != null && addons.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(error ?: "", color = AlderColors.Error)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = ::reload) { Text(stringResource(R.string.action_try_again)) }
                }
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize().padding(padding),
                ) {
                    item {
                        Text(
                            text = stringResource(R.string.addons_guidance_mobile),
                            style = MaterialTheme.typography.bodySmall,
                            color = AlderColors.TextSecondary,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    itemsIndexed(addons, key = { idx, a -> "${a.transportUrl}_$idx" }) { index, addon ->
                        Surface(
                            color = AlderColors.SurfaceElevated,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(0.5.dp, AlderColors.Outline, RoundedCornerShape(14.dp)),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = addon.name.ifBlank { addon.id },
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (addon.locked) {
                                            Spacer(Modifier.width(6.dp))
                                            Icon(
                                                Icons.Rounded.Lock,
                                                contentDescription = stringResource(R.string.addon_built_in),
                                                tint = AlderColors.TextTertiary,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                    val capabilities = buildList {
                                        if (addon.catalogs.isNotEmpty()) add(stringResource(R.string.addons_catalog_count, addon.catalogs.size))
                                        if (addon.providesStreams) add(stringResource(R.string.addons_streams_cap))
                                        if (addon.personal) add(stringResource(R.string.addons_personal_cap))
                                    }.joinToString(" · ")
                                    if (capabilities.isNotEmpty()) {
                                        Text(
                                            text = capabilities,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = AlderColors.TextSecondary,
                                        )
                                    }
                                }
                                if (addon.configureUrl != null) {
                                    IconButton(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(addon.configureUrl)))
                                            }
                                        },
                                    ) {
                                        Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.addons_configure), tint = AlderColors.TextSecondary)
                                    }
                                }
                                IconButton(
                                    enabled = index > 0 && !saving,
                                    onClick = {
                                        val mutable = addons.toMutableList()
                                        val moved = mutable.removeAt(index)
                                        mutable.add(index - 1, moved)
                                        persist(mutable)
                                    },
                                ) {
                                    Icon(
                                        Icons.Rounded.ArrowUpward,
                                        contentDescription = stringResource(R.string.addons_move_up),
                                        tint = if (index > 0) AlderColors.TextPrimary else AlderColors.TextTertiary,
                                    )
                                }
                                IconButton(
                                    enabled = index < addons.lastIndex && !saving,
                                    onClick = {
                                        val mutable = addons.toMutableList()
                                        val moved = mutable.removeAt(index)
                                        mutable.add(index + 1, moved)
                                        persist(mutable)
                                    },
                                ) {
                                    Icon(
                                        Icons.Rounded.ArrowDownward,
                                        contentDescription = stringResource(R.string.addons_move_down),
                                        tint = if (index < addons.lastIndex) AlderColors.TextPrimary else AlderColors.TextTertiary,
                                    )
                                }
                                if (!addon.locked) {
                                    IconButton(
                                        enabled = !saving,
                                        onClick = { removeTarget = addon },
                                    ) {
                                        Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.addons_remove_action), tint = AlderColors.Error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    removeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            containerColor = AlderColors.Surface,
            title = { Text(stringResource(R.string.addons_remove_title, target.name)) },
            text = { Text(stringResource(R.string.addons_remove_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        removeTarget = null
                        persist(addons.filterNot { it === target })
                    },
                ) { Text(stringResource(R.string.addons_remove_action), color = AlderColors.Error) }
            },
            dismissButton = {
                TextButton(onClick = { removeTarget = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

internal fun addonShortName(name: String) = name.substringBefore('|').substringBefore('(').trim()
    .replace(Regex("(?i)^OpenSubtitles v3$"), "OpenSubtitles")
    .replaceFirstChar { it.uppercase() }

internal fun addonRole(addon: Addon): String {
    val resources = addon.descriptor.optJSONObject("manifest")?.optJSONArray("resources")
    val names = (0 until (resources?.length() ?: 0)).map { resources?.opt(it) }.mapNotNull {
        when (it) { is String -> it; is org.json.JSONObject -> it.optString("name"); else -> null }
    }.toSet()
    return addonRole(addonShortName(addon.name), addon.id, names)
}

internal fun addonRole(name: String, id: String, names: Set<String>): String {
    if (name.startsWith("Local Files", true)) return "Files on this network"
    if (id.contains("watchly", true)) return "Recommendations · Top Picks on Home"
    if (id.contains("trakt", true)) return "Watch history to Trakt"
    if (name.equals("Cinemeta", true)) return "Titles and details"
    return listOfNotNull(
        "stream".takeIf { it in names }?.let { "Streams" },
        "subtitles".takeIf { it in names }?.let { "Subtitles" },
        "catalog".takeIf { it in names }?.let { "Catalogs" },
        "meta".takeIf { it in names }?.let { "Titles and details" },
    ).take(2).joinToString(" · ").ifEmpty { "Add-on" }
}

internal fun ordinal(n: Int) = listOf(
    "first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth"
).getOrNull(n - 1) ?: when {
    n % 100 in 11..13 -> "${n}th"
    n % 10 == 1 -> "${n}st"
    n % 10 == 2 -> "${n}nd"
    n % 10 == 3 -> "${n}rd"
    else -> "${n}th"
}
