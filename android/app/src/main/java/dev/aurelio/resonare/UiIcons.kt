package dev.aurelio.resonare

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Ícones de traço (24x24), os mesmos do Figma. Sem depender da biblioteca de ícones. */
internal object RIcons {
    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r},${cy}a$r,$r 0 1,0 ${2 * r},0a$r,$r 0 1,0 ${-2 * r},0"

    private fun icon(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach {
                addPath(
                    pathData = addPathNodes(it),
                    fill = null,
                    stroke = SolidColor(Color.White),
                    strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    val Home = icon("home", "M3 10.5 12 3l9 7.5V21h-6v-6H9v6H3z")
    val Eq = icon(
        "eq", "M6 4v6M6 14v6M12 4v2M12 10v10M18 4v10M18 18v2",
        circle(6f, 12f, 2f), circle(12f, 8f, 2f), circle(18f, 16f, 2f),
    )
    val Effects = icon(
        "effects", "M12 3l1.8 4.7 4.7 1.8-4.7 1.8L12 16l-1.8-4.7-4.7-1.8 4.7-1.8z",
        "M19 15l.8 2.2 2.2.8-2.2.8L19 21l-.8-2.2-2.2-.8 2.2-.8z",
    )
    val Headphones = icon(
        "headphones", "M4 15v-3a8 8 0 0 1 16 0v3", "M4 15h3v6H5a1 1 0 0 1-1-1z", "M20 15h-3v6h2a1 1 0 0 0 1-1z",
    )
    // Orelha: contorno e a curva de dentro (perfil auditivo).
    val Ear = icon(
        "ear", "M7 9.5a5 5 0 0 1 10 0c0 3-3 4-3 6.5a3 3 0 0 1-6 0",
        "M10 9.5a2 2 0 0 1 4 0c0 1.5-2 2-2 3.5",
    )
    val Settings = icon("settings", circle(12f, 12f, 3f), circle(12f, 12f, 7f), "M12 2v3M12 19v3M2 12h3M19 12h3")
    val Info = icon("info", circle(12f, 12f, 9f), "M12 11v5M12 8h.01")
    val Bass = icon("bass", "M4 9v6h4l5 4V5L8 9z", "M16 9a4 4 0 0 1 0 6M19 6a8 8 0 0 1 0 12")
    val Clarity = icon("clarity", "M12 3v18M8 7v10M16 7v10M4 10v4M20 10v4")
    val Compressor = icon("compressor", "M3 12h4l2-6 4 12 2-6h6")
    val Leveler = icon("leveler", "M5 10v4M9 8v8M13 8v8M17 8v8M21 10v4")
    val Limiter = icon("limiter", "M3 5h18", "M4 19l3-8 3 5 3-9 3 7 2-3 2 3")
    // Resposta ao impulso: o pico e a cauda que decai.
    val Convolver = icon("convolver", "M4 20V4M8 20v-9M12 20v-6M16 20v-3.5M20 20v-1.5")
    val Surround = icon(
        "surround", circle(12f, 12f, 2f),
        // Arcos dentro da área 24x24 com folga para o traço (antes cortavam nas laterais).
        "M8.5 8.5a5 5 0 0 0 0 7M15.5 8.5a5 5 0 0 1 0 7M5 5.5a9 9 0 0 0 0 13M19 5.5a9 9 0 0 1 0 13",
    )
    val Crossfeed = icon("crossfeed", "M5 8h13l-3-3M19 16H6l3 3")
    // Palco abrindo para os lados a partir do centro.
    val StereoImage = icon("stereoImage", circle(12f, 12f, 1.5f), "M8.5 12H3m3-3-3 3 3 3", "M15.5 12H21m-3-3 3 3-3 3")
    // Pontos em profundidades diferentes (maior = mais perto) sobre o chão do palco.
    val Tube = icon("tube", "M8 17V8a4 4 0 0 1 8 0v9", "M6.5 17h11", "M9.5 21v-4M14.5 21v-4", "M10.5 13.5V10l1.5 2 1.5-2v3.5")
    // Gravador de fita: a caixa, os dois carretéis e a janela da cabeça.
    val Tape = icon(
        "tape", "M4 5h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z",
        circle(8f, 11.5f, 2f), circle(16f, 11.5f, 2f), "M10 11.5h4", "M7 19l1.5-2.5h7L17 19",
    )
    // Saturação: uma onda arredondada nos picos (como passa por uma curva que satura).
    val Saturation = icon(
        "saturation", "M2 13C3.5 13 4.2 6 6.5 6H8c2 0 2.5 12 4.5 12H14c2 0 2.5-12 4.5-12H20c1 0 1.6 3 2 5",
    )
    val Reverb = icon(
        "reverb", circle(5f, 12f, 1.5f), "M9 9a4 4 0 0 1 0 6", "M12.5 6.5a7.5 7.5 0 0 1 0 11", "M16 4a11 11 0 0 1 0 16",
    )
    val Fet = icon("fet", "M4 17a8 8 0 0 1 16 0", "M12 17l3.5-5.5", "M4 20.5h16")
    val SpectrumExt = icon("spectrumExt", "M4 20v-7M8 20v-10M12 20v-6M16 20v-3", "M18.5 3l.9 2.1 2.1.9-2.1.9-.9 2.1-.9-2.1-2.1-.9 2.1-.9z")
    val SpatialEq = icon("spatialEq", circle(6f, 14f, 2.5f), circle(12f, 7.5f, 1.5f), circle(18f, 11.5f, 2f), "M3 20h18")
    // Alto-falante com "+": grave que aparece sem existir.
    val PsychoBass = icon("psychoBass", "M3 9v6h4l5 4V5L7 9z", "M18 9v6M15 12h6")
    // Sino do EQ com a seta de quem empurra o pico para baixo.
    val DynamicEq = icon("dynamicEq", "M3 19c4 0 5-8 9-8s5 8 9 8", "M12 3v5m-2.2-2.2L12 8l2.2-2.2")
    // Balão de fala.
    val Dialogue = icon("dialogue", "M4 5h16v10H10l-4 4v-4H4z", "M8 9h8M8 12h5")
    // Controle de videogame.
    val Game = icon(
        "game", "M7 8h10a4 4 0 0 1 4 4v1a3 3 0 0 1-5.4 1.8L14.5 13h-5l-1.1 1.8A3 3 0 0 1 3 13v-1a4 4 0 0 1 4-4z",
        "M8 9.5v3M6.5 11h3", "M15.5 10.5h.01M17.5 12h.01",
    )
    val Phone = icon("phone", "M9 3h6a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z", "M12 17h.01")
    val Volume = icon("volume", "M4 9v6h4l5 4V5L8 9z", "M17 9l4 6M21 9l-4 6")
    val Chevron = icon("chevron", "m9 18 6-6-6-6")
    val Down = icon("down", "m6 9 6 6 6-6")
    val Power = icon("power", "M12 3v8", "M6.3 6.3a8 8 0 1 0 11.4 0")
    val Plus = icon("plus", "M12 5v14M5 12h14")
    val Bluetooth = icon("bt", "m7 7 10 10-5 4V3l5 4L7 17")
    val Usb = icon("usb", "M12 3v14", "M9 6l3-3 3 3", "M8 12v2l4 3 4-3v-3", circle(12f, 19f, 2f))
    val Save = icon("save", "M5 3h11l3 3v15H5z", "M8 3v6h7V3M8 21v-7h8v7")
    val Reset = icon("reset", "M3 12a9 9 0 1 0 3-6.7L3 8", "M3 3v5h5")
    val Shield = icon("shield", "M12 3l8 3v6c0 4.5-3.4 8.3-8 9-4.6-.7-8-4.5-8-9V6z", "m8.5 12 2.5 2.5 4.5-5")
    val Check = icon("check", "m5 12 5 5 9-10")
    val Close = icon("close", "M6 6l12 12M18 6 6 18")
    val Search = icon("search", circle(11f, 11f, 6.5f), "M16 16l4.5 4.5")
    val More = icon("more", circle(12f, 5.5f, 0.6f), circle(12f, 12f, 0.6f), circle(12f, 18.5f, 0.6f))
    val Wave = icon("wave", "M3 14 C6 14 7 8 9.5 8 S12 17 14.5 17 17 11 21 11")
    val Battery = icon("battery", "M7 4h10a1 1 0 0 1 1 1v15a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z", "M10 2h4", "M9 12h6M9 16h6")
    val Bell = icon("bell", "M6 16V11a6 6 0 0 1 12 0v5l2 2H4z", "M10 21h4")
    val Copy = icon("copy", "M9 9h11v11H9z", "M5 15H4V4h11v1")
    val Upload = icon("upload", "M12 16V4M7 9l5-5 5 5", "M4 20h16")
    val Download = icon("download", "M12 4v12M7 11l5 5 5-5", "M4 20h16")
    val Spectrum = icon("spectrum", "M4 20V13M8 20V8M12 20v-5M16 20V5M20 20v-9", "M3 9 8 5l4 6 4-7 5 5")
    val Expand = icon("expand", "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5")
    val Back = icon("back", "m15 18-6-6 6-6")
    val Combinations = icon("combinations", circle(9f, 12f, 5.5f), circle(15f, 12f, 5.5f))
    val Assistant = icon(
        "assistant", "M11 3.5L12.9 8.6L18 10.5L12.9 12.4L11 17.5L9.1 12.4L4 10.5L9.1 8.6Z", "M18.5 15V20.5M15.75 17.75H21.25",
    )
    val Alert = icon("alert", "M12 4L21 19.5H3Z", "M12 10V14M12 17V17.01")
}
