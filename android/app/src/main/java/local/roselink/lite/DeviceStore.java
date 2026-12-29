// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** One atomic preferences edit per library mutation. The key is always the address,
 * never the editable display name. All writes are made on the service's main thread. */
public final class DeviceStore {
    static final String PREFS = "rose_devices_v1";
    private static final String KEYS = "addresses", ACTIVE = "active", LEGACY = "legacy";
    private DeviceStore() {}
    private static SharedPreferences prefs(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!p.getBoolean("migrated", false)) migrate(c, p);
        return p;
    }
    static String normalize(String address) {
        return address != null && AutoConnectPolicy.matches(address, address)
            ? address.toUpperCase(Locale.ROOT) : "";
    }
    private static synchronized void migrate(Context c, SharedPreferences p) {
        if (p.getBoolean("migrated", false)) return;
        SharedPreferences old = c.getSharedPreferences("auto_connection", Context.MODE_PRIVATE);
        String a = normalize(old.getString("address", ""));
        SharedPreferences.Editor out = p.edit().putBoolean("migrated", true);
        if (!a.isEmpty()) {
            int color = c.getSharedPreferences("appearance", Context.MODE_PRIVATE).getInt("product_color", 0);
            // v0.16 knew only Zircon. Do not make the legacy guess a permanent override.
            out.putStringSet(KEYS, Collections.singleton(a)).putString(ACTIVE,a).putString(LEGACY,a)
                .putString(a+".name","ROSE Zircon").putBoolean(a+".migrated",true)
                .putBoolean(a+".confirmed",true).putInt(a+".color",clamp(color))
                .putBoolean(a+".auto",old.getBoolean("enabled",true))
                .putBoolean(a+".paused",old.getBoolean("paused",false))
                .putBoolean(a+".disconnected",old.getBoolean("disconnected",false));
        }
        out.apply();
    }

    public static final class Entry {
        public final String address, name, alias, modelOverride, modelId, detectedId;
        public final boolean autoConnect, confirmed, migrated, manufacturerMatch, audioOnly;
        public final int color;
        public final long lastConnected;
        Entry(SharedPreferences p, String a) {
            address = a;
            name = p.getString(a+".name","");
            alias = p.getString(a+".alias","");
            modelOverride = p.getString(a+".model","");
            String advertised = p.getString(a+".manufacturer","");
            manufacturerMatch = ModelCatalog.known(advertised);
            detectedId = manufacturerMatch ? advertised : ModelCatalog.identify(name);
            modelId = modelOverride.isEmpty() ? detectedId
                    : ModelCatalog.known(modelOverride) ? modelOverride : ModelCatalog.UNKNOWN;
            color = ProductCatalog.normalize(modelId, p.getInt(a+".color",ProductCatalog.initialColor(modelId,name)));
            autoConnect = p.getBoolean(a+".auto",true);
            lastConnected = p.getLong(a+".last",0);
            migrated = p.getBoolean(a+".migrated",false);
            confirmed = p.getBoolean(a+".confirmed",false);
            audioOnly = p.getBoolean(a+".audio_only",false);
        }
        public String displayName() {
            if (!alias.isEmpty()) return alias;
            if (!name.isEmpty()) return name;
            return ModelCatalog.label(modelId);
        }
        public String controlModel() { return audioOnly ? ModelCatalog.UNKNOWN : modelId; }
    }

    private static int clamp(int color) { return Math.max(0,Math.min(color,2)); }
    private static Set<String> keys(SharedPreferences p) {
        return new HashSet<>(p.getStringSet(KEYS,Collections.emptySet()));
    }
    private static String clean(String s, int limit) {
        if (s == null) return "";
        String text = s.replaceAll("[\\p{Cntrl}\\u202a-\\u202e\\u2066-\\u2069]", "").trim();
        int end = Math.min(text.length(),limit);
        if (end > 0 && Character.isHighSurrogate(text.charAt(end-1))) end--;
        return text.substring(0,end);
    }
    public static String activeAddress(Context c) { return prefs(c).getString(ACTIVE,""); }
    public static String legacyAddress(Context c) { return prefs(c).getString(LEGACY,""); }
    static Entry get(Context c, String address) {
        String a = normalize(address);
        if (a.isEmpty()) return null;
        SharedPreferences p = prefs(c);
        return p.contains(a+".name") ? new Entry(p,a) : null;
    }
    static Entry active(Context c) { return get(c,activeAddress(c)); }
    static List<Entry> all(Context c) {
        SharedPreferences p = prefs(c);
        List<Entry> list = new ArrayList<>();
        for (String a : keys(p)) {
            Entry entry = get(c,a);
            if (entry != null) list.add(entry);
        }
        String current = activeAddress(c);
        list.sort(Comparator.comparing((Entry e) -> !e.address.equals(current))
            .thenComparing(Comparator.comparingLong((Entry e) -> e.lastConnected).reversed())
            .thenComparing(Entry::displayName).thenComparing(e -> e.address));
        return list;
    }
    static void save(Context c, String address, String name, String manufacturer) {
        save(c,address,name,manufacturer,false);
    }
    static void save(Context c, String address, String name, String manufacturer, boolean audioOnly) {
        String a = normalize(address), title = clean(name,96);
        if (a.isEmpty() || title.isEmpty()) return;
        SharedPreferences p = prefs(c);
        Set<String> keys = keys(p);
        if (!keys.add(a)) return;
        SharedPreferences.Editor out = p.edit().putStringSet(KEYS,keys).putString(a+".name",title)
            .putBoolean(a+".audio_only",audioOnly);
        if (ModelCatalog.known(manufacturer) && (Advertisement.agreesName(title,manufacturer)
                || !ModelCatalog.known(ModelCatalog.identify(title))))
            out.putString(a+".manufacturer",manufacturer);
        if (activeAddress(c).isEmpty()) out.putString(ACTIVE,a);
        if (legacyAddress(c).isEmpty()) {
            out.putString(LEGACY,a);
            if (ModelCatalog.ZIRCON.equals(ModelCatalog.identify(title)))
                out.putInt(a+".color",clamp(c.getSharedPreferences("appearance",0).getInt("product_color",0)));
        }
        out.apply();
    }
    // Record a changed *Bluetooth* name, independently of the user's local alias.
    static boolean observed(Context c, String address, String name, String manufacturer) {
        Entry e = get(c,address);
        String title = clean(name,96);
        if (e == null || title.isEmpty()) return false;
        String a = e.address;
        boolean strong = ModelCatalog.known(manufacturer);
        if (strong && ModelCatalog.known(ModelCatalog.identify(title))
                && !Advertisement.agreesName(title,manufacturer)) return false;
        String id = strong ? manufacturer : e.manufacturerMatch ? e.detectedId : ModelCatalog.identify(title);
        if (e.migrated && !ModelCatalog.known(id)) return false;
        if (title.equals(e.name) && (!strong || e.manufacturerMatch && id.equals(e.detectedId))) return false;
        SharedPreferences.Editor out = prefs(c).edit().putString(a+".name",title).remove(a+".migrated");
        if (strong) out.putString(a+".manufacturer",id);
        boolean reset = strong || !DeviceCapabilities.compatibleChoice(title,e.modelOverride);
        if (reset) out.remove(a+".model");
        if ((reset || e.modelOverride.isEmpty()) && !id.equals(e.modelId)) {
            if (prefs(c).contains(a+".color"))
                out.putInt(a+".color", ProductCatalog.correctedColor(e.modelId,id,e.color,title));
            out.remove(a+".confirmed").remove(a+".last").remove(a+".attempt");
        }
        out.apply();
        return true;
    }
    static void edit(Context c, String address, String alias, String override, boolean auto, int color) {
        Entry e = get(c,address);
        if (e == null || override == null || (!override.isEmpty() && !ModelCatalog.known(override))) return;
        if (!override.isEmpty() && ((e.manufacturerMatch && !e.detectedId.equals(override))
                || (!e.migrated && !DeviceCapabilities.compatibleChoice(e.name,override)))) return;
        String a = e.address;
        String id = override.isEmpty() ? e.detectedId : override;
        SharedPreferences.Editor out = prefs(c).edit().putString(a+".alias", clean(alias,24))
            .putString(a+".model", override).putBoolean(a+".auto",auto)
            .putInt(a+".color",ProductCatalog.normalize(id,color));
        if (!override.equals(e.modelOverride)) {
            if (!id.equals(e.modelId)) out.remove(a+".last").remove(a+".confirmed");
            out.remove(a+".attempt").remove(a+".result");
        }
        if (auto != e.autoConnect) out.remove(a+".paused").remove(a+".disconnected").remove(a+".attempt");
        out.apply();
    }
    static void select(Context c, String address) {
        Entry e = get(c,address);
        if (e != null) prefs(c).edit().putString(ACTIVE,e.address).apply();
    }
    static void connected(Context c, String address) {
        Entry e = get(c,address);
        if (e != null && e.address.equals(activeAddress(c))) prefs(c).edit()
            .putLong(e.address+".last",System.currentTimeMillis()).putBoolean(e.address+".confirmed",true)
            .remove(e.address+".paused").remove(e.address+".disconnected").apply();
    }
    static void forget(Context c, String address) {
        Entry e = get(c,address);
        if (e == null) return;
        SharedPreferences p = prefs(c);
        Set<String> keys = keys(p);
        keys.remove(e.address);
        SharedPreferences.Editor out = p.edit().putStringSet(KEYS,keys);
        for (String key : p.getAll().keySet()) if (key.startsWith(e.address+".")) out.remove(key);
        if (e.address.equals(activeAddress(c))) {
            String replacement = "";
            for (Entry other : all(c)) if (!other.address.equals(e.address)) { replacement = other.address; break; }
            out.putString(ACTIVE,replacement);
        }
        out.apply();
        // Never reimport the previous app's stale target.
        if (e.address.equals(legacyAddress(c))) {
            c.getSharedPreferences("auto_connection",0).edit().clear().apply();
            c.getSharedPreferences("appearance",0).edit().remove("product_color").apply();
        }
    }
}
