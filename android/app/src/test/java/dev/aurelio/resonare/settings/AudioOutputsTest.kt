package dev.aurelio.resonare.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioOutputsTest {

    @Test
    fun speakerAndWiredHaveOneProfileEach() {
        assertEquals("speaker", AudioOutputs.describe(2, "SM-S938B", null).key)
        assertEquals("wired", AudioOutputs.describe(3, "Fone", null).key)
        assertEquals("wired", AudioOutputs.describe(4, null, null).key)
    }

    @Test
    fun bluetoothIsKeyedByAddress() {
        val a2dp = AudioOutputs.describe(8, "QCY AilyBuds Pro", "aa:bb:cc:dd:ee:ff")
        val le = AudioOutputs.describe(26, "QCY AilyBuds Pro", "AA:BB:CC:DD:EE:FF")
        assertEquals(OutputKind.BLUETOOTH, a2dp.kind)
        assertEquals("bt:AA:BB:CC:DD:EE:FF", a2dp.key)
        assertEquals(a2dp.key, le.key)
        assertEquals("QCY AilyBuds Pro", a2dp.name)
    }

    @Test
    fun bluetoothWithoutAddressUsesName() {
        assertEquals("bt:Buds", AudioOutputs.describe(8, "Buds", "").key)
        assertEquals("Fone Bluetooth", AudioOutputs.describe(8, null, null).name)
    }

    @Test
    fun usbIsKeyedByProduct() {
        val dac = AudioOutputs.describe(22, "Apple USB-C to 3.5mm", "card=1;device=0")
        assertEquals(OutputKind.USB, dac.kind)
        assertEquals("usb:Apple USB-C to 3.5mm", dac.key)
    }

    @Test
    fun unknownTypeIsOther() {
        assertEquals(OutputKind.OTHER, AudioOutputs.describe(999, null, null).kind)
    }
}
