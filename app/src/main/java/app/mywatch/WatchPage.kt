package app.mywatch

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val BUZZES = listOf(
    Triple(Nudge.BRIEF, "Morning brief", "Your sleep and how hard to train, once you’re up"),
    Triple(Nudge.REST, "Rest by heart rate", "In a workout: go when you’ve recovered"),
    Triple(Nudge.STEPS, "Evening steps", "After 8 pm, only when a short walk is enough"),
    Triple(Nudge.BED, "Bedtime", "Half an hour before: up at 6 on gym days, or by your alarm"),
    Triple(Nudge.EVENTS, "Calendar", "Ten minutes before an event, and an earlier bedtime before an early one"),
    Triple(Nudge.MONEY, "Left to spend", "With every payment"))

/** The watch itself: battery, find, notifications, payments and its settings. Settings only ever show what the watch says. */
@Composable internal fun WatchPage(a: MainActivity, pad: PaddingValues, back: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Bg).padding(top = pad.calculateTopPadding()).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(back, Modifier.offset(x = (-8).dp).size(48.dp)) { Icon(painterResource(R.drawable.ic_arrow_back), "Back") }
            Text("My watch", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        }
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Battery()
                Column(Modifier.weight(1f)) {
                    Text("Armour Pro", style = MaterialTheme.typography.headlineSmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val dot by animateColorAsState(if (Live.ready) Color(0xFF4FD39A) else Color(0xFF6B7477), label = "dot")
                        Box(Modifier.size(8.dp).background(dot, CircleShape)); Quiet("  " + Live.status)
                    }
                }
            }
            Gap(18)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button({ a.findWatch() }, Modifier.weight(1f).heightIn(min = 52.dp), enabled = Live.ready && !Live.calling) { Text("Find watch") }
                FilledTonalButton({ a.connectOrNot() }, Modifier.weight(1f).heightIn(min = 52.dp), colors = plain()) { Text(Live.connectText) }
            }
            AnimatedVisibility(Live.note.isNotEmpty()) { Text(Live.note, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium) }
        }
        Panel {
            Title(R.drawable.ic_watch, Orange, "Watch face")
            Quiet(Live.faceNote.ifEmpty { "Two time zones, steps, gym day and money left. The always-on screen matches." }, Modifier.padding(top = 8.dp)); Gap(14)
            val busy = Live.faceSent >= 0
            if (busy) { LinearProgressIndicator({ Live.faceSent / 100f }, Modifier.fillMaxWidth(), color = Orange, trackColor = Raised); Gap(14) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button({ a.putFace() }, Modifier.weight(1f).heightIn(min = 52.dp), enabled = Live.ready && !busy) { Text("Put on watch") }
                FilledTonalButton({ a.oldFace() }, Modifier.weight(1f).heightIn(min = 52.dp), enabled = Live.ready && !busy, colors = plain()) { Text("Old face") }
            }
        }
        AlarmsPanel(a)
        Panel {
            Title(R.drawable.ic_schedule, Sky, "Screen and alerts")
            Toggle("Raise to wake", "Lift your wrist to see the screen", Live.raise == 1, Live.raise >= 0) { a.setRaise(it) }
            Gap(12); Text("Screen stays on", style = MaterialTheme.typography.bodyLarge)
            Choices(Protocol.TIMEOUTS.map { "$it s" }, Live.timeout) { a.setTimeout(it) }
            Gap(16); Text("Do Not Disturb", style = MaterialTheme.typography.bodyLarge)
            Choices(listOf("Off", "Schedule", "All day"), Live.dnd) { a.setDnd(it) }
            if (Live.dndNote.isNotEmpty()) Quiet(Live.dndNote, Modifier.padding(top = 10.dp))
        }
        Panel {
            Title(R.drawable.ic_notifications, Amber, "Smart notifications", if (Live.smartDone) "On" else "")
            Quiet(Live.smartNote, Modifier.padding(top = 8.dp)); Gap(14)
            if (Live.smartDone) FilledTonalButton({ a.smartStep() }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = Live.ready, colors = plain()) { Text(Live.smartButton) }
            else Button({ a.smartStep() }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(Live.smartButton) }
            if (Live.apps.isNotEmpty()) {
                Gap(8)
                for (x in Live.apps) Toggle(x.name, "", x.on, true) { a.setApp(x.pkg, it) }
                Quiet("Other apps appear here, switched off, after they next notify you.", Modifier.padding(top = 6.dp))
            }
        }
        Panel {
            Title(R.drawable.ic_watch, Rose, "Smart buzzes"); Gap(6)
            for ((key, name, note) in BUZZES) { var on by remember(Live.calendar) { mutableStateOf(Nudge.on(a, key) && (key != Nudge.EVENTS || Agenda.allowed(a))) }; Toggle(name, note, on, true) { if (key == Nudge.EVENTS && it && !Agenda.allowed(a)) a.askCalendar() else on = it; Nudge.set(a, key, it) } }
        }
        Panel {
            Title(R.drawable.ic_call, Teal, "Phone calls"); Gap(6)
            var on by remember { mutableStateOf(Nudge.on(a, Nudge.CALLS)) }
            Toggle("Calls on my watch", "Phone and WhatsApp. The red button quiets your watch and phone, the call goes on. The watch stops by itself after 10 seconds.", on, true) { on = it; a.setCalls(it) }
            AnimatedVisibility(on) {
                Column {
                    if (Live.callNote.isNotEmpty()) Quiet(Live.callNote, Modifier.padding(top = 4.dp))
                    Gap(12)
                    if (!Live.callsAllowed) Button({ a.askCalls() }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Allow calls") }
                    else FilledTonalButton({ a.practiceCall() }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = Live.ready, colors = plain()) { Text("Try a practice call") }
                }
            }
        }
        Panel {
            Title(R.drawable.ic_payments, Teal, "Payments")
            Quiet(Live.payNote, Modifier.padding(top = 8.dp)); Gap(14)
            if (!Live.canReadTexts) { Button({ a.askTexts() }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Read my bank texts") }; Gap(10) }
            FilledTonalButton({ a.sortPayments() }, Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = plain()) { Text("Sort payments") }
        }
    }
}

@Composable private fun plain() = ButtonDefaults.filledTonalButtonColors(containerColor = Raised, contentColor = Ink)

@Composable private fun Battery() {
    val b = Live.battery; val share = grown(Unit, 700) * b.coerceAtLeast(0) / 100f; val color = if (b in 0..20) Orange else Color(0xFF4FD39A)
    Box(Modifier.size(92.dp).semantics(true) { contentDescription = if (b < 0) "Battery not known yet" else "Battery $b percent" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = 9.dp.toPx(); val at = Offset(s / 2, s / 2); val box = Size(size.width - s, size.height - s)
            drawArc(Raised, 0f, 360f, false, at, box, style = Stroke(s))
            if (share > 0.01f) drawArc(color, -90f, 360f * share, false, at, box, style = Stroke(s, cap = StrokeCap.Round))
        }
        Text(if (b < 0) "–" else "$b%", Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable private fun Toggle(name: String, note: String, on: Boolean, known: Boolean, set: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, known, Role.Switch, onValueChange = set), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) { Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis); if (note.isNotEmpty()) Quiet(note) }
        Switch(on, null, enabled = known)
    }

/** One of a few. Greyed out until the watch has reported its value. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun Choices(names: List<String>, chosen: Int, pick: (Int) -> Unit) = SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
    names.forEachIndexed { i, n ->
        SegmentedButton(i == chosen, { pick(i) }, SegmentedButtonDefaults.itemShape(i, names.size), Modifier.heightIn(min = 48.dp), enabled = chosen >= 0, icon = {}, colors = SegmentedButtonDefaults.colors(inactiveContainerColor = Card, inactiveBorderColor = Color(0xFF4A535A), activeBorderColor = Color(0xFF4A535A))) { Text(n, maxLines = 1) }
    }
}
