package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.LevelerWindow
import dev.aurelio.resonare.audio.EqCurve
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.ClarityMode
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.DynamicBandType
import dev.aurelio.resonare.audio.PsychoBassSettings
import dev.aurelio.resonare.audio.StereoImageSettings
import dev.aurelio.resonare.audio.SurroundSettings
import dev.aurelio.resonare.audio.SurroundSource
import dev.aurelio.resonare.audio.TubeSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ViperImportTest {

    private fun ok(r: FileImport): ImportedPreset {
        assertTrue("esperava Ok, veio $r", r is FileImport.Ok)
        return (r as FileImport.Ok).presets.single()
    }

    /** Ganho do EQ (sem pré-amplificação) em [hz]. */
    private fun EqSettings.at(hz: Double) = EqCurve.totalDb(bands(), hz).toFloat()

    private fun ImportedPreset.has(kind: ImportNote.Kind, part: String) =
        notes.any { it.kind == kind && it.text.contains(part) }

    /** Perfil do ViPER4Android 2.5 (SharedPreferences copiado para a pasta de perfis). */
    private val legacyXml = """
        <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
        <map>
            <boolean name="viper4android.headphonefx.enable" value="true" />
            <boolean name="viper4android.headphonefx.fireq.enable" value="true" />
            <string name="viper4android.headphonefx.fireq">custom</string>
            <string name="viper4android.headphonefx.fireq.custom">10.0;6.5;4.0;0.0;0.0;0.0;0.0;0.0;0.0;0.0;</string>
            <boolean name="viper4android.headphonefx.fidelity.bass.enable" value="true" />
            <string name="viper4android.headphonefx.fidelity.bass.mode">0</string>
            <string name="viper4android.headphonefx.fidelity.bass.freq">60</string>
            <string name="viper4android.headphonefx.fidelity.bass.gain">100</string>
            <boolean name="viper4android.headphonefx.fidelity.clarity.enable" value="true" />
            <boolean name="viper4android.headphonefx.cure.enable" value="true" />
            <string name="viper4android.headphonefx.cure.crossfeed">1</string>
            <boolean name="viper4android.headphonefx.convolver.enable" value="true" />
            <string name="viper4android.headphonefx.convolver.kernel">/sdcard/ViPER4Android/Kernel/Studio.irs</string>
            <boolean name="viper4android.headphonefx.reverb.enable" value="false" />
            <string name="viper4android.headphonefx.limiter">80</string>
            <string name="viper4android.headphonefx.outvol">70</string>
            <string name="viper4android.headphonefx.channelpan">0</string>
        </map>
    """.trimIndent()

    @Test
    fun legacyXml() {
        val p = ok(PresetFile.read("Grave forte.xml", legacyXml.toByteArray()))
        assertEquals("Grave forte", p.name)
        assertEquals("ViPER4Android 2.x (XML)", p.source)
        val s = p.settings
        // Curva "Bass Booster": graves sobem, agudos planos.
        assertTrue(s.at(60.0) > 5f)
        assertTrue(abs(s.at(3600.0)) < 1.5f && abs(s.at(14000.0)) < 1.5f)
        // 10 bandas do Viper -> EQ gráfico de 10 bandas, curva quase igual.
        assertEquals(GraphicLayout.BANDS_10, s.graphic.layout)
        assertTrue(p.has(ImportNote.Kind.OK, "10 bandas"))
        assertTrue(s.bass.enabled)
        assertEquals(6f, s.bass.gainDb, 0.1f)
        assertEquals(60f, s.bass.frequencyHz)
        assertTrue(s.crossfeed.enabled)
        assertEquals(6f, s.crossfeed.feedDb) // moderado = Chu Moy
        assertEquals(-1.9f, s.limiter.ceilingDb, 0.05f)
        assertEquals(-3.1f, s.output.volumeDb, 0.05f) // volume de saída 70%
        assertEquals(0f, s.output.balance)
        // Convolver: o Studio.irs ainda não está no app. Fica escolhido, mas desligado.
        assertFalse(s.convolver.enabled)
        assertEquals("Studio.irs", s.convolver.irName)
        assertTrue(p.has(ImportNote.Kind.APPROX, "\"Studio.irs\" ainda não está no app"))
        // Clarity sem modo nem ganho no arquivo: Natural com o padrão do Viper (50 = 3,5 dB).
        assertTrue(s.clarity.enabled)
        assertEquals(ClarityMode.NATURAL, s.clarity.mode)
        assertEquals(3.5f, s.clarity.gainDb, 0.05f)
        assertTrue(p.has(ImportNote.Kind.APPROX, "Clarity"))
        assertFalse(p.notes.any { it.text.contains("Reverb") }) // estava desligado
        assertFalse(p.notes.any { it.text.contains("Balanço") }) // pan 0
    }

    @Test
    fun legacyPresetValueWinsOverCustomCurve() {
        val xml = legacyXml.replace(
            "<string name=\"viper4android.headphonefx.fireq\">custom</string>",
            "<string name=\"viper4android.headphonefx.fireq\">0.0;0.0;0.0;0.0;0.0;0.0;0.0;0.0;4.0;6.5;</string>",
        )
        val s = ok(PresetFile.read("x.xml", xml.toByteArray())).settings
        assertTrue(s.at(14000.0) > 4f)
        assertTrue(s.at(60.0) < 1.5f)
    }

    /** Formato do ViPER4Android FX 2.7 (ids numéricos). */
    private fun numericXml(extra: String) = """
        <?xml version="1.0" encoding="utf-8" standalone="yes"?>
        <map>
          <int name="32775" value="1"/>
          <boolean name="36868" value="true"/>
          <int name="65586" value="13"/>
          <int name="65587" value="50"/>
          <int name="65588" value="4"/>
          <boolean name="65565" value="true"/>
          <int name="65566" value="2"/>
          <int name="65567" value="3"/>
          <int name="65568" value="3"/>
          <boolean name="65546" value="true"/>
          <string name="65547">JBL J22.vdc</string>
          <boolean name="65551" value="true"/>
          <string name="65552">4.5;4.5;3.5;1.2;1.0;0.5;1.4;1.75;3.5;2.5;</string>
          <boolean name="65538" value="false"/>
          <boolean name="65574" value="true"/>
          <string name="65575">2</string>
          <int name="65576" value="63"/>
          <int name="65577" value="5"/>
          <boolean name="65578" value="false"/>
          <boolean name="65581" value="false"/>
          $extra
        </map>
    """.trimIndent()

    @Test
    fun numericXml27() {
        val p = ok(PresetFile.read("Acústico.xml", numericXml("").toByteArray()))
        assertEquals("ViPER4Android FX 2.7 (XML)", p.source)
        val s = p.settings
        // Curva "Acoustic" (graves e agudos altos).
        assertTrue(s.at(60.0) > 3f && s.at(14000.0) > 1.5f)
        assertTrue(s.bass.enabled)
        assertEquals(78f, s.bass.frequencyHz) // 63 + 15
        assertEquals(12f, s.bass.gainDb, 0.1f) // índice 5 = 300
        assertTrue(p.has(ImportNote.Kind.APPROX, "Subwoofer"))
        // Volume de saída índice 13 = 120% (+1,6 dB) vira o volume; pan 50 = centro.
        assertEquals(1.6f, s.output.volumeDb, 0.05f)
        assertEquals(0f, s.limiter.driveDb)
        assertEquals(0f, s.output.balance)
        assertFalse(s.clarity.enabled)
        assertFalse(s.speaker.enabled)
        // Limiar índice 4 = 90% (-0,9 dB).
        assertEquals(-0.9f, s.limiter.ceilingDb, 0.05f)
        // Playback Gain forte (índice 2 = 300) e máximo 4x (+12 dB) viram o nivelador.
        assertTrue(s.leveler.enabled)
        assertEquals(12f, s.leveler.maxGainDb, 0.1f)
        assertEquals(LevelerWindow.CONSTANT, s.leveler.window)
        assertTrue(p.has(ImportNote.Kind.IGNORED, "ViPER-DDC (JBL J22.vdc)"))
        assertFalse(p.has(ImportNote.Kind.IGNORED, "Convolver"))
    }

    @Test
    fun numericXmlOldIdsAndRawScales() {
        // Builds antigas: EQ em 65595/65596 e volume cru (200 = +6 dB) em 65608.
        val xml = numericXml("").replace("name=\"65551\"", "name=\"65595\"").replace("name=\"65552\"", "name=\"65596\"")
            .replace("<int name=\"65586\" value=\"13\"/>", "<int name=\"65608\" value=\"200\"/>")
        val s = ok(PresetFile.read("old.xml", xml.toByteArray())).settings
        assertFalse(s.graphic.isFlat)
        assertEquals(6f, s.output.volumeDb, 0.1f)
    }

    @Test
    fun numericXmlPanAndMasterOff() {
        val xml = numericXml("").replace("<int name=\"65587\" value=\"50\"/>", "<int name=\"65587\" value=\"30\"/>")
            .replace("<boolean name=\"36868\" value=\"true\"/>", "<boolean name=\"36868\" value=\"false\"/>")
        val p = ok(PresetFile.read("p.xml", xml.toByteArray()))
        // 30 na escala 0..100 do 2.7 = -40 (puxado para a esquerda).
        assertEquals(-0.4f, p.settings.output.balance, 0.001f)
        assertTrue(p.has(ImportNote.Kind.OK, "esquerda"))
        assertTrue(p.has(ImportNote.Kind.INFO, "desligado"))
    }

    @Test
    fun numericXmlClarityAndSpeaker() {
        // XHiFi (2), ganho índice 3 = 150 (8 dB), otimização de alto-falante ligada.
        val xml = numericXml("<int name=\"65579\" value=\"2\"/><int name=\"65580\" value=\"3\"/><boolean name=\"65603\" value=\"true\"/>")
            .replace("<boolean name=\"65578\" value=\"false\"/>", "<boolean name=\"65578\" value=\"true\"/>")
        val p = ok(PresetFile.read("c.xml", xml.toByteArray()))
        val s = p.settings
        assertTrue(s.clarity.enabled)
        assertEquals(ClarityMode.PRESENCE, s.clarity.mode)
        assertEquals(8f, s.clarity.gainDb, 0.05f)
        assertTrue(s.speaker.enabled)
        assertTrue(s.speaker.onlySpeaker)
        assertTrue(p.has(ImportNote.Kind.APPROX, "XHiFi"))
        assertFalse(p.notes.any { it.kind == ImportNote.Kind.IGNORED && it.text.contains("alto-falante") })
    }

    @Test
    fun legacyClarityRawGain() {
        val xml = legacyXml.replace(
            "<boolean name=\"viper4android.headphonefx.cure.enable\"",
            "<string name=\"viper4android.headphonefx.fidelity.clarity.mode\">1</string>" +
                "<string name=\"viper4android.headphonefx.fidelity.clarity.gain\">300</string>" +
                "<boolean name=\"viper4android.headphonefx.cure.enable\"",
        )
        val s = ok(PresetFile.read("x.xml", xml.toByteArray())).settings
        assertEquals(ClarityMode.BRIGHT, s.clarity.mode)
        assertEquals(12f, s.clarity.gainDb, 0.05f)
    }

    @Test
    fun groupedJson() {
        val json = """
            {
              "schemaVersion": 2,
              "masterEnable": true,
              "masterLimiter": { "threshold": 100, "outputVolume": 100, "channelPan": 0 },
              "lufs": { "enable": true, "target": 140, "maxGain": 60, "speed": 1 },
              "equalizer": { "enable": true, "bandCount": 15,
                "bands": [6,5,4,3,2,1,0,0,0,0,0,1,2,3,4], "presetId": null },
              "convolver": { "enable": true, "kernelFile": "Studer.irs", "crossChannel": 0 },
              "fieldSurround": { "enable": true, "widening": 4, "midImage": 6, "depth": 0 },
              "bass": { "enable": false, "mode": 0, "frequency": 78, "gain": 250 },
              "cure": { "enable": true, "crossfeedPreset": 0 }
            }
        """.trimIndent()
        val p = ok(PresetFile.read("Adi-headset.json", json.toByteArray()))
        assertEquals("Adi-headset", p.name)
        val s = p.settings
        assertTrue(s.at(60.0) > 3f && s.at(14000.0) > 2f) // forma de V
        assertEquals(GraphicLayout.BANDS_15, s.graphic.layout)
        assertTrue(s.leveler.enabled)
        assertEquals(-14f, s.leveler.targetDb, 0.01f)
        assertEquals(6f, s.leveler.maxGainDb, 0.01f)
        assertEquals(LevelerWindow.SONGS, s.leveler.window)
        assertTrue(s.crossfeed.enabled)
        assertEquals(9.5f, s.crossfeed.feedDb) // leve = Jan Meier
        assertFalse(s.bass.enabled)
        assertFalse(s.convolver.enabled)
        assertTrue(p.has(ImportNote.Kind.APPROX, "Studer.irs"))
        // Field Surround (alargamento 4 de 8) vira a imagem estéreo.
        assertTrue(p.has(ImportNote.Kind.APPROX, "Field Surround"))
        assertTrue(s.stereoImage.enabled)
        assertEquals(150f, s.stereoImage.midWidth)
        assertEquals(150f, s.stereoImage.highWidth)
    }

    @Test
    fun newViperEffectsGroupedJson() {
        // Esquema 2: valores crus (larguras e intensidades em %, Q x 100, dB x 10).
        val json = """
            {
              "schemaVersion": 2,
              "masterEnable": true,
              "stereoImager": { "enable": true, "lowWidth": 0, "midWidth": 130, "highWidth": 160,
                "lowCrossover": 150, "highCrossover": 5000 },
              "fieldSurround": { "enable": true, "widening": 8, "midImage": 5, "depth": 0 },
              "psychoacousticBass": { "enable": true, "cutoff": 120, "intensity": 70, "harmonicOrder": 4, "originalLevel": 40 },
              "dynamicEq": { "enable": true, "bandCount": 2, "freqs": [60, 7000, 400], "qs": [100, 250, 150],
                "gains": [-60, -45, 0], "thresholds": [-200, -350, -200], "attacks": [10, 2, 10],
                "releases": [100, 60, 100], "filterTypes": [1, 0, 0] }
            }
        """.trimIndent()
        val p = ok(PresetFile.read("novo.json", json.toByteArray()))
        val s = p.settings
        assertEquals(StereoImageSettings(true, 0f, 130f, 160f, 150f, 5000f), s.stereoImage)
        assertTrue(p.has(ImportNote.Kind.APPROX, "Stereo Imager"))
        assertTrue(p.has(ImportNote.Kind.IGNORED, "Field Surround"))
        assertEquals(PsychoBassSettings(true, 120f, 0.7f, 4, 0.4f), s.psychoBass)
        val d = s.dynamicEq
        assertTrue(d.enabled)
        assertEquals(2, d.bands.size)
        assertEquals(DynamicBandType.LOW_SHELF, d.bands[0].type)
        assertEquals(60f, d.bands[0].frequencyHz)
        assertEquals(-6f, d.bands[0].rangeDb)
        assertEquals(-20f, d.bands[0].thresholdDb)
        assertEquals(DynamicBandType.PEAK, d.bands[1].type)
        assertEquals(2.5f, d.bands[1].q, 1e-4f)
        assertEquals(-4.5f, d.bands[1].rangeDb)
        assertEquals(-35f, d.bands[1].thresholdDb)
        assertEquals(2f, d.bands[1].attackMs)
        assertEquals(60f, d.bands[1].releaseMs)
        assertFalse(p.notes.any { it.kind == ImportNote.Kind.IGNORED && (it.text.contains("EQ dinâmico") || it.text.contains("psicoac")) })

        // Esquema 2.1: valores reais.
        val json21 = """
            {
              "schemaVersion": 2.1,
              "stereoImager": { "enable": true, "lowWidth": 0.5, "midWidth": 1.2, "highWidth": 1.4, "lowCrossover": 200, "highCrossover": 4000 },
              "psychoacousticBass": { "enable": true, "cutoff": 80, "intensity": 0.5, "harmonicOrder": 3, "originalLevel": 1.0 },
              "dynamicEq": { "enable": true, "bandCount": 1, "freqs": [3000], "qs": [1.5], "gains": [-3.5],
                "thresholds": [-28.0], "attacks": [5], "releases": [120], "filterTypes": [0] }
            }
        """.trimIndent()
        val q = ok(PresetFile.read("novo21.json", json21.toByteArray())).settings
        assertEquals(StereoImageSettings(true, 50f, 120f, 140f, 200f, 4000f), q.stereoImage)
        assertEquals(PsychoBassSettings(true, 80f, 0.5f, 3, 1f), q.psychoBass)
        assertEquals(1.5f, q.dynamicEq.bands.single().q, 1e-4f)
        assertEquals(-3.5f, q.dynamicEq.bands.single().rangeDb)
        assertEquals(-28f, q.dynamicEq.bands.single().thresholdDb)
    }

    @Test
    fun newViperEffectsFlatJson() {
        val json = """
            {"masterEnabled": true,
             "stereoImgEnabled": true, "stereoImgLowWidth": 20, "stereoImgMidWidth": 110, "stereoImgHighWidth": 120,
             "stereoImgLowCrossover": 250, "stereoImgHighCrossover": 3000,
             "psychoBassEnabled": true, "psychoBassCutoff": 100, "psychoBassIntensity": 30,
             "psychoBassHarmonicOrder": 2, "psychoBassOriginalLevel": 100,
             "dynamicEqEnabled": true, "dynamicEqBandCount": 3, "dynamicEqFreqs": "60;150;400",
             "dynamicEqQs": "100;100;150", "dynamicEqGains": "-30;0;20", "dynamicEqThresholds": "-200;-900;-150",
             "dynamicEqAttacks": "10;10;10", "dynamicEqReleases": "100;100;100", "dynamicEqFilterTypes": "1;0;2"}
        """.trimIndent()
        val p = ok(PresetFile.read("plano.json", json.toByteArray()))
        val s = p.settings
        assertEquals(StereoImageSettings(true, 20f, 110f, 120f, 250f, 3000f), s.stereoImage)
        assertEquals(PsychoBassSettings(true, 100f, 0.3f, 2, 1f), s.psychoBass)
        val b = s.dynamicEq.bands
        assertEquals(3, b.size)
        assertEquals(listOf(DynamicBandType.LOW_SHELF, DynamicBandType.PEAK, DynamicBandType.HIGH_SHELF), b.map { it.type })
        assertEquals(listOf(-3f, 0f, 2f), b.map { it.rangeDb })
        // -90 dB do Viper vira -60 (o mínimo daqui), com aviso.
        assertEquals(listOf(-20f, -60f, -15f), b.map { it.thresholdDb })
        assertTrue(p.has(ImportNote.Kind.APPROX, "-60"))
    }

    @Test
    fun fieldSurroundFromXml() {
        val xml27 = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <boolean name="36868" value="true" />
                <boolean name="65553" value="true" />
                <int name="65554;65556" value="2" />
                <boolean name="65551" value="false" />
                <string name="65552">0;0;0;0;0;0;0;0;0;0;</string>
            </map>
        """.trimIndent()
        val p = ok(PresetFile.read("fs.xml", xml27.toByteArray()))
        assertTrue(p.settings.stereoImage.enabled)
        assertEquals(125f, p.settings.stereoImage.midWidth)
        assertTrue(p.has(ImportNote.Kind.APPROX, "alargamento 2"))
    }

    @Test
    fun convolverTurnsOnWhenTheIrsIsInTheApp() {
        // O arquivo está no app com outra caixa: liga mesmo assim, com o nome de lá.
        val p = ok(PresetFile.read("Grave forte.xml", legacyXml.toByteArray(), listOf("studio.IRS", "Outra.wav")))
        val c = p.settings.convolver
        assertTrue(c.enabled)
        assertEquals("studio.IRS", c.irName)
        assertTrue(p.has(ImportNote.Kind.OK, "Convolver ligado com \"studio.IRS\""))
        assertFalse(p.notes.any { it.kind == ImportNote.Kind.IGNORED && it.text.contains("Convolver") })

        // Viper 2.7 (ids numéricos): kernel em "65540;65541;65542", cross-channel em 65543.
        val xml27 = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <boolean name="36868" value="true" />
                <boolean name="65538" value="true" />
                <string name="65540;65541;65542">/storage/emulated/0/Android/data/com.pittvandewitt.viperfx/files/Kernel/Sala grande.wav</string>
                <string name="65543">40</string>
                <boolean name="65551" value="false" />
                <string name="65552">0;0;0;0;0;0;0;0;0;0;</string>
            </map>
        """.trimIndent()
        val q = ok(PresetFile.read("sala.xml", xml27.toByteArray(), listOf("Sala grande.irs")))
        assertTrue(q.settings.convolver.enabled)
        assertEquals("Sala grande.irs", q.settings.convolver.irName) // mesma base, outra extensão
        assertEquals(0.4f, q.settings.convolver.crossChannel, 1e-4f)
        assertTrue(q.has(ImportNote.Kind.OK, "cross-channel 40%"))
    }

    @Test
    fun flatJsonSpeaker() {
        val json = """{"spkMasterEnabled":true,"spkEqEnabled":true,"spkEqBands":"0;0;0;0;0;0;0;0;4;6.5;",
            "spkBassEnabled":true,"spkBassGain":100,"spkBassFrequency":200,"speakerOptEnabled":true}"""
        val p = ok(PresetFile.read("cel.json", json.toByteArray()))
        assertTrue(p.has(ImportNote.Kind.INFO, "alto-falante"))
        assertTrue(p.settings.at(14000.0) > 4f)
        assertEquals(200f, p.settings.bass.frequencyHz)
        assertTrue(p.settings.speaker.enabled)
        assertTrue(p.has(ImportNote.Kind.APPROX, "Otimização de alto-falante"))
    }

    @Test
    fun prfProfile() {
        val prf = """
            # ViPER4Android profile
            viper4android.headphonefx.fireq.enable=boolean=true
            viper4android.headphonefx.fireq.custom=string=0.0;0.0;0.0;0.0;0.0;0.0;0.0;0.0;4.0;6.5;
            viper4android.headphonefx.fidelity.bass.enable=boolean=false
        """.trimIndent()
        val p = ok(PresetFile.read("agudos.prf", prf.toByteArray()))
        assertEquals("agudos", p.name)
        assertTrue(p.settings.at(14000.0) > 4f)
    }

    @Test
    fun profileFolderFileGetsFriendlyName() {
        val p = ok(PresetFile.read("com.vipercn.viper4android_v2.headset.xml", legacyXml.toByteArray()))
        assertEquals("Viper (fone)", p.name)
    }

    @Test
    fun flatEqTurnedOffStaysFlat() {
        val xml = legacyXml.replace(
            "<boolean name=\"viper4android.headphonefx.fireq.enable\" value=\"true\" />",
            "<boolean name=\"viper4android.headphonefx.fireq.enable\" value=\"false\" />",
        )
        val p = ok(PresetFile.read("x.xml", xml.toByteArray()))
        assertTrue(p.settings.graphic.isFlat)
        assertTrue(p.has(ImportNote.Kind.INFO, "EQ estava desligado"))
    }

    @Test
    fun unknownFilesFailWithMessage() {
        assertTrue(PresetFile.read("a.xml", "<root><x/></root>".toByteArray()) is FileImport.Failed)
        assertTrue(PresetFile.read("a.json", "{\"foo\":1}".toByteArray()) is FileImport.Failed)
        assertTrue(PresetFile.read("a.json", "{quebrado".toByteArray()) is FileImport.Failed)
        assertTrue(PresetFile.read("a.txt", "oi".toByteArray()) is FileImport.Failed)
        val irs = PresetFile.read("Studio.irs", ByteArray(10)) as FileImport.Failed
        assertTrue(irs.message.contains("convolver"))
    }

    @Test
    fun xmlWithDoctypeIsRejected() {
        val evil = """<?xml version="1.0"?><!DOCTYPE map [<!ENTITY x SYSTEM "file:///etc/passwd">]>
            <map><string name="viper4android.headphonefx.fireq.custom">&x;</string></map>"""
        assertTrue(PresetFile.read("evil.xml", evil.toByteArray()) is FileImport.Failed)
    }

    @Test
    fun viper31BandsKeepsTheCurve() {
        // Curva íngreme de 31 bandas: com 5 bandas dava 2 a 3 dB de erro.
        val gains = listOf(
            8, 8, 7, 6, 4, 2, 0, -2, -3, -3, -2, 0, 0, 0, 0, 0, 1, 2, 3, 3, 2, 0, -2, -4, -2, 0, 2, 4, 5, 6, 6,
        ).joinToString(";") { "$it.0" }
        val prf = """
            viper4android.headphonefx.fireq.enable=boolean=true
            viper4android.headphonefx.fireq.custom=string=$gains;
        """.trimIndent()
        val p = ok(PresetFile.read("31.prf", prf.toByteArray()))
        assertEquals(GraphicLayout.BANDS_31, p.settings.graphic.layout)
        val note = p.notes.first { it.text.contains("31 bandas") }
        assertEquals("nota: ${note.text}", ImportNote.Kind.OK, note.kind)
    }

    @Test
    fun headphoneSurroundBecomesSurround() {
        // 2.5: vhs.enable + vhs.qual (0 a 4).
        val legacy = legacyXml.replace(
            "</map>",
            "<boolean name=\"viper4android.headphonefx.vhs.enable\" value=\"true\" />\n" +
                "<string name=\"viper4android.headphonefx.vhs.qual\">4</string>\n</map>",
        )
        val a = ok(PresetFile.read("a.xml", legacy.toByteArray()))
        assertTrue(a.settings.surround.enabled)
        assertEquals(SurroundSource.SIMPLE, a.settings.surround.source)
        assertEquals(SurroundSettings.Intensity.STRONG, a.settings.surround.intensity())
        assertTrue(a.has(ImportNote.Kind.APPROX, "Headphone Surround+ (nível 5)"))
        assertFalse(a.notes.any { it.kind == ImportNote.Kind.IGNORED && it.text.contains("Headphone Surround") })

        // 2.7: 65544 liga, 65545 é o nível.
        val b = ok(PresetFile.read("b.xml", numericXml("""<boolean name="65544" value="true"/><int name="65545" value="0"/>""").toByteArray()))
        assertTrue(b.settings.surround.enabled)
        assertEquals(SurroundSettings.Intensity.LIGHT, b.settings.surround.intensity())

        // JSON agrupado e plano.
        val c = ok(PresetFile.read("c.json", """{"schemaVersion":2,"headphoneSurround":{"enable":true,"quality":2}}""".toByteArray()))
        assertEquals(SurroundSettings.Intensity.MEDIUM, c.settings.surround.intensity())
        assertTrue(c.settings.surround.enabled)
        val d = ok(PresetFile.read("d.json", """{"masterEnabled":true,"vheEnabled":true,"vheQuality":3}""".toByteArray()))
        assertEquals(SurroundSettings.Intensity.STRONG, d.settings.surround.intensity())

        // Desligado no Viper: fica desligado.
        val e = ok(PresetFile.read("e.json", """{"masterEnabled":true,"vheEnabled":false,"vheQuality":3}""".toByteArray()))
        assertFalse(e.settings.surround.enabled)
    }

    @Test
    fun viperPackLegacy() {
        // 2.5: tube, vse e reverb (tudo em %; som original 50 = sem mudança).
        val legacy = legacyXml.replace(
            "<boolean name=\"viper4android.headphonefx.reverb.enable\" value=\"false\" />",
            "<boolean name=\"viper4android.headphonefx.reverb.enable\" value=\"true\" />",
        ).replace(
            "</map>",
            """<boolean name="viper4android.headphonefx.tube.enable" value="true" />
               <boolean name="viper4android.headphonefx.vse.enable" value="true" />
               <string name="viper4android.headphonefx.vse.ref_bark">7600</string>
               <string name="viper4android.headphonefx.vse.bark_cons">10</string>
               <string name="viper4android.headphonefx.reverb.roomsize">70</string>
               <string name="viper4android.headphonefx.reverb.roomwidth">80</string>
               <string name="viper4android.headphonefx.reverb.damp">30</string>
               <string name="viper4android.headphonefx.reverb.wet">25</string>
               <string name="viper4android.headphonefx.reverb.dry">50</string>
               </map>""",
        )
        val p = ok(PresetFile.read("pack.xml", legacy.toByteArray()))
        val s = p.settings
        assertEquals(TubeSettings.VIPER_CLASSIC.copy(enabled = true), s.tube)
        assertEquals("Clássico do Viper", s.tube.preset()?.label)
        assertTrue(p.has(ImportNote.Kind.OK, "Tube Simulator"))
        // Igual ao pronto "Padrão do Viper" da extensão.
        assertTrue(s.spectrumExtension.enabled)
        assertFalse(s.spectrumExtension.autoStart)
        assertEquals("Padrão do Viper", s.spectrumExtension.preset()?.label)
        assertTrue(p.has(ImportNote.Kind.APPROX, "7,6 kHz"))
        val r = s.reverb
        assertTrue(r.enabled)
        assertEquals(0.7f, r.roomSize)
        assertEquals(0.8f, r.width)
        assertEquals(0.3f, r.damping)
        assertEquals(0.25f, r.amount)
        assertEquals(1f, r.dry)
        assertEquals(0f, r.preDelayMs)
        assertTrue(p.has(ImportNote.Kind.APPROX, "Reverberação"))
        // Nada disso aparece mais como ignorado.
        assertFalse(p.notes.any { it.kind == ImportNote.Kind.IGNORED && (it.text.contains("Tube") || it.text.contains("Spectrum") || it.text.contains("Reverb")) })
    }

    @Test
    fun viperPackNumericXml() {
        // 2.7: FET em % (limiar 70 = -18 dB, razão 75 = 4:1, ataque e liberação automáticos).
        val extra = """<boolean name="65583" value="true"/>
            <boolean name="65610" value="true"/><int name="65611" value="70"/><int name="65612" value="75"/>
            <int name="65613" value="0"/><boolean name="65614" value="true"/><int name="65615" value="0"/>
            <boolean name="65616" value="true"/><int name="65617" value="20"/><boolean name="65618" value="true"/>
            <int name="65619" value="50"/><boolean name="65620" value="false"/><boolean name="65626" value="true"/>
            <boolean name="65597" value="true"/><int name="65560" value="100"/><int name="65563" value="200"/>
            <boolean name="65548" value="true"/><int name="65549" value="25000"/><int name="65550" value="40"/>"""
        val p = ok(PresetFile.read("fet.xml", numericXml(extra).toByteArray()))
        val s = p.settings
        assertTrue(s.tube.enabled)
        val f = s.fetCompressor
        assertTrue(f.enabled)
        assertEquals(-18f, f.thresholdDb, 0.05f)
        assertEquals(4f, f.ratio)
        assertTrue(f.autoAttack)
        assertFalse(f.autoRelease)
        // 50% na escala log de 20 a 1500 ms = raiz(20 x 1500) ~ 173 ms.
        assertEquals(173f, f.releaseMs, 1f)
        assertTrue(f.noClip)
        assertTrue(p.has(ImportNote.Kind.APPROX, "Compressor FET"))
        // Id antigo da reverb (65597) e valores fora da faixa ficam no limite.
        assertTrue(s.reverb.enabled)
        assertEquals(1f, s.reverb.roomSize)
        assertEquals(1f, s.reverb.amount)
        assertEquals(16000f, s.spectrumExtension.startHz)
        assertEquals(0.4f, s.spectrumExtension.intensity)
        assertTrue(p.has(ImportNote.Kind.APPROX, "no Viper era 25000 Hz"))
        assertFalse(p.notes.any { it.kind == ImportNote.Kind.IGNORED && it.text.contains("FET") })
    }

    @Test
    fun viperPackJson() {
        // Agrupado, esquema 2.1: FET em unidades reais, reverb de 0 a 1.
        val grouped = """
            {"schemaVersion": 2.1,
             "fetCompressor": {"enable": true, "threshold": -30, "ratio": 10, "knee": 6, "autoKnee": false,
               "gain": 3, "autoGain": false, "attack": 2, "autoAttack": false, "release": 300, "autoRelease": false, "noClip": false},
             "reverb": {"enable": true, "roomSize": 0.4, "width": 0.5, "dampening": 0.6, "wet": 0.1, "dry": 0.5},
             "tubeSimulator": {"enable": true},
             "spectrumExtension": {"enable": false}}
        """.trimIndent()
        val g = ok(PresetFile.read("g.json", grouped.toByteArray())).settings
        val f = g.fetCompressor
        assertEquals(-30f, f.thresholdDb)
        assertEquals(8f, f.ratio) // 10:1 vai para o botão mais perto
        assertEquals(6f, f.kneeDb)
        assertFalse(f.autoKnee)
        assertEquals(3f, f.makeupDb)
        assertEquals(2f, f.attackMs)
        assertEquals(300f, f.releaseMs)
        assertFalse(f.noClip)
        assertEquals(0.4f, g.reverb.roomSize)
        assertEquals(0.1f, g.reverb.amount)
        assertEquals(1f, g.reverb.dry)
        assertTrue(g.tube.enabled)
        assertFalse(g.spectrumExtension.enabled)

        // Plano.
        val flat = """{"masterEnabled": true, "fetEnabled": true, "fetThreshold": 100, "fetRatio": 100,
            "reverbEnabled": true, "reverbRoomSize": 50, "reverbWet": 33, "vseEnabled": true, "vseStrength": 60,
            "tubeSimulatorEnabled": true}"""
        val q = ok(PresetFile.read("f.json", flat.toByteArray()))
        assertEquals(0f, q.settings.fetCompressor.thresholdDb)
        assertEquals(20f, q.settings.fetCompressor.ratio)
        assertEquals(0.5f, q.settings.reverb.roomSize)
        assertEquals(0.33f, q.settings.reverb.amount)
        assertEquals(7600f, q.settings.spectrumExtension.startHz)
        assertEquals(0.6f, q.settings.spectrumExtension.intensity)
        assertTrue(q.settings.tube.enabled)
        assertFalse(q.notes.any { it.kind == ImportNote.Kind.IGNORED })
    }
}
