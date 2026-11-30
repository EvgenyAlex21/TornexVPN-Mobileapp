package app.tornex.vpn

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Full-screen canvas with a soft accent glow that follows the connection state. */
@Composable
internal fun NxBackground(accent: Color, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val animated by animateColorAsState(accent, tween(600), label = "bg-accent")
    Box(
        modifier
            .fillMaxSize()
            .background(Nx.Bg)
            .background(
                Brush.verticalGradient(
                    listOf(animated.copy(alpha = 0.16f), Color.Transparent),
                    endY = 900f
                )
            )
    ) { content() }
}

@Composable
internal fun NxCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    borderColor: Color = Nx.Line,
    container: Color = Nx.Surface,
    padding: Int = 16,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(container)
            .border(1.dp, borderColor, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding.dp),
        content = content
    )
}

@Composable
internal fun NxPill(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 9.dp, vertical = 3.dp)
    ) {
        Text(text, color = color, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp)
    }
}

@Composable
internal fun NxScreenTitle(title: String, subtitle: String? = null) {
    Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Nx.Text)
        if (subtitle != null) Text(subtitle, fontSize = 13.sp, color = Nx.Muted, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
internal fun NxSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier.padding(start = 4.dp, top = 8.dp),
        fontSize = 11.sp,
        letterSpacing = 1.2.sp,
        fontWeight = FontWeight.SemiBold,
        color = Nx.Muted
    )
}

@Composable
internal fun NxPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .height(50.dp)
            .clip(shape)
            .background(if (enabled) Nx.Brand else Brush.linearGradient(listOf(Nx.SurfaceHigh, Nx.SurfaceHigh)))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (enabled) Color(0xFF0B0820) else Nx.Muted, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = if (enabled) Color(0xFF0B0820) else Nx.Muted, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
internal fun NxGhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    color: Color = Nx.Text
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(shape)
            .border(1.dp, Nx.Line, shape)
            .background(Nx.Surface)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        val tint = if (enabled) color else Nx.Muted
        if (icon != null) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = tint, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

@Composable
internal fun NxSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Nx.Text)
            Text(subtitle, fontSize = 12.sp, color = Nx.Muted, modifier = Modifier.padding(top = 2.dp))
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Nx.Violet,
                uncheckedThumbColor = Nx.Muted,
                uncheckedTrackColor = Nx.SurfaceHigh,
                uncheckedBorderColor = Nx.Line
            )
        )
    }
}

@Composable
internal fun NxSegmented(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Nx.Bg).border(1.dp, Nx.Line, shape).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) Nx.SurfaceHigh else Color.Transparent)
                    .then(if (selected) Modifier.border(1.dp, Nx.Violet.copy(alpha = 0.5f), RoundedCornerShape(12.dp)) else Modifier)
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) Nx.Text else Nx.Muted,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun nxFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Nx.Text,
    unfocusedTextColor = Nx.Text,
    focusedContainerColor = Nx.Surface,
    unfocusedContainerColor = Nx.Surface,
    cursorColor = Nx.Violet,
    focusedBorderColor = Nx.Violet,
    unfocusedBorderColor = Nx.Line,
    focusedLabelColor = Nx.Violet,
    unfocusedLabelColor = Nx.Muted,
    focusedPlaceholderColor = Nx.Muted,
    unfocusedPlaceholderColor = Nx.Muted
)

@Composable
internal fun NxSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    leading: ImageVector,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        leadingIcon = { Icon(leading, null, tint = Nx.Muted) },
        placeholder = { Text(placeholder, fontSize = 13.sp) },
        colors = nxFieldColors()
    )
}

/** Big round connect button: idle glow, pulsing rings when live, rotating arc while connecting. */
@Composable
internal fun PowerButton(connected: Boolean, starting: Boolean, failed: Boolean, compact: Boolean = false, onClick: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "power")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse"
    )
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "spin"
    )
    val target = when {
        connected -> Nx.Green
        starting -> Nx.Amber
        failed -> Nx.Red
        else -> Nx.Violet
    }
    val accent by animateColorAsState(target, tween(450), label = "power-accent")
    Box(Modifier.size(if (compact) 184.dp else 244.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val r = size.minDimension / 2f
            drawCircle(
                Brush.radialGradient(
                    listOf(accent.copy(alpha = if (connected || starting) 0.34f else 0.16f), Color.Transparent),
                    center = c,
                    radius = r
                ),
                radius = r
            )
            if (connected || starting) {
                repeat(2) { i ->
                    val t = (pulse + i * 0.5f) % 1f
                    drawCircle(
                        accent.copy(alpha = (1f - t) * 0.4f),
                        radius = r * 0.56f + r * 0.44f * t,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
            drawCircle(accent.copy(alpha = 0.22f), radius = r * 0.62f, style = Stroke(width = 1.5.dp.toPx()))
            if (starting) {
                val arc = r * 0.62f
                drawArc(
                    color = accent,
                    startAngle = spin,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = Offset(c.x - arc, c.y - arc),
                    size = Size(arc * 2f, arc * 2f),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
        Box(
            Modifier
                .size(if (compact) 104.dp else 138.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(accent, accent.copy(alpha = 0.72f))))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.PowerSettingsNew, contentDescription = "Подключить или отключить VPN", tint = Color(0xFF06070C), modifier = Modifier.size(if (compact) 44.dp else 58.dp))
        }
    }
}

internal data class NxNavItem(val label: String, val icon: ImageVector)

/** Floating pill navigation, similar to modern VPN clients. */
@Composable
internal fun NxBottomNav(items: List<NxNavItem>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(30.dp)
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 12.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(0xF2141622))
                .border(1.dp, Nx.Line, shape)
                .padding(6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            items.forEachIndexed { index, item ->
                val active = index == selected
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(if (active) Nx.Violet.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable { onSelect(index) }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(item.icon, contentDescription = item.label, tint = if (active) Nx.Violet else Nx.Muted, modifier = Modifier.size(22.dp))
                    Text(
                        item.label,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) Nx.Text else Nx.Muted,
                        modifier = Modifier.padding(top = 2.dp),
                        maxLines = 1
                    )
                }
            }
        }
    }
}
