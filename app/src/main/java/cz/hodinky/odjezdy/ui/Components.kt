package cz.hodinky.odjezdy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.hodinky.odjezdy.CommuteWatch
import cz.hodinky.odjezdy.GolemioClient
import java.time.Instant

fun hm(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(CommuteWatch.ZONE).toLocalTime().format(CommuteWatch.HHMM)

/** Barva odznaku linky podle typu dopravy. */
fun lineColor(line: String, routeType: Int): Pair<Color, Color> = when {
    routeType == 1 && line == "A" -> Color(0xFF00A562) to Color.White
    routeType == 1 && line == "B" -> Color(0xFFF8B322) to Color(0xFF1A1300)
    routeType == 1 && line == "C" -> Color(0xFFCF003D) to Color.White
    routeType == 0 -> Color(0xFF7A2E8C) to Color.White
    routeType == 3 || routeType == 11 -> Color(0xFF00788A) to Color.White
    else -> C.Line to Color.White
}

@Composable
fun LineBadge(line: String, routeType: Int = 2, big: Boolean = false) {
    val (bg, fg) = lineColor(line, routeType)
    Text(
        line,
        color = fg,
        fontWeight = FontWeight.Bold,
        fontSize = if (big) 14.sp else 13.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = if (big) 10.dp else 8.dp, vertical = if (big) 4.dp else 3.dp),
    )
}

@Composable
fun Pill(text: String, bg: Color, fg: Color) {
    Text(
        text, color = fg, fontWeight = FontWeight.Bold, fontSize = 13.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun DelayPill(d: GolemioClient.Departure) {
    val delay = d.delayMin ?: 0
    when {
        d.canceled -> Pill("zrušen", C.Bad, Color.White)
        !d.delayKnown && d.estimateNote != null && delay >= 1 -> Pill("odhad +$delay", C.Delay, C.OnDelay)
        !d.delayKnown && d.estimateNote != null -> Pill("asi včas", C.Ok, Color.White)
        !d.delayKnown -> Pill("bez polohy", C.HeroTile, C.HeroSoft)
        delay >= 1 -> Pill("+$delay min", C.Delay, C.OnDelay)
        else -> Pill("včas", C.Ok, Color.White)
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(
        text.uppercase(), style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
        color = C.InkSoft, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp),
    )
}

@Composable
fun AlertCard(title: String, text: String) {
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(C.AlertBg)
            .border(1.dp, C.AlertBorder, RoundedCornerShape(18.dp))
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Filled.Warning, contentDescription = null, tint = C.Warn, modifier = Modifier.size(22.dp))
        Column {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = C.AlertInk)
            Text(text, fontSize = 14.sp, color = C.AlertInk, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
fun WhiteCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(C.Card)
    ) { content() }
}

/** Řádek s odjezdem v seznamu. */
@Composable
fun DepartureRow(d: GolemioClient.Departure, subtitle: String, showDivider: Boolean, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineBadge(d.line, d.routeType)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(hm(d.timeMs), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                if ((d.delayMin ?: 0) >= 1) {
                    Text(
                        hm(d.scheduledMs), fontSize = 13.sp, color = C.InkSoft,
                        textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            Text(subtitle, fontSize = 13.sp, color = C.InkSoft, maxLines = 1)
        }
        val delay = d.delayMin ?: 0
        Text(
            when { d.canceled -> "zrušen"; !d.delayKnown -> "jízdní řád"; delay >= 1 -> "+$delay min"; else -> "včas" },
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            color = when { d.canceled -> C.Bad; !d.delayKnown -> C.InkSoft; delay >= 1 -> C.Warn; else -> C.Ok },
        )
    }
    if (showDivider) androidx.compose.material3.HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = C.Divider)
}
