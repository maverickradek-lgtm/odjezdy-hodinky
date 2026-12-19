package cz.hodinky.odjezdy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchShareTest {
    @Test fun odkaz_tam_a_zpet() {
        val w = TestData.afternoon.copy(index = 7, walkMin = 8, enabled = false)
        val link = WatchShare.link(w)
        assertTrue(link.startsWith("odjezdy://watch?d="))
        val back = WatchShare.parse("Přidej si můj vlak: $link díky!")!!
        assertEquals(w.copy(index = 0, enabled = true), back)
    }

    @Test fun nesmysl_nic() {
        assertNull(WatchShare.parse("ahoj"))
        assertNull(WatchShare.parse("odjezdy://watch?d=@@@"))
        assertNull(WatchShare.parse("odjezdy://watch?d=YWhvag"))
        assertNull(WatchShare.parse(null))
    }
}
