package local.roselink.lite;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Exercises the same profile-to-file binding used by the Android preference store. */
public final class AudioProfileScopeTest {
    private static int checks;
    private static void check(boolean value) {
        if (!value) throw new AssertionError("Audio scope " + (checks + 1));
        checks++;
    }
    private static String fake(String end) {
        return String.join(":", "02", "00", "00", "00", "00", end);
    }
    public static void main(String[] args) {
        String first = fake("AA"), other = fake("AB");
        AudioProfileScope initial = new AudioProfileScope("", "", false);
        AudioProfileScope old = new AudioProfileScope(first, first, false);
        AudioProfileScope second = new AudioProfileScope(other, first, false);
        AudioProfileScope noSelection = new AudioProfileScope("", first, false);
        AudioProfileScope readded = new AudioProfileScope(first, first, true);
        check(!initial.matches(old));
        check(old.matches(new AudioProfileScope(fake("aa"), first, false)));
        check(!old.matches(second));
        check(!old.matches(readded));
        check(!initial.matches(noSelection));
        check(second.matches(new AudioProfileScope(other, first, true)));

        Map<String, String> files = new HashMap<>();
        for (String basename : Arrays.asList(AudioProfileScope.PHONE, AudioProfileScope.SOUND, AudioProfileScope.PRESETS)) {
            check(initial.file(basename).equals(basename));
            files.put(basename, "0.16/" + basename);
            check(("0.16/" + basename).equals(files.get(old.file(basename))));
            check(!files.containsKey(second.file(basename)));
            files.put(second.file(basename), "second/" + basename);
            check(("0.16/" + basename).equals(files.get(old.file(basename))));
            check(!files.containsKey(noSelection.file(basename)));
            check(!files.containsKey(readded.file(basename)));
            files.remove(old.file(basename));
            files.put(readded.file(basename), "readded/" + basename);
            check(!files.containsKey(old.file(basename)));
            check(("second/" + basename).equals(files.get(second.file(basename))));
            check(("readded/" + basename).equals(files.get(readded.file(basename))));
        }
        check(files.size() == 6);
        for (String invalid : Arrays.asList(" ", "headset", "01/", "00:0", fake("G0"), fake("AB") + "\n")) {
            try {
                new AudioProfileScope(invalid, "", false);
                throw new AssertionError("Invalid address accepted");
            } catch (IllegalArgumentException expected) { checks++; }
        }
        PhoneEqState active = new PhoneEqState();
        active.profileAddress = second.address;
        active.soundLevels[0] = 82;
        active.gains[8] = -2;
        PhoneEqState copy = active.copy();
        copy.gains[8] = 0;
        copy.soundLevels[0] = 0;
        check(copy.profileAddress.equals(other));
        check(active.soundLevels[0] == 82 && active.gains[8] == -2);
        check(new PhoneEqState().profileAddress.isEmpty() && !new PhoneEqState().enabled);
        System.out.println("Device audio profiles: " + checks + " checks passed");
    }
}
