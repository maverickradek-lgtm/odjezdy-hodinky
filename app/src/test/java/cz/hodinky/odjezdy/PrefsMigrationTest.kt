package cz.hodinky.odjezdy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import java.time.LocalTime
import org.junit.Test

class PrefsMigrationTest {

    @Test fun novy_uzivatel_dostane_jen_vypnuty_vzor() {
        val p = Prefs(FakePrefs())
        val w = p.watches()
        assertEquals(1, w.size)
        assertFalse(w[0].enabled)
        assertEquals("Vzor: ráno do práce", w[0].label)
    }

    @Test fun stary_uzivatel_s_vychozimi_vlaky_o_ne_neprijde() {
        // Instalace z doby, kdy se ranní/odpolední vlak bral z výchozích hodnot (nic o spojích uloženo).
        val p = Prefs(FakePrefs(mapOf("api_key" to "x", "theme" to "dark")))
        val w = p.watches()
        assertEquals(2, w.size)
        assertEquals(LocalTime.of(6, 25), w[0].time)
        assertEquals(listOf("U1863Z301"), w[0].stopIds)
        assertEquals(LocalTime.of(16, 51), w[1].time)
        assertEquals("Praha,Strančice", w[1].headsignExclude)
    }

    @Test fun ulozene_hodnoty_se_neprepisi() {
        val fp = FakePrefs(mapOf("api_key" to "x", "watch_ids" to "0,3", "w0_time" to "6:55", "w3_label" to "Do školy", "w3_stops" to "U1Z1"))
        val w = Prefs(fp).watches()
        assertEquals(listOf(0, 3), w.map { it.index })
        assertEquals(LocalTime.of(6, 55), w[0].time)
        assertEquals("Do školy", w[1].label)
        assertEquals(listOf("U1Z1"), w[1].stopIds)
        // Po převodu je vše uloženo natrvalo – další verze s jinými výchozími hodnotami nic nezmění.
        assertEquals("6:55", fp.data["w0_time"])
        assertEquals("S9", fp.data["w0_lines"])
    }

    @Test fun prevod_probehne_jen_jednou() {
        val fp = FakePrefs(mapOf("api_key" to "x"))
        Prefs(fp)
        Prefs(fp).deleteWatch(1)
        assertEquals(listOf(0), Prefs(fp).watchIds())
    }
}
