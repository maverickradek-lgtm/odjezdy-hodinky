package cz.hodinky.odjezdy.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import cz.hodinky.odjezdy.CommuteScheduler
import cz.hodinky.odjezdy.CommuteWatch
import cz.hodinky.odjezdy.Prefs
import cz.hodinky.odjezdy.WatchShare

/** Spoj čekající na potvrzení přidání (z odkazu nebo QR kódu). */
object SharedImport {
    var pending by mutableStateOf<CommuteWatch?>(null)

    /** Zkusí najít sdílený spoj ve schránce (zkopírovaná zpráva z chatu). */
    fun fromClipboard(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
        val w = WatchShare.parse(text) ?: return false
        pending = w
        return true
    }
}

private fun describe(w: CommuteWatch) =
    "${w.stopName.ifBlank { w.stopIds.firstOrNull() ?: "" }}, odjezd ${w.time.format(CommuteWatch.HHMM)}, ${CommuteWatch.daysText(w.days)}" +
        (if (w.lines.isNotEmpty()) ", linka ${w.lines.joinToString(", ")}" else "")

/** Dialog „Přidat sdílený spoj?“ – zobrazí se po otevření odkazu nebo načtení ze schránky. */
@Composable
fun SharedImportDialog(onAdded: () -> Unit = {}) {
    val ctx = LocalContext.current
    val w = SharedImport.pending ?: return
    AlertDialog(
        onDismissRequest = { SharedImport.pending = null },
        title = { Text("Přidat hlídaný spoj?") },
        text = { Text("„${w.label}“\n${describe(w)}\n\nPo přidání ho najdeš v Nastavení, kde ho můžeš upravit.") },
        confirmButton = {
            TextButton(onClick = {
                Prefs(ctx).addWatch(w)
                CommuteScheduler.schedule(ctx)
                SharedImport.pending = null
                onAdded()
            }) { Text("Přidat") }
        },
        dismissButton = { TextButton(onClick = { SharedImport.pending = null }) { Text("Zrušit") } },
    )
}

/** QR kód a odkaz pro sdílení jednoho spoje. */
@Composable
fun ShareWatchDialog(w: CommuteWatch, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val link = remember(w) { WatchShare.link(w) }
    val qr = remember(link) { qrBitmap(link, 600) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sdílet „${w.label}“") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Image(qr.asImageBitmap(), contentDescription = "QR kód spoje", modifier = Modifier.size(220.dp).background(Color.White).padding(6.dp))
                Text(
                    "Kamarád s aplikací Odjezdy naskenuje kód fotoaparátem a spoj se mu přidá. Na dálku pošli odkaz zprávou.",
                    fontSize = 13.sp, color = C.InkSoft,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val text = "Přidej si můj hlídaný spoj „${w.label}“ (${describe(w)}) do aplikace Odjezdy na hodinky:\n$link\n\n" +
                    "Když odkaz nejde otevřít, zkopíruj celou zprávu a v aplikaci dej Nastavení → Přidat sdílený spoj.\n" +
                    "Aplikaci stáhneš tady: ${AppLinks.DOWNLOAD}"
                ctx.startActivity(
                    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Poslat spoj")
                )
            }) { Text("Poslat odkaz") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zavřít") } },
    )
}

private fun qrBitmap(text: String, size: Int): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size) { i -> if (m[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}
