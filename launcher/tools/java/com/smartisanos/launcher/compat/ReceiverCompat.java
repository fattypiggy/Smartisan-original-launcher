package com.smartisanos.launcher.compat;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;

/**
 * Runtime receiver registration for targetSdk 34+.
 *
 * <p>Android 14 rejects context-registered receivers without an explicit export flag when they
 * listen for non-system broadcasts. The original Launcher receivers listen for Smartisan theme,
 * calendar and package broadcasts sent by other packages, so they keep the exported behavior
 * they had while the APK targeted API 28. Original smali call sites are redirected here instead
 * of being rewritten one by one.
 */
public final class ReceiverCompat {
    private ReceiverCompat() {}

    public static Intent register(Context context, BroadcastReceiver receiver, IntentFilter filter) {
        if (Build.VERSION.SDK_INT >= 33) {
            return context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        }
        return context.registerReceiver(receiver, filter);
    }

    public static Intent register(Context context, BroadcastReceiver receiver, IntentFilter filter,
            String permission, Handler handler) {
        if (Build.VERSION.SDK_INT >= 33) {
            return context.registerReceiver(receiver, filter, permission, handler,
                    Context.RECEIVER_EXPORTED);
        }
        return context.registerReceiver(receiver, filter, permission, handler);
    }
}
