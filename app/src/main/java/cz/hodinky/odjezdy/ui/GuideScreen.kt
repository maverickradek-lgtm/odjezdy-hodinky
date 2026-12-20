package cz.hodinky.odjezdy.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.hodinky.odjezdy.BuildConfig
import cz.hodinky.odjezdy.Tickets

/** Odkazy na projekt na GitHubu. */
object AppLinks {
    private val repo = BuildConfig.UPDATE_REPO.ifBlank { "maverickradek-lgtm/odjezdy-hodinky" }
    val README = "https://github.com/$repo#readme"
    val DOWNLOAD = "https://github.com/$repo/releases/latest"
    const val GOLEMIO_KEYS = "https://api.golemio.cz/api-keys"

    /** Systémové „Sdílet“ s odkazem na stažení aplikace. */
    fun shareApp(ctx: Context) {
        val text = "Odjezdy na hodinky – živé odjezdy a zpoždění PID, hlídání pravidelného vlaku/busu " +
            "s upozorněním do telefonu i chytrých hodinek (Android, zdarma).\nStažení: $DOWNLOAD\nNávod: $README"
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Aplikace Odjezdy na hodinky")
            .putExtra(Intent.EXTRA_TEXT, text)
        ctx.startActivity(Intent.createChooser(send, "Sdílet aplikaci").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Krátký návod pro nové uživatele (celý je v README na GitHubu). */
@Composable
fun GuideScreen() {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        BackHeader("Návod")
        Step(
            "1. API klíč Golemio (zdarma)",
            "Živá data o odjezdech poskytuje Golemio (datová platforma Prahy). Zaregistruj se e-mailem na api.golemio.cz, " +
                "potvrď registraci a v sekci API klíče si vygeneruj klíč. Zkopíruj ho a vlož v Nastavení → Data → API klíč Golemio.",
        )
        OutlinedButton(onClick = { Tickets.openUrl(ctx, AppLinks.GOLEMIO_KEYS) }, modifier = Modifier.padding(horizontal = 16.dp)) {
            Text("Otevřít api.golemio.cz", color = C.Ink)
        }
        Step(
            "2. Hlídaný spoj",
            "V Nastavení uprav vzorový spoj nebo přidej nový: vyber zastávku podle názvu, čas odjezdu a dny. " +
                "Pro vlak stačí linka (např. S9) a směr „Jede přes / do“. Spoj s přestupy přidáš ze záložky Spojení tlačítkem „Hlídat tento spoj“. Spoj zapni přepínačem.",
        )
        Step(
            "3. Aby hlídání fungovalo na pozadí",
            "Povol upozornění. V informacích o aplikaci nastav baterii na „Bez omezení“ a povol automatické spouštění " +
                "(Xiaomi, realme, OPPO, Samsung to jinak po chvíli vypínají). Stav ukazuje Nastavení → Kontrola.",
        )
        Step(
            "4. Hodinky",
            "Aplikace posílá běžná upozornění. Na hodinky je přepošle jejich aplikace (Mi Fitness, Zepp, Galaxy Wearable…) – " +
                "stačí tam povolit upozornění z aplikace „Odjezdy“.",
        )
        Step(
            "Co chodí na hodinky",
            "Začátek hlídání, připomenutí před odjezdem a změny (zrušení, kolej, zpoždění). Jinak je ticho – to je záměr. " +
                "Každá zpráva zůstává v historii hodinek; když chceš jen poslední stav, zapni v Nastavení „Přepisovat jednu zprávu“.",
        )
        Step(
            "Přestupy",
            "Spojení s přestupem najdi v záložce Spojení a v detailu dej „Hlídat tento spoj“. Úseky se propojí: když první spoj nabere " +
                "zpoždění a přestup nestihneš, přijde upozornění s náhradním spojem.",
        )
        Step(
            "Sdílení spoje",
            "V Nastavení u spoje dej Upravit → Sdílet. Kamarád naskenuje QR kód fotoaparátem, nebo mu pošli odkaz. Když odkaz nejde " +
                "otevřít, ať zkopíruje celou zprávu a dá Nastavení → „Přidat sdílený spoj“. Sdílí se jen spoj, ne API klíč.",
        )
        Step(
            "Svátky, dovolená, čas odchodu",
            "O státních svátcích se nehlídá. Na úvodní obrazovce můžeš přeskočit dnešek nebo nastavit dovolenou. " +
                "U spoje vyplň „Cestu na zastávku“ a aplikace ti řekne, kdy vyrazit.",
        )
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { Tickets.openUrl(ctx, AppLinks.README) }, modifier = Modifier.fillMaxWidth()) { Text("Celý návod na GitHubu") }
            OutlinedButton(onClick = { AppLinks.shareApp(ctx) }, modifier = Modifier.fillMaxWidth()) { Text("Sdílet aplikaci", color = C.Ink) }
        }
    }
}

@Composable
private fun Step(title: String, text: String) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(text, fontSize = 14.sp, color = C.InkSoft)
    }
}
