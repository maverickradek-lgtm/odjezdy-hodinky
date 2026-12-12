package cz.hodinky.odjezdy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    private val values = mapOf<String, Any>(
        "api_key" to "TAJNY", "watch_ids" to "0,1,2", "w2_time" to "7:40", "w2_lead" to 25,
        "w2_enabled" to true, "reminder_min" to 12, "x_long" to 123L,
    )

    @Test fun zaloha_bez_klice() {
        val json = Backup.toJson(values, includeApiKey = false)
        assertFalse(json.contains("TAJNY"))
        val back = Backup.fromJson(json)
        assertEquals(values - "api_key", back)
    }

    @Test fun zaloha_s_klicem() {
        assertEquals(values, Backup.fromJson(Backup.toJson(values, includeApiKey = true)))
    }

    @Test fun cizi_soubor_odmitne() {
        val e = runCatching { Backup.fromJson("{\"neco\":1}") }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException)
        assertTrue(runCatching { Backup.fromJson("není json") }.isFailure)
    }
}
