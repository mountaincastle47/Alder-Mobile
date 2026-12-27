package dev.alder.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.alder.AddonsActivity
import dev.alder.Crashes
import dev.alder.ExternalPlayer
import dev.alder.Languages
import dev.alder.MetadataLanguages
import dev.alder.Profiles
import dev.alder.ProfilesActivity
import dev.alder.R
import dev.alder.Settings
import dev.alder.Updates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onSwitchProfile: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    val activeProfile = remember { Profiles.active(context) }

    var refreshTick by remember { mutableIntStateOf(0) }
    var activeDialog by remember { mutableStateOf<SettingChoiceSpec?>(null) }
    var showSubLangsDialog by remember { mutableStateOf(false) }
    var showMetaLangDialog by remember { mutableStateOf(false) }
    var showMdblistDialog by remember { mutableStateOf(false) }
    var checkingUpdate by remember { mutableStateOf(false) }

    val appLang = remember(refreshTick) { Settings.appLanguage(context) }
    val metaLang = remember(refreshTick) { Settings.metadataLanguage(context) }
    val maxHeight = remember(refreshTick) { Settings.maxHeight(context) }
    val maxSizeGb = remember(refreshTick) { Settings.maxSizeGb(context) }
    val hdrPref = remember(refreshTick) { Settings.hdrPref(context) }
    val releasePref = remember(refreshTick) { Settings.release(context) }
    val dubPref = remember(refreshTick) { Settings.dub(context) }
    val audioLang = remember(refreshTick) { Settings.audioLanguage(context) }
    val subPref = remember(refreshTick) { Settings.subPref(context) }
    val subLangs = remember(refreshTick) { Settings.subtitleLanguages(context) }
    val subSize = remember(refreshTick) { Settings.subtitleSize(context) }
    val subPos = remember(refreshTick) { Settings.subtitlePosition(context) }
    val subColor = remember(refreshTick) { Settings.subtitleColorName(context) }
    val alwaysList = remember(refreshTick) { Settings.alwaysList(context) }
    val streamSortOrder = remember(refreshTick) { Settings.streamSortOrder(context) }
    val disableP2P = remember(refreshTick) { Settings.disableP2P(context) }
    val autoSkipIntro = remember(refreshTick) { Settings.autoSkipIntro(context) }
    val autoSkipBinge = remember(refreshTick) { Settings.autoSkipBinge(context) }
    val autoSkipMode = remember(refreshTick) { Settings.autoSkipMode(context) }
    val autoSkipOutro = remember(refreshTick) { Settings.autoSkipOutro(context) }
    val autoSkipOutroBinge = remember(refreshTick) { Settings.autoSkipOutroBinge(context) }
    val autoSkipOutroMode = remember(refreshTick) { Settings.autoSkipOutroMode(context) }
    val decodeAudio = remember(refreshTick) { Settings.decodeAudio(context) }
    val clearDialogue = remember(refreshTick) { Settings.clearDialogue(context) }
    val blurThumbnails = remember(refreshTick) { Settings.blurThumbnails(context) }
    val heroEnabled = remember(refreshTick) { Settings.heroEnabled(context) }
    val oledMode = remember(refreshTick) { Settings.oledMode(context) }
    val uiScalePercent = remember(refreshTick) { Settings.uiScalePercent(context) }
    val ratingsPref = remember(refreshTick) { Settings.ratings(context) }
    val extPlayer = remember(refreshTick) { Settings.externalPlayer(context) }
    var shareStreams by remember(refreshTick) {
        mutableStateOf(activeProfile?.let { Profiles.sharesStreams(context, it.id) } ?: false)
    }

    val strLanguageTitle = stringResource(R.string.settings_language)
    val strLangSystem = stringResource(R.string.settings_language_system)
    val strLangEn = stringResource(R.string.settings_language_en)
    val strLangKo = stringResource(R.string.settings_language_ko)

    val strNoLimit = stringResource(R.string.settings_no_limit)
    val strMaxResolution = stringResource(R.string.settings_max_resolution)
    val strMaxFileSize = stringResource(R.string.settings_max_file_size)
    val strHdrPref = stringResource(R.string.settings_hdr_pref)
    val strHdrDv = stringResource(R.string.settings_hdr_dv)
    val strHdr10 = stringResource(R.string.settings_hdr_hdr10)
    val strHdrSdr = stringResource(R.string.settings_hdr_sdr)
    val strAddonOrder = stringResource(R.string.settings_addon_order)
    val strReleaseType = stringResource(R.string.settings_release_type)
    val strNoPref = stringResource(R.string.settings_no_pref)
    val strRemux = stringResource(R.string.settings_release_remux)
    val strEncode = stringResource(R.string.settings_release_encode)
    val strWeb = stringResource(R.string.settings_release_web)
    val strVideoPlayer = stringResource(R.string.settings_video_player)
    val strBuiltInPlayer = stringResource(R.string.settings_builtin_player)
    val strPrefAudio = stringResource(R.string.settings_preferred_audio)
    val strDubPref = stringResource(R.string.settings_dub_pref)
    val strDubOriginal = stringResource(R.string.settings_dub_original)
    val strDubMine = stringResource(R.string.settings_dub_mine)
    val strSubtitles = stringResource(R.string.player_subtitles)
    val strSubOn = stringResource(R.string.settings_sub_on)
    val strSubForeign = stringResource(R.string.settings_sub_foreign)
    val strSubOff = stringResource(R.string.settings_sub_off)
    val strSubLang = stringResource(R.string.settings_sub_lang)
    val strSubSize = stringResource(R.string.settings_sub_size)
    val strSubColor = stringResource(R.string.settings_sub_color)
    val strColorWhite = stringResource(R.string.settings_color_white)
    val strColorWarmWhite = stringResource(R.string.settings_color_warm_white)
    val strColorYellow = stringResource(R.string.settings_color_yellow)
    val strColorCyan = stringResource(R.string.settings_color_cyan)
    val strColorGray = stringResource(R.string.settings_color_gray)
    val strRatings = stringResource(R.string.settings_ratings)
    val strRatingsBoth = stringResource(R.string.settings_ratings_both)

    LazyColumn(
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
            start = 16.dp,
            end = 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Text(
                text = stringResource(R.string.menu_settings),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }

        // Profile Card
        item {
            Surface(
                color = AlderColors.SurfaceElevated,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.5.dp, AlderColors.Outline, RoundedCornerShape(16.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSwitchProfile()
                                context.startActivity(
                                    Intent(context, ProfilesActivity::class.java).putExtra("pick", true)
                                )
                            },
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(activeProfile?.color ?: Profiles.COLORS[0])),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = activeProfile?.name?.take(1)?.uppercase() ?: "A",
                                style = MaterialTheme.typography.titleLarge,
                                color = AlderColors.Base,
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeProfile?.name ?: stringResource(R.string.nav_profile),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = stringResource(R.string.settings_switch_manage),
                                style = MaterialTheme.typography.bodySmall,
                                color = AlderColors.TextSecondary,
                            )
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = AlderColors.TextSecondary)
                    }
                    if (activeProfile != null && Profiles.all(context).size > 1) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = AlderColors.Outline)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.settings_share_streams), style = MaterialTheme.typography.titleSmall)
                                Text(
                                    stringResource(R.string.settings_share_streams_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AlderColors.TextSecondary,
                                )
                            }
                            Switch(
                                checked = shareStreams,
                                onCheckedChange = { on ->
                                    shareStreams = on
                                    Profiles.setSharesStreams(context, activeProfile.id, on)
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = AlderColors.Base,
                                    checkedTrackColor = AlderColors.Tungsten,
                                ),
                            )
                        }
                    }
                }
            }
        }

        // Add-ons shortcut
        item {
            SettingsActionCard(
                icon = Icons.Rounded.Extension,
                title = stringResource(R.string.my_addons),
                subtitle = stringResource(R.string.settings_my_addons_desc),
                onClick = { context.startActivity(Intent(context, AddonsActivity::class.java)) },
            )
        }

        // Language switcher
        item {
            val currentLangLabel = when {
                appLang.startsWith("ko", ignoreCase = true) -> strLangKo
                appLang.startsWith("en", ignoreCase = true) -> strLangEn
                else -> strLangSystem
            }
            SettingsActionCard(
                icon = Icons.Rounded.Language,
                title = "$strLanguageTitle / 언어",
                subtitle = currentLangLabel,
                onClick = {
                    val selectedKey = when {
                        appLang.startsWith("ko", ignoreCase = true) -> "ko"
                        appLang.startsWith("en", ignoreCase = true) -> "en"
                        else -> ""
                    }
                    activeDialog = SettingChoiceSpec(
                        title = "$strLanguageTitle / 언어",
                        options = listOf(
                            "" to strLangSystem,
                            "en" to strLangEn,
                            "ko" to strLangKo,
                        ),
                        current = selectedKey,
                    ) { v ->
                        Settings.setAppLanguage(context, v as String)
                        refreshTick++
                    }
                },
            )
        }

        // Metadata language picker
        item {
            val followLabel = stringResource(R.string.setting_metadata_language_follow)
            SettingsActionCard(
                icon = Icons.Rounded.Language,
                title = stringResource(R.string.setting_metadata_language),
                subtitle = MetadataLanguages.labelFor(metaLang, followLabel),
                onClick = { showMetaLangDialog = true },
            )
        }

        // Playback & Streams
        item {
            SettingsSectionTitle(stringResource(R.string.settings_sec_playback))
            SettingsGroupCard {
                SettingValueRow(
                    title = strMaxResolution,
                    value = when (maxHeight) {
                        2160 -> "4K (2160p)"
                        1080 -> "1080p"
                        720 -> "720p"
                        else -> strNoLimit
                    },
                    onClick = {
                        activeDialog = SettingChoiceSpec(
                            title = strMaxResolution,
                            options = listOf(0 to strNoLimit, 2160 to "4K (2160p)", 1080 to "1080p", 720 to "720p"),
                            current = maxHeight,
                        ) { v ->
                            prefs.edit().putInt("maxHeight", v as Int).apply()
                            refreshTick++
                        }
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = strMaxFileSize,
                    value = if (maxSizeGb == 0) strNoLimit else "$maxSizeGb GB",
                    onClick = {
                        activeDialog = SettingChoiceSpec(
                            title = strMaxFileSize,
                            options = listOf(0 to strNoLimit, 5 to "5 GB", 10 to "10 GB", 20 to "20 GB", 40 to "40 GB", 80 to "80 GB"),
                            current = maxSizeGb,
                        ) { v ->
                            prefs.edit().putInt("maxSizeGb", v as Int).apply()
                            refreshTick++
                        }
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = strHdrPref,
                    value = when (hdrPref) {
                        "dv" -> strHdrDv
                        "hdr10" -> strHdr10
                        "off" -> strHdrSdr
                        else -> strAddonOrder
                    },
                    onClick = {
                        activeDialog = SettingChoiceSpec(
                            title = strHdrPref,
                            options = listOf("" to strAddonOrder, "dv" to strHdrDv, "hdr10" to strHdr10, "off" to strHdrSdr),
                            current = hdrPref,
                        ) { v ->
                            prefs.edit().putString("hdrPref", v as String).apply()
                            refreshTick++
                        }
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = strReleaseType,
                    value = when (releasePref) {
                        "remux" -> strRemux
                        "encode" -> strEncode
                        "web" -> strWeb
                        else -> strNoPref
                    },
                    onClick = {
                        activeDialog = SettingChoiceSpec(
                            title = strReleaseType,
                            options = listOf("" to strNoPref, "remux" to strRemux, "encode" to strEncode, "web" to strWeb),
                            current = releasePref,
                        ) { v ->
                            prefs.edit().putString(Settings.profileKey(context, "release"), v as String).apply()
                            refreshTick++
                        }
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingSwitchRow(
                    title = stringResource(R.string.settings_always_source),
                    subtitle = stringResource(R.string.settings_always_source_desc),
                    checked = alwaysList,
                    onCheckedChange = {
                        prefs.edit().putBoolean("alwaysList", it).apply()
                        refreshTick++
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingSwitchRow(
                    title = stringResource(R.string.settings_auto_switch_buffer),
                    subtitle = stringResource(R.string.settings_auto_switch_buffer_desc),
                    checked = remember(refreshTick) { Settings.autoSwitchOnBuffer(context) },
                    onCheckedChange = {
                        Settings.setAutoSwitchOnBuffer(context, it)
                        refreshTick++
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = strVideoPlayer,
                    value = extPlayer?.let { pkg ->
                        ExternalPlayer.installed(context).firstOrNull { it.first == pkg }?.second ?: pkg
                    } ?: strBuiltInPlayer,
                    onClick = {
                        val players = listOf("" to strBuiltInPlayer) + ExternalPlayer.installed(context)
                        activeDialog = SettingChoiceSpec(
                            title = strVideoPlayer,
                            options = players,
                            current = extPlayer ?: "",
                        ) { v ->
                            prefs.edit().putString("videoPlayer", v as String).apply()
                            refreshTick++
                        }
                    },
                )
            }
        }

        // Audio & Subtitles
        item {
            SettingsSectionTitle(stringResource(R.string.settings_sec_audio_sub))
            SettingsGroupCard {
                SettingValueRow(
                    title = strPrefAudio,
                    value = Languages.name(audioLang),
                    onClick = {
                        val langs = (listOf("ko", "en") + Languages.all).distinct().map { it to Languages.name(it) }
                        activeDialog = SettingChoiceSpec(
                            title = strPrefAudio,
                            options = langs,
                            current = audioLang,
                        ) { v ->
                            prefs.edit().putString(Settings.profileKey(context, "audioLang"), v as String).apply()
                            refreshTick++
                        }
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = strDubPref,
                    value = when (dubPref) {
                        "original" -> strDubOriginal
                        "mine" -> strDubMine
                        else -> strNoPref
                    },
                    onClick = {
                        activeDialog = SettingChoiceSpec(
                            title = strDubPref,
                            options = listOf("" to strNoPref, "original" to strDubOriginal, "mine" to strDubMine),
                            current = dubPref,
                        ) { v ->
                            prefs.edit().putString(Settings.profileKey(context, "dub"), v as String).apply()
                            refreshTick++
                        }
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingSwitchRow(
                    title = stringResource(R.string.player_clear_dialogue),
                    subtitle = stringResource(R.string.settings_dialogue_desc),
                    checked = clearDialogue,
                    onCheckedChange = {
                        Settings.setClearDialogue(context, it)
                        refreshTick++
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = "Stream Picking Order",
                    value = when (streamSortOrder) {
                        "size_quality" -> "Largest → Quality"
                        "quality_smallest" -> "Quality → Smallest"
                        "addon_order" -> "Add-on order"
                        else -> "Quality → Largest"
                    },
                    onClick = {
                        activeDialog = SettingChoiceSpec(
                            title = "Stream Picking Order",
                            options = listOf(
                                "quality_size" to "Cached → Highest Quality → Largest Size",
                                "size_quality" to "Cached → Largest Size → Highest Quality",
                                "quality_smallest" to "Cached → Highest Quality → Smallest Size",
                                "addon_order" to "Cached → Add-on Order",
                            ),
                            current = streamSortOrder,
                        ) { v ->
                            Settings.setStreamSortOrder(context, v as String)
                            refreshTick++
                        }
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingSwitchRow(
                    title = "Disable P2P / Torrent Streaming",
                    subtitle = "Only show and play direct HTTP / Debrid streams",
                    checked = disableP2P,
                    onCheckedChange = {
                        Settings.setDisableP2P(context, it)
                        refreshTick++
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingSwitchRow(
                    title = "Auto-Skip Intros While Binge-Watching",
                    subtitle = "Netflix-style: automatically skip intros when advancing to the next episode",
                    checked = autoSkipBinge,
                    onCheckedChange = {
                        Settings.setAutoSkipBinge(context, it)
                        refreshTick++
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingSwitchRow(
                    title = "Always Auto-Skip Intros",
                    subtitle = "Automatically skip intros even on the first episode you start",
                    checked = autoSkipIntro,
                    onCheckedChange = {
                        Settings.setAutoSkipIntro(context, it)
                        refreshTick++
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = "Auto-Skip Source",
                    value = if (autoSkipMode == "verified_and_auto") "Verified + Auto" else "Verified only",
                    onClick = {
                        activeDialog = SettingChoiceSpec(
                            title = "Auto-Skip Source",
                            options = listOf(
                                "verified_only" to "Verified Intros Only (IntroDB)",
                                "verified_and_auto" to "Verified + Automatic Detection",
                            ),
                            current = autoSkipMode,
                        ) { v ->
                            Settings.setAutoSkipMode(context, v as String)
                            refreshTick++
                        }
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingSwitchRow(
                    title = "Auto-Skip Outros While Binge-Watching",
                    subtitle = "Netflix-style: jump to the next episode when credits start during a binge",
                    checked = autoSkipOutroBinge,
                    onCheckedChange = {
                        Settings.setAutoSkipOutroBinge(context, it)
                        refreshTick++
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingSwitchRow(
                    title = "Always Auto-Skip Outros",
                    subtitle = "Automatically advance on credits even on the first episode",
                    checked = autoSkipOutro,
                    onCheckedChange = {
                        Settings.setAutoSkipOutro(context, it)
                        refreshTick++
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = "Auto-Skip Outro Source",
                    value = if (autoSkipOutroMode == "verified_and_auto") "Verified + Auto" else "Verified only",
                    onClick = {
                        activeDialog = SettingChoiceSpec(
                            title = "Auto-Skip Outro Source",
                            options = listOf(
                                "verified_only" to "Verified Outros Only (IntroDB)",
                                "verified_and_auto" to "Verified + Automatic Detection",
                            ),
                            current = autoSkipOutroMode,
                        ) { v ->
                            Settings.setAutoSkipOutroMode(context, v as String)
                            refreshTick++
                        }
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingSwitchRow(
                    title = stringResource(R.string.settings_software_audio),
                    subtitle = stringResource(R.string.settings_software_audio_desc),
                    checked = decodeAudio,
                    onCheckedChange = {
                        prefs.edit().putBoolean("decodeAudio", it).apply()
                        refreshTick++
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = strSubtitles,
                    value = when (subPref) {
                        "foreign" -> strSubForeign
                        "off" -> strSubOff
                        else -> strSubOn
                    },
                    onClick = {
                        activeDialog = SettingChoiceSpec(
                            title = strSubtitles,
                            options = listOf("on" to strSubOn, "foreign" to strSubForeign, "off" to strSubOff),
                            current = subPref,
                        ) { v ->
                            prefs.edit().putString(Settings.profileKey(context, "subPref"), v as String).apply()
                            refreshTick++
                        }
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = strSubLang,
                    value = subLangs.joinToString(", ") { Languages.name(it) },
                    onClick = { showSubLangsDialog = true },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = strSubSize,
                    value = "$subSize%",
                    onClick = {
                        activeDialog = SettingChoiceSpec(
                            title = strSubSize,
                            options = listOf(75 to "75%", 100 to "100%", 125 to "125%", 150 to "150%"),
                            current = subSize,
                        ) { v ->
                            Settings.setSubtitleSize(context, v as Int)
                            refreshTick++
                        }
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = strSubColor,
                    value = when (subColor) {
                        "warm_white" -> strColorWarmWhite
                        "yellow" -> strColorYellow
                        "cyan" -> strColorCyan
                        "gray" -> strColorGray
                        else -> strColorWhite
                    },
                    onClick = {
                        activeDialog = SettingChoiceSpec(
                            title = strSubColor,
                            options = listOf(
                                "white" to strColorWhite,
                                "warm_white" to strColorWarmWhite,
                                "yellow" to strColorYellow,
                                "cyan" to strColorCyan,
                                "gray" to strColorGray,
                            ),
                            current = subColor,
                        ) { v ->
                            Settings.setSubtitleColor(context, v as String)
                            refreshTick++
                        }
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = "Subtitle Position",
                    value = when {
                        subPos <= 6 -> "Bottom ($subPos%)"
                        subPos <= 16 -> "Default ($subPos%)"
                        subPos <= 30 -> "Raised ($subPos%)"
                        subPos <= 60 -> "Middle ($subPos%)"
                        else -> "Top ($subPos%)"
                    },
                    onClick = {
                        activeDialog = SettingChoiceSpec(
                            title = "Subtitle Position",
                            options = listOf(
                                4 to "Bottom (4%)",
                                12 to "Default (12%)",
                                22 to "Raised (22%)",
                                45 to "Middle (45%)",
                                78 to "Top (78%)",
                            ),
                            current = subPos,
                        ) { v ->
                            Settings.setSubtitlePosition(context, v as Int)
                            refreshTick++
                        }
                    },
                )
            }
        }

        // Display & Ratings
        item {
            val strUiScale = stringResource(R.string.settings_ui_scale)
            val strUiScaleDesc = stringResource(R.string.settings_ui_scale_desc)
            val strUiScaleRec = stringResource(R.string.settings_ui_scale_recommended)
            SettingsSectionTitle(stringResource(R.string.settings_sec_display))
            SettingsGroupCard {
                SettingValueRow(
                    title = strUiScale,
                    subtitle = strUiScaleDesc,
                    value = if (uiScalePercent == 100) strUiScaleRec else "$uiScalePercent%",
                    onClick = {
                        activeDialog = SettingChoiceSpec(
                            title = strUiScale,
                            options = Settings.UI_SCALE_STEPS.map { pct ->
                                pct to if (pct == 100) strUiScaleRec else "$pct%"
                            },
                            current = uiScalePercent,
                        ) { v ->
                            Settings.setUiScalePercent(context, v as Int)
                            refreshTick++
                        }
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingSwitchRow(
                    title = stringResource(R.string.settings_blur_thumbs),
                    subtitle = stringResource(R.string.settings_blur_thumbs_desc),
                    checked = blurThumbnails,
                    onCheckedChange = {
                        prefs.edit().putBoolean(Settings.profileKey(context, "blurThumbnails"), it).apply()
                        refreshTick++
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingSwitchRow(
                    title = "Featured Hero Banner",
                    subtitle = "Show large featured title banner at the top of Home",
                    checked = heroEnabled,
                    onCheckedChange = {
                        Settings.setHeroEnabled(context, it)
                        refreshTick++
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingSwitchRow(
                    title = "OLED Pure Black Mode",
                    subtitle = "Use true #000000 background for AMOLED displays",
                    checked = oledMode,
                    onCheckedChange = {
                        Settings.setOledMode(context, it)
                        refreshTick++
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = strRatings,
                    value = when (ratingsPref) {
                        "letterboxd" -> "Letterboxd"
                        "both" -> strRatingsBoth
                        "off" -> "Off"
                        else -> "IMDb"
                    },
                    onClick = {
                        activeDialog = SettingChoiceSpec(
                            title = strRatings,
                            options = listOf(
                                "imdb" to "IMDb",
                                "letterboxd" to "Letterboxd",
                                "both" to strRatingsBoth,
                                "off" to "Off (Hide ratings)",
                            ),
                            current = ratingsPref,
                        ) { v ->
                            prefs.edit().putString("ratings", v as String).apply()
                            refreshTick++
                        }
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingSwitchRow(
                    title = "Poster Ratings Bar (RPDB)",
                    subtitle = "Show IMDb, Metacritic, and Rotten Tomatoes badges on every poster",
                    checked = Settings.posterRatings(context) && ratingsPref != "off",
                    onCheckedChange = {
                        Settings.setPosterRatings(context, it)
                        refreshTick++
                    },
                )
                HorizontalDivider(color = AlderColors.Outline)
                SettingValueRow(
                    title = stringResource(R.string.settings_mdblist_key),
                    value = if (Settings.mdblistKey(context).isBlank()) stringResource(R.string.settings_not_set)
                    else stringResource(R.string.settings_configured),
                    onClick = { showMdblistDialog = true },
                )
            }
        }

        // About & Updates
        item {
            SettingsSectionTitle(stringResource(R.string.settings_sec_about))
            SettingsGroupCard {
                SettingValueRow(
                    title = stringResource(R.string.settings_version),
                    value = Updates.mine(context).ifEmpty { "1.4" },
                    onClick = {},
                )
                HorizontalDivider(color = AlderColors.Outline)
                ListItem(
                    headlineContent = {
                        Text(
                            if (checkingUpdate) stringResource(R.string.settings_checking_updates)
                            else stringResource(R.string.settings_check_updates)
                        )
                    },
                    leadingContent = { Icon(Icons.Rounded.SystemUpdate, null, tint = AlderColors.Tungsten) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable(enabled = !checkingUpdate) {
                        checkingUpdate = true
                        scope.launch {
                            val release = withContext(Dispatchers.IO) { Updates.latest(context) }
                            checkingUpdate = false
                            val msg = if (release != null && release.apk.isNotEmpty()) {
                                context.getString(R.string.settings_update_available, release.version)
                            } else {
                                context.getString(R.string.settings_up_to_date)
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    },
                )
                if (Crashes.sendable(context)) {
                    HorizontalDivider(color = AlderColors.Outline)
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.settings_send_crash)) },
                        leadingContent = { Icon(Icons.Rounded.BugReport, null, tint = AlderColors.Error) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { runCatching { Crashes.send(context) }.isSuccess }
                                Toast.makeText(
                                    context,
                                    context.getString(if (ok) R.string.settings_crash_sent else R.string.settings_crash_failed),
                                    Toast.LENGTH_SHORT,
                                ).show()
                                refreshTick++
                            }
                        },
                    )
                }
            }
        }
    }

    activeDialog?.let { spec ->
        AlertDialog(
            onDismissRequest = { activeDialog = null },
            containerColor = AlderColors.Surface,
            title = { Text(spec.title) },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(spec.options) { (value, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    spec.onSelect(value)
                                    activeDialog = null
                                }
                                .padding(vertical = 8.dp),
                        ) {
                            RadioButton(
                                selected = value == spec.current,
                                onClick = {
                                    spec.onSelect(value)
                                    activeDialog = null
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = AlderColors.Tungsten),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activeDialog = null }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }

    if (showMetaLangDialog) {
        val followLabel = stringResource(R.string.setting_metadata_language_follow)
        var query by remember { mutableStateOf("") }
        val filtered = remember(query) { MetadataLanguages.filter(query) }
        AlertDialog(
            onDismissRequest = { showMetaLangDialog = false },
            containerColor = AlderColors.Surface,
            title = { Text(stringResource(R.string.setting_metadata_language)) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.setting_metadata_language_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = AlderColors.TextSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text("Search language…") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
                        items(filtered) { entry ->
                            val isSelected = entry.tag.equals(metaLang, ignoreCase = true) ||
                                (entry.tag.isEmpty() && metaLang.isEmpty())
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        Settings.setMetadataLanguage(context, entry.tag)
                                        refreshTick++
                                        showMetaLangDialog = false
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                            ) {
                                Text(
                                    text = if (entry.tag.isEmpty()) followLabel else entry.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (isSelected) AlderColors.Tungsten else AlderColors.TextPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                if (isSelected) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = AlderColors.Tungsten)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMetaLangDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }

    if (showSubLangsDialog) {
        val currentSelected = subLangs
        val orderedCodes = remember(currentSelected) {
            (currentSelected + listOf("en", "ko", "fr") + Languages.all).distinct()
        }
        AlertDialog(
            onDismissRequest = { showSubLangsDialog = false },
            containerColor = AlderColors.Surface,
            title = { Text(strSubLang) },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(orderedCodes) { code ->
                        val selIdx = currentSelected.indexOf(code)
                        val isSelected = selIdx >= 0
                        val toggle = {
                            val next = if (isSelected) {
                                if (currentSelected.size <= 1) currentSelected else currentSelected.filterNot { it == code }
                            } else {
                                currentSelected + code
                            }
                            Settings.setSubtitleLanguages(context, next)
                            refreshTick++
                        }
                        val move: (Int) -> Unit = { delta ->
                            val target = selIdx + delta
                            if (selIdx >= 0 && target in currentSelected.indices) {
                                val next = currentSelected.toMutableList()
                                next[selIdx] = next[target].also { next[target] = next[selIdx] }
                                Settings.setSubtitleLanguages(context, next)
                                refreshTick++
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { toggle() }
                                .padding(vertical = 4.dp),
                        ) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { toggle() },
                                colors = CheckboxDefaults.colors(checkedColor = AlderColors.Tungsten),
                            )
                            if (isSelected) {
                                Text(
                                    "#${selIdx + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AlderColors.Tungsten,
                                    modifier = Modifier.padding(end = 6.dp),
                                )
                            }
                            Text(
                                Languages.name(code),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            if (isSelected) {
                                IconButton(
                                    onClick = { move(-1) },
                                    enabled = selIdx > 0,
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = null)
                                }
                                IconButton(
                                    onClick = { move(1) },
                                    enabled = selIdx < currentSelected.lastIndex,
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubLangsDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }

    if (showMdblistDialog) {
        var keyText by remember { mutableStateOf(Settings.mdblistKey(context)) }
        var verifying by remember { mutableStateOf(false) }
        var verifyError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { if (!verifying) showMdblistDialog = false },
            containerColor = AlderColors.Surface,
            title = { Text(stringResource(R.string.settings_mdblist_key)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = keyText,
                        onValueChange = {
                            keyText = it
                            verifyError = null
                        },
                        label = { Text(stringResource(R.string.settings_api_key)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (verifyError != null) {
                        Text(
                            text = verifyError ?: "",
                            color = AlderColors.Error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !verifying,
                    onClick = {
                        val trimmed = keyText.trim()
                        if (trimmed.isEmpty()) {
                            Settings.setMdblistKey(context, "")
                            showMdblistDialog = false
                            refreshTick++
                            return@TextButton
                        }
                        verifying = true
                        verifyError = null
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    val raw = dev.alder.Http.get(
                                        "https://api.mdblist.com/imdb/movie/tt0111161?apikey=${android.net.Uri.encode(trimmed)}",
                                        timeoutMs = 6_000,
                                    )
                                    val obj = org.json.JSONObject(raw)
                                    !obj.has("error")
                                }.getOrDefault(false)
                            }
                            verifying = false
                            if (ok) {
                                Settings.setMdblistKey(context, trimmed)
                                showMdblistDialog = false
                                refreshTick++
                            } else {
                                verifyError = "Invalid MDBList API key"
                            }
                        }
                    },
                ) {
                    Text(
                        text = if (verifying) "Verifying…" else stringResource(R.string.action_save),
                        color = AlderColors.Tungsten,
                    )
                }
            },
            dismissButton = {
                TextButton(enabled = !verifying, onClick = { showMdblistDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

private class SettingChoiceSpec(
    val title: String,
    val options: List<Pair<Any, String>>,
    val current: Any,
    val onSelect: (Any) -> Unit,
)

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = AlderColors.Tungsten,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 6.dp),
    )
}

@Composable
private fun SettingsGroupCard(content: @Composable () -> Unit) {
    Surface(
        color = AlderColors.SurfaceElevated,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, AlderColors.Outline, RoundedCornerShape(16.dp)),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun SettingsActionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        color = AlderColors.SurfaceElevated,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .border(0.5.dp, AlderColors.Outline, RoundedCornerShape(16.dp)),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(16.dp),
        ) {
            Icon(icon, contentDescription = null, tint = AlderColors.Tungsten)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AlderColors.TextSecondary)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = AlderColors.TextSecondary)
        }
    }
}

@Composable
private fun SettingValueRow(
    title: String,
    value: String,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    if (AlderColors.uiScalePercent >= 175 || value.length > 22) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = AlderColors.TextSecondary,
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = AlderColors.Tungsten,
            )
        }
        return
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = AlderColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = AlderColors.Tungsten,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AlderColors.TextSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AlderColors.Base,
                checkedTrackColor = AlderColors.Tungsten,
            ),
        )
    }
}
