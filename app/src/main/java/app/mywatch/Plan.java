package app.mywatch;

import java.util.*;

/** A five-day gym plan: every day fits 45 minutes, warm-up and cool-down included. No Android in here. */
final class Plan {
    /** What is counted: weight and reps, reps only, seconds held, or minutes walked. */
    static final char WEIGHT = 'w', BODY = 'b', HOLD = 's', WALK = 'c';

    static final String WARMUP = "Warm-up", COOLDOWN = "Cool-down";

    /** One timed part of a warm-up or cool-down. */
    static final class Part { final String name, how; final int seconds; Part(String name, int seconds, String how) { this.name = name; this.seconds = seconds; this.how = how; } }

    /** One exercise. slot: its place in the plan; the versions of an exercise share it. Past sets are looked up by name. */
    static final class Move {
        final String slot, name, cue, side; final int version, sets, lo, hi; final char kind; final List<Part> parts = new ArrayList<>(); // parts: only in a warm-up and a cool-down
        Move(String slot, int version, String name, int sets, int lo, int hi, char kind, String side, String cue) { this.slot = slot; this.version = version; this.name = name; this.sets = sets; this.lo = lo; this.hi = hi; this.kind = kind; this.side = side; this.cue = cue; }
        String aim() { return (lo == hi ? "" + lo : lo + "\u2013" + hi) + (kind == HOLD ? " sec" : kind == WALK ? " min" : " reps") + side; }
        String amount() { return kind == WALK ? aim() : sets + " \u00d7 " + aim(); }
        /** Big lifts need longer than small ones. */
        int rest() { return kind == WALK ? 0 : kind == WEIGHT && Pulse.big(name) ? 90 : 60; }
        /** A set takes about 40 seconds, longer when each side has its turn. */
        int seconds() { return kind == WALK ? hi * 60 : sets * ((kind == HOLD ? hi : side.isEmpty() ? 40 : 70) + rest()); }
    }

    static final class Day {
        final String key, name, focus; final List<Move> moves = new ArrayList<>();
        Day(String key, String name, String focus) { this.key = key; this.name = name; this.focus = focus; }
        int sets() { int n = 0; for (Move m : moves) if (m.kind != WALK) n += m.sets; return n; }
        int seconds() { int s = 0; for (Move m : moves) s += m.seconds(); return s; }
        int minutes() { return Math.round(seconds() / 300f) * 5; }
        /** The first real exercise. */
        Move first() { for (Move m : moves) if (m.kind != WALK) return m; return moves.get(0); }
    }

    /** One finished set. reps: also seconds held or minutes walked. */
    static final class Lift { long session, start, end; String slot, move; char kind; double kg; int reps, hr = -1, top = -1; }

    /** One workout done with the phone. */
    static final class Past { long start, end; String plan; int hr = -1, top = -1; final List<Lift> lifts = new ArrayList<>(); }

    // what a warm-up and a cool-down are made of: name | seconds | how to. A day's own warm-up ends with a light set of its first exercise.
    private static final String CIRCLES = "Arm circles|30|Slow and big. 15 seconds forward, then backward.", SWINGS = "Open arm swings|30|Swing both arms wide open, then cross them in front.",
        WALLPUSH = "Wall push-ups|30|Hands on a wall, slow and easy.", CATCOW = "Cat and cow|30|On hands and knees. Slowly round your back, then arch it.", REACH = "Reach up|30|Stretch one arm up high, then the other, like climbing.",
        LEGSWING = "Leg swings|30|Hold on to something. Swing one leg front to back, switch after 15 seconds.", HIPS = "Hip circles|30|Hands on your hips. Slow, big circles both ways.",
        AIRSQUAT = "Squats without weight|30|Slow, only as deep as is comfortable.", EASYLUNGE = "Easy lunges|30|Short steps, switching legs. No weight.";
    private static final Map<String, String[]> WARM = Map.of("push", new String[]{CIRCLES, SWINGS, CATCOW, WALLPUSH}, "pull", new String[]{CIRCLES, SWINGS, CATCOW, REACH}, "legs", new String[]{LEGSWING, HIPS, AIRSQUAT, EASYLUNGE},
        "shupper", new String[]{CIRCLES, SWINGS, REACH, WALLPUSH}, "lower", new String[]{LEGSWING, HIPS, AIRSQUAT, EASYLUNGE}, "shabs", new String[]{CIRCLES, SWINGS, CATCOW, WALLPUSH});
    // "*" = one side, then the other
    private static final String CHEST = "Chest stretch*|30|Forearm on a door frame or rack. Turn your body gently away.", SHOULDER = "Shoulder stretch*|30|Pull the arm across your chest with the other hand.", TRICEPS = "Triceps stretch*|30|Hand behind your head. Gently push the elbow down.",
        BICEPS = "Biceps stretch*|30|Palm on the wall behind you, arm straight. Turn slowly away.", LATS = "Side back stretch*|30|Hold a rack with one hand and sit your hips back.", CHILD = "Child\u2019s pose|30|Knees wide, sit back, arms long in front of you.",
        UPPERBACK = "Upper back stretch|30|Clasp your hands in front and round your upper back.", BELLY = "Belly stretch|30|Lie on your front and gently push your chest up.",
        THIGH = "Front thigh stretch*|30|Hold on to something. Pull the heel to your bottom, knees together.", HAMSTRING = "Back thigh stretch*|30|Heel on a low step, leg straight. Lean forward from the hips.",
        CALF = "Calf stretch*|30|Hands on a wall, leg straight behind you, heel down.", GLUTE = "Hip stretch*|30|On your back, ankle on the other knee. Pull that thigh towards you.";
    private static final Map<String, String[]> COOL = Map.of("push", new String[]{CHEST, SHOULDER, TRICEPS}, "pull", new String[]{LATS, BICEPS, CHILD, UPPERBACK}, "legs", new String[]{THIGH, HAMSTRING, CALF},
        "shupper", new String[]{CHEST, SHOULDER, CHILD, UPPERBACK}, "lower", new String[]{THIGH, HAMSTRING, GLUTE}, "shabs", new String[]{SHOULDER, TRICEPS, CHILD, BELLY});

    // slot | name | sets | from | to | kind | side | how to
    private static final String[][] DAYS = {
        {"push", "Push", "Chest, shoulders, triceps, abs",
            "bench|Barbell bench press|4|6|10|w||Lower the bar to mid-chest, feet flat, shoulder blades squeezed together.",
            "dbohp|Seated dumbbell shoulder press|3|8|12|w||Back against the pad. Press straight up, stop just short of locking out.",
            "incdb|Incline dumbbell press|3|8|12|w||Bench at about 30\u00b0. Lower slowly until the dumbbells are beside your chest.",
            "latraise|Dumbbell lateral raise|2|12|15|w||Light weight. Raise to shoulder height, no swinging.",
            "pushdown|Cable triceps pushdown|3|10|15|w||Elbows pinned to your sides. Only the forearms move.",
            "crunch|Floor crunch|2|12|15|b||Lift only the shoulder blades off the mat, breathe out at the top. Don\u2019t pull on your neck."},
        {"pull", "Pull", "Back, rear shoulders, biceps, abs",
            "latpd|Lat pulldown|3|8|12|w||Pull the bar to your upper chest, elbows down and back. Control it on the way up.",
            "cablerow|Seated cable row|3|8|12|w||Chest up. Pull to your belly button and squeeze the shoulder blades.",
            "dbrow|One-arm dumbbell row|2|8|12|w| each side|Knee and hand on the bench, flat back. Pull the dumbbell to your hip.",
            "facepull|Cable face pull|3|12|15|w||Rope at face height. Pull towards your forehead, elbows high.",
            "dbcurl|Dumbbell curl|3|10|12|w||Elbows still. Lower for a slow count of two.",
            "deadbug|Dead bug|2|10|10|b| each side|Lower back pressed into the floor. Lower the opposite arm and leg slowly, then switch."},
        {"legs", "Legs", "Quads, hamstrings, calves, abs",
            "squat|Barbell squat|3|6|10|w||Sit back and down until thighs are parallel. Knees follow your toes.",
            "rdl|Romanian deadlift|3|8|12|w||Slight knee bend, push hips back, bar close to your legs. Stop at mid-shin.",
            "legpress|Leg press|3|10|12|w||Feet shoulder width. Lower until knees are at 90\u00b0, don\u2019t lock out at the top.",
            "legcurl|Lying leg curl|3|10|15|w||Hips pressed down. Curl fully, lower slowly.",
            "calf|Standing calf raise|3|12|15|w||Full stretch at the bottom, pause one second at the top.",
            "plank|Plank|2|30|60|s||Straight line from head to heels."},
        {"shupper", "Shoulders + upper", "Shoulders first, then chest and back",
            "machsp|Machine shoulder press|3|8|12|w||Seat set so the handles start at ear height. Press up, lower slowly.",
            "seatlat|Seated dumbbell lateral raise|3|12|15|w||Sitting stops you swinging. Lead with the elbows up to shoulder height.",
            "revfly|Reverse machine fly|3|12|15|w||Face the pad. Sweep the arms back in a wide arc to work the back of the shoulders.",
            "machpress|Machine chest press|3|10|12|w||Handles at mid-chest height. Smooth press, slow return.",
            "machrow|Seated machine row|3|10|12|w||Chest against the pad. Pull with the elbows, not the hands.",
            "closepd|Close-grip lat pulldown|2|10|12|w||Use the V handle. Pull to the top of your chest, lean back slightly."},
        {"lower", "Lower + core", "Legs again, lighter, with extra abs",
            "goblet|Goblet squat|3|10|12|w||Hold one dumbbell at your chest. Sit deep, elbows inside the knees.",
            "lunge|Dumbbell lunge|2|10|10|w| each leg|Dumbbells at your sides. Long step, back knee just above the floor.",
            "hipthrust|Hip thrust|3|10|12|w||Upper back on a bench. Drive hips up and squeeze for one second.",
            "legext|Leg extension|3|12|15|w||Straighten fully, pause, lower slowly.",
            "legraise|Lying leg raise|2|10|15|b||Lower back flat on the bench. Lower the legs slowly and stop before your back arches.",
            "cablecrunch|Kneeling cable crunch|3|12|15|w||Rope beside your head. Curl your ribs towards your hips; the hips stay still."},
        {"shabs", "Shoulders + abs", "Shoulders, rear delts and abs",
            "dbohp|Seated dumbbell shoulder press|3|8|12|w||Back against the pad. Press straight up, stop just short of locking out.",
            "latraise|Dumbbell lateral raise|3|12|15|w||Light weight. Raise to shoulder height, no swinging.",
            "facepull|Cable face pull|3|12|15|w||Rope at face height. Pull towards your forehead, elbows high. Lighter weight keeps the work in the rear shoulders.",
            "rearfly|Dumbbell rear delt fly|3|12|15|w||Hinge slightly forward. Lift the arms out to the sides, slight bend in the elbows.",
            "hangknee|Hanging knee raise|3|6|10|b||Hang from the bar. Bring the knees up with a tight tuck, no swinging. Lower slowly.",
            "plank|Plank|3|30|60|s||Straight line from head to heels."}};

    // other versions of the same movement: slot | name | kind | how to
    private static final String[] VERSIONS = {
        "bench|Dumbbell bench press|w|Lie flat, dumbbells at chest level. Press up together, lower slowly.", "bench|Machine chest press|w|Seat so the handles are at mid-chest. Smooth press, slow return.",
        "dbohp|Machine shoulder press|w|Seat so the handles start at ear height. Press up, lower slowly.", "dbohp|Arnold press|w|Palms face you at the start and rotate as you press. Keep the core tight.",
        "incdb|Incline barbell press|w|Bench at about 30\u00b0. Lower the bar to upper chest, press up.", "incdb|Cable chest fly|w|Hands in front of upper chest. Bring them together in a wide arc.",
        "latraise|Cable lateral raise|w|Stand side-on to the cable. Raise the arm out to shoulder height, slow return.", "latraise|Seated dumbbell lateral raise|w|Sitting stops you swinging. Lead with the elbows up to shoulder height.",
        "pushdown|Overhead rope extension|w|Hold the rope behind your head. Straighten the arms, elbows close to your head.", "pushdown|Close-grip bench press|w|Hands shoulder width. Lower to your lower chest, elbows tucked.",
        "crunch|Kneeling cable crunch|w|Kneel facing the cable. Curl your ribs towards your hips.", "crunch|Dead bug|b|Lower back on the floor. Move the opposite arm and leg slowly.",
        "latpd|Close-grip lat pulldown|w|V handle. Pull to upper chest, lean back slightly.", "latpd|Straight-arm pulldown|w|Arms straight, pull the bar down to your thighs. Feel the lats work.",
        "cablerow|Seated machine row|w|Chest against the pad. Pull with the elbows, not the hands.", "cablerow|Chest-supported dumbbell row|w|Chest on an incline bench. Row both arms to your sides.",
        "dbrow|Cable one-arm row|w|Stand square. Pull the handle to your hip and squeeze the back.", "dbrow|Chest-supported row|w|Chest on the pad. Pull elbows back, keep the neck neutral.",
        "facepull|Band pull-apart|b|Hold a band at chest height with straight arms. Pull it apart and squeeze the back.", "facepull|Reverse pec deck|w|Face the pad, sweep the arms back, keep the neck relaxed.",
        "dbcurl|Barbell curl|w|Hands shoulder width, elbows at your sides. Curl up without leaning back, lower slowly.", "dbcurl|Hammer curl|w|Thumbs up. Curl the dumbbell up, elbows still.", "dbcurl|Cable curl|w|Elbows at your sides. Curl up, lower for a slow count of two.",
        "deadbug|Bird dog|b|On hands and knees. Extend the opposite arm and leg, keep the hips level.", "deadbug|Dead bug with band|b|Hold a band with both hands. Same movement with slight resistance.",
        "squat|Leg press|w|Feet shoulder width. Lower to 90\u00b0, don\u2019t lock out.", "squat|Goblet squat|w|Hold one dumbbell at your chest. Sit deep with an upright chest.",
        "rdl|Hip thrust|w|Upper back on a bench. Drive hips up and squeeze for one second.", "rdl|Lying leg curl|w|Hips pressed down. Curl fully, lower slowly.",
        "legpress|Hack squat|w|Shoulders under the pads. Lower until the knees are at 90\u00b0.", "legpress|Smith machine squat|w|Bar on the upper back, feet slightly forward. Sit down.",
        "legcurl|Seated leg curl|w|Pad on the lower legs. Curl down and hold a second.", "legcurl|Nordic curl|b|Knees on the pad. Lower the body forward slowly under control.",
        "calf|Seated calf raise|w|Pad on the knees. Rise up, full stretch at the bottom.", "calf|Leg press calf raise|w|Balls of the feet on the platform. Press up, pause at the top.",
        "plank|Side plank|s|Elbow under the shoulder, hips lifted. Hold a straight line.", "plank|Hollow hold|s|Lie back, legs and arms lifted. Keep the lower back on the floor.",
        "machsp|Seated dumbbell shoulder press|w|Sit with your back supported. Press up, stop just short of locking out.", "machsp|Arnold press|w|Rotate the palms as you press up. Keep the core tight.",
        "seatlat|Cable lateral raise|w|Side-on to the cable. Raise the arm to shoulder height.", "seatlat|Leaning lateral raise|w|Lean against a pillar. Raise the arm out to shoulder height.",
        "revfly|Reverse pec deck|w|Face the pad, sweep the arms back, keep the neck relaxed.", "revfly|Cable face pull|w|Rope at face height. Pull to the forehead with elbows high.",
        "rearfly|Reverse pec deck|w|Face the pad, sweep the arms back, keep the neck relaxed.", "rearfly|Reverse machine fly|w|Face the pad. Sweep the arms back in a wide arc.",
        "machpress|Dumbbell bench press|w|Lie flat. Press up together, lower slowly.", "machpress|Push-up|b|Hands under the shoulders. Lower the chest, press back up.",
        "machrow|Seated cable row|w|Chest up. Pull to your belly button and squeeze the shoulder blades.", "machrow|T-bar row|w|Chest supported. Pull the handle to your ribs.",
        "closepd|Lat pulldown|w|Wide grip. Pull the bar to your upper chest.", "closepd|Straight-arm pulldown|w|Arms straight, pull the bar down to your thighs.",
        "goblet|Barbell squat|w|Bar on the upper back. Sit back and down until thighs are parallel.", "goblet|Leg press|w|Feet shoulder width. Lower to 90\u00b0, don\u2019t lock out.",
        "lunge|Split squat|w|Back foot on a bench, front knee over the ankle. Lower straight down.", "lunge|Step-up|w|Step onto a bench and drive through the front heel.",
        "hipthrust|Glute bridge|b|Lie back, feet flat. Drive hips up and squeeze.", "hipthrust|Cable pull-through|w|Rope between the legs. Hinge, then drive the hips forward.",
        "legext|Sissy squat|b|Lean back, knees forward. Lower under control.", "legext|Spanish squat|b|Strap at the ankles. Sit back and down with an upright torso.",
        "legraise|Hanging knee raise|b|Hang from the bar. Knees up with a tight tuck, no swinging.", "legraise|Reverse crunch|b|Lying flat, curl the pelvis to lift the hips off the floor.",
        "cablecrunch|Floor crunch|b|Lift the shoulder blades off the mat. Breathe out at the top.", "cablecrunch|Hanging knee raise|b|Hang from the bar, knees up with a tight tuck.",
        "hangknee|Lying leg raise|b|Lower back flat. Legs up and down slowly, stop before your back arches.", "hangknee|Kneeling cable crunch|w|Kneel at the rope and curl your ribs towards your hips."};

    static final List<String> KEYS = List.of("push", "pull", "legs", "shupper", "lower", "shabs");

    /** Monday to Friday; null at the weekend, which is for rest. */
    static String usual(java.time.DayOfWeek d) { return d.getValue() <= 5 ? KEYS.get(d.getValue() - 1) : null; }

    static java.time.LocalDate monday(java.time.LocalDate d) { return d.minusDays(d.getDayOfWeek().getValue() - 1); }
    private static java.time.LocalDate day(Past p, java.time.ZoneId z) { return java.time.Instant.ofEpochSecond(p.start).atZone(z).toLocalDate(); }
    static boolean trained(java.time.LocalDate today, List<Past> past, java.time.ZoneId z) { for (Past p : past) if (day(p, z).equals(today)) return true; return false; }
    /** The five days of the week that weren't done yet, in order. */
    static List<String> open(java.time.LocalDate today, List<Past> past, java.time.ZoneId z) {
        List<String> l = new ArrayList<>(KEYS.subList(0, 5)); java.time.LocalDate m = monday(today);
        for (Past p : past) if (!day(p, z).isBefore(m)) l.remove(p.plan);
        return l;
    }
    /** What to train today: what was already done today, otherwise the first day of the week still open. So a missed day moves on instead of getting lost. Null: rest. */
    static String due(java.time.LocalDate today, List<Past> past, java.time.ZoneId z) {
        for (Past p : past) if (day(p, z).equals(today) && KEYS.contains(p.plan)) return p.plan;
        if (usual(today.getDayOfWeek()) == null) return null;
        List<String> l = open(today, past, z); return l.isEmpty() ? null : l.get(0);
    }

    static String name(String key) { for (String[] d : DAYS) if (d[0].equals(key)) return d[1]; return "Workout"; }

    /** swaps: slot to the number of the version the user prefers. */
    static Day day(String key, Map<String, Integer> swaps) {
        for (String[] d : DAYS) if (d[0].equals(key)) {
            Day day = new Day(d[0], d[1], d[2]);
            for (int i = 3; i < d.length; i++) {
                Move m = move(d[i]); List<Move> all = versions(m);
                int v = swaps.getOrDefault(m.slot, 0);
                day.moves.add(v > 0 && v < all.size() ? all.get(v) : m);
            }
            List<Part> warm = new ArrayList<>(List.of(new Part("Brisk walk", 150, "Treadmill or around the gym, until you feel warm."))), cool = new ArrayList<>(List.of(new Part("Slow walk", 120, "Let your breathing settle.")));
            for (String p : WARM.get(key)) parts(warm, p);
            warm.add(new Part("Light set", 90, day.first().name + ": 10 easy reps with about half your weight."));
            for (String p : COOL.get(key)) parts(cool, p);
            day.moves.add(0, guided("warm", WARMUP, warm)); day.moves.add(guided("cool", COOLDOWN, cool));
            return day;
        }
        return null;
    }

    private static void parts(List<Part> out, String line) {
        String[] p = line.split("\\|", -1); String n = p[0].replace("*", ""); int s = Integer.parseInt(p[1]);
        if (n.equals(p[0])) out.add(new Part(n, s, p[2])); else { out.add(new Part(n + ", left", s, p[2])); out.add(new Part(n + ", right", s, p[2])); }
    }

    private static Move guided(String slot, String name, List<Part> parts) {
        int s = 0; for (Part p : parts) s += p.seconds; int min = Math.round(s / 60f);
        Move m = new Move(slot, 0, name, 1, min, min, WALK, "", "The phone buzzes at every change."); m.parts.addAll(parts); return m;
    }

    private static Move move(String line) {
        String[] p = line.split("\\|", -1);
        return new Move(p[0], 0, p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]), p[5].charAt(0), p[6], p[7]);
    }

    /** The planned exercise first, then its other versions, with the same sets and reps. */
    static List<Move> versions(Move m) {
        Move base = m;
        if (m.version > 0) for (String[] d : DAYS) for (int i = 3; i < d.length; i++) if (d[i].startsWith(m.slot + "|")) { Move b = move(d[i]); if (b.sets == m.sets) { base = b; break; } }
        List<Move> out = new ArrayList<>(List.of(base));
        for (String s : VERSIONS) if (s.startsWith(m.slot + "|")) { String[] p = s.split("\\|", -1); out.add(new Move(m.slot, out.size(), p[1], base.sets, base.lo, base.hi, p[2].charAt(0), base.side, p[3])); }
        return out;
    }

    // ---- what to lift next. last: the sets of the last workout with this exercise.

    private static boolean reachedTop(Move m, List<Lift> last) {
        if (last == null || last.size() < m.sets) return false;
        for (Lift l : last) if (l.reps < m.hi || m.kind == WEIGHT && l.kg < heaviest(last)) return false;
        return true;
    }

    static double heaviest(List<Lift> l) { double k = 0; if (l != null) for (Lift x : l) k = Math.max(k, x.kg); return k; }

    /** One lighter day doesn't lower the plan: the workout before it counts, unless this is the second light one in a row. */
    static List<Lift> base(List<Lift> latest, List<Lift> before) { double a = heaviest(latest), b = heaviest(before); return a > 0 && a < b && a >= b * 0.8 ? before : latest; }

    /** Kilos to use, or -1 the first time. Every set at the top of the range last time: 2.5 kg more. */
    static double weight(Move m, List<Lift> last) { return m.kind != WEIGHT || heaviest(last) <= 0 ? -1 : heaviest(last) + (reachedTop(m, last) ? 2.5 : 0); }

    static String tip(Move m, List<Lift> last) {
        boolean any = last != null && !last.isEmpty(), top = reachedTop(m, last);
        int most = 0; if (any) for (Lift l : last) most = Math.max(most, l.reps);
        if (m.kind == WALK) return "";
        if (m.kind == WEIGHT) return !any ? "First time. Pick a weight you can lift about " + m.lo + " times." : top ? "You did " + m.hi + " on every set last time, so 2.5 kg more." : "Same weight as last time. Go up once every set reaches " + m.hi + ".";
        if (m.kind == HOLD) return !any ? "Hold as long as your form stays good." : top ? "You held " + m.hi + " seconds every time. Try " + (most + 10) + "." : "Longest last time: " + most + " seconds.";
        return !any ? "" : top ? "You did " + m.hi + " on every set last time. Try " + (most + 2) + "." : "Most last time: " + most + ".";
    }

    /** Where the weight buttons start when there is nothing to go by: an empty bar, or something light. */
    static double firstWeight(Move m) { String n = m.name.toLowerCase(Locale.ROOT); return n.contains("barbell") || n.contains("deadlift") || n.contains("hip thrust") || n.contains("bench press") && !n.contains("dumbbell") || n.contains("smith") ? 20 : n.contains("dumbbell") || n.contains("raise") || n.contains("arnold") || n.contains("hammer") ? 5 : 10; }

    /** The count shown first after a set: the same set last time if it used this weight, otherwise the low end, so nothing is ever flattered. */
    static int guess(Move m, List<Lift> last, int set, double kg) { return last != null && set < last.size() && (m.kind != WEIGHT || last.get(set).kg == kg) ? last.get(set).reps : m.lo; }

    static String kg(double k) { return k == Math.rint(k) ? "" + (long) k : "" + Math.round(k * 100) / 100.0; }

    static String said(Lift l) { return l.kind == WEIGHT ? kg(l.kg) + " kg \u00d7 " + l.reps : l.kind == HOLD ? l.reps + " sec" : l.kind == WALK ? l.reps + " min" : l.reps + " reps"; }

    static double lifted(List<Lift> l) { double k = 0; for (Lift x : l) if (x.kind == WEIGHT) k += x.kg * x.reps; return k; }
}
