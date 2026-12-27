package app.mywatch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The watch's alarms. The list only ever shows what the watch itself says. */
internal object AlarmsLive {
    var list by mutableStateOf<List<Alarms.Alarm>?>(null); var note by mutableStateOf(""); var busy by mutableStateOf(false)

    private fun ask(link: WatchLink, then: (List<Alarms.Alarm>?) -> Unit) { if (!link.send(Protocol.ASK_ALARMS) { then(Alarms.read(it)) }) then(null) }
    fun read(link: WatchLink) = ask(link) { if (it != null) list = it else if (list == null) note = "Couldn’t read the alarms. Open this page again." }

    /** Reads the watch's list, changes this one alarm, sends the list and reads it back. place 0 = a new one. */
    fun change(link: WatchLink, a: Alarms.Alarm) {
        if (busy) return
        busy = true; note = ""
        fun end(s: String) { busy = false; note = s }
        ask(link) { now ->
            if (now == null) { end("The watch didn’t answer. Nothing was changed."); return@ask }
            list = now
            val place = if (a.place > 0) a.place else Alarms.free(now)
            if (place == 0) { end("All five places are taken."); return@ask }
            val want = Alarms.put(now, Alarms.Alarm(place, a.days, a.on, a.hour, a.minute, a.name.take(Alarms.room(now, place))))
            val f = Protocol.alarms(want)
            if (!link.fits(f[0]) || !link.send(f[0]) || !link.send(f[1]) { ask(link) { got ->
                    if (got != null) list = got
                    end(if (got == want) "" else if (got == null) "Sent, but the watch didn’t confirm it. Check your watch." else "The watch didn’t take the change. Try again.")
                } }) end("Couldn’t send it. Nothing was changed.")
        }
    }
}

private val FULL = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
private fun time(a: Alarms.Alarm) = "%d:%02d %s".format((a.hour + 11) % 12 + 1, a.minute, if (a.hour < 12) "am" else "pm")

@Composable internal fun AlarmsPanel(a: MainActivity) {
    val link = WatchLink.get(a); var edit by remember { mutableStateOf<Alarms.Alarm?>(null) }; val l = AlarmsLive.list
    LaunchedEffect(Live.ready) { if (Live.ready) AlarmsLive.read(link) }
    Panel {
        Title(R.drawable.ic_schedule, Amber, "Watch alarms", if (l == null) "" else l.count { it.on }.let { if (it == 0) "All off" else "$it on" })
        Quiet(if (l == null) (if (Live.ready) "Reading…" else "Shown when the watch is connected.") else "They ring on the watch, even when your phone is off.", Modifier.padding(top = 8.dp, bottom = 6.dp))
        for (x in l.orEmpty().sortedBy { it.hour * 60 + it.minute }) Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(Live.ready && !AlarmsLive.busy, "Change") { edit = x }.padding(vertical = 8.dp)) {
                Text(time(x), color = if (x.on) Ink else Dim, style = MaterialTheme.typography.titleLarge)
                Text(listOf(x.name, Alarms.days(x.days)).filter { it.isNotEmpty() }.joinToString(" · "), color = Dim, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Switch(x.on, { AlarmsLive.change(link, x.with(it)) }, Modifier.semantics { contentDescription = time(x) + " " + x.name }, enabled = Live.ready && !AlarmsLive.busy)
        }
        if (AlarmsLive.note.isNotEmpty()) Text(AlarmsLive.note, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium)
        if (l != null && l.size < Alarms.PLACES) {
            Gap(10)
            FilledTonalButton({ edit = Alarms.Alarm(0, Alarms.ONCE, true, 6, 0, "") }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = Live.ready && !AlarmsLive.busy, colors = ButtonDefaults.filledTonalButtonColors(containerColor = Raised, contentColor = Ink)) { Text("Add alarm") }
        }
    }
    edit?.let { x -> EditAlarm(x, l.orEmpty(), { edit = null }) { AlarmsLive.change(link, it) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun EditAlarm(x: Alarms.Alarm, l: List<Alarms.Alarm>, close: () -> Unit, save: (Alarms.Alarm) -> Unit) {
    val t = rememberTimePickerState(x.hour, x.minute, false); var name by remember { mutableStateOf(x.name) }; var days by remember { mutableIntStateOf(x.days) }
    val room = Alarms.room(l, x.place)
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (x.place == 0) "New alarm" else "Change alarm", Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall); Gap(18)
            TimePicker(t, colors = TimePickerDefaults.colors(clockDialColor = Raised, timeSelectorContainerColor = Raised, periodSelectorContainerColor = Card))
            Gap(6)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                for (n in 1..7) { val d = n % 7; val on = days shr d and 1 == 1
                    Box(Modifier.size(42.dp).clip(CircleShape).background(if (on) Amber else Raised).toggleable(on, role = Role.Checkbox) { days = days xor (1 shl d) }.semantics { contentDescription = FULL[d] }, Alignment.Center) {
                        Text(Alarms.DAYS[d].take(1), Modifier.clearAndSetSemantics { }, color = if (on) Color(0xFF1B1407) else Ink, style = MaterialTheme.typography.titleMedium) } }
            }
            Quiet(if (days == Alarms.ONCE) "Rings once. Pick days to repeat it." else Alarms.days(days), Modifier.fillMaxWidth().padding(top = 8.dp))
            Gap(14)
            OutlinedTextField(name, { if (it.length <= room || it.length < name.length) name = it.replace("\n", "") }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, supportingText = { Text("Up to $room letters") })
            Gap(14)
            Button({ save(Alarms.Alarm(x.place, days, true, t.hour, t.minute, name.trim())); close() }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Save and switch on") }
            if (x.place > 0) TextButton({ save(Alarms.none(x.place)); close() }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Delete this alarm") }
        }
    }
}
