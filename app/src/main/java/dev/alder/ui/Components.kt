package dev.alder.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import dev.alder.Images
import dev.alder.Languages
import dev.alder.Meta
import dev.alder.Qr
import dev.alder.R
import dev.alder.Settings
import dev.alder.Stream
import java.util.Locale

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val gb = bytes / 1_073_741_824.0
    return if (gb >= 1.0) String.format(Locale.US, "%.1f GB", gb)
    else String.format(Locale.US, "%.0f MB", bytes / 1_048_576.0)
}

fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    title: String,
    posterUrl: String?,
    modifier: Modifier = Modifier,
    progressFraction: Float? = null,
    watched: Boolean = false,
    newEpisodes: Int = 0,
    subtitle: String? = null,
    metaId: String? = null,
    mediaType: String = "movie",
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val showRatings = Settings.showPosterRatings(context)
    val apiKey = Settings.rpdbKey(context)
    val (primaryUrl, fallbackUrl) = remember(metaId, mediaType, posterUrl, showRatings, apiKey) {
        Images.resolvePosterUrls(
            id = metaId,
            type = mediaType,
            rawPoster = posterUrl,
            showRatings = showRatings,
            apiKey = apiKey,
        )
    }
    var useFallback by remember(primaryUrl, fallbackUrl) { mutableStateOf(false) }
    val activePosterUrl = if (useFallback && !fallbackUrl.isNullOrBlank()) fallbackUrl else primaryUrl

    Column(
        modifier = modifier
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(AlderColors.SurfaceElevated)
                .border(0.5.dp, AlderColors.Outline, RoundedCornerShape(12.dp)),
        ) {
            if (!activePosterUrl.isNullOrBlank()) {
                AsyncImage(
                    model = activePosterUrl,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    onError = {
                        if (!useFallback && !fallbackUrl.isNullOrBlank() && fallbackUrl != activePosterUrl) {
                            useFallback = true
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize().padding(8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodySmall,
                        color = AlderColors.TextSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (watched) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = AlderColors.Tungsten,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(18.dp)
                        .background(AlderColors.Base.copy(alpha = 0.7f), CircleShape),
                )
            } else if (newEpisodes > 0) {
                Surface(
                    color = AlderColors.Tungsten,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                ) {
                    Text(
                        text = "+$newEpisodes",
                        style = MaterialTheme.typography.labelSmall,
                        color = AlderColors.Base,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
            }

            if (progressFraction != null && progressFraction > 0.01f) {
                LinearProgressIndicator(
                    progress = { progressFraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.BottomCenter),
                    color = AlderColors.Tungsten,
                    trackColor = AlderColors.Base.copy(alpha = 0.65f),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = AlderColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = AlderColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContinueWatchingCard(
    title: String,
    subtitle: String?,
    imageUrl: String?,
    progressFraction: Float,
    modifier: Modifier = Modifier,
    fallbackImageUrl: String? = null,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
) {
    var useFallback by remember(imageUrl, fallbackImageUrl) { mutableStateOf(false) }
    val activeImageUrl = if (useFallback && !fallbackImageUrl.isNullOrBlank()) fallbackImageUrl else imageUrl

    Column(
        modifier = modifier
            .width(220.dp)
            .combinedClickable(onClick = onClick, onLongClick = onMoreClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(AlderColors.SurfaceElevated)
                .border(0.5.dp, AlderColors.Outline, RoundedCornerShape(12.dp)),
        ) {
            if (!activeImageUrl.isNullOrBlank()) {
                AsyncImage(
                    model = activeImageUrl,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    onError = {
                        if (!useFallback && !fallbackImageUrl.isNullOrBlank() && fallbackImageUrl != activeImageUrl) {
                            useFallback = true
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.4f to Color.Transparent,
                            1f to AlderColors.Base.copy(alpha = 0.85f),
                        )
                    ),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(AlderColors.Base.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = AlderColors.Tungsten,
                    modifier = Modifier.size(22.dp),
                )
            }
            IconButton(
                onClick = onMoreClick,
                modifier = Modifier.align(Alignment.TopEnd).size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.action_options),
                    tint = AlderColors.TextPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }
            LinearProgressIndicator(
                progress = { progressFraction.coerceIn(0.02f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .align(Alignment.BottomCenter),
                color = AlderColors.Tungsten,
                trackColor = AlderColors.Base.copy(alpha = 0.6f),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = AlderColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = AlderColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun RatingChip(source: String, score: String, modifier: Modifier = Modifier) {
    Surface(
        color = AlderColors.SurfaceElevated,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = null,
                tint = AlderColors.Tungsten,
                modifier = Modifier.size(13.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "$source $score",
                style = MaterialTheme.typography.labelMedium,
                color = AlderColors.TextPrimary,
            )
        }
    }
}

@Composable
fun QrCodeView(url: String, modifier: Modifier = Modifier) {
    val matrix = remember(url) { runCatching { Qr.encode(url) }.getOrNull() }
    if (matrix != null) {
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(14.dp),
            modifier = modifier,
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                val n = matrix.size
                val cell = size.width / n
                for (y in 0 until n) {
                    for (x in 0 until n) {
                        if (matrix[y][x]) {
                            drawRect(
                                color = Color(0xFF0E0C0A),
                                topLeft = Offset(x * cell, y * cell),
                                size = Size(cell + 0.5f, cell + 0.5f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PinEntryDialog(
    title: String,
    errorMessage: String? = null,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Boolean,
) {
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = AlderColors.Surface,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(24.dp),
            ) {
                Text(text = title, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                if (wrong || errorMessage != null) {
                    Text(
                        text = errorMessage ?: stringResource(R.string.pin_incorrect),
                        style = MaterialTheme.typography.bodySmall,
                        color = AlderColors.Error,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.pin_enter_digits),
                        style = MaterialTheme.typography.bodySmall,
                        color = AlderColors.TextSecondary,
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    repeat(4) { i ->
                        val filled = i < pin.length
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(if (filled) AlderColors.Tungsten else AlderColors.SurfaceHighlight)
                                .border(1.dp, if (filled) AlderColors.Tungsten else AlderColors.Outline, CircleShape),
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("", "0", "DEL"),
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            row.forEach { key ->
                                if (key.isEmpty()) {
                                    Spacer(Modifier.size(56.dp))
                                } else {
                                    Surface(
                                        shape = CircleShape,
                                        color = AlderColors.SurfaceElevated,
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                wrong = false
                                                if (key == "DEL") {
                                                    if (pin.isNotEmpty()) pin = pin.dropLast(1)
                                                } else if (pin.length < 4) {
                                                    val next = pin + key
                                                    pin = next
                                                    if (next.length == 4) {
                                                        if (!onSubmit(next)) {
                                                            wrong = true
                                                            pin = ""
                                                        }
                                                    }
                                                }
                                            },
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (key == "DEL") {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.Backspace,
                                                    contentDescription = stringResource(R.string.action_delete),
                                                    tint = AlderColors.TextSecondary,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            } else {
                                                Text(
                                                    text = key,
                                                    style = MaterialTheme.typography.titleLarge,
                                                    color = AlderColors.TextPrimary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel), color = AlderColors.TextSecondary)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreamPickerSheet(
    title: String,
    subtitle: String?,
    streams: List<Stream>,
    loading: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSelect: (Stream) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedLang by remember { mutableStateOf<String?>(null) }

    val availableLangs = remember(streams) {
        streams.flatMap { it.audioLanguages }.distinct().sortedBy { Languages.name(it) }
    }
    val filtered = remember(streams, selectedLang) {
        val lang = selectedLang
        if (lang == null) streams else streams.filter { lang in it.audioLanguages }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AlderColors.Surface,
        contentColor = AlderColors.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = AlderColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(12.dp))

            if (availableLangs.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 12.dp),
                ) {
                    item {
                        FilterChip(
                            selected = selectedLang == null,
                            onClick = { selectedLang = null },
                            label = { Text(stringResource(R.string.streams_all_count, streams.size)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AlderColors.Tungsten,
                                selectedLabelColor = AlderColors.Base,
                            ),
                        )
                    }
                    items(availableLangs) { code ->
                        FilterChip(
                            selected = selectedLang == code,
                            onClick = { selectedLang = if (selectedLang == code) null else code },
                            label = { Text(Languages.name(code)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AlderColors.Tungsten,
                                selectedLabelColor = AlderColors.Base,
                            ),
                        )
                    }
                }
            }

            when {
                loading && streams.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(200.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = AlderColors.Tungsten)
                            Spacer(Modifier.height(12.dp))
                            Text(stringResource(R.string.finding_sources), color = AlderColors.TextSecondary)
                        }
                    }
                }
                error != null && streams.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(error, color = AlderColors.Error, textAlign = TextAlign.Center)
                    }
                }
                filtered.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(stringResource(R.string.streams_none_matching), color = AlderColors.TextSecondary)
                    }
                }
                else -> {
                    if (loading) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            color = AlderColors.Tungsten,
                        )
                    }
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 16.dp),
                    ) {
                        items(filtered) { stream ->
                            StreamRowCard(stream = stream, onClick = { onSelect(stream) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamRowCard(stream: Stream, onClick: () -> Unit) {
    val qualityTag = when {
        stream.height >= 2160 -> "4K"
        stream.height > 0 -> "${stream.height}p"
        else -> "HD"
    }
    val badges = buildList {
        if (stream.dolbyVision) add("DV")
        else if (stream.hdr) add("HDR")
        if (stream.remux) add("REMUX")
        if (stream.trueHdAudio) add("TrueHD")
        if (stream.dtsHdAudio) add("DTS-HD")
        if (stream.torrent != null) {
            val seedCount = stream.seeders
            add(if (seedCount != null) stringResource(R.string.streams_p2p_seeds, seedCount) else "P2P")
        }
    }
    val sizeText = formatFileSize(stream.size)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = AlderColors.SurfaceElevated,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .border(0.5.dp, AlderColors.Outline, RoundedCornerShape(12.dp)),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                color = if (stream.height >= 2160) AlderColors.Tungsten else AlderColors.SurfaceHighlight,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.width(54.dp),
            ) {
                Text(
                    text = qualityTag,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (stream.height >= 2160) AlderColors.Base else AlderColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stream.label.ifBlank { stream.filename ?: "Stream" },
                    style = MaterialTheme.typography.titleSmall,
                    color = AlderColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val detail = stream.filename?.takeIf { it.isNotBlank() } ?: stream.description.replace("\n", " ")
                if (detail.isNotBlank()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = AlderColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (badges.isNotEmpty() || sizeText.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (sizeText.isNotEmpty()) {
                            Text(
                                text = sizeText,
                                style = MaterialTheme.typography.labelMedium,
                                color = AlderColors.Tungsten,
                            )
                        }
                        badges.forEach { badge ->
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelMedium,
                                color = AlderColors.TextTertiary,
                            )
                        }
                    }
                }
            }
        }
    }
}
