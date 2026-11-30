package app.tornex.vpn

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Tornex design tokens: near-black canvas, violet→cyan brand gradient, soft bordered surfaces. */
internal object Nx {
    var Bg = Color(0xFF07080D)
    var Surface = Color(0xFF11131C)
    var SurfaceHigh = Color(0xFF181B27)
    var Line = Color(0xFF242839)
    var Text = Color(0xFFF2F3F8)
    var Muted = Color(0xFF8A90A6)
    var Violet = Color(0xFF8B7BFF)
    var Cyan = Color(0xFF22D3EE)
    var Green = Color(0xFF34D399)
    var Amber = Color(0xFFFBBF24)
    var Red = Color(0xFFFB7185)
    var Brand: Brush = Brush.linearGradient(listOf(Violet, Cyan))

    fun applyPalette(dark: Boolean) {
        if (dark) {
            Bg = Color(0xFF07080D); Surface = Color(0xFF11131C); SurfaceHigh = Color(0xFF181B27)
            Line = Color(0xFF242839); Text = Color(0xFFF2F3F8); Muted = Color(0xFF8A90A6)
            Violet = Color(0xFF8B7BFF); Cyan = Color(0xFF22D3EE); Green = Color(0xFF34D399)
            Amber = Color(0xFFFBBF24); Red = Color(0xFFFB7185)
        } else {
            Bg = Color(0xFFF5F6FA); Surface = Color(0xFFFFFFFF); SurfaceHigh = Color(0xFFEEF0F7)
            Line = Color(0xFFD8DCE8); Text = Color(0xFF171927); Muted = Color(0xFF626A7C)
            Violet = Color(0xFF6655D8); Cyan = Color(0xFF087F9C); Green = Color(0xFF13865D)
            Amber = Color(0xFF9A6500); Red = Color(0xFFCE4560)
        }
        Brand = Brush.linearGradient(listOf(Violet, Cyan))
    }
}

private val TornexShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
internal fun TornexTheme(themeMode: String = "dark", fontScale: Float = 1.0f, content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        "light" -> false
        "system" -> isSystemInDarkTheme()
        else -> true
    }
    Nx.applyPalette(dark)
    val scheme = if (dark) darkColorScheme(
        primary = Nx.Violet, onPrimary = Color(0xFF0B0820), secondary = Nx.Cyan,
        onSecondary = Color(0xFF031A1F), background = Nx.Bg, onBackground = Nx.Text,
        surface = Nx.Surface, onSurface = Nx.Text, surfaceVariant = Nx.SurfaceHigh,
        onSurfaceVariant = Nx.Muted, surfaceContainerHigh = Color(0xFF161927),
        surfaceContainerHighest = Color(0xFF1B1F2E), outline = Nx.Line,
        outlineVariant = Nx.Line, error = Nx.Red
    ) else lightColorScheme(
        primary = Nx.Violet, onPrimary = Color.White, secondary = Nx.Cyan,
        onSecondary = Color.White, background = Nx.Bg, onBackground = Nx.Text,
        surface = Nx.Surface, onSurface = Nx.Text, surfaceVariant = Nx.SurfaceHigh,
        onSurfaceVariant = Nx.Muted, surfaceContainerHigh = Color(0xFFE9ECF4),
        surfaceContainerHighest = Color(0xFFE1E5EF), outline = Nx.Line,
        outlineVariant = Nx.Line, error = Nx.Red
    )
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides density.copy(fontScale = (density.fontScale * fontScale).coerceIn(0.75f, 1.6f))) {
        MaterialTheme(colorScheme = scheme, shapes = TornexShapes, content = content)
    }
}
