import ie.claudius.cardash.PhotoFit;

/** Plain-JVM checks for fitting a phone photo to the screen (issue #1) — run with test.sh. */
public class PhotoFitTest {

    private static int failures = 0;

    public static void main(String[] args) {
        // Shrink while decoding, but never below the screen.
        check("12 MP landscape", PhotoFit.sample(4000, 3000, 1, 1280, 720) == 2);
        check("sideways 12 MP", PhotoFit.sample(4000, 3000, 6, 1280, 720) == 2);
        check("small stays", PhotoFit.sample(800, 600, 1, 1280, 720) == 1);
        check("exact double", PhotoFit.sample(2560, 1440, 1, 1280, 720) == 2);
        check("just under double", PhotoFit.sample(2559, 1440, 1, 1280, 720) == 1);
        int s = PhotoFit.sample(30000, 1000, 1, 1280, 720);
        check("panorama fits memory", (long) (30000 / s) * (1000 / s) <= 8_000_000);

        // For each EXIF orientation: where the upright top-left and bottom-right
        // corners are stored in a 400 x 300 bitmap.
        int w = 400, h = 300;
        int[][] corners = {
                { 0, 0, w, h }, { w, 0, 0, h }, { w, h, 0, 0 }, { 0, h, w, 0 },
                { 0, 0, w, h }, { 0, h, w, 0 }, { w, h, 0, 0 }, { w, 0, 0, h } };
        for (int o = 1; o <= 8; o++) {
            int[] c = corners[o - 1];
            float uw = o >= 5 ? h : w, uh = o >= 5 ? w : h;
            float k = Math.max(1280 / uw, 720 / uh);
            float[] m = PhotoFit.matrix(w, h, o, 1280, 720);
            check("orientation " + o + " top left",
                    at(m, c[0], c[1], (1280 - uw * k) / 2, (720 - uh * k) / 2));
            check("orientation " + o + " bottom right",
                    at(m, c[2], c[3], (1280 + uw * k) / 2, (720 + uh * k) / 2));
            // Which way round: the stored x axis runs down the screen exactly when sideways.
            check("orientation " + o + " axes", (m[0] == 0) == (o >= 5) && (m[4] == 0) == (o >= 5));
        }
        float[] odd = PhotoFit.matrix(w, h, 0, 1280, 720), one = PhotoFit.matrix(w, h, 1, 1280, 720);
        check("undefined orientation is upright", java.util.Arrays.equals(odd, one));

        if (failures > 0) {
            System.out.println("PhotoFitTest: " + failures + " FAILED");
            System.exit(1);
        }
        System.out.println("PhotoFitTest: all passed");
    }

    static boolean at(float[] m, float x, float y, float wantX, float wantY) {
        return Math.abs(m[0] * x + m[1] * y + m[2] - wantX) < 0.01f
                && Math.abs(m[3] * x + m[4] * y + m[5] - wantY) < 0.01f;
    }

    static void check(String name, boolean ok) {
        if (!ok) {
            failures++;
            System.out.println("FAIL " + name);
        }
    }
}
