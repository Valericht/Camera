package app.twincam.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.twincam.gl.CropMath
import app.twincam.ui.theme.TwinColor
import app.twincam.ui.theme.TwinType

/**
 * Geometri dari CropMath — fungsi yang sama dengan crop GL (AC-03.1). Tidak ikut terekam (AC-03.4):
 * overlay hanya Compose di atas SurfaceView.
 */
@Composable
fun SafeZoneOverlay(srcW: Int, srcH: Int, modifier: Modifier = Modifier) {
    val a = remember(srcW, srcH) { CropMath.centerCrop(srcW, srcH, 16f / 9f) }
    val b = remember(srcW, srcH) { CropMath.centerCrop(srcW, srcH, 9f / 16f) }
    val s = remember(a, b) { CropMath.safeZone(a, b) }
    BoxWithConstraints(modifier) {
        val w = maxWidth; val h = maxHeight
        Canvas(Modifier.fillMaxSize()) {
            val lw = 1.5.dp.toPx()
            fun rect(r: app.twincam.gl.NormRect) = Pair(Offset(r.l * size.width, r.t * size.height), Size(r.w * size.width, r.h * size.height))
            val (so, ss) = rect(s)
            drawRect(Color.White.copy(alpha = 0.05f), so, ss)                                   // safe zone
            val (ao, asz) = rect(a)
            drawRect(Color.White, ao, asz, style = Stroke(lw))                                  // 16:9 solid
            val (bo, bs) = rect(b)
            drawRect(Color.White, bo, bs, style = Stroke(lw, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))  // 9:16 putus
        }
        Label("16:9", w * a.l, h * a.t)
        Label("9:16", w * b.l, h * b.t)
    }
}

@Composable
private fun Label(text: String, x: androidx.compose.ui.unit.Dp, y: androidx.compose.ui.unit.Dp) {
    Text(text, style = TwinType.Label, color = TwinColor.TextPrimary,
        modifier = Modifier.offset(x, y).background(TwinColor.Surface).padding(horizontal = 4.dp, vertical = 2.dp))
}

/** Frame rasio rekam untuk Video tunggal (WYSIWYG di preview 3:4), geometri tetap dari CropMath. */
@Composable
fun AspectFrameOverlay(srcW: Int, srcH: Int, aspect: Float, modifier: Modifier = Modifier) {
    val r = remember(srcW, srcH, aspect) { CropMath.centerCrop(srcW, srcH, aspect) }
    Canvas(modifier) {
        drawRect(Color.White.copy(alpha = 0.7f), Offset(r.l * size.width, r.t * size.height),
            Size(r.w * size.width, r.h * size.height), style = Stroke(1.5.dp.toPx()))
    }
}

@Composable
fun GridOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        for (i in 1..2) {
            drawLine(TwinColor.Line, Offset(size.width * i / 3f, 0f), Offset(size.width * i / 3f, size.height), 1f)
            drawLine(TwinColor.Line, Offset(0f, size.height * i / 3f), Offset(size.width, size.height * i / 3f), 1f)
        }
    }
}
