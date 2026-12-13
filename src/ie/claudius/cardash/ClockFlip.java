package ie.claudius.cardash;

/**
 * The maths of the flip-clock style (#12), Android-free so it runs on a
 * plain JVM. {@link FlipText} draws it.
 *
 * A flip runs t = 0..1 in two halves, like a split-flap display:
 * first the top flap (showing the old digit) folds down from flat to
 * edge-on, then the bottom flap (showing the new digit) folds the rest
 * of the way down from edge-on to flat.
 */
public final class ClockFlip {
    private ClockFlip() {}

    /** Full flip, both halves. Short enough not to pull the eye off the road. */
    public static final long DURATION_MS = 420;

    /**
     * Which characters flip going from {@code from} to {@code to}: only
     * digits that changed. Null when there is nothing to flip, or when the
     * length changed (9:59 -> 10:00 in 12-hour mode re-centres the whole
     * time, so the cells move and a flip would land in the wrong place).
     */
    public static boolean[] changed(String from, String to) {
        if (from == null || to == null || from.length() != to.length()) return null;
        boolean[] out = new boolean[to.length()];
        boolean any = false;
        for (int i = 0; i < to.length(); i++) {
            char a = from.charAt(i), b = to.charAt(i);
            out[i] = a != b && Character.isDigit(b);
            any |= out[i];
        }
        return any ? out : null;
    }

    /** True while the top (old) flap is falling; false once the bottom (new) one is. */
    public static boolean topHalf(float t) {
        return t < 0.5f;
    }

    /**
     * Flap angle from flat, in degrees, 0..90: 90 is edge-on. The top flap
     * accelerates as it falls, the bottom one lands softly.
     */
    public static float angle(float t) {
        t = t < 0f ? 0f : (t > 1f ? 1f : t);
        if (t < 0.5f) {
            float u = t / 0.5f;
            return 90f * u * u;
        }
        float u = (t - 0.5f) / 0.5f;
        float out = 1f - (1f - u) * (1f - u);
        return 90f * (1f - out);
    }

    /** Shadow on a flap, 0..1: darkest edge-on. */
    public static float shade(float t) {
        return angle(t) / 90f * 0.45f;
    }
}
