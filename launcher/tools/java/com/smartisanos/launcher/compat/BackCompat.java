package com.smartisanos.launcher.compat;

import android.app.Activity;
import android.os.Build;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

/**
 * Back handling for Activities that use the platform back dispatcher (predictive back is the
 * default from targetSdk 36). Activity.onBackPressed() and KEYCODE_BACK are no longer delivered
 * for the back gesture, so an Activity whose back step is more than finish() registers it here.
 */
public final class BackCompat {
    private BackCompat() {}

    /** Registers {@code onBack} for the Activity window; it lives as long as the window. */
    public static void register(Activity activity, Runnable onBack) {
        if (activity == null || onBack == null || Build.VERSION.SDK_INT < 33) return;
        Api33.register(activity, onBack);
    }

    private static final class Api33 {
        static void register(Activity activity, final Runnable onBack) {
            activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    new OnBackInvokedCallback() {
                        @Override public void onBackInvoked() {
                            onBack.run();
                        }
                    });
        }
    }
}
