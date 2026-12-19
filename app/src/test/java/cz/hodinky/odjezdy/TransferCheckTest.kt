package cz.hodinky.odjezdy

import cz.hodinky.odjezdy.TestData.ms
import cz.hodinky.odjezdy.TestData.train
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class TransferCheckTest {
    // 1. úsek: S9 6:25 Mirošovice → Praha hl.n. (příjezd 7:05), přestup 5 min, 2. úsek: metro C 7:10.
    private val leg1 = TestData.morning.copy(nextWatch = 5, arrTime = LocalTime.of(7, 5), transferMin = 5)
    private val leg2 = CommuteWatch(5, true, "2. úsek", listOf("U142Z101"), LocalTime.of(7, 10), listOf("C"), "", "", 15, stopName = "Hlavní nádraží")

    @Test fun prijezd_a_navazujici_odjezd() {
        val arr = TransferCheck.arrivalMs(leg1, ms(6, 25))!!
        assertEquals(ms(7, 5), arr)
        assertEquals(ms(7, 10), TransferCheck.nextDepartureMs(leg2, arr))
    }

    @Test fun rezerva_na_prestup() {
        val arr = ms(7, 5)
        assertEquals(0, TransferCheck.marginMin(arr, 0, 5, ms(7, 10)))   // přesně stihne
        assertEquals(-6, TransferCheck.marginMin(arr, 6, 5, ms(7, 10)))  // +6 min → nestihne
        assertEquals(0, TransferCheck.marginMin(arr, -2, 5, ms(7, 10)))  // dřívější příjezd nepočítáme
    }

    @Test fun text_s_nahradou() {
        val (title, body) = TransferCheck.missText(leg1, leg2, ms(7, 5), 6, ms(7, 10), "C", train(7, 14, line = "C", platform = "1"))
        assertEquals("Přestup Hlavní nádraží asi nestihneš", title)
        assertTrue(body, body.startsWith("Přijedeš asi 7:11 (+6 min), na přestup potřebuješ 5 min, C odjíždí 7:10."))
        assertTrue(body, body.contains("Náhrada: C 7:14, kolej 1"))
    }

    @Test fun pres_pulnoc() {
        val late = TestData.morning.copy(time = LocalTime.of(23, 50), nextWatch = 5, arrTime = LocalTime.of(0, 20))
        assertEquals(ms(0, 20, TestData.MONDAY.plusDays(1)), TransferCheck.arrivalMs(late, ms(23, 50)))
    }
}
