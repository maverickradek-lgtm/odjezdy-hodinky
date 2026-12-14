package cz.hodinky.odjezdy.ui

import androidx.compose.runtime.mutableStateListOf
import cz.hodinky.odjezdy.route.Journey

/** Obrazovky otevírané „nad“ záložkami (detail spoje, spojení, tabule). */
sealed class Screen {
    /** Detail spoje. [refStopId] + [refScheduledMs] určují den jízdy (když chybí, bere se dnešek). */
    data class Trip(
        val tripId: String,
        val refStopId: String? = null,
        val refScheduledMs: Long? = null,
        val fromStopId: String? = null,
        val toStopId: String? = null,
    ) : Screen()

    data class JourneyDetail(val journey: Journey) : Screen()
    data class StopBoard(val group: Int) : Screen()
    data object Guide : Screen()
}

object Nav {
    val stack = mutableStateListOf<Screen>()
    fun open(s: Screen) { stack.add(s) }
    fun back(): Boolean = if (stack.isEmpty()) false else { stack.removeAt(stack.lastIndex); true }
    fun clear() = stack.clear()
}
