package local.roselink.lite;

import java.util.Arrays;

public final class SessionCoreTest {
    private static int count;

    private static void check(boolean ok, String reason) {
        count++;
        if (!ok) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        int link = SessionCore.link(SessionCore.IDLE, SessionCore.OPEN, true);
        check(link == SessionCore.CONNECTING, "begin link");
        check(SessionCore.link(link, SessionCore.TIMEOUT, false) == link, "old timeout ignored");
        check(SessionCore.link(link, SessionCore.TIMEOUT, true) == SessionCore.IDLE, "real timeout");
        link = SessionCore.link(link, SessionCore.ESTABLISHED, true);
        check(link == SessionCore.CONNECTED, "socket open");
        check(SessionCore.link(link, SessionCore.TIMEOUT, true) == link, "successful socket stays open");
        link = SessionCore.link(link, SessionCore.RECEIVED, true);
        check(link == SessionCore.RESPONDING, "first valid reply");
        check(SessionCore.link(link, SessionCore.DISCONNECT, true) == SessionCore.IDLE, "disconnect");
        check(SessionCore.timeoutMillis(true) == 20000 && SessionCore.timeoutMillis(false) == 90000, "pairing grace period");
        check(SessionCore.isZircon("ROSE ZIRCON") && SessionCore.isZircon("弱水时砂锆势"), "scan ordering");
        check(!SessionCore.isZircon(null) && !SessionCore.isZircon("Speaker"), "other devices");
        check(SessionCore.hex(new byte[]{-1, 0, 2, (byte)0xaa}).equals("FF 00 02 AA"), "trace bytes");
        check(SessionCore.hex(new byte[2048]).length() == 1200, "bounded trace");
        check(!SessionCore.acceptConnection(true, true, false), "automatic events never replace a live session");
        check(!SessionCore.acceptConnection(false, true, true), "same device not opened twice");
        check(SessionCore.acceptConnection(false, true, false), "manual switch allowed");
        for (int i = 0; i < 16; i++) {
            check(SessionCore.keepService((i&1)!=0, (i&2)!=0, (i&4)!=0, (i&8)!=0) == (i!=0),
                    "service survives either owner");
        }

        check(!SessionCore.acceptPlayer(0, 0, null, "player", true, 0), "never accept global from broadcast");
        check(!SessionCore.acceptPlayer(1, 0, null, "player", true, 3), "unsupported content");
        check(!SessionCore.acceptPlayer(1, 16, null, "player", true, 0), "bounded session count");
        check(SessionCore.acceptPlayer(1, 16, "old", "player", true, 0), "reuse id at capacity");
        check(!SessionCore.acceptPlayer(1, 1, "player", "player", true, 0), "duplicate open");
        check(!SessionCore.acceptPlayer(1, 1, "player", "stale", false, 0), "old player cannot close new one");
        check(SessionCore.acceptPlayer(1, 1, "player", "player", false, 0), "close active player");
        int[] sessions = {1, 2, 0, -55, 2};
        check(Arrays.equals(SessionCore.routes(true, false, true, sessions), new int[]{1, 2}), "positive unique ids only");
        check(Arrays.equals(SessionCore.routes(true, true, true, sessions), new int[]{0}), "global excludes players");
        check(SessionCore.routes(true, false, true, new int[0]).length == 0, "empty session list");
        check(SessionCore.routes(true, true, false, sessions).length == 0, "pause on unplug");
        check(SessionCore.routes(false, true, true, sessions).length == 0, "never enable implicitly");
        check(SessionCore.status(true, false, 0, 0, 0).contains("暂停"), "waiting for output");
        check(SessionCore.status(true, true, 0, 1, 0).contains("控制权"), "lost effect ownership");
        check(SessionCore.status(false, true, 2, 2, 2).contains("2 个播放器"), "active count");
        check(SessionCore.status(false, true, 0, 0, 0).contains("等待播放器"), "no session");
        check(SessionCore.status(true, true, 0, 0, 0).contains("拒绝"), "global refused");
        check(SessionCore.status(true, true, 0, 1, 1).contains("全局"), "global configured");
        check(Arrays.equals(SessionCore.restoreGains("[0,-1,2,3,4,2,0,-1,0,1]"),
                new int[]{0,-1,2,3,4,2,0,-1,0,1}), "restore previous phone EQ");
        check(Arrays.equals(SessionCore.restoreGains(null), new int[10]), "initial curve");
        check(Arrays.equals(SessionCore.restoreGains("[0,-7,2,3,4,2,0,-1,0,1]"), new int[10]), "reject corrupt curve");
        System.out.println("Session core: " + count + " checks passed");
    }
}
