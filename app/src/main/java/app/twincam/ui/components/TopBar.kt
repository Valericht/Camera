package app.twincam.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.twincam.R
import app.twincam.domain.model.*
import app.twincam.ui.theme.TwinColor
import app.twincam.ui.theme.TwinType
import androidx.compose.animation.core.*
import androidx.compose.runtime.getValue

@Composable
fun TopBar(
    ui: UiState, onFlash: () -> Unit, onTimer: () -> Unit, onSettings: () -> Unit, onLog: () -> Unit, onFormat: () -> Unit,
) {
    val recording = ui.recording is RecordingUi.Recording || ui.recording is RecordingUi.Swapping
    val elapsed = when (val r = ui.recording) { is RecordingUi.Recording -> r.elapsedMs; is RecordingUi.Swapping -> r.elapsedMs; else -> 0L }
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        // Kiri: flash/timer (foto) atau senter (mode lain, tidak diimplementasikan v1)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            if (ui.mode == CaptureMode.PHOTO) {
                Tap(onFlash, desc = stringResource(R.string.cd_flash), state = ui.flash.name) { Text("⚡", color = if (ui.flash == FlashMode.OFF) TwinColor.TextSecondary else TwinColor.AccentActive, fontSize = 18.sp) }
                Tap(onTimer, desc = stringResource(R.string.cd_timer)) { Text(if (ui.timerSec == 0) "⏱" else "${ui.timerSec}", color = if (ui.timerSec == 0) TwinColor.TextSecondary else TwinColor.TextPrimary, style = TwinType.Value) }
            }
        }
        // Tengah: info format
        Row(Modifier.weight(3f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (recording) {
                BlinkDot()
                Spacer(Modifier.width(8.dp))
                Text(formatClock(elapsed), style = TwinType.Timer, color = TwinColor.AccentRec)
                ui.storage.remainingSec?.let {
                    Spacer(Modifier.width(8.dp))
                    Text("· " + stringResource(R.string.label_remaining, formatRemaining(it)), style = TwinType.Label,
                        color = if (ui.storage.low) TwinColor.AccentActive else TwinColor.TextSecondary)
                }
            } else if (ui.mode != CaptureMode.PHOTO) {
                val parts = ui.formatLabel.split(" · ")
                parts.forEachIndexed { i, p ->
                    if (i > 0) Text(" · ", style = TwinType.Top, color = TwinColor.TextSecondary)
                    if (p.startsWith("LOG:")) {
                        val on = p.endsWith("ON")
                        Tap(onLog, enabled = ui.log.enabled, state = if (on) "LOG, hidup" else "LOG, mati", desc = "LOG") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (on) { Dot(TwinColor.AccentActive, 4); Spacer(Modifier.width(4.dp)) }
                                Text(p, style = TwinType.Top, color = if (!ui.log.enabled) TwinColor.TextDisabled else if (on) TwinColor.TextPrimary else TwinColor.TextSecondary)
                            }
                        }
                    } else Tap(onFormat, enabled = i == 0 && ui.mode != CaptureMode.DUAL && !ui.locked) {
                        Text(p.uppercase(), style = TwinType.Top, color = TwinColor.TextPrimary)
                    }
                }
            }
        }
        // Kanan: pengaturan + baterai
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (!recording) Tap(onSettings, desc = stringResource(R.string.cd_settings)) { Text("⚙", color = TwinColor.TextPrimary, fontSize = 20.sp) }
            Battery(ui.battery)
        }
    }
}

@Composable
private fun BlinkDot() {
    val t = rememberInfiniteTransition(label = "rec")
    val a by t.animateFloat(0.4f, 1f, infiniteRepeatable(tween(1000, easing = EaseInOut), RepeatMode.Reverse), label = "a")
    Box(Modifier.alpha(a)) { Dot(TwinColor.AccentRec, 10) }
}

@Composable
private fun Battery(pct: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
        Box(Modifier.width(18.dp).height(10.dp).border(1.5.dp, TwinColor.TextSecondary, RoundedCornerShape(2.dp)).padding(1.5.dp)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((pct.coerceIn(0, 100) / 100f)).background(TwinColor.TextPrimary))
        }
        Spacer(Modifier.width(4.dp))
        Text("$pct%", style = TwinType.Label, color = TwinColor.TextSecondary)
    }
}
