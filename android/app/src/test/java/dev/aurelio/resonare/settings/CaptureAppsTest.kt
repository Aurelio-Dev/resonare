package dev.aurelio.resonare.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureAppsTest {

    private val label = mapOf("a.yt" to "YouTube", "a.sm" to "Samsung Music", "a.ff" to "Free Fire")
    private fun name(pkg: String) = label[pkg] ?: pkg

    @Test
    fun defaultProcessesEverything() {
        val c = CaptureApps()
        assertEquals(CaptureAppsMode.ALL, c.mode)
        assertTrue(c.processes("qualquer.app"))
        assertEquals("Todos", c.summary(::name))
        assertTrue(c.marked.isEmpty())
    }

    @Test
    fun onlyAndExceptKeepTheirOwnMarks() {
        var c = CaptureApps(mode = CaptureAppsMode.ONLY).toggle("a.yt").toggle("a.sm")
        assertTrue(c.processes("a.yt"))
        assertFalse(c.processes("a.ff"))
        assertEquals("Só 2 apps", c.summary(::name))
        c = c.copy(mode = CaptureAppsMode.EXCEPT).toggle("a.ff")
        assertTrue(c.processes("a.yt"))
        assertFalse(c.processes("a.ff"))
        assertEquals("Menos Free Fire", c.summary(::name))
        // Volta para Só estes: as marcas de antes continuam lá.
        c = c.copy(mode = CaptureAppsMode.ONLY)
        assertEquals(setOf("a.yt", "a.sm"), c.marked)
        assertEquals("Só Samsung Music", c.toggle("a.yt").summary(::name))
        assertEquals("Nenhum app", c.toggle("a.yt").toggle("a.sm").summary(::name))
    }

    @Test
    fun toggleDoesNothingInAll() {
        val c = CaptureApps().toggle("a.yt")
        assertEquals(CaptureApps(), c)
    }

    @Test
    fun jsonRoundTripAndBadInput() {
        val c = CaptureApps(CaptureAppsMode.EXCEPT, only = setOf("a.yt"), except = setOf("a.ff", "a.sm"))
        assertEquals(c, CaptureApps.fromJson(c.toJson()))
        assertEquals(CaptureApps(), CaptureApps.fromJson(null))
        assertEquals(CaptureApps(), CaptureApps.fromJson(org.json.JSONObject("""{"mode":"nada","only":[""]}""")))
    }

    @Test
    fun savedStateKeepsCaptureApps() {
        val s = SavedState(captureApps = CaptureApps(CaptureAppsMode.ONLY, only = setOf("a.yt")))
        val back = SavedState.fromJson(s.toJson())
        assertEquals(s.captureApps, back.captureApps)
    }
}
