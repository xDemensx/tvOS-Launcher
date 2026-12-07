package com.techgenius.tvoslauncher;

import android.os.Build;
import android.view.KeyEvent;

/** Compatibility with the physical-volume policy measured on TCL G05 Android 11. */
final class TclVolumePolicy {
    private TclVolumePolicy() { }

    static boolean enabled() {
        return Build.VERSION.SDK_INT == 30
                && "TCL".equalsIgnoreCase(Build.MANUFACTURER)
                && "G05".equalsIgnoreCase(Build.DEVICE);
    }

    static boolean alreadyHandled(KeyEvent event) {
        if (!enabled() || event == null || event.getDeviceId() < 0) return false;
        int action = event.getAction();
        int code = event.getKeyCode();
        // This firmware applies physical volume before accessibility. Passing its filtered
        // copy onward doubles DOWN/UP edges. Let the native policy also handle hold/release;
        // do not inject keys or change the volume ourselves. Synthetic keys still pass through.
        return (action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_UP)
                && (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN);
    }
}
