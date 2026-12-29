package local.roselink.lite;

public final class PhoneEqState {
    /** Stable profile identity only. Never display or export this address in audio diagnostics. */
    public String profileAddress = "";
    public boolean loaded, enabled, global, externalOutput;
    public int effects, announcedSessions;
    public int[] gains = new int[10];
    public int soundRoute, soundPreset = 1, soundSession;
    public int[] soundLevels = new int[7];
    public String soundStatus = "", soundOwner = "";
    public String status = "手机端 EQ 未启用", diagnostic = "尚未创建系统音效";
    public PhoneEqState copy() {
        PhoneEqState s = new PhoneEqState();
        s.profileAddress = profileAddress;
        s.loaded = loaded; s.enabled = enabled; s.global = global; s.externalOutput = externalOutput;
        s.effects = effects; s.announcedSessions = announcedSessions; s.gains = gains.clone();
        s.soundRoute = soundRoute; s.soundPreset = soundPreset; s.soundSession = soundSession;
        s.soundLevels = soundLevels.clone(); s.soundStatus = soundStatus; s.soundOwner = soundOwner;
        s.status = status; s.diagnostic = diagnostic; return s;
    }
}
