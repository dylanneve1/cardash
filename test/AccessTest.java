import ie.claudius.cardash.perm.Access;

/** Plain-JVM checks for the Permissions rows' rules — run with test.sh. */
public class AccessTest {

    private static int failures = 0;

    public static void main(String[] args) {
        // Which runtime permissions are asked, per API level.
        eq("loc api 22", Access.runtime(Access.LOCATION, 22).length, 0);
        eq("loc api 27", Access.runtime(Access.LOCATION, 27).length, 2);
        eq("bt api 30", Access.runtime(Access.BLUETOOTH, 30).length, 0);
        eq("bt api 31", Access.runtime(Access.BLUETOOTH, 31).length, 2);
        eq("notif never runtime", Access.runtime(Access.NOTIFICATIONS, 34).length, 0);
        check("fine first", "android.permission.ACCESS_FINE_LOCATION".equals(Access.runtime(Access.LOCATION, 30)[0]));

        // States.
        eq("bt on 11 not needed", Access.state(Access.BLUETOOTH, 30, null), Access.NOT_NEEDED);
        eq("loc on 5 not needed", Access.state(Access.LOCATION, 21, null), Access.NOT_NEEDED);
        eq("loc fine", Access.state(Access.LOCATION, 30, new boolean[] { true, true }), Access.ALLOWED);
        eq("loc coarse only", Access.state(Access.LOCATION, 31, new boolean[] { false, true }), Access.MISSING);
        eq("bt half", Access.state(Access.BLUETOOTH, 31, new boolean[] { true, false }), Access.MISSING);
        eq("bt both", Access.state(Access.BLUETOOTH, 33, new boolean[] { true, true }), Access.ALLOWED);
        eq("notif off", Access.state(Access.NOTIFICATIONS, 21, new boolean[] { false }), Access.MISSING);
        eq("notif on", Access.state(Access.NOTIFICATIONS, 30, new boolean[] { true }), Access.ALLOWED);
        eq("notif unknown", Access.state(Access.NOTIFICATIONS, 30, null), Access.MISSING);

        // The notification listener list.
        String pkg = "ie.claudius.cardash";
        check("null", !Access.listenerEnabled(null, pkg));
        check("empty", !Access.listenerEnabled("", pkg));
        check("ours short", Access.listenerEnabled("ie.claudius.cardash/.media.NotificationListener", pkg));
        check("ours among others", Access.listenerEnabled(
                "com.a/com.a.L:ie.claudius.cardash/ie.claudius.cardash.media.NotificationListener", pkg));
        check("prefix is not ours", !Access.listenerEnabled("ie.claudius.cardash2/.L", pkg));
        check("contains is not ours", !Access.listenerEnabled("com.x/ie.claudius.cardash.Fake", pkg));

        // Dialog or the system page.
        check("first ask: dialog", !Access.openSystemPage(Access.LOCATION, false, false));
        check("rationale: dialog", !Access.openSystemPage(Access.LOCATION, true, true));
        check("refused: system page", Access.openSystemPage(Access.LOCATION, true, false));
        check("notif: always settings", Access.openSystemPage(Access.NOTIFICATIONS, false, false));

        if (failures > 0) {
            System.out.println("AccessTest: " + failures + " FAILED");
            System.exit(1);
        }
        System.out.println("AccessTest: ok");
    }

    private static void check(String name, boolean ok) {
        if (!ok) {
            failures++;
            System.out.println("FAIL " + name);
        }
    }

    private static void eq(String name, int got, int want) {
        if (got != want) {
            failures++;
            System.out.println("FAIL " + name + ": got " + got + ", want " + want);
        }
    }
}
