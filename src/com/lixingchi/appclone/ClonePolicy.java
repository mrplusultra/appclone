package com.lixingchi.appclone;

/**
 * Target facts for enabling the AOSP clone-profile subsystem.
 *
 * <p>AOSP Android 13+ already ships the clone-profile user type
 * ({@value #CLONE_TYPE}), but the stock limits are small: the CLONE type is
 * capped at a few profiles in total and one per parent, the device supports one
 * user, and only three users may run at once. These hooks raise all four so the
 * device behaves like Moto's app clone.
 */
public final class ClonePolicy {
    public static final String CLONE_TYPE = "android.os.usertype.profile.CLONE";
    /**
     * Clone quota/count and running-user budget. A large positive number, not the
     * AOSP -1 "unlimited" sentinel: Android 17 computes
     * {@code getMaxAllowed() - currentOfType} and never checks the sentinel.
     */
    public static final int LIMIT = 21472;
    public static final int MIN_SDK = 33;
    public static final int INSTALL_ALL_USERS = 0x00000040;
    public static final int INSTALL_APEX = 0x00020000;
    public static final int USER_SYSTEM = 0;
    public static final int USER_ALL = -1;

    private ClonePolicy() {}

    public static boolean supported(int sdk) {
        return sdk >= MIN_SDK;
    }

    public static boolean isCloneType(String userTypeName) {
        return CLONE_TYPE.equals(userTypeName);
    }

    /**
     * Strip {@link #INSTALL_ALL_USERS} from non-staged, non-APEX PackageInstaller
     * sessions so {@code adb install} and similar all-user installers do not
     * install packages into clone profiles unless a profile user is explicitly
     * targeted.
     */
    public static int sanitizeSessionInstallFlags(int installFlags, boolean isStaged) {
        if (isStaged || (installFlags & INSTALL_APEX) != 0) return installFlags;
        return installFlags & ~INSTALL_ALL_USERS;
    }

    /**
     * Map {@link #USER_ALL} to {@link #USER_SYSTEM} for non-staged, non-APEX
     * sessions while preserving explicit target user IDs.
     */
    public static int sanitizeSessionUserId(int userId, int originalInstallFlags, boolean isStaged) {
        if (isStaged || (originalInstallFlags & INSTALL_APEX) != 0) return userId;
        return userId == USER_ALL ? USER_SYSTEM : userId;
    }
}
