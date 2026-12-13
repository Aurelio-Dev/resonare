package dev.aurelio.resonare.settings

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Descobre para qual saída o som de mídia está indo agora e avisa quando muda.
 *
 * Android 13+: pergunta ao sistema a saída usada para mídia
 * (getAudioDevicesForAttributes). Antes disso: escolhe pela prioridade que o
 * Android usa (Bluetooth > fone com fio/USB > alto-falante).
 */
class AudioOutputs(context: Context, private val onChange: (OutputDevice) -> Unit) {

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var last: OutputDevice? = null

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = checkSoon()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = checkSoon()
    }

    private val recheck = Runnable { check() }

    fun start() {
        // O registro já chama onAudioDevicesAdded com o que está conectado.
        audioManager.registerAudioDeviceCallback(callback, handler)
        check()
    }

    /**
     * Confere de novo daqui a pouco. O fone Bluetooth aparece como conectado um
     * pouco antes de o som de fato ir para ele, então confere algumas vezes.
     */
    fun checkSoon() {
        handler.removeCallbacks(recheck)
        for (delay in RECHECK_DELAYS_MS) handler.postDelayed(recheck, delay)
    }

    fun check() {
        val device = runCatching { current() }
            .onFailure { Log.w(TAG, "Não consegui ler a saída de áudio", it) }
            .getOrNull() ?: return
        if (device == last) return
        last = device
        Log.i(TAG, "Saída de áudio: ${device.name} (${device.kind}, ${device.key})")
        onChange(device)
    }

    private fun current(): OutputDevice? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            audioManager.getAudioDevicesForAttributes(attrs).firstOrNull()?.let { return describe(it) }
        }
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map(::describe)
        return outputs.minByOrNull { PRIORITY.indexOf(it.kind).let { i -> if (i < 0) PRIORITY.size else i } }
    }

    private fun describe(info: AudioDeviceInfo): OutputDevice =
        describe(info.type, info.productName?.toString(), runCatching { info.address }.getOrNull())

    companion object {
        private const val TAG = "Resonare"
        private val RECHECK_DELAYS_MS = longArrayOf(300, 1200, 3000)
        private val PRIORITY = listOf(
            OutputKind.BLUETOOTH, OutputKind.USB, OutputKind.WIRED, OutputKind.HDMI, OutputKind.SPEAKER,
        )

        fun kindOf(type: Int): OutputKind = when (type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
            -> OutputKind.SPEAKER

            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            -> OutputKind.WIRED

            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            -> OutputKind.USB

            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_HEARING_AID,
            TYPE_BLE_HEADSET,
            TYPE_BLE_SPEAKER,
            TYPE_BLE_BROADCAST,
            -> OutputKind.BLUETOOTH

            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_HDMI_ARC,
            TYPE_HDMI_EARC,
            -> OutputKind.HDMI

            else -> OutputKind.OTHER
        }

        /**
         * Monta a saída a partir do que o Android informa. Chaves:
         *  - "speaker" e "wired": um perfil só (não dá para distinguir fones com fio);
         *  - "usb:<nome>": cada DAC/fone USB-C;
         *  - "bt:<endereço>": cada aparelho Bluetooth (clássico e LE Audio do
         *    mesmo fone caem no mesmo perfil). Sem endereço, usa o nome.
         */
        fun describe(type: Int, productName: String?, address: String?): OutputDevice {
            val kind = kindOf(type)
            val product = productName?.trim().orEmpty()
            val addr = address?.trim().orEmpty().uppercase()
            return when (kind) {
                OutputKind.SPEAKER -> OutputDevice("speaker", "Alto-falante do celular", kind)
                OutputKind.WIRED -> OutputDevice("wired", "Fone com fio", kind)
                OutputKind.USB -> OutputDevice("usb:${product.ifEmpty { "usb" }}", product.ifEmpty { "Fone USB" }, kind)
                OutputKind.BLUETOOTH -> OutputDevice(
                    "bt:${addr.ifEmpty { product.ifEmpty { "bluetooth" } }}",
                    product.ifEmpty { "Fone Bluetooth" },
                    kind,
                )
                OutputKind.HDMI -> OutputDevice("hdmi", product.ifEmpty { "HDMI" }, kind)
                OutputKind.OTHER -> OutputDevice("other:$type", product.ifEmpty { "Saída $type" }, kind)
            }
        }

        // Constantes de API mais nova que o minSdk (valores fixos do Android).
        private const val TYPE_BLE_HEADSET = 26
        private const val TYPE_BLE_SPEAKER = 27
        private const val TYPE_HDMI_EARC = 29
        private const val TYPE_BLE_BROADCAST = 30
    }
}
