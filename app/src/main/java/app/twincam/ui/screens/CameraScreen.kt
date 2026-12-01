package app.twincam.ui.screens

import android.content.Intent
import android.net.Uri
import android.util.Size
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.twincam.R
import app.twincam.camera.video.UiMsg
import app.twincam.domain.model.*
import app.twincam.ui.components.*
import app.twincam.ui.theme.TwinColor
import app.twincam.ui.theme.TwinType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding

@Composable
fun CameraScreen(vm: CameraViewModel) {
    val ui by vm.ui.collectAsState()
    val ctx = LocalContext.current
    val view = LocalView.current
    val recording = ui.recording is RecordingUi.Recording || ui.recording is RecordingUi.Swapping
    DisposableEffect(recording) { view.keepScreenOn = recording; onDispose { view.keepScreenOn = false } }   // FLAG_KEEP_SCREEN_ON

    var toast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        vm.toasts.collect { m: UiMsg ->
            toast = if (m.arg != null) ctx.getString(m.resId, m.arg) else ctx.getString(m.resId)
            delay(2500); toast = null
        }
    }
    val videoPipeline = ui.mode == CaptureMode.VIDEO || ui.mode == CaptureMode.DUAL || (ui.mode == CaptureMode.PRO && ui.proSub == ProSub.VIDEO)

    Column(Modifier.fillMaxSize().background(TwinColor.Bg).windowInsetsPadding(WindowInsets.systemBars)) {
        TopBar(ui, onFlash = vm::cycleFlash, onTimer = vm::cycleTimer, onSettings = { vm.openSettings(true) }, onLog = vm::toggleLog, onFormat = vm::toggleUhd)
        ui.banner?.let { Banner(it) }
        PreviewArea(vm, ui, videoPipeline, toast)
        Spacer(Modifier.weight(1f))
        ContextPanel(vm, ui)
        ModeCarousel(ui.mode, ui.locked, vm::selectMode)
        Row(Modifier.fillMaxWidth().height(88.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { Gallery(ui.lastUri) }
            ShutterButton(ui.mode, ui.recording, photoMode = !videoPipeline, onClick = vm::onShutter)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                SwapButton(swapping = ui.recording is RecordingUi.Swapping, onClick = vm::onSwap)
            }
        }
    }
}

@Composable
private fun Banner(b: UiBanner) {
    val c = if (b.critical) TwinColor.AccentRec else TwinColor.AccentActive
    val text = if (b.arg != null) stringResource(b.resId, b.arg) else stringResource(b.resId)
    Row(Modifier.fillMaxWidth().height(36.dp).background(c.copy(alpha = 0.2f))) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(c))
        Text(text, style = TwinType.Label, color = TwinColor.TextPrimary, modifier = Modifier.padding(start = 12.dp).align(Alignment.CenterVertically))
    }
}

@Composable
private fun PreviewArea(vm: CameraViewModel, ui: UiState, videoPipeline: Boolean, toast: String?) {
    var reticle by remember { mutableStateOf<Offset?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var zoomShown by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(reticle) { if (reticle != null) { delay(1200); reticle = null } }
    LaunchedEffect(zoom) { zoomShown = true; delay(1500); zoomShown = false }

    Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f)
        .pointerInput(Unit) {
            detectTapGestures { o ->
                reticle = o
                if (size.width > 0) vm.onFocusTap(o.x / size.width, o.y / size.height)
            }
        }
        .pointerInput(Unit) { detectTransformGestures { _, _, z, _ -> zoom = (zoom * z).coerceIn(1f, 10f); vm.onZoom(zoom) } }
        .onSizeChanged { size = it }
    ) {
        if (videoPipeline) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                SurfaceView(c).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(h: SurfaceHolder) {}
                        override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) { vm.onPreviewSurface(h.surface, w, hh) }
                        override fun surfaceDestroyed(h: SurfaceHolder) { vm.onPreviewSurface(null, 0, 0) }
                    })
                }
            })
        } else {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { c -> PreviewView(c).also { vm.onPhotoSurfaceProvider(it.surfaceProvider) } })
        }
        if (ui.overlays.grid) GridOverlay(Modifier.fillMaxSize())
        if (ui.mode == CaptureMode.DUAL && ui.overlays.safeZone) SafeZoneOverlay(ui.uprightW, ui.uprightH, Modifier.fillMaxSize())
        if ((ui.mode == CaptureMode.VIDEO || (ui.mode == CaptureMode.PRO && ui.proSub == ProSub.VIDEO))) {
            AspectFrameOverlay(ui.uprightW, ui.uprightH, if (ui.aspect == Aspect.A16x9) 16f / 9f else 9f / 16f, Modifier.fillMaxSize())
        }
        reticle?.let { o -> Canvas(Modifier.fillMaxSize()) { drawCircle(TwinColor.AccentActive, 28.dp.toPx(), o, style = Stroke(1.5.dp.toPx())) } }
        if (zoomShown) Capsule(String.format(java.util.Locale.US, "%.1f×", zoom), Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
        if (ui.overlays.histogram && ui.mode == CaptureMode.PRO) {
            Box(Modifier.align(Alignment.TopStart).padding(8.dp).size(88.dp, 48.dp).clip(RoundedCornerShape(12.dp)).background(TwinColor.Surface))
        }
        toast?.let { Capsule(it, Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp)) }
    }
}

@Composable
private fun Gallery(uri: String?) {
    val ctx = LocalContext.current
    var bmp by remember(uri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri) {
        if (uri == null) return@LaunchedEffect
        bmp = withContext(Dispatchers.IO) {
            try { ctx.contentResolver.loadThumbnail(Uri.parse(uri), Size(96, 96), null).asImageBitmap() } catch (e: Exception) { null }
        }
    }
    GalleryThumb(uri, onClick = {
        if (uri != null) ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), ctx.contentResolver.getType(Uri.parse(uri)))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

@Composable
private fun ContextPanel(vm: CameraViewModel, ui: UiState) {
    Column(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalArrangement = Arrangement.Center) {
        when (ui.mode) {
            CaptureMode.PHOTO -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TwinChip(stringResource(R.string.label_ratio_43), ui.photoRatio43) { vm.setPhotoRatio(true) }
                TwinChip(stringResource(R.string.label_ratio_169), !ui.photoRatio43) { vm.setPhotoRatio(false) }
            }
            CaptureMode.VIDEO -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                TwinChip(stringResource(R.string.label_ratio_169), ui.aspect == Aspect.A16x9, !ui.locked) { vm.setAspect(Aspect.A16x9) }
                TwinChip(stringResource(R.string.label_ratio_916), ui.aspect == Aspect.A9x16, !ui.locked) { vm.setAspect(Aspect.A9x16) }
                TwinChip(stringResource(R.string.label_fps30), ui.fps == 30, !ui.locked) { vm.setFps(30) }
                TwinChip(stringResource(R.string.label_fps60), ui.fps == 60, !ui.locked) { vm.setFps(60) }
                StabToggle(ui, vm)
            }
            CaptureMode.PRO -> Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    TwinChip(stringResource(R.string.label_foto), ui.proSub == ProSub.FOTO, !ui.locked) { vm.selectProSub(ProSub.FOTO) }
                    TwinChip(stringResource(R.string.label_video), ui.proSub == ProSub.VIDEO, !ui.locked) { vm.selectProSub(ProSub.VIDEO) }
                    if (ui.proSub == ProSub.FOTO && ui.rawAvailable) {
                        TwinChip("JPEG", ui.photoFormat == PhotoFormat.JPEG) { vm.setPhotoFormat(PhotoFormat.JPEG) }
                        TwinChip("RAW", ui.photoFormat == PhotoFormat.RAW) { vm.setPhotoFormat(PhotoFormat.RAW) }
                        TwinChip("BOTH", ui.photoFormat == PhotoFormat.BOTH) { vm.setPhotoFormat(PhotoFormat.BOTH) }
                    }
                }
                ProSummaryRow(ui.activePro, ui.proPanel, vm::openProPanel)
                ui.proPanel?.let { f -> ProSliderPanel(f, ui.activePro, ui.proRanges, ui.fps, ui.proSub == ProSub.VIDEO, vm::setPro) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    StabToggle(ui, vm)
                    TextToggle(stringResource(R.string.label_zebra), ui.overlays.zebra) { vm.toggleZebra() }
                    TextToggle(stringResource(R.string.label_peaking), ui.overlays.peaking) { vm.togglePeaking() }
                    TextToggle(stringResource(R.string.label_histogram), ui.overlays.histogram) { vm.toggleHistogram() }
                }
            }
            CaptureMode.DUAL -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.label_dual_status, "1080p${ui.fps}"), style = TwinType.Label, color = TwinColor.TextSecondary)
                TextToggle(stringResource(R.string.label_safezone), ui.overlays.safeZone) { vm.toggleSafeZone() }
                StabToggle(ui, vm)
            }
        }
    }
}

/** Menampilkan status NYATA dari CaptureResult (AC-06.2). */
@Composable
private fun StabToggle(ui: UiState, vm: CameraViewModel) {
    val label = when {
        ui.stab.ois && ui.stab.eis -> stringResource(R.string.label_oiseis)
        ui.stab.ois -> stringResource(R.string.label_ois)
        else -> stringResource(R.string.label_oiseis)
    }
    TextToggle(label, ui.stabilize && (ui.oisAvailable || ui.eisAvailable),
        enabled = ui.oisAvailable || ui.eisAvailable) { vm.toggleStabilize() }
}
