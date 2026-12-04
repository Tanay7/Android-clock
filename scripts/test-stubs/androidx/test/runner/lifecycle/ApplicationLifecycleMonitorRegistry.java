// Minimal stand-in for the androidx.test:monitor class of the same name (that library is only on
// Google's Maven, which scripts/test.sh may not reach). Only what Robolectric calls. Not shipped.
package androidx.test.runner.lifecycle;

public final class ApplicationLifecycleMonitorRegistry {
    private static ApplicationLifecycleMonitor instance;

    private ApplicationLifecycleMonitorRegistry() {}

    public static void registerInstance(ApplicationLifecycleMonitor m) {
        instance = m;
    }

    public static ApplicationLifecycleMonitor getInstance() {
        return instance;
    }
}
