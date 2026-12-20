package ie.claudius.cardash.perm;

/**
 * What CarDash needs the user to allow, and on which Android versions it has to ask.
 * Android-free so the rules are tested on the JVM (test/AccessTest.java); the
 * Permissions rows in Settings read the live state and act on it.
 */
public final class Access {

    private Access() {
    }

    /** GPS speed and the weather position. */
    public static final int LOCATION = 0;
    /** Finding and talking to the OBD-II dongle. */
    public static final int BLUETOOTH = 1;
    /** Now playing (track, artwork, transport) via the notification listener. */
    public static final int NOTIFICATIONS = 2;

    public static final int[] ALL = { LOCATION, BLUETOOTH, NOTIFICATIONS };

    /** The row's state. */
    public static final int NOT_NEEDED = 0, ALLOWED = 1, MISSING = 2;

    /**
     * The runtime permissions to request for {@code need} on API {@code sdk}. Empty when no
     * runtime prompt exists for it there: before API 23 everything is granted at install,
     * Bluetooth only became a runtime prompt on API 31, and notification access is never a
     * runtime permission (it is a toggle in system settings, see {@link #special}).
     */
    public static String[] runtime(int need, int sdk) {
        if (sdk < 23) return new String[0];
        switch (need) {
            case LOCATION:
                return new String[] { "android.permission.ACCESS_FINE_LOCATION",
                        "android.permission.ACCESS_COARSE_LOCATION" };
            case BLUETOOTH:
                if (sdk < 31) return new String[0];
                return new String[] { "android.permission.BLUETOOTH_SCAN",
                        "android.permission.BLUETOOTH_CONNECT" };
            default:
                return new String[0];
        }
    }

    /** Granted in a system settings screen rather than by a runtime dialog. */
    public static boolean special(int need) {
        return need == NOTIFICATIONS;
    }

    /**
     * Whether our listener is in Settings.Secure "enabled_notification_listeners": a
     * colon-separated list of flattened components ("pkg/.Cls" or "pkg/pkg.Cls"). Matches the
     * package exactly, so another app whose name merely contains ours doesn't count.
     */
    public static boolean listenerEnabled(String enabled, String pkg) {
        if (enabled == null || pkg == null || pkg.isEmpty()) return false;
        for (String c : enabled.split(":")) {
            int slash = c.indexOf('/');
            String p = (slash < 0 ? c : c.substring(0, slash)).trim();
            if (p.equals(pkg)) return true;
        }
        return false;
    }

    /**
     * Row state from what is granted. {@code granted} holds one flag per permission in
     * {@link #runtime}; for a special need pass its single on/off flag.
     */
    public static int state(int need, int sdk, boolean[] granted) {
        if (!special(need) && runtime(need, sdk).length == 0) return NOT_NEEDED;
        if (granted == null || granted.length == 0) return MISSING;
        // Location: fine is what the speedometer needs; coarse alone is not enough.
        if (need == LOCATION) return granted[0] ? ALLOWED : MISSING;
        for (boolean g : granted) if (!g) return MISSING;
        return ALLOWED;
    }

    /**
     * After the dialog was already shown once and the permission is still missing, Android
     * may refuse to show it again ("don't ask again", or the second denial on API 30+): the
     * button then opens the app's system settings page instead.
     */
    public static boolean openSystemPage(int need, boolean askedBefore, boolean rationale) {
        if (special(need)) return true;
        return askedBefore && !rationale;
    }
}
