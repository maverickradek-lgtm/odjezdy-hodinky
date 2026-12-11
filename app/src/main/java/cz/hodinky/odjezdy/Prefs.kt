package cz.hodinky.odjezdy

import android.content.Context
import android.content.SharedPreferences

/** Nastavení aplikace uložené v telefonu (SharedPreferences). */
class Prefs(context: Context) {
    val sp: SharedPreferences =
        context.getSharedPreferences("odjezdy", Context.MODE_PRIVATE)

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

    fun watch(i: Int): CommuteWatch {
        val d = CommuteWatch.defaults(i)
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
            .apply()
    }

    fun watches(): List<CommuteWatch> = (0 until CommuteWatch.COUNT).map { watch(it) }
}
