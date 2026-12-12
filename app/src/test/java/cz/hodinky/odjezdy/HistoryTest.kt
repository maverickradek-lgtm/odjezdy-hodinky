package cz.hodinky.odjezdy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class HistoryTest {
    private val d0 = LocalDate.of(2026, 12, 1)
    private fun ride(day: Long, delay: Int, canceled: Boolean = false) = History.Ride(d0.plusDays(day), delay, canceled, true)

    @Test fun statistika() {
        val rides = listOf(ride(0, 0), ride(1, 4), ride(2, 2), ride(3, 0, canceled = true), ride(4, -1))
        val s = History.stats(rides, d0)!!
        assertEquals(5, s.count)
        assertEquals(1, s.canceled)
        assertEquals(1.5, s.avgDelay, 0.001) // (0 + 4 + 2 + 0) / 4 – předjetí počítáme jako 0
        assertEquals(75, s.onTimePct)
        assertEquals(4, s.maxDelay)
        assertEquals(2, History.stats(rides, d0.plusDays(3))!!.count)
        assertNull(History.stats(rides, d0.plusDays(10)))
    }

    @Test fun jeden_zaznam_na_den() {
        val r = History.merge(listOf(ride(0, 3)), ride(0, 5))
        assertEquals(listOf(ride(0, 5)), r)
    }

    @Test fun kodovani() {
        val r = ride(2, 7, canceled = true)
        assertEquals(r, History.Ride.decode(r.encode()))
        assertNull(History.Ride.decode("nesmysl"))
    }
}
