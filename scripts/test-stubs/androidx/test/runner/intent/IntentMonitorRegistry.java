// Minimal stand-in for the androidx.test:monitor class of the same name (that library is only on
// Google's Maven, which scripts/test.sh may not reach). Only what Robolectric calls. Not shipped.
package androidx.test.runner.intent;

public final class IntentMonitorRegistry {
    private static IntentMonitor instance;

    private IntentMonitorRegistry() {}

    public static void registerInstance(IntentMonitor m) {
        instance = m;
    }

    public static IntentMonitor getInstance() {
        return instance;
    }
}
