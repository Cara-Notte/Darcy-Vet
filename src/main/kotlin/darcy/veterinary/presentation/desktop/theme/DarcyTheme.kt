package darcy.veterinary.presentation.desktop.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material.LocalContentAlpha
import androidx.compose.material.LocalContentColor
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Typography
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import darcy.veterinary.domain.model.AppAppearance

/**
 * The colours of one mode, or of an area with a colour of its own: see [OnNext], [OnSoft], [OnMenu]
 * and [Inverted].
 * All of them are opaque, so their contrast can be checked.
 */
data class DarcyPalette(
    /** Whether pictures need their white outline. */
    val isDark: Boolean,
    /** What everything here stands on. */
    val background: Color,
    /** Text boxes, questions and menus. */
    val surfaceStrong: Color,
    /** A large area that is set apart, such as the bill. See [OnSoft]. */
    val soft: Color,
    /** Thin lines between rows, and blocks still to fill. */
    val border: Color,
    /** The thick line under a page's top and between visits. */
    val line: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    /** An ordinary button, and whatever is picked. */
    val strong: Color,
    val onStrong: Color,
    /** A button that matters less, and what can be picked. Its text is [textPrimary]. */
    val quiet: Color,
    /** The side menu, black in light mode too. See [OnMenu]. */
    val menu: Color,
    /** Amber: the main button, the next visit, the current menu item and today's money. Nothing else. */
    val next: Color,
    val onNext: Color,
    /** Red letters, for what went wrong. */
    val warning: Color,
    /** A red block, for an allergy or illness. */
    val alert: Color,
    val onAlert: Color
)

private val Ink = Color(0xFF101012)
private val Paper = Color(0xFFFFFFFF)
private val Amber = Color(0xFFF59E0B)
private val Red = Color(0xFFB91C1C)

val LightPalette = DarcyPalette(
    isDark = false,
    background = Paper,
    surfaceStrong = Paper,
    soft = Color(0xFFECECEF),
    border = Color(0xFFC4C4CA),
    line = Ink,
    textPrimary = Ink,
    textSecondary = Color(0xFF3F3F46),
    textMuted = Color(0xFF52525B),
    strong = Ink,
    onStrong = Paper,
    quiet = Color(0xFFECECEF),
    menu = Ink,
    next = Amber,
    onNext = Ink,
    warning = Red,
    alert = Red,
    onAlert = Paper
)

val DarkPalette = DarcyPalette(
    isDark = true,
    background = Ink,
    surfaceStrong = Ink,
    soft = Color(0xFF26262A),
    border = Color(0xFF4A4A52),
    line = Color(0xFF3F3F46),
    textPrimary = Color(0xFFF4F4F5),
    textSecondary = Color(0xFFD4D4D8),
    textMuted = Color(0xFFA1A1AA),
    strong = Color(0xFFF4F4F5),
    onStrong = Ink,
    quiet = Color(0xFF26262A),
    menu = Color(0xFF202024),
    next = Amber,
    onNext = Ink,
    warning = Color(0xFFF87171),
    alert = Red,
    onAlert = Paper
)

/** On amber, in either mode. Only near-black can be read there, and what isn't filled yet is white. */
internal val NextPalette = LightPalette.copy(
    background = Amber, soft = Paper, quiet = Paper, border = Paper,
    textSecondary = Ink, textMuted = Ink, warning = Ink
)

/** On [DarcyPalette.soft], where a quiet button would not show. */
internal fun DarcyPalette.onSoft(): DarcyPalette =
    copy(background = soft, quiet = if (isDark) border else Paper)

/** On [DarcyPalette.menu]. It is lighter in dark mode, where a quiet button would not show either. */
internal fun menuPalette(page: DarcyPalette): DarcyPalette = DarkPalette.copy(
    background = page.menu, quiet = if (page.isDark) DarkPalette.border else DarkPalette.quiet
)

private val LocalDarcyPalette = staticCompositionLocalOf { LightPalette }
private val LocalPixelType = staticCompositionLocalOf { PixelType() }

object DarcyTheme {
    val colors: DarcyPalette
        @Composable @ReadOnlyComposable get() = LocalDarcyPalette.current

    val pixelType: PixelType
        @Composable @ReadOnlyComposable get() = LocalPixelType.current

    /** Text as it is everywhere. */
    val body: TextStyle
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography.body1

    /** 16 sp, for what supports it. */
    val caption: TextStyle
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography.caption
}

/** What Material's own parts, such as text boxes, take their letters from. */
internal val DarcyTypography = PixelType().let { pixel ->
    Typography(
        defaultFontFamily = TextFamily,
        h5 = pixel.name,
        h6 = pixel.small,
        subtitle1 = TextStyle(fontSize = 18.sp),
        subtitle2 = TextStyle(fontSize = 16.sp),
        body1 = TextStyle(fontSize = 18.sp),
        body2 = TextStyle(fontSize = 18.sp),
        button = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold),
        caption = TextStyle(fontSize = 16.sp),
        overline = TextStyle(fontSize = 16.sp)
    )
}

@Composable
fun DarcyVetTheme(appearance: AppAppearance, content: @Composable () -> Unit) {
    val palette = when (appearance) {
        AppAppearance.LIGHT -> LightPalette
        AppAppearance.DARK -> DarkPalette
    }
    val base = if (appearance == AppAppearance.LIGHT) lightColors() else darkColors()
    val materialColors = base.copy(
        primary = palette.strong,
        primaryVariant = palette.strong,
        secondary = palette.strong,
        secondaryVariant = palette.strong,
        background = palette.background,
        surface = palette.background,
        error = palette.warning,
        onPrimary = palette.onStrong,
        onSecondary = palette.onStrong,
        onBackground = palette.textPrimary,
        onSurface = palette.textPrimary,
        onError = palette.background
    )
    MaterialTheme(colors = materialColors, typography = DarcyTypography) {
        CompositionLocalProvider(LocalIndication provides FlatIndication) { WithPalette(palette, content) }
    }
}

/** For what stands on amber: everything in it takes the colours that show there. */
@Composable
fun OnNext(content: @Composable () -> Unit) = WithPalette(NextPalette, content)

/** For what stands on [DarcyPalette.soft]. */
@Composable
fun OnSoft(content: @Composable () -> Unit) = WithPalette(DarcyTheme.colors.onSoft(), content)

/** For what stands on [DarcyPalette.menu]: white on black in either mode. */
@Composable
fun OnMenu(content: @Composable () -> Unit) = WithPalette(menuPalette(DarcyTheme.colors), content)

/**
 * For what stands on [DarcyPalette.strong], such as what is picked: the colours of the other mode. Give [inverted]
 * rather than leaving this out, so that what is in it stays the same when it is picked.
 */
@Composable
fun Inverted(inverted: Boolean = true, content: @Composable () -> Unit) {
    val colors = DarcyTheme.colors
    WithPalette(if (!inverted) colors else if (colors.isDark) LightPalette else DarkPalette, content)
}

@Composable
private fun WithPalette(palette: DarcyPalette, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalDarcyPalette provides palette,
        // Without this, text outside a Surface would be black in dark mode.
        LocalContentColor provides palette.textPrimary,
        LocalContentAlpha provides 1f,
        LocalTextSelectionColors provides
            TextSelectionColors(handleColor = palette.textPrimary, backgroundColor = palette.textPrimary.copy(alpha = 0.25f)),
        content = content
    )
}
