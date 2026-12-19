package cz.hodinky.odjezdy

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import android.content.res.Configuration
import androidx.compose.runtime.LaunchedEffect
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
import cz.hodinky.odjezdy.ui.GuideScreen
import cz.hodinky.odjezdy.ui.HomeScreen
import cz.hodinky.odjezdy.ui.NearbyScreen
import cz.hodinky.odjezdy.ui.OdjezdyTheme
import cz.hodinky.odjezdy.ui.SearchScreen
import cz.hodinky.odjezdy.ui.SettingsScreen
import cz.hodinky.odjezdy.ui.JourneyDetailScreen
import cz.hodinky.odjezdy.ui.MainNav
import cz.hodinky.odjezdy.ui.Nav
import cz.hodinky.odjezdy.ui.Screen
import cz.hodinky.odjezdy.ui.SharedImport
import cz.hodinky.odjezdy.ui.StopBoardScreen
import cz.hodinky.odjezdy.ui.TripScreen
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.key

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

    /** Barva ikon ve stavovém řádku podle zvoleného režimu. */
    private fun applySystemBars() {
        val t = android.graphics.Color.TRANSPARENT
        val style = if (C.dark) SystemBarStyle.dark(t) else SystemBarStyle.light(t, t)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        C.mode = Prefs(this).theme
        C.systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        applySystemBars()
        DepartureService.ensureChannels(this)
        intent?.getStringExtra(EXTRA_TAB)?.let { tab = it }
        openShared(intent)
        MainNav.goSearch = { tab = TAB_SEARCH }

        setContent {
            val dark = C.dark
            LaunchedEffect(dark) { applySystemBars() }
            OdjezdyTheme {
                Scaffold(
                    containerColor = C.Ground,
                    bottomBar = {
                        NavigationBar(containerColor = C.Card) {
                            tabs.forEach { t ->
                                NavigationBarItem(
                                    selected = tab == t.id,
                                    onClick = { tab = t.id; Nav.clear() },
                                    icon = { Icon(t.icon, contentDescription = null) },
                                    label = { Text(t.label) },
                                    colors = NavigationBarItemDefaults.colors(selectedIconColor = C.Primary, selectedTextColor = C.Primary),
                                )
                            }
                        }
                    },
                ) { pad ->
                    Box(Modifier.fillMaxSize().padding(pad)) {
                        val top = Nav.stack.lastOrNull()
                        BackHandler(enabled = top != null) { Nav.back() }
                        when (top) {
                            is Screen.Trip -> key(top) { TripScreen(top) }
                            is Screen.JourneyDetail -> key(top) { JourneyDetailScreen(top.journey) }
                            is Screen.StopBoard -> key(top) { StopBoardScreen(top.group) }
                            is Screen.Guide -> GuideScreen()
                            null -> when (tab) {
                                TAB_SEARCH -> SearchScreen()
                                TAB_NEARBY -> NearbyScreen()
                                TAB_SETTINGS -> SettingsScreen()
                                else -> HomeScreen(onOpenSettings = { tab = TAB_SETTINGS })
                            }
                        }
                    }
                }
            }
        }

        askPermissions()
        CommuteScheduler.schedule(this)
        UpdateJobService.schedule(this)
        if (Prefs(this).apiKey.isNotBlank()) {
            CommuteScheduler.activeNow(Prefs(this)).forEach { CommuteService.start(this, it.index) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_TAB)?.let { tab = it; Nav.clear() }
        openShared(intent)
    }

    /** Odkaz odjezdy://watch?… (z QR kódu nebo zprávy): nabídne přidání spoje v Nastavení. */
    private fun openShared(intent: Intent?) {
        val w = WatchShare.parse(intent?.dataString) ?: return
        SharedImport.pending = w
        tab = TAB_SETTINGS
        Nav.clear()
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
