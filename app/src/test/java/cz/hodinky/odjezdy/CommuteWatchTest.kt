package cz.hodinky.odjezdy

import cz.hodinky.odjezdy.TestData.MONDAY
import cz.hodinky.odjezdy.TestData.afternoon
import cz.hodinky.odjezdy.TestData.at
import cz.hodinky.odjezdy.TestData.morning
import cz.hodinky.odjezdy.TestData.train
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class CommuteWatchTest {

    @After fun reset() { CommuteWatch.via = null }

    @Test fun odpoledni_vlak_do_Benesova_projde() {
        assertTrue(afternoon.matches(train(16, 51, headsign = "Benešov u Prahy")))
    }

    @Test fun vlak_koncici_ve_Strancicich_se_vynecha() {
        assertFalse(afternoon.matches(train(16, 58, headsign = "Strančice")))
    }

    @Test fun jina_linka_se_vynecha() {
        assertFalse(afternoon.matches(train(16, 52, line = "R49")))
    }

    @Test fun bez_linky_jen_vlaky_s_linkou_i_autobus() {
        val any = afternoon.copy(lines = emptyList(), headsignExclude = "")
        assertTrue(any.matches(train(16, 51)))
        assertFalse(any.matches(train(16, 51, line = "125", routeType = 3)))
        val bus = afternoon.copy(lines = listOf("125"), headsignExclude = "")
        assertTrue(bus.matches(train(16, 51, line = "125", routeType = 3)))
    }

    @Test fun ranni_cil_Praha_podle_headsignu() {
        assertTrue(morning.matches(train(6, 25, headsign = "Praha hl.n.")))
        assertFalse(morning.matches(train(6, 25, headsign = "Benešov u Prahy")))
    }

    @Test fun jede_pres_podle_zastavek_spoje() {
        // Vlak končí v Milovicích, ale Prahou projíždí – rozhoduje kontrola zastávek z jízdního řádu.
        val t = train(6, 25, headsign = "Milovice")
        assertFalse(morning.matches(t))
        CommuteWatch.via = { _, word -> word == "Praha" }
        assertTrue(morning.matches(t))
    }

    @Test fun dny_v_tydnu() {
        assertTrue(morning.isActiveDay(at(6, 0)))
        assertFalse(morning.isActiveDay(at(6, 0, MONDAY.plusDays(5)))) // sobota
        val weekend = morning.copy(days = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY))
        assertTrue(weekend.isActiveDay(at(6, 0, MONDAY.plusDays(6))))
        assertEquals("Po–Pá", CommuteWatch.daysText(CommuteWatch.WORKDAYS))
        assertEquals("So–Ne", CommuteWatch.daysText(weekend.days))
        assertEquals("Po, St", CommuteWatch.daysText(setOf(DayOfWeek.WEDNESDAY, DayOfWeek.MONDAY)))
    }

    @Test fun cas_odjezdu() {
        assertEquals(CommuteWatch.parseTime("6:25"), morning.time)
        assertEquals(null, CommuteWatch.parseTime("25:99"))
    }
}
