package cz.hodinky.odjezdy.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.hodinky.odjezdy.BuildConfig
import cz.hodinky.odjezdy.CommuteScheduler
import cz.hodinky.odjezdy.CommuteWatch
import cz.hodinky.odjezdy.DepartureService
import cz.hodinky.odjezdy.WidgetProvider
import cz.hodinky.odjezdy.GolemioClient
import cz.hodinky.odjezdy.LocationHelper
import cz.hodinky.odjezdy.Prefs
import cz.hodinky.odjezdy.StopsRepository
import cz.hodinky.odjezdy.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- Spojení

@Composable
fun SearchScreen() {
    val ctx = LocalContext.current
    var from by remember { mutableStateOf("Mirošovice u Prahy") }
    var to by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text("Spojení", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 16.dp))
        WhiteCard(Modifier.padding(top = 12.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(from, { from = it }, label = { Text("Odkud") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(to, { to = it }, label = { Text("Kam") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { val f = from; from = to; to = f }, modifier = Modifier.weight(1f).height(48.dp)) { Text("Prohodit") }
                    Button(
                        onClick = {
                            val url = "https://idos.cz/pid/spojeni/?f=" + Uri.encode(from) + "&t=" + Uri.encode(to)
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        },
                        enabled = from.isNotBlank() && to.isNotBlank(),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) { Text("Hledat") }
                }
            }
        }
        Text(
            "Vlastní vyhledávání se živými daty PID připravuji. Zatím se hledání otevře v IDOS (PID).",
            color = C.InkSoft, fontSize = 13.sp, modifier = Modifier.padding(20.dp),
        )
    }
}

// ---------------------------------------------------------------- Okolí

@Composable
fun NearbyScreen() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<String?>(null) }
    var stops by remember { mutableStateOf<List<StopsRepository.NearbyStop>>(emptyList()) }
    var deps by remember { mutableStateOf<List<GolemioClient.Departure>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }

    fun load() {
        busy = true
        state = "Zjišťuji polohu…"
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                try {
                    if (StopsRepository.isStale(ctx)) StopsRepository.download(ctx)
                    val loc = LocationHelper.getLocation(ctx) ?: return@withContext "Nepodařilo se zjistit polohu."
                    val s = StopsRepository.nearest(ctx, loc.latitude, loc.longitude, prefs.radius, prefs.maxStops)
                        .ifEmpty { StopsRepository.nearest(ctx, loc.latitude, loc.longitude, 2000, 1) }
                    val ids = s.flatMap { it.ids }
                    val d = if (ids.isEmpty()) emptyList() else GolemioClient.departures(prefs.apiKey, ids, limit = 80)
                    stops = s
                    deps = d
                    if (s.isEmpty()) "Žádná zastávka do 2 km." else null
                } catch (e: Exception) { e.message ?: "Chyba" }
            }
            state = msg
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text("Okolí", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 16.dp))
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { load() }, enabled = !busy && prefs.apiKey.isNotBlank(), modifier = Modifier.weight(1f).height(48.dp)) { Text("Odjezdy kolem mě") }
            OutlinedButton(onClick = { DepartureService.start(ctx) }, modifier = Modifier.weight(1f).height(48.dp)) { Text("Na hodinky") }
        }
        state?.let { Text(it, color = C.InkSoft, modifier = Modifier.padding(horizontal = 20.dp)) }
        val now = System.currentTimeMillis()
        stops.forEach { st ->
            SectionLabel("${st.name} · ${st.distance} m")
            val list = deps.filter { it.stopId in st.ids && !it.canceled && it.timeMs >= now - 30_000 && prefs.allowsRouteType(it.routeType) }
                .sortedBy { it.timeMs }.take(prefs.perStop + 2)
            WhiteCard {
                if (list.isEmpty()) Text("Nic v příští hodině", color = C.InkSoft, modifier = Modifier.padding(16.dp))
                list.forEachIndexed { i, d ->
                    val m = ((d.timeMs - now) / 60_000).toInt()
                    DepartureRow(d, "${d.headsign} · " + (if (m <= 0) "teď" else "za $m min"), i < list.lastIndex)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Nastavení

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    var apiKey by remember { mutableStateOf(prefs.apiKey) }
    var scheduleText by remember { mutableStateOf("") }
    var updateText by remember { mutableStateOf<String?>(null) }
    var release by remember { mutableStateOf<UpdateChecker.Release?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Text("Nastavení", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 16.dp))

        prefs.watches().forEach { w ->
            WatchEditor(w) { updated ->
                prefs.saveWatch(updated)
                scheduleText = CommuteScheduler.schedule(ctx)
            }
        }
        if (scheduleText.isNotBlank()) Text(scheduleText, color = C.InkSoft, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))

        SectionLabel("Data")
        WhiteCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    apiKey, { apiKey = it }, label = { Text("API klíč Golemio") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = { prefs.apiKey = apiKey; scheduleText = CommuteScheduler.schedule(ctx) }) { Text("Uložit klíč") }
            }
        }

        SectionLabel("Vzhled aplikace")
        WhiteCard {
            ChoiceRow(listOf("light" to "Světlý", "dark" to "Tmavý", "system" to "Podle systému"), C.mode) { C.mode = it; prefs.theme = it }
        }

        SectionLabel("Vzhled widgetu")
        WhiteCard {
            var ws by remember { mutableStateOf(prefs.widgetStyle) }
            ChoiceRow(listOf("light" to "Světlý", "dark" to "Tmavý", "clear" to "Průhledný"), ws) {
                ws = it; prefs.widgetStyle = it; WidgetProvider.refreshAll(ctx)
            }
        }

        SectionLabel("Telefon a hodinky")
        WhiteCard {
            SettingSwitch("Hlásit změny na hodinky", "Zrušení, změna koleje nebo zpoždění o 3+ min. Jinak jen začátek hlídání a 10 min před odjezdem.", prefs.repostEachTime) { prefs.repostEachTime = it }
            TextButton(
                onClick = { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) },
                modifier = Modifier.padding(horizontal = 8.dp),
            ) { Text("Baterie: nastavit „Bez omezení“") }
        }

        SectionLabel("Aplikace")
        WhiteCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Verze ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", fontWeight = FontWeight.SemiBold)
                if (!UpdateChecker.isConfigured()) {
                    Text("Aktualizace přes internet nejsou v této verzi zapnuté.", color = C.InkSoft, fontSize = 13.sp)
                } else {
                    updateText?.let { Text(it, color = C.InkSoft, fontSize = 13.sp) }
                    val r = release
                    if (r == null) {
                        OutlinedButton(onClick = {
                            updateText = "Hledám novou verzi…"
                            scope.launch {
                                val res = withContext(Dispatchers.IO) { runCatching { UpdateChecker.check() } }
                                release = res.getOrNull()
                                updateText = res.fold({ it?.let { n -> "K dispozici: ${n.name}" } ?: "Máš nejnovější verzi." }, { "Kontrola selhala: ${it.message}" })
                            }
                        }) { Text("Zkontrolovat aktualizace") }
                    } else {
                        Button(onClick = {
                            updateText = "Stahuji…"
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    runCatching { UpdateChecker.downloadAndInstall(ctx, r) { p -> updateText = "Stahuji… $p %" } }
                                }
                                updateText = res.fold({ "Potvrď instalaci v dialogu systému." }, { "Instalace selhala: ${it.message}" })
                            }
                        }) { Text("Stáhnout a nainstalovat") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, label) ->
            if (selected == id) Button(onClick = { onPick(id) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) { Text(label, maxLines = 1, fontSize = 13.sp) }
            else OutlinedButton(onClick = { onPick(id) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) { Text(label, maxLines = 1, fontSize = 13.sp, color = C.Ink) }
        }
    }
}

@Composable
private fun SettingSwitch(title: String, subtitle: String, initial: Boolean, onChange: (Boolean) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            Text(subtitle, fontSize = 13.sp, color = C.InkSoft)
        }
        Switch(v, { v = it; onChange(it) })
    }
}

@Composable
private fun WatchEditor(w: CommuteWatch, onSave: (CommuteWatch) -> Unit) {
    var enabled by remember { mutableStateOf(w.enabled) }
    var label by remember { mutableStateOf(w.label) }
    var time by remember { mutableStateOf(w.time.format(CommuteWatch.HHMM)) }
    var stops by remember { mutableStateOf(w.stopIds.joinToString(",")) }
    var lines by remember { mutableStateOf(w.lines.joinToString(",")) }
    var incl by remember { mutableStateOf(w.headsignInclude) }
    var excl by remember { mutableStateOf(w.headsignExclude) }
    var lead by remember { mutableStateOf(w.leadMin.toString()) }
    var expanded by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }

    SectionLabel(label)
    WhiteCard {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Odjezd $time · Po–Pá", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("Hlídat $lead min předem", fontSize = 13.sp, color = C.InkSoft)
            }
            Switch(enabled, { enabled = it; onSave(read(w, enabled, label, time, stops, lines, incl, excl, lead)) })
        }
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(if (expanded) "Skrýt podrobnosti" else "Upravit")
        }
        if (expanded) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(label, { label = it }, label = { Text("Název") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(time, { time = it }, label = { Text("Odjezd (H:mm)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(
                        lead, { lead = it }, label = { Text("Min předem") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                OutlinedTextField(stops, { stops = it }, label = { Text("Zastávka (GTFS id)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(lines, { lines = it }, label = { Text("Linky") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(incl, { incl = it }, label = { Text("Cíl obsahuje") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(excl, { excl = it }, label = { Text("Cíl neobsahuje") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Button(onClick = { onSave(read(w, enabled, label, time, stops, lines, incl, excl, lead)); saved = true }) { Text("Uložit") }
                if (saved) Text("Uloženo.", color = C.Ok, fontSize = 13.sp)
            }
        }
    }
    Spacer(Modifier.height(2.dp))
}

private fun read(
    w: CommuteWatch, enabled: Boolean, label: String, time: String, stops: String,
    lines: String, incl: String, excl: String, lead: String,
) = w.copy(
    enabled = enabled,
    label = label.ifBlank { w.label },
    time = CommuteWatch.parseTime(time) ?: w.time,
    stopIds = stops.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() },
    lines = lines.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() },
    headsignInclude = incl.trim(),
    headsignExclude = excl.trim(),
    leadMin = lead.toIntOrNull()?.coerceIn(5, 120) ?: w.leadMin,
)
