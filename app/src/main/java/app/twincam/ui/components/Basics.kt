package app.twincam.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import app.twincam.ui.theme.TwinColor
import app.twincam.ui.theme.TwinType

fun formatClock(ms: Long): String {
    val s = ms / 1000
    return String.format(java.util.Locale.US, "%02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
}

fun formatRemaining(sec: Long): String = formatClock(sec * 1000)

/** Teks yang bisa diketuk dengan area sentuh ≥ 48 dp. */
@Composable
fun Tap(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    desc: String? = null, state: String? = null, content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { desc?.let { contentDescription = it }; state?.let { stateDescription = it } },
        contentAlignment = Alignment.Center, content = content,
    )
}

/** Chip: aktif = teks putih + titik amber; tidak aktif = textSecondary (Design §3.5). */
@Composable
fun TwinChip(text: String, active: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Tap(onClick, enabled = enabled, state = if (active) "aktif" else "nonaktif", modifier = Modifier.height(48.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
            if (active) { Dot(TwinColor.AccentActive, 4); Spacer(Modifier.width(6.dp)) }
            Text(text, style = TwinType.Chip,
                color = when { !enabled -> TwinColor.TextDisabled; active -> TwinColor.TextPrimary; else -> TwinColor.TextSecondary })
        }
    }
}

@Composable
fun Dot(color: Color, sizeDp: Int) {
    Box(Modifier.size(sizeDp.dp).clip(CircleShape).background(color))
}

@Composable
fun TextToggle(label: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Tap(onClick, enabled = enabled, state = if (on) "aktif" else "mati", modifier = Modifier.height(48.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp)) {
            if (on) { Dot(TwinColor.AccentActive, 4); Spacer(Modifier.width(4.dp)) }
            Text(label, style = TwinType.Label, color = if (!enabled) TwinColor.TextDisabled else if (on) TwinColor.TextPrimary else TwinColor.TextSecondary)
        }
    }
}

@Composable
fun Capsule(text: String, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(50)).background(TwinColor.Surface).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(text, style = TwinType.Toast, color = TwinColor.TextPrimary)
    }
}
