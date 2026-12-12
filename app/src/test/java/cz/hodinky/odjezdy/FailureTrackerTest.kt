package cz.hodinky.odjezdy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FailureTrackerTest {
    @Test fun varuje_jednou_po_trech_chybach() {
        val f = FailureTracker(3)
        assertFalse(f.onFailure())
        assertFalse(f.onFailure())
        assertTrue(f.onFailure())
        assertFalse(f.onFailure())
        assertEquals(4, f.streak)
    }

    @Test fun uspech_vynuluje() {
        val f = FailureTracker(3)
        f.onFailure(); f.onFailure()
        f.onSuccess()
        assertFalse(f.onFailure())
        assertFalse(f.onFailure())
        assertTrue(f.onFailure())
        f.onSuccess()
        f.onFailure(); f.onFailure()
        assertTrue("po obnovení a nových chybách znovu varuje", f.onFailure())
    }
}
