package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.ConvolverSettings
import dev.aurelio.resonare.audio.EqSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ImpulseFileTest {

    /** Monta um WAV na memória. */
    private fun wav(
        channels: Int,
        rate: Int,
        bits: Int,
        format: Int,
        frames: Int,
        extensible: Boolean = false,
        sample: (frame: Int, ch: Int) -> Double,
    ): ByteArray {
        val bps = bits / 8
        val dataSize = frames * channels * bps
        val fmtSize = if (extensible) 40 else 16
        val b = ByteBuffer.allocate(12 + 8 + fmtSize + 8 + 4 + 8 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(b.capacity() - 8).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(fmtSize)
        b.putShort((if (extensible) 0xFFFE else format).toShort()).putShort(channels.toShort()).putInt(rate)
            .putInt(rate * channels * bps).putShort((channels * bps).toShort()).putShort(bits.toShort())
        if (extensible) {
            b.putShort(22).putShort(bits.toShort()).putInt(0).putShort(format.toShort())
            repeat(14) { b.put(0) }
        }
        // Bloco desconhecido no meio (tem arquivo com "LIST"): precisa ser pulado.
        b.put("junk".toByteArray()).putInt(4).putInt(0)
        b.put("data".toByteArray()).putInt(dataSize)
        for (f in 0 until frames) for (c in 0 until channels) {
            val v = sample(f, c)
            when {
                format == 3 && bits == 32 -> b.putFloat(v.toFloat())
                format == 3 -> b.putDouble(v)
                bits == 16 -> b.putShort(Math.round(v * 32767).toInt().toShort())
                bits == 24 -> {
                    val i = Math.round(v * 8388607).toInt()
                    b.put((i and 0xFF).toByte()).put(((i shr 8) and 0xFF).toByte()).put(((i shr 16) and 0xFF).toByte())
                }
                bits == 32 -> b.putInt(Math.round(v * 2147483647.0).toInt())
                else -> b.put((Math.round(v * 127) + 128).toInt().toByte())
            }
        }
        return b.array()
    }

    private fun ok(bytes: ByteArray): Impulse {
        val r = ImpulseFile.read(bytes)
        assertTrue("esperava Ok, veio $r", r is ImpulseFile.Result.Ok)
        return (r as ImpulseFile.Result.Ok).impulse
    }

    @Test
    fun readsAllSampleFormats() {
        val cases = listOf(16 to 1, 24 to 1, 32 to 1, 8 to 1, 32 to 3, 64 to 3)
        for ((bits, format) in cases) {
            val ir = ok(wav(2, 44100, bits, format, 100) { f, c -> if (f == 0) (if (c == 0) 0.5 else -0.25) else 0.0 })
            assertEquals("$bits bits", 2, ir.channels)
            assertEquals(44100, ir.sampleRate)
            assertEquals(100, ir.frames)
            assertEquals("$bits bits", 0.5f, ir.samples[0], 0.01f)
            assertEquals("$bits bits", -0.25f, ir.samples[1], 0.01f)
            assertEquals(0f, ir.samples[2], 0.01f)
        }
    }

    @Test
    fun extensibleAndTrueStereo() {
        val ir = ok(wav(4, 48000, 32, 3, 10, extensible = true) { f, c -> if (f == c) 1.0 else 0.0 })
        assertEquals(4, ir.channels)
        assertEquals(1f, ir.samples[0 * 4 + 0])
        assertEquals(1f, ir.samples[3 * 4 + 3])
        assertEquals(0f, ir.samples[1 * 4 + 0])
    }

    @Test
    fun rejectsWhatTheConvolverCannotUse() {
        fun failed(bytes: ByteArray) = ImpulseFile.read(bytes) as? ImpulseFile.Result.Failed
        assertTrue(failed(wav(3, 48000, 16, 1, 10) { _, _ -> 0.5 })!!.message.contains("3 canais"))
        assertTrue(failed(wav(6, 48000, 16, 1, 10) { _, _ -> 0.5 })!!.message.contains("6 canais"))
        assertTrue(failed(wav(2, 48000, 16, 1, 50) { _, _ -> 0.0 })!!.message.contains("silêncio"))
        assertTrue(failed("isso não é wav".toByteArray()) != null)
        assertTrue(failed(ByteArray(0)) != null)
        // Cortado no meio do áudio: lê o que tem.
        val full = wav(1, 48000, 16, 1, 1000) { f, _ -> if (f < 10) 0.3 else 0.0 }
        assertEquals(500, ok(full.copyOf(full.size - 1000)).frames)
    }

    @Test
    fun recognizesImpulseFiles() {
        assertTrue(ImpulseFile.looksLikeImpulse("Studio.IRS"))
        assertTrue(ImpulseFile.looksLikeImpulse("sala.wav"))
        assertFalse(ImpulseFile.looksLikeImpulse("preset.xml"))
        val head = wav(1, 48000, 16, 1, 4) { _, _ -> 0.1 }.copyOf(12)
        assertTrue(ImpulseFile.looksLikeImpulse("arquivo_sem_extensao", head))
        assertEquals("2,0 s · true stereo · 44,1 kHz", ImpulseFile.describe(2.0, 4, 44100))
        assertEquals("250 ms · mono · 48 kHz", ImpulseFile.describe(0.25, 1, 48000))
    }

    @Test
    fun namesAndMatching() {
        assertEquals("Sala grande.irs", ImpulseNames.clean("/sdcard/ViPER4Android/Kernel/Sala grande.irs"))
        assertEquals("a_b.wav", ImpulseNames.clean("a:b"))
        assertEquals("Sala grande", ImpulseNames.display("Sala grande.irs"))
        val lib = listOf("Studio.irs", "Sala.wav")
        assertEquals("Studio.irs", ImpulseNames.match(lib, "/storage/emulated/0/Kernel/studio.irs"))
        assertEquals("Sala.wav", ImpulseNames.match(lib, "Sala.irs"))
        assertNull(ImpulseNames.match(lib, "Outra.irs"))
        assertNull(ImpulseNames.match(lib, ""))
    }

    @Test
    fun convolverSettingsSurviveJson() {
        val s = EqSettings(convolver = ConvolverSettings(enabled = true, irName = "Sala.irs", mix = 0.4f, gainDb = -3f, crossChannel = 0.25f))
        assertEquals(s.convolver, SettingsJson.fromJson(SettingsJson.toJson(s)).convolver)
        // Arquivo antigo (sem convolver): padrão desligado. Valores fora da faixa voltam para dentro.
        assertEquals(ConvolverSettings(), SettingsJson.fromJson(org.json.JSONObject("{}")).convolver)
        val wild = SettingsJson.fromJson(org.json.JSONObject("""{"convolver":{"enabled":true,"irName":"../x.irs","mix":5,"gainDb":-90,"crossChannel":-1}}"""))
        assertEquals(ConvolverSettings(true, "x.irs", 1f, ConvolverSettings.MIN_GAIN_DB, 0f), wild.convolver)
        // Preset guarda o convolver (é parte do som).
        assertEquals(s.convolver, Presets.forPreset(s).convolver)
    }
}

class ImpulseExamplesTest {
    /** Os exemplos de docs/exemplos (gerados por tools/irs/gerar_exemplos.py) têm que abrir. */
    @Test
    fun bundledExamplesOpen() {
        val dir = listOf("../../docs/exemplos", "docs/exemplos").map { java.io.File(it) }.firstOrNull { it.isDirectory } ?: return
        val sala = ImpulseFile.read(java.io.File(dir, "sala-pequena.irs").readBytes()) as ImpulseFile.Result.Ok
        assertEquals(2, sala.impulse.channels)
        assertEquals(44100, sala.impulse.sampleRate)
        val caixas = ImpulseFile.read(java.io.File(dir, "caixas-true-stereo.wav").readBytes()) as ImpulseFile.Result.Ok
        assertEquals(4, caixas.impulse.channels)
        val dirac = ImpulseFile.read(java.io.File(dir, "dirac.irs").readBytes()) as ImpulseFile.Result.Ok
        assertEquals(1, dirac.impulse.frames)
        // O preset de exemplo cita sala-pequena.irs: com ela no app, o convolver liga.
        val preset = PresetFile.read("viper-convolver-exemplo.xml", java.io.File(dir, "viper-convolver-exemplo.xml").readBytes(), listOf("sala-pequena.irs"))
        val s = (preset as FileImport.Ok).presets.single().settings
        assertTrue(s.convolver.enabled)
        assertEquals("sala-pequena.irs", s.convolver.irName)
        assertEquals(0.2f, s.convolver.crossChannel, 1e-4f)
    }
}
