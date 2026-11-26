package com.rsswidget.ng;

import android.content.SharedPreferences;
import java.time.Instant;

final class Diagnostics {
    static final String ENABLED = "diagnostics_enabled";
    private static final String LOG = "diagnostic_log";
    private static final int MAX_LENGTH = 16_384;

    private Diagnostics() {}

    static synchronized void setEnabled(Store store, boolean enabled) {
        store.settings.edit().putBoolean(ENABLED, enabled).apply();
        if (enabled) record(store, "Diagnostic logging enabled");
        else store.refreshState.edit().remove(LOG).apply();
    }

    static synchronized void record(Store store, String event) {
        if (!store.settings.getBoolean(ENABLED, false)) return;
        SharedPreferences state = store.refreshState;
        String log = state.getString(LOG, "") + Instant.now() + " " + event + "\n";
        if (log.length() > MAX_LENGTH) {
            log = log.substring(log.indexOf('\n', log.length() - MAX_LENGTH) + 1);
        }
        state.edit().putString(LOG, log).apply();
    }

    static synchronized String snapshot(Store store) {
        return store.refreshState.getString(LOG, "");
    }
}
