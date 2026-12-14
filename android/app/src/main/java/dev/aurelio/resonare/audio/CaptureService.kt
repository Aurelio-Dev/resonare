package dev.aurelio.resonare.audio

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import dev.aurelio.resonare.MainActivity
import dev.aurelio.resonare.R
import dev.aurelio.resonare.ResonareState
import dev.aurelio.resonare.ResonareState.CaptureStatus
import dev.aurelio.resonare.ResonareState.ImpulseStatus
import dev.aurelio.resonare.ResonareState.SurroundStatus
import dev.aurelio.resonare.settings.ImpulseFile
import dev.aurelio.resonare.settings.ImpulseLibrary
import dev.aurelio.resonare.settings.SofaLibrary
import dev.aurelio.resonare.settings.SofaNames
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Serviço em primeiro plano do modo captura. Segura o MediaProjection, o laço
 * de áudio ([CaptureLoop]) e o silenciador do som original ([OriginalAudioMuter]).
 */
class CaptureService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var projection: MediaProjection? = null
    private var loop: CaptureLoop? = null
    private var muter: OriginalAudioMuter? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection encerrado pelo sistema")
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (loop != null) return START_NOT_STICKY

        // Android 14+: precisa estar em primeiro plano (tipo mediaProjection) antes de pegar o projection.
        startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        if (resultCode != Activity.RESULT_OK || data == null) {
            fail("Permissão de captura não concedida")
            return START_NOT_STICKY
        }

        try {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            val mp = mpm.getMediaProjection(resultCode, data) ?: error("MediaProjection indisponível")
            mp.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))
            projection = mp

            val l = CaptureLoop(this, mp)
            l.updateEq(ResonareState.effective(ResonareState.eq.value, ResonareState.currentOutput.value))
            l.start()
            loop = l
            ResonareState.captureLoop = l
            ResonareState.capture.value = CaptureStatus.Running(
                sampleRate = l.sampleRate,
                encoding = if (l.isFloat) "float 32 bits" else "PCM 16 bits",
                blockMs = CaptureLoop.BLOCK_MS,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao iniciar a captura", e)
            fail("Falha ao iniciar a captura: ${e.message ?: e.javaClass.simpleName}")
            return START_NOT_STICKY
        }

        val m = OriginalAudioMuter(this)
        muter = m
        m.start()

        scope.launch { ResonareState.effectiveEq().collect { loop?.updateEq(it) } }
        // Convolver: carrega a IR quando muda o arquivo escolhido ou o acervo
        // (ex.: o arquivo citado por um preset do Viper acabou de ser importado).
        scope.launch {
            combine(ResonareState.eq, ResonareState.impulses) { eq, list ->
                val name = eq.convolver.irName
                name to list.firstOrNull { it.name.equals(name, ignoreCase = true) }
            }.distinctUntilChanged().collectLatest { (name, entry) ->
                val l = loop ?: return@collectLatest
                ResonareState.convolverStatus.value = withContext(Dispatchers.IO) { loadImpulse(l, name, entry != null) }
            }
        }
        // Surround virtual: monta a IR quando muda a geometria, a fonte de HRTF
        // ou o arquivo .sofa (com uma pequena espera, para não montar a cada
        // passo de um slider sendo arrastado).
        scope.launch {
            combine(ResonareState.effectiveEq(), ResonareState.sofaFiles) { eq, files ->
                val s = eq.surround
                if (!s.enabled) {
                    null
                } else {
                    SurroundJob(
                        s.copy(mix = 1f, gainDb = 0f, onlyHeadphones = true),
                        fileInApp = s.sofaName != null && files.any { it.name.equals(s.sofaName, ignoreCase = true) },
                    )
                }
            }.distinctUntilChanged().collectLatest { job ->
                if (job == null) return@collectLatest
                delay(120)
                val l = loop ?: return@collectLatest
                ResonareState.surroundStatus.value = withContext(Dispatchers.IO) { applySurround(l, job) }
            }
        }
        // EQ espacial: monta a sala virtual do "longe" quando ele liga ou muda de sala.
        scope.launch {
            ResonareState.effectiveEq().map { if (it.spatialEq.enabled) it.spatialEq.room else null }
                .distinctUntilChanged().collectLatest { room ->
                    if (room == null) return@collectLatest
                    val l = loop ?: return@collectLatest
                    val code = withContext(Dispatchers.IO) { l.setSpatialRoom(room) }
                    Log.i(TAG, "EQ espacial: sala ${room.id} (código $code)")
                }
        }
        scope.launch { ResonareState.muteOriginal.collect { muter?.setEnabled(it) } }
        // Apps da captura: troca a captura na hora (a primeira escolha já entrou ao montar).
        scope.launch {
            ResonareState.captureApps.drop(1).distinctUntilChanged().collectLatest { apps ->
                delay(250) // marcar vários apps seguidos troca uma vez só
                val l = loop ?: return@collectLatest
                withContext(Dispatchers.IO) { l.setApps(apps) }
                muter?.refresh()
            }
        }
        return START_NOT_STICKY
    }

    private fun loadImpulse(l: CaptureLoop, name: String?, inLibrary: Boolean): ImpulseStatus {
        if (name == null) {
            l.setImpulse(null)
            return ImpulseStatus.None
        }
        if (!inLibrary) {
            l.setImpulse(null)
            return ImpulseStatus.Failed(name, "O arquivo não está no app. Importe \"$name\" no convolver.")
        }
        return when (val r = ImpulseLibrary.load(this, name)) {
            is ImpulseFile.Result.Failed -> {
                l.setImpulse(null)
                ImpulseStatus.Failed(name, r.message)
            }
            is ImpulseFile.Result.Ok -> {
                val code = l.setImpulse(r.impulse)
                Log.i(TAG, "Convolver: \"$name\" carregada (código $code)")
                if (code == 0) {
                    ImpulseStatus.Loaded(name, ImpulseFile.describe(r.impulse.seconds, r.impulse.channels, r.impulse.sampleRate))
                } else {
                    ImpulseStatus.Failed(
                        name,
                        when (code) {
                            -2 -> "Número de canais não suportado."
                            -3 -> "Sem memória para essa IR."
                            else -> "A IR está vazia ou em silêncio."
                        },
                    )
                }
            }
        }
    }

    private data class SurroundJob(val design: SurroundSettings, val fileInApp: Boolean)

    /** HRTF que está carregada no núcleo: "kemar", "file:<nome>" ou null. */
    private var loadedHrtf: String? = null

    private fun applySurround(l: CaptureLoop, job: SurroundJob): SurroundStatus {
        val d = job.design
        val name = d.sofaName
        if (d.source != SurroundSource.SIMPLE) {
            val wanted = if (d.source == SurroundSource.KEMAR) "kemar" else "file:$name"
            if (d.source == SurroundSource.FILE && (name == null || !job.fileInApp)) {
                l.setSurroundHrtf(null)
                loadedHrtf = null
                l.setSurroundDesign(d)
                return SurroundStatus.Failed(
                    if (name == null) "Escolha um arquivo .sofa abaixo." else "O arquivo \"${SofaNames.display(name)}\" não está no app. Importe o .sofa de novo.",
                )
            }
            if (wanted != loadedHrtf) {
                val bytes = runCatching {
                    if (d.source == SurroundSource.KEMAR) SofaLibrary.kemar(this) else SofaLibrary.load(this, name!!)
                }.getOrNull()
                val code = if (bytes == null) 11 else l.setSurroundHrtf(bytes)
                Log.i(TAG, "Surround: HRTF $wanted carregada (código $code)")
                if (code != 0) {
                    loadedHrtf = null
                    l.setSurroundHrtf(null)
                    l.setSurroundDesign(d)
                    return SurroundStatus.Failed(surroundError(code))
                }
                loadedHrtf = wanted
            }
        }
        val code = l.setSurroundDesign(d)
        Log.i(TAG, "Surround: ${d.source.id}, ${d.angleDeg}°, ${d.distanceM} m, sala ${d.roomSize}/${d.reverb} (código $code)")
        if (code != 0) return SurroundStatus.Failed(surroundError(code))
        return SurroundStatus.Ready(
            when (d.source) {
                SurroundSource.SIMPLE -> "Modelo de cabeça"
                SurroundSource.KEMAR -> "KEMAR (MIT)"
                SurroundSource.FILE -> SofaNames.display(name.orEmpty())
            },
        )
    }

    private fun surroundError(code: Int): String = when {
        code >= 10 -> SofaNames.errorMessage(code - 10)
        code == -3 -> "Sem memória para montar o surround."
        code == -4 -> "Nenhuma HRTF carregada."
        else -> "Não consegui montar o surround (erro $code)."
    }

    private fun fail(message: String) {
        ResonareState.capture.value = CaptureStatus.Failed(message)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        muter?.release()
        muter = null
        ResonareState.captureLoop = null
        loop?.shutdown()
        loop = null
        projection?.unregisterCallback(projectionCallback)
        projection?.stop()
        projection = null
        ResonareState.convolverStatus.value = ImpulseStatus.None
        ResonareState.surroundStatus.value = SurroundStatus.None
        if (ResonareState.capture.value !is CaptureStatus.Failed) {
            ResonareState.capture.value = CaptureStatus.Idle
        }
        ResonareState.mute.value = ResonareState.MuteStatus("Captura desligada")
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Modo captura", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, CaptureService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Resonare: modo captura ligado")
            .setContentText("Processando o áudio dos apps")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Parar", stop).build())
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "Resonare"
        private const val CHANNEL_ID = "capture"
        private const val NOTIFICATION_ID = 1
        private const val EXTRA_RESULT_CODE = "resultCode"
        private const val EXTRA_DATA = "data"
        private const val ACTION_STOP = "dev.aurelio.resonare.STOP_CAPTURE"

        fun start(context: Context, resultCode: Int, data: Intent) {
            ResonareState.capture.value = CaptureStatus.Starting
            context.startForegroundService(
                Intent(context, CaptureService::class.java)
                    .putExtra(EXTRA_RESULT_CODE, resultCode)
                    .putExtra(EXTRA_DATA, data),
            )
        }

        fun stop(context: Context) {
            context.startService(Intent(context, CaptureService::class.java).setAction(ACTION_STOP))
        }
    }
}
