package dev.aurelio.resonare.settings

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Resposta ao impulso (IR) lida de um arquivo .irs do ViPER4Android ou .wav.
 * Os .irs do Viper são arquivos WAV comuns com outra extensão.
 *
 * [samples] intercaladas (canal 0, canal 1, ... de cada quadro), em float.
 */
class Impulse(
    val samples: FloatArray,
    val channels: Int,
    val sampleRate: Int,
) {
    val frames: Int get() = samples.size / channels
    val seconds: Double get() = frames.toDouble() / sampleRate
}

/** Leitor de WAV (PCM 8/16/24/32 bits, float 32/64 bits, WAVE_FORMAT_EXTENSIBLE). Puro, sem Android. */
object ImpulseFile {

    /** Extensões aceitas pelo convolver. */
    val EXTENSIONS = listOf(".irs", ".wav")

    /** Arquivo maior que isso não é uma IR razoável (10 s, 4 canais, 64 bits a 192 kHz cabem). */
    const val MAX_BYTES = 64 shl 20

    /** O convolver aceita IR mono, estéreo e "true stereo" de 4 canais. */
    val SUPPORTED_CHANNELS = setOf(1, 2, 4)

    sealed interface Result {
        data class Ok(val impulse: Impulse) : Result
        data class Failed(val message: String) : Result
    }

    fun looksLikeImpulse(fileName: String, head: ByteArray? = null): Boolean {
        val lower = fileName.lowercase()
        if (EXTENSIONS.any { lower.endsWith(it) }) return true
        return head != null && head.size >= 12 && String(head, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(head, 8, 4, Charsets.US_ASCII) == "WAVE"
    }

    fun read(bytes: ByteArray): Result {
        if (bytes.size < 12) return Result.Failed("Arquivo vazio ou cortado.")
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val riff = ascii(bytes, 0)
        if (riff != "RIFF" && riff != "RF64") return Result.Failed("Não é um arquivo WAV (.irs/.wav).")
        if (ascii(bytes, 8) != "WAVE") return Result.Failed("Não é um arquivo WAV (.irs/.wav).")

        var format = -1
        var channels = 0
        var rate = 0
        var bits = 0
        var blockAlign = 0
        var dataStart = -1
        var dataSize = 0L
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = ascii(bytes, pos)
            val size = buf.getInt(pos + 4).toLong() and 0xFFFFFFFFL
            val body = pos + 8
            when (id) {
                "fmt " -> {
                    if (body + 16 > bytes.size) return Result.Failed("Cabeçalho do WAV cortado.")
                    format = buf.getShort(body).toInt() and 0xFFFF
                    channels = buf.getShort(body + 2).toInt() and 0xFFFF
                    rate = buf.getInt(body + 4)
                    blockAlign = buf.getShort(body + 12).toInt() and 0xFFFF
                    bits = buf.getShort(body + 14).toInt() and 0xFFFF
                    // WAVE_FORMAT_EXTENSIBLE: o formato de verdade está no GUID.
                    if (format == 0xFFFE && size >= 40 && body + 26 <= bytes.size) {
                        format = buf.getShort(body + 24).toInt() and 0xFFFF
                    }
                }
                "data" -> {
                    dataStart = body
                    // Tamanho 0 ou 0xFFFFFFFF (gravação que não fechou, RF64): vai até o fim.
                    dataSize = if (size == 0L || size == 0xFFFFFFFFL) (bytes.size - body).toLong() else size
                    break
                }
            }
            pos = body + size.toInt().coerceAtLeast(0) + (size.toInt() and 1)
            if (size > Int.MAX_VALUE || pos < 0) break
        }
        if (format < 0) return Result.Failed("WAV sem o bloco de formato.")
        if (dataStart < 0) return Result.Failed("WAV sem áudio.")
        if (channels <= 0) return Result.Failed("WAV sem canais.")
        if (channels !in SUPPORTED_CHANNELS) {
            return Result.Failed("IR com $channels canais. O convolver aceita 1 (mono), 2 (estéreo) ou 4 (true stereo).")
        }
        if (rate !in 8000..384000) return Result.Failed("Taxa de amostragem inválida ($rate Hz).")
        val isFloat = format == 3
        if (format != 1 && !isFloat) return Result.Failed("Formato de WAV não suportado (código $format). Use PCM ou float.")
        val bytesPerSample = bits / 8
        val okBits = if (isFloat) bits == 32 || bits == 64 else bits in listOf(8, 16, 24, 32)
        if (!okBits) return Result.Failed("WAV de $bits bits não suportado.")
        val frameBytes = if (blockAlign >= channels * bytesPerSample) blockAlign else channels * bytesPerSample
        val available = minOf(dataSize, (bytes.size - dataStart).toLong()).toInt()
        val frames = available / frameBytes
        if (frames <= 0) return Result.Failed("WAV sem áudio.")

        val out = FloatArray(frames * channels)
        for (f in 0 until frames) {
            val base = dataStart + f * frameBytes
            for (c in 0 until channels) {
                val p = base + c * bytesPerSample
                val v: Float = when {
                    isFloat && bits == 32 -> buf.getFloat(p)
                    isFloat -> buf.getDouble(p).toFloat()
                    bits == 8 -> ((bytes[p].toInt() and 0xFF) - 128) / 128f
                    bits == 16 -> buf.getShort(p) / 32768f
                    bits == 24 -> {
                        val i = (bytes[p].toInt() and 0xFF) or ((bytes[p + 1].toInt() and 0xFF) shl 8) or
                            (bytes[p + 2].toInt() shl 16)
                        i / 8388608f
                    }
                    else -> (buf.getInt(p) / 2147483648.0).toFloat()
                }
                out[f * channels + c] = if (v.isFinite()) v else 0f
            }
        }
        if (out.all { abs(it) < 1e-9f }) return Result.Failed("A IR está em silêncio.")
        return Result.Ok(Impulse(out, channels, rate))
    }

    /** Descrição curta para a tela: "2,1 s · estéreo · 48 kHz". */
    fun describe(seconds: Double, channels: Int, sampleRate: Int): String {
        val secs = if (seconds < 1) String.format(java.util.Locale.ROOT, "%.0f ms", seconds * 1000)
        else String.format(java.util.Locale.ROOT, "%.1f s", seconds).replace('.', ',')
        val ch = when (channels) {
            1 -> "mono"
            2 -> "estéreo"
            4 -> "true stereo"
            else -> "$channels canais"
        }
        val khz = sampleRate / 1000.0
        val rateTxt = if (khz == Math.floor(khz)) "${khz.toInt()} kHz" else String.format(java.util.Locale.ROOT, "%.1f kHz", khz).replace('.', ',')
        return "$secs · $ch · $rateTxt"
    }

    private fun ascii(b: ByteArray, at: Int) = if (at + 4 <= b.size) String(b, at, 4, Charsets.US_ASCII) else ""
}

/** Nomes de arquivo de IR: limpeza e busca pelo nome que um preset do Viper cita. */
object ImpulseNames {

    const val MAX_LENGTH = 80

    /** Nome seguro para salvar: sem pasta, sem caracteres problemáticos, com .irs ou .wav. */
    fun clean(fileName: String): String {
        var n = fileName.substringAfterLast('/').substringAfterLast('\\').trim()
        n = n.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.')
        if (n.isEmpty()) n = "impulso"
        val lower = n.lowercase()
        if (ImpulseFile.EXTENSIONS.none { lower.endsWith(it) }) n += ".wav"
        if (n.length > MAX_LENGTH) {
            val ext = n.substringAfterLast('.')
            n = n.take(MAX_LENGTH - ext.length - 1).trimEnd() + "." + ext
        }
        return n
    }

    /** Nome sem extensão, para mostrar. */
    fun display(name: String): String {
        val lower = name.lowercase()
        val ext = ImpulseFile.EXTENSIONS.firstOrNull { lower.endsWith(it) } ?: return name
        return name.dropLast(ext.length)
    }

    /**
     * O arquivo de [available] que corresponde a [wanted] (caminho ou nome
     * citado por um preset). Primeiro o nome exato (sem diferenciar maiúsculas),
     * depois o mesmo nome com outra extensão (.irs x .wav). Null = não tem.
     */
    fun match(available: Collection<String>, wanted: String?): String? {
        val w = wanted?.substringAfterLast('/')?.substringAfterLast('\\')?.trim().orEmpty()
        if (w.isEmpty()) return null
        val cleaned = clean(w)
        available.firstOrNull { it.equals(w, ignoreCase = true) || it.equals(cleaned, ignoreCase = true) }?.let { return it }
        val base = display(cleaned)
        return available.firstOrNull { display(it).equals(base, ignoreCase = true) }
    }
}
