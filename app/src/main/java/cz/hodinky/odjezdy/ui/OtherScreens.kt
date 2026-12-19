package cz.hodinky.odjezdy.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.HorizontalDivider
import cz.hodinky.odjezdy.Health
import cz.hodinky.odjezdy.Backup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import java.time.DayOfWeek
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
                    DepartureRow(d, "${d.headsign} · " + (if (m <= 0) "teď" else "za $m min"), i < list.lastIndex) {
                        d.tripId?.let { Nav.open(Screen.Trip(it, d.stopId, d.scheduledMs, d.stopId, null)) }
                    }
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
        Row(Modifier.padding(horizontal = 12.dp)) {
            TextButton(onClick = { Nav.open(Screen.Guide) }) { Text("Návod") }
            TextButton(onClick = { AppLinks.shareApp(ctx) }) { Text("Sdílet aplikaci") }
        }

        var ids by remember { mutableStateOf(prefs.watchIds()) }
        var newId by remember { mutableStateOf(-1) }
        ids.forEach { id ->
            key(id) {
                WatchEditor(
                    prefs.watch(id),
                    startExpanded = id == newId,
                    onSave = { updated ->
                        prefs.saveWatch(updated)
                        scheduleText = CommuteScheduler.schedule(ctx)
                    },
                    onDelete = {
                        prefs.deleteWatch(id)
                        ids = prefs.watchIds()
                        scheduleText = CommuteScheduler.schedule(ctx)
                    },
                )
            }
        }
        var shareMsg by remember { mutableStateOf<String?>(null) }
        SharedImportDialog { ids = prefs.watchIds(); scheduleText = CommuteScheduler.schedule(ctx) }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { val w = prefs.addWatch(); newId = w.index; ids = prefs.watchIds() }) {
                Text("+ Přidat spoj", color = C.Ink)
            }
            OutlinedButton(onClick = {
                shareMsg = if (SharedImport.fromClipboard(ctx)) null
                else "Ve schránce není sdílený spoj. Zkopíruj celou zprávu s odkazem odjezdy://… a zkus to znovu."
            }) { Text("Přidat sdílený spoj", color = C.Ink) }
        }
        shareMsg?.let { Text(it, color = C.InkSoft, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp)) }
        Text(
            "Tip: spoj s přestupem najdi v záložce Spojení a v detailu dej „Hlídat tento spoj“ – každý úsek se přidá sám.",
            color = C.InkSoft, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp),
        )
        if (scheduleText.isNotBlank()) Text(scheduleText, color = C.InkSoft, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))

        SectionLabel("Kontrola")
        HealthSection(prefs)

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

        SectionLabel("Záloha nastavení")
        BackupSection()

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
            SettingSwitch("Hlásit změny na hodinky", "Zrušení, změna koleje nebo zpoždění. Jinak jen začátek hlídání a připomenutí před odjezdem.", prefs.repostEachTime) { prefs.repostEachTime = it }
            SettingSwitch(
                "Přepisovat jednu zprávu",
                "Místo nové zprávy při každé změně se přepíše ta poslední. V historii hodinek pak zůstane jen aktuální stav. Hodinky zavibrují stejně jako dosud.",
                prefs.singleMessage,
            ) { prefs.singleMessage = it }
            var remind by remember { mutableStateOf(prefs.reminderMin.toString()) }
            var step by remember { mutableStateOf(prefs.delayStepMin.toString()) }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    remind, { v -> remind = v; v.toIntOrNull()?.takeIf { it in 1..60 }?.let { prefs.reminderMin = it } },
                    label = { Text("Připomenout min předem") }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    step, { v -> step = v; v.toIntOrNull()?.takeIf { it in 1..30 }?.let { prefs.delayStepMin = it } },
                    label = { Text("Hlásit zpoždění od min") }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            TextButton(
                onClick = { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) },
                modifier = Modifier.padding(horizontal = 8.dp),
            ) { Text("Baterie: nastavit „Bez omezení“") }
        }

        SectionLabel("Aplikace")
        WhiteCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Verze ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", fontWeight = FontWeight.SemiBold)
                var auto by remember { mutableStateOf(prefs.autoUpdate) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Aktualizovat automaticky", fontSize = 15.sp)
                        Text("Na pozadí, mimo hlídání vlaků", fontSize = 13.sp, color = C.InkSoft)
                    }
                    Switch(auto, { auto = it; prefs.autoUpdate = it; cz.hodinky.odjezdy.UpdateJobService.schedule(ctx) })
                }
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
                                    runCatching { UpdateChecker.downloadAndInstall(ctx, r, progress = { p -> updateText = "Stahuji… $p %" }) }
                                }
                                updateText = res.fold({ "Instaluji… (případně potvrď v dialogu systému)" }, { "Instalace selhala: ${it.message}" })
                            }
                        }) { Text("Stáhnout a nainstalovat") }
                    }
                }
            }
        }
    }
}

/** Stav předpokladů pro spolehlivé hlídání + poslední výsledek hlídání každého spoje. */
@Composable
private fun HealthSection(prefs: Prefs) {
    val ctx = LocalContext.current
    var refresh by remember { mutableStateOf(0) }
    var keyState by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    LaunchedEffect(refresh) {
        keyState = null
        keyState = withContext(Dispatchers.IO) {
            if (prefs.apiKey.isBlank()) false to "Chybí – vlož ho níže v části Data"
            else runCatching { GolemioClient.board(prefs.apiKey, listOf("U142Z301"), minutesAfter = 10, limit = 1) }
                .fold({ true to "Platný, Golemio odpovídá" }, { false to (it.message ?: "Chyba") })
        }
    }
    // Stav systému čteme při každém návratu na obrazovku (uživatel mohl nastavení změnit).
    val checks = remember(refresh) {
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        val pm = ctx.getSystemService(android.os.PowerManager::class.java)
        val am = ctx.getSystemService(android.app.AlarmManager::class.java)
        val notif = nm.areNotificationsEnabled() &&
            (nm.getNotificationChannel("watch")?.importance ?: 3) != android.app.NotificationManager.IMPORTANCE_NONE
        val battery = pm.isIgnoringBatteryOptimizations(ctx.packageName)
        val alarms = android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
        listOf(
            Triple("Upozornění", notif, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)),
            Triple("Baterie bez omezení", battery, appDetails),
            Triple("Přesné budíky", alarms, if (android.os.Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")) else appDetails),
        )
    }
    WhiteCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            checks.forEach { (title, ok, intent) ->
                CheckRow(title, if (ok) "v pořádku" else "vypnuto – klepni na Opravit", ok) {
                    runCatching { ctx.startActivity(intent) }
                }
            }
            val k = keyState
            CheckRow("API klíč Golemio", k?.second ?: "ověřuji…", k?.first ?: true, null)
            CheckRow(
                "Automatické spouštění", "Android to neumí ověřit – na realme zapni v Info o aplikaci → Využití baterie", true,
            ) { runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) } }
            HorizontalDivider(color = C.Divider)
            val fmt = java.time.format.DateTimeFormatter.ofPattern("d. M. H:mm")
            fun t(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(CommuteWatch.ZONE).format(fmt)
            prefs.watches().filter { it.enabled }.forEach { w ->
                val h = Health.get(ctx, w.index)
                val (text, ok) = when {
                    h.okMs == 0L && h.errMs == 0L -> "zatím nehlídáno" to true
                    h.errMs > h.okMs -> "chyba ${t(h.errMs)}: ${h.error}" + (if (h.okMs > 0) " (naposledy OK ${t(h.okMs)})" else "") to false
                    else -> "data v pořádku, naposledy ${t(h.okMs)}" to true
                }
                CheckRow(w.label, text, ok, null)
            }
            TextButton(onClick = { refresh++ }) { Text("Zkontrolovat znovu") }
        }
    }
}

@Composable
private fun BackupSection() {
    val ctx = LocalContext.current
    var withKey by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) msg = runCatching {
            ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Backup.export(ctx, withKey).toByteArray()) }
            "Záloha uložena" + (if (withKey) " (i s API klíčem – soubor nikomu neposílej)." else ".")
        }.getOrElse { "Uložení selhalo: ${it.message}" }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) msg = runCatching {
            val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
            val n = Backup.import(ctx, text)
            "Obnoveno, hlídaných spojů: $n. Otevři Nastavení znovu, ať se načtou."
        }.getOrElse { "Obnovení selhalo: ${it.message}" }
    }
    WhiteCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Hlídané spoje a předvolby do souboru, např. při výměně telefonu.", fontSize = 13.sp, color = C.InkSoft)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Včetně API klíče", fontSize = 15.sp, modifier = Modifier.weight(1f))
                Switch(withKey, { withKey = it })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { exportLauncher.launch("odjezdy-zaloha.json") }) { Text("Uložit zálohu") }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text("Obnovit", color = C.Ink) }
            }
            msg?.let { Text(it, fontSize = 13.sp, color = C.InkSoft) }
        }
    }
}

@Composable
private fun CheckRow(title: String, text: String, ok: Boolean, onFix: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (ok) "✓" else "!", color = if (ok) C.Ok else C.Bad, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(end = 10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(text, fontSize = 13.sp, color = if (ok) C.InkSoft else C.Bad)
        }
        if (onFix != null) TextButton(onClick = onFix) { Text(if (ok) "Otevřít" else "Opravit") }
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
private fun WatchEditor(w: CommuteWatch, startExpanded: Boolean, onSave: (CommuteWatch) -> Unit, onDelete: () -> Unit) {
    val tt = rememberTimetable()
    var enabled by remember { mutableStateOf(w.enabled) }
    var label by remember { mutableStateOf(w.label) }
    var time by remember { mutableStateOf(w.time.format(CommuteWatch.HHMM)) }
    var stopIds by remember { mutableStateOf(w.stopIds) }
    var stopName by remember { mutableStateOf(w.stopName) }
    var lines by remember { mutableStateOf(w.lines.joinToString(",")) }
    var incl by remember { mutableStateOf(w.headsignInclude) }
    var excl by remember { mutableStateOf(w.headsignExclude) }
    var lead by remember { mutableStateOf(w.leadMin.toString()) }
    var days by remember { mutableStateOf(w.days) }
    var noHoliday by remember { mutableStateOf(w.skipHolidays) }
    var walk by remember { mutableStateOf(if (w.walkMin > 0) w.walkMin.toString() else "") }
    var expanded by remember { mutableStateOf(startExpanded) }
    var saved by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }

    // Název zastávky pro starší nastavení, kde je jen id.
    val shownName = stopName.ifBlank {
        tt?.let { t -> stopIds.firstOrNull()?.let { t.stopByGtfsId(it) }?.let { t.groupName[t.stopGroup[it]] } } ?: stopIds.joinToString(",")
    }

    fun current() = w.copy(
        enabled = enabled,
        label = label.ifBlank { w.label },
        time = CommuteWatch.parseTime(time) ?: w.time,
        stopIds = stopIds,
        stopName = stopName.ifBlank { shownName },
        lines = lines.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() },
        headsignInclude = incl.trim(),
        headsignExclude = excl.trim(),
        leadMin = lead.toIntOrNull()?.coerceIn(5, 120) ?: w.leadMin,
        days = days,
        skipHolidays = noHoliday,
        walkMin = walk.toIntOrNull()?.coerceIn(0, 120) ?: 0,
    )

    if (sharing) ShareWatchDialog(current(), onDismiss = { sharing = false })
    SectionLabel(label)
    WhiteCard {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Odjezd $time · ${CommuteWatch.daysText(days)}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (stopIds.isEmpty()) "Vyber zastávku" else "$shownName · hlídat $lead min předem" +
                        (if (w.chained) " · hlídá přestup (${w.transferMin} min)" else ""),
                    fontSize = 13.sp, color = if (stopIds.isEmpty()) C.Bad else C.InkSoft,
                )
            }
            Switch(enabled, { enabled = it; onSave(current()) })
        }
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(if (expanded) "Skrýt podrobnosti" else "Upravit")
        }
        if (expanded) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(label, { label = it }, label = { Text("Název") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                StopField(
                    "Zastávka (odkud)",
                    if (stopIds.isEmpty()) null else PlaceSel(shownName, null),
                    tt, allowMyLocation = false,
                ) { sel ->
                    val t = tt
                    if (sel?.group != null && t != null) {
                        stopIds = t.groupStops[sel.group].map { t.stopId[it] }
                        stopName = sel.label
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(time, { time = it }, label = { Text("Odjezd (H:mm)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(
                        lead, { lead = it }, label = { Text("Min předem") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                OutlinedTextField(
                    walk, { walk = it }, label = { Text("Cesta na zastávku (min) – ukáže, kdy vyrazit") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Text("Dny", fontSize = 13.sp, color = C.InkSoft)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DayOfWeek.values().forEach { d ->
                        val on = d in days
                        Box(
                            Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(10.dp))
                                .background(if (on) C.Primary else C.Ground)
                                .clickable { days = if (on) days - d else days + d },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                CommuteWatch.DAY_SHORT[d.value - 1], fontSize = 13.sp,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (on) Color.White else C.InkSoft,
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Ve státní svátek nehlídat", fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Switch(noHoliday, { noHoliday = it })
                }
                OutlinedTextField(
                    lines, { lines = it }, label = { Text("Linky (např. S9, 22) – prázdné = všechny vlaky") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(incl, { incl = it }, label = { Text("Jede přes / do") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(excl, { excl = it }, label = { Text("Cíl neobsahuje") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { onSave(current()); saved = true }) { Text("Uložit") }
                    TextButton(onClick = { onSave(current()); sharing = true }, enabled = stopIds.isNotEmpty()) { Text("Sdílet") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { if (confirmDelete) onDelete() else confirmDelete = true }) {
                        Text(if (confirmDelete) "Opravdu smazat?" else "Smazat spoj", color = C.Bad)
                    }
                }
                if (saved) Text("Uloženo.", color = C.Ok, fontSize = 13.sp)
            }
        }
    }
    Spacer(Modifier.height(2.dp))
}
