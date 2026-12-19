package cz.hodinky.odjezdy.ui

import android.app.DatePickerDialog
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.hodinky.odjezdy.CommuteScheduler
import cz.hodinky.odjezdy.CommuteWatch
import cz.hodinky.odjezdy.DepartureService
import cz.hodinky.odjezdy.LocationHelper
import cz.hodinky.odjezdy.MainActivity
import cz.hodinky.odjezdy.Prefs
import cz.hodinky.odjezdy.R
import cz.hodinky.odjezdy.Tickets
import cz.hodinky.odjezdy.route.Journey
import cz.hodinky.odjezdy.route.Leg
import cz.hodinky.odjezdy.route.Live
import cz.hodinky.odjezdy.route.Place
import cz.hodinky.odjezdy.route.Raptor
import cz.hodinky.odjezdy.route.Timetable
import cz.hodinky.odjezdy.route.TimetableStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Vybrané místo: skupina zastávek, nebo „moje poloha“. */
data class PlaceSel(val label: String, val group: Int?, val myLocation: Boolean = false)

/** Stav hledání (přežije přepínání záložek). */
object SearchState {
    var from by mutableStateOf<PlaceSel?>(null)
    var to by mutableStateOf<PlaceSel?>(null)
    /** null = teď */
    var at by mutableStateOf<LocalDateTime?>(null)
    var results by mutableStateOf<List<Journey>>(emptyList())
    var live by mutableStateOf<Map<String, Live.RideLive>>(emptyMap())
    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var tt by mutableStateOf<Timetable?>(null)
    var boardQuery by mutableStateOf("")
    private var raptor: Raptor? = null
    private val mutex = Mutex()

    suspend fun <T> withRaptor(tt: Timetable, block: (Raptor) -> T): T = mutex.withLock {
        val r = raptor?.takeIf { it.tt === tt } ?: Raptor(tt).also { raptor = it }
        block(r)
    }
}

fun hmMin(m: Int): String = "%d:%02d".format(Math.floorMod(m, 1440) / 60, Math.floorMod(m, 60))

/** Načte jízdní řád na pozadí (stáhne, je-li potřeba). */
@Composable
fun rememberTimetable(): Timetable? {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        if (SearchState.tt == null) {
            SearchState.tt = withContext(Dispatchers.IO) {
                runCatching { TimetableStore.get(ctx) }.onFailure { SearchState.message = it.message }.getOrNull()
            }
        }
    }
    return SearchState.tt
}

private fun groupModesText(tt: Timetable, g: Int): String {
    val m = tt.groupModes(g)
    return buildList {
        if (m and (1 shl 1) != 0) add("metro")
        if (m and (1 shl 2) != 0) add("vlak")
        if (m and (1 shl 0) != 0) add("tram")
        if (m and (1 shl 3) != 0 || m and (1 shl 11) != 0) add("bus")
        if (m and (1 shl 4) != 0) add("přívoz")
        if (m and (1 shl 7) != 0) add("lanovka")
    }.joinToString(" · ")
}

/** Textové pole s našeptávačem zastávek. */
@Composable
fun StopField(
    label: String,
    value: PlaceSel?,
    tt: Timetable?,
    allowMyLocation: Boolean,
    onPick: (PlaceSel?) -> Unit,
) {
    var text by remember(value) { mutableStateOf(value?.label ?: "") }
    var focused by remember { mutableStateOf(false) }
    Column {
        OutlinedTextField(
            text,
            { text = it; if (value != null && it != value.label) onPick(null) },
            label = { Text(label) },
            singleLine = true,
            trailingIcon = if (text.isNotEmpty()) {
                {
                    IconButton(onClick = { text = ""; onPick(null) }) {
                        Icon(Icons.Filled.Clear, contentDescription = "Vymazat", tint = C.Bad)
                    }
                }
            } else null,
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        )
        val showList = focused && (value == null || text != value.label)
        if (showList) {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(12.dp)).background(C.Ground)) {
                if (allowMyLocation) {
                    SuggestionRow("Moje poloha", "nejbližší zastávky podle GPS") { onPick(PlaceSel("Moje poloha", null, true)); text = "Moje poloha" }
                }
                if (tt == null) {
                    Text("Načítám zastávky…", color = C.InkSoft, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
                } else if (text.length >= 2) {
                    val list = remember(text, tt) { tt.searchGroups(text, 7) }
                    if (list.isEmpty()) Text("Nic nenalezeno", color = C.InkSoft, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
                    list.forEach { g ->
                        SuggestionRow(tt.groupName[g], groupModesText(tt, g)) {
                            val sel = PlaceSel(tt.groupName[g], g)
                            text = sel.label
                            onPick(sel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp)) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        if (subtitle.isNotBlank()) Text(subtitle, fontSize = 12.sp, color = C.InkSoft)
    }
}

private fun recent(prefs: Prefs): List<Pair<String, String>> =
    prefs.sp.getString("recent_searches", "")!!.split('\n').filter { '|' in it }.map { it.substringBefore('|') to it.substringAfter('|') }

private fun saveRecent(prefs: Prefs, from: String, to: String) {
    val l = (listOf(from to to) + recent(prefs).filter { it != (from to to) }).take(6)
    prefs.sp.edit().putString("recent_searches", l.joinToString("\n") { "${it.first}|${it.second}" }).apply()
}

private fun whenText(at: LocalDateTime?): Pair<String, String> {
    if (at == null) return "Dnes" to "Teď"
    val today = LocalDate.now(CommuteWatch.ZONE)
    val d = when (at.toLocalDate()) {
        today -> "Dnes"
        today.plusDays(1) -> "Zítra"
        else -> at.format(DateTimeFormatter.ofPattern("EEE d. M.", Locale.forLanguageTag("cs")))
    }
    return d to at.toLocalTime().format(CommuteWatch.HHMM)
}

@Composable
fun SearchScreen() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    val tt = rememberTimetable()
    val st = SearchState

    fun runSearch(append: Boolean = false) {
        val from = st.from ?: return
        val to = st.to ?: return
        val table = st.tt ?: return
        st.busy = true
        st.message = null
        if (!from.myLocation && !to.myLocation) saveRecent(prefs, from.label, to.label)
        scope.launch {
            try {
                val origin: Place = if (from.myLocation) {
                    val loc = withContext(Dispatchers.IO) { LocationHelper.getLocation(ctx) }
                        ?: throw RuntimeException("Nepodařilo se zjistit polohu.")
                    val near = table.nearestStops(loc.latitude, loc.longitude)
                    if (near.isEmpty()) throw RuntimeException("V okolí 800 m není žádná zastávka PID.")
                    Place(near)
                } else Place(table.groupStops[from.group!!].associateWith { 0 })
                val target = if (to.myLocation) {
                    val loc = withContext(Dispatchers.IO) { LocationHelper.getLocation(ctx) }
                        ?: throw RuntimeException("Nepodařilo se zjistit polohu.")
                    Place(table.nearestStops(loc.latitude, loc.longitude))
                } else Place(table.groupStops[to.group!!].associateWith { 0 })
                val start: LocalDateTime = if (append && st.results.isNotEmpty()) {
                    val last = st.results.maxBy { it.dep }
                    last.date.atStartOfDay().plusMinutes(last.dep.toLong() + 1)
                } else st.at ?: LocalDateTime.now(CommuteWatch.ZONE)
                val found = withContext(Dispatchers.Default) {
                    st.withRaptor(table) { it.search(origin, target, start.toLocalDate(), start.hour * 60 + start.minute, 5) }
                }
                st.results = if (append) (st.results + found).distinctBy { j -> j.legs.map { it.toString() } } else found
                if (st.results.isEmpty()) st.message = "Spojení nenalezeno (hledám v síti PID na 24 hodin dopředu)."
                st.busy = false
                if (prefs.apiKey.isNotBlank()) {
                    val live = withContext(Dispatchers.IO) {
                        runCatching { Live.rides(prefs.apiKey, table, st.results, System.currentTimeMillis()) }.getOrDefault(emptyMap())
                    }
                    st.live = st.live + live
                }
            } catch (e: Exception) {
                st.message = e.message ?: "Chyba při hledání"
            } finally {
                st.busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Text("Spojení", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 16.dp))
        WhiteCard(Modifier.padding(top = 12.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StopField("Odkud", st.from, tt, allowMyLocation = true) { st.from = it }
                StopField("Kam", st.to, tt, allowMyLocation = false) { st.to = it }
                val (dText, tText) = whenText(st.at)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = {
                        val base = st.at ?: LocalDateTime.now(CommuteWatch.ZONE)
                        DatePickerDialog(ctx, { _, y, m, d ->
                            st.at = LocalDateTime.of(LocalDate.of(y, m + 1, d), base.toLocalTime())
                        }, base.year, base.monthValue - 1, base.dayOfMonth).apply {
                            datePicker.minDate = System.currentTimeMillis() - 86_400_000L
                            datePicker.maxDate = System.currentTimeMillis() + 12 * 86_400_000L
                        }.show()
                    }, modifier = Modifier.weight(1f)) { Text(dText, color = C.Ink) }
                    OutlinedButton(onClick = {
                        val base = st.at ?: LocalDateTime.now(CommuteWatch.ZONE)
                        TimePickerDialog(ctx, { _, h, min ->
                            st.at = LocalDateTime.of(base.toLocalDate(), LocalTime.of(h, min))
                        }, base.hour, base.minute, true).show()
                    }, modifier = Modifier.weight(1f)) { Text(tText, color = C.Ink) }
                    if (st.at != null) TextButton(onClick = { st.at = null }) { Text("Teď") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { val f = st.from; st.from = st.to?.takeIf { !it.myLocation }; st.to = f?.takeIf { !it.myLocation } }, modifier = Modifier.weight(1f).height(48.dp)) {
                        Text("Prohodit", color = C.Ink)
                    }
                    Button(
                        onClick = { st.live = emptyMap(); runSearch() },
                        enabled = st.from != null && st.to != null && tt != null && !st.busy,
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) { Text("Hledat") }
                }
            }
        }

        // Nedávná hledání
        val historyBlock: @Composable () -> Unit = {
            val rec = remember(st.results, st.from, st.to) { recent(prefs) }
            if (tt != null && rec.isNotEmpty()) {
                SectionLabel("Historie hledání")
                WhiteCard {
                    rec.forEachIndexed { i, (a, b) ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                val ga = tt.groupOfName(a); val gb = tt.groupOfName(b)
                                if (ga != null && gb != null) {
                                    st.from = PlaceSel(a, ga); st.to = PlaceSel(b, gb); st.live = emptyMap(); runSearch()
                                }
                            }.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("🕘", fontSize = 14.sp, modifier = Modifier.padding(end = 10.dp))
                            Text("$a → $b", fontSize = 15.sp, color = C.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                        if (i < rec.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = C.Divider)
                    }
                }
            }
        }
        if (st.results.isEmpty()) historyBlock()

        if (tt == null && st.message == null) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Stahuji jízdní řády PID…", color = C.InkSoft, modifier = Modifier.padding(start = 12.dp))
            }
        }
        st.message?.let { Text(it, color = C.InkSoft, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) }
        if (st.busy) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Hledám…", color = C.InkSoft, modifier = Modifier.padding(start = 12.dp))
            }
        }

        if (st.results.isNotEmpty() && tt != null) {
            SectionLabel("${st.from?.label} → ${st.to?.label}")
            st.results.forEach { j ->
                JourneyCard(tt, j, st.live) { Nav.open(Screen.JourneyDetail(j)) }
                Spacer(Modifier.height(10.dp))
            }
            TextButton(onClick = { runSearch(append = true) }, enabled = !st.busy, modifier = Modifier.padding(horizontal = 12.dp)) {
                Text("Další spojení")
            }
            historyBlock()
        }

        // Odjezdová tabule libovolné zastávky
        SectionLabel("Odjezdy ze zastávky")
        WhiteCard {
            Column(Modifier.padding(16.dp)) {
                StopField("Zastávka", null, tt, allowMyLocation = false) { sel -> sel?.group?.let { Nav.open(Screen.StopBoard(it)) } }
            }
        }

        Text(
            "Vyhledávání pokrývá vlaky a MHD v Pražské integrované dopravě. Spojení mimo PID (dálkové vlaky):",
            color = C.InkSoft, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp),
        )
        TextButton(onClick = {
            val url = "https://idos.cz/vlakyautobusymhdvse/spojeni/?f=" + Uri.encode(st.from?.label ?: "") + "&t=" + Uri.encode(st.to?.label ?: "")
            Tickets.openUrl(ctx, url)
        }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Hledat v IDOS") }
    }
}

/** Karta jednoho spojení v seznamu výsledků. */
@Composable
fun JourneyCard(tt: Timetable, j: Journey, live: Map<String, Live.RideLive>, onClick: () -> Unit) {
    val firstRide = j.rides.firstOrNull()
    val firstLive = firstRide?.let { live[tt.tripId[it.trip]] }
    WhiteCard(Modifier.clickable(onClick = onClick)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${hmMin(j.dep)} → ${hmMin(j.arr)}", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                firstLive?.let { RideLivePill(it) }
            }
            val dur = j.arr - j.dep
            val tr = when (j.transfers) { 0 -> "přímý spoj"; 1 -> "1 přestup"; in 2..4 -> "${j.transfers} přestupy"; else -> "${j.transfers} přestupů" }
            Text("${if (dur >= 60) "${dur / 60} h ${dur % 60} min" else "$dur min"} · $tr" +
                (if (j.date != LocalDate.now(CommuteWatch.ZONE)) " · " + j.date.format(DateTimeFormatter.ofPattern("d. M.")) else ""),
                color = C.InkSoft, fontSize = 13.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                j.legs.forEachIndexed { i, l ->
                    if (i > 0) Text("›", color = C.InkSoft)
                    when (l) {
                        is Leg.Ride -> LineBadge(tt.routeName[tt.patRoute[l.pattern]], tt.routeType[tt.patRoute[l.pattern]])
                        is Leg.Walk -> Text("🚶 ${l.arr - l.dep}′", fontSize = 13.sp, color = C.InkSoft)
                    }
                }
            }
            firstRide?.let { r ->
                val s = tt.patStops[r.pattern][r.fromPos]
                val plat = firstLive?.platform?.takeIf { it.isNotBlank() } ?: tt.stopPlatform[s].takeIf { it.isNotBlank() }
                Text(
                    "Odjezd ${hmMin(r.dep)} z ${tt.groupName[tt.stopGroup[s]]}" + (plat?.let { if (tt.routeType[tt.patRoute[r.pattern]] == 2) ", kolej $it" else ", stanoviště $it" } ?: ""),
                    fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun RideLivePill(l: Live.RideLive) {
    val d = l.delayMin
    when {
        l.canceled -> Pill("zrušen", C.Bad, Color.White)
        d == null -> {}
        d >= 1 -> Pill("+$d min", C.Delay, C.OnDelay)
        else -> Pill("včas", C.Ok, Color.White)
    }
}

/** Detail spojení: úseky, přestupy, jízdenky. */
@Composable
fun JourneyDetailScreen(j: Journey) {
    val ctx = LocalContext.current
    val tt = SearchState.tt ?: return
    val live = SearchState.live
    val hasTrain = j.rides.any { tt.routeType[tt.patRoute[it.pattern]] == 2 }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        BackHeader("${hmMin(j.dep)} → ${hmMin(j.arr)}")
        WhiteCard {
            j.legs.forEachIndexed { i, l ->
                when (l) {
                    is Leg.Ride -> RideBlock(tt, l, j, live[tt.tripId[l.trip]])
                    is Leg.Walk -> {
                        val to = if (l.toStop >= 0) tt.groupName[tt.stopGroup[l.toStop]] else "cíl"
                        val from = if (l.fromStop >= 0) tt.groupName[tt.stopGroup[l.fromStop]] else null
                        val text = if (from != null && from == to) "Přestup ${l.arr - l.dep} min" else "Pěšky ${l.arr - l.dep} min → $to"
                        Text("🚶 $text", color = C.InkSoft, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                    }
                }
                if (i < j.legs.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = C.Divider)
            }
        }
        SectionLabel("Jízdenka")
        WhiteCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("V celé síti PID (i ve vlacích S a R) platí jízdenka PID.", fontSize = 13.sp, color = C.InkSoft)
                Button(onClick = { Tickets.open(ctx, Tickets.PID_LITACKA) }, modifier = Modifier.fillMaxWidth()) { Text("Koupit v PID Lítačce") }
                if (hasTrain) OutlinedButton(onClick = { Tickets.open(ctx, Tickets.MUJ_VLAK) }, modifier = Modifier.fillMaxWidth()) { Text("Jízdenka ČD (Můj vlak)", color = C.Ink) }
            }
        }
        var watchMsg by remember { mutableStateOf<String?>(null) }
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            TextButton(onClick = { sendJourneyToWatch(ctx, tt, j, live) }) { Text("Poslat na hodinky") }
            TextButton(onClick = { watchMsg = addJourneyWatches(ctx, tt, j) }) { Text("Hlídat tento spoj") }
        }
        watchMsg?.let { Text(it, color = C.Ok, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp)) }
    }
}

/** Přidá každý úsek spojení jako hlídaný spoj (Po–Pá, lze upravit v Nastavení). */
private fun addJourneyWatches(ctx: Context, tt: Timetable, j: Journey): String {
    val prefs = Prefs(ctx)
    val rides = j.rides
    var prev: CommuteWatch? = null
    rides.forEachIndexed { i, r ->
        val from = tt.patStops[r.pattern][r.fromPos]
        val to = tt.patStops[r.pattern][r.toPos]
        val fromName = tt.groupName[tt.stopGroup[from]]
        val toName = tt.groupName[tt.stopGroup[to]]
        fun lt(m: Int) = ((m % 1440) + 1440) % 1440
        val dep = lt(r.dep)
        val arr = lt(r.arr)
        // Čas na přestup = pěší úseky mezi touto a další jízdou (aspoň 1 min).
        val transfer = if (i < rides.lastIndex) {
            val a = j.legs.indexOf(r); val b = j.legs.indexOf(rides[i + 1])
            j.legs.subList(a + 1, b).filterIsInstance<Leg.Walk>().sumOf { it.arr - it.dep }.coerceAtLeast(1)
        } else 0
        val w = prefs.addWatch(
            CommuteWatch(
                index = 0, enabled = true,
                label = (if (rides.size > 1) "${i + 1}. úsek: " else "") + "$fromName → $toName",
                stopIds = listOf(tt.stopId[from]),
                time = java.time.LocalTime.of(dep / 60, dep % 60),
                lines = listOf(tt.routeName[tt.patRoute[r.pattern]]).filter { it.isNotBlank() },
                headsignInclude = toName, headsignExclude = "", leadMin = if (i == 0) 30 else 15,
                stopName = fromName,
                arrTime = if (i < rides.lastIndex) java.time.LocalTime.of(arr / 60, arr % 60) else null,
                transferMin = transfer,
            )
        )
        // Předchozí úsek propojíme s tímto, aby se hlídal přestup.
        prev?.let { prefs.saveWatch(it.copy(nextWatch = w.index)) }
        prev = w
    }
    CommuteScheduler.schedule(ctx)
    return if (rides.size > 1) "Přidáno ${rides.size} hlídaných úseků (Po–Pá). Dny upravíš v Nastavení."
    else "Přidáno do hlídaných spojů (Po–Pá). Dny upravíš v Nastavení."
}

@Composable
private fun RideBlock(tt: Timetable, r: Leg.Ride, j: Journey, l: Live.RideLive?) {
    val route = tt.patRoute[r.pattern]
    val stops = tt.patStops[r.pattern]
    val from = stops[r.fromPos]; val to = stops[r.toPos]
    val isTrain = tt.routeType[route] == 2
    val delay = l?.delayMin ?: 0
    val midnight = j.date.atStartOfDay(CommuteWatch.ZONE).toInstant().toEpochMilli()
    Column(
        Modifier.fillMaxWidth().clickable {
            Nav.open(Screen.Trip(tt.tripId[r.trip], tt.stopId[from], midnight + r.dep * 60_000L, tt.stopId[from], tt.stopId[to]))
        }.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LineBadge(tt.routeName[route], tt.routeType[route])
            Text(listOf(tt.tripName[r.trip], "→ " + tt.patHeadsign[r.pattern]).filter { it.isNotBlank() }.joinToString(" "),
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            l?.let { RideLivePill(it) }
        }
        val plat = l?.platform?.takeIf { it.isNotBlank() } ?: tt.stopPlatform[from].takeIf { it.isNotBlank() }
        TimeLine(r.dep, delay, tt.groupName[tt.stopGroup[from]], plat?.let { (if (isTrain) "kolej " else "stan. ") + it })
        Text("${r.toPos - r.fromPos} zast. · ${r.arr - r.dep} min · detail spoje ›", fontSize = 12.sp, color = C.Primary, modifier = Modifier.padding(start = 56.dp))
        TimeLine(r.arr, delay, tt.groupName[tt.stopGroup[to]], tt.stopPlatform[to].takeIf { it.isNotBlank() }?.let { (if (isTrain) "kolej " else "stan. ") + it })
    }
}

@Composable
private fun TimeLine(min: Int, delay: Int, name: String, platform: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(56.dp)) {
            Text(hmMin(min), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            if (delay >= 1) Text(hmMin(min + delay), fontSize = 12.sp, color = C.Warn, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 15.sp)
            platform?.let { Text(it, fontSize = 12.sp, color = C.InkSoft) }
        }
    }
}

@Composable
fun BackHeader(title: String, subtitle: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { Nav.back() }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět")
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, fontSize = 13.sp, color = C.InkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        action?.invoke()
    }
}

private fun sendJourneyToWatch(ctx: Context, tt: Timetable, j: Journey, live: Map<String, Live.RideLive>) {
    DepartureService.ensureChannels(ctx)
    val firstStop = j.rides.firstOrNull()?.let { tt.groupName[tt.stopGroup[tt.patStops[it.pattern][it.fromPos]]] } ?: ""
    val lastStop = j.rides.lastOrNull()?.let { tt.groupName[tt.stopGroup[tt.patStops[it.pattern][it.toPos]]] } ?: ""
    val body = j.rides.joinToString("\n") { r ->
        val route = tt.patRoute[r.pattern]
        val from = tt.patStops[r.pattern][r.fromPos]
        val l = live[tt.tripId[r.trip]]
        val plat = l?.platform?.takeIf { it.isNotBlank() } ?: tt.stopPlatform[from]
        "${hmMin(r.dep)} ${tt.routeName[route]} z ${tt.groupName[tt.stopGroup[from]]}" +
            (if (plat.isNotBlank()) " ($plat)" else "") + (l?.delayMin?.takeIf { it > 0 }?.let { " +$it" } ?: "")
    }
    val n = Notification.Builder(ctx, "watch")
        .setSmallIcon(R.drawable.ic_tram)
        .setContentTitle("${hmMin(j.dep)}→${hmMin(j.arr)} $firstStop → $lastStop")
        .setContentText(body.lineSequence().firstOrNull() ?: "")
        .setStyle(Notification.BigTextStyle().bigText(body))
        .setContentIntent(PendingIntent.getActivity(ctx, 5, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .setShowWhen(true)
        .build()
    val nm = ctx.getSystemService(NotificationManager::class.java)!!
    nm.notify(200_000 + ((System.currentTimeMillis() / 1000) % 100_000).toInt(), n)
}
