package app.twincam.storage

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import app.twincam.core.Tag
import app.twincam.core.logW
import app.twincam.gl.Shaders
import kotlin.math.pow

/** LUT .cube 33³: LOG⁻¹ lalu linear→Rec.709 (AC-04.3). Ditulis sekali saat LOG pertama kali dinyalakan. */
object LutWriter {
    const val SIZE = 33

    fun invLog(y: Double, k: Double): Double {
        val n = ((y - Shaders.LOG_LO) / (Shaders.LOG_HI - Shaders.LOG_LO)).coerceIn(0.0, 1.0)
        return (2.0.pow(n * (Math.log(1 + k) / Math.log(2.0))) - 1) / k
    }
    fun linToRec709(x: Double): Double =
        if (x < 0.018) 4.5 * x else 1.099 * x.pow(0.45) - 0.099

    fun buildCube(k: Double = Shaders.LOG_K.toDouble()): String {
        val sb = StringBuilder(SIZE * SIZE * SIZE * 24)
        sb.append("# TwinCam LOG -> Rec.709 (K=").append(k).append(")\n")
        sb.append("TITLE \"TwinCam_LOG_to_Rec709\"\nLUT_3D_SIZE ").append(SIZE).append("\n")
        for (b in 0 until SIZE) for (g in 0 until SIZE) for (r in 0 until SIZE) {   // R tercepat berubah (spesifikasi .cube)
            val rgb = listOf(r, g, b).map { linToRec709(invLog(it.toDouble() / (SIZE - 1), k).coerceIn(0.0, 1.0)) }
            sb.append(String.format(java.util.Locale.US, "%.6f %.6f %.6f\n", rgb[0], rgb[1], rgb[2]))
        }
        return sb.toString()
    }

    /**
     * TODO(verify): MediaStore.Files ke DCIM/TwinCam/LUT/ untuk file non-media bisa ditolak di Android 15
     * (hanya Documents/Download yang diizinkan untuk non-media). Bila ditolak, pindah ke Documents/TwinCam/LUT dan
     * perbarui PRD AC-04.3 + docs.
     */
    fun writeIfMissing(context: Context) {
        val name = "TwinCam_LOG_to_Rec709.cube"
        val res = context.contentResolver
        val coll = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        res.query(coll, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
            arrayOf(name, "DCIM/TwinCam/LUT%"), null)?.use { if (it.moveToFirst()) return }
        try {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/TwinCam/LUT")
            }
            val uri = res.insert(coll, v) ?: return
            res.openOutputStream(uri)?.use { it.write(buildCube().toByteArray()) }
        } catch (e: Exception) {
            logW(Tag.MUX, "Tulis LUT gagal", e)
        }
    }
}
