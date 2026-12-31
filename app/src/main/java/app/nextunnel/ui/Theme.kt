package app.nextunnel.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import app.nextunnel.R

/** Bundled Inter so weights render truly bold on every device. */
val NexFont = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
    Font(R.font.inter_extrabold, FontWeight.ExtraBold),
)

private val NexTypography = Typography().let { base ->
    Typography(
        displayLarge = base.displayLarge.copy(fontFamily = NexFont),
        displayMedium = base.displayMedium.copy(fontFamily = NexFont),
        displaySmall = base.displaySmall.copy(fontFamily = NexFont),
        headlineLarge = base.headlineLarge.copy(fontFamily = NexFont),
        headlineMedium = base.headlineMedium.copy(fontFamily = NexFont),
        headlineSmall = base.headlineSmall.copy(fontFamily = NexFont),
        titleLarge = base.titleLarge.copy(fontFamily = NexFont),
        titleMedium = base.titleMedium.copy(fontFamily = NexFont),
        titleSmall = base.titleSmall.copy(fontFamily = NexFont),
        bodyLarge = base.bodyLarge.copy(fontFamily = NexFont),
        bodyMedium = base.bodyMedium.copy(fontFamily = NexFont),
        bodySmall = base.bodySmall.copy(fontFamily = NexFont),
        labelLarge = base.labelLarge.copy(fontFamily = NexFont),
        labelMedium = base.labelMedium.copy(fontFamily = NexFont),
        labelSmall = base.labelSmall.copy(fontFamily = NexFont),
    )
}

enum class ThemeMode { System, Light, Dark }

/**
 * Monochrome slate palette in the style of the reference screenshots:
 * near-black background, one large soft card, pale slate-blue switches.
 * Values are snapshot state so the theme sheet can restyle the whole UI.
 */
object NexColors {
    val BrandMint = Color(0xFF5FD3A5)
    var OnAccent by mutableStateOf(Color.White)
    var Background by mutableStateOf(Color(0xFF0A0B0E))
    var Surface by mutableStateOf(Color(0xFF15181F))
    var SurfaceVariant by mutableStateOf(Color(0xFF1E222B))
    var Circle by mutableStateOf(Color(0xFF232730))
    var Border by mutableStateOf(Color(0xFF262B35))
    var TextPrimary by mutableStateOf(Color(0xFFF2F4F8))
    var TextSecondary by mutableStateOf(Color(0xFF9AA3B2))
    var Accent by mutableStateOf(Color(0xFF46587A))
    var AccentSoft by mutableStateOf(Color(0xFFA9BCDD))
    var SwitchTrack by mutableStateOf(Color(0xFFC7D3EA))
    var SwitchThumb by mutableStateOf(Color(0xFF3D4E6E))
    var Teal by mutableStateOf(Color(0xFF5FD3A5))
    var Amber by mutableStateOf(Color(0xFFFBBF24))
    var Sky by mutableStateOf(Color(0xFF7DD3FC))
    var Danger by mutableStateOf(Color(0xFFF87171))

    // Dynamic colors: accent follows the wallpaper palette when the
    // system provides one; off keeps the bright mint brand.
    fun apply(dark: Boolean, dynamic: Boolean, dynAccent: Color? = null, dynOnAccent: Color? = null, dynSoft: Color? = null) {
        if (dark) {
            Background = Color(0xFF0A0B0E)
            Surface = Color(0xFF15181F)
            SurfaceVariant = Color(0xFF232833)
            Circle = Color(0xFF282F3B)
            Border = Color(0xFF343B47)
            TextPrimary = Color(0xFFF2F4F8)
            TextSecondary = Color(0xFF9AA3B2)
            SwitchTrack = Color(0xFFC7D3EA)
            SwitchThumb = Color(0xFF3D4E6E)
            Teal = Color(0xFF5FD3A5)
            Amber = Color(0xFFFBBF24)
            Sky = Color(0xFF7DD3FC)
            Danger = Color(0xFFF87171)
        } else {
            Background = Color(0xFFF4F6FA)
            Surface = Color(0xFFFFFFFF)
            SurfaceVariant = Color(0xFFE2E8F2)
            Circle = Color(0xFFDCE4EF)
            Border = Color(0xFFC3CCDA)
            TextPrimary = Color(0xFF14181F)
            TextSecondary = Color(0xFF5D6878)
            SwitchTrack = Color(0xFF46587A)
            SwitchThumb = Color(0xFFFFFFFF)
            // Darker variants: the bright dark-mode values are unreadable
            // as text/icons on the light surface.
            Teal = Color(0xFF0E7C5B)
            Amber = Color(0xFFB45309)
            Sky = Color(0xFF0369A1)
            Danger = Color(0xFFB91C1C)
        }
        if (dynamic) {
            // primary/onPrimary are a guaranteed-contrast pair in both
            // modes (pale+dark in dark, saturated+white in light), so the
            // switch thumb takes onPrimary — never the track colour.
            Accent = dynAccent ?: Color(0xFF46587A)
            OnAccent = dynOnAccent ?: Color.White
            AccentSoft = dynSoft ?: if (dark) Color(0xFFA9BCDD) else Color(0xFF46587A)
            SwitchTrack = Accent
            SwitchThumb = OnAccent
        } else if (dark) {
            Accent = BrandMint
            AccentSoft = BrandMint
            OnAccent = Color(0xFF0B0F14)
            SwitchTrack = BrandMint
            SwitchThumb = Color(0xFF124D3D)
        } else {
            // Bright mint on white has no edge; the deep teal carries
            // white text and stays visible as a switch track.
            Accent = Color(0xFF0E7C5B)
            AccentSoft = Color(0xFF0E7C5B)
            OnAccent = Color.White
            SwitchTrack = Color(0xFF0E7C5B)
            SwitchThumb = Color.White
        }
    }
}

@Composable
fun NexTunnelTheme(dark: Boolean = true, content: @Composable () -> Unit) {
    val scheme = if (dark) {
        darkColorScheme(
            primary = NexColors.Accent,
            onPrimary = NexColors.OnAccent,
            background = NexColors.Background,
            onBackground = NexColors.TextPrimary,
            surface = NexColors.Surface,
            onSurface = NexColors.TextPrimary,
            surfaceVariant = NexColors.SurfaceVariant,
            onSurfaceVariant = NexColors.TextSecondary,
            outline = NexColors.Border,
            outlineVariant = NexColors.Border,
            surfaceContainer = NexColors.Surface,
            surfaceContainerHigh = NexColors.SurfaceVariant,
            surfaceContainerHighest = NexColors.Circle,
            error = NexColors.Danger,
            onError = NexColors.Background,
            errorContainer = NexColors.Danger.copy(alpha = 0.18f),
            onErrorContainer = NexColors.Danger,
        )
    } else {
        lightColorScheme(
            primary = NexColors.Accent,
            onPrimary = NexColors.OnAccent,
            background = NexColors.Background,
            onBackground = NexColors.TextPrimary,
            surface = NexColors.Surface,
            onSurface = NexColors.TextPrimary,
            surfaceVariant = NexColors.SurfaceVariant,
            onSurfaceVariant = NexColors.TextSecondary,
            outline = NexColors.Border,
            outlineVariant = NexColors.Border,
            surfaceContainer = NexColors.Surface,
            surfaceContainerHigh = NexColors.SurfaceVariant,
            surfaceContainerHighest = NexColors.Circle,
            error = NexColors.Danger,
            onError = NexColors.Background,
            errorContainer = NexColors.Danger.copy(alpha = 0.18f),
            onErrorContainer = NexColors.Danger,
        )
    }
    MaterialTheme(colorScheme = scheme, typography = NexTypography) {
        CompositionLocalProvider(
            LocalContentColor provides NexColors.TextPrimary,
            androidx.compose.foundation.LocalIndication provides
                androidx.compose.material3.ripple(
                    color = NexColors.AccentSoft.copy(alpha = 0.35f),
                ),
        ) {
            content()
        }
    }
}
