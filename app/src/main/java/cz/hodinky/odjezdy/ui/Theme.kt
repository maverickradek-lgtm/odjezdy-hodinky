package cz.hodinky.odjezdy.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Barvy podle schváleného návrhu. */
object C {
    val Ground = Color(0xFFEEF2F5)
    val Ink = Color(0xFF0F1B2D)
    val InkSoft = Color(0xFF4A5868)
    val Card = Color(0xFFFFFFFF)
    val Hero = Color(0xFF0F1B2D)
    val HeroTile = Color(0xFF1C2B40)
    val HeroSoft = Color(0xFFB8C4D2)
    val Primary = Color(0xFF0B5C80)
    val Line = Color(0xFF2C7BE5)
    val Delay = Color(0xFFF2A900)
    val OnDelay = Color(0xFF1A1300)
    val AlertBg = Color(0xFFFFF4D6)
    val AlertBorder = Color(0xFFE8C56A)
    val AlertInk = Color(0xFF5C3D00)
    val Ok = Color(0xFF1E7A46)
    val Bad = Color(0xFFB3261E)
    val Divider = Color(0xFFE3E8EE)
}

private val colors = lightColorScheme(
    primary = C.Primary,
    onPrimary = Color.White,
    background = C.Ground,
    onBackground = C.Ink,
    surface = C.Card,
    onSurface = C.Ink,
    surfaceVariant = C.Ground,
    onSurfaceVariant = C.InkSoft,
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
    MaterialTheme(colorScheme = colors, typography = type, content = content)
}
