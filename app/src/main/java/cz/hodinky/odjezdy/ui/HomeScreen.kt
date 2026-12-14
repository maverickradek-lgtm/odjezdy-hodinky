package cz.hodinky.odjezdy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.app.DatePickerDialog
import cz.hodinky.odjezdy.CommuteRepository
import cz.hodinky.odjezdy.CommuteScheduler
import cz.hodinky.odjezdy.DaysOff
import java.time.LocalDate
import cz.hodinky.odjezdy.CommuteService
import cz.hodinky.odjezdy.CommuteStatus
import cz.hodinky.odjezdy.CommuteWatch
import cz.hodinky.odjezdy.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HomeScreen(onOpenSettings: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var status by remember { mutableStateOf<CommuteStatus?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }

    // Obnovuj každých 30 s, dokud je obrazovka otevřená.
    LaunchedEffect(reload) {
        while (true) {
            loading = true
            status = withContext(Dispatchers.IO) { CommuteRepository.loadCurrent(ctx) }
            loading = false
            nowMs = System.currentTimeMillis()
            delay(30_000)
        }
    }

    val now = ZonedDateTime.now(CommuteWatch.ZONE)
    val dateText = now.format(DateTimeFormatter.ofPattern("EEEE d. M. · H:mm", Locale.forLanguageTag("cs")))
        .replaceFirstChar { it.uppercase() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(dateText, fontSize = 13.sp, color = C.InkSoft, fontWeight = FontWeight.Medium)
                Text(status?.watch?.label ?: "Můj vlak", style = MaterialTheme.typography.headlineMedium)
            }
            if (loading) CircularProgressIndicator(Modifier.padding(12.dp).height(22.dp), strokeWidth = 2.dp)
            else IconButton(onClick = { reload++ }) { Icon(Icons.Filled.Refresh, contentDescription = "Obnovit") }
        }

        if (prefs.apiKey.isNotBlank()) PauseControls(prefs, nowMs) { reload++ }

        val s = status
        when {
            prefs.apiKey.isBlank() -> {
                EmptyState("Vítej! Začni API klíčem", "Živá data potřebují bezplatný klíč Golemio. Návod ukáže, kde ho získáš.", "Otevřít návod") { Nav.open(Screen.Guide) }
                TextButton(onClick = onOpenSettings, modifier = Modifier.padding(horizontal = 12.dp)) { Text("Klíč už mám – do Nastavení") }
            }
            s == null && !loading -> EmptyState("Žádný hlídaný spoj", "Zapni nebo přidej spoj v Nastavení.", "Otevřít nastavení", onOpenSettings)
            s == null -> Spacer(Modifier.height(200.dp))
            else -> {
                HeroCard(s, nowMs)
                val tr = s.train
                if (tr?.tripId != null) {
                    TextButton(onClick = { Nav.open(Screen.Trip(tr.tripId, tr.stopId, tr.scheduledMs, tr.stopId, null)) }, modifier = Modifier.padding(horizontal = 12.dp)) {
                        Text("Detail vlaku a poloha ›")
                    }
                }
                if (s.error != null) {
                    Spacer(Modifier.height(12.dp))
                    AlertCard("Nepodařilo se načíst data", s.error)
                }
                s.alerts.take(3).forEach {
                    Spacer(Modifier.height(12.dp))
                    val (title, text) = splitAlert(it)
                    AlertCard(title, text)
                }
                if (s.next.isNotEmpty()) {
                    SectionLabel("Další vlaky")
                    WhiteCard {
                        s.next.forEachIndexed { i, d ->
                            DepartureRow(d, listOfNotNull(d.headsign, d.platform?.let { "kolej $it" }).joinToString(" · "), i < s.next.lastIndex) {
                                d.tripId?.let { Nav.open(Screen.Trip(it, d.stopId, d.scheduledMs, d.stopId, null)) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { CommuteService.sendOnce(ctx, s.watch.index) }, modifier = Modifier.padding(horizontal = 12.dp)) {
                    Text("Poslat na hodinky")
                }
                val stats = remember(s.watch.index, nowMs) {
                    cz.hodinky.odjezdy.History.stats(
                        cz.hodinky.odjezdy.History.load(ctx, s.watch.index),
                        java.time.LocalDate.now(CommuteWatch.ZONE).minusDays(30),
                    )
                }
                SectionLabel("Spolehlivost za 30 dní")
                WhiteCard {
                    Text(
                        if (stats == null) "Zatím žádná data – statistika se plní s každým hlídáním."
                        else "${stats.count}× hlídáno · průměrně +${"%.1f".format(Locale.forLanguageTag("cs"), stats.avgDelay)} min · " +
                            "včas ${stats.onTimePct} % · nejhůř +${stats.maxDelay} min" +
                            (if (stats.canceled > 0) " · zrušen ${stats.canceled}×" else ""),
                        fontSize = 14.sp, color = C.InkSoft, modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

/** Svátek / přeskočený den / dovolená: stav a tlačítka. */
@Composable
private fun PauseControls(prefs: Prefs, nowMs: Long, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val today = remember(nowMs, tick) { ZonedDateTime.now(CommuteWatch.ZONE) }
    val pause = remember(nowMs, tick) { prefs.pause }
    val off = remember(nowMs, tick) { CommuteScheduler.todayOff(prefs, today) }
    val hasToday = remember(nowMs, tick) { prefs.watches().any { it.enabled && it.stopIds.isNotEmpty() && today.dayOfWeek in it.days } }
    val date = today.toLocalDate()
    val paused = pause.pauseUntil?.takeIf { !it.isBefore(date) }

    fun changed(p: DaysOff.Pause) {
        prefs.pause = p
        if (CommuteScheduler.todayOff(prefs) != null) CommuteService.stop(ctx)
        CommuteScheduler.schedule(ctx)
        tick++
        onChanged()
    }

    if (off != null) {
        Spacer(Modifier.height(8.dp))
        AlertCard("Dnes se nehlídá", off.replaceFirstChar { it.uppercase() } + ". Hlídání se samo vrátí další den podle plánu.")
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        if (pause.skipDate == date) {
            TextButton(onClick = { changed(pause.copy(skipDate = null)) }) { Text("Zrušit přeskočení") }
        } else if (hasToday && off == null) {
            TextButton(onClick = { changed(pause.copy(skipDate = date)) }) { Text("Přeskočit dnešek") }
        }
        if (paused != null) {
            TextButton(onClick = { changed(pause.copy(pauseUntil = null)) }) {
                Text("Zrušit pauzu do ${paused.format(DateTimeFormatter.ofPattern("d. M."))}")
            }
        } else {
            TextButton(onClick = {
                DatePickerDialog(ctx, { _, y, m, d ->
                    changed(pause.copy(pauseUntil = LocalDate.of(y, m + 1, d)))
                }, date.year, date.monthValue - 1, date.dayOfMonth).apply {
                    setTitle("Dovolená – nehlídat do")
                    datePicker.minDate = System.currentTimeMillis()
                }.show()
            }) { Text("Dovolená…") }
        }
    }
}

/** „Na S9: Porucha …“ → titulek a text. */
private fun splitAlert(a: String): Pair<String, String> {
    val i = a.indexOf(": ")
    return if (a.startsWith("Na ") && i > 0) ("Mimořádnost " + a.substring(0, i).lowercase()) to a.substring(i + 2)
    else "Upozornění" to a
}

@Composable
private fun HeroCard(s: CommuteStatus, nowMs: Long) {
    val t = s.train
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
            .clip(RoundedCornerShape(24.dp)).background(C.Hero).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LineBadge(t?.line ?: s.watch.lines.firstOrNull() ?: "vlak", t?.routeType ?: 2, big = true)
            Text(t?.tripName ?: "", color = C.HeroSoft, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp).weight(1f))
            if (t != null) DelayPill(t)
        }
        if (t == null) {
            Text(hm(s.targetMs), color = androidx.compose.ui.graphics.Color.White, fontSize = 56.sp, fontWeight = FontWeight.Bold)
            Text("Vlak zatím není na tabuli odjezdů. Čas podle nastavení.", color = C.HeroSoft, fontSize = 14.sp)
            return@Column
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(hm(t.timeMs), color = androidx.compose.ui.graphics.Color.White, fontSize = 64.sp, fontWeight = FontWeight.Bold, lineHeight = 64.sp)
            if (s.delayMin >= 1) {
                Text(
                    hm(t.scheduledMs), color = C.HeroSoft, fontSize = 16.sp, textDecoration = TextDecoration.LineThrough,
                    modifier = Modifier.padding(start = 12.dp, bottom = 10.dp),
                )
            }
        }
        Text("${stopName(s.watch)} → ${t.headsign}", color = androidx.compose.ui.graphics.Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        val mins = ((t.timeMs - nowMs) / 60_000).toInt()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("Odjezd za", when { t.canceled -> "—"; mins <= 0 -> "teď"; mins >= 90 -> "${mins / 60} h"; else -> "$mins min" }, Modifier.weight(1f))
            Tile("Kolej", t.platform ?: "—", Modifier.weight(1f))
            Tile("Plán", hm(t.scheduledMs), Modifier.weight(1f))
        }
        if (!t.canceled) cz.hodinky.odjezdy.CommuteFormatter.leaveText(s.watch, t, nowMs, s.next)?.let {
            Text(it, color = androidx.compose.ui.graphics.Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(
            when {
                t.delayKnown -> "Živá data · aktualizováno ${hm(s.updatedMs)}"
                t.estimateNote != null -> t.estimateNote
                else -> "Vlak zatím nejede, zpoždění se ukáže po výjezdu"
            },
            color = C.HeroSoft, fontSize = 13.sp,
        )
    }
}

private fun stopName(w: CommuteWatch): String = when {
    w.stopName.isNotBlank() -> w.stopName
    w.stopIds.firstOrNull() == "U1863Z301" -> "Mirošovice"
    w.stopIds.firstOrNull() == "U142Z301" -> "Praha hl. n."
    else -> w.label
}

@Composable
private fun Tile(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(C.HeroTile).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(label, color = C.HeroSoft, fontSize = 12.sp)
        Text(value, color = androidx.compose.ui.graphics.Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
fun EmptyState(title: String, text: String, action: String, onAction: () -> Unit) {
    WhiteCard(Modifier.padding(top = 12.dp)) {
        Column(Modifier.padding(20.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, color = C.InkSoft, modifier = Modifier.padding(top = 4.dp))
            TextButton(onClick = onAction, modifier = Modifier.padding(top = 8.dp)) { Text(action) }
        }
    }
}
