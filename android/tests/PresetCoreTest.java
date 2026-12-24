package local.roselink.lite;

import java.util.Arrays;

/** Exercises the same native library entry points used by both Android EQ menus. */
public final class PresetCoreTest {
    private static int checks;

    private static void check(boolean ok, String reason) {
        checks++;
        if (!ok) throw new AssertionError(reason);
    }

    private static void rejects(Runnable action, String reason) {
        try { action.run(); throw new AssertionError(reason); }
        catch (IllegalArgumentException expected) { checks++; }
    }

    public static void main(String[] args) {
        PresetCore.Row[] defaults = PresetCore.decode(null);
        check(defaults.length == 2 && defaults[0].id.equals("reference-bass") &&
            defaults[1].name.equals("极致人声"), "first-run reference presets");
        check(PresetCore.decode("[]").length == 0, "deleted presets stay deleted");
        check(PresetCore.decode("[").length == 0 && PresetCore.decode("{}").length == 0,
            "corrupt storage does not restore sample content");
        String legacy = "{\"id\":\"A\",\"name\":\"  低音🎧  \",\"gains\":[6,-6,1,2,3,4,0,0,0,1]}";
        String bad = "{\"id\":\"B\",\"name\":\"Bad\",\"gains\":[0,0,0,0,0,0,0,0,0,7]}";
        PresetCore.Row[] rows = PresetCore.decode("[null, {}," + bad + "," + legacy + "," + legacy + "]");
        check(rows.length == 1 && rows[0].name.equals("低音🎧") && rows[0].gains[1] == -6,
            "legacy JSON keeps first valid ID and rejects invalid gains");
        String[] keys = {"local:A", "local:deleted", "style:bass.txt"};
        PresetCore.Row edited = new PresetCore.Row("A", "🎧 \"人声\" / 低音", defaults[1].gains);
        PresetCore.Snapshot saved = PresetCore.encode(new PresetCore.Row[]{edited}, keys);
        check(Arrays.equals(saved.favorites, new String[]{"local:A", "style:bass.txt"}),
            "rename keeps favorite ID and deletes stale local favorites");
        PresetCore.Row read = PresetCore.decode(saved.json)[0];
        check(edited.name.equals(read.name) && Arrays.equals(edited.gains, read.gains),
            "UTF-16, quotes and ten gains round-trip");
        PresetCore.Snapshot empty = PresetCore.encode(new PresetCore.Row[0], saved.favorites);
        check(empty.json.equals("[]") && Arrays.equals(empty.favorites, new String[]{"style:bass.txt"}),
            "delete all keeps style favorites only");
        String[] favorites = PresetCore.toggle(empty.favorites, "local:A", true);
        check(Arrays.equals(favorites, saved.favorites), "adding a local favorite");
        check(Arrays.equals(PresetCore.toggle(favorites, "local:A", true), favorites), "idempotent add");
        check(Arrays.equals(PresetCore.toggle(favorites, "local:A", false), empty.favorites), "unfavorite");
        rejects(() -> PresetCore.toggle(keys, "invalid", true), "invalid namespace");
        rejects(() -> PresetCore.encode(new PresetCore.Row[]{edited, edited}, keys), "duplicate ID");
        rejects(() -> PresetCore.encode(new PresetCore.Row[21], keys), "20 preset limit");
        rejects(() -> PresetCore.encode(new PresetCore.Row[]{
            new PresetCore.Row("x", "   ", new int[10])}, keys), "blank name");
        rejects(() -> PresetCore.encode(new PresetCore.Row[]{
            new PresetCore.Row("x", "test", new int[9])}, keys), "short gains");
        PresetCore.Row[] full = new PresetCore.Row[20];
        String[] stars = new String[full.length];
        for (int i = 0; i < full.length; i++) {
            full[i] = new PresetCore.Row("id" + i, "音乐 " + i, new int[10]);
            stars[i] = "local:" + full[i].id;
        }
        PresetCore.Snapshot max = PresetCore.encode(full, stars);
        check(PresetCore.decode(max.json)[19].id.equals("id19") && max.favorites.length == 20,
            "full library keeps all 20 preset IDs and favorites");
        String[] library = {"local:B", "local:A", "style:pop.txt", "style:bass.txt"};
        check(Arrays.equals(PresetCore.visible(library, favorites, false), new int[]{1,3,0,2}),
            "stable favorites-first order");
        check(Arrays.equals(PresetCore.visible(library, favorites, true), new int[]{1,3}), "favorites filter");
        check(PresetCore.visible(library, new String[0], true).length == 0, "empty filter");
        int[][] visible = {defaults[0].gains, edited.gains, edited.gains};
        check(PresetCore.matching(visible, edited.gains) == 1, "match first visible copy");
        check(PresetCore.matching(visible, null) == -1, "disabled effect");
        check(PresetCore.matching(visible, new int[10]) == -1, "hidden custom curve");
        System.out.println("Preset library: " + checks + " checks passed");
    }
}
