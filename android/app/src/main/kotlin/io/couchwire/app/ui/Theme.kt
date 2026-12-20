package io.couchwire.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.couchwire.app.R

/**
 * The wall tablet's colours, after the living room: plaster, bouclé cream, walnut, terracotta and sage. Two sets, for
 * the day and the evening. Terracotta is the only action colour. Every text pair here meets 4.5 to 1.
 */
@Immutable
data class Palette(
    val dark: Boolean,
    /** The room's wall: behind everything. */
    val ground: Color,
    /** Cards, the rail, chips. */
    val card: Color,
    val text: Color,
    val muted: Color,
    /** Terracotta fill for the one action on a card; [onAction] on it. */
    val action: Color,
    val onAction: Color,
    /** Terracotta as text or an icon. */
    val actionText: Color,
    /** The lighter terracotta behind an icon on a terracotta tile. */
    val actionDot: Color,
    val sage: Color,
    /** Sage tint behind icons. */
    val sageTint: Color,
    /** Bars' tracks. */
    val track: Color,
    /** Buttons set into a card. */
    val inset: Color,
    /** The dark card (the TV) and the chips on it. */
    val darkCard: Color,
    val darkChip: Color,
    val onDarkCard: Color,
    val onDarkCardMuted: Color,
    /** The resting screen's framed panel. */
    val panel: Color,
    val panelMuted: Color,
    val panelChip: Color,
    val panelLine: Color,
    val panelSage: Color,
    // Artwork accents (placeholders drawn from circles and pills).
    val walnut: Color = Color(0xFF5A3A28),
    val sageArt: Color = Color(0xFF7E9079),
    val gold: Color = Color(0xFFE9B872),
    val sand: Color = Color(0xFFD9C7AE),
)

val DayPalette = Palette(
    dark = false,
    ground = Color(0xFFEAE2D6),
    card = Color(0xFFF7F3EB),
    text = Color(0xFF2E2018),
    muted = Color(0xFF6B5A4C),
    action = Color(0xFFB4532F),
    onAction = Color.White,
    actionText = Color(0xFFB4532F),
    actionDot = Color(0xFFC9714F),
    sage = Color(0xFF4F6149),
    sageTint = Color(0xFFE1E6DA),
    track = Color(0xFFE2D8C9),
    inset = Color(0xFFEAE2D6),
    darkCard = Color(0xFF2E2018),
    darkChip = Color(0xFF453327),
    onDarkCard = Color(0xFFF7F3EB),
    onDarkCardMuted = Color(0xFFCDBFAE),
    panel = Color(0xFFDCCFBB),
    panelMuted = Color(0xFF5C4B3E),
    panelChip = Color(0xFFE9E0D0),
    panelLine = Color(0xFFF7F3EB),
    panelSage = Color(0xFF435440),
)

val EveningPalette = Palette(
    dark = true,
    ground = Color(0xFF1C1511),
    card = Color(0xFF2A2019),
    text = Color(0xFFF1E8DB),
    muted = Color(0xFFB8A898),
    action = Color(0xFFB4532F),
    onAction = Color.White,
    actionText = Color(0xFFE99A75),
    actionDot = Color(0xFFC9714F),
    sage = Color(0xFFA9B9A2),
    sageTint = Color(0xFF3A4336),
    track = Color(0xFF4A3A2E),
    inset = Color(0xFF1C1511),
    darkCard = Color(0xFF35281F),
    darkChip = Color(0xFF4A3A2E),
    onDarkCard = Color(0xFFF1E8DB),
    onDarkCardMuted = Color(0xFFCDBFAE),
    panel = Color(0xFF2A2019),
    panelMuted = Color(0xFFB8A898),
    panelChip = Color(0xFF35281F),
    panelLine = Color(0xFF4A3A2E),
    panelSage = Color(0xFFA9B9A2),
)

val LocalPalette = staticCompositionLocalOf { DayPalette }

/** The colours in use now (day or evening). */
val palette: Palette
    @Composable @ReadOnlyComposable get() = LocalPalette.current

/** Terracotta as text or an icon. Kept for the screens not yet moved to [palette]. */
val Accent: Color
    @Composable @ReadOnlyComposable get() = LocalPalette.current.actionText

private fun outfit(weight: Int) = Font(
    R.font.outfit, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

private fun inter(weight: Int) = Font(
    R.font.inter, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** For the clock, headings and scene labels. Bundled (OFL), so nothing is downloaded. */
val Outfit = FontFamily(outfit(200), outfit(300), outfit(400), outfit(500), outfit(600))

/** For everything else. Bundled (OFL). */
val Inter = FontFamily(inter(400), inter(500), inter(600), inter(700))

private val typography = Typography().let { t ->
    fun TextStyle.outfit(weight: Int = 500) = copy(fontFamily = Outfit, fontWeight = FontWeight(weight))
    fun TextStyle.inter() = copy(fontFamily = Inter)
    Typography(
        displayLarge = t.displayLarge.outfit(200),
        displayMedium = t.displayMedium.outfit(200),
        displaySmall = t.displaySmall.outfit(300),
        headlineLarge = t.headlineLarge.outfit(),
        headlineMedium = t.headlineMedium.outfit(),
        headlineSmall = t.headlineSmall.outfit(),
        titleLarge = t.titleLarge.outfit(),
        titleMedium = t.titleMedium.inter(),
        titleSmall = t.titleSmall.inter(),
        bodyLarge = t.bodyLarge.inter(),
        bodyMedium = t.bodyMedium.inter(),
        bodySmall = t.bodySmall.inter(),
        labelLarge = t.labelLarge.inter().copy(fontWeight = FontWeight.SemiBold),
        labelMedium = t.labelMedium.inter(),
        labelSmall = t.labelSmall.inter(),
    )
}

/** Small capitals in Outfit, muted, widely spaced: above a group of cards. */
val SectionLabelStyle = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 15.sp, letterSpacing = 1.6.sp)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(18.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(30.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

private fun Palette.scheme() = (if (dark) darkColorScheme() else lightColorScheme()).copy(
    primary = action,
    onPrimary = onAction,
    primaryContainer = action,
    onPrimaryContainer = onAction,
    inversePrimary = actionText,
    secondary = sage,
    onSecondary = card,
    secondaryContainer = sageTint,
    onSecondaryContainer = text,
    tertiary = sage,
    onTertiary = card,
    tertiaryContainer = sageTint,
    onTertiaryContainer = text,
    background = ground,
    onBackground = text,
    surface = ground,
    onSurface = text,
    surfaceVariant = track,
    onSurfaceVariant = muted,
    surfaceTint = Color.Transparent,
    surfaceDim = ground,
    surfaceBright = card,
    surfaceContainerLowest = card,
    surfaceContainerLow = card,
    surfaceContainer = card,
    surfaceContainerHigh = card,
    surfaceContainerHighest = inset,
    inverseSurface = darkCard,
    inverseOnSurface = onDarkCard,
    outline = muted,
    outlineVariant = track,
    error = actionText,
    onError = onAction,
    errorContainer = if (dark) Color(0xFF4A2A1E) else Color(0xFFF3DCCF),
    onErrorContainer = text,
    scrim = Color.Black,
)

private val dayScheme = DayPalette.scheme()
private val eveningScheme = EveningPalette.scheme()

/** The day or evening palette, the bundled fonts and the round shapes, for Material's parts and ours. */
@Composable
fun CouchwireTheme(evening: Boolean = false, content: @Composable () -> Unit) {
    val p = if (evening) EveningPalette else DayPalette
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(
            colorScheme = if (evening) eveningScheme else dayScheme,
            typography = typography,
            shapes = shapes,
            content = content,
        )
    }
}
