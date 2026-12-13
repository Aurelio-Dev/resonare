package dev.aurelio.resonare.settings

/** Nomes dos arquivos .sofa (HRTF do surround virtual): limpeza e exibição. */
object SofaNames {

    const val EXTENSION = ".sofa"
    const val MAX_LENGTH = 80
    /** Maior arquivo aceito (os SOFA com várias distâncias passam de 40 MB). */
    const val MAX_BYTES = 64L * 1024 * 1024

    fun looksLikeSofa(fileName: String?, head: ByteArray? = null): Boolean {
        if (fileName?.lowercase()?.endsWith(EXTENSION) == true) return true
        // SOFA é HDF5 (netCDF-4): começa com "\x89HDF\r\n\x1a\n".
        return head != null && head.size >= 8 && head[0] == 0x89.toByte() && head[1] == 'H'.code.toByte() &&
            head[2] == 'D'.code.toByte() && head[3] == 'F'.code.toByte()
    }

    /** Nome seguro para salvar: sem pasta, sem caracteres problemáticos, com .sofa. */
    fun clean(fileName: String): String {
        var n = fileName.substringAfterLast('/').substringAfterLast('\\').trim()
        n = n.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.')
        if (n.isEmpty()) n = "hrtf"
        if (!n.lowercase().endsWith(EXTENSION)) n += EXTENSION
        if (n.length > MAX_LENGTH) n = n.dropLast(EXTENSION.length).take(MAX_LENGTH - EXTENSION.length).trimEnd() + EXTENSION
        return n
    }

    /** Nome sem extensão, para mostrar. */
    fun display(name: String): String =
        if (name.lowercase().endsWith(EXTENSION)) name.dropLast(EXTENSION.length) else name

    /** "710 direções · 44,1 kHz · 1,4 m". */
    fun describe(directions: Int, sampleRate: Double, distance: Double): String {
        val khz = sampleRate / 1000
        val rate = if (khz == Math.floor(khz)) "${khz.toInt()} kHz" else String.format(java.util.Locale.ROOT, "%.1f kHz", khz).replace('.', ',')
        val dist = String.format(java.util.Locale.ROOT, "%.1f m", distance).replace('.', ',')
        val dirs = String.format(java.util.Locale.ROOT, "%,d", directions).replace(',', '.')
        return "$dirs direções · $rate · $dist"
    }

    /** Mensagem para o código de erro do leitor nativo (resonare::sofa::Status). */
    fun errorMessage(status: Int): String = when (status) {
        1 -> "Não é um arquivo SOFA válido (ou está corrompido)."
        2 -> "Esse SOFA não tem uma HRTF de dois ouvidos que o Resonare consiga usar (use um SOFA de HRIR, como os \"SimpleFreeFieldHRIR\")."
        3 -> "Sem memória para ler esse arquivo."
        4 -> "Arquivo com direções demais (o limite é 20.000)."
        else -> "Não consegui ler esse SOFA (erro $status)."
    }
}
