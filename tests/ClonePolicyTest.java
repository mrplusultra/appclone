package com.lixingchi.appclone;

/** Verifies ClonePolicy session-install sanitization used by MainHook. */
public final class ClonePolicyTest {
    public static void main(String[] args) {
        int replace = 0x00000002;
        int allowTest = 0x00000004;
        int allowDowngrade = 0x00000080;
        int adbFlags = ClonePolicy.INSTALL_ALL_USERS | replace | allowTest | allowDowngrade;

        check(ClonePolicy.sanitizeSessionInstallFlags(adbFlags, false) == (replace | allowTest | allowDowngrade),
                "adb install clears INSTALL_ALL_USERS while preserving other flags");
        check(ClonePolicy.sanitizeSessionInstallFlags(replace, false) == replace,
                "single-user flags are unchanged");
        check(ClonePolicy.sanitizeSessionInstallFlags(adbFlags, true) == adbFlags,
                "staged sessions keep their original flags");
        check(ClonePolicy.sanitizeSessionInstallFlags(adbFlags | ClonePolicy.INSTALL_APEX, false)
                        == (adbFlags | ClonePolicy.INSTALL_APEX),
                "APEX sessions keep their original flags");

        check(ClonePolicy.sanitizeSessionUserId(ClonePolicy.USER_ALL, adbFlags, false) == ClonePolicy.USER_SYSTEM,
                "USER_ALL maps to USER_SYSTEM for normal installs");
        check(ClonePolicy.sanitizeSessionUserId(ClonePolicy.USER_SYSTEM, adbFlags, false) == ClonePolicy.USER_SYSTEM,
                "USER_SYSTEM stays USER_SYSTEM");
        check(ClonePolicy.sanitizeSessionUserId(10, replace, false) == 10,
                "explicit clone user id is preserved");
        check(ClonePolicy.sanitizeSessionUserId(ClonePolicy.USER_ALL, adbFlags, true) == ClonePolicy.USER_ALL,
                "staged session userId is unchanged");
        check(ClonePolicy.sanitizeSessionUserId(ClonePolicy.USER_ALL, adbFlags | ClonePolicy.INSTALL_APEX, false)
                        == ClonePolicy.USER_ALL,
                "APEX session userId is unchanged");
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
