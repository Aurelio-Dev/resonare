package dev.aurelio.resonare.settings

import dev.aurelio.resonare.audio.FilterType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

class AutoEqDbTest {

    private val small = AutoEqDb.parse(
        sequenceOf(
            "# AutoEq abc123 2025-07-20 4",
            "QCY HT10 AilyBuds Pro+ (ANC off)\tRegan Cipher\tin-ear\t-6.5\tLSC:105:6.7:0.7;PK:828:-3.1:0.24",
            "QCY T13\tRegan Cipher\tin-ear\t-5\tPK:100:2:1",
            "Samsung Galaxy Buds2 Pro\tRtings\tin-ear\t-4.2\tPK:200:-1:1;HSC:10000:3:0.7",
            "Sony WH-1000XM4\toratory1990\tover-ear\t-7\tPK:300:1:1",
            "linha quebrada",
        ),
    )

    @Test
    fun parsesHeaderAndLines() {
        assertEquals(4, small.entries.size)
        assertEquals("abc123", small.commit)
        assertEquals("2025-07-20", small.date)
        val f = AutoEqDb.filters(small.entries[0])
        assertEquals(FilterType.LOW_SHELF, f[0].type)
        assertEquals(828f, f[1].frequencyHz)
        val c = AutoEqDb.toCorrection(small.entries[0])
        assertEquals(-6.5f, c.preampDb)
        assertEquals("AutoEQ · medição Regan Cipher", c.source)
    }

    @Test
    fun searchIgnoresCaseSpacesAndPunctuation() {
        assertEquals("Sony WH-1000XM4", small.search("sony wh1000xm4").hits.first().entry.name)
        assertEquals("Samsung Galaxy Buds2 Pro", small.search("galaxy buds 2 pro").hits.first().entry.name)
        assertEquals("QCY HT10 AilyBuds Pro+ (ANC off)", small.search("Aily Buds").hits.first().entry.name)
    }

    @Test
    fun unknownModelFallsBackToSameBrand() {
        // O fone do Aurélio ("QCY AilyBuds Pro", sem o +) acha o Pro+ como parecido... ou exato,
        // porque todos os termos estão no nome.
        val r = small.search("QCY AilyBuds Pro")
        assertTrue(r.exact)
        assertEquals("QCY HT10 AilyBuds Pro+ (ANC off)", r.hits.first().entry.name)
        // Modelo que não existe: mostra os da mesma marca.
        val r2 = small.search("QCY T99")
        assertFalse(r2.exact)
        assertTrue(r2.hits.all { it.entry.name.startsWith("QCY") })
        // Nada a ver: vazio.
        assertTrue(small.search("xyzzy").hits.isEmpty())
        assertTrue(small.search("   ").hits.isEmpty())
    }

    @Test
    fun bundledDatabaseLoads() {
        // O banco de verdade, como vai no APK (o teste roda na pasta android/app).
        val file = File("src/main/assets/" + AutoEqDb.ASSET)
        val db = GZIPInputStream(file.inputStream()).bufferedReader().useLines { AutoEqDb.parse(it) }
        assertTrue(db.entries.size > 6000)
        assertTrue(db.commit.length == 40)
        db.entries.forEach { e ->
            val f = AutoEqDb.filters(e)
            assertTrue(e.name, f.isNotEmpty() && f.size <= 16)
        }
        val qcy = db.search("QCY AilyBuds Pro")
        assertTrue(qcy.hits.any { it.entry.name.contains("AilyBuds Pro+") })
        assertTrue(db.search("Sennheiser HD 600").hits.first().entry.name.startsWith("Sennheiser HD 600"))
    }
}
