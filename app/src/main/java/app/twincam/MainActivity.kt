package app.twincam

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import app.twincam.ui.screens.CameraScreen
import app.twincam.ui.screens.CameraViewModel
import app.twincam.ui.screens.PermissionScreen
import app.twincam.ui.screens.SettingsScreen
import app.twincam.ui.theme.TwinTheme

class MainActivity : ComponentActivity() {
    private val vm: CameraViewModel by viewModels()

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        vm.attach(this)
        setContent {
            TwinTheme {
                val ui by vm.ui.collectAsState()
                var permDenied by remember { mutableStateOf(false) }
                val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
                    val cam = r[Manifest.permission.CAMERA] ?: granted(Manifest.permission.CAMERA)
                    val mic = r[Manifest.permission.RECORD_AUDIO] ?: granted(Manifest.permission.RECORD_AUDIO)
                    permDenied = !cam && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
                    vm.onPermissions(cam, mic)
                }
                LaunchedEffect(Unit) { vm.onPermissions(granted(Manifest.permission.CAMERA), granted(Manifest.permission.RECORD_AUDIO)) }
                when {
                    !ui.cameraGranted -> PermissionScreen(false, permDenied,
                        onGrant = { launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) },
                        onOpenSettings = { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) },
                        onSkipAudio = {})
                    ui.settingsOpen -> SettingsScreen(ui.settings, ui.locked, vm::updateSettings) { vm.openSettings(false) }
                    else -> CameraScreen(vm)
                }
            }
        }
    }

    // D-08: rekam hanya di foreground → finalize aman saat ke background.
    override fun onStop() { super.onStop(); vm.onBackground() }
    override fun onStart() { super.onStart(); vm.onPermissions(granted(Manifest.permission.CAMERA), granted(Manifest.permission.RECORD_AUDIO)); vm.onForeground() }
}
