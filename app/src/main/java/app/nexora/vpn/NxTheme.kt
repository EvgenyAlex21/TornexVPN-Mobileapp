package app.tornex.vpn

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Tornex design tokens: near-black canvas, violet→cyan brand gradient, soft bordered surfaces. */
internal object Nx {
    val Bg = Color(0xFF07080D)
    val Surface = Color(0xFF11131C)
    val SurfaceHigh = Color(0xFF181B27)
    val Line = Color(0xFF242839)
    val Text = Color(0xFFF2F3F8)
    val Muted = Color(0xFF8A90A6)
    val Violet = Color(0xFF8B7BFF)
    val Cyan = Color(0xFF22D3EE)
    val Green = Color(0xFF34D399)
    val Amber = Color(0xFFFBBF24)
    val Red = Color(0xFFFB7185)
    val Brand: Brush = Brush.linearGradient(listOf(Violet, Cyan))
}

private val TornexColorScheme = darkColorScheme(
    primary = Nx.Violet,
    onPrimary = Color(0xFF0B0820),
    secondary = Nx.Cyan,
    onSecondary = Color(0xFF031A1F),
    background = Nx.Bg,
    onBackground = Nx.Text,
    surface = Nx.Surface,
    onSurface = Nx.Text,
    surfaceVariant = Nx.SurfaceHigh,
    onSurfaceVariant = Nx.Muted,
    surfaceContainerHigh = Color(0xFF161927),
    surfaceContainerHighest = Color(0xFF1B1F2E),
    outline = Nx.Line,
    outlineVariant = Nx.Line,
    error = Nx.Red
)

private val TornexShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
internal fun TornexTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = TornexColorScheme, shapes = TornexShapes, content = content)
}
