package app.tornex.vpn

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import android.os.Build
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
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

    fun applyPalette(dark: Boolean, themeMode: String) {
        when (themeMode) {
            "green" -> {
                Bg = Color(0xFF071A12); Surface = Color(0xFF0D241A); SurfaceHigh = Color(0xFF163326)
                Line = Color(0xFF274A37); Text = Color(0xFFE7F2E9); Muted = Color(0xFF9BB2A3)
                Violet = Color(0xFFB8E34F); Cyan = Color(0xFF5CC8B0); Green = Color(0xFFB8E34F)
                Amber = Color(0xFFF3C75B); Red = Color(0xFFFF7777)
            }
            "dendi" -> {
                Bg = Color(0xFF171006); Surface = Color(0xFF251907); SurfaceHigh = Color(0xFF38240B)
                Line = Color(0xFF5C3C0B); Text = Color(0xFFFFF3D6); Muted = Color(0xFFCAB78F)
                Violet = Color(0xFFF7B51B); Cyan = Color(0xFF5AA6D9); Green = Color(0xFFB9D64C)
                Amber = Color(0xFFF7B51B); Red = Color(0xFFE66B55)
            }
            "amoled" -> {
                Bg = Color.Black; Surface = Color(0xFF050505); SurfaceHigh = Color(0xFF101010)
                Line = Color(0xFF202020); Text = Color(0xFFF4F4F4); Muted = Color(0xFF9A9A9A)
                Violet = Color(0xFF8B7BFF); Cyan = Color(0xFF22D3EE); Green = Color(0xFF34D399)
                Amber = Color(0xFFFBBF24); Red = Color(0xFFFB7185)
            }
            else -> if (dark) {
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
        }
        Brand = Brush.linearGradient(listOf(Violet, Cyan))
    }

}

internal val LocalNxHapticsEnabled = staticCompositionLocalOf { true }

private val TornexShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
internal fun TornexTheme(
    themeMode: String = "dark",
    fontScale: Float = 1.0f,
    materialYouEnabled: Boolean = false,
    hapticsEnabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (themeMode) {
        "light" -> false
        "system" -> systemDark
        else -> true
    }
    Nx.applyPalette(dark, themeMode)
    val context = LocalContext.current
    val useDynamic = materialYouEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && themeMode in setOf("system", "dark", "light")
    val scheme = if (useDynamic) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (dark) darkColorScheme(
        primary = Nx.Violet, onPrimary = Color(0xFF0B0820), secondary = Nx.Cyan,
        onSecondary = Color(0xFF031A1F), background = Nx.Bg, onBackground = Nx.Text,
        surface = Nx.Surface, onSurface = Nx.Text, surfaceVariant = Nx.SurfaceHigh,
        onSurfaceVariant = Nx.Muted, surfaceContainerHigh = Nx.SurfaceHigh,
        surfaceContainerHighest = Nx.SurfaceHigh, outline = Nx.Line,
        outlineVariant = Nx.Line, error = Nx.Red
    ) else lightColorScheme(
        primary = Nx.Violet, onPrimary = Color.White, secondary = Nx.Cyan,
        onSecondary = Color.White, background = Nx.Bg, onBackground = Nx.Text,
        surface = Nx.Surface, onSurface = Nx.Text, surfaceVariant = Nx.SurfaceHigh,
        onSurfaceVariant = Nx.Muted, surfaceContainerHigh = Nx.SurfaceHigh,
        surfaceContainerHighest = Nx.SurfaceHigh, outline = Nx.Line,
        outlineVariant = Nx.Line, error = Nx.Red
    )
    val density = LocalDensity.current
    val scaledDensity = Density(
        density = density.density,
        fontScale = (density.fontScale * fontScale).coerceIn(0.75f, 1.6f)
    )
    CompositionLocalProvider(
        LocalDensity provides scaledDensity,
        LocalNxHapticsEnabled provides hapticsEnabled
    ) {
        MaterialTheme(colorScheme = scheme, shapes = TornexShapes, content = content)
    }
}
