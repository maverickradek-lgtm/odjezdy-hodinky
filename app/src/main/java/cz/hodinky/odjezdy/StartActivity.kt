package cz.hodinky.odjezdy

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Neviditelná aktivita: spustí obnovování odjezdů a hned se zavře (používá ji dlaždice). */
class StartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        if (DepartureService.hasLocationPermission(this) && prefs.apiKey.isNotBlank()) {
            DepartureService.start(this)
        } else {
            // Chybí oprávnění nebo API klíč – otevřeme hlavní obrazovku.
            startActivity(Intent(this, MainActivity::class.java))
        }
        finish()
    }
}
