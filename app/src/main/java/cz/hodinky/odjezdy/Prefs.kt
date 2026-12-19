package cz.hodinky.odjezdy

import android.content.Context
import android.content.SharedPreferences

/** Nastavení aplikace uložené v telefonu (SharedPreferences). */
class Prefs(val sp: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("odjezdy", Context.MODE_PRIVATE))

    init {
        migrateDefaults()
    }

    /**
     * Uložené nastavení se nikdy nepřepisuje výchozími hodnotami z nové verze:
     * - Kdo aplikaci už používal (cokoli uloženo), tomu se jednou natrvalo uloží spoje tak,
     *   jak je dosud viděl (včetně starých výchozích ranní/odpolední vlak), aby je změna výchozích
     *   hodnot v budoucnu neovlivnila.
     * - Nový uživatel dostane jen jeden vypnutý vzorový spoj k úpravě.
     */
    private fun migrateDefaults() {
        if (sp.getInt("defaults_v", 0) >= DEFAULTS_VERSION) return
        val existing = sp.all.keys.any { it != "defaults_v" }
        val e = sp.edit()
        if (existing) {
            val ids = watchIds()
            ids.forEach { saveWatch(watch(it, CommuteWatch.legacyDefaults(it))) }
            e.putString("watch_ids", ids.joinToString(","))
        } else {
            saveWatch(CommuteWatch.sample(0))
            e.putString("watch_ids", "0")
        }
        e.putInt("defaults_v", DEFAULTS_VERSION).commit()
    }

    var apiKey: String
        get() = sp.getString("api_key", "") ?: ""
        set(v) = sp.edit().putString("api_key", v.trim()).apply()

    /** Okruh hledání zastávek v metrech. */
    var radius: Int
        get() = sp.getInt("radius", 500)
        set(v) = sp.edit().putInt("radius", v).apply()

    /** Kolik nejbližších zastávek zobrazit. */
    var maxStops: Int
        get() = sp.getInt("max_stops", 2)
        set(v) = sp.edit().putInt("max_stops", v).apply()

    /** Kolik odjezdů na jednu zastávku. */
    var perStop: Int
        get() = sp.getInt("per_stop", 4)
        set(v) = sp.edit().putInt("per_stop", v).apply()

    /** Jak dlouho po spuštění obnovovat (minuty). */
    var durationMin: Int
        get() = sp.getInt("duration_min", 10)
        set(v) = sp.edit().putInt("duration_min", v).apply()

    /** Interval obnovení v sekundách. */
    var intervalSec: Int
        get() = sp.getInt("interval_sec", 60)
        set(v) = sp.edit().putInt("interval_sec", v).apply()

    /**
     * true = při každém obnovení notifikaci smazat a poslat znovu (hodinky ji pak určitě dostanou, ale zavibrují).
     * false = jen tiše přepsat (méně rušivé, ale Mi Fitness nemusí změnu přeposlat).
     */
    var repostEachTime: Boolean
        get() = sp.getBoolean("repost", true)
        set(v) = sp.edit().putBoolean("repost", v).apply()

    /** Vzhled: "system", "light" nebo "dark". */
    var theme: String
        get() = sp.getString("theme", "system") ?: "system"
        set(v) = sp.edit().putString("theme", v).apply()

    /** Vzhled widgetu: "light", "dark" nebo "clear" (průhledný). */
    var widgetStyle: String
        get() = sp.getString("widget_style", "light") ?: "light"
        set(v) = sp.edit().putString("widget_style", v).apply()

    /** Připomenutí na hodinky X minut před odjezdem. */
    var reminderMin: Int
        get() = sp.getInt("reminder_min", 10)
        set(v) = sp.edit().putInt("reminder_min", v).apply()

    /** Hlásit změnu zpoždění od Y minut. */
    var delayStepMin: Int
        get() = sp.getInt("delay_step_min", 3)
        set(v) = sp.edit().putInt("delay_step_min", v).apply()

    /** Jedna zpráva na spoj, která se přepisuje (místo nových zpráv do historie hodinek). */
    var singleMessage: Boolean
        get() = sp.getBoolean("single_message", false)
        set(v) = sp.edit().putBoolean("single_message", v).apply()

    /** Instalovat nové verze automaticky na pozadí. */
    var autoUpdate: Boolean
        get() = sp.getBoolean("auto_update", true)
        set(v) = sp.edit().putBoolean("auto_update", v).apply()

    var showMetro: Boolean
        get() = sp.getBoolean("t_metro", true)
        set(v) = sp.edit().putBoolean("t_metro", v).apply()
    var showTram: Boolean
        get() = sp.getBoolean("t_tram", true)
        set(v) = sp.edit().putBoolean("t_tram", v).apply()
    var showBus: Boolean
        get() = sp.getBoolean("t_bus", true)
        set(v) = sp.edit().putBoolean("t_bus", v).apply()
    var showTrain: Boolean
        get() = sp.getBoolean("t_train", true)
        set(v) = sp.edit().putBoolean("t_train", v).apply()
    var showOther: Boolean
        get() = sp.getBoolean("t_other", true)
        set(v) = sp.edit().putBoolean("t_other", v).apply()

    /** Poslední vygenerovaný text (pro náhled v aplikaci). */
    var lastText: String
        get() = sp.getString("last_text", "") ?: ""
        set(v) = sp.edit().putString("last_text", v).apply()

    /** GTFS route_type: 0 tramvaj, 1 metro, 2 vlak, 3 autobus, 11 trolejbus, ostatní (přívoz, lanovka). */
    fun allowsRouteType(type: Int): Boolean = when (type) {
        0 -> showTram
        1 -> showMetro
        2 -> showTrain
        3, 11 -> showBus
        else -> showOther
    }

    fun watch(i: Int, d: CommuteWatch = CommuteWatch.defaults(i)): CommuteWatch {
        val k = "w${i}_"
        return CommuteWatch(
            index = i,
            enabled = sp.getBoolean(k + "enabled", d.enabled),
            label = sp.getString(k + "label", d.label) ?: d.label,
            stopIds = (sp.getString(k + "stops", null) ?: d.stopIds.joinToString(","))
                .split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() },
            time = CommuteWatch.parseTime(sp.getString(k + "time", null) ?: "") ?: d.time,
            lines = (sp.getString(k + "lines", null) ?: d.lines.joinToString(","))
                .split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() },
            headsignInclude = sp.getString(k + "incl", d.headsignInclude) ?: "",
            headsignExclude = sp.getString(k + "excl", d.headsignExclude) ?: "",
            leadMin = sp.getInt(k + "lead", d.leadMin),
            days = sp.getString(k + "days", null)?.let { str ->
                str.mapNotNull { c -> c.digitToIntOrNull()?.takeIf { it in 1..7 }?.let { java.time.DayOfWeek.of(it) } }.toSet()
            } ?: d.days,
            stopName = sp.getString(k + "stopname", d.stopName) ?: "",
            skipHolidays = sp.getBoolean(k + "noholiday", d.skipHolidays),
            walkMin = sp.getInt(k + "walk", d.walkMin),
            nextWatch = sp.getInt(k + "next", d.nextWatch),
            arrTime = sp.getString(k + "arr", null)?.let { CommuteWatch.parseTime(it) } ?: d.arrTime,
            transferMin = sp.getInt(k + "transfer", d.transferMin),
        )
    }

    fun saveWatch(w: CommuteWatch) {
        val k = "w${w.index}_"
        sp.edit()
            .putBoolean(k + "enabled", w.enabled)
            .putString(k + "label", w.label)
            .putString(k + "stops", w.stopIds.joinToString(","))
            .putString(k + "time", w.time.format(CommuteWatch.HHMM))
            .putString(k + "lines", w.lines.joinToString(","))
            .putString(k + "incl", w.headsignInclude)
            .putString(k + "excl", w.headsignExclude)
            .putInt(k + "lead", w.leadMin)
            .putString(k + "days", w.days.map { it.value }.sorted().joinToString(""))
            .putString(k + "stopname", w.stopName)
            .putBoolean(k + "noholiday", w.skipHolidays)
            .putInt(k + "walk", w.walkMin)
            .putInt(k + "next", w.nextWatch)
            .putString(k + "arr", w.arrTime?.format(CommuteWatch.HHMM) ?: "")
            .putInt(k + "transfer", w.transferMin)
            .apply()
    }

    /** Pořadová čísla hlídaných spojů (výchozí dva: ráno a odpoledne). */
    fun watchIds(): List<Int> =
        (sp.getString("watch_ids", null) ?: "0,1").split(',').mapNotNull { it.trim().toIntOrNull() }.distinct()

    fun hasWatch(i: Int): Boolean = i in watchIds()

    fun watches(): List<CommuteWatch> {
        loadPause()
        return watchIds().map { watch(it) }
    }

    /** Přeskočený den a dovolená (společné pro všechny hlídané spoje). */
    var pause: DaysOff.Pause
        get() = loadPause()
        set(v) {
            sp.edit().putString("skip_date", v.skipDate?.toString() ?: "")
                .putString("pause_until", v.pauseUntil?.toString() ?: "").apply()
            DaysOff.pause = v
        }

    private fun loadPause(): DaysOff.Pause {
        fun date(key: String) = sp.getString(key, "")?.takeIf { it.isNotBlank() }?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
        return DaysOff.Pause(date("skip_date"), date("pause_until")).also { DaysOff.pause = it }
    }

    /** Přidá nový hlídaný spoj a vrátí ho (uložený). */
    fun addWatch(template: CommuteWatch? = null): CommuteWatch {
        val ids = watchIds()
        val id = (ids.maxOrNull() ?: -1) + 1
        val w = (template ?: CommuteWatch.defaults(id)).copy(index = id)
        // Vymazat případné zbytky po dříve smazaném spoji se stejným číslem.
        clearWatch(id)
        saveWatch(w)
        sp.edit().putString("watch_ids", (ids + id).joinToString(",")).apply()
        return w
    }

    fun deleteWatch(i: Int) {
        sp.edit().putString("watch_ids", watchIds().filter { it != i }.joinToString(",")).apply()
        clearWatch(i)
    }

    private fun clearWatch(i: Int) {
        val k = "w${i}_"
        val e = sp.edit()
        sp.all.keys.filter { it.startsWith(k) }.forEach { e.remove(it) }
        e.apply()
    }

    companion object {
        const val DEFAULTS_VERSION = 1
    }
}
