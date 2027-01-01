package com.lixingchi.appclone;

/** Standalone check for diagnostics log filtering; run by {@code build.py --self-check}. */
public final class DiagnosticsTest {
    public static void main(String[] args) {
        String raw = "10-19 01:00:00.000 I/AppClone( 1): hooks installed: 5/5\n"
                + "10-19 01:00:01.000 I/Other( 1): private app name\n"
                + "10-19 01:00:02.000 E/AndroidRuntime( 1): FATAL EXCEPTION: main\n"
                + "10-19 01:00:03.000 W/UserManagerService( 1): cannot add user\n"
                + "10-19 01:00:04.000 I/PackageManager( 1): create user\n";
        String filtered = Diagnostics.filterLogcat(raw);
        check(filtered.contains("AppClone"), "keeps AppClone");
        check(filtered.contains("AndroidRuntime"), "keeps AndroidRuntime");
        check(filtered.contains("UserManagerService"), "keeps UserManagerService");
        check(filtered.contains("PackageManager"), "keeps PackageManager");
        check(!filtered.contains("Other"), "drops unrelated logs");
        check("(no matching lines)".equals(Diagnostics.filterLogcat("")), "empty filter");

        Diagnostics.HookStatus activeWithLog = Diagnostics.parseHookStatus(
                "Maximum supported users: 21472\n",
                "01-01 00:00:00.000 I LSPosed-Bridge: AppClone: hooks installed: 6/6 sdk=36\n");
        check(activeWithLog.active, "hook active with log");
        check(activeWithLog.installed == 6 && activeWithLog.total == 6, "parses 6/6");
        check(activeWithLog.maxUsers == 21472, "parses max users");

        Diagnostics.HookStatus activeNoLog = Diagnostics.parseHookStatus(
                "Maximum supported users: 21472\n", "");
        check(activeNoLog.active && activeNoLog.installed == -1, "active even if logcat rolled over");

        Diagnostics.HookStatus partial = Diagnostics.parseHookStatus(
                "Maximum supported users: 4\n",
                "01-01 00:00:00.000 I LSPosed-Bridge: AppClone: hooks installed: 5/6 sdk=36\n");
        check(partial.active && partial.installed == 5 && partial.total == 6, "partial hook install reported active with count");

        Diagnostics.HookStatus inactive = Diagnostics.parseHookStatus(
                "Maximum supported users: 4\n", "");
        check(!inactive.active && inactive.maxUsers == 4, "inactive on stock max users");

        System.out.println("ok DiagnosticsTest");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
