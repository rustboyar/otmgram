package dev.otmgram.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.otmgram.R

/** The palette of the "misty sunrise" design: warm paper, apricot sky, slate ridges. */
@Suppress("ktlint:standard:property-naming")
class Palette(val evening: Boolean) {
    val OnSlate = if (evening) Color(0xFF112635) else Color.White
    val Paper = if (evening) Color(0xFF161D24) else Color(0xFFF6F3EE)
    val Card = if (evening) Color(0xFF222D37) else Color(0xFFFFFFFF)
    val Sheet = if (evening) Color(0xFF1D2730) else Color(0xFFFBF9F5)

    /** Your messages and highlights. */
    val Apricot = if (evening) Color(0xFF53372F) else Color(0xFFF7E2CF)
    val ApricotDeep = if (evening) Color(0xFF855B4B) else Color(0xFFD9B79B)

    /** Within your messages: a quoted reply, a voice message's button, and its icon and waveform. */
    val ApricotQuote = if (evening) Color(0xFF67463A) else Color(0xFFF3E4D6)
    val ApricotLight = if (evening) Color(0xFF735144) else Color(0xFFFBF1E7)
    val Umber = if (evening) Color(0xFFFFD2B4) else Color(0xFF8A5A3C)

    /** Unread pills, soft buttons. */
    val Haze = if (evening) Color(0xFF304351) else Color(0xFFE2E9EE)
    val Ridge = if (evening) Color(0xFF8AAEC4) else Color(0xFF91A8B6)
    val RidgeLight = if (evening) Color(0xFF6B879A) else Color(0xFFB7C6D0)
    val Slate = if (evening) Color(0xFFAACEE6) else Color(0xFF4A6B80)
    val SlateDeep = if (evening) Color(0xFFB8DCF5) else Color(0xFF3E5E72)

    val Ink = if (evening) Color(0xFFF4EFE7) else Color(0xFF1E2A33)
    val InkBody = if (evening) Color(0xFFE6E6E5) else Color(0xFF2E3A43)
    val InkSoft = if (evening) Color(0xFFB7C4CE) else Color(0xFF5E6A73)
    val InkFaint = if (evening) Color(0xFF97AAB7) else Color(0xFF8A9199)

    /** Times, small labels and quiet icons (attach, copy, menu actions). */
    val Meta = if (evening) Color(0xFFC3C8CE) else Color(0xFF56626B)
    val Line = if (evening) Color(0x3CF0F2F4) else Color(0x1F1E2A33)
    val Outline = if (evening) Color(0xFF465762) else Color(0xFFD6D9DC)

    /** Recording dot. */
    val Rose = if (evening) Color(0xFFFF9989) else Color(0xFFD27B6C)
    val Error = if (evening) Color(0xFFFFAC9C) else Color(0xFFA3473A)
    val ErrorSoft = if (evening) Color(0xFF552F32) else Color(0xFFF8E6E2)

    /** A failed message's border. */
    val ErrorLine = if (evening) Color(0xFFA0554E) else Color(0xFFE5B9AF)

    /** Search matches; the current one is stronger. */
    val Mark = if (evening) Color(0xFF3E5363) else Color(0xFFD6E2EA)
    val MarkNow = if (evening) Color(0xFF735344) else Color(0xFF9DB6C6)

    /** The one dark surface: photo viewer and circle camera. */
    val Night = Color(0xFF1B242B)
    val NightText = Color(0xFFF1EEE9)
    val NightSoft = Color(0xFFAAB3BA)
    val NightFaint = Color(0xFF7D8A94)

    /** Shadows and overlays must stay dark even when Ink becomes light. */
    val Shade = Color(0xFF1E2A33)
    val SheetScrim = Color.Black.copy(alpha = if (evening) 0.45f else 0.25f)
    val MediaScrim = Color.Black.copy(alpha = 0.64f)
    val TimeChip = Card.copy(alpha = 0.92f)

    /** The sky near the horizon: the circle camera's progress ring. */
    val Peach = Color(0xFFF2C6A9)

    /** Banner under the sky, e.g. offline or live location. */
    val Banner = if (evening) Color(0xFF333746) else Color(0xFFECE6DD)

    /** Where a map shows once loaded. */
    val Placeholder = if (evening) Color(0xFF262E37) else Color(0xFFEFEDE6)

    /** Behind a round icon, e.g. in the attach sheet. */
    val Tile = if (evening) Color(0xFF324553) else Color(0xFFDCE4E9)

    /** A text field without an outline, e.g. finding a chat to forward to. */
    val Field = if (evening) Color(0xFF141D24) else Color(0xFFEFEBE4)
}

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
)

/** Only for the folder name and the wordmark. */
val Fraunces = FontFamily(Font(R.font.fraunces_semibold, FontWeight.SemiBold))

object OtmType {
    val FolderName = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, letterSpacing = (-0.02).em, lineHeight = 32.sp)
    val Headline = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, letterSpacing = (-0.01).em, lineHeight = 30.sp)
    val BarTitle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp)
    val Name = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp)
    val Body = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp)
    val Preview = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 19.sp)
    val Secondary = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp)
    val Time = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
    val Label = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, letterSpacing = 0.06.em)
    val Button = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
}

private val typography = Typography().let { base ->
    fun TextStyle.inter() = copy(fontFamily = Inter)
    Typography(
        displayLarge = base.displayLarge.inter(),
        displayMedium = base.displayMedium.inter(),
        displaySmall = base.displaySmall.inter(),
        headlineLarge = base.headlineLarge.inter(),
        headlineMedium = base.headlineMedium.inter(),
        headlineSmall = OtmType.Headline,
        titleLarge = OtmType.BarTitle.copy(fontSize = 20.sp),
        titleMedium = OtmType.Name,
        titleSmall = base.titleSmall.inter(),
        bodyLarge = OtmType.Body,
        bodyMedium = OtmType.Preview,
        bodySmall = OtmType.Secondary,
        labelLarge = base.labelLarge.inter().copy(fontWeight = FontWeight.SemiBold),
        labelMedium = base.labelMedium.inter(),
        labelSmall = base.labelSmall.inter(),
    )
}

/** Material components (text fields, snackbars, switches) mapped onto the palette. */
private val morning = Palette(false)
private val evening = Palette(true)

@Suppress("ComposeCompositionLocalUsage")
private val LocalPalette = staticCompositionLocalOf { morning }
val Otm: Palette @Composable get() = LocalPalette.current

private fun Palette.scheme() = (if (evening) darkColorScheme() else lightColorScheme()).copy(
    primary = Slate,
    onPrimary = OnSlate,
    primaryContainer = Haze,
    onPrimaryContainer = SlateDeep,
    secondary = SlateDeep,
    onSecondary = OnSlate,
    secondaryContainer = Haze,
    onSecondaryContainer = SlateDeep,
    tertiary = ApricotDeep,
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
    surfaceVariant = Card,
    onSurfaceVariant = InkSoft,
    surfaceContainerLowest = Card,
    surfaceContainerLow = Sheet,
    surfaceContainer = Sheet,
    surfaceContainerHigh = Sheet,
    surfaceContainerHighest = Haze,
    inverseSurface = Ink,
    inverseOnSurface = Paper,
    inversePrimary = RidgeLight,
    outline = Outline,
    outlineVariant = Line,
    error = Error,
    onError = OnSlate,
    errorContainer = ErrorSoft,
    onErrorContainer = Error,
    scrim = Color.Black,
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun OtmgramTheme(dark: Boolean = false, content: @Composable () -> Unit) {
    val palette = if (dark) evening else morning
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = androidx.compose.runtime.remember(palette) { palette.scheme() }, typography = typography, shapes = shapes, content = content)
    }
}
