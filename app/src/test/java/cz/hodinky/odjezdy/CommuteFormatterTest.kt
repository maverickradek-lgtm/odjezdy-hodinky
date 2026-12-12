package cz.hodinky.odjezdy

import cz.hodinky.odjezdy.TestData.afternoon
import cz.hodinky.odjezdy.TestData.ms
import cz.hodinky.odjezdy.TestData.train
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CommuteFormatterTest {
    private val target = ms(16, 51)

    @Test fun vybere_nejblizsi_k_planovanemu_casu() {
        val a = train(16, 21)
        val b = train(16, 51, delay = 12)
        val c = train(17, 21)
        assertSame(b, CommuteFormatter.pick(afternoon, target, listOf(a, c, b)))
    }

    @Test fun mimo_toleranci_nic() {
        assertNull(CommuteFormatter.pick(afternoon, target, listOf(train(16, 21), train(17, 21))))
        // Drobná změna jízdního řádu (16:53) se ještě najde.
        assertTrue(CommuteFormatter.pick(afternoon, target, listOf(train(16, 53))) != null)
    }

    @Test fun nevybere_vlak_do_Strancic() {
        assertNull(CommuteFormatter.pick(afternoon, target, listOf(train(16, 51, headsign = "Strančice"))))
    }

    private fun fmt(t: GolemioClient.Departure, now: Long = ms(16, 30)) =
        CommuteFormatter.format(afternoon, now, target, GolemioClient.Board(listOf(t), emptyList()), false)

    @Test fun titulek_se_zpozdenim_a_koleji() {
        assertEquals("S9 16:55 (+4) místo 16:51 · kol. 5", fmt(train(16, 51, delay = 4)).title)
        assertEquals("S9 16:51 včas · kol. 5", fmt(train(16, 51, delay = 0)).title)
    }

    @Test fun titulek_zruseny() {
        assertEquals("S9 16:51 ZRUŠEN", fmt(train(16, 51, canceled = true)).title)
    }

    @Test fun zruseny_s_nahradou() {
        val board = GolemioClient.Board(
            listOf(train(16, 51, canceled = true), train(17, 21, delay = 2, platform = "6"), train(17, 6, headsign = "Strančice")),
            emptyList(),
        )
        val r = CommuteFormatter.format(afternoon, ms(16, 30), target, board, false)
        assertEquals("S9 16:51 ZRUŠEN → jeď 17:23", r.title)
        assertTrue(r.body, r.body.contains("Místo něj: S9 17:21 (+2), kolej 6"))
    }

    @Test fun zruseny_bez_nahrady() {
        assertTrue(fmt(train(16, 51, canceled = true)).body.contains("hledej v záložce Spojení"))
    }

    @Test fun kdy_vyrazit() {
        val w = afternoon.copy(walkMin = 12)
        val t = train(16, 51, delay = 4) // odjezd 16:55 → vyrazit 16:43
        assertEquals("Vyraz v 16:43 (za 13 min)", CommuteFormatter.leaveText(w, t, ms(16, 30)))
        assertEquals("Vyraz teď", CommuteFormatter.leaveText(w, t, ms(16, 43)))
        assertEquals(
            "Pěšky (12 min) už to nestihneš – další S9 17:21",
            CommuteFormatter.leaveText(w, t, ms(16, 47), listOf(train(17, 21))),
        )
        assertNull(CommuteFormatter.leaveText(afternoon, t, ms(16, 30)))
        val r = CommuteFormatter.format(w, ms(16, 30), target, GolemioClient.Board(listOf(t), emptyList()), false)
        assertTrue(r.body, r.body.contains("Vyraz v 16:43"))
    }

    @Test fun titulek_odhad_ze_soupravy() {
        val t = train(16, 51, delay = null, platform = null).copy(
            timeMs = ms(16, 57), estimateNote = "Souprava Os 2548 přijede 16:50",
        )
        assertEquals("S9 ~16:57 (odhad +6) místo 16:51", fmt(t).title)
        assertTrue(fmt(t).body.contains("Souprava Os 2548"))
    }

    @Test fun hlidani_konci_po_odjezdu() {
        assertFalse(fmt(train(16, 51, delay = 4), now = ms(16, 56)).finished)
        assertTrue(fmt(train(16, 51, delay = 4), now = ms(16, 58)).finished)
    }

    @Test fun vlak_nenalezen() {
        val r = CommuteFormatter.format(afternoon, ms(16, 30), target, GolemioClient.Board(emptyList(), emptyList()), false)
        assertEquals("Vlak 16:51 nenalezen", r.title)
        assertFalse(r.finished)
    }
}
