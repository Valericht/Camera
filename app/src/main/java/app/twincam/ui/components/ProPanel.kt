package app.twincam.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.twincam.R
import app.twincam.domain.model.*
import app.twincam.ui.theme.TwinColor
import app.twincam.ui.theme.TwinType

/** Baris ringkas: ISO AUTO · SHUTTER AUTO · WB AUTO · FOCUS AUTO. */
@Composable
fun ProSummaryRow(v: ProValues, open: ProField?, onOpen: (ProField) -> Unit) {
    val auto = stringResource(R.string.label_auto)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        SummaryItem(stringResource(R.string.label_iso), v.iso?.toString() ?: auto, open == ProField.ISO) { onOpen(ProField.ISO) }
        SummaryItem(stringResource(R.string.label_shutter), v.shutterNs?.let { ProMapping.shutterLabel(it) } ?: auto, open == ProField.SHUTTER) { onOpen(ProField.SHUTTER) }
        SummaryItem(stringResource(R.string.label_wb), v.kelvin?.let { "${it}K" } ?: auto, open == ProField.WB) { onOpen(ProField.WB) }
        SummaryItem(stringResource(R.string.label_focus), v.focusDiopter?.let { if (it == 0f) "∞" else String.format(java.util.Locale.US, "%.1f", it) } ?: auto, open == ProField.FOCUS) { onOpen(ProField.FOCUS) }
    }
}

@Composable
private fun SummaryItem(label: String, value: String, active: Boolean, onClick: () -> Unit) {
    Tap(onClick, state = if (active) "terbuka" else null, modifier = Modifier.height(48.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (active) { Dot(TwinColor.AccentActive, 4); Spacer(Modifier.width(4.dp)) }
            Text(label, style = TwinType.Label, color = TwinColor.TextSecondary)
            Spacer(Modifier.width(4.dp))
            Text(value, style = TwinType.Value, color = if (active) TwinColor.TextPrimary else TwinColor.TextSecondary)
        }
    }
}

/** Slider satu field. Rentang dari CameraCharacteristics (AC-09.1); shutter di-clamp ≤ durasi frame (AC-09.2). */
@Composable
fun ProSliderPanel(
    field: ProField, v: ProValues, r: ProRanges, fps: Int, videoMode: Boolean, onChange: (ProValues) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val frameNs = 1_000_000_000L / fps
    val shutterMax = if (videoMode) minOf(r.shutterMaxNs, frameNs) else r.shutterMaxNs
    val manual: Boolean
    var t: Float
    var valueText: String
    var warn = false
    when (field) {
        ProField.ISO -> { manual = v.iso != null; t = ProMapping.tFromLog((v.iso ?: r.isoMin).toDouble(), r.isoMin.toDouble(), r.isoMax.toDouble()); valueText = (v.iso ?: 0).toString() }
        ProField.SHUTTER -> {
            manual = v.shutterNs != null
            val cur = (v.shutterNs ?: shutterMax)
            t = ProMapping.tFromLog(cur.toDouble().coerceAtMost(shutterMax.toDouble()), r.shutterMinNs.toDouble(), r.shutterMaxNs.toDouble())
            valueText = ProMapping.shutterLabel(cur)
            warn = videoMode && cur >= frameNs
        }
        ProField.WB -> { manual = v.kelvin != null; t = ProMapping.tFromKelvin(v.kelvin ?: 5500); valueText = "${v.kelvin ?: 5500}K" }
        ProField.FOCUS -> { manual = v.focusDiopter != null; t = if (r.minFocusDiopter > 0) (v.focusDiopter ?: 0f) / r.minFocusDiopter else 0f; valueText = if ((v.focusDiopter ?: 0f) == 0f) "∞" else String.format(java.util.Locale.US, "%.1f", v.focusDiopter) }
    }
    fun apply(newT: Float) {
        when (field) {
            ProField.ISO -> {
                val iso = ProMapping.logFromT(newT, r.isoMin.toDouble(), r.isoMax.toDouble()).toInt()
                // ISO & shutter harus manual bersamaan (Architecture §10.1)
                onChange(v.copy(iso = iso, shutterNs = v.shutterNs ?: shutterMax.coerceAtMost(frameNs / 2)))
            }
            ProField.SHUTTER -> {
                val raw = ProMapping.logFromT(newT, r.shutterMinNs.toDouble(), r.shutterMaxNs.toDouble()).toLong()
                onChange(v.copy(shutterNs = raw.coerceAtMost(shutterMax), iso = v.iso ?: r.isoMin.coerceAtLeast(100)))
            }
            ProField.WB -> onChange(v.copy(kelvin = ProMapping.kelvinFromT(newT)))
            ProField.FOCUS -> onChange(v.copy(focusDiopter = ProMapping.focusFromT(newT, r.minFocusDiopter)))
        }
    }
    fun setAuto() = onChange(when (field) {
        ProField.ISO, ProField.SHUTTER -> v.copy(iso = null, shutterNs = null)
        ProField.WB -> v.copy(kelvin = null)
        ProField.FOCUS -> v.copy(focusDiopter = null)
    })
    val name = when (field) { ProField.ISO -> R.string.label_iso; ProField.SHUTTER -> R.string.label_shutter; ProField.WB -> R.string.label_wb; ProField.FOCUS -> R.string.label_focus }

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(name), style = TwinType.Label, color = TwinColor.TextSecondary, modifier = Modifier.weight(1f))
            if (warn) Text("!", style = TwinType.Value, color = TwinColor.AccentActive)
            Spacer(Modifier.width(6.dp))
            Text(valueText, style = TwinType.Value, color = TwinColor.TextPrimary)
            Spacer(Modifier.width(8.dp))
            TwinChip(stringResource(R.string.label_auto), !manual) { setAuto() }
            TwinChip(stringResource(R.string.label_manual), manual) { apply(t) }
        }
        var last by remember(field) { mutableStateOf(-1) }
        Slider(
            value = t.coerceIn(0f, 1f), onValueChange = { nt ->
                apply(nt)
                val bucket = (nt * 24).toInt()
                if (bucket != last) { last = bucket; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }   // haptik tipis
            },
            colors = SliderDefaults.colors(thumbColor = TwinColor.TextPrimary, activeTrackColor = TwinColor.TextPrimary, inactiveTrackColor = TwinColor.Line),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val (lo, hi) = when (field) {
                ProField.ISO -> Pair("${r.isoMin}", "${r.isoMax}")
                ProField.SHUTTER -> Pair(ProMapping.shutterLabel(r.shutterMinNs), ProMapping.shutterLabel(shutterMax))
                ProField.WB -> Pair("2500K", "10000K")
                ProField.FOCUS -> Pair("∞", "MACRO")
            }
            Text(lo, style = TwinType.Label, color = TwinColor.TextSecondary); Text(hi, style = TwinType.Label, color = TwinColor.TextSecondary)
        }
    }
}
