package dev.alder.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.net.http.HttpResponseCache
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.alder.Http
import dev.alder.Settings
import dev.alder.Updates
import java.io.File
import java.util.Locale

object AlderColors {
    var oledEnabled by mutableStateOf(false)
    var uiScalePercent by mutableIntStateOf(100)

    val Base: Color get() = if (oledEnabled) Color(0xFF000000) else Color(0xFF0E0C0A)
    val Surface: Color get() = if (oledEnabled) Color(0xFF000000) else Color(0xFF171411)
    val SurfaceElevated: Color get() = if (oledEnabled) Color(0xFF0C0C0C) else Color(0xFF211D18)
    val SurfaceHighlight: Color get() = if (oledEnabled) Color(0xFF181818) else Color(0xFF2C2721)
    val Tungsten = Color(0xFFF3D9B1)
    val TungstenMuted = Color(0xFFC9A87A)
    val Sage = Color(0xFF8FA39A)
    val TextPrimary = Color(0xFFF3EEE6)
    val TextSecondary = Color(0xFFB5AEA3)
    val TextTertiary = Color(0xFF7D766D)
    val Error = Color(0xFFE06C75)
    val Outline = Color(0xFF332D26)
}

private var cachedSerif: FontFamily? = null
private var cachedSans: FontFamily? = null

fun alderSerifFont(context: Context): FontFamily =
    cachedSerif ?: runCatching {
        FontFamily(Font("fonts/instrument_serif.ttf", context.assets))
    }.getOrDefault(FontFamily.Serif).also { cachedSerif = it }

fun alderSansFont(context: Context): FontFamily =
    cachedSans ?: runCatching {
        FontFamily(Font("fonts/inter.ttf", context.assets))
    }.getOrDefault(FontFamily.SansSerif).also { cachedSans = it }

@Composable
fun AlderTheme(
    context: Context = androidx.compose.ui.platform.LocalContext.current,
    oledMode: Boolean = Settings.oledMode(context),
    maxScalePercent: Int = 225,
    content: @Composable () -> Unit,
) {
    LaunchedEffect(oledMode) {
        AlderColors.oledEnabled = oledMode
    }
    LaunchedEffect(context) {
        AlderColors.uiScalePercent = Settings.uiScalePercent(context)
    }
    val baseDensity = LocalDensity.current
    val effectiveScale = Settings.normalizeUiScale(AlderColors.uiScalePercent).coerceAtMost(maxScalePercent) / 100f
    val serif = alderSerifFont(context)
    val sans = alderSansFont(context)
    val scheme = darkColorScheme(
        primary = AlderColors.Tungsten,
        onPrimary = AlderColors.Base,
        primaryContainer = AlderColors.SurfaceHighlight,
        onPrimaryContainer = AlderColors.Tungsten,
        secondary = AlderColors.Sage,
        onSecondary = AlderColors.Base,
        secondaryContainer = AlderColors.SurfaceElevated,
        onSecondaryContainer = AlderColors.TextPrimary,
        background = AlderColors.Base,
        onBackground = AlderColors.TextPrimary,
        surface = AlderColors.Surface,
        onSurface = AlderColors.TextPrimary,
        surfaceVariant = AlderColors.SurfaceElevated,
        onSurfaceVariant = AlderColors.TextSecondary,
        outline = AlderColors.Outline,
        error = AlderColors.Error,
        onError = AlderColors.Base,
    )
    val typography = Typography(
        displaySmall = TextStyle(fontFamily = serif, fontSize = 34.sp, lineHeight = 40.sp, color = AlderColors.TextPrimary),
        headlineMedium = TextStyle(fontFamily = serif, fontSize = 28.sp, lineHeight = 34.sp, color = AlderColors.TextPrimary),
        headlineSmall = TextStyle(fontFamily = serif, fontSize = 24.sp, lineHeight = 30.sp, color = AlderColors.TextPrimary),
        titleLarge = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
        titleMedium = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
        titleSmall = TextStyle(fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
        bodyLarge = TextStyle(fontFamily = sans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
        bodyMedium = TextStyle(fontFamily = sans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = TextStyle(fontFamily = sans, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
        labelLarge = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
        labelMedium = TextStyle(fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp),
        labelSmall = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 0.8.sp),
    )
    CompositionLocalProvider(
        LocalDensity provides Density(
            density = baseDensity.density * effectiveScale,
            fontScale = baseDensity.fontScale,
        )
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            content = content,
        )
    }
}

fun ComponentActivity.setupEdgeToEdgeDark() {
    val oled = Settings.oledMode(this)
    AlderColors.oledEnabled = oled
    AlderColors.uiScalePercent = Settings.uiScalePercent(this)
    window.decorView.setBackgroundColor(if (oled) AndroidColor.BLACK else 0xFF0E0C0A.toInt())
    enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
    )
}

fun initAlderNetworkAndCache(context: Context) {
    if (Http.saved != null) return
    System.setProperty("http.maxConnections", "16")
    runCatching { HttpResponseCache.install(File(context.cacheDir, "http"), 250L * 1024 * 1024) }
    Http.saved = File(context.cacheDir, "answers")
    Http.userAgent = "Alder/${Updates.mine(context)} (Android ${Build.VERSION.RELEASE}; ${Build.MODEL})"
}

fun applyAppLocaleContext(newBase: Context): Context {
    if (Build.VERSION.SDK_INT >= 33) return newBase
    val lang = Settings.appLanguage(newBase)
    if (lang.isEmpty()) return newBase
    val config = Configuration(newBase.resources.configuration)
    val locale = Locale.forLanguageTag(lang)
    Locale.setDefault(locale)
    config.setLocale(locale)
    return newBase.createConfigurationContext(config)
}
