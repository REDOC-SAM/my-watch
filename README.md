# My Watch: my own app for a budget smartwatch

An Android app that talks straight to a Crossbeats Armour Pro over Bluetooth. It turns long notifications into the few words that matter,
runs a full gym session, explains your sleep, and puts a watch face of its own on the watch.

![A workout run from the phone: the next set, the cool-down list and a guided stretch](docs/img/workout.png)

> A personal project for one watch and one phone, built with [Claude Code](https://claude.com/claude-code). It is shared to read and borrow
> from, not as a ready-to-install product. Not affiliated with Crossbeats or any app named here. It works next to the official app and doesn't change it.

## What it does

| Part | What happens |
|---|---|
| **OTPs** | A bank text of four lines becomes `HDFC Bank OTP / 739 204 / for ₹2,499`, readable without opening it |
| **Messages** | Chats lose the clutter: "Sent a reel by ..." is `[Reel]`, links are `[link]`, and emoji this watch can't draw become words |
| **Calls** | Phone and WhatsApp calls on the watch's own call screen. The red button hushes watch and phone without cutting the call, and the watch stops buzzing by itself after ten seconds |
| **Payments** | Reads what you paid from bank texts and buzzes once with the amount and what is left to spend today |
| **Gym** | A five-day plan. Every day fits 45 minutes with a guided warm-up and cool-down, weights suggested from last time |
| **Rest by heart rate** | A rest ends when your heart has calmed down, not when a fixed timer runs out |
| **Sleep and steps** | Joins sleep the watch split into pieces, checks naps against heart rate, and keeps bike rides out of the step count |
| **Coach** | A morning brief, a bedtime nudge, and "12 minutes of walking and today's goal is done" when that is really true |
| **Trends** | Progress per exercise, sets per muscle, and an honest "too few days to say" when there is too little data |
| **Calendar and widget** | A buzz ten minutes before an event, an earlier bedtime before an early one, and a home screen widget |
| **Watch face** | Two time zones, steps, today's gym day and the money left, with a matching always-on screen |

## The watch face

![The face and its always-on twin, drawn from the real files with made-up values](docs/img/face.png)

The watch has no way to show a second time zone, a gym day or money. So the face borrows what it does have:

- **The second clock is made of the same digits as the first.** Being 12 h 30 min behind, it needs "hour" or "hour minus one" depending on the minutes.
  Both are drawn into the same spot, one on the even screen lines and one on the odd ones, and the minutes picture blacks out the wrong one.
  That is why it looks striped.
- **The gym day and the money are the watch's weather.** The phone sends a "weather picture" (34 of them) and a "temperature".
- **The colour of the money is a hole.** The digits are cut out of black, and green or red shines through from behind.

`face/make.py` builds both files and `face/check.py` compares every minute of a day with the right time.

## How it works

```mermaid
flowchart LR
  N[Phone notifications] --> S["Smart<br/>shortens, finds the OTP"]
  B[Bank texts] --> P["Payments<br/>amount, payee, date"]
  S --> G{"Protocol.isAllowed<br/>only known commands"}
  G -->|Bluetooth| W[Watch]
  W -->|"sleep, steps, heart rate, workouts"| D[(Database on the phone)]
  D --> R["Rules: Body, Coach, Plan, Trends"]
  R --> U[App pages]
  R --> G
  P --> D
  P -.->|"optional"| T[Your own spend tracker]
```

The rules are plain Java without any Android in them, so they are tested on a laptop in seconds. The pages are Kotlin with Jetpack Compose and Material 3.

## Rules it was built by

1. **Never guess a command.** Every message the app can send was first seen going from the official app to the watch. Two for the call screen (close it,
   hide its message button) come from how that app handles them, and were then tried on the watch. `Protocol.isAllowed` refuses everything else, and the tests try to get other messages past it. No firmware, reset or unpair commands exist in the code.
2. **Messages stay on the phone.** Notification text is never stored or logged. To avoid repeats it keeps short fingerprints only.
3. **The internet is off** until you enter your own tracker. One class uses it, and it sends payments and day totals, never message text.
4. **No answer beats a wrong one.** Damaged data is dropped whole, and too little data gives no advice.

## Things learned the hard way

- The watch silently skips any picture with an odd width or an odd left edge.
- WhatsApp sends old notifications out again whenever a chat changes. Remembering them only in memory brings old messages back after a restart.
- The always-on face lost its two biggest pictures when hour and minutes changed at once. Many small pictures work, a few big ones don't.
- A file transfer loses pieces now and then. The watch says which one it wants, three times a second, so late repeats must be ignored.
- The watch buzzes for as long as its call screen is open, even on Do Not Disturb. No message means "stop buzzing": closing the screen is what stops it.
- Android lets a watch app hush one call (`HINT_HOST_DISABLE_CALL_EFFECTS`), with no extra permission and no volume to put back afterwards.
- While a workout is paused on the watch it stops sending heart rate, which looks exactly like a lost connection.

More in [docs/protocol.md](docs/protocol.md).

## Try it

The tests need only Java 17 or newer, no phone and no watch:

```bash
bash test.sh
```

To build the app, put your own details in [`Settings.java`](app/src/main/java/app/mywatch/Settings.java) and, with the Android SDK installed:

```bash
./gradlew :app:assembleRelease
```

It needs Android 13 or newer and a watch already paired with the phone. It was only ever tried on one Armour Pro with one firmware version:
another model may answer differently, so use it at your own risk.

## What is left out here

Bluetooth recordings (they hold private messages and health data), the tests that replay them, and the exercise pictures, which are not ours to
share. The names, numbers and dates in the tests are made up. The heart-rate colours and training advice are rough guides, not medical ones.

Font: [`FONT-LICENSE-OFL.txt`](FONT-LICENSE-OFL.txt). Icons: Google's Material Symbols (Apache 2.0).
