package cz.hodinky.odjezdy

import android.content.Context
import org.json.JSONObject

/** Záloha nastavení do souboru (hlídané spoje, předvolby; API klíč jen na přání). */
object Backup {
    private const val KEY = "api_key"

    /** Převod hodnot nastavení na JSON; typ se ukládá, aby šel přesně obnovit. */
    fun toJson(values: Map<String, *>, includeApiKey: Boolean): String {
        val prefs = JSONObject()
        for ((k, v) in values.toSortedMap()) {
            if (k == KEY && !includeApiKey) continue
            val t = when (v) {
                is String -> "s"; is Int -> "i"; is Long -> "l"; is Boolean -> "b"; is Float -> "f"
                else -> continue
            }
            prefs.put(k, JSONObject().put("t", t).put("v", v))
        }
        return JSONObject().put("app", "odjezdy").put("version", 1).put("prefs", prefs).toString(2)
    }

    /** Načte zálohu; neplatný soubor vyhodí výjimku se srozumitelnou zprávou. */
    fun fromJson(text: String): Map<String, Any> {
        val root = runCatching { JSONObject(text) }.getOrElse { throw IllegalArgumentException("Soubor není záloha Odjezdů") }
        if (root.optString("app") != "odjezdy") throw IllegalArgumentException("Soubor není záloha Odjezdů")
        val prefs = root.getJSONObject("prefs")
        val out = LinkedHashMap<String, Any>()
        for (k in prefs.keys()) {
            val o = prefs.getJSONObject(k)
            out[k] = when (o.getString("t")) {
                "s" -> o.getString("v")
                "i" -> o.getInt("v")
                "l" -> o.getLong("v")
                "b" -> o.getBoolean("v")
                "f" -> o.getDouble("v").toFloat()
                else -> continue
            }
        }
        return out
    }

    fun export(ctx: Context, includeApiKey: Boolean): String = toJson(Prefs(ctx).sp.all, includeApiKey)

    /** Obnoví nastavení ze zálohy (přepíše uložené hodnoty) a naplánuje hlídání. Vrací počet hlídaných spojů. */
    fun import(ctx: Context, text: String): Int {
        val values = fromJson(text)
        val prefs = Prefs(ctx)
        val e = prefs.sp.edit()
        // Spoje ze zálohy nahradí současné (aby nezůstaly staré navíc).
        prefs.sp.all.keys.filter { it.matches(Regex("w\\d+_.*")) }.forEach { e.remove(it) }
        for ((k, v) in values) when (v) {
            is String -> e.putString(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v)
            is Boolean -> e.putBoolean(k, v); is Float -> e.putFloat(k, v)
        }
        e.commit()
        CommuteScheduler.schedule(ctx)
        return prefs.watchIds().size
    }
}
