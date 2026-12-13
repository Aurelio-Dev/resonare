package dev.aurelio.resonare

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

/**
 * Cores do Resonare (tema escuro, no estilo do Wavelet/Poweramp). Os mesmos
 * nomes estão nas variáveis "Resonare / Cores" do arquivo do Figma.
 */
internal object Rc {
    val bg = Color(0xFF0D0E12)
    val surface = Color(0xFF17191F)
    val surface2 = Color(0xFF21242C)
    val outline = Color(0xFF2E323C)
    val accent = Color(0xFF8C7BFF)
    val accentSoft = Color(0xFF2A2550)
    val cyan = Color(0xFF3DDBC4)
    val text = Color(0xFFF2F3F7)
    val muted = Color(0xFF9AA0AE)
    val warn = Color(0xFFFFB454)
    val error = Color(0xFFFF6B6B)
}

private val scheme = darkColorScheme(
    primary = Rc.accent,
    onPrimary = Rc.bg,
    primaryContainer = Rc.accentSoft,
    onPrimaryContainer = Rc.accent,
    secondary = Rc.cyan,
    onSecondary = Rc.bg,
    secondaryContainer = Rc.surface2,
    onSecondaryContainer = Rc.text,
    tertiary = Rc.warn,
    onTertiary = Rc.bg,
    tertiaryContainer = Rc.surface2,
    onTertiaryContainer = Rc.text,
    background = Rc.bg,
    onBackground = Rc.text,
    surface = Rc.bg,
    onSurface = Rc.text,
    surfaceVariant = Rc.surface2,
    onSurfaceVariant = Rc.muted,
    surfaceContainerLowest = Rc.bg,
    surfaceContainerLow = Rc.surface,
    surfaceContainer = Rc.surface,
    surfaceContainerHigh = Rc.surface,
    surfaceContainerHighest = Rc.surface2,
    outline = Rc.outline,
    outlineVariant = Rc.outline,
    error = Rc.error,
    onError = Rc.bg,
)

@Composable
internal fun ResonareTheme(content: @Composable () -> Unit) {
    // Sem um Surface em volta (como na configuração inicial), o Text sem cor
    // usava o preto padrão do LocalContentColor: títulos ilegíveis no fundo escuro.
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalContentColor provides Rc.text, content = content)
    }
}
