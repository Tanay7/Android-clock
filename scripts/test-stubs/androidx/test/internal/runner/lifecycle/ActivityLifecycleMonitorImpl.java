// Minimal stand-in for the androidx.test:monitor class of the same name (that library is only on
// Google's Maven, which scripts/test.sh may not reach). Only what Robolectric calls. Not shipped.
package androidx.test.internal.runner.lifecycle;

import android.app.Activity;

import androidx.test.runner.lifecycle.ActivityLifecycleMonitor;
import androidx.test.runner.lifecycle.Stage;

public final class ActivityLifecycleMonitorImpl implements ActivityLifecycleMonitor {
    public ActivityLifecycleMonitorImpl() {}

    public void signalLifecycleChange(Stage stage, Activity activity) {}
}
