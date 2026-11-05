package charter.mc;

import charter.mc.land.RefusalLog;

/** A dispenser farm gets one log line a minute for each shooter and place, not one a hit. */
final class RefusalLogTest {

    private RefusalLogTest() {
    }

    static void run() {
        RefusalLog log = new RefusalLog();
        long minute = RefusalLog.WINDOW_MILLIS;
        FabricSuite.check("the first refusal is logged", log.admit("egg|chunk", 0) == 0);
        FabricSuite.check("the next hit stays quiet", log.admit("egg|chunk", 1) == -1);
        FabricSuite.check("so does one just inside the minute", log.admit("egg|chunk", minute - 1) == -1);
        FabricSuite.check("another place is its own line", log.admit("egg|elsewhere", 1) == 0);
        FabricSuite.check("another shooter is its own line", log.admit("Bob|chunk", 1) == 0);
        FabricSuite.check("a minute on it logs and names the two held back", log.admit("egg|chunk", minute) == 2);
        FabricSuite.check("the count starts again", log.admit("egg|chunk", minute + 1) == -1);
        FabricSuite.check("and only those are named next", log.admit("egg|chunk", 2 * minute) == 1);

        RefusalLog full = new RefusalLog();
        for (int i = 0; i < 3000; i++) full.admit("old" + i, 0);
        FabricSuite.check("old places are tidied without losing a new one", full.admit("new", minute) == 0);
        FabricSuite.check("a place still inside its minute is kept", full.admit("new", minute + 1) == -1);
    }
}
