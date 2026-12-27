# How the watch talks

What was seen between the official app and one Crossbeats Armour Pro, by reading the Bluetooth log Android can record of your own phone
(`tools/decode.py` turns that log into text and hides message contents). The code is in
[`Protocol.java`](../app/src/main/java/app/mywatch/Protocol.java).

## Messages

Bluetooth LE service `56ff`; the phone writes to `34f1`, the watch answers on `34f2`. A message looks like this:

| Byte | Meaning |
|---|---|
| 0 | always `01` |
| 1 | topic, see below |
| 2 | `AA` ask, `AB` set, `AC` the watch says something by itself |
| 3 | which question or setting |
| 4 and on | often a length, then the values, or a list of (tag, length, value) |

An answer repeats the first four bytes of its question. Long data comes in numbered pieces, followed by a closing piece with `FD` and a checksum:
all bytes of all pieces combined with XOR.

| Topic | What |
|---|---|
| `A4` | battery |
| `A5` | raise to wake, screen timeout, find my watch |
| `EA` | Do Not Disturb |
| `B0` | notifications: text (UTF-16), title, icon number |
| `B2` | show calls at all: on or off |
| `C0` | calls: name and number, close the call screen, message button on or off, and the watch's news about its red button |
| `C5` `C6` | stored history: minutes (steps, heart rate, blood oxygen) and sleep stages |
| `C7` | alarms, always the whole list of five |
| `E0` | weather |
| `E1` | stress |
| `E3` `E4` | watch faces: show, remove, send a file |
| `E5` | a workout run from the phone: start, end, and the watch's news about pausing |
| `E8` | workouts: one message a second while running, and the stored ones afterwards |

Times are seconds since 1970, high byte first.

## Sending a watch face

1. "Show face number N." The watch answers 0 if it has it, 1 if it wants the file.
2. "Begin", then wait for note 2 (ready).
3. Numbered pieces that fill one packet each. After every 4,096 bytes, wait for note 7 (go on).
4. If the watch sends note 6 with a number, a piece was lost: go back to that one. It repeats this about three times a second.
5. "End", then note 1 means done. Anything else is a problem: stop.

## The face file

A 24-byte header (number, size, CRC-32, 466 × 466), then a list of blocks, then pictures packed with LZ4. A block is a kind (hour tens, minute
ones, weekday, steps, weather and so on), a position and its pictures. Blocks are drawn in order. Solid pictures use 2 bytes per pixel,
see-through ones 3 bytes (6 bits each for see-through, red, green, blue). Widths and left edges must be even.
