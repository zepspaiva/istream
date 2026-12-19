package io.couchwire.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The iPhone app's accent (its AccentColor, dark appearance), on a dark background. */
val Accent = Color(0xFFFF64A6)

private val colors = darkColorScheme(
    primary = Accent,
    onPrimary = Color.Black,
    secondary = Accent,
    background = Color.Black,
    surface = Color(0xFF121212),
)

@Composable
fun CouchwireTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, content = content)
}
