package ranarth.yomika.uikit

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.util.Locale
import androidx.compose.foundation.isSystemInDarkTheme

// 24 Google Stitch themes focused on reading comfort (5 soft light, 5 earthy,
// 6 dreamy, 6 soft dark, 2 iOS-inspired glassmorphism) + Custom & System.
enum class ThemeMode(
    @StringRes val titleRes: Int,
    @StringRes val hintRes: Int,
) {
    SoftSepiaFolio(R.string.theme_soft_sepia_folio, R.string.theme_soft_sepia_folio_hint),
    MatchaCream(R.string.theme_matcha_cream, R.string.theme_matcha_cream_hint),
    SakuraMilk(R.string.theme_sakura_milk, R.string.theme_sakura_milk_hint),
    LavenderCloud(R.string.theme_lavender_cloud, R.string.theme_lavender_cloud_hint),
    MorningSky(R.string.theme_morning_sky, R.string.theme_morning_sky_hint),
    EucalyptusSage(R.string.theme_eucalyptus_sage, R.string.theme_eucalyptus_sage_hint),
    TerracottaClay(R.string.theme_terracotta_clay, R.string.theme_terracotta_clay_hint),
    ApricotClay(R.string.theme_apricot_clay, R.string.theme_apricot_clay_hint),
    MossyLichen(R.string.theme_mossy_lichen, R.string.theme_mossy_lichen_hint),
    DeepPineForest(R.string.theme_deep_pine_forest, R.string.theme_deep_pine_forest_hint),
    MoonlightLilac(R.string.theme_moonlight_lilac, R.string.theme_moonlight_lilac_hint),
    RosewoodVelvet(R.string.theme_rosewood_velvet, R.string.theme_rosewood_velvet_hint),
    AuroraEmerald(R.string.theme_aurora_emerald, R.string.theme_aurora_emerald_hint),
    ButtercreamSun(R.string.theme_buttercream_sun, R.string.theme_buttercream_sun_hint),
    CeruleanLagoon(R.string.theme_cerulean_lagoon, R.string.theme_cerulean_lagoon_hint),
    MidnightOrchid(R.string.theme_midnight_orchid, R.string.theme_midnight_orchid_hint),
    WarmCharcoal(R.string.theme_warm_charcoal, R.string.theme_warm_charcoal_hint),
    MidnightNavy(R.string.theme_midnight_navy, R.string.theme_midnight_navy_hint),
    DeepOceanTeal(R.string.theme_deep_ocean_teal, R.string.theme_deep_ocean_teal_hint),
    NordicSlate(R.string.theme_nordic_slate, R.string.theme_nordic_slate_hint),
    CrimsonVelvet(R.string.theme_crimson_velvet, R.string.theme_crimson_velvet_hint),
    DeepVioletInk(R.string.theme_deep_violet_ink, R.string.theme_deep_violet_ink_hint),
    IosDarkGlass(R.string.theme_ios_dark_glass, R.string.theme_ios_dark_glass_hint),
    IosFrostedGlass(R.string.theme_ios_frosted_glass, R.string.theme_ios_frosted_glass_hint),
    // Custom carries a user background image (file or link, persisted as a
    // URI string) on top of a dark palette; without one it is WarmCharcoal.
    Custom(R.string.theme_custom_bg, R.string.theme_custom_hint),
    System(R.string.theme_system, R.string.theme_system_hint);

    companion object {
        fun fromSaved(name: String?): ThemeMode? {
            if (name == null) return null
            entries.firstOrNull { it.name == name }?.let { return it }
            return when (name) {
                "Paper", "Sepia" -> SoftSepiaFolio
                "Night", "Monochrome", "YinYang" -> WarmCharcoal
                "Nord" -> NordicSlate
                "Catppuccin", "Lavender" -> MoonlightLilac
                "Mocha", "Yotsuba" -> TerracottaClay
                "Tachiyomi", "TidalWave", "Sapphire" -> MidnightNavy
                "GreenApple", "Matrix" -> DeepPineForest
                "MidnightDusk", "StrawberryDaiquiri", "Doom" -> CrimsonVelvet
                "Tako", "Cloudflare" -> DeepVioletInk
                "TealTurquoise" -> DeepOceanTeal
                "CottonCandy" -> RosewoodVelvet
                else -> null
            }
        }
    }
}

@Composable
fun ThemeMode.title(): String = stringResource(titleRes)

@Composable
fun ThemeMode.hint(): String = stringResource(hintRes)

// Extra tokens that have no Material3 slot (muted text, warm rating accent,
// card accent family). No Color() literals live outside this file: cards and
// dashboard read everything through LocalMiruExtraColors. accent/onAccent
// follow each theme's secondary roles, warm follows primary.
@Immutable
data class MiruExtraColors(
    val muted: Color,
    val warm: Color,
    // Card accents: per-theme secondary roles, readable on surfaces.
    val accent: Color,
    val onAccent: Color,
    // On-cover tokens: scrim gradient end, scrim title, scrim source, dark
    // rating pill background.
    val scrim: Color,
    val onScrim: Color,
    val scrimMuted: Color,
    val pillBg: Color,
    val scrimStar: Color = Color(0xFFFFD166),
    // Photo-zone ink roles (custom background only): the per-band veil presses
    // each strip until white ink holds, so the zone only carries ink, soft ink
    // and the text shadow. Defaults = the dark-strip language classic
    // constructors had.
    val photoTop: PhotoZoneInk = DarkPhotoZone,
    val photoMid: PhotoZoneInk = DarkPhotoZone,
    val photoBottom: PhotoZoneInk = DarkPhotoZone,
    // Optional gradient backdrop for glassmorphism themes.
    val backgroundBrush: Brush? = null,
)

// Cover tokens: gradient end and pill stay semi-transparent per user rule
// (readable text + element, cover shows through) — never opaque black.
// Chrome standard (header/nav on a custom image): one translucent veil so
// the element AND the background stay visible.
private val CardScrim = Color(0xFF000000).copy(alpha = 0.5f)
private val CardOnScrim = Color(0xFFFFFFFF)
private val CardScrimMuted = Color(0xFFC9C6BD)
private val CardPillBg = Color(0xFF000000).copy(alpha = 0.62f)

// === Photo zones: ink per strip over a custom background image ===
// BgPalette presses each band with its own black veil (light ink holds 4.5:1
// over the post-veil strip), so the ink is always white and only the veil
// adapts — no per-band token is derived.
@Immutable
data class PhotoZoneInk(
    // Strong ink for bare titles/values on the photo.
    val ink: Color,
    // Softened ink for descriptors (muted layer of the same language).
    val soft: Color,
    // Ink that holds the 4.5 floor over the post-veil strip gray.
    val pillInk: Color,
    // Text shadow for the strip: black, so light ink stays readable.
    val shadow: Shadow,
)

// Default zone = dark-strip language (white ink) — the look custom themes had
// before measurement, so failed/no-palette decodes and every classic-theme
// constructor stay put.
private val DarkPhotoZone = PhotoZoneInk(
    ink = Color(0xFFFFFFFF),
    soft = Color(0xFFFFFFFF).copy(alpha = 0.90f),
    pillInk = Color(0xFFFFFFFF),
    shadow = Shadow(
        color = Color(0xFF000000).copy(alpha = 0.85f),
        offset = Offset(0f, 2f),
        blurRadius = 10f,
    ),
)

// Custom-image chrome: no solid bars — a veil behind the app header so the
// picture breathes; the mid-screen veil stays thin (0.30).
// There is NO solid bottom veil: the floating tab bar carries per-item pill
// backings instead. Bare texts carry a drop shadow (withImageShadow) and
// interactive elements sit in frosted pills (OnImageFrost).
// Top: a high plateau (0.92) holds through the WHOLE chrome — the status
// strip, the gutters beside the plate and the plate itself (the veil box is
// status bar + 6dp + plate + 6dp, so the plate bottom sits at ~92..95% of
// it) — scrolled text is erased, not dimmed. Only the tail (last 8%) eases
// out below the plate as a soft apron, never a hard band.
private val DarkTopVeil = Brush.verticalGradient(
    0f to Color(0xFF000000).copy(alpha = 0.92f),
    0.92f to Color(0xFF000000).copy(alpha = 0.92f),
    0.955f to Color(0xFF000000).copy(alpha = 0.45f),
    0.985f to Color(0xFF000000).copy(alpha = 0.10f),
    1f to Color.Transparent,
)
private const val BgVeilAlpha = 0.30f

// Top chrome veil (shell): page content sliding under the header fades out
// instead of reading raw in the status-bar strip. On a photo the high
// plateau holds to the plate bottom and eases out in the tail; on classic
// themes the same shape in the flat background ink — invisible against the
// page.
@Composable
fun miruTopVeilBrush(opaque: Boolean = false): Brush =
    when {
        !LocalMiruOnImage.current || opaque -> {
            val bg = MaterialTheme.colorScheme.background
            Brush.verticalGradient(
                0f to bg,
                0.92f to bg,
                0.955f to bg.copy(alpha = 0.45f),
                0.985f to bg.copy(alpha = 0.10f),
                1f to Color.Transparent,
            )
        }
        else -> DarkTopVeil
    }

enum class MiruPhotoZone { Top, Mid, Bottom }

// Drop shadow for bare text on the photo, per zone: a black halo, so light
// ink stays readable. No-op on classic themes.
@Composable
fun TextStyle.withImageShadow(zone: MiruPhotoZone = MiruPhotoZone.Top): TextStyle {
    if (!LocalMiruOnImage.current) return this
    val z = photoZone(zone)
    return copy(shadow = z.shadow)
}

@Composable
private fun photoZone(zone: MiruPhotoZone): PhotoZoneInk = when (zone) {
    MiruPhotoZone.Top -> LocalMiruExtraColors.current.photoTop
    MiruPhotoZone.Mid -> LocalMiruExtraColors.current.photoMid
    MiruPhotoZone.Bottom -> LocalMiruExtraColors.current.photoBottom
}

// Muted ink for bare text on the photo: softened per strip, always the
// light family. Texts inside cards keep the theme muted — this is only for
// naked photo text.
@Composable
fun miruPhotoMuted(zone: MiruPhotoZone = MiruPhotoZone.Top): Color =
    if (LocalMiruOnImage.current) {
        photoZone(zone).soft
    } else {
        LocalMiruExtraColors.current.muted
    }

// Strong ink for bare titles/values on the photo; classic keeps onBackground.
@Composable
fun miruPhotoInk(zone: MiruPhotoZone = MiruPhotoZone.Top): Color =
    if (LocalMiruOnImage.current) {
        photoZone(zone).ink
    } else {
        MaterialTheme.colorScheme.onBackground
    }

// Ink for a SOLID fill on the photo (selected pills, badges): the theme's
// own on-color first, then white/black — whichever holds the floor. Never
// returns a failing ink: worst case picks the higher of the two ratios.
fun contrastInkFor(fill: Color, largeText: Boolean = false, preferred: List<Color> = emptyList()): Color {
    val floor = if (largeText) 3.0 else 4.5
    val candidates = (preferred + listOf(Color.White, Color.Black)).distinct()
    return candidates.firstOrNull { contrastRatio(it, fill) >= floor }
        ?: candidates.maxBy { contrastRatio(it, fill) }
}

// Frosted pill backing drawn BEHIND the content: the blur touches only the
// backing layer, text and icons stay crisp. Feathered edges melt the pill
// into the photo. The tone comes from the dynamic surface role
// (surfaceContainerHigh with alpha) — never fixed black — so frosts breathe
// the picture's palette. Shape is a moderate 12dp radius by default (full
// ovals banned). contentPadding applies inside the pill on the photo
// only, so classic layouts stay pixel-perfect. Classic: plain passthrough.
@Composable
fun OnImageFrost(
    modifier: Modifier = Modifier,
    alpha: Float = PlateAlpha,
    blur: Dp = 8.dp,
    shape: Shape = RoundedCornerShape(MiruRadius.Control),
    // Explicit adaptive backing (photo zones): overrides the dynamic-surface
    // default so ghost pills can turn light on bright strips. Ignored on classic.
    backingColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    if (!LocalMiruOnImage.current) {
        Box(modifier = modifier, contentAlignment = contentAlignment, content = content)
    } else {
        // Floor rule: a frost carrying text is never thinner than 86% — call
        // sites that still pass 0.55–0.60 (old haze values) are lifted here
        // so every legacy pill/label becomes a real plate.
        val base = backingColor ?: MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha)
        val tone = base.copy(alpha = base.alpha.coerceAtLeast(FrostFloor))
        Box(modifier = modifier, contentAlignment = contentAlignment) {
            Box(
                Modifier
                    .matchParentSize()
                    .clip(shape)
                    .background(tone, shape)
                    .blur(blur),
            )
            Box(Modifier.padding(contentPadding)) {
                content()
            }
        }
    }
}

val LocalMiruOnImage = compositionLocalOf { false }

// Migration (and other text-heavy drill-ins) can opt out of the 92% photo
// plate so cards/search fields stay readable over busy art. Null keeps the
// normal theme behavior.
val LocalMiruCardSurface = compositionLocalOf<Color?> { null }

// Plates over a custom image: the theme surface at 84%. Every text color of
// the photo theme is verified against this plate composited over BOTH black
// and white (plateBackdrops), so whatever the picture does behind it, the
// ink on it holds its floor. Classic themes return the plain opaque surface.
const val PlateAlpha = 0.90f
private const val FrostFloor = 0.86f

@Composable
fun miruCardSurface(): Color {
    LocalMiruCardSurface.current?.let { return it }
    val surface = MaterialTheme.colorScheme.surface
    return if (LocalMiruOnImage.current) surface.copy(alpha = PlateAlpha) else surface
}

// Floating surfaces (modal/dialog/sheet, selection plate, menu) sit OVER
// scrolling text: the glass card tint (58% alpha) let chapter titles read
// straight through them. Same tint, near-opaque, so they stay frosted in
// colour but the content behind no longer shows. In-page cards keep the
// translucent miruCardSurface() the user approved (Settings).
const val ModalSurfaceAlpha = 0.97f

@Composable
fun miruModalSurface(): Color {
    val surface = miruCardSurface()
    return if (surface.alpha < ModalSurfaceAlpha) {
        surface.copy(alpha = ModalSurfaceAlpha)
    } else {
        surface
    }
}

// Glass (translucent surface): NO elevation/shadow at all. A dark platform
// shadow behind a semi-transparent plate shows THROUGH it as a dirty grey
// frame with a square-ish white centre (iOS Frosted Glass bug) — separation
// comes from the soft translucent border below instead.
@Composable
fun miruCardElevation(): Dp = when {
    miruCardSurface().alpha < 1f -> 0.dp
    LocalMiruOnImage.current -> 4.dp
    else -> 2.dp
}

@Composable
fun Modifier.miruCardShadow(shape: Shape): Modifier =
    if (miruCardSurface().alpha < 1f) {
        this
    } else {
        this.shadow(if (LocalMiruOnImage.current) 4.dp else 2.dp, shape, clip = false)
    }

// One look for every theme: floating plates (header, tab bar, cards) lift off
// the background with a soft shadow. On a photo the 92% plate carries the
// edge; a 4dp lift stays a separation, not a thick frame. Classic themes use
// a 2dp lift and the hairline below.
@Composable
fun miruPlateBorder(): BorderStroke? =
    if (MaterialTheme.colorScheme.surface.alpha < 1f) {
        // Glass: soft translucent stroke, brighter on light frost.
        val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
        BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = if (light) 0.65f else 0.30f),
        )
    } else if (LocalMiruOnImage.current) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.20f))
    } else {
        val edge = MaterialTheme.colorScheme.outlineVariant
        BorderStroke(1.dp, if (edge == Color.White) edge.copy(alpha = 0.35f) else edge)
    }

@Composable
fun miruCardBorder(): BorderStroke =
    if (MaterialTheme.colorScheme.surface.alpha < 1f) {
        val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
        BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = if (light) 0.65f else 0.30f),
        )
    } else if (LocalMiruOnImage.current) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.22f))
    } else {
        val edge = MaterialTheme.colorScheme.outlineVariant
        val factor = if (edge == Color.White) 0.22f else 0.40f
        BorderStroke(1.dp, edge.copy(alpha = edge.alpha * factor))
    }

private data class ThemeColors(val scheme: ColorScheme, val extra: MiruExtraColors)

private fun stitchTheme(
    isDark: Boolean,
    background: Color,
    surface: Color,
    textPrimary: Color,
    textSecondary: Color,
    border: Color,
    accent: Color,
    surfaceVariant: Color? = null,
    surfaceContainerLow: Color? = null,
    backgroundBrush: Brush? = null,
): ThemeColors {
    val opaqueSurface = if (surface.alpha < 1f) surface.copy(alpha = 1f) else surface
    val resolvedSurfaceVariant = surfaceVariant ?: if (isDark) {
        lerp(opaqueSurface, border.copy(alpha = 1f), 0.35f)
    } else {
        lerp(background, border.copy(alpha = 1f), 0.45f)
    }
    val resolvedContainerLow = surfaceContainerLow ?: if (surface.alpha < 1f) {
        surface
    } else {
        lerp(background, opaqueSurface, 0.5f)
    }
    val onAccent = contrastInkFor(
        accent,
        preferred = listOf(background, opaqueSurface, Color.White, Color(0xFF18202C)),
    )
    val primaryContainer = lerp(opaqueSurface, accent, if (isDark) 0.28f else 0.16f)
    val onPrimaryContainer = contrastInkFor(
        primaryContainer,
        preferred = listOf(textPrimary, accent, Color.White, Color(0xFF18202C)),
    )
    val error = if (isDark) Color(0xFFEA8B84) else Color(0xFFB33A3A)
    // Every container role is derived here: leaving them to the Material
    // defaults put opaque white (light) / purple-grey (dark) rectangles
    // inside glass cards. Glass keeps the surface tint, only alpha steps up.
    val glass = surface.alpha < 1f
    fun container(alpha: Float, opaque: Color): Color =
        if (glass) surface.copy(alpha = alpha) else opaque
    val containerLowest = container(0.35f, background)
    val containerLow = resolvedContainerLow
    val containerMid = container(0.68f, lerp(background, opaqueSurface, 0.75f))
    val containerHigh = container(0.80f, opaqueSurface)
    val containerHighest = container(0.90f, lerp(opaqueSurface, border.copy(alpha = 1f), 0.25f))
    val surfaceBright = container(0.90f, if (isDark) containerHighest else opaqueSurface)
    val surfaceDim = container(0.45f, background)

    val scheme = if (isDark) {
        darkColorScheme(
            background = background,
            surface = surface,
            surfaceVariant = resolvedSurfaceVariant,
            surfaceContainerLowest = containerLowest,
            surfaceContainerLow = containerLow,
            surfaceContainer = containerMid,
            surfaceContainerHigh = containerHigh,
            surfaceContainerHighest = containerHighest,
            surfaceBright = surfaceBright,
            surfaceDim = surfaceDim,
            inverseSurface = textPrimary,
            inverseOnSurface = background,
            inversePrimary = accent,
            secondaryContainer = primaryContainer,
            onSecondaryContainer = onPrimaryContainer,
            tertiary = accent,
            onTertiary = onAccent,
            tertiaryContainer = primaryContainer,
            onTertiaryContainer = onPrimaryContainer,
            scrim = Color.Black,
            onBackground = textPrimary,
            onSurface = textPrimary,
            onSurfaceVariant = textSecondary,
            outline = border,
            outlineVariant = border,
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = accent,
            onSecondary = onAccent,
            error = error,
        )
    } else {
        lightColorScheme(
            background = background,
            surface = surface,
            surfaceVariant = resolvedSurfaceVariant,
            surfaceContainerLowest = containerLowest,
            surfaceContainerLow = containerLow,
            surfaceContainer = containerMid,
            surfaceContainerHigh = containerHigh,
            surfaceContainerHighest = containerHighest,
            surfaceBright = surfaceBright,
            surfaceDim = surfaceDim,
            inverseSurface = textPrimary,
            inverseOnSurface = background,
            inversePrimary = accent,
            secondaryContainer = primaryContainer,
            onSecondaryContainer = onPrimaryContainer,
            tertiary = accent,
            onTertiary = onAccent,
            tertiaryContainer = primaryContainer,
            onTertiaryContainer = onPrimaryContainer,
            scrim = Color.Black,
            onBackground = textPrimary,
            onSurface = textPrimary,
            onSurfaceVariant = textSecondary,
            outline = border,
            outlineVariant = border,
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = accent,
            onSecondary = onAccent,
            error = error,
        )
    }
    val extra = MiruExtraColors(
        muted = textSecondary,
        warm = accent,
        accent = accent,
        onAccent = onAccent,
        scrim = CardScrim,
        onScrim = CardOnScrim,
        scrimMuted = CardScrimMuted,
        pillBg = CardPillBg,
        backgroundBrush = backgroundBrush,
    )
    return ThemeColors(scheme, extra)
}

// 1. Soft Light (5 themes)
private val SoftSepiaFolioTheme = stitchTheme(
    isDark = false,
    background = Color(0xFFF0E6D4),
    surface = Color(0xFFF8F1E3),
    textPrimary = Color(0xFF2B2116),
    textSecondary = Color(0xFF6B5B4A),
    border = Color(0xFFDDD0B8),
    accent = Color(0xFF8A5220),
)

private val MatchaCreamTheme = stitchTheme(
    isDark = false,
    background = Color(0xFFE9F0E4),
    surface = Color(0xFFF5F8F2),
    textPrimary = Color(0xFF1D291E),
    textSecondary = Color(0xFF566858),
    border = Color(0xFFD2DFCA),
    accent = Color(0xFF356B3D),
)

private val SakuraMilkTheme = stitchTheme(
    isDark = false,
    background = Color(0xFFF8EAEF),
    surface = Color(0xFFFCF5F8),
    textPrimary = Color(0xFF2E1D23),
    textSecondary = Color(0xFF7B5F69),
    border = Color(0xFFE8D0D9),
    accent = Color(0xFFA84667),
)

private val LavenderCloudTheme = stitchTheme(
    isDark = false,
    background = Color(0xFFEEEBF8),
    surface = Color(0xFFF7F5FC),
    textPrimary = Color(0xFF221D30),
    textSecondary = Color(0xFF655E7D),
    border = Color(0xFFDAD3EE),
    accent = Color(0xFF664DA6),
)

private val MorningSkyTheme = stitchTheme(
    isDark = false,
    background = Color(0xFFE8F0F7),
    surface = Color(0xFFF4F8FC),
    textPrimary = Color(0xFF1A2530),
    textSecondary = Color(0xFF546678),
    border = Color(0xFFCEDCE8),
    accent = Color(0xFF2E6699),
)

// 2. Earthy (5 themes)
private val EucalyptusSageTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF182320),
    surface = Color(0xFF21302B),
    textPrimary = Color(0xFFE4EFEA),
    textSecondary = Color(0xFF97B0A6),
    border = Color(0xFF30453E),
    accent = Color(0xFF6FBF9F),
)

private val TerracottaClayTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF2A1A16),
    surface = Color(0xFF38231E),
    textPrimary = Color(0xFFF5EAE6),
    textSecondary = Color(0xFFC29E95),
    border = Color(0xFF4F332C),
    accent = Color(0xFFE0866B),
)

private val ApricotClayTheme = stitchTheme(
    isDark = false,
    background = Color(0xFFF8EAE2),
    surface = Color(0xFFFDF5F0),
    textPrimary = Color(0xFF2E1E17),
    textSecondary = Color(0xFF7A5E52),
    border = Color(0xFFE8D2C6),
    accent = Color(0xFFBF5330),
)

private val MossyLichenTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF1E2216),
    surface = Color(0xFF282E1E),
    textPrimary = Color(0xFFECEFE3),
    textSecondary = Color(0xFFA5AD92),
    border = Color(0xFF3B432C),
    accent = Color(0xFFA9C462),
)

private val DeepPineForestTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF14241A),
    surface = Color(0xFF1C3224),
    textPrimary = Color(0xFFE5F2E9),
    textSecondary = Color(0xFF8FB39B),
    border = Color(0xFF2A4735),
    accent = Color(0xFF67C284),
)

// 3. Dreamy (6 themes)
private val MoonlightLilacTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF1D1A2B),
    surface = Color(0xFF27233A),
    textPrimary = Color(0xFFEFEBF8),
    textSecondary = Color(0xFFA89EC4),
    border = Color(0xFF3A3454),
    accent = Color(0xFFB094F0),
)

private val RosewoodVelvetTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF291A20),
    surface = Color(0xFF36222B),
    textPrimary = Color(0xFFF5E9EE),
    textSecondary = Color(0xFFBF9AA8),
    border = Color(0xFF4D323E),
    accent = Color(0xFFE88AA8),
)

private val AuroraEmeraldTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF122422),
    surface = Color(0xFF19322F),
    textPrimary = Color(0xFFE2F3F0),
    textSecondary = Color(0xFF8CB8B2),
    border = Color(0xFF274A46),
    accent = Color(0xFF52D6B8),
)

private val ButtercreamSunTheme = stitchTheme(
    isDark = false,
    background = Color(0xFFF7F1DC),
    surface = Color(0xFFFCF8EC),
    textPrimary = Color(0xFF2B2414),
    textSecondary = Color(0xFF736548),
    border = Color(0xFFE6DBC0),
    accent = Color(0xFF9E6E18),
)

private val CeruleanLagoonTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF132030),
    surface = Color(0xFF1B2D42),
    textPrimary = Color(0xFFE6F0FA),
    textSecondary = Color(0xFF93ACC7),
    border = Color(0xFF2A4361),
    accent = Color(0xFF64B5F6),
)

private val MidnightOrchidTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF221629),
    surface = Color(0xFF2E1E38),
    textPrimary = Color(0xFFF2E8F7),
    textSecondary = Color(0xFFB399C2),
    border = Color(0xFF442E52),
    accent = Color(0xFFD48CE6),
)

// 4. Soft Dark (6 themes)
private val WarmCharcoalTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF1B1A18),
    surface = Color(0xFF262421),
    textPrimary = Color(0xFFEDEAE4),
    textSecondary = Color(0xFFA6A096),
    border = Color(0xFF383530),
    accent = Color(0xFFD1B17E),
)

private val MidnightNavyTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF141B29),
    surface = Color(0xFF1D273B),
    textPrimary = Color(0xFFE6ECF7),
    textSecondary = Color(0xFF94A3BF),
    border = Color(0xFF2C3B57),
    accent = Color(0xFF7AA2F7),
)

private val DeepOceanTealTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF112224),
    surface = Color(0xFF183033),
    textPrimary = Color(0xFFE2F0F2),
    textSecondary = Color(0xFF8EB0B5),
    border = Color(0xFF26474C),
    accent = Color(0xFF4FC3C7),
)

private val NordicSlateTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF1B1F24),
    surface = Color(0xFF252B32),
    textPrimary = Color(0xFFEAEFF5),
    textSecondary = Color(0xFF9AA5B2),
    border = Color(0xFF363F4A),
    accent = Color(0xFFA4B8CC),
)

private val CrimsonVelvetTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF261619),
    surface = Color(0xFF341E22),
    textPrimary = Color(0xFFF5E9EB),
    textSecondary = Color(0xFFBD99A0),
    border = Color(0xFF4A2D33),
    accent = Color(0xFFE07A88),
)

private val DeepVioletInkTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF191528),
    surface = Color(0xFF231E38),
    textPrimary = Color(0xFFECE9F8),
    textSecondary = Color(0xFF9E97BF),
    border = Color(0xFF352E54),
    accent = Color(0xFF9985F2),
)

// 5. Glass (2 themes)
private val IosDarkGlassTheme = stitchTheme(
    isDark = true,
    background = Color(0xFF161B26),
    surface = Color(0x94283042),
    textPrimary = Color(0xFFEDF2FA),
    textSecondary = Color(0xFFA0AEC2),
    border = Color(0x24FFFFFF),
    accent = Color(0xFF7AA8FF),
    surfaceVariant = Color(0xB82E374D),
    surfaceContainerLow = Color(0xD9222938),
    backgroundBrush = Brush.linearGradient(
        colors = listOf(Color(0xFF161B26), Color(0xFF1E1B2E), Color(0xFF18242C)),
    ),
)

private val IosFrostedGlassTheme = stitchTheme(
    isDark = false,
    background = Color(0xFFDCE6F2),
    surface = Color(0x94FFFFFF),
    textPrimary = Color(0xFF18202C),
    textSecondary = Color(0xFF4F5B6B),
    border = Color(0xA6FFFFFF),
    accent = Color(0xFF3B6FD8),
    surfaceVariant = Color(0xB8E6EDF7),
    surfaceContainerLow = Color(0xD9F4F7FB),
    backgroundBrush = Brush.linearGradient(
        colors = listOf(Color(0xFFDCE6F2), Color(0xFFE8E2F4), Color(0xFFF2E6EA)),
    ),
)

val LocalMiruExtraColors = staticCompositionLocalOf { SoftSepiaFolioTheme.extra }

// === Photo theme: derived from the picture, verified against the plates ===
// Photo theme contrast rules:
//  1. Plates are ALWAYS dark: hue from the picture's accent swatch, saturation
//     clamped 0.12–0.45, lightness on a fixed ladder (0.08 / 0.13 / 0.16 /
//     0.22 / 0.27). They can never become mid-tones where neither white nor
//     black ink works.
//  2. Every ink/accent is generated from hue + lightness and then passed
//     through ensureContrastOn() against all plates via plateBackdrops() —
//     worst case over black photo AND the post-veil ceiling: ink 7:1,
//     muted/primary/error 4.5:1.
//  3. Accent fills double as text (links, "Open"), so they are held to the
//     TEXT floor, not the graphics floor.
//  4. onX colors are chosen by contrastInkFor against their own fill.
private fun photoThemeColors(p: BgPalette): ThemeColors {
    val a = p.accent.toHsl()
    val hue = a[0]
    val tint = a[1].coerceIn(0.12f, 0.45f)
    val background = hslColor(hue, tint, 0.08f)
    val surface = hslColor(hue, tint, 0.13f)
    val surfaceLow = hslColor(hue, tint, 0.16f)
    val surfaceHigh = hslColor(hue, tint, 0.22f)
    val surfaceHighest = hslColor(hue, tint, 0.27f)
    val outlineVariant = hslColor(hue, tint, 0.31f)
    val outline = hslColor(hue, tint, 0.38f)
    val backs = plateBackdrops(listOf(surface, surfaceLow, surfaceHigh, surfaceHighest), PlateAlpha)

    val onSurface = hslColor(hue, 0.06f, 0.94f).ensureContrastOn(backs, ContrastFloor.Strong)
    val onSurfaceVariant = hslColor(hue, 0.06f, 0.84f).ensureContrastOn(backs, ContrastFloor.Body)
    val muted = hslColor(hue, 0.06f, 0.74f).ensureContrastOn(backs, ContrastFloor.Body)

    val accentSat = a[1].coerceIn(0.45f, 0.90f)
    val primary = hslColor(hue, accentSat, 0.72f).ensureContrastOn(backs, ContrastFloor.Body)
    val onPrimary = contrastInkFor(primary, false, listOf(Color(0xFF171916)))
    val primaryContainer = hslColor(hue, (accentSat * 0.7f).coerceIn(0.20f, 0.50f), 0.24f)
    val onPrimaryContainer = hslColor(hue, 0.50f, 0.90f)
        .ensureContrastOn(listOf(primaryContainer), ContrastFloor.Strong)
    val error = Color(0xFFDB8C7E).ensureContrastOn(backs, ContrastFloor.Body)

    val scheme = WarmCharcoalTheme.scheme.copy(
        background = background,
        onBackground = onSurface,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceLow,
        onSurfaceVariant = onSurfaceVariant,
        surfaceContainerLow = surfaceLow,
        surfaceContainer = surfaceLow,
        surfaceContainerHigh = surfaceHigh,
        surfaceContainerHighest = surfaceHighest,
        outline = outline,
        outlineVariant = outlineVariant,
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = primary,
        onSecondary = onPrimary,
        error = error,
    )
    val extra = WarmCharcoalTheme.extra.copy(
        accent = primary,
        onAccent = onPrimary,
        warm = primary,
        muted = muted,
    )
    return ThemeColors(scheme, extra)
}

// Vertical black veil, one stop per measured band (screen position).
private fun photoVeilBrush(bands: List<Float>?): Brush {
    val alphas = bands ?: List(BgBands) { BgVeilAlpha }
    val n = alphas.size
    val stops = Array(n) { i -> ((i + 0.5f) / n) to Color.Black.copy(alpha = alphas[i]) }
    return Brush.verticalGradient(*stops)
}

@Composable
private fun themeColorsFor(mode: ThemeMode, bgPalette: BgPalette? = null): ThemeColors {
    // Custom with a decoded image palette: the whole theme is built from
    // the picture M3-dynamic-color style — the vibrant seed re-tints the
    // primary/accent roles AND the dark/muted swatches carry the surface
    // family and dividers. Every role falls back to its WarmCharcoal value on a
    // missing/bad swatch (never a crash, never unreadable).
    if (mode == ThemeMode.Custom && bgPalette != null) return photoThemeColors(bgPalette)
    return when (mode) {
        ThemeMode.SoftSepiaFolio -> SoftSepiaFolioTheme
        ThemeMode.MatchaCream -> MatchaCreamTheme
        ThemeMode.SakuraMilk -> SakuraMilkTheme
        ThemeMode.LavenderCloud -> LavenderCloudTheme
        ThemeMode.MorningSky -> MorningSkyTheme
        ThemeMode.EucalyptusSage -> EucalyptusSageTheme
        ThemeMode.TerracottaClay -> TerracottaClayTheme
        ThemeMode.ApricotClay -> ApricotClayTheme
        ThemeMode.MossyLichen -> MossyLichenTheme
        ThemeMode.DeepPineForest -> DeepPineForestTheme
        ThemeMode.MoonlightLilac -> MoonlightLilacTheme
        ThemeMode.RosewoodVelvet -> RosewoodVelvetTheme
        ThemeMode.AuroraEmerald -> AuroraEmeraldTheme
        ThemeMode.ButtercreamSun -> ButtercreamSunTheme
        ThemeMode.CeruleanLagoon -> CeruleanLagoonTheme
        ThemeMode.MidnightOrchid -> MidnightOrchidTheme
        ThemeMode.WarmCharcoal -> WarmCharcoalTheme
        ThemeMode.MidnightNavy -> MidnightNavyTheme
        ThemeMode.DeepOceanTeal -> DeepOceanTealTheme
        ThemeMode.NordicSlate -> NordicSlateTheme
        ThemeMode.CrimsonVelvet -> CrimsonVelvetTheme
        ThemeMode.DeepVioletInk -> DeepVioletInkTheme
        ThemeMode.IosDarkGlass -> IosDarkGlassTheme
        ThemeMode.IosFrostedGlass -> IosFrostedGlassTheme
        // Custom rides the WarmCharcoal palette; the image (if any) is drawn
        // separately behind the content.
        ThemeMode.Custom -> WarmCharcoalTheme
        // System (the default for new installs) is the iOS glass pair:
        // phone in light mode -> Frosted Glass, phone in dark mode ->
        // Dark Glass. An explicit theme pick is stored and never routed
        // through here.
        ThemeMode.System ->
            if (isSystemInDarkTheme()) IosDarkGlassTheme else IosFrostedGlassTheme
    }
}

@Composable
fun MiruTheme(
    mode: ThemeMode,
    background: ThemeBackground = ThemeBackground.None,
    // Decoded by the host (SAF/cache stays in :app); null falls back to the
    // flat palette while the picture loads or when it cannot be decoded.
    backgroundBitmap: ImageBitmap? = null,
    // Numbers inside the theme must use the interface language, not the device
    // one, so the host passes its chosen locale down.
    locale: Locale = Locale.getDefault(),
    content: @Composable () -> Unit,
) {
    val bgSource = (background as? ThemeBackground.Image)?.source
    // Palette rides the same source: image colors re-tint Custom (Night
    // fallback while loading or on bad swatches — never a crash).
    val bgPalette = if (mode == ThemeMode.Custom) rememberBgPalette(bgSource) else null
    val colors = themeColorsFor(mode, bgPalette)
    val veilBrush = remember(bgPalette) { photoVeilBrush(bgPalette?.veilBands) }
    val bgBitmap = if (background is ThemeBackground.Image) backgroundBitmap else null
    // Theme and background are independent: a background image can sit
    // behind ANY theme. Only Custom derives its palette/ink from the photo
    // (onImage); other themes keep their own colors over a theme-tinted veil.
    val onImage = bgBitmap != null && mode == ThemeMode.Custom
    CompositionLocalProvider(
        LocalMiruExtraColors provides colors.extra,
        LocalMiruOnImage provides onImage,
        LocalMiruLocale provides locale,
    ) {
        MaterialTheme(
            colorScheme = colors.scheme,
            typography = MiruTypography,
            shapes = MiruShapes,
        ) {
            // One stable wrapper for the lifetime of this theme: switching
            // between a photo background and a flat palette must not dispose
            // the caller's subtree (it would drop the shell's sheet/nav state).
            // The layers are conditional, the content slot is not.
            Box(
                modifier = when {
                    bgBitmap != null -> Modifier.fillMaxSize()
                    background is ThemeBackground.Image -> Modifier
                        .fillMaxSize()
                        .background(colors.scheme.background)
                    else -> Modifier
                },
            ) {
                // The full-bleed layer exists only with a real bitmap: an
                // unconditional fillMaxSize Box would also stretch size-wrapping
                // hosts (theme preview tiles nest MiruTheme inside LazyRow items).
                // A requested image that is still loading or failed to decode
                // falls back to the flat palette so transparent chrome never
                // floats over the window background.
                if (bgBitmap != null) {
                    Image(
                        bitmap = bgBitmap,
                        contentDescription = null,
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop,
                    )
                    // Adaptive veil: alpha per screen band is MEASURED from the
                    // picture (BgPalette.veilBands) so light ink holds 4.5:1
                    // over its brightest pixels. Dark art keeps the thin 0.28,
                    // bright art gets up to 0.64 — and only where it is bright.
                    Box(
                        Modifier
                            .matchParentSize()
                            .background(
                                if (onImage) {
                                    veilBrush
                                } else {
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            colors.scheme.background.copy(alpha = 0.62f),
                                            colors.scheme.background.copy(alpha = 0.62f),
                                        ),
                                    )
                                },
                            ),
                    )
                }
                content()
            }
        }
    }
}
