package app.twincam.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.twincam.R
import app.twincam.ui.components.Tap
import app.twincam.ui.theme.TwinColor
import app.twincam.ui.theme.TwinType

/** Onboarding izin (Design §7.1, F-14). */
@Composable
fun PermissionScreen(cameraGranted: Boolean, permanentlyDenied: Boolean, onGrant: () -> Unit, onOpenSettings: () -> Unit, onSkipAudio: () -> Unit) {
    Column(Modifier.fillMaxSize().background(TwinColor.Bg).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("◉", fontSize = 48.sp, color = TwinColor.TextPrimary)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.perm_title), style = TwinType.Title, color = TwinColor.TextPrimary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.perm_body), style = TwinType.Toast, color = TwinColor.TextSecondary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Tap(if (permanentlyDenied) onOpenSettings else onGrant, modifier = Modifier.clip(RoundedCornerShape(50)).background(TwinColor.TextPrimary).height(48.dp)) {
            Text(stringResource(if (permanentlyDenied) R.string.perm_open_settings else R.string.perm_grant),
                style = TwinType.Chip, color = TwinColor.Bg, modifier = Modifier.padding(horizontal = 24.dp))
        }
        if (cameraGranted) Tap(onSkipAudio) { Text(stringResource(R.string.perm_no_audio), style = TwinType.Chip, color = TwinColor.TextSecondary) }
    }
}
