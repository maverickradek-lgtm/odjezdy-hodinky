package cz.hodinky.odjezdy

import java.time.Instant
import java.time.ZonedDateTime

/** „Stíhám přestup?“ – výpočty bez Androidu (testovatelné). */
object TransferCheck {

    /** Plánovaný příjezd úseku na přestup (den podle odjezdu; přes půlnoc +1 den). */
    fun arrivalMs(w: CommuteWatch, targetMs: Long): Long? {
        val arr = w.arrTime ?: return null
        val dep = Instant.ofEpochMilli(targetMs).atZone(CommuteWatch.ZONE)
        var a = dep.with(arr).withSecond(0).withNano(0)
        if (a.isBefore(dep)) a = a.plusDays(1)
        return a.toInstant().toEpochMilli()
    }

    /** Plánovaný odjezd navazujícího spoje (nejbližší po příjezdu, max. o den později). */
    fun nextDepartureMs(next: CommuteWatch, arrivalMs: Long): Long {
        val arr = Instant.ofEpochMilli(arrivalMs).atZone(CommuteWatch.ZONE)
        var d: ZonedDateTime = arr.with(next.time).withSecond(0).withNano(0)
        // Navazující spoj může odjet i před plánovaným příjezdem (zpožděný vlak nečeká) – hledáme do hodiny zpět.
        if (d.isBefore(arr.minusHours(1))) d = d.plusDays(1)
        return d.toInstant().toEpochMilli()
    }

    /** Rezerva na přestup v minutách (záporná = nestihne). */
    fun marginMin(arrivalMs: Long, delayMin: Int, transferMin: Int, nextDepMs: Long): Int =
        Math.floorDiv(nextDepMs - arrivalMs - (delayMin.coerceAtLeast(0) + transferMin) * 60_000L, 60_000L).toInt()

    private fun hm(ms: Long) = Instant.ofEpochMilli(ms).atZone(CommuteWatch.ZONE).toLocalTime().format(CommuteWatch.HHMM)

    /** Text upozornění, že přestup nevyjde, s náhradou. */
    fun missText(
        first: CommuteWatch, next: CommuteWatch, arrivalMs: Long, delayMin: Int, nextDepMs: Long,
        nextLine: String, alt: GolemioClient.Departure?,
    ): Pair<String, String> {
        val where = next.stopName.ifBlank { next.label }
        val title = "Přestup $where asi nestihneš"
        val body = buildString {
            append("Přijedeš asi ").append(hm(arrivalMs + delayMin * 60_000L)).append(" (+").append(delayMin).append(" min), ")
            append("na přestup potřebuješ ").append(first.transferMin).append(" min, ")
            append(nextLine).append(" odjíždí ").append(hm(nextDepMs)).append(".\n")
            if (alt != null) {
                append("Náhrada: ").append(alt.line).append(' ').append(hm(alt.timeMs))
                if ((alt.delayMin ?: 0) >= 1) append(" (+").append(alt.delayMin).append(')')
                alt.platform?.takeIf { it.isNotBlank() }?.let { append(", kolej ").append(it) }
            } else {
                append("Náhradu v příštích 90 min nevidím – zkus záložku Spojení.")
            }
        }
        return title to body
    }
}
