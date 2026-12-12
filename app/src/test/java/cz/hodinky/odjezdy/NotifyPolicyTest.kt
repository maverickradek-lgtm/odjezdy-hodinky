package cz.hodinky.odjezdy

import cz.hodinky.odjezdy.TestData.ms
import cz.hodinky.odjezdy.TestData.train
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotifyPolicyTest {
    private val policy = NotifyPolicy()

    /** Stav po první zprávě v 16:21 (vlak zatím bez koleje, včas). */
    private fun started(t: GolemioClient.Departure = train(16, 51, platform = null)): NotifyPolicy.State {
        val s = NotifyPolicy.State()
        assertTrue("první zpráva na začátku hlídání", policy.decide(s, t, ms(16, 21)))
        return s
    }

    @Test fun beze_zmeny_mlci() {
        val s = started()
        for (m in 22..39) assertFalse("v 16:$m", policy.decide(s, train(16, 51, platform = null), ms(16, m)))
    }

    @Test fun pripomenuti_10_min_predem_jen_jednou() {
        val s = started()
        assertFalse(policy.decide(s, train(16, 51, platform = null), ms(16, 40)))
        assertTrue(policy.decide(s, train(16, 51, platform = null), ms(16, 41)))
        assertFalse(policy.decide(s, train(16, 51, platform = null), ms(16, 42)))
    }

    @Test fun kolej_poprve_a_zmena_koleje() {
        val s = started()
        assertTrue(policy.decide(s, train(16, 51, platform = "5"), ms(16, 25)))
        assertFalse(policy.decide(s, train(16, 51, platform = "5"), ms(16, 26)))
        assertTrue(policy.decide(s, train(16, 51, platform = "7"), ms(16, 27)))
    }

    @Test fun zpozdeni_od_3_min() {
        val s = started()
        assertFalse(policy.decide(s, train(16, 51, delay = 2, platform = null), ms(16, 25)))
        assertTrue(policy.decide(s, train(16, 51, delay = 3, platform = null), ms(16, 26)))
        assertFalse(policy.decide(s, train(16, 51, delay = 5, platform = null), ms(16, 27)))
        assertTrue(policy.decide(s, train(16, 51, delay = 6, platform = null), ms(16, 28)))
    }

    @Test fun zruseni() {
        val s = started()
        assertTrue(policy.decide(s, train(16, 51, platform = null, canceled = true), ms(16, 30)))
        assertFalse(policy.decide(s, train(16, 51, platform = null, canceled = true), ms(16, 31)))
    }

    @Test fun bez_hlaseni_zmen_jen_zacatek_a_pripomenuti() {
        val quiet = NotifyPolicy(reportChanges = false)
        val s = NotifyPolicy.State()
        assertTrue(quiet.decide(s, train(16, 51), ms(16, 21)))
        assertFalse(quiet.decide(s, train(16, 51, delay = 8, platform = "7"), ms(16, 25)))
        assertTrue(quiet.decide(s, train(16, 51, delay = 8, platform = "7"), ms(16, 50)))
    }

    @Test fun pripomenuti_podle_casu_odchodu() {
        val s = started()
        // Chůze 15 min: odchod 16:36, připomenutí od 16:26.
        assertFalse(policy.decide(s, train(16, 51, platform = null), ms(16, 25), walkMin = 15))
        assertTrue(policy.decide(s, train(16, 51, platform = null), ms(16, 26), walkMin = 15))
    }
}
