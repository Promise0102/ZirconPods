// SPDX-License-Identifier: GPL-3.0-only
package android.content;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** In-memory, single-threaded apply/commit. Changes are invisible until committed. */
public final class SharedPreferences {
    private final Map<String, Object> values = new HashMap<>();
    public Map<String, ?> getAll() { return new HashMap<>(values); }
    public boolean contains(String k) { return values.containsKey(k); }
    public String getString(String k, String d) { return (String) values.getOrDefault(k, d); }
    public int getInt(String k, int d) { return (int) values.getOrDefault(k, d); }
    public long getLong(String k, long d) { return (long) values.getOrDefault(k, d); }
    public boolean getBoolean(String k, boolean d) { return (boolean) values.getOrDefault(k, d); }
    @SuppressWarnings("unchecked")
    public Set<String> getStringSet(String k, Set<String> d) {
        return (Set<String>) values.getOrDefault(k, d);
    }
    public Editor edit() { return new Editor(); }

    public final class Editor {
        private final Map<String, Object> changes = new HashMap<>();
        private boolean clearing;
        public Editor putString(String k, String v) { changes.put(k, v); return this; }
        public Editor putInt(String k, int v) { changes.put(k, v); return this; }
        public Editor putLong(String k, long v) { changes.put(k, v); return this; }
        public Editor putBoolean(String k, boolean v) { changes.put(k, v); return this; }
        public Editor putStringSet(String k, Set<String> v) { changes.put(k, new HashSet<>(v)); return this; }
        public Editor remove(String k) { changes.put(k, null); return this; }
        public Editor clear() { clearing = true; return this; }
        public boolean commit() { apply(); return true; }
        public void apply() {
            if (clearing) values.clear();
            changes.forEach((k,v) -> { if (v == null) values.remove(k); else values.put(k, v); });
            changes.clear();
            clearing = false;
        }
    }
}
