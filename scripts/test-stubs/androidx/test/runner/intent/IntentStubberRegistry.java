// Minimal stand-in for the androidx.test:monitor class of the same name (that library is only on
// Google's Maven, which scripts/test.sh may not reach). Only what Robolectric calls. Not shipped.
package androidx.test.runner.intent;

public final class IntentStubberRegistry {
    private IntentStubberRegistry() {}

    public static boolean isLoaded() {
        return false;
    }

    public static IntentStubber getInstance() {
        return null;
    }
}
