package cz.hodinky.odjezdy

import cz.hodinky.odjezdy.TestData.ms
import cz.hodinky.odjezdy.TestData.resource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsingTest {

    @Test fun golemio_tabule() {
        val b = GolemioClient.parseBoard(resource("golemio_praha_hln.json"))
        assertEquals(3, b.departures.size)
        val t = b.departures[0]
        assertEquals("S9", t.line)
        assertEquals(2, t.routeType)
        assertEquals("Benešov u Prahy", t.headsign)
        assertEquals("5", t.platform)
        assertEquals(4, t.delayMin)
        assertTrue(t.delayKnown)
        assertEquals(ms(16, 51), t.scheduledMs)
        assertEquals(ms(16, 55), t.timeMs)
        assertEquals("Os 2555", t.tripName)
        assertEquals("1309_2555_241214", t.tripId)
        // Vlak bez polohy: zpoždění neznámé, kolej zatím není.
        assertNull(b.departures[1].delayMin)
        assertFalse(b.departures[1].delayKnown)
        assertNull(b.departures[1].platform)
        assertTrue(b.departures[2].canceled)
        assertEquals(listOf("Výluka na lince S9"), b.infotexts)
        // Z této tabule se pro odpolední hlídání vybere právě Os 2555.
        assertEquals(t, CommuteFormatter.pick(TestData.afternoon, ms(16, 51), b.departures))
    }

    @Test fun pid_mimoradnosti() {
        val all = PidAlerts.parse(resource("pid_rss.xml").byteInputStream())
        assertEquals(3, all.size)
        assertEquals(listOf("S9", "R49"), all[0].lines)
        val now = ms(12, 0)
        assertEquals(
            listOf("Na S9: Porucha zabezpečovacího zařízení mezi Strančicemi a Mirošovicemi"),
            PidAlerts.filterFor(all, listOf("S9"), now),
        )
        // Po skončení platnosti (16:00) už nic.
        assertTrue(PidAlerts.filterFor(all, listOf("S9"), ms(16, 30)).isEmpty())
        assertEquals(1, PidAlerts.filterFor(all, listOf("22"), now).size)
    }
}
