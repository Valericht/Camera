package app.twincam.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object TwinType {
    private const val TNUM = "tnum"
    val Timer = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = TNUM)
    val Top   = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp)
    val Label = TextStyle(fontSize = 12.sp)
    val Value = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = TNUM)
    val Chip  = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium)
    val Toast = TextStyle(fontSize = 14.sp)
    val Title = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Medium)
}
