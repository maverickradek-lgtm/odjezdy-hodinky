package cz.hodinky.odjezdy

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import cz.hodinky.odjezdy.ui.C
import cz.hodinky.odjezdy.ui.HomeScreen
import cz.hodinky.odjezdy.ui.NearbyScreen
import cz.hodinky.odjezdy.ui.OdjezdyTheme
import cz.hodinky.odjezdy.ui.SearchScreen
import cz.hodinky.odjezdy.ui.SettingsScreen

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TAB = "tab"
        const val TAB_HOME = "home"
        const val TAB_SEARCH = "search"
        const val TAB_NEARBY = "nearby"
        const val TAB_SETTINGS = "settings"
    }

    private var tab by mutableStateOf(TAB_HOME)

    private data class TabItem(val id: String, val label: String, val icon: ImageVector)

    private val tabs = listOf(
        TabItem(TAB_HOME, "Můj vlak", Icons.Filled.Home),
        TabItem(TAB_SEARCH, "Spojení", Icons.Filled.Search),
        TabItem(TAB_NEARBY, "Okolí", Icons.Filled.LocationOn),
        TabItem(TAB_SETTINGS, "Nastavení", Icons.Filled.Settings),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        DepartureService.ensureChannels(this)
        intent?.getStringExtra(EXTRA_TAB)?.let { tab = it }

        setContent {
            OdjezdyTheme {
                Scaffold(
                    containerColor = C.Ground,
                    bottomBar = {
                        NavigationBar(containerColor = C.Card) {
                            tabs.forEach { t ->
                                NavigationBarItem(
                                    selected = tab == t.id,
                                    onClick = { tab = t.id },
                                    icon = { Icon(t.icon, contentDescription = null) },
                                    label = { Text(t.label) },
                                    colors = NavigationBarItemDefaults.colors(selectedIconColor = C.Primary, selectedTextColor = C.Primary),
                                )
                            }
                        }
                    },
                ) { pad ->
                    Box(Modifier.fillMaxSize().padding(pad)) {
                        when (tab) {
                            TAB_SEARCH -> SearchScreen()
                            TAB_NEARBY -> NearbyScreen()
                            TAB_SETTINGS -> SettingsScreen()
                            else -> HomeScreen(onOpenSettings = { tab = TAB_SETTINGS })
                        }
                    }
                }
            }
        }

        askPermissions()
        CommuteScheduler.schedule(this)
        if (Prefs(this).apiKey.isNotBlank()) {
            CommuteScheduler.activeNow(Prefs(this)).forEach { CommuteService.start(this, it.index) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_TAB)?.let { tab = it }
    }

    private fun askPermissions() {
        val needed = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) requestPermissions(needed.toTypedArray(), 1)
    }
}
