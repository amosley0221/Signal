package com.amosley.signal.ui.theme

import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** Light or dark (Settings → Appearance). SYSTEM follows the phone. */
enum class ThemeMode(val key: String, val label: String) {
    SYSTEM("system", "Match phone"), DARK("dark", "Dark"), LIGHT("light", "Light");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: SYSTEM }
}

/**
 * Accent colour (Settings → Appearance). [fill] is used for buttons, toggles and highlights with [on] on top;
 * text in the accent colour uses [textDark] on the dark background and [textLight] on the light one.
 */
enum class Accent(val key: String, val label: String, val fill: Color, val on: Color, val textDark: Color, val textLight: Color) {
    LIME("lime", "Lime", Color(0xFFD4FF3A), Color(0xFF08080A), Color(0xFFD4FF3A), Color(0xFF4A6600)),
    AMBER("amber", "Amber", Color(0xFFF2A93B), Color(0xFF1A1300), Color(0xFFF6B85A), Color(0xFF8F5400)),
    ORANGE("orange", "Orange", Color(0xFFFF6A3D), Color(0xFF1A0800), Color(0xFFFF8B66), Color(0xFFB8390E)),
    PINK("pink", "Pink", Color(0xFFFF5FA2), Color(0xFF1A0010), Color(0xFFFF8DBD), Color(0xFFB81A5E)),
    VIOLET("violet", "Violet", Color(0xFFA78BFA), Color(0xFF12052E), Color(0xFFBBA6FF), Color(0xFF6237D6)),
    BLUE("blue", "Blue", Color(0xFF5B7BFF), Color(0xFFFFFFFF), Color(0xFF8EA2FF), Color(0xFF2E4CD1)),
    MINT("mint", "Mint", Color(0xFF3DDC97), Color(0xFF00261A), Color(0xFF6BE8B0), Color(0xFF0A7449));
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: LIME }
}

class Palette(
    val light: Boolean,
    val bg: Color, val surface: Color, val canvas: Color, val fg: Color,
    val hair: Color, val hairStrong: Color, val card: Color, val hover: Color, val badge: Color,
    val green: Color, val onGreen: Color,
) {
    companion object {
        val Dark = Palette(
            light = false,
            bg = Color(0xFF08080A), surface = Color(0xFF141418), canvas = Color(0xFF050506), fg = Color(0xFFF5F5F7),
            hair = Color.White.copy(alpha = 0.08f), hairStrong = Color.White.copy(alpha = 0.14f), card = Color(0xFF17171B),
            hover = Color.White.copy(alpha = 0.04f), badge = Color.White.copy(alpha = 0.10f),
            green = Color(0xFF3BD17A), onGreen = Color(0xFF006622),
        )
        val Light = Palette(
            light = true,
            bg = Color(0xFFF4F3F0), surface = Color(0xFFFFFFFF), canvas = Color(0xFFEAE8E3), fg = Color(0xFF111114),
            hair = Color.Black.copy(alpha = 0.08f), hairStrong = Color.Black.copy(alpha = 0.14f), card = Color(0xFFFFFFFF),
            hover = Color.Black.copy(alpha = 0.04f), badge = Color.Black.copy(alpha = 0.07f),
            green = Color(0xFF1E9E57), onGreen = Color(0xFFFFFFFF),
        )
    }
}

/** Theme colours. They follow Settings → Appearance; reading them in a composable recomposes it when they change. */
object C {
    var palette by mutableStateOf(Palette.Dark)
    var accent by mutableStateOf(Accent.LIME)

    val isLight get() = palette.light
    val Bg get() = palette.bg
    val Surface get() = palette.surface
    val Canvas get() = palette.canvas
    val Fg get() = palette.fg
    val Muted get() = palette.fg.copy(alpha = if (palette.light) 0.62f else 0.55f)
    val Faint get() = palette.fg.copy(alpha = if (palette.light) 0.5f else 0.42f)
    val Hair get() = palette.hair
    val HairStrong get() = palette.hairStrong
    val Card get() = palette.card
    val Hover get() = palette.hover
    /** The accent colour as a fill (the name is from when it was always amber). */
    val Amber get() = accent.fill
    /** Text and icons in the accent colour, readable on [Bg]. */
    val AmberText get() = if (palette.light) accent.textLight else accent.textDark
    val OnAmber get() = accent.on
    /** The accent as a thin line, outline or small icon on the page: darker in light mode, where the fill colour is too faint. */
    val AmberLine get() = if (palette.light) accent.textLight else accent.fill
    val AmberTint get() = accent.fill.copy(alpha = if (palette.light) 0.24f else 0.16f)
    val Green get() = palette.green
    val OnGreen get() = palette.onGreen
    val Badge get() = palette.badge
}

/** Shapes of the tile look: pill buttons and chips, rounded boxes. */
object Shapes {
    val pill = androidx.compose.foundation.shape.RoundedCornerShape(percent = 50)
    val box = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    val card = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
    val tile = androidx.compose.foundation.shape.RoundedCornerShape(24.dp)
    val art = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    val small = androidx.compose.foundation.shape.RoundedCornerShape(6.dp)
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun variable(res: Int, weight: Int) = Font(res, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

/** Geist (the app's type since the tile redesign; the name stayed so screens didn't need changing). */
val Grotesk = FontFamily(
    variable(com.amosley.signal.R.font.geist, 400),
    variable(com.amosley.signal.R.font.geist, 500),
    variable(com.amosley.signal.R.font.geist, 600),
    variable(com.amosley.signal.R.font.geist, 700),
    variable(com.amosley.signal.R.font.geist, 800),
)

val Mono = FontFamily(
    variable(com.amosley.signal.R.font.jetbrains_mono, 400),
    variable(com.amosley.signal.R.font.jetbrains_mono, 500),
    variable(com.amosley.signal.R.font.jetbrains_mono, 600),
)

object T {
    fun ui(size: TextUnit, weight: Int = 400, spacing: TextUnit = 0.sp, color: Color = Color.Unspecified, lineHeight: TextUnit = TextUnit.Unspecified) =
        TextStyle(fontFamily = Grotesk, fontSize = size, fontWeight = FontWeight(weight), letterSpacing = spacing, color = color, lineHeight = lineHeight)

    fun mono(size: TextUnit = 11.sp, weight: Int = 500, spacing: TextUnit = 0.12.em, color: Color = Color.Unspecified) =
        TextStyle(fontFamily = Mono, fontSize = size, fontWeight = FontWeight(weight), letterSpacing = spacing, color = color)

    val sectionTitle = ui(34.sp, 700, (-0.035).em, lineHeight = 38.sp)
    val npTitleFolded = ui(30.sp, 500, (-0.04).em, lineHeight = 32.sp)
    val npTitleUnfolded = ui(26.sp, 500, (-0.04).em, lineHeight = 28.sp)
    val videoTitle = ui(28.sp, 700, (-0.03).em, lineHeight = 30.sp)
    val albumTitle = ui(22.sp, 700, (-0.02).em)
    val sheetTitle = ui(18.sp, 600)
    val row = ui(15.sp, 500)
    val rowSecondary = ui(14.5.sp, 600)
    val meta = ui(13.sp, 400)
    val label = mono(11.sp, 500, 0.12.em)
    val metaMono = mono(10.5.sp, 500, 0.07.em)
    val badge = mono(9.5.sp, 600, 0.08.em)
    val lyric = ui(27.sp, 700, (-0.02).em, lineHeight = 33.sp)
    val lyricTr = ui(16.sp, 500, lineHeight = 22.sp)
}

@Composable
fun SignalTheme(mode: ThemeMode = ThemeMode.SYSTEM, accent: Accent = Accent.LIME, content: @Composable () -> Unit) {
    val light = when (mode) {
        ThemeMode.SYSTEM -> !isSystemInDarkTheme()
        ThemeMode.DARK -> false
        ThemeMode.LIGHT -> true
    }
    val palette = if (light) Palette.Light else Palette.Dark
    if (C.palette !== palette) C.palette = palette
    if (C.accent != accent) C.accent = accent
    val view = LocalView.current
    if (!view.isInEditMode) SideEffect {
        val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
    val scheme = if (light) {
        lightColorScheme(
            primary = C.Amber, onPrimary = C.OnAmber, background = C.Bg, onBackground = C.Fg,
            surface = C.Surface, onSurface = C.Fg, surfaceVariant = C.Surface, secondary = C.Amber,
        )
    } else {
        darkColorScheme(
            primary = C.Amber, onPrimary = C.OnAmber, background = C.Bg, onBackground = C.Fg,
            surface = C.Surface, onSurface = C.Fg, surfaceVariant = C.Surface, secondary = C.Amber,
        )
    }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalContentColor provides C.Fg,
            LocalTextSelectionColors provides TextSelectionColors(C.AmberText, C.Amber.copy(alpha = 0.3f)),
            content = content,
        )
    }
}
