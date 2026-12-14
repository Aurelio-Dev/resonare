package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.EqBand
import dev.aurelio.resonare.audio.EqCurve
import dev.aurelio.resonare.audio.EqSettings
import dev.aurelio.resonare.audio.GraphicEq
import dev.aurelio.resonare.audio.GraphicLayout
import dev.aurelio.resonare.audio.HeadphoneCorrection
import dev.aurelio.resonare.audio.HearingProfile
import dev.aurelio.resonare.audio.HearingProfile.Ear
import dev.aurelio.resonare.audio.HearingTest
import dev.aurelio.resonare.audio.ParametricBand
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class HearingProfileTest {

    private val freqs = HearingProfile.FREQS
    private val ref = HearingProfile.REFERENCE_DB

    /** Limiares de quem ouve igual à curva normal, num volume qualquer. */
    private fun normal(offset: Float = -70f) = ref.map { it + offset }

    private fun profile(left: List<Float?>, right: List<Float?>, intensity: Float = 0.5f) =
        HearingProfile(intensity = intensity, measuredAt = 1L, deviceName = "Fone", left = left, right = right)

    @Test
    fun normalHearingGivesFlatCurve() {
        val same = profile(normal(), normal())
        assertTrue(same.bands().isEmpty())
        assertEquals(0f, same.preampDb(), 0.01f)
        // Com ouvidos iguais: nada. O direito "ouvindo 5 dB pior" em tudo ganha +2,5 dB (metade) por igual.
        val p = profile(normal(), normal(-65f))
        assertTrue(p.earBands(Ear.LEFT).isEmpty())
        p.targetGainsDb(Ear.RIGHT).forEach { assertEquals(2.5f, it, 0.01f) }
        val rb = p.earBands(Ear.RIGHT)
        listOf(300.0, 1000.0, 5000.0).forEach { assertEquals(2.5, EqCurve.totalDb(rb, it), 0.6) }
    }

    @Test
    fun highFrequencyLossInOneEarBoostsOnlyThatEar() {
        val left = normal().toMutableList<Float?>()
        val i4 = freqs.indexOf(4000.0)
        val i6 = freqs.indexOf(6000.0)
        val i8 = freqs.indexOf(8000.0)
        left[i4] = left[i4]!! + 20f
        left[i6] = left[i6]!! + 30f
        left[i8] = left[i8]!! + 30f
        val p = profile(left, normal())

        val loss = p.lossDb(Ear.LEFT)
        assertEquals(20f, loss[i4]!!, 0.01f)
        assertEquals(0f, loss[0]!!, 0.01f)
        assertTrue(p.earBands(Ear.RIGHT).isEmpty())
        val lb = p.earBands(Ear.LEFT)
        assertTrue(lb.isNotEmpty() && lb.all { it.channelMask == EqBand.LEFT })

        // A curva passa pelos pontos pedidos (metade da perda) com folga de 1 dB.
        val target = p.targetGainsDb(Ear.LEFT)
        freqs.forEachIndexed { i, f -> assertEquals("em $f Hz", target[i].toDouble(), EqCurve.totalDb(lb, f), 1.0) }
        // E abaixa a pré-amplificação o bastante para não estourar.
        assertTrue(p.preampDb() <= -11.5f && p.preampDb() >= -13f)

        // No EqSettings: a direita não recebe os filtros da esquerda.
        val s = EqSettings(hearing = p)
        assertTrue(s.hasPerChannelBands())
        assertTrue(s.bandsForChannel(1).none { it.channelMask == EqBand.LEFT })
        assertEquals(lb, s.bandsForChannel(0).filter { it.channelMask != 0 })
        assertEquals(s.totalPreampDb(), p.preampDb(), 0.001f)
    }

    @Test
    fun intensityAndCapLimitTheBoost() {
        val left = normal().toMutableList<Float?>()
        left[freqs.indexOf(3000.0)] = left[freqs.indexOf(3000.0)]!! + 40f
        val full = profile(left, normal(), intensity = 1f)
        assertEquals(HearingProfile.MAX_GAIN_DB, full.targetGainsDb(Ear.LEFT).max(), 0.01f)
        val off = profile(left, normal(), intensity = 0f)
        assertTrue(off.bands().isEmpty())
        assertTrue(full.copy(enabled = false).bands().isEmpty())
        assertEquals(0f, full.copy(enabled = false).preampDb(), 0f)
    }

    @Test
    fun simulatedListenerIsMeasuredWithinFiveDb() {
        // Ouvinte que ouve tudo a partir do limiar verdadeiro.
        val truth = mapOf(
            Ear.LEFT to listOf(-60f, -68f, -72f, -70f, -66f, -55f, -50f, -45f),
            Ear.RIGHT to listOf(-62f, -70f, -73f, -71f, -70f, -68f, -60f, -58f),
        )
        val test = HearingTest(random = Random(1))
        var guard = 0
        while (!test.done && guard++ < 1000) {
            val t = test.current()!!
            test.answer(!t.silent && t.levelDb >= truth.getValue(t.ear)[t.freqIndex])
        }
        assertTrue(test.done)
        Ear.entries.forEach { ear ->
            test.thresholds(ear).forEachIndexed { i, v ->
                assertEquals("$ear ${freqs[i]} Hz", truth.getValue(ear)[i], v!!, 5f)
            }
            assertEquals(0f, test.retestDiffDb(ear)!!, 0.01f)
        }
        assertEquals(0, test.falseAlarms)
        assertTrue(test.catchTrials > 0)
        assertTrue(guard < 400) // uns 4 minutos, não 20
    }

    @Test
    fun neverLouderThanTheCapAndCountsFalseAlarms() {
        val test = HearingTest(random = Random(2))
        var maxLevel = -200f
        var guard = 0
        // Não ouve nada em 8 kHz no esquerdo; diz "Ouvi" em tudo o mais, inclusive nas pausas.
        while (!test.done && guard++ < 1000) {
            val t = test.current()!!
            maxLevel = maxOf(maxLevel, t.levelDb)
            val deaf = t.ear == Ear.LEFT && t.frequencyHz == 8000.0
            test.answer(!deaf)
        }
        assertTrue(maxLevel <= HearingTest.CAP_DB)
        assertTrue(test.done)
        assertEquals(listOf(freqs.indexOf(8000.0)), test.noResponse(Ear.LEFT))
        assertEquals(HearingTest.CAP_DB + HearingTest.STEP_UP_DB, test.thresholds(Ear.LEFT)[freqs.indexOf(8000.0)]!!, 0f)
        assertTrue(test.falseAlarms == test.catchTrials && test.catchTrials > 0)
        val p = profile(test.thresholds(Ear.LEFT), test.thresholds(Ear.RIGHT)).copy(falseAlarms = test.falseAlarms, catchTrials = test.catchTrials)
        assertTrue(p.unreliable)
    }

    @Test
    fun startsQuietAndRestartsWhenVolumeChanges() {
        val test = HearingTest(random = Random(3), catchChance = 0.0)
        assertEquals(HearingTest.START_DB, test.current()!!.levelDb, 0f)
        test.answer(true)
        test.answer(false)
        test.restartCurrent()
        assertEquals(HearingTest.START_DB, test.current()!!.levelDb, 0f)
    }

    @Test
    fun jsonRoundTripAndPresetsLeaveItOut() {
        val left = normal().toMutableList<Float?>().also { it[7] = null }
        val p = profile(left, normal(-66f), intensity = 0.7f).copy(enabled = false, withCorrection = true, falseAlarms = 1, catchTrials = 6)
        val s = EqSettings(graphic = GraphicEq(GraphicLayout.CLASSIC_5, listOf(3f, 0f, 0f, 0f, 2f)), hearing = p)
        val back = SettingsJson.fromJson(JSONObject(SettingsJson.toJson(s).toString()))
        assertEquals(s, back)
        assertFalse(SettingsJson.toJson(EqSettings()).has("hearing"))
        assertNull(Presets.forPreset(s).hearing)

        // Aplicar um preset mantém o perfil (e a correção) de quem está tocando.
        val corr = HeadphoneCorrection(name = "X", source = "Y", filters = listOf(ParametricBand(frequencyHz = 100f, gainDb = 3f)))
        val now = s.copy(correction = corr)
        val preset = UserPreset("id", "P", EqSettings(preampDb = -2f))
        val applied = Presets.apply(preset, now)
        assertEquals(p, applied.hearing)
        assertEquals(corr, applied.correction)
        assertEquals(-2f, applied.preampDb, 0f)
    }

    @Test
    fun speakerNeverUsesTheHearingProfile() {
        val left = normal().toMutableList<Float?>().also { it[5] = it[5]!! + 20f }
        val s = EqSettings(hearing = profile(left, normal()))
        assertTrue(s.forOutput(outputIsSpeaker = true).hearingBands().isEmpty())
        assertTrue(s.forOutput(outputIsSpeaker = false).hearingBands().isNotEmpty())
        assertTrue(s.forOutput(outputIsSpeaker = null).hearingBands().isNotEmpty())
    }

    @Test
    fun contentProfilesShareTheHearingProfile() {
        val p = profile(normal(), normal(-60f))
        val book = ContentProfiles.store(emptyMap(), ContentMode.MUSIC, EqSettings(hearing = p))
        val book2 = ContentProfiles.store(book + (ContentMode.VIDEO to EqSettings()), ContentMode.MUSIC, EqSettings(hearing = p))
        assertTrue(book2.values.all { it.hearing == p })
        val movie = ContentProfiles.soundFor(book2, ContentMode.VIDEO, EqSettings(hearing = null))
        assertNull(movie.hearing) // vale o da saída atual
    }
}
