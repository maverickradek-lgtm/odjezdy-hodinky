package cz.hodinky.odjezdy.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Barvy podle schváleného návrhu, ve světlé i tmavé variantě.
 * [dark] je stav Compose – změna okamžitě překreslí celou aplikaci.
 */
object C {
    /** "system", "light" nebo "dark" (uloženo v Prefs.theme). */
    var mode by mutableStateOf("system")
    /** Tmavý režim systému – nastavuje aktivita při vytvoření. */
    var systemDark by mutableStateOf(false)
    val dark: Boolean get() = when (mode) { "dark" -> true; "light" -> false; else -> systemDark }

    private fun pick(light: Long, darkC: Long) = Color(if (dark) darkC else light)

    val Ground get() = pick(0xFFEEF2F5, 0xFF0A111B)
    val Ink get() = pick(0xFF0F1B2D, 0xFFE8EEF5)
    val InkSoft get() = pick(0xFF4A5868, 0xFF9AA8B8)
    val Card get() = pick(0xFFFFFFFF, 0xFF16202D)
    val Hero get() = pick(0xFF0F1B2D, 0xFF1A2A42)
    val HeroTile get() = pick(0xFF1C2B40, 0xFF243651)
    val HeroSoft get() = pick(0xFFB8C4D2, 0xFFB8C4D2)
    val Primary get() = pick(0xFF0B5C80, 0xFF2B8FC0)
    val Line get() = pick(0xFF2C7BE5, 0xFF2C7BE5)
    val Delay get() = pick(0xFFF2A900, 0xFFF2A900)
    val OnDelay get() = pick(0xFF1A1300, 0xFF1A1300)
    val AlertBg get() = pick(0xFFFFF4D6, 0xFF33290F)
    val AlertBorder get() = pick(0xFFE8C56A, 0xFF6B5520)
    val AlertInk get() = pick(0xFF5C3D00, 0xFFF3D592)
    val Warn get() = pick(0xFF8A5A00, 0xFFF2B440)
    val Ok get() = pick(0xFF1E7A46, 0xFF4CC07D)
    val Bad get() = pick(0xFFB3261E, 0xFFF2867E)
    val Divider get() = pick(0xFFE3E8EE, 0xFF263243)
}

private fun scheme() = (if (C.dark) darkColorScheme() else lightColorScheme()).copy(
    primary = C.Primary,
    onPrimary = Color.White,
    background = C.Ground,
    onBackground = C.Ink,
    surface = C.Card,
    onSurface = C.Ink,
    surfaceVariant = C.Ground,
    onSurfaceVariant = C.InkSoft,
    outline = C.InkSoft,
    error = C.Bad,
)

private val type = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 15.sp),
    bodySmall = TextStyle(fontSize = 13.sp),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp),
)

@Composable
fun OdjezdyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme(), typography = type, content = content)
}
