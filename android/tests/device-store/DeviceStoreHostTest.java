// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

import android.content.Context;
import java.util.Collections;
import java.util.Locale;
import java.util.Objects;

/** Exercises production DeviceStore, AudioProfiles and model JNI against fake preference files. */
public final class DeviceStoreHostTest {
    private static final String A = fake("AA"), B = fake("BB"), C = fake("CC");
    private static int count;
    private static String fake(String last) { return String.join(":", "02", "00", "00", "00", "00", last); }
    private static void test(boolean condition) {
        count++;
        if (!condition) throw new AssertionError("Failed device-store check " + count);
    }

    private static void write(AudioProfiles p, String mark) {
        p.getSound().edit().putString("custom", mark).apply();
        p.getPresets().edit().putString("presets", mark)
            .putStringSet("favorite_eq_ids", Collections.singleton("style:" + mark))
            .putBoolean("favorites_only", true).apply();
        p.getPhone().edit().putString("gains", mark).putBoolean("global", true).apply();
    }
    private static void verify(Context c, String mark) {
        AudioProfiles p = new AudioProfiles(c);
        test(Objects.equals(p.getSound().getString("custom", null), mark));
        test(Objects.equals(p.getPresets().getString("presets", null), mark));
        test(Objects.equals(p.getPhone().getString("gains", null), mark));
        test(p.getPhone().getBoolean("global", false) == (mark != null));
        test(p.getPresets().getBoolean("favorites_only", false) == (mark != null));
        test(p.getPresets().getStringSet("favorite_eq_ids", Collections.emptySet()).equals(
            mark == null ? Collections.emptySet() : Collections.singleton("style:" + mark)));
    }
    private static void remove(Context c, String address) {
        DeviceStore.forget(c, address);
        AudioProfiles.forget(c, address);
    }

    private static void exercise(boolean migrated) {
        Context c = new Context();
        String lower = A.toLowerCase(Locale.ROOT);
        if (migrated) c.getSharedPreferences("auto_connection", 0).edit()
            .putString("address", lower).putBoolean("enabled", false).putBoolean("paused", true).apply();
        c.getSharedPreferences("appearance", 0).edit().putInt("product_color", 2).apply();
        // Seed the exact unsuffixed 0.16 stores before the new code first opens them.
        c.getSharedPreferences("sound_center", 0).edit().putString("custom", "old").apply();
        c.getSharedPreferences("phone_eq", 0).edit().putString("gains", "old").putBoolean("global", true).apply();
        c.getSharedPreferences("custom_eq_presets", 0).edit().putString("presets", "old")
            .putStringSet("favorite_eq_ids", Collections.singleton("style:old")).putBoolean("favorites_only", true).apply();
        test(DeviceStore.activeAddress(c).equals(migrated ? A : ""));
        verify(c, "old");
        DeviceStore.save(c, "invalid", "ROSE Zircon", "");
        DeviceStore.save(c, C, "   ", "");
        test(DeviceStore.all(c).size() == (migrated ? 1 : 0));
        DeviceStore.save(c, lower, "ROSE Zircon", "");
        DeviceStore.save(c, A, "duplicate", "");
        test(DeviceStore.all(c).size() == 1);
        DeviceStore.Entry first = DeviceStore.active(c);
        test(first.address.equals(A) && first.modelId.equals("zircon") && first.color == 2);
        test(first.autoConnect != migrated && first.migrated == migrated && first.confirmed == migrated);
        test(DeviceStore.legacyAddress(c).equals(A));
        AudioProfiles old = new AudioProfiles(c);
        verify(c, "old");
        DeviceStore.edit(c, A, "  Desk\n  ", "", false, 9);
        test(DeviceStore.active(c).displayName().equals("Desk"));
        test(!DeviceStore.active(c).autoConnect && DeviceStore.active(c).color == 2);
        DeviceStore.edit(c, A, "rejected", "not_a_model", true, 0);
        test(DeviceStore.active(c).alias.equals("Desk"));
        DeviceStore.save(c, B, "ROSE EarFeel i7", "");
        DeviceStore.save(c, C, "unrecognized local name", "");
        test(DeviceStore.all(c).size() == 3 && DeviceStore.activeAddress(c).equals(A));
        DeviceStore.select(c, "invalid");
        test(DeviceStore.activeAddress(c).equals(A));
        DeviceStore.connected(c, B);
        test(!DeviceStore.get(c, B).confirmed);
        DeviceStore.select(c, B);
        test(!old.isCurrent());
        test(DeviceStore.all(c).get(0).modelId.equals("earfeel_i7"));
        verify(c, null);
        write(new AudioProfiles(c), "second");
        DeviceStore.connected(c, B);
        test(DeviceStore.get(c, B).confirmed && DeviceStore.get(c, B).lastConnected > 0);
        DeviceStore.select(c, C);
        verify(c, null);
        DeviceStore.edit(c, C, "Office", "earfeel_i7", true, 1);
        test(DeviceStore.active(c).modelId.equals("earfeel_i7"));
        test(DeviceStore.observed(c, C, "renamed", "zircon"));
        DeviceStore.Entry observed = DeviceStore.active(c);
        test(observed.modelId.equals("zircon") && observed.manufacturerMatch);
        test(observed.alias.equals("Office") && observed.color == 1 && observed.modelOverride.isEmpty());
        DeviceStore.edit(c, C, "no", "earfeel_i7", false, 0);
        test(DeviceStore.active(c).displayName().equals("Office"));
        DeviceStore.select(c, A);
        test(old.isCurrent());
        verify(c, "old");
        DeviceStore.select(c, B);
        verify(c, "second");
        DeviceStore.select(c, A);
        remove(c, A);
        test(DeviceStore.activeAddress(c).equals(B));
        test(DeviceStore.get(c, A) == null && !old.isCurrent());
        verify(c, "second");
        DeviceStore.save(c, A, "ROSE Zircon", "");
        DeviceStore.select(c, A);
        test(!old.isCurrent());
        verify(c, null);
        write(new AudioProfiles(c), "new");
        remove(c, B);
        test(DeviceStore.activeAddress(c).equals(A));
        verify(c, "new");
        DeviceStore.save(c, B, "ROSE EarFeel i7", "");
        DeviceStore.select(c, B);
        verify(c, null);
        remove(c, C);
        remove(c, A);
        remove(c, B);
        test(DeviceStore.all(c).isEmpty() && DeviceStore.activeAddress(c).isEmpty());
        test(DeviceStore.legacyAddress(c).equals(A));
        verify(c, null);
    }
    public static void main(String[] args) {
        exercise(false);
        exercise(true);
        Context c = new Context();
        DeviceStore.save(c,A,"ROSE EarFeel i7","",true);
        test(DeviceStore.active(c).controlModel().equals("unknown"));
        test(DeviceStore.active(c).modelId.equals("earfeel_i7"));
        DeviceStore.save(c,B,"ROSE Ceramics MK2","ceramics_mk2_8912f");
        test(DeviceStore.get(c,B).manufacturerMatch && DeviceStore.get(c,B).modelId.equals("ceramics_mk2_8912f"));
        DeviceStore.edit(c,B,"blocked","earfeel_i7",true,2);
        test(DeviceStore.get(c,B).alias.isEmpty());
        DeviceStore.save(c,C,"ROSE Earfeel i5","earfeel_i7");
        test(DeviceStore.get(c,C).controlModel().equals("earfree_i5"));
        DeviceStore.edit(c,C,"blocked","zircon",true,1);
        test(DeviceStore.get(c,C).modelOverride.isEmpty());
        Context photos = new Context();
        DeviceStore.save(photos,A,"ROSE Ceramics MK2","");
        DeviceStore.edit(photos,A,"日常","",true,2);
        test(DeviceStore.observed(photos,A,"ROSE Ceramics MK2","ceramics_mk2_8912f"));
        test(DeviceStore.active(photos).color == 2);
        test(ProductCatalog.asset(DeviceStore.active(photos).modelId,2).contains("8912f_2"));
        DeviceStore.save(photos,B,"ROSE EarFeel i7","");
        DeviceStore.edit(photos,B,"日常","",true,1);
        DeviceStore.select(photos,B);
        test(DeviceStore.active(photos).color == 1);
        test(ProductCatalog.asset(DeviceStore.active(photos).modelId,1).equals("products/earfeel_i7_1.webp"));
        DeviceStore.select(photos,A);
        test(DeviceStore.active(photos).modelId.equals("ceramics_mk2_8912f"));
        DeviceStore.save(photos,C,"ROSE CERAMICS-X-GREEN","");
        DeviceStore.select(photos,C);
        test(DeviceStore.active(photos).color == 3);
        DeviceStore.edit(photos,C,"日常","",true,3);
        test(DeviceStore.get(photos,C).color == 3);
        DeviceStore.edit(photos,C,"日常","",false,0);
        test(DeviceStore.active(photos).color == 0);
        test(!DeviceStore.active(photos).autoConnect);
        test(DeviceStore.observed(photos,C,"EarFeel i7",""));
        test(DeviceStore.active(photos).modelId.equals("earfeel_i7"));
        test(DeviceStore.active(photos).color == 0);
        System.out.println("DeviceStore + audio migration: " + count + " host checks passed");
    }
}
