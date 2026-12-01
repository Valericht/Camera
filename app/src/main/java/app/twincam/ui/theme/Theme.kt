package app.twincam.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

/** Tema gelap saja, tanpa Dynamic Color (Design §10). */
@Composable
fun TwinTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = TwinColor.Bg, surface = TwinColor.Bg,
            onBackground = TwinColor.TextPrimary, onSurface = TwinColor.TextPrimary,
            primary = TwinColor.TextPrimary,
        ),
        content = content,
    )
}
