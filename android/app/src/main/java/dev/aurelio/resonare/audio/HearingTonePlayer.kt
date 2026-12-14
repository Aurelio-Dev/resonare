package dev.aurelio.resonare.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Toca os bipes do teste auditivo, um ouvido por vez.
 *
 * Fica com uma trilha aberta tocando silêncio do começo ao fim do teste: o
 * fone Bluetooth não "dorme" entre um bipe e outro (senão o começo do bipe
 * seguinte some enquanto o link acorda). Cada bipe sobe e desce em 25 ms
 * (sem estalo) e o nível nunca passa de [MAX_PLAY_DBFS].
 *
 * Também cuida do volume de mídia (põe em [VOLUME_FRACTION] e devolve o seu
 * no fim) e pausa a música dos outros apps (foco de áudio exclusivo).
 *
 * O próprio Resonare fica fora da captura e do silenciador, então os bipes
 * saem sem nenhum efeito.
 */
class HearingTonePlayer(context: Context) {

    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { }
        .build()
    private val queue = ConcurrentLinkedQueue<FloatArray>()
    @Volatile private var running = false
    private var thread: Thread? = null
    private var savedVolume = -1

    /** Índice do volume de mídia usado no teste. */
    var testVolume = -1
        private set

    /** Pausa os outros apps, põe o volume do teste e abre a trilha. */
    fun start() {
        if (running) return
        audio.requestAudioFocus(focus)
        savedVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        testVolume = (max * VOLUME_FRACTION).roundToInt().coerceIn(1, max)
        setVolume(testVolume)
        running = true
        thread = Thread({ loop() }, "ResonareHearingTest").apply { start() }
    }

    /** O volume de mídia mudou desde [start] (as respostas da frequência atual não valem mais). */
    fun volumeChanged(): Boolean = running && audio.getStreamVolume(AudioManager.STREAM_MUSIC) != testVolume

    /** Volta o volume do teste (depois de avisar que ele mudou). */
    fun restoreTestVolume() = setVolume(testVolume)

    /**
     * Toca 3 bipes de [frequencyHz] em [levelDbfs] só no ouvido [ear]
     * ([silent] = mesmo tempo, sem som). Volta na hora; o som leva
     * [TRIAL_MS] para tocar.
     */
    fun play(frequencyHz: Double, levelDbfs: Float, ear: HearingProfile.Ear, silent: Boolean) {
        val frames = (SAMPLE_RATE * TRIAL_MS / 1000.0).toInt()
        val buf = FloatArray(frames * 2)
        if (!silent) {
            val amp = 10.0.pow(levelDbfs.coerceAtMost(MAX_PLAY_DBFS) / 20.0)
            val ch = if (ear == HearingProfile.Ear.LEFT) 0 else 1
            val pulse = (SAMPLE_RATE * PULSE_MS / 1000.0).toInt()
            val period = (SAMPLE_RATE * (PULSE_MS + GAP_MS) / 1000.0).toInt()
            val ramp = (SAMPLE_RATE * RAMP_MS / 1000.0).toInt()
            val w = 2 * PI * frequencyHz / SAMPLE_RATE
            for (p in 0 until PULSES) {
                val start = p * period
                for (i in 0 until pulse) {
                    val env = when {
                        i < ramp -> 0.5 - 0.5 * cos(PI * i / ramp)
                        i >= pulse - ramp -> 0.5 - 0.5 * cos(PI * (pulse - i) / ramp)
                        else -> 1.0
                    }
                    val idx = start + i
                    if (idx < frames) buf[idx * 2 + ch] = (amp * env * sin(w * i)).toFloat()
                }
            }
        }
        queue.add(buf)
    }

    /** Fecha a trilha, devolve o seu volume e solta o foco (a música dos outros apps pode voltar). */
    fun stop() {
        if (!running) return
        running = false
        queue.clear()
        thread?.join(1000)
        thread = null
        if (savedVolume >= 0) setVolume(savedVolume)
        audio.abandonAudioFocusRequest(focus)
    }

    private fun setVolume(index: Int) {
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0)
        } catch (e: SecurityException) {
            // "Não perturbe" pode bloquear: segue com o volume que está.
            Log.w(TAG, "Não deu para mudar o volume", e)
        }
    }

    private fun loop() {
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        val min = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(min, SILENCE_FRAMES * 2 * 4 * 2))
                .build()
        } catch (e: Exception) {
            Log.e(TAG, "Não deu para abrir a trilha do teste", e)
            return
        }
        val silence = FloatArray(SILENCE_FRAMES * 2)
        try {
            track.play()
            while (running) {
                val buf = queue.poll() ?: silence
                track.write(buf, 0, buf.size, AudioTrack.WRITE_BLOCKING)
            }
        } finally {
            runCatching { track.pause() }
            runCatching { track.flush() }
            track.release()
        }
    }

    companion object {
        private const val TAG = "Resonare"
        const val SAMPLE_RATE = 48000
        const val PULSES = 3
        const val PULSE_MS = 220
        const val GAP_MS = 160
        const val RAMP_MS = 25
        /** Duração de uma apresentação (3 bipes e as pausas entre eles). */
        const val TRIAL_MS = PULSES * (PULSE_MS + GAP_MS)
        /** Limite absoluto do bipe, mesmo somando a correção do fone. */
        const val MAX_PLAY_DBFS = -6f
        const val VOLUME_FRACTION = 0.5
        private const val SILENCE_FRAMES = 480
    }
}
