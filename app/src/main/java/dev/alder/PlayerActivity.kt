package dev.alder

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import dev.alder.ui.AlderColors
import dev.alder.ui.AlderTheme
import dev.alder.ui.formatDurationMs
import dev.alder.ui.initAlderNetworkAndCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

@OptIn(UnstableApi::class)
internal class MobileOffsettableTextRenderer(
    private val delegate: androidx.media3.exoplayer.text.TextRenderer,
) : androidx.media3.exoplayer.Renderer by delegate, androidx.media3.exoplayer.RendererCapabilities by delegate {
    @Volatile
    var offsetUs: Long = 0L

    override fun getName(): String = delegate.name
    override fun getTrackType(): Int = delegate.trackType
    override fun getCapabilities(): androidx.media3.exoplayer.RendererCapabilities = this

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        delegate.render(maxOf(0L, positionUs - offsetUs), elapsedRealtimeUs)
    }

    override fun resetPosition(positionUs: Long, join: Boolean) {
        delegate.resetPosition(maxOf(0L, positionUs - offsetUs), join)
    }
}

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {
    private lateinit var player: ExoPlayer
    private lateinit var trackSelector: DefaultTrackSelector
    private var dialogueAudioProcessor: DialogueAudioProcessor? = null
    private var speechVadProcessor: SpeechVadAudioProcessor? = null
    private var textRenderer: MobileOffsettableTextRenderer? = null
    private val liveAutoSyncer = LiveSubtitleAutoSyncer()
    @Volatile
    private var lastKnownPosMs: Long = 0L
    @Volatile private var vadAnchorPosMs: Long = -1L
    @Volatile private var vadLastElapsedMs: Long = -1L
    private var activeEmbCueStartMs: Long = -1L
    private var activeEmbCueText: String = ""
    private val triedAnchorIds = HashSet<String>()
    private var currentAnchorId: String? = null
    private var anchorAttachedAtMs: Long = 0L
    private var extShownSinceAnchor: Int = 0
    private var lastExtShownText: String = ""
    private var openedSource: Opened? = null
    private var resolverCancel: Cancellable? = null
    private val checkpoint = PlaybackCheckpoint()

    private var authKey: String? = null
    private var metaId: String = ""
    private var type: String = "movie"
    private var videoId: String = ""
    private var titleName: String = ""
    private var episodeLabelState by mutableStateOf<String?>(null)
    private var isTrailer: Boolean = false
    private var libraryItem: JSONObject? = null
    private var videos: List<Video> = emptyList()

    private val sourcesQueue = mutableListOf<PlaybackSource>()
    private var sourceIndex = 0
    private var currentStream: Stream? = null
    private var resumePositionMs = 0L
    private var finishedSaved = false
    private var initialReadyHandled = false
    private var userPaused = false
    private var activityPaused = false
    private var pendingPlayOnResume = false
    private var isBingeEpisode = false
    private var lastSkip85TapAt = 0L

    private var isPlayingState by mutableStateOf(false)
    private var playWhenReadyState by mutableStateOf(true)
    private var isBufferingState by mutableStateOf(true)
    private var introDbResolved by mutableStateOf(false)
    private var manualSeekNonce by mutableStateOf(0)
    private var suppressNextSeekReset = false
    private var hardwareVolumeLevel by mutableStateOf<Float?>(null)
    private var hardwareVolumeMuted by mutableStateOf(false)
    private var hardwareVolumeTick by mutableStateOf(0)
    private var durationState by mutableLongStateOf(0L)
    private var positionState by mutableLongStateOf(0L)
    private var statusMessageState by mutableStateOf("")
    private var errorMessageState by mutableStateOf<String?>(null)
    private var inPipModeState by mutableStateOf(false)
    private var pictureFitState by mutableStateOf("fit")
    private var timelineMarkersState by mutableStateOf<List<Marker>>(emptyList())
    private var addonSubtitlesState by mutableStateOf<List<Subtitle>>(emptyList())
    private var selectedAddonSubtitleState by mutableStateOf<Subtitle?>(null)
    private var selectedSubLangCodeState by mutableStateOf<String?>(null)
    private var subPickerStatusState by mutableStateOf("")
    private var subPickerBusyState by mutableStateOf(false)
    private var subDelayMsState by mutableLongStateOf(0L)
    private var subAutoSyncStatusState by mutableStateOf("")
    private var triedSubUrlsState by mutableStateOf<Set<String>>(emptySet())
    private var externalSubActiveState by mutableStateOf(false)
    private var externalSubLinesState by mutableStateOf<List<String>>(emptyList())
    private var autoAppliedTitleSub = false
    private val rebufferTimestamps = mutableListOf<Long>()
    private var currentTracksState by mutableStateOf(Tracks.EMPTY)
    private var currentMediaSourceFactory: DefaultMediaSourceFactory? = null

    private val subtitleFileLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        Screen.pool.execute {
            val loadedSub = runCatching {
                val displayName = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: uri.lastPathSegment ?: "subtitle.srt"
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
                val outDir = java.io.File(cacheDir, "local_subs").apply { mkdirs() }
                val unpacked = runCatching { SubtitleFiles.unpack(bytes) }.getOrDefault(bytes)
                val lower = displayName.lowercase(java.util.Locale.ROOT)
                val looksLikeSmi = lower.endsWith(".smi") || lower.endsWith(".sami")
                val prefLang = Settings.subtitleLanguages(this).firstOrNull()
                val textContent = if (looksLikeSmi) {
                    SmiConverter.toSrt(SubtitleDecoder.decode(unpacked, prefLang))
                } else {
                    SubtitleDecoder.decode(unpacked, prefLang)
                }
                if (textContent.isBlank()) return@runCatching null
                val outFile = if (looksLikeSmi) {
                    java.io.File(outDir, "local_sub.srt").apply { writeText(textContent, Charsets.UTF_8) }
                } else {
                    val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    java.io.File(outDir, safeName).apply { writeText(textContent, Charsets.UTF_8) }
                }
                Subtitle(Uri.fromFile(outFile).toString(), "und", displayName) to textContent
            }.getOrNull()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (loadedSub == null) {
                    Toast.makeText(this, getString(R.string.player_load_subtitle_failed), Toast.LENGTH_SHORT).show()
                } else {
                    val (subObj, subText) = loadedSub
                    if (addonSubtitlesState.none { it.url == subObj.url }) {
                        addonSubtitlesState = listOf(subObj) + addonSubtitlesState
                    }
                    activateExternalSubtitle(subObj, subText)
                }
            }
        }
    }

    private val externalPlayerLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val (pos, dur) = ExternalPlayer.result(res.data)
        val key = authKey
        if (!isTrailer && key != null && dur > 0L) {
            checkpoint.commitExternal(true) {
                val item = libraryItem ?: Library.newItem(metaId, type, titleName, intent.getStringExtra("poster"))
                val snapshot = JSONObject(item.toString())
                if (pos >= dur * 0.9) {
                    Library.record(snapshot, videoId, dur, dur, 0L)
                    Library.stopped(snapshot, nextEpisode(onlyAired = false)?.id)
                } else {
                    Library.record(snapshot, videoId, pos, dur, 0L)
                }
                libraryItem = snapshot
                Screen.pool.execute { runCatching { Stremio.saveLibrary(key, listOf(snapshot)) } }
            }
        }
        finish()
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == android.view.KeyEvent.KEYCODE_VOLUME_MUTE
        ) {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (!am.isVolumeFixed) {
                val dir = when (keyCode) {
                    android.view.KeyEvent.KEYCODE_VOLUME_UP -> AudioManager.ADJUST_RAISE
                    android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> AudioManager.ADJUST_LOWER
                    else -> AudioManager.ADJUST_TOGGLE_MUTE
                }
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0)
                val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val muted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                    am.isStreamMute(AudioManager.STREAM_MUSIC) || cur == 0
                } else {
                    cur == 0
                }
                hardwareVolumeLevel = cur.toFloat() / max.toFloat()
                hardwareVolumeMuted = muted
                hardwareVolumeTick++
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initAlderNetworkAndCache(this)
        hideSystemBars()

        authKey = Profiles.active(this)?.authKey
        metaId = intent.getStringExtra("id") ?: ""
        type = intent.getStringExtra("type") ?: "movie"
        videoId = intent.getStringExtra("videoId") ?: metaId
        titleName = intent.getStringExtra("name") ?: ""
        isTrailer = intent.getBooleanExtra("trailer", false)
        isBingeEpisode = intent.getBooleanExtra("binge", false)
        resumePositionMs = intent.getLongExtra("resumeAt", 0L)
        pictureFitState = Settings.pictureFit(this)

        videos = intent.getStringExtra("videos")?.let { raw ->
            runCatching {
                JSONArray(raw).objects().map { o ->
                    Video(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        season = o.optInt("season"),
                        episode = o.optInt("episode"),
                        thumbnail = o.optString("thumbnail").ifEmpty { null },
                        overview = null,
                        released = o.optString("released").ifEmpty { null },
                    )
                }
            }.getOrDefault(emptyList())
        } ?: emptyList()
        episodeLabelState = buildEpisodeLabel(videoId, videos, intent.getStringExtra("episode"))

        setupExoPlayer()
        loadInitialSources()
        loadLibraryAndSegments()

        setContent {
            AlderTheme(maxScalePercent = 150) {
                PlayerScreen()
            }
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun setupExoPlayer() {
        val rememberedSub = Settings.titleSubLang(this@PlayerActivity, metaId)
        val subsDisabled = rememberedSub == "off" || !Settings.subtitles(this@PlayerActivity)
        val prefSubList = if (subsDisabled) emptyList() else buildList {
            if (!rememberedSub.isNullOrBlank()) add(rememberedSub)
            addAll(Settings.subtitleLanguages(this@PlayerActivity))
        }.distinct()
        trackSelector = DefaultTrackSelector(this).apply {
            parameters = buildUponParameters()
                .setPreferredAudioLanguage(Settings.preferredAudio(this@PlayerActivity, metaId))
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subsDisabled)
                .setPreferredTextLanguages(*prefSubList.toTypedArray())
                .build()
        }

        val processor = DialogueAudioProcessor().apply {
            enabled = Settings.clearDialogue(this@PlayerActivity)
        }
        dialogueAudioProcessor = processor

        val vad = SpeechVadAudioProcessor().apply {
            onRmsWindow = { elapsedAudioMs, db ->
                val nowPos = lastKnownPosMs
                val anchor = vadAnchorPosMs
                val lastEl = vadLastElapsedMs
                val samplePos = if (anchor < 0L || elapsedAudioMs < lastEl || kotlin.math.abs((anchor + elapsedAudioMs) - (nowPos + 250L)) > 600L) {
                    val newAnchor = (nowPos + 250L) - elapsedAudioMs
                    vadAnchorPosMs = newAnchor.coerceAtLeast(0L)
                    vadAnchorPosMs + elapsedAudioMs
                } else {
                    anchor + elapsedAudioMs
                }
                vadLastElapsedMs = elapsedAudioMs
                liveAutoSyncer.onAudioRms(samplePos, db)
            }
        }
        speechVadProcessor = vad

        val syncPrefs = getSharedPreferences("alder_sub_sync_cache", MODE_PRIVATE)
        LiveSubtitleAutoSyncer.importCacheJson(syncPrefs.getString("v2", null))
        LiveSubtitleAutoSyncer.onCacheChanged = { json ->
            syncPrefs.edit().putString("v2", json).apply()
        }
        liveAutoSyncer.onSyncUpdated = { offsetMs, status ->
            if (liveAutoSyncer.embeddedLocked || liveAutoSyncer.appliedOffsetOrNull() != null) {
                speechVadProcessor?.enabled = false
            }
            runOnUiThread {
                if (!isDestroyed) {
                    subDelayMsState = offsetMs
                    subAutoSyncStatusState = status
                    if (status.isNotEmpty()) {
                        val base = subPickerStatusState.substringBefore(" · Auto-Sync:").substringBefore(" · Reset").substringBefore(" · Manual:")
                        subPickerStatusState = if (base.isNotBlank()) "$base · $status" else status
                    }
                }
            }
        }

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf(processor, vad))
                .build()

            override fun buildTextRenderers(
                context: Context,
                output: androidx.media3.exoplayer.text.TextOutput,
                outputLooper: android.os.Looper,
                extensionRendererMode: Int,
                out: java.util.ArrayList<androidx.media3.exoplayer.Renderer>,
            ) {
                val list = java.util.ArrayList<androidx.media3.exoplayer.Renderer>()
                super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, list)
                val wrapped = list.map { r ->
                    if (r is androidx.media3.exoplayer.text.TextRenderer) {
                        MobileOffsettableTextRenderer(r).also { textRenderer = it }
                    } else r
                }
                out.addAll(wrapped)
            }
        }.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)

        val loadControlBuilder = DefaultLoadControl.Builder()
            .setBufferDurationsMs(180_000, 600_000, 1_500, 2_500)
            .setBackBuffer(180_000, true)
            .setPrioritizeTimeOverSizeThresholds(false)
        bufferBytesFor(Runtime.getRuntime().maxMemory())?.let { bytes ->
            loadControlBuilder.setTargetBufferBytes(bytes)
        }

        player = ExoPlayer.Builder(this, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControlBuilder.build())
            .setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                isPlayingState = isPlaying
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                playWhenReadyState = playWhenReady
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBufferingState = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_BUFFERING && initialReadyHandled && positionState > 2_000L) {
                    val nowMs = System.currentTimeMillis()
                    rebufferTimestamps.add(nowMs)
                    rebufferTimestamps.removeAll { nowMs - it > 45_000L }
                    if (rebufferTimestamps.size >= 3 && sourceIndex + 1 < sourcesQueue.size) {
                        rebufferTimestamps.clear()
                        if (Settings.autoSwitchOnBuffer(this@PlayerActivity)) {
                            Toast.makeText(this@PlayerActivity, getString(R.string.player_switching_stream), Toast.LENGTH_SHORT).show()
                            val resumeAt = player.currentPosition.coerceAtLeast(0L)
                            sourceIndex++
                            openCurrentSource(resumeAt)
                        } else {
                            Toast.makeText(this@PlayerActivity, getString(R.string.player_heavy_buffering), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                if (playbackState == Player.STATE_READY) {
                    val dur = player.duration.coerceAtLeast(0L)
                    durationState = dur
                    errorMessageState = null
                    if (!initialReadyHandled) {
                        initialReadyHandled = true
                        if (resumePositionMs > 0L && dur > 30_000L &&
                            (resumePositionMs >= dur * 0.9 || dur - resumePositionMs <= 15_000L)
                        ) {
                            resumePositionMs = 0L
                            player.seekTo(0L)
                            positionState = 0L
                        }
                        if (!userPaused && !activityPaused && !isFinishing && !player.playWhenReady) {
                            player.play()
                        }
                    }
                } else if (playbackState == Player.STATE_ENDED) {
                    saveProgress(ended = true)
                    val nextEp = nextEpisode()
                    if (nextEp != null && !isTrailer) {
                        playEpisode(nextEp)
                    } else {
                        finish()
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                currentTracksState = tracks
                if (liveAutoSyncer.hasExternalSub) {
                    configureAutoSyncAnchor(tracks)
                }
            }

            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
                if (!liveAutoSyncer.hasExternalSub) return
                val pos = player.currentPosition.coerceAtLeast(0L)
                val joined = cueGroup.cues.mapNotNull { cue ->
                    val txt = cue.text?.toString()?.trim()
                    if (!txt.isNullOrEmpty()) {
                        txt
                    } else {
                        cue.bitmap?.let { bmp -> "#bmp:${bmp.width}x${bmp.height}:${cue.line}:${cue.position}" }
                    }
                }.joinToString("\n")
                if (joined.isNotEmpty()) {
                    if (activeEmbCueStartMs >= 0L && joined != activeEmbCueText) {
                        liveAutoSyncer.onEmbeddedCue(activeEmbCueStartMs, pos, isProvisional = false)
                        activeEmbCueStartMs = pos
                        activeEmbCueText = joined
                        // Feed provisional start immediately (marked provisional so we never lock on guessed end)
                        liveAutoSyncer.onEmbeddedCue(pos, pos + 2_000L, isProvisional = true)
                    } else if (activeEmbCueStartMs < 0L) {
                        activeEmbCueStartMs = pos
                        activeEmbCueText = joined
                        liveAutoSyncer.onEmbeddedCue(pos, pos + 2_000L, isProvisional = true)
                    }
                } else if (activeEmbCueStartMs >= 0L) {
                    liveAutoSyncer.onEmbeddedCue(activeEmbCueStartMs, pos, isProvisional = false)
                    activeEmbCueStartMs = -1L
                    activeEmbCueText = ""
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                    if (suppressNextSeekReset) {
                        suppressNextSeekReset = false
                    } else {
                        manualSeekNonce++
                    }
                    liveAutoSyncer.onSeek()
                    vadAnchorPosMs = -1L
                    vadLastElapsedMs = -1L
                    activeEmbCueStartMs = -1L
                    activeEmbCueText = ""
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (sourceIndex + 1 < sourcesQueue.size) {
                    sourceIndex++
                    openCurrentSource(player.currentPosition.coerceAtLeast(resumePositionMs))
                } else {
                    isBufferingState = false
                    errorMessageState = error.localizedMessage ?: getString(R.string.player_playback_failed)
                }
            }
        })
    }

    private fun loadInitialSources() {
        val rawSources = intent.getStringExtra("sources")
        if (!rawSources.isNullOrBlank()) {
            val parsed = runCatching {
                JSONArray(rawSources).objects().mapNotNull { Stream.from(it, supportsTorrentPlayback) }
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) {
                sourcesQueue.clear()
                sourcesQueue.addAll(parsed.map { PlaybackSource(it) })
                sourceIndex = 0
                openCurrentSource(resumePositionMs)
                return
            }
        }

        statusMessageState = getString(R.string.finding_sources)
        isBufferingState = true
        resolverCancel = StreamsResolver.resolve(
            context = this,
            type = type,
            videoId = videoId,
            metaId = metaId,
            authKey = authKey,
            titleName = titleName,
            onPreferredReady = { list ->
                if (sourcesQueue.isEmpty() && list.isNotEmpty()) {
                    sourcesQueue.addAll(list)
                    sourceIndex = 0
                    openCurrentSource(resumePositionMs)
                }
            },
            onReady = { list ->
                if (sourcesQueue.isEmpty() && list.isNotEmpty()) {
                    sourcesQueue.addAll(list)
                    sourceIndex = 0
                    openCurrentSource(resumePositionMs)
                }
            },
            onFallback = {
                isBufferingState = false
                errorMessageState = getString(R.string.streams_none_playable)
            },
        )
    }

    private fun openCurrentSource(positionMs: Long) {
        val attempt = sourcesQueue.getOrNull(sourceIndex) ?: return
        currentStream = attempt.stream
        isBufferingState = true
        errorMessageState = null
        statusMessageState = getString(if (attempt.stream.torrent != null) R.string.player_starting_torrent else R.string.player_loading_stream)

        val epPair = episodeNumbers(videoId)
        Screen.pool.execute {
            val res = runCatching { attempt.stream.open(this, epPair) { isDestroyed } }
            runOnUiThread {
                if (isDestroyed) {
                    res.getOrNull()?.close()
                    return@runOnUiThread
                }
                res.onFailure { err ->
                    if (sourceIndex + 1 < sourcesQueue.size) {
                        sourceIndex++
                        openCurrentSource(positionMs)
                    } else {
                        isBufferingState = false
                        errorMessageState = err.message ?: getString(R.string.player_open_failed)
                    }
                }.onSuccess { opened ->
                    openedSource?.close()
                    openedSource = opened

                    val externalApp = Settings.externalPlayer(this)
                    if (externalApp != null) {
                        checkpoint.onHandOffStarted()
                        val extIntent = ExternalPlayer.intent(
                            url = opened.url,
                            title = titleName,
                            headers = opened.headers,
                            resumeMs = positionMs,
                            subtitle = null,
                            app = externalApp,
                        )
                        runCatching { externalPlayerLauncher.launch(extIntent) }
                            .onFailure {
                                checkpoint.onHandOffCancelled()
                                Toast.makeText(this, getString(R.string.player_external_failed), Toast.LENGTH_SHORT).show()
                            }
                        return@onSuccess
                    }

                    val httpFactory = DefaultHttpDataSource.Factory()
                        .setUserAgent(Http.userAgent)
                        .setConnectTimeoutMs(10_000)
                        .setReadTimeoutMs(opened.readTimeoutMs)
                        .setAllowCrossProtocolRedirects(true)
                        .apply {
                            if (opened.headers.isNotEmpty()) setDefaultRequestProperties(opened.headers)
                        }
                    val dsFactory = DefaultDataSource.Factory(this, httpFactory)
                    val extractors = DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_DISABLE_ID3_METADATA)
                    val mediaSourceFactory = DefaultMediaSourceFactory(dsFactory, extractors)
                    currentMediaSourceFactory = mediaSourceFactory

                    applyMediaItem(opened, attempt.stream, positionMs, playWhenReady = true, addonSub = selectedAddonSubtitleState)
                    fetchAddonSubtitles(attempt.stream)
                }
            }
        }
    }

    private fun applyMediaItem(opened: Opened, stream: Stream?, positionMs: Long, playWhenReady: Boolean, addonSub: Subtitle?) {
        val mediaSourceFactory = currentMediaSourceFactory ?: return
        val mediaItemBuilder = MediaItem.Builder().setUri(opened.url)
        if (stream?.url?.contains(".m3u8", ignoreCase = true) == true) {
            mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        if (addonSub != null) {
            val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.parse(addonSub.url))
                .setMimeType(addonSub.mimeType)
                .setLanguage(addonSub.lang)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            mediaItemBuilder.setSubtitleConfigurations(listOf(subConfig))
        }
        initialReadyHandled = false
        finishedSaved = false
        userPaused = false
        playWhenReadyState = playWhenReady
        player.setMediaSource(mediaSourceFactory.createMediaSource(mediaItemBuilder.build()), positionMs.coerceAtLeast(0L))
        player.prepare()
        if (activityPaused) {
            pendingPlayOnResume = playWhenReady
            player.playWhenReady = false
        } else {
            pendingPlayOnResume = false
            player.playWhenReady = playWhenReady
            if (playWhenReady) player.play()
        }
    }

    private fun pickBestSubtitleForLanguage(
        group: SmartSubtitlePicker.LanguageGroup,
        skipUrls: Set<String> = emptySet(),
        persistRemember: Boolean = true,
    ) {
        selectedSubLangCodeState = group.code
        subPickerBusyState = true
        subPickerStatusState = getString(R.string.player_sub_verifying)
        val releaseText = listOfNotNull(currentStream?.filename, currentStream?.title, titleName).joinToString(" ")
        val videoDurationMs = durationState
        val videoFps = player.videoFormat?.frameRate?.takeIf { it > 1f }?.toDouble()
        val refSubUrl = SmartSubtitlePicker.pickBestReference(
            allSubs = addonSubtitlesState,
            targetUrl = "",
            releaseText = releaseText,
            videoId = videoId,
            videoFps = videoFps,
        )?.url
        if (persistRemember) Settings.setTitleSubLang(this, metaId, group.code)
        Screen.pool.execute {
            val picked = SmartSubtitlePicker.pickBestVerified(
                cacheDir = cacheDir,
                candidates = group.candidates,
                releaseText = releaseText,
                videoId = videoId,
                videoDurationMs = videoDurationMs,
                videoFps = videoFps,
                skipUrls = skipUrls,
                referenceUrl = refSubUrl,
                allSubsForConsensus = addonSubtitlesState,
                titleName = titleName,
            )
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                subPickerBusyState = false
                if (picked == null) {
                    subPickerStatusState = getString(R.string.player_sub_none_verified)
                } else {
                    triedSubUrlsState = skipUrls + picked.sourceUrl
                    val syncTag = picked.resyncNote?.let { " · $it" }.orEmpty()
                    subPickerStatusState = "${group.name} · ${picked.subtitle.addon} (${picked.cueCount})$syncTag"
                    activateExternalSubtitle(picked.subtitle, picked.content)
                }
            }
        }
    }

    private fun activateExternalSubtitle(sub: Subtitle, content: String) {
        selectedAddonSubtitleState = sub
        activeEmbCueStartMs = -1L
        activeEmbCueText = ""
        triedAnchorIds.clear()
        currentAnchorId = null
        anchorAttachedAtMs = 0L
        extShownSinceAnchor = 0
        lastExtShownText = ""
        val pos = if (::player.isInitialized) player.currentPosition.coerceAtLeast(0L) else 0L
        vadAnchorPosMs = -1L
        vadLastElapsedMs = -1L
        val cacheKey = "${currentStream?.url ?: videoId}|${sub.url}"
        liveAutoSyncer.loadExternal(content, cacheKey = cacheKey, curPosMs = pos)
        externalSubActiveState = liveAutoSyncer.hasExternalSub
        if (::player.isInitialized) {
            externalSubLinesState = liveAutoSyncer.activeLinesAt(pos)
            configureAutoSyncAnchor(player.currentTracks)
        }
    }

    private fun deactivateExternalSubtitle() {
        selectedAddonSubtitleState = null
        liveAutoSyncer.clear()
        speechVadProcessor?.enabled = false
        externalSubActiveState = false
        externalSubLinesState = emptyList()
        activeEmbCueStartMs = -1L
        activeEmbCueText = ""
        triedAnchorIds.clear()
        currentAnchorId = null
        extShownSinceAnchor = 0
        lastExtShownText = ""
    }

    private fun configureAutoSyncAnchor(tracks: Tracks) {
        if (!liveAutoSyncer.hasExternalSub || liveAutoSyncer.embeddedLocked) {
            speechVadProcessor?.enabled = false
            return
        }
        val textGroups = tracks.groups.filter { grp ->
            grp.type == C.TRACK_TYPE_TEXT &&
                (grp.getTrackFormat(0).id ?: grp.mediaTrackGroup.id) !in triedAnchorIds
        }
        val bestGroup = textGroups.maxByOrNull { grp ->
            val fmt = grp.getTrackFormat(0)
            val label = (fmt.label ?: "").lowercase(java.util.Locale.US)
            val lang = (fmt.language ?: "").lowercase(java.util.Locale.US)
            val mime = (fmt.sampleMimeType ?: "").lowercase(java.util.Locale.US)
            var score = 0
            if (mime.contains("pgs") || mime.contains("vobsub") || mime.contains("dvb")) score -= 500
            if ((fmt.selectionFlags and C.SELECTION_FLAG_FORCED) != 0 || "forced" in label || "signs" in label) score -= 200
            if ("sdh" in label || "hearing" in label) score -= 30
            if ("full" in label) score += 30
            if (lang == "en" || lang == "eng") score += 50
            score
        }
        // Enable speech-band Audio-VAD in parallel until Tier 1 locks or cache restored!
        speechVadProcessor?.enabled = liveAutoSyncer.appliedOffsetOrNull() == null
        if (bestGroup != null) {
            currentAnchorId = bestGroup.getTrackFormat(0).id ?: bestGroup.mediaTrackGroup.id
            anchorAttachedAtMs = System.currentTimeMillis()
            extShownSinceAnchor = 0
            lastExtShownText = ""
            trackSelector.parameters = trackSelector.buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(bestGroup.mediaTrackGroup, 0))
                .build()
        } else {
            currentAnchorId = null
        }
    }

    private fun fetchAddonSubtitles(stream: Stream) {
        val key = authKey ?: return
        val wantSubs = Settings.subtitleLanguages(this)
        val wantSubsCsv = wantSubs.joinToString(",")
        val openedSnap = openedSource
        Screen.pool.execute {
            val osHash = openedSnap?.let { SmartSubtitlePicker.computeOpenSubtitlesHash(it.url, it.headers) }
            val subAddons = runCatching {
                Stremio.addons(key).subtitleAddonsFor(type, videoId)
            }.getOrDefault(listOf(DEFAULT_OPENSUBTITLES_V3_ADDON).filter { it.serves("subtitles", type, videoId) })
            val completion = java.util.concurrent.ExecutorCompletionService<List<Subtitle>>(Screen.pool)
            val futures = subAddons.map { addon ->
                completion.submit {
                    runCatching {
                        addon.subtitles(type, videoId, stream, osHash?.first, osHash?.second ?: 0L, wantSubs)
                    }.getOrDefault(emptyList())
                }
            }
            val collected = mutableListOf<Subtitle>()
            collected += stream.subtitles
            val deadline = System.currentTimeMillis() + 12_000L
            repeat(futures.size) {
                val rem = (deadline - System.currentTimeMillis()).coerceAtLeast(0L)
                val done = completion.poll(rem, java.util.concurrent.TimeUnit.MILLISECONDS) ?: return@repeat
                collected += runCatching { done.get() }.getOrDefault(emptyList())
            }
            futures.forEach { it.cancel(true) }
            val subs = SmartSubtitlePicker.groupByLanguage(
                collected.distinctBy { it.url },
                wantSubsCsv,
            ).flatMap { it.candidates }
            runOnUiThread {
                if (!isDestroyed) {
                    addonSubtitlesState = subs
                    if (!autoAppliedTitleSub && selectedAddonSubtitleState == null) {
                        val remembered = Settings.titleSubLang(this@PlayerActivity, metaId)
                        if (remembered == "off" || !Settings.subtitles(this@PlayerActivity)) {
                            autoAppliedTitleSub = true
                        } else {
                            val prefCodes = if (remembered != null) {
                                listOf(SmartSubtitlePicker.normalizeLang(remembered).first)
                            } else {
                                wantSubsCsv.split(',', ';')
                                    .map { SmartSubtitlePicker.normalizeLang(it.trim()).first }
                                    .filter { it.isNotEmpty() && it != "und" }
                            }
                            val embeddedMatch = currentTracksState.groups.firstOrNull { g ->
                                g.type == C.TRACK_TYPE_TEXT && g.getTrackFormat(0).language?.let { lang ->
                                    SmartSubtitlePicker.normalizeLang(lang).first in prefCodes
                                } == true
                            }
                            if (embeddedMatch != null) {
                                autoAppliedTitleSub = true
                                trackSelector.parameters = trackSelector.buildUponParameters()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(TrackSelectionOverride(embeddedMatch.mediaTrackGroup, 0))
                                    .build()
                            } else {
                                val activeEmbLang = if (remembered != null) {
                                    null
                                } else {
                                    currentTracksState.groups
                                        .firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
                                        ?.getTrackFormat(0)
                                        ?.language
                                }
                                val grp = SmartSubtitlePicker.pickAutoSubtitleGroup(
                                    langGroups = SmartSubtitlePicker.groupByLanguage(subs, wantSubsCsv),
                                    preferredLangsCsv = wantSubsCsv,
                                    rememberedSubLang = remembered,
                                    activeEmbeddedLang = activeEmbLang,
                                )
                                autoAppliedTitleSub = true
                                if (grp != null) {
                                    pickBestSubtitleForLanguage(grp, emptySet(), persistRemember = false)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun loadLibraryAndSegments() {
        val key = authKey ?: return
        Screen.pool.execute {
            val lib = runCatching {
                Stremio.library(key, listOf(metaId)).firstOrNull()
                    ?: Stremio.savedLibrary(key)?.firstOrNull { it.optString("_id") == metaId }
            }.getOrNull()
            runOnUiThread { libraryItem = lib }

            if (type != "movie" && videos.isEmpty()) {
                val loadedMeta = runCatching {
                    Stremio.addons(key).meta(type, metaId)
                }.getOrNull()
                if (loadedMeta != null && loadedMeta.videos.isNotEmpty()) {
                    runOnUiThread {
                        if (!isDestroyed) {
                            videos = loadedMeta.videos
                            episodeLabelState = buildEpisodeLabel(videoId, loadedMeta.videos, episodeLabelState)
                        }
                    }
                }
            }

            val ep = introDbEpisode(metaId, videoId, videos)
            if (ep != null) {
                val url = "https://api.introdb.app/segments?imdb_id=${ep.first}&season=${ep.second}&episode=${ep.third}"
                val raw = Http.savedAnswer(url) ?: runCatching { Http.get(url, keep = true, timeoutMs = 4_000) }.getOrNull()
                if (raw != null) {
                    val markers = parseIntroDbMarkers(raw)
                    runOnUiThread { timelineMarkersState = markers }
                }
            }
            runOnUiThread { introDbResolved = true }
        }
    }

    private fun parseIntroDbMarkers(raw: String): List<Marker> = runCatching {
        val json = JSONObject(raw)
        val out = mutableListOf<Marker>()
        fun add(key: String, title: String, type: MarkerType) {
            json.optJSONObject(key)?.let { seg ->
                val start = seg.optLong("start_ms", -1L)
                val end = seg.optLong("end_ms", -1L)
                if (start >= 0L && end > start) out += Marker(start, title, type, end)
            }
        }
        add("intro", "Intro", MarkerType.INTRO)
        add("recap", "Recap", MarkerType.RECAP)
        add("outro", "Credits", MarkerType.CREDITS)
        out
    }.getOrDefault(emptyList())

    private fun buildEpisodeLabel(videoId: String, videos: List<Video>, fallback: String?): String? {
        val ep = videos.firstOrNull { it.id == videoId }
        if (ep != null) {
            return if (ep.title.isNotBlank()) "S${ep.season} · E${ep.episode} — ${ep.title}"
            else "S${ep.season} · E${ep.episode}"
        }
        if (!fallback.isNullOrBlank()) return fallback
        val nums = episodeNumbers(videoId) ?: return null
        return "S${nums.first} · E${nums.second}"
    }

    private fun nextEpisode(onlyAired: Boolean = true): Video? {
        if (videos.isEmpty()) return null
        val epNums = episodeNumbers(videoId)
        val current = videos.firstOrNull { it.id == videoId }
            ?: epNums?.let { (s, e) -> videos.firstOrNull { it.season == s && it.episode == e } }
            ?: return null
        val next = Library.nextEpisode(videos, current) ?: return null
        return if (onlyAired && !isEpisodeAired(next.released)) null else next
    }

    private fun previousEpisode(): Video? {
        val idx = videos.indexOfFirst { it.id == videoId }
        return if (idx > 0) videos[idx - 1] else null
    }

    private fun playEpisode(ep: Video, binge: Boolean = true) {
        if (!finishedSaved) saveProgress(ended = false)
        val epLabel = listOfNotNull(episodeNumber(ep.season, ep.episode), ep.title.takeIf { it.isNotBlank() }).joinToString(" · ")
        startActivity(
            Intent(this, PlayerActivity::class.java)
                .putExtras(intent)
                .putExtra("videoId", ep.id)
                .putExtra("episode", epLabel)
                .putExtra("binge", binge)
                .apply {
                    removeExtra("sources")
                    removeExtra("resumeAt")
                }
        )
        finish()
    }

    private fun saveProgress(ended: Boolean) {
        if (isTrailer) return
        if (!ended && finishedSaved) return
        val key = authKey ?: return
        val dur = if (::player.isInitialized) player.duration.coerceAtLeast(0L) else 0L
        val pos = if (::player.isInitialized) player.currentPosition.coerceAtLeast(0L) else resumePositionMs
        if (dur <= 0L) return

        val item = libraryItem ?: Library.newItem(metaId, type, titleName, intent.getStringExtra("poster"))
        val snapshot = JSONObject(item.toString())
        val effectivePos = if (ended) dur else pos
        Library.record(snapshot, videoId, effectivePos, dur, 0L)
        if (ended || pos >= dur * 0.9) {
            Library.stopped(snapshot, nextEpisode(onlyAired = false)?.id)
            finishedSaved = true
        }
        libraryItem = snapshot
        Screen.pool.execute {
            runCatching {
                val dupes = Library.staleDuplicatesToClear(Stremio.savedLibrary(key).orEmpty(), snapshot)
                Stremio.saveLibrary(key, listOf(snapshot) + dupes)
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && ::player.isInitialized && player.isPlaying) {
            enterPip()
        }
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            runCatching { enterPictureInPictureMode(params) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipModeState = isInPictureInPictureMode
        if (!isInPictureInPictureMode) {
            hideSystemBars()
        }
    }

    override fun onPause() {
        super.onPause()
        activityPaused = true
        val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode
        if (!inPip && ::player.isInitialized) {
            if (!isFinishing && !userPaused && (player.playWhenReady || isBufferingState || sourcesQueue.isEmpty())) {
                pendingPlayOnResume = true
            }
            checkpoint.captureResumeOnPause(player.playWhenReady, isFinishing)
            saveProgress(ended = false)
            player.pause()
        }
    }

    override fun onResume() {
        super.onResume()
        activityPaused = false
        hideSystemBars()
        if (::player.isInitialized && !isFinishing && !isDestroyed) {
            val resumeCheckpoint = checkpoint.consumeResumeOnReturn(
                isFinishing,
                isDestroyed,
                player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED
            )
            if ((pendingPlayOnResume || resumeCheckpoint) && !userPaused) {
                pendingPlayOnResume = false
                player.playWhenReady = true
                player.play()
            }
        }
    }

    override fun onDestroy() {
        resolverCancel?.cancel()
        saveProgress(ended = false)
        openedSource?.close()
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }

    @Composable
    private fun PlayerScreen() {
        val context = LocalContext.current
        val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
        val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

        var showControls by remember { mutableStateOf(true) }
        var locked by remember { mutableStateOf(false) }
        var showTracksSheet by remember { mutableStateOf(false) }
        var seekFeedback by remember { mutableStateOf<String?>(null) }
        var gestureHud by remember { mutableStateOf<Pair<Boolean, Float>?>(null) } // true=brightness, false=volume
        var boxWidth by remember { mutableIntStateOf(1) }
        var boxHeight by remember { mutableIntStateOf(1) }
        val density = androidx.compose.ui.platform.LocalDensity.current
        val edgeDeadZone = remember(density) { with(density) { 44.dp.toPx() } }
        var isScrubbing by remember { mutableStateOf(false) }
        var scrubPosition by remember { mutableLongStateOf(0L) }
        var playbackSpeed by remember {
            val saved = Settings.titleChoice(context, metaId)?.speed ?: 1f
            mutableFloatStateOf(if (saved > 0.1f && saved <= 4f) saved else 1f)
        }
        LaunchedEffect(Unit) {
            if (::player.isInitialized && abs(playbackSpeed - 1f) > 0.01f) {
                player.setPlaybackSpeed(playbackSpeed)
            }
        }
        var clearDialogue by remember { mutableStateOf(Settings.clearDialogue(context)) }
        var subPositionPct by remember { mutableIntStateOf(Settings.subtitlePosition(context)) }
        val autoSkippedMarkers = remember(videoId) { mutableStateListOf<Long>() }
        var autoFallbackDone by remember(videoId) { mutableStateOf(false) }
        var outroAutoSkipped by remember(videoId) { mutableStateOf(false) }

        val sourcePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            if (res.resultCode == Activity.RESULT_OK) {
                val raw = res.data?.getStringExtra("sources") ?: return@rememberLauncherForActivityResult
                val parsed = runCatching { JSONArray(raw).objects().mapNotNull { Stream.from(it, supportsTorrentPlayback) } }.getOrDefault(emptyList())
                if (parsed.isNotEmpty()) {
                    sourcesQueue.clear()
                    sourcesQueue.addAll(parsed.map { PlaybackSource(it) })
                    sourceIndex = 0
                    openCurrentSource(player.currentPosition.coerceAtLeast(0L))
                }
            }
        }

        // Poll position while playing (150ms when live external subtitle overlay is active, 500ms otherwise)
        LaunchedEffect(isPlayingState, isScrubbing, externalSubActiveState) {
            while (true) {
                if (!isScrubbing && ::player.isInitialized) {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    lastKnownPosMs = pos
                    positionState = pos
                    val dur = player.duration
                    if (dur > 0) durationState = dur
                    if (externalSubActiveState) {
                        val lines = liveAutoSyncer.activeLinesAt(pos)
                        if (lines != externalSubLinesState) {
                            externalSubLinesState = lines
                        }
                        if (!liveAutoSyncer.embeddedLocked && liveAutoSyncer.observedCueCount == 0 && currentAnchorId != null) {
                            val joined = lines.joinToString("\n").trim()
                            if (joined.isNotEmpty() && joined != lastExtShownText) {
                                lastExtShownText = joined
                                extShownSinceAnchor++
                            }
                            if (extShownSinceAnchor >= 2 || (System.currentTimeMillis() - anchorAttachedAtMs) >= 6_000L) {
                                currentAnchorId?.let { triedAnchorIds.add(it) }
                                currentAnchorId = null
                                configureAutoSyncAnchor(player.currentTracks)
                            }
                        }
                    }
                }
                delay(if (externalSubActiveState) 150 else 500)
            }
        }

        // Auto-hide controls
        LaunchedEffect(showControls, isPlayingState, locked, showTracksSheet) {
            if (showControls && isPlayingState && !locked && !showTracksSheet) {
                delay(4000)
                showControls = false
            }
        }

        // Clear transient feedback
        LaunchedEffect(seekFeedback) {
            if (seekFeedback != null) {
                delay(700)
                seekFeedback = null
            }
        }
        LaunchedEffect(gestureHud) {
            if (gestureHud != null) {
                delay(VolumeUi.HUD_DURATION_MS)
                gestureHud = null
            }
        }

        LaunchedEffect(hardwareVolumeTick) {
            val lvl = hardwareVolumeLevel
            if (hardwareVolumeTick > 0 && lvl != null) {
                gestureHud = false to if (hardwareVolumeMuted) 0f else lvl
            }
        }

        val activeMarker = remember(positionState, timelineMarkersState) {
            timelineMarkersState.firstOrNull { m ->
                val end = m.endMs ?: return@firstOrNull false
                when (m.type) {
                    MarkerType.INTRO, MarkerType.RECAP -> positionState in m.timeMs until (end - 1_500L)
                    MarkerType.CREDITS -> positionState in m.timeMs..end
                    MarkerType.CHAPTER -> false
                }
            }
        }

        val dismissedMarkerStarts = remember(videoId, manualSeekNonce) { mutableStateListOf<Long>() }
        val isPlayingNow by androidx.compose.runtime.rememberUpdatedState(isPlayingState)

        LaunchedEffect(activeMarker?.timeMs, videoId, manualSeekNonce) {
            val m = activeMarker ?: return@LaunchedEffect
            if (m.timeMs in dismissedMarkerStarts) return@LaunchedEffect
            var elapsedMs = 0L
            var lastTickMs = android.os.SystemClock.elapsedRealtime()
            while (elapsedMs < TimelineMarkers.SKIP_PROMPT_DURATION_MS) {
                delay(200)
                val nowTickMs = android.os.SystemClock.elapsedRealtime()
                if (isPlayingNow && nowTickMs > lastTickMs) {
                    elapsedMs += (nowTickMs - lastTickMs).coerceAtMost(1_000L)
                }
                lastTickMs = nowTickMs
                if (m.timeMs in dismissedMarkerStarts) return@LaunchedEffect
            }
            if (m.timeMs !in dismissedMarkerStarts) {
                dismissedMarkerStarts.add(m.timeMs)
            }
        }

        LaunchedEffect(activeMarker?.timeMs, isPlayingState) {
            val m = activeMarker ?: return@LaunchedEffect
            val end = m.endMs ?: return@LaunchedEffect
            val effectiveAutoSkip = Settings.autoSkipIntro(context) || (Settings.autoSkipBinge(context) && isBingeEpisode)
            if (effectiveAutoSkip &&
                (m.type == MarkerType.INTRO || m.type == MarkerType.RECAP) &&
                m.timeMs !in autoSkippedMarkers
            ) {
                autoSkippedMarkers.add(m.timeMs)
                player.seekTo(end)
                positionState = end
                seekFeedback = "Skipped ${m.title}"
            }
        }

        LaunchedEffect(introDbResolved, positionState, durationState, isPlayingState) {
            if (type == "series" && !isTrailer && introDbResolved && !autoFallbackDone &&
                durationState > 180_000L && positionState in 3_000L..20_000L
            ) {
                val hasVerified = timelineMarkersState.any { it.type == MarkerType.INTRO || it.type == MarkerType.RECAP }
                val decision = Settings.shouldAutoSkipIntro(
                    alwaysSkip = Settings.autoSkipIntro(context),
                    bingeSkip = Settings.autoSkipBinge(context),
                    isBinge = isBingeEpisode,
                    mode = Settings.autoSkipMode(context),
                    hasVerifiedIntro = hasVerified,
                )
                if (decision == "auto") {
                    autoFallbackDone = true
                    val maxTarget = (durationState - 5_000L).coerceAtLeast(0L)
                    val target = (positionState + 85_000L).coerceAtMost(maxTarget)
                    player.seekTo(target)
                    positionState = target
                    seekFeedback = "Auto-skipped intro"
                }
            }
        }

        LaunchedEffect(introDbResolved, positionState, durationState, timelineMarkersState, isPlayingState) {
            if (type == "series" && !isTrailer && !outroAutoSkipped && durationState > 180_000L) {
                val nextEp = nextEpisode() ?: return@LaunchedEffect
                val credits = timelineMarkersState.firstOrNull { it.type == MarkerType.CREDITS && it.timeMs > 60_000L }
                val decision = Settings.shouldAutoSkipOutro(
                    alwaysSkip = Settings.autoSkipOutro(context),
                    bingeSkip = Settings.autoSkipOutroBinge(context),
                    isBinge = isBingeEpisode,
                    mode = Settings.autoSkipOutroMode(context),
                    hasVerifiedOutro = credits != null,
                    hasNextEpisode = true,
                )
                if ((decision == "verified" && credits != null && positionState >= credits.timeMs) ||
                    (decision == "auto" && introDbResolved && durationState - positionState <= Settings.autoOutroWindowMs(durationState))
                ) {
                    outroAutoSkipped = true
                    saveProgress(ended = true)
                    playEpisode(nextEp, binge = true)
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onSizeChanged {
                    boxWidth = it.width.coerceAtLeast(1)
                    boxHeight = it.height.coerceAtLeast(1)
                }
                .pointerInput(locked, inPipModeState) {
                    if (inPipModeState) return@pointerInput
                    detectTapGestures(
                        onTap = { showControls = !showControls },
                        onDoubleTap = { offset ->
                            if (locked) return@detectTapGestures
                            val forward = offset.x > boxWidth / 2f
                            val delta = if (forward) 10_000L else -10_000L
                            val target = (player.currentPosition + delta).coerceIn(0L, durationState.coerceAtLeast(0L))
                            player.seekTo(target)
                            positionState = target
                            seekFeedback = if (forward) "+10s" else "-10s"
                        },
                    )
                }
                .pointerInput(locked, inPipModeState) {
                    if (locked || inPipModeState) return@pointerInput
                    var dragActive = false
                    var dragIsLeft = true
                    var dragLevel = 0f
                    var lastAppliedVol = -1
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            if (offset.y < edgeDeadZone || offset.y > boxHeight - edgeDeadZone) {
                                dragActive = false
                                return@detectVerticalDragGestures
                            }
                            dragActive = true
                            dragIsLeft = offset.x < boxWidth / 2f
                            if (dragIsLeft) {
                                val current = window.attributes.screenBrightness
                                dragLevel = if (current < 0f) -0.06f else current.coerceIn(0f, 1f)
                            } else {
                                lastAppliedVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                dragLevel = lastAppliedVol.toFloat() / maxVolume
                            }
                        },
                        onVerticalDrag = { change, dragAmount ->
                            if (!dragActive) return@detectVerticalDragGestures
                            change.consume()
                            val spanPx = (boxHeight * 0.65f).coerceAtLeast(240f)
                            val delta = -dragAmount / spanPx
                            if (dragIsLeft) {
                                dragLevel = (dragLevel + delta).coerceIn(-0.12f, 1f)
                                val lp = window.attributes
                                if (dragLevel <= -0.05f) {
                                    lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                                    window.attributes = lp
                                    gestureHud = true to -1f
                                } else {
                                    val clamped = dragLevel.coerceIn(0.01f, 1f)
                                    lp.screenBrightness = clamped
                                    window.attributes = lp
                                    gestureHud = true to clamped
                                }
                            } else {
                                dragLevel = (dragLevel + delta).coerceIn(0f, 1f)
                                val targetVol = kotlin.math.round(dragLevel * maxVolume).toInt().coerceIn(0, maxVolume)
                                if (targetVol != lastAppliedVol) {
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                    lastAppliedVol = targetVol
                                }
                                gestureHud = false to dragLevel
                            }
                        },
                    )
                },
        ) {
            // Media3 PlayerView
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        player = this@PlayerActivity.player
                        resizeMode = resizeModeFor(pictureFitState)
                        subtitleView?.apply {
                            setApplyEmbeddedStyles(false)
                            setApplyEmbeddedFontSizes(false)
                            val color = Settings.subtitleColor(ctx)
                            val bg = if (Settings.subtitleBackground(ctx)) 0x99000000.toInt() else AndroidColor.TRANSPARENT
                            setStyle(
                                CaptionStyleCompat(
                                    color,
                                    bg,
                                    AndroidColor.TRANSPARENT,
                                    CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                                    AndroidColor.BLACK,
                                    null,
                                )
                            )
                            setFractionalTextSize(0.0533f * (Settings.subtitleSize(ctx) / 100f))
                            setBottomPaddingFraction(subPositionPct / 100f)
                        }
                    }
                },
                update = { view ->
                    view.resizeMode = resizeModeFor(pictureFitState)
                    view.subtitleView?.visibility = if (externalSubActiveState) android.view.View.GONE else android.view.View.VISIBLE
                    view.subtitleView?.setBottomPaddingFraction(subPositionPct / 100f)
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Zero-reload live auto-synced external subtitle overlay
            if (externalSubActiveState) {
                AndroidView(
                    factory = { ctx ->
                        androidx.media3.ui.SubtitleView(ctx).apply {
                            setApplyEmbeddedStyles(false)
                            setApplyEmbeddedFontSizes(false)
                            val color = Settings.subtitleColor(ctx)
                            val bg = if (Settings.subtitleBackground(ctx)) 0x99000000.toInt() else AndroidColor.TRANSPARENT
                            setStyle(
                                CaptionStyleCompat(
                                    color,
                                    bg,
                                    AndroidColor.TRANSPARENT,
                                    CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                                    AndroidColor.BLACK,
                                    null,
                                )
                            )
                            setFractionalTextSize(0.0533f * (Settings.subtitleSize(ctx) / 100f))
                            setBottomPaddingFraction(subPositionPct / 100f)
                        }
                    },
                    update = { subView ->
                        subView.setBottomPaddingFraction(subPositionPct / 100f)
                        subView.setCues(
                            externalSubLinesState.map { line ->
                                androidx.media3.common.text.Cue.Builder().setText(line).build()
                            }
                        )
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Buffering / Loading
            if (isBufferingState && !inPipModeState && errorMessageState == null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    CircularProgressIndicator(color = AlderColors.Tungsten)
                    if (player.playbackState == Player.STATE_IDLE) {
                        Spacer(Modifier.height(10.dp))
                        Text(statusMessageState, color = AlderColors.TextPrimary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // Error overlay
            errorMessageState?.let { err ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(AlderColors.Surface.copy(alpha = 0.92f))
                        .padding(20.dp),
                ) {
                    Text(err, color = AlderColors.Error, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = { openCurrentSource(positionState) },
                            colors = ButtonDefaults.buttonColors(containerColor = AlderColors.Tungsten, contentColor = AlderColors.Base),
                        ) { Text(stringResource(R.string.action_retry)) }
                        TextButton(onClick = ::finish) { Text(stringResource(R.string.action_close)) }
                    }
                }
            }

            // Double-tap seek indicator
            seekFeedback?.let { label ->
                Surface(
                    color = AlderColors.Base.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleLarge,
                        color = AlderColors.Tungsten,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }
            }

            // Stremio-Kai-style Centered Brightness / Volume HUD
            gestureHud?.let { (isBrightness, level) ->
                val isAuto = isBrightness && level < 0f
                val pct = VolumeUi.clampPercent(kotlin.math.round(level * 100f).toInt())
                val isMuted = !isBrightness && (level <= 0.005f || pct <= 0)
                Surface(
                    color = Color(0xC60E1016),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .width(120.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        if (isBrightness) {
                            Icon(
                                imageVector = if (isAuto) Icons.Rounded.BrightnessAuto else Icons.Rounded.Brightness6,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(38.dp),
                            )
                        } else {
                            VolumeIconCanvas(
                                tier = VolumeUi.tier(pct, isMuted),
                                tint = Color.White,
                                modifier = Modifier.size(42.dp),
                            )
                        }
                        if (!isAuto) {
                            Spacer(Modifier.height(10.dp))
                            Box(
                                contentAlignment = Alignment.CenterStart,
                                modifier = Modifier.fillMaxWidth().height(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.5.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.22f)),
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(if (isMuted) 0f else (pct / 100f).coerceIn(0f, 1f))
                                        .height(3.5.dp)
                                        .clip(CircleShape)
                                        .background(Color.White),
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (isAuto) "Auto" else if (!isBrightness) VolumeUi.formatLabel(pct, isMuted) else "$pct%",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.94f),
                        )
                    }
                }
            }

            // Skip Intro / Outro Pill (auto-hides after 6s of active playback; × dismisses immediately)
            if (activeMarker != null && activeMarker.endMs != null && activeMarker.timeMs !in dismissedMarkerStarts && !inPipModeState && !locked) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .systemBarsPadding()
                        .padding(end = 24.dp, bottom = if (showControls) 96.dp else 24.dp),
                ) {
                    Button(
                        onClick = {
                            if (activeMarker.timeMs !in dismissedMarkerStarts) {
                                dismissedMarkerStarts.add(activeMarker.timeMs)
                            }
                            suppressNextSeekReset = true
                            val nextEp = nextEpisode()
                            if (activeMarker.type == MarkerType.CREDITS && nextEp != null) {
                                saveProgress(ended = true)
                                playEpisode(nextEp, binge = true)
                            } else {
                                val end = activeMarker.endMs
                                player.seekTo(end)
                                positionState = end
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AlderColors.Surface.copy(alpha = 0.9f),
                            contentColor = AlderColors.Tungsten,
                        ),
                    ) {
                        Text(
                            when (activeMarker.type) {
                                MarkerType.INTRO -> stringResource(R.string.player_skip_intro)
                                MarkerType.RECAP -> stringResource(R.string.player_skip_recap)
                                MarkerType.CREDITS -> stringResource(R.string.player_skip_credits)
                                MarkerType.CHAPTER -> stringResource(R.string.player_skip)
                            }
                        )
                    }
                    IconButton(
                        onClick = {
                            if (activeMarker.timeMs !in dismissedMarkerStarts) {
                                dismissedMarkerStarts.add(activeMarker.timeMs)
                            }
                        },
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(AlderColors.Base.copy(alpha = 0.8f)),
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = AlderColors.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // Touch Controls Overlay
            AnimatedVisibility(
                visible = showControls && !inPipModeState,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (locked) {
                    Box(modifier = Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
                        IconButton(
                            onClick = { locked = false },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .clip(CircleShape)
                                .background(AlderColors.Base.copy(alpha = 0.65f)),
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = stringResource(R.string.player_unlock), tint = AlderColors.Tungsten)
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to AlderColors.Base.copy(alpha = 0.72f),
                                    0.35f to Color.Transparent,
                                    0.65f to Color.Transparent,
                                    1f to AlderColors.Base.copy(alpha = 0.85f),
                                )
                            )
                            .systemBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        // Top Bar
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                        ) {
                            IconButton(onClick = ::finish) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.key_back), tint = AlderColors.TextPrimary)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = titleName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                episodeLabelState?.takeIf { it.isNotBlank() }?.let { epText ->
                                    Text(
                                        text = epText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFE0DBD2),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    val next = when (pictureFitState) {
                                        "fit" -> "zoom"
                                        "zoom" -> "stretch"
                                        else -> "fit"
                                    }
                                    pictureFitState = next
                                    Settings.setPictureFit(context, next)
                                    val fitLabel = context.getString(
                                        when (next) {
                                            "zoom" -> R.string.player_aspect_zoom
                                            "stretch" -> R.string.player_aspect_stretch
                                            else -> R.string.player_aspect_fit
                                        }
                                    )
                                    Toast.makeText(context, context.getString(R.string.player_aspect_toast, fitLabel), Toast.LENGTH_SHORT).show()
                                },
                            ) {
                                Icon(Icons.Rounded.AspectRatio, contentDescription = null, tint = AlderColors.TextPrimary)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                IconButton(onClick = ::enterPip) {
                                    Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = stringResource(R.string.player_pip), tint = AlderColors.TextPrimary)
                                }
                            }
                            IconButton(onClick = { locked = true }) {
                                Icon(Icons.Rounded.LockOpen, contentDescription = stringResource(R.string.player_lock), tint = AlderColors.TextPrimary)
                            }
                        }

                        // Center Playback Controls
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(28.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.align(Alignment.Center),
                        ) {
                            previousEpisode()?.let { prev ->
                                IconButton(onClick = { playEpisode(prev, binge = false) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Rounded.SkipPrevious, contentDescription = stringResource(R.string.player_prev_episode), tint = Color.White, modifier = Modifier.size(32.dp))
                                }
                            }
                            IconButton(
                                onClick = {
                                    val target = (player.currentPosition - 10_000L).coerceAtLeast(0L)
                                    player.seekTo(target)
                                    positionState = target
                                },
                                modifier = Modifier.size(52.dp),
                            ) {
                                Icon(Icons.Rounded.Replay10, contentDescription = stringResource(R.string.player_rewind_10), tint = Color.White, modifier = Modifier.size(36.dp))
                            }
                            Surface(
                                shape = CircleShape,
                                color = AlderColors.Tungsten,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        if (player.playWhenReady) {
                                            userPaused = true
                                            player.pause()
                                        } else {
                                            userPaused = false
                                            player.play()
                                        }
                                    },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (isBufferingState && playWhenReadyState) {
                                        CircularProgressIndicator(
                                            color = AlderColors.Base,
                                            strokeWidth = 3.dp,
                                            modifier = Modifier.size(30.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (playWhenReadyState) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = stringResource(if (playWhenReadyState) R.string.player_cd_pause else R.string.player_cd_play),
                                            tint = AlderColors.Base,
                                            modifier = Modifier.size(38.dp),
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = {
                                    val target = (player.currentPosition + 10_000L).coerceAtMost(durationState.coerceAtLeast(0L))
                                    player.seekTo(target)
                                    positionState = target
                                },
                                modifier = Modifier.size(52.dp),
                            ) {
                                Icon(Icons.Rounded.Forward10, contentDescription = stringResource(R.string.player_forward_10), tint = Color.White, modifier = Modifier.size(36.dp))
                            }
                            nextEpisode()?.let { next ->
                                IconButton(onClick = { playEpisode(next) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Rounded.SkipNext, contentDescription = stringResource(R.string.player_next_episode), tint = Color.White, modifier = Modifier.size(32.dp))
                                }
                            }
                        }

                        // Bottom Scrub Bar & Track/Source Actions
                        Column(
                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                        ) {
                            val displayPos = if (isScrubbing) scrubPosition else positionState
                            val maxDur = durationState.coerceAtLeast(1L)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = formatDurationMs(displayPos),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AlderColors.TextPrimary,
                                )
                                Slider(
                                    value = displayPos.toFloat().coerceIn(0f, maxDur.toFloat()),
                                    onValueChange = {
                                        isScrubbing = true
                                        scrubPosition = it.toLong()
                                    },
                                    onValueChangeFinished = {
                                        player.seekTo(scrubPosition)
                                        positionState = scrubPosition
                                        isScrubbing = false
                                    },
                                    valueRange = 0f..maxDur.toFloat(),
                                    colors = SliderDefaults.colors(
                                        thumbColor = AlderColors.Tungsten,
                                        activeTrackColor = AlderColors.Tungsten,
                                        inactiveTrackColor = AlderColors.TextTertiary.copy(alpha = 0.45f),
                                    ),
                                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                                )
                                Text(
                                    text = formatDurationMs(durationState),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AlderColors.TextSecondary,
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                TextButton(onClick = { showTracksSheet = true }) {
                                    Icon(Icons.Rounded.Subtitles, contentDescription = null, tint = AlderColors.TextPrimary, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.player_audio_subtitles), color = AlderColors.TextPrimary)
                                }
                                if (addonSubtitlesState.isNotEmpty() || currentTracksState.groups.any { it.type == C.TRACK_TYPE_TEXT }) {
                                    TextButton(
                                        onClick = {
                                            val wantCsv = Settings.subtitleLanguagesCsv(this@PlayerActivity)
                                            val activeCode = selectedSubLangCodeState
                                                ?: selectedAddonSubtitleState?.lang?.let { SmartSubtitlePicker.normalizeLang(it).first }
                                                ?: currentTracksState.groups.firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected }?.getTrackFormat(0)?.language?.let { SmartSubtitlePicker.normalizeLang(it).first }
                                                ?: Settings.titleSubLang(this@PlayerActivity, metaId)?.takeIf { it != "off" }
                                                ?: SmartSubtitlePicker.normalizeLang(wantCsv.split(',', ';').firstOrNull().orEmpty()).first
                                            val groups = SmartSubtitlePicker.groupByLanguage(addonSubtitlesState, wantCsv)
                                            val grp = groups.firstOrNull { it.code == activeCode }
                                            if (grp != null && grp.candidates.size > 1) {
                                                pickBestSubtitleForLanguage(grp, triedSubUrlsState)
                                            } else {
                                                android.widget.Toast.makeText(
                                                    this@PlayerActivity,
                                                    getString(R.string.player_no_alt_subs),
                                                    android.widget.Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        },
                                    ) {
                                        Text(stringResource(R.string.player_next_sub), color = AlderColors.TextPrimary)
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        val pickIntent = Intent(this@PlayerActivity, StreamsActivity::class.java)
                                            .putExtras(intent)
                                            .putExtra("pick", true)
                                            .putExtra("forResult", true)
                                        sourcePickerLauncher.launch(pickIntent)
                                    },
                                ) {
                                    Icon(Icons.Rounded.Tune, contentDescription = null, tint = AlderColors.TextPrimary, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.details_sources), color = AlderColors.TextPrimary)
                                }
                                Spacer(Modifier.weight(1f))
                                val barVolPct = VolumeUi.percentFromStream(
                                    audioManager.getStreamVolume(AudioManager.STREAM_MUSIC),
                                    maxVolume,
                                )
                                val barMuted = hardwareVolumeMuted || barVolPct <= 0
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    VolumeIconCanvas(
                                        tier = VolumeUi.tier(barVolPct, barMuted),
                                        tint = Color.White.copy(alpha = 0.9f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = if (barMuted) "0%" else "$barVolPct%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White.copy(alpha = 0.9f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showTracksSheet) {
            TracksAndSpeedSheet(
                tracks = currentTracksState,
                addonSubtitles = addonSubtitlesState,
                selectedAddonSubtitle = selectedAddonSubtitleState,
                preferredSubLang = Settings.subtitleLanguagesCsv(context),
                selectedSubLangCode = selectedSubLangCodeState,
                subPickerStatus = subPickerStatusState,
                subPickerBusy = subPickerBusyState,
                subDelayMs = subDelayMsState,
                subAutoSyncStatus = subAutoSyncStatusState,
                playbackSpeed = playbackSpeed,
                clearDialogue = clearDialogue,
                subPositionPct = subPositionPct,
                onSelectSubPosition = { pct ->
                    subPositionPct = pct
                    Settings.setSubtitlePosition(context, pct)
                },
                onSetSubDelayMs = { nextMs ->
                    val clamped = nextMs.coerceIn(-360_000L, 360_000L)
                    subDelayMsState = clamped
                    if (liveAutoSyncer.hasExternalSub) {
                        liveAutoSyncer.setManualDelay(clamped)
                        speechVadProcessor?.enabled = false
                        externalSubLinesState = liveAutoSyncer.activeLinesAt(player.currentPosition.coerceAtLeast(0L))
                    } else {
                        textRenderer?.offsetUs = clamped * 1000L
                    }
                },
                onResetSubDelay = {
                    subDelayMsState = 0L
                    textRenderer?.offsetUs = 0L
                    if (liveAutoSyncer.hasExternalSub) {
                        liveAutoSyncer.resetToZero()
                        speechVadProcessor?.enabled = false
                        externalSubLinesState = liveAutoSyncer.activeLinesAt(player.currentPosition.coerceAtLeast(0L))
                    }
                },
                onAutoSyncNow = {
                    subDelayMsState = 0L
                    if (liveAutoSyncer.hasExternalSub) {
                        liveAutoSyncer.forceResync()
                        configureAutoSyncAnchor(player.currentTracks)
                        externalSubLinesState = liveAutoSyncer.activeLinesAt(player.currentPosition.coerceAtLeast(0L))
                    } else {
                        textRenderer?.offsetUs = 0L
                        subAutoSyncStatusState = "Embedded subtitle (in sync)"
                    }
                },
                onSelectAudio = { group ->
                    trackSelector.parameters = trackSelector.buildUponParameters()
                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                        .build()
                },
                onSelectText = { group ->
                    deactivateExternalSubtitle()
                    if (group == null) {
                        Settings.setTitleSubLang(this, metaId, "off")
                        trackSelector.parameters = trackSelector.buildUponParameters()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            .build()
                    } else {
                        val code = group.getTrackFormat(0).language
                            ?.let { SmartSubtitlePicker.normalizeLang(it).first }
                            ?.takeIf { it != "und" }
                        if (code != null) Settings.setTitleSubLang(this, metaId, code)
                        trackSelector.parameters = trackSelector.buildUponParameters()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                            .build()
                    }
                },
                onSelectAddonSubtitle = { sub ->
                    val subCode = SmartSubtitlePicker.normalizeLang(sub.lang).first.takeIf { it != "und" }
                    if (subCode != null) Settings.setTitleSubLang(this, metaId, subCode)
                    Screen.pool.execute {
                        val content = runCatching {
                            if (sub.url.startsWith("file://")) {
                                java.io.File(Uri.parse(sub.url).path ?: return@runCatching null).readText(Charsets.UTF_8)
                            } else {
                                val (rawUrl, sencHint) = SubtitleDecoder.rawSubtitleUrl(sub.url)
                                fun dl(u: String): ByteArray {
                                    val conn = java.net.URL(u).openConnection() as java.net.HttpURLConnection
                                    conn.connectTimeout = 5_000
                                    conn.readTimeout = 6_000
                                    conn.setRequestProperty("User-Agent", "Alder/1.0")
                                    return conn.inputStream.use { it.readBytes() }.also { conn.disconnect() }
                                }
                                val bytes = if (rawUrl != sub.url) runCatching { dl(rawUrl) }.getOrElse { dl(sub.url) } else dl(sub.url)
                                SmartSubtitlePicker.verifyAndPrepare(bytes, durationState, lang = sub.lang, sencHint = sencHint).getOrNull()?.content
                            }
                        }.getOrNull()
                        runOnUiThread {
                            if (!isDestroyed && !content.isNullOrBlank()) {
                                activateExternalSubtitle(sub, content)
                            }
                        }
                    }
                },
                onPickLanguageSubtitle = { grp ->
                    triedSubUrlsState = emptySet()
                    pickBestSubtitleForLanguage(grp, emptySet())
                },
                onTryNextLanguageSubtitle = { grp ->
                    pickBestSubtitleForLanguage(grp, triedSubUrlsState)
                },
                onPickSubtitleFile = {
                    subtitleFileLauncher.launch(arrayOf("*/*"))
                },
                onSelectSpeed = { speed ->
                    playbackSpeed = speed
                    player.setPlaybackSpeed(speed)
                    Settings.pickedInPlayer(this, metaId, speed = speed)
                },
                onToggleDialogue = { on ->
                    clearDialogue = on
                    Settings.setClearDialogue(context, on)
                    dialogueAudioProcessor?.enabled = on
                },
                onDismiss = { showTracksSheet = false },
            )
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TracksAndSpeedSheet(
    tracks: Tracks,
    addonSubtitles: List<Subtitle>,
    selectedAddonSubtitle: Subtitle?,
    preferredSubLang: String?,
    selectedSubLangCode: String?,
    subPickerStatus: String,
    subPickerBusy: Boolean,
    subDelayMs: Long,
    subAutoSyncStatus: String,
    playbackSpeed: Float,
    clearDialogue: Boolean,
    subPositionPct: Int,
    onSelectSubPosition: (Int) -> Unit,
    onSetSubDelayMs: (Long) -> Unit,
    onResetSubDelay: () -> Unit,
    onAutoSyncNow: () -> Unit,
    onSelectAudio: (Tracks.Group) -> Unit,
    onSelectText: (Tracks.Group?) -> Unit,
    onSelectAddonSubtitle: (Subtitle) -> Unit,
    onPickLanguageSubtitle: (SmartSubtitlePicker.LanguageGroup) -> Unit,
    onTryNextLanguageSubtitle: (SmartSubtitlePicker.LanguageGroup) -> Unit,
    onPickSubtitleFile: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onToggleDialogue: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val audioGroups = remember(tracks) { tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO } }
    val textGroups = remember(tracks) { tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT } }
    val prefSubCodes = remember(preferredSubLang) {
        preferredSubLang
            ?.split(',', ';')
            ?.map { SmartSubtitlePicker.normalizeLang(it.trim()).first }
            ?.filter { it.isNotEmpty() && it != "und" }
            ?.toSet()
            .orEmpty()
    }
    val visibleTextGroups = remember(textGroups, prefSubCodes) {
        if (prefSubCodes.isEmpty()) textGroups
        else {
            val matched = textGroups.filter { g ->
                val lang = g.getTrackFormat(0).language
                g.isSelected || lang.isNullOrBlank() || SmartSubtitlePicker.normalizeLang(lang).first in prefSubCodes
            }
            matched.ifEmpty { textGroups }
        }
    }
    val langGroups = remember(addonSubtitles, preferredSubLang) {
        SmartSubtitlePicker.groupByLanguage(addonSubtitles, preferredSubLang)
    }
    val preferredLangGroups = remember(langGroups, preferredSubLang, selectedSubLangCode) {
        SmartSubtitlePicker.filterGroupsToPreferred(langGroups, preferredSubLang, selectedSubLangCode)
    }
    var subLangQuery by remember { mutableStateOf("") }
    val filteredLangGroups = remember(langGroups, preferredLangGroups, subLangQuery) {
        val q = subLangQuery.trim().lowercase(java.util.Locale.US)
        if (q.isEmpty()) preferredLangGroups
        else langGroups.filter { it.name.lowercase(java.util.Locale.US).contains(q) || it.code.lowercase(java.util.Locale.US).contains(q) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AlderColors.Surface,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(stringResource(R.string.player_playback_tracks), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.player_clear_dialogue), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(
                        checked = clearDialogue,
                        onCheckedChange = onToggleDialogue,
                        colors = SwitchDefaults.colors(checkedThumbColor = AlderColors.Base, checkedTrackColor = AlderColors.Tungsten),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.player_speed), style = MaterialTheme.typography.labelLarge, color = AlderColors.TextSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)) { spd ->
                        FilterChip(
                            selected = abs(playbackSpeed - spd) < 0.01f,
                            onClick = { onSelectSpeed(spd) },
                            label = { Text("${spd}x") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AlderColors.Tungsten,
                                selectedLabelColor = AlderColors.Base,
                            ),
                        )
                    }
                }
            }

            if (audioGroups.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.player_audio), style = MaterialTheme.typography.labelLarge, color = AlderColors.TextSecondary)
                }
                items(audioGroups) { g ->
                    val fmt = g.getTrackFormat(0)
                    val label = listOfNotNull(
                        fmt.language?.let { Languages.name(it) },
                        fmt.label?.takeIf { it.isNotBlank() },
                    ).distinct().joinToString(" · ").ifEmpty { stringResource(R.string.player_track_default) }
                    TrackOptionRow(label = label, selected = g.isSelected, onClick = { onSelectAudio(g) })
                }
            }

            item {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.player_subtitles), style = MaterialTheme.typography.labelLarge, color = AlderColors.TextSecondary)
            }
            item {
                val noneSelected = selectedAddonSubtitle == null && textGroups.none { it.isSelected }
                TrackOptionRow(label = stringResource(R.string.player_subtitles_off), selected = noneSelected, onClick = { onSelectText(null) })
            }
            items(visibleTextGroups) { g ->
                val fmt = g.getTrackFormat(0)
                val label = listOfNotNull(
                    fmt.language?.let { Languages.name(it) },
                    fmt.label?.takeIf { it.isNotBlank() },
                ).distinct().joinToString(" · ").ifEmpty { stringResource(R.string.player_subtitles) }
                TrackOptionRow(label = label, selected = selectedAddonSubtitle == null && g.isSelected, onClick = { onSelectText(g) })
            }
            if (langGroups.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.player_addon_subtitles), style = MaterialTheme.typography.labelLarge, color = AlderColors.TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = subLangQuery,
                        onValueChange = { subLangQuery = it },
                        placeholder = { Text(stringResource(R.string.player_sub_lang_filter)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (subPickerStatus.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                subPickerStatus,
                                style = MaterialTheme.typography.bodySmall,
                                color = AlderColors.Tungsten,
                                modifier = Modifier.weight(1f),
                            )
                            val activeGroup = langGroups.firstOrNull { it.code == selectedSubLangCode }
                            if (activeGroup != null && !subPickerBusy) {
                                TextButton(onClick = { onTryNextLanguageSubtitle(activeGroup) }) {
                                    Text(stringResource(R.string.player_sub_try_next))
                                }
                            }
                        }
                    }
                }
                items(filteredLangGroups) { grp ->
                    TrackOptionRow(
                        label = "${grp.name} (${grp.count})",
                        selected = selectedSubLangCode == grp.code,
                        onClick = { if (!subPickerBusy) onPickLanguageSubtitle(grp) },
                    )
                }
            }
            item {
                Spacer(Modifier.height(6.dp))
                androidx.compose.material3.OutlinedButton(
                    onClick = onPickSubtitleFile,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.player_load_subtitle_file))
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                var showDelayDialog by remember { mutableStateOf(false) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.player_sub_delay), style = MaterialTheme.typography.labelLarge, color = AlderColors.TextSecondary)
                        if (subAutoSyncStatus.isNotEmpty()) {
                            Text(subAutoSyncStatus, style = MaterialTheme.typography.bodySmall, color = AlderColors.Tungsten)
                        }
                    }
                    TextButton(onClick = onAutoSyncNow) {
                        Text(stringResource(R.string.player_sub_auto_sync))
                    }
                    TextButton(onClick = onResetSubDelay) {
                        Text(
                            stringResource(R.string.player_sub_reset),
                            color = if (subDelayMs != 0L) AlderColors.Tungsten else AlderColors.TextSecondary,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    androidx.compose.material3.OutlinedButton(
                        onClick = { onSetSubDelayMs(subDelayMs - 500L) },
                        modifier = Modifier.weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    ) { Text("-0.5s") }
                    androidx.compose.material3.OutlinedButton(
                        onClick = { onSetSubDelayMs(subDelayMs - 100L) },
                        modifier = Modifier.weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    ) { Text("-0.1s") }
                    androidx.compose.material3.OutlinedButton(
                        onClick = { showDelayDialog = true },
                        modifier = Modifier.weight(1.25f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    ) {
                        Text(
                            "%+.2fs".format(java.util.Locale.US, subDelayMs / 1000.0),
                            color = if (subDelayMs != 0L) AlderColors.Tungsten else AlderColors.TextPrimary,
                        )
                    }
                    androidx.compose.material3.OutlinedButton(
                        onClick = { onSetSubDelayMs(subDelayMs + 100L) },
                        modifier = Modifier.weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    ) { Text("+0.1s") }
                    androidx.compose.material3.OutlinedButton(
                        onClick = { onSetSubDelayMs(subDelayMs + 500L) },
                        modifier = Modifier.weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    ) { Text("+0.5s") }
                }
                if (showDelayDialog) {
                    var draft by remember(showDelayDialog) {
                        mutableStateOf(if (subDelayMs == 0L) "0" else "%.2f".format(java.util.Locale.US, subDelayMs / 1000.0))
                    }
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { showDelayDialog = false },
                        title = { Text(stringResource(R.string.player_sub_delay_type_title)) },
                        text = {
                            androidx.compose.material3.OutlinedTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                placeholder = { Text(stringResource(R.string.player_sub_delay_type_hint)) },
                                singleLine = true,
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val parsed = draft.replace(',', '.').toDoubleOrNull()
                                if (parsed != null) onSetSubDelayMs((parsed * 1000.0).toLong())
                                showDelayDialog = false
                            }) { Text(stringResource(R.string.player_sub_delay_apply)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showDelayDialog = false }) { Text(stringResource(R.string.action_cancel)) }
                        },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text("Subtitle Position", style = MaterialTheme.typography.labelLarge, color = AlderColors.TextSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(
                        listOf(
                            4 to "Bottom",
                            12 to "Default",
                            22 to "Raised",
                            45 to "Middle",
                            78 to "Top",
                        )
                    ) { (pct, label) ->
                        FilterChip(
                            selected = subPositionPct == pct,
                            onClick = { onSelectSubPosition(pct) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AlderColors.Tungsten,
                                selectedLabelColor = AlderColors.Base,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) AlderColors.SurfaceHighlight else AlderColors.SurfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) AlderColors.Tungsten else AlderColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = AlderColors.Tungsten, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun VolumeIconCanvas(
    tier: VolumeUi.VolumeTier,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    androidx.compose.foundation.Canvas(modifier = modifier) {
        val s = minOf(size.width, size.height) / 24f
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
            width = 1.9f * s,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
            join = androidx.compose.ui.graphics.StrokeJoin.Round,
        )
        val body = androidx.compose.ui.graphics.Path().apply {
            moveTo(11f * s, 5f * s)
            lineTo(6f * s, 9f * s)
            lineTo(2f * s, 9f * s)
            lineTo(2f * s, 15f * s)
            lineTo(6f * s, 15f * s)
            lineTo(11f * s, 19f * s)
            close()
        }
        drawPath(body, color = tint, style = stroke)

        if (tier == VolumeUi.VolumeTier.MUTED) {
            drawLine(
                color = tint,
                start = androidx.compose.ui.geometry.Offset(16f * s, 9f * s),
                end = androidx.compose.ui.geometry.Offset(22f * s, 15f * s),
                strokeWidth = 1.9f * s,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
            drawLine(
                color = tint,
                start = androidx.compose.ui.geometry.Offset(22f * s, 9f * s),
                end = androidx.compose.ui.geometry.Offset(16f * s, 15f * s),
                strokeWidth = 1.9f * s,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
        } else {
            drawArc(
                color = tint,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(10.5f * s, 8.3f * s),
                size = androidx.compose.ui.geometry.Size(5.3f * s, 7.4f * s),
                style = stroke,
            )
            if (tier == VolumeUi.VolumeTier.MEDIUM || tier == VolumeUi.VolumeTier.HIGH) {
                drawArc(
                    color = tint,
                    startAngle = -48f,
                    sweepAngle = 96f,
                    useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(11.5f * s, 5.8f * s),
                    size = androidx.compose.ui.geometry.Size(7.3f * s, 12.4f * s),
                    style = stroke,
                )
            }
            if (tier == VolumeUi.VolumeTier.HIGH) {
                drawArc(
                    color = tint,
                    startAngle = -50f,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(12.5f * s, 3.3f * s),
                    size = androidx.compose.ui.geometry.Size(9.3f * s, 17.4f * s),
                    style = stroke,
                )
            }
        }
    }
}
