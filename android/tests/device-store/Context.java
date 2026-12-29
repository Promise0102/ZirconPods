// SPDX-License-Identifier: GPL-3.0-only
package android.content;

import java.util.HashMap;
import java.util.Map;

/** Host-only subset. Each application instance has independent preference files. */
public final class Context {
    public static final int MODE_PRIVATE = 0;
    private final Map<String, SharedPreferences> files = new HashMap<>();
    public Context getApplicationContext() { return this; }
    public SharedPreferences getSharedPreferences(String name, int mode) {
        if (mode != MODE_PRIVATE) throw new AssertionError("Unexpected preference mode");
        return files.computeIfAbsent(name, ignored -> new SharedPreferences());
    }
}
