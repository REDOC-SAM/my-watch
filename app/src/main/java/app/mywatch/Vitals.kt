package app.mywatch

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId

/** Stress and blood oxygen for each of the seven days the pages show; null where the watch recorded none. */
internal class VitalsWeek(val stress: List<Vitals.Sum?>, val oxygenDay: List<Vitals.Sum?>, val oxygenNight: List<Vitals.Sum?>)
internal object VitalsLive { var week by mutableStateOf<VitalsWeek?>(null) }

private const val HALF_HOUR = 1800
private const val DAY = 86400L

internal fun readVitals(c: Context, days: List<Body.Day>): VitalsWeek {
    val z = ZoneId.systemDefault(); val now = System.currentTimeMillis() / 1000
    fun start(d: LocalDate) = d.atStartOfDay(z).toEpochSecond()
    val first = start(days.first().date.minusDays(14))
    val stress = VitalsStore.stress(c, first, now + 60)
    val oxygen = if (Vitals.SHOW_OXYGEN) Store.get(c).minutes(first, now + 60).filter { it.spo2 > 0 }.map { Vitals.Reading(it.time, it.spo2) } else emptyList()
    fun known(s: Vitals.Sum) = s.takeIf { it.count > 0 }
    // a day that isn't over is held against the same hours of the days before it
    fun day(all: List<Vitals.Reading>, d: LocalDate): Vitals.Sum? {
        val from = start(d); val long = (now - from).coerceIn(1, DAY)
        val s = Vitals.sum(all, from, from + long, (1L..14L).map { val o = start(d.minusDays(it)); longArrayOf(o, o + long) }, HALF_HOUR)
        while (s.line.size < DAY / HALF_HOUR) s.line.add(-1) // the hours still to come
        return known(s)
    }
    fun night(d: Body.Day): Vitals.Sum? {
        val n = d.night ?: return null
        return known(Vitals.sum(oxygen, n.start, n.end, days.filter { it !== d }.mapNotNull { it.night }.map { longArrayOf(it.start, it.end) }, HALF_HOUR))
    }
    return VitalsWeek(days.map { day(stress, it.date) }, days.map { day(oxygen, it.date) }, days.map { night(it) })
}

/** For the Activity page. Draws nothing when there is nothing. */
@Composable internal fun VitalsDay(i: Int) {
    val w = VitalsLive.week ?: return
    w.stress.getOrNull(i)?.let { VitalCard("Stress", Sky, it, " of 100 on average", "stress$i", "The watch’s own guess, and it jumps about. Go by the day, not by one reading. A wrist reading, not a medical one.") { DayHours() } }
    w.oxygenDay.getOrNull(i)?.let { VitalCard("Blood oxygen", Teal, it, " % on average", "oxygen$i", "A wrist reading, not a medical one.") { DayHours() } }
}

/** For the Sleep page. */
@Composable internal fun VitalsNight(i: Int, from: Long, to: Long) {
    VitalsLive.week?.oxygenNight?.getOrNull(i)?.let { VitalCard("Blood oxygen asleep", Teal, it, " % on average", "night$i", "A wrist reading, not a medical one.") { Row(Modifier.padding(top = 6.dp)) { Quiet(clock(from), Modifier.weight(1f)); Quiet(clock(to)) } } }
}

@Composable private fun DayHours() = Row(Modifier.fillMaxWidth().padding(top = 4.dp).clearAndSetSemantics { }) {
    for (h in listOf("12 am", "6 am", "12 pm", "6 pm")) Text(h, Modifier.weight(1f), color = Dim, style = MaterialTheme.typography.labelMedium)
}

@Composable private fun VitalCard(name: String, color: Color, s: Vitals.Sum, unit: String, key: String, small: String, under: @Composable () -> Unit) = Panel {
    Title(R.drawable.ic_monitoring, color, name, if (s.average > 0) "${s.low} to ${s.high}" else "")
    if (s.average > 0) {
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom) { Text("${s.average}", style = MaterialTheme.typography.headlineLarge); Quiet(unit, Modifier.padding(bottom = 4.dp)) }
        Line(s.line, color, Modifier.padding(top = 12.dp), 56.dp, grown(key))
        under()
    }
    Quiet(Vitals.words(s), Modifier.padding(top = 10.dp))
    Text(small, Modifier.padding(top = 6.dp), color = Dim, style = MaterialTheme.typography.labelMedium)
}
