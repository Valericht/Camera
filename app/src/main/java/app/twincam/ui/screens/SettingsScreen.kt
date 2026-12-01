package app.twincam.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.twincam.R
import app.twincam.domain.model.*
import app.twincam.ui.components.Tap
import app.twincam.ui.theme.TwinColor
import app.twincam.ui.theme.TwinType

@Composable
fun SettingsScreen(s: AppSettings, locked: Boolean, onChange: (AppSettings) -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(TwinColor.Bg).windowInsetsPadding(WindowInsets.systemBars)) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(onBack, desc = stringResource(R.string.back)) { Text("←", style = TwinType.Title, color = TwinColor.TextPrimary) }
            Text(stringResource(R.string.settings_title), style = TwinType.Title, color = TwinColor.TextPrimary)
        }
        LazyColumn(Modifier.padding(horizontal = 16.dp)) {
            item { Section(stringResource(R.string.settings_video)) }
            item { Choice(stringResource(R.string.settings_codec), if (s.codec == Codec.HEVC) "HEVC" else "H.264", locked) {
                onChange(s.copy(codec = if (s.codec == Codec.HEVC) Codec.H264 else Codec.HEVC)) } }
            item { Choice(stringResource(R.string.settings_quality),
                stringResource(if (s.quality == Quality.STANDARD) R.string.settings_quality_std else R.string.settings_quality_high), locked) {
                onChange(s.copy(quality = if (s.quality == Quality.STANDARD) Quality.HIGH else Quality.STANDARD)) } }
            item { Choice(stringResource(R.string.settings_audio_src), if (s.audioCamcorder) "CAMCORDER" else "MIC", locked) { onChange(s.copy(audioCamcorder = !s.audioCamcorder)) } }
            item { Switch(stringResource(R.string.settings_mirror), s.mirrorFront, locked) { onChange(s.copy(mirrorFront = it)) } }
            item { Section(stringResource(R.string.settings_display)) }
            item { Switch(stringResource(R.string.settings_grid), s.grid, false) { onChange(s.copy(grid = it)) } }
            item { Switch(stringResource(R.string.settings_safezone), s.safeZoneDefault, false) { onChange(s.copy(safeZoneDefault = it)) } }
            item { Switch(stringResource(R.string.settings_shutter_sound), s.shutterSound, false) { onChange(s.copy(shutterSound = it)) } }
            item { Switch(stringResource(R.string.settings_haptic), s.haptic, false) { onChange(s.copy(haptic = it)) } }
            item { Section(stringResource(R.string.settings_about)) }
            item { Text(stringResource(R.string.settings_storage_path), style = TwinType.Toast, color = TwinColor.TextSecondary, modifier = Modifier.padding(vertical = 12.dp)) }
        }
    }
}

@Composable private fun Section(t: String) {
    HorizontalDivider(color = TwinColor.Line)
    Text(t, style = TwinType.Label, color = TwinColor.TextSecondary, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
}

@Composable private fun Choice(label: String, value: String, locked: Boolean, onClick: () -> Unit) {
    Tap(onClick, enabled = !locked, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label, style = TwinType.Toast, color = if (locked) TwinColor.TextDisabled else TwinColor.TextPrimary)
                Text(value, style = TwinType.Value, color = if (locked) TwinColor.TextDisabled else TwinColor.TextSecondary)
            }
            if (locked) Text(stringResource(R.string.locked_while_rec), style = TwinType.Label, color = TwinColor.TextDisabled)
        }
    }
}

@Composable private fun Switch(label: String, on: Boolean, locked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = TwinType.Toast, color = if (locked) TwinColor.TextDisabled else TwinColor.TextPrimary)
        androidx.compose.material3.Switch(on, onChange, enabled = !locked)
    }
}
