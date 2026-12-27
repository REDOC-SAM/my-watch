package app.mywatch;

import java.io.ByteArrayOutputStream;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** The questions about recorded workouts, and the list the watch answers with. */
public class GymTest {
    public static void main(String[] a) throws Exception {
        ProtocolTest.sends(Protocol.askWorkouts(0x6b29cc68L, 0x6b30eac5L), "01 e8 aa 01 08 6b 29 cc 68 6b 30 ea c5");
        ProtocolTest.sends(Protocol.askWorkout(3), "01 e8 aa 02 02 00 03");
        ProtocolTest.sends(Protocol.askBeats(3, 0), "01 e8 aa 03 05 00 03 00 00 00");
        ProtocolTest.sends(Protocol.askBeats(3, 1), "01 e8 aa 03 05 00 03 00 01 00");
        for (String no : new String[]{"01 e8 ab 02 02 00 03", "01 e8 aa 02 02 00 03 00", "01 e8 aa 02 02", "01 e8 aa 03 05 00 03 00 00 01", "01 e8 aa 04 02 00 03", "01 e8 aa 01 08 6b 30 ea c5 6b 29 cc 68", "01 e8 ab 01 01 01", "01 e8 aa 03 05 00 03 00 00", "01 e8 aa 05"})
            ProtocolTest.check(!Protocol.isAllowed(ProtocolTest.h(no)), "must block " + no);
        ProtocolTest.check(Protocol.workoutEnded(ProtocolTest.h("01 e8 ac 01 fd a4")) && !Protocol.workoutEnded(ProtocolTest.h("01 e8 aa 01 fd fd 42")), "end of a workout");
        ProtocolTest.check(Gym.list(ProtocolTest.h("00 00")).isEmpty() && Gym.list(ProtocolTest.h("00 02 00 03 00 02 00 00 00 00")) == null, "list lengths");
        List<Gym.Workout> two = Gym.list(ProtocolTest.h("00 02 00 03 00 02 00 00 00 00 00 04 00 09 00 00 00 00"));
        ProtocolTest.check(two.size() == 2 && two.get(1).id == 4 && two.get(1).pages == 9, "two workouts");
        System.out.println("gym tests passed");
    }
}
