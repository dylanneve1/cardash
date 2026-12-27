package ie.claudius.cardash;

/**
 * Fits a photo to the screen as a wallpaper: how far to shrink it while
 * decoding, then how to turn, scale and centre-crop it. Android-free so
 * it can be tested on a plain JVM; {@link Wallpapers} does the drawing.
 */
public final class PhotoFit {
    private PhotoFit() {}

    /** Decoded at 4 bytes a pixel: 8 MP is 32 MB, about what a small head-unit heap can take. */
    static final long MAX_PIXELS = 8_000_000;

    /** EXIF orientations 5 to 8 are stored on their side. */
    static boolean sideways(int exif) {
        return exif >= 5 && exif <= 8;
    }

    /**
     * Power-of-two decode shrink (BitmapFactory's inSampleSize): as small
     * as still covers the screen, and smaller than that if a very long
     * picture would otherwise not fit in memory.
     */
    public static int sample(int w, int h, int exif, int screenW, int screenH) {
        int uw = sideways(exif) ? h : w, uh = sideways(exif) ? w : h;
        int s = 1;
        while (uw / (s * 2) >= screenW && uh / (s * 2) >= screenH) s *= 2;
        while ((long) (w / s) * (h / s) > MAX_PIXELS) s *= 2;
        return s;
    }

    /**
     * Row-major 3x3 matrix (android.graphics.Matrix order) that draws a
     * w x h bitmap upright, filling the screen, centred, overflow cropped.
     */
    public static float[] matrix(int w, int h, int exif, int screenW, int screenH) {
        // Stored (x, y) -> upright (a*x + b*y + c, d*x + e*y + f).
        float a = 1, b = 0, c = 0, d = 0, e = 1, f = 0;
        switch (exif) {
            case 2: a = -1; c = w; break;                               // mirrored
            case 3: a = -1; c = w; e = -1; f = h; break;                // upside down
            case 4: e = -1; f = h; break;
            case 5: a = 0; b = 1; d = 1; e = 0; break;
            case 6: a = 0; b = -1; c = h; d = 1; e = 0; break;          // turn 90 clockwise
            case 7: a = 0; b = -1; c = h; d = -1; e = 0; f = w; break;
            case 8: a = 0; b = 1; d = -1; e = 0; f = w; break;          // turn 90 anticlockwise
            default: break;
        }
        float uw = sideways(exif) ? h : w, uh = sideways(exif) ? w : h;
        float s = Math.max(screenW / uw, screenH / uh);
        float dx = (screenW - uw * s) / 2f, dy = (screenH - uh * s) / 2f;
        return new float[] {
                a * s, b * s, c * s + dx,
                d * s, e * s, f * s + dy,
                0, 0, 1 };
    }
}
