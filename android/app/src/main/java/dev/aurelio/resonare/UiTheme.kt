package dev.aurelio.resonare

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

/**
 * Temas do app. Só mudam a aparência: o som e os ajustes são os mesmos.
 * Os nomes das cores são os das variáveis "Resonare / Cores" do Figma
 * (modos "Escuro" e "Retrô (som automotivo)").
 */
internal enum class AppTheme(val id: String, val label: String, val description: String) {
    STANDARD("padrao", "Padrão", "Escuro com roxo. O visual de sempre."),
    RETRO("retro", "Retrô", "Display de som automotivo dos anos 2000: fósforo ciano, números em pontos e botões cromados."),
    ;

    val palette: Palette get() = if (this == RETRO) RetroPalette else StandardPalette

    companion object {
        fun byId(id: String?): AppTheme = entries.firstOrNull { it.id == id } ?: STANDARD
    }
}

internal class Palette(
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val outline: Color,
    val accent: Color,
    val accentSoft: Color,
    /** Correção do fone, medidores, "ok". No Retrô vira âmbar (o fósforo já é ciano). */
    val cyan: Color,
    val text: Color,
    val muted: Color,
    val warn: Color,
    val error: Color,
    /** Saturação harmônica (zona na curva do EQ, gravador de fita). */
    val saturation: Color,
)

/** Tema escuro, no estilo do Wavelet/Poweramp. */
private val StandardPalette = Palette(
    bg = Color(0xFF0D0E12),
    surface = Color(0xFF17191F),
    surface2 = Color(0xFF21242C),
    outline = Color(0xFF2E323C),
    accent = Color(0xFF8C7BFF),
    accentSoft = Color(0xFF2A2550),
    cyan = Color(0xFF3DDBC4),
    text = Color(0xFFF2F3F7),
    muted = Color(0xFF9AA0AE),
    warn = Color(0xFFFFB454),
    error = Color(0xFFFF6B6B),
    saturation = Color(0xFFFF7A45),
)

/** Display VFD de som automotivo: fósforo ciano sobre preto, âmbar nos picos. */
private val RetroPalette = Palette(
    bg = Color(0xFF020509),
    surface = Color(0xFF071019),
    surface2 = Color(0xFF0C1B26),
    outline = Color(0xFF17404B),
    accent = Color(0xFF3CE0EE),
    accentSoft = Color(0xFF0A3540),
    cyan = Color(0xFFFFB23C),
    text = Color(0xFFD6FAFF),
    muted = Color(0xFF4BB3C2),
    warn = Color(0xFFFF5D4D),
    error = Color(0xFFFF5D4D),
    saturation = Color(0xFFFF801F),
)

/**
 * Cores do tema atual. Lidas durante a composição ou o desenho, então trocar
 * o tema redesenha tudo na hora (é um estado do Compose).
 */
internal object Rc {
    var theme by mutableStateOf(AppTheme.STANDARD)

    val retro: Boolean get() = theme == AppTheme.RETRO
    private val p: Palette get() = theme.palette

    val bg get() = p.bg
    val surface get() = p.surface
    val surface2 get() = p.surface2
    val outline get() = p.outline
    val accent get() = p.accent
    val accentSoft get() = p.accentSoft
    val cyan get() = p.cyan
    val text get() = p.text
    val muted get() = p.muted
    val warn get() = p.warn
    val error get() = p.error
    val saturation get() = p.saturation

    // ----- peças cromadas do tema Retrô

    /** Texto e ícones sobre o cromado. */
    val chromeText = Color(0xFF1A2030)
    val chromeEdge = Color(0xFFF5F7F9)

    /** Cromado escovado (barra de baixo, botões dos faders). */
    fun chrome(startY: Float = 0f, endY: Float = Float.POSITIVE_INFINITY): Brush = Brush.verticalGradient(
        0f to Color(0xFFEEF1F4),
        0.42f to Color(0xFFB9BFC5),
        0.5f to Color(0xFF8E949A),
        1f to Color(0xFFC4C9CE),
        startY = startY,
        endY = endY,
    )

    /** Botão giratório cromado (chave geral). */
    val knob: Brush = Brush.sweepGradient(
        listOf(
            Color(0xFFF2F4F6), Color(0xFF8E949A), Color(0xFFE6E9EC), Color(0xFF7C8288),
            Color(0xFFF2F4F6), Color(0xFF8E949A), Color(0xFFE6E9EC), Color(0xFF7C8288), Color(0xFFF2F4F6),
        ),
    )

    /** Segmento apagado ("fantasma") dos displays em blocos. */
    val ghost get() = p.accent.copy(alpha = 0.13f)
}

// ------------------------------------------------------------------ fontes

/** Matriz de pontos, para títulos e números do Retrô. */
internal val DotoFamily = FontFamily(
    Font(R.font.doto_regular, FontWeight.Normal),
    Font(R.font.doto_medium, FontWeight.Medium),
    Font(R.font.doto_semibold, FontWeight.SemiBold),
    Font(R.font.doto_bold, FontWeight.Bold),
)

/** Condensada, para os textos do Retrô. */
internal val BarlowCondensedFamily = FontFamily(
    Font(R.font.barlow_condensed_regular, FontWeight.Normal),
    Font(R.font.barlow_condensed_medium, FontWeight.Medium),
    Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_condensed_bold, FontWeight.Bold),
)

private val StandardTypography = Typography()

private fun retroTypography(glow: Color): Typography {
    val base = Typography()
    // Brilho de fósforo nos títulos grandes, como num display VFD.
    fun display(s: TextStyle) = s.copy(fontFamily = DotoFamily, fontWeight = FontWeight.Bold, shadow = Shadow(glow.copy(alpha = 0.6f), blurRadius = 14f))
    fun text(s: TextStyle) = s.copy(fontFamily = BarlowCondensedFamily, fontSize = s.fontSize * 1.06f)
    return Typography(
        displayLarge = display(base.displayLarge),
        displayMedium = display(base.displayMedium),
        displaySmall = display(base.displaySmall),
        headlineLarge = display(base.headlineLarge),
        headlineMedium = display(base.headlineMedium),
        headlineSmall = display(base.headlineSmall),
        titleLarge = display(base.titleLarge),
        titleMedium = text(base.titleMedium),
        titleSmall = text(base.titleSmall),
        bodyLarge = text(base.bodyLarge),
        bodyMedium = text(base.bodyMedium),
        bodySmall = text(base.bodySmall),
        labelLarge = text(base.labelLarge),
        labelMedium = text(base.labelMedium),
        labelSmall = text(base.labelSmall),
    )
}

private val RetroTypographyCache = retroTypography(RetroPalette.accent)

/** Texto em matriz de pontos com brilho (números grandes do Retrô); no Padrão, o estilo dado. */
internal fun displayStyle(base: TextStyle): TextStyle =
    if (Rc.retro) base.copy(fontFamily = DotoFamily, shadow = Shadow(Rc.accent.copy(alpha = 0.6f), blurRadius = 12f)) else base

// ------------------------------------------------------------------- tema

private fun schemeOf(p: Palette): ColorScheme = darkColorScheme(
    primary = p.accent,
    onPrimary = p.bg,
    primaryContainer = p.accentSoft,
    onPrimaryContainer = p.accent,
    secondary = p.cyan,
    onSecondary = p.bg,
    secondaryContainer = p.surface2,
    onSecondaryContainer = p.text,
    tertiary = p.warn,
    onTertiary = p.bg,
    tertiaryContainer = p.surface2,
    onTertiaryContainer = p.text,
    background = p.bg,
    onBackground = p.text,
    surface = p.bg,
    onSurface = p.text,
    surfaceVariant = p.surface2,
    onSurfaceVariant = p.muted,
    surfaceContainerLowest = p.bg,
    surfaceContainerLow = p.surface,
    surfaceContainer = p.surface,
    surfaceContainerHigh = p.surface,
    surfaceContainerHighest = p.surface2,
    outline = p.outline,
    outlineVariant = p.outline,
    error = p.error,
    onError = p.bg,
)

private val StandardScheme = schemeOf(StandardPalette)
private val RetroScheme = schemeOf(RetroPalette)

@Composable
internal fun ResonareTheme(content: @Composable () -> Unit) {
    val retro = Rc.retro
    // Sem um Surface em volta (como na configuração inicial), o Text sem cor
    // usava o preto padrão do LocalContentColor: títulos ilegíveis no fundo escuro.
    MaterialTheme(
        colorScheme = if (retro) RetroScheme else StandardScheme,
        typography = if (retro) RetroTypographyCache else StandardTypography,
    ) {
        CompositionLocalProvider(LocalContentColor provides Rc.text, content = content)
    }
}
