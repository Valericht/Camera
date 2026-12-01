package app.twincam.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.twincam.R
import app.twincam.domain.model.*
import app.twincam.ui.theme.TwinColor
import app.twincam.ui.theme.TwinType

@Composable
fun ShutterButton(mode: CaptureMode, rec: RecordingUi, photoMode: Boolean, onClick: () -> Unit) {
    val recording = rec is RecordingUi.Recording || rec is RecordingUi.Swapping
    val finalizing = rec is RecordingUi.Finalizing
    val desc = when { photoMode -> stringResource(R.string.cd_shutter); recording -> stringResource(R.string.cd_rec_stop); else -> stringResource(R.string.cd_rec_start) }
    Tap(onClick, enabled = !finalizing, desc = desc, modifier = Modifier.size(72.dp)) {
        Canvas(Modifier.size(72.dp)) {
            drawCircle(TwinColor.TextPrimary, radius = size.minDimension / 2 - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
            val c = center
            when {
                photoMode -> drawCircle(TwinColor.TextPrimary, radius = size.minDimension / 2 - 6.dp.toPx(), center = c)
                recording -> {
                    val s = 28.dp.toPx()
                    drawRoundRect(TwinColor.AccentRec, Offset(c.x - s / 2, c.y - s / 2), Size(s, s), CornerRadius(8.dp.toPx()))
                }
                finalizing -> {
                    val s = 28.dp.toPx()
                    drawRoundRect(TwinColor.AccentRec.copy(alpha = 0.3f), Offset(c.x - s / 2, c.y - s / 2), Size(s, s), CornerRadius(8.dp.toPx()))
                }
                else -> {
                    drawCircle(TwinColor.TextPrimary, radius = size.minDimension / 2 - 6.dp.toPx(), center = c)
                    drawCircle(TwinColor.AccentRec, radius = 6.dp.toPx(), center = c)
                }
            }
        }
        if (finalizing) CircularProgressIndicator(Modifier.size(70.dp), color = TwinColor.TextPrimary, strokeWidth = 1.5.dp)
    }
}

/** Swap tidak pernah disabled (AC-01.5): saat swap ikon berputar, tap tetap diterima tetapi diabaikan di coordinator. */
@Composable
fun SwapButton(swapping: Boolean, onClick: () -> Unit) {
    val t = rememberInfiniteTransition(label = "swap")
    val deg by t.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "deg")
    Tap(onClick, desc = stringResource(R.string.cd_swap), state = if (swapping) stringResource(R.string.label_swapping) else null, modifier = Modifier.size(56.dp)) {
        Text("⟲", color = TwinColor.TextPrimary, fontSize = 28.sp, modifier = Modifier.rotate(if (swapping) -deg else 0f))
    }
}

@Composable
fun GalleryThumb(bitmapUri: String?, onClick: () -> Unit, content: @Composable () -> Unit) {
    Tap(onClick, desc = stringResource(R.string.cd_gallery), modifier = Modifier.size(56.dp)) {
        Box(Modifier.size(48.dp).clip(CircleShape).border(1.dp, TwinColor.Line, CircleShape)) { content() }
    }
}

@Composable
fun ModeCarousel(selected: CaptureMode, locked: Boolean, onSelect: (CaptureMode) -> Unit) {
    val items = listOf(CaptureMode.PHOTO to R.string.mode_photo, CaptureMode.VIDEO to R.string.mode_video,
        CaptureMode.PRO to R.string.mode_pro, CaptureMode.DUAL to R.string.mode_dual)
    Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        items.forEach { (m, res) ->
            Tap({ onSelect(m) }, enabled = !locked, state = if (m == selected) "dipilih" else null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(res), style = TwinType.Chip,
                        color = when { locked -> TwinColor.TextDisabled; m == selected -> TwinColor.TextPrimary; else -> TwinColor.TextSecondary })
                    if (m == selected) { Spacer(Modifier.height(2.dp)); Dot(TwinColor.AccentActive, 4) }
                }
            }
        }
    }
}
