import ie.claudius.cardash.ClockFlip;

/** Plain-JVM checks for the flip-clock maths (#12, part 2). */
public class ClockFlipTest {

    private static int failures = 0;

    public static void main(String[] args) {
        boolean[] c = ClockFlip.changed("12:09", "12:10");
        check("minute tens and units flip", c != null && !c[0] && !c[1] && !c[2] && c[3] && c[4]);
        c = ClockFlip.changed("12:59", "13:00");
        check("hour units, minute tens and units flip", c != null && !c[0] && c[1] && !c[2] && c[3] && c[4]);
        c = ClockFlip.changed("23:59", "00:00");
        check("midnight flips every digit, never the colon", c != null && c[0] && c[1] && !c[2] && c[3] && c[4]);
        check("same time: nothing to flip", ClockFlip.changed("12:10", "12:10") == null);
        check("first draw: nothing to flip", ClockFlip.changed(null, "12:10") == null);
        check("length change (9:59 -> 10:00): no flip", ClockFlip.changed("9:59", "10:00") == null);

        check("starts flat", ClockFlip.angle(0f) == 0f);
        check("edge-on at the middle", Math.abs(ClockFlip.angle(0.5f) - 90f) < 0.01f);
        check("lands flat", Math.abs(ClockFlip.angle(1f)) < 0.01f);
        check("clamped below", ClockFlip.angle(-1f) == 0f);
        check("clamped above", Math.abs(ClockFlip.angle(2f)) < 0.01f);
        check("top flap first", ClockFlip.topHalf(0.2f) && !ClockFlip.topHalf(0.7f));
        float prev = -1f;
        boolean rising = true;
        for (int i = 0; i <= 50; i++) {
            float a = ClockFlip.angle(i / 100f);
            if (a < prev) rising = false;
            prev = a;
        }
        check("top flap only ever falls", rising);
        check("top flap accelerates", ClockFlip.angle(0.25f) < 45f);
        check("bottom flap lands softly", ClockFlip.angle(0.75f) < 45f);
        check("shade peaks edge-on", ClockFlip.shade(0.5f) > ClockFlip.shade(0.25f)
                && ClockFlip.shade(1f) < 0.01f);

        if (failures > 0) {
            System.out.println(failures + " flip-clock check(s) failed");
            System.exit(1);
        }
        System.out.println("ClockFlipTest: all checks passed");
    }

    static void check(String name, boolean ok) {
        if (!ok) {
            failures++;
            System.out.println("FAIL " + name);
        }
    }
}
