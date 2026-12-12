package cz.hodinky.odjezdy

import cz.hodinky.odjezdy.TestData.MONDAY
import cz.hodinky.odjezdy.TestData.afternoon
import cz.hodinky.odjezdy.TestData.at
import cz.hodinky.odjezdy.TestData.morning
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DaysOffTest {
    private val both = listOf(morning, afternoon)

    @After fun reset() { DaysOff.pause = DaysOff.Pause() }

    @Test fun velikonoce() {
        assertEquals(LocalDate.of(2026, 4, 5), DaysOff.easterSunday(2026))
        assertEquals(LocalDate.of(2027, 3, 28), DaysOff.easterSunday(2027))
        assertEquals(LocalDate.of(2028, 4, 16), DaysOff.easterSunday(2028))
        assertEquals("Velký pátek", DaysOff.holiday(LocalDate.of(2027, 3, 26)))
        assertEquals("Velikonoční pondělí", DaysOff.holiday(LocalDate.of(2027, 3, 29)))
    }

    @Test fun pevne_svatky() {
        assertEquals("Štědrý den", DaysOff.holiday(LocalDate.of(2026, 12, 24)))
        assertEquals("Den boje za svobodu a demokracii", DaysOff.holiday(LocalDate.of(2026, 11, 17)))
        assertNull(DaysOff.holiday(LocalDate.of(2026, 12, 23)))
    }

    @Test fun vanoce_hlidani_az_v_pondeli_28_12() {
        // 23. 12. 2026 (středa) večer → 24., 25. svátek, 26.–27. víkend.
        val n = CommuteScheduler.nextOf(both, at(18, 0, LocalDate.of(2026, 12, 23)))!!
        assertEquals(at(5, 55, LocalDate.of(2026, 12, 28)), n.startAt)
        assertEquals("svátek – Štědrý den", CommuteScheduler.todayOffOf(both, at(6, 0, LocalDate.of(2026, 12, 24))))
    }

    @Test fun svatek_lze_hlidat() {
        val w = morning.copy(skipHolidays = false)
        assertTrue(w.isActiveDay(at(6, 0, LocalDate.of(2026, 12, 24))))
    }

    @Test fun preskocit_dnesek() {
        DaysOff.pause = DaysOff.Pause(skipDate = MONDAY)
        assertEquals("dnešek přeskočen", CommuteScheduler.todayOffOf(both, at(5, 0)))
        assertTrue(CommuteScheduler.activeOf(both, at(6, 10)).isEmpty())
        // Další den se hlídá zase samo.
        assertEquals(at(5, 55, MONDAY.plusDays(1)), CommuteScheduler.nextOf(both, at(5, 0))!!.startAt)
    }

    @Test fun dovolena_do_data() {
        DaysOff.pause = DaysOff.Pause(pauseUntil = MONDAY.plusDays(2)) // do středy včetně
        assertEquals(at(5, 55, MONDAY.plusDays(3)), CommuteScheduler.nextOf(both, at(5, 0))!!.startAt)
        assertEquals("pauza do 16. 12.", CommuteScheduler.todayOffOf(both, at(5, 0)))
    }

    @Test fun o_vikendu_neni_duvod() {
        assertNull(CommuteScheduler.todayOffOf(both, at(9, 0, MONDAY.plusDays(5))))
    }
}
