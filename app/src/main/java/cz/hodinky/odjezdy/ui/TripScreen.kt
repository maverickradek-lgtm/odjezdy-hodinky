package cz.hodinky.odjezdy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.hodinky.odjezdy.CommuteWatch
import cz.hodinky.odjezdy.GolemioClient
import cz.hodinky.odjezdy.Prefs
import cz.hodinky.odjezdy.Tickets
import cz.hodinky.odjezdy.route.Live
import cz.hodinky.odjezdy.route.Timetable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate

/** Den jízdy spoje: z plánovaného odjezdu v dané zastávce, jinak dnešek. */
private fun serviceDate(tt: Timetable, trip: Int, refStopId: String?, refMs: Long?): LocalDate {
    if (refStopId == null || refMs == null) return LocalDate.now(CommuteWatch.ZONE)
    val s = tt.stopByGtfsId(refStopId) ?: return LocalDate.now(CommuteWatch.ZONE)
    val stops = tt.patStops[tt.tripPattern[trip]]
    val pos = stops.indexOf(s).takeIf { it >= 0 } ?: return LocalDate.now(CommuteWatch.ZONE)
    return Instant.ofEpochMilli(refMs - tt.depAt(trip, pos) * 60_000L).plusSeconds(3600).atZone(CommuteWatch.ZONE).toLocalDate()
}

@Composable
fun TripScreen(s: Screen.Trip) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val tt = rememberTimetable()
    var live by remember { mutableStateOf<Live.TripLive?>(null) }
    var liveLoaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(s.tripId) {
        while (true) {
            if (prefs.apiKey.isNotBlank()) {
                val r = withContext(Dispatchers.IO) { runCatching { Live.trip(prefs.apiKey, s.tripId) } }
                r.onSuccess { live = it; error = null }.onFailure { error = it.message }
            }
            liveLoaded = true
            delay(20_000)
        }
    }

    if (tt == null) {
        Column(Modifier.fillMaxSize()) {
            BackHeader("Detail spoje")
            Row(Modifier.padding(20.dp)) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
        }
        return
    }
    val trip = tt.tripByGtfsId(s.tripId)
    if (trip == null) {
        Column(Modifier.fillMaxSize()) {
            BackHeader("Detail spoje")
            Text("Tento spoj není v jízdním řádu PID na nejbližších 14 dní.", color = C.InkSoft, modifier = Modifier.padding(20.dp))
        }
        return
    }
    val p = tt.tripPattern[trip]
    val route = tt.patRoute[p]
    val stops = tt.patStops[p]
    val isTrain = tt.routeType[route] == 2
    val date = remember(trip) { serviceDate(tt, trip, s.refStopId, s.refScheduledMs) }
    val fromPos = s.fromStopId?.let { id -> tt.stopByGtfsId(id)?.let { stops.indexOf(it) } }?.takeIf { it >= 0 }
    val toPos = s.toStopId?.let { id -> tt.stopByGtfsId(id)?.let { stops.indexOf(it) } }?.takeIf { it >= 0 }

    val l = live
    // Pozice vozidla v seznamu zastávek.
    val lastPos = l?.let { lv ->
        lv.lastStopId?.let { id -> tt.stopByGtfsId(id)?.let { stops.indexOf(it) } }?.takeIf { it >= 0 } ?: lv.lastPos
    }
    val delayMin = l?.delaySec?.let { Math.round(it / 60.0).toInt() }
    val running = l != null && l.tracking && !l.canceled

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        BackHeader(
            listOf(tt.tripName[trip], "→ " + tt.patHeadsign[p]).filter { it.isNotBlank() }.joinToString(" "),
            tt.routeName[route] + " · " + date.format(java.time.format.DateTimeFormatter.ofPattern("d. M. yyyy")),
        )

        // Stav spoje
        Column(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Hero).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LineBadge(tt.routeName[route], tt.routeType[route], big = true)
                Text(tt.patHeadsign[p], color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                when {
                    l?.canceled == true -> Pill("zrušen", C.Bad, Color.White)
                    running && (delayMin ?: 0) >= 1 -> Pill("+$delayMin min", C.Delay, C.OnDelay)
                    running -> Pill("včas", C.Ok, Color.White)
                }
            }
            val statusText = when {
                !liveLoaded -> "Zjišťuji polohu…"
                prefs.apiKey.isBlank() -> "Pro živou polohu zadej API klíč Golemio v Nastavení."
                l == null -> "Poloha není k dispozici (spoj zatím nevyjel nebo už dojel)."
                l.canceled -> "Spoj je zrušen."
                !l.tracking -> "Spoj zatím nejede" + (lastPos?.let { " · naposledy u: " + tt.groupName[tt.stopGroup[stops[it.coerceIn(0, stops.lastIndex)]]] } ?: "")
                else -> {
                    val last = lastPos?.coerceIn(0, stops.lastIndex)
                    val next = l.nextPos?.coerceIn(0, stops.lastIndex)
                    when {
                        last != null && next != null && next > last -> "Mezi ${tt.groupName[tt.stopGroup[stops[last]]]} a ${tt.groupName[tt.stopGroup[stops[next]]]}"
                        last != null -> "U zastávky ${tt.groupName[tt.stopGroup[stops[last]]]}"
                        else -> "Jede"
                    }
                }
            }
            Text(statusText, color = C.HeroSoft, fontSize = 14.sp)
            if (running) {
                val parts = buildList {
                    l!!.updatedMs?.let { add("aktualizováno ${hm(it)}") }
                    l.speedKmh?.takeIf { it > 0 }?.let { add("$it km/h") }
                }
                if (parts.isNotEmpty()) Text(parts.joinToString(" · "), color = C.HeroSoft, fontSize = 12.sp)
            }
            val veh = l?.let { v ->
                listOfNotNull(
                    v.operator, v.vehicleType, v.vehicle?.let { "vůz $it" },
                    if (v.wheelchair == true) "♿ bezbariérový" else null,
                    if (v.airConditioned == true) "klimatizace" else null,
                ).joinToString(" · ")
            }
            if (!veh.isNullOrBlank()) Text(veh, color = C.HeroSoft, fontSize = 12.sp)
            if (l?.lat != null && l.lon != null && running) {
                Button(
                    onClick = { Tickets.openMap(ctx, l.lat, l.lon, "${tt.routeName[route]} ${tt.tripName[trip]}") },
                    colors = ButtonDefaults.buttonColors(containerColor = C.HeroTile, contentColor = Color.White),
                ) { Text("Ukázat na mapě") }
            }
            error?.let { Text(it, color = C.HeroSoft, fontSize = 12.sp) }
        }

        // Zastávky
        SectionLabel("Trasa")
        WhiteCard {
            stops.forEachIndexed { i, st ->
                val passed = running && lastPos != null && i < lastPos
                val here = running && lastPos != null && i == lastPos
                val inLeg = fromPos != null && toPos != null && i in fromPos..toPos
                val flags = tt.patFlags[p][i].toInt()
                val sched = tt.depAt(trip, i)
                val arr = tt.arrAt(trip, i)
                Row(
                    Modifier.fillMaxWidth()
                        .clickable { Nav.open(Screen.StopBoard(tt.stopGroup[st])) }
                        .background(if (inLeg) C.Line.copy(alpha = 0.08f) else Color.Transparent)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Časová osa
                    Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier.size(if (here) 14.dp else 10.dp).clip(CircleShape)
                                .background(
                                    when {
                                        here -> C.Delay
                                        passed -> C.InkSoft.copy(alpha = 0.4f)
                                        inLeg -> C.Line
                                        else -> C.Primary
                                    },
                                ),
                        )
                    }
                    Column(Modifier.width(60.dp).padding(start = 8.dp)) {
                        val shown = if (i == stops.lastIndex) arr else sched
                        Text(
                            hmMin(shown), fontSize = 15.sp, fontWeight = if (inLeg) FontWeight.Bold else FontWeight.Medium,
                            color = if (passed) C.InkSoft else C.Ink,
                            textDecoration = if (!passed && running && (delayMin ?: 0) >= 1) TextDecoration.LineThrough else null,
                        )
                        if (!passed && running && (delayMin ?: 0) >= 1) {
                            Text(hmMin(shown + delayMin!!), fontSize = 13.sp, color = C.Warn, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            tt.groupName[tt.stopGroup[st]], fontSize = 15.sp,
                            color = if (passed) C.InkSoft else C.Ink,
                            fontWeight = if (inLeg && (i == fromPos || i == toPos)) FontWeight.Bold else FontWeight.Normal,
                        )
                        val extra = buildList {
                            tt.stopPlatform[st].takeIf { it.isNotBlank() }?.let { add((if (isTrain) "kolej " else "stan. ") + it) }
                            if (i != 0 && i != stops.lastIndex && sched != arr) add("příj. ${hmMin(arr)}")
                            if (flags and 1 != 0 && flags and 2 == 0) add("jen výstup")
                            if (flags and 2 != 0 && flags and 1 == 0) add("jen nástup")
                        }
                        if (extra.isNotEmpty()) Text(extra.joinToString(" · "), fontSize = 12.sp, color = C.InkSoft)
                    }
                }
            }
        }

        SectionLabel("Jízdenka")
        WhiteCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { Tickets.open(ctx, Tickets.PID_LITACKA) }, modifier = Modifier.fillMaxWidth()) { Text("Koupit v PID Lítačce") }
                if (isTrain) OutlinedButton(onClick = { Tickets.open(ctx, Tickets.MUJ_VLAK) }, modifier = Modifier.fillMaxWidth()) { Text("Jízdenka ČD (Můj vlak)", color = C.Ink) }
            }
        }
    }
}

/** Živá odjezdová tabule skupiny zastávek. */
@Composable
fun StopBoardScreen(group: Int) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val tt = rememberTimetable()
    var deps by remember { mutableStateOf<List<GolemioClient.Departure>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(group, tt) {
        val table = tt ?: return@LaunchedEffect
        val ids = table.groupStops[group].map { table.stopId[it] }
        while (true) {
            val r = withContext(Dispatchers.IO) {
                runCatching { GolemioClient.board(prefs.apiKey, ids, minutesAfter = 120, limit = 60, includeCanceled = true).departures }
            }
            r.onSuccess { deps = it; error = null }.onFailure { error = it.message }
            nowMs = System.currentTimeMillis()
            delay(30_000)
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        val name = tt?.groupName?.getOrNull(group) ?: "Zastávka"
        BackHeader(name, "Odjezdy · živě")
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { SearchState.from = PlaceSel(name, group); Nav.clear(); MainNav.goSearch() }, modifier = Modifier.weight(1f)) { Text("Hledat odsud", color = C.Ink) }
            OutlinedButton(onClick = { SearchState.to = PlaceSel(name, group); Nav.clear(); MainNav.goSearch() }, modifier = Modifier.weight(1f)) { Text("Hledat sem", color = C.Ink) }
        }
        error?.let { Text(it, color = C.InkSoft, modifier = Modifier.padding(20.dp)) }
        val list = deps
        if (list == null && error == null) Row(Modifier.padding(20.dp)) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
        if (list != null) {
            Spacer12()
            WhiteCard {
                if (list.isEmpty()) Text("V příštích 2 hodinách nic neodjíždí.", color = C.InkSoft, modifier = Modifier.padding(16.dp))
                val isTrainStop = list.any { it.routeType == 2 }
                list.forEachIndexed { i, d ->
                    val m = ((d.timeMs - nowMs) / 60_000).toInt()
                    val plat = d.platform?.takeIf { it.isNotBlank() }?.let { (if (d.routeType == 2 || isTrainStop) "kol. " else "st. ") + it }
                    DepartureRow(
                        d, listOfNotNull(d.headsign, plat, if (m <= 0) "teď" else "za $m min").joinToString(" · "), i < list.lastIndex,
                    ) { d.tripId?.let { Nav.open(Screen.Trip(it, d.stopId, d.scheduledMs, d.stopId, null)) } }
                }
            }
        }
    }
}

@Composable
private fun Spacer12() = androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))

/** Přepnutí záložky z obrazovek (nastavuje MainActivity). */
object MainNav {
    var goSearch: () -> Unit = {}
}
