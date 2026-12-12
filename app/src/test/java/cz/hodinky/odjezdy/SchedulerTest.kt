package cz.hodinky.odjezdy

import cz.hodinky.odjezdy.TestData.MONDAY
import cz.hodinky.odjezdy.TestData.afternoon
import cz.hodinky.odjezdy.TestData.at
import cz.hodinky.odjezdy.TestData.morning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SchedulerTest {
    private val both = listOf(morning, afternoon)

    @Test fun rano_pred_hlidanim() {
        val n = CommuteScheduler.nextOf(both, at(5, 0))!!
        assertEquals(morning.index, n.watch.index)
        assertEquals(at(5, 55), n.startAt)
    }

    @Test fun po_rannim_odpoledne() {
        val n = CommuteScheduler.nextOf(both, at(7, 0))!!
        assertEquals(afternoon.index, n.watch.index)
        assertEquals(at(16, 21), n.startAt)
    }

    @Test fun v_patek_vecer_az_pondeli() {
        val friday = MONDAY.minusDays(3)
        val n = CommuteScheduler.nextOf(both, at(18, 0, friday))!!
        assertEquals(at(5, 55), n.startAt)
    }

    @Test fun aktivni_hlidani() {
        assertEquals(listOf(morning), CommuteScheduler.activeOf(both, at(6, 10)))
        assertTrue(CommuteScheduler.activeOf(both, at(12, 0)).isEmpty())
        assertTrue(CommuteScheduler.activeOf(both, at(6, 10, MONDAY.plusDays(5))).isEmpty())
    }

    @Test fun vypnuty_spoj_se_neplanuje() {
        val n = CommuteScheduler.nextOf(listOf(morning.copy(enabled = false), afternoon), at(5, 0))!!
        assertEquals(afternoon.index, n.watch.index)
    }
}
