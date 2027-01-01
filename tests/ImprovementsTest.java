package com.lixingchi.appclone;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** Standalone checks for batched package queries, clear cache/data, and self-leak detection. */
public final class ImprovementsTest {
    public static void main(String[] args) {
        testPackagesBatch();
        testClearCacheAndData();
        testProfilesContaining();
        System.out.println("ok ImprovementsTest");
    }

    private static void testPackagesBatch() {
        check(Apps.packagesBatch(Collections.emptyList(), cmd -> {
            throw new AssertionError("Should not run shell for empty user list");
        }).isEmpty(), "empty user list");

        AtomicInteger calls = new AtomicInteger();
        Map<Integer, Apps.PackageSet> res = Apps.packagesBatch(Arrays.asList(10, 11), cmd -> {
            calls.incrementAndGet();
            check(cmd.contains("pm list packages --user 10"), "includes user 10 all");
            check(cmd.contains("pm list packages -d --user 10"), "includes user 10 disabled");
            check(cmd.contains("pm list packages --user 11"), "includes user 11 all");
            check(cmd.contains("pm list packages -d --user 11"), "includes user 11 disabled");
            return new Shell.Result(0,
                    "@U:10:A\npackage:com.example.a\npackage:com.example.b\n"
                            + "@U:10:D\npackage:com.example.b\n"
                            + "@U:11:A\npackage:com.example.c\n"
                            + "@U:11:D\n");
        });
        check(calls.get() == 1, "single shell invocation for multiple profiles");
        check(res.get(10).all.equals(set("com.example.a", "com.example.b")), "user 10 all");
        check(res.get(10).disabled.equals(set("com.example.b")), "user 10 disabled");
        check(res.get(11).all.equals(set("com.example.c")), "user 11 all");
        check(res.get(11).disabled.isEmpty(), "user 11 disabled empty");

        AtomicInteger chunkCalls = new AtomicInteger();
        Map<Integer, Apps.PackageSet> chunked = Apps.packagesBatch(Arrays.asList(10, 11, 12, 13, 14, 15, 16), cmd -> {
            chunkCalls.incrementAndGet();
            StringBuilder out = new StringBuilder();
            for (int id : new int[] {10, 11, 12, 13, 14, 15, 16}) {
                if (cmd.contains("--user " + id)) {
                    out.append("@U:").append(id).append(":A\npackage:com.example.u").append(id).append("\n");
                    out.append("@U:").append(id).append(":D\n");
                }
            }
            return new Shell.Result(0, out.toString());
        });
        check(chunkCalls.get() == 2, "chunks 7 profiles into 2 shell calls");
        check(chunked.size() == 7 && chunked.get(16).all.contains("com.example.u16"), "all chunked profiles parsed");

        boolean threw = false;
        try {
            Apps.packagesBatch(Collections.singletonList(10),
                    cmd -> new Shell.Result(0, "@U:10:A\npackage:com.example.a\n"));
        } catch (IllegalStateException expected) {
            threw = true;
        }
        check(threw, "missing marker fails closed");
    }

    private static void testClearCacheAndData() {
        String userList = "Users:\n\t0: id=0, name=Owner, type=full.SYSTEM, flags=PRIMARY\n"
                + "\t1: id=10, name=Work, type=android.os.usertype.profile.CLONE, (parentId=0) (running)\n";
        String dumpUser = "  UserInfo{10:Work:1000} serialNo=42\n";

        Shell.Result cacheOk = Apps.change(10, 42, "com.example.app", Apps.Action.CLEAR_CACHE, cmd -> {
            if (cmd.equals("cmd user list -v")) return new Shell.Result(0, userList);
            if (cmd.equals("dumpsys user")) return new Shell.Result(0, dumpUser);
            if (cmd.equals("pm list packages --user 10")) return new Shell.Result(0, "package:com.example.app\n");
            if (cmd.equals("pm clear --cache-only --user 10 'com.example.app'")) return new Shell.Result(0, "Success\n");
            return new Shell.Result(-1, "unexpected: " + cmd);
        });
        check(cacheOk.ok(), "clear cache succeeds");

        Shell.Result dataOk = Apps.change(10, 42, "com.example.app", Apps.Action.CLEAR_DATA, cmd -> {
            if (cmd.equals("cmd user list -v")) return new Shell.Result(0, userList);
            if (cmd.equals("dumpsys user")) return new Shell.Result(0, dumpUser);
            if (cmd.equals("pm list packages --user 10")) return new Shell.Result(0, "package:com.example.app\n");
            if (cmd.equals("pm clear --user 10 'com.example.app'")) return new Shell.Result(0, "Success\n");
            return new Shell.Result(-1, "unexpected: " + cmd);
        });
        check(dataOk.ok(), "clear data succeeds");

        Shell.Result dataFail = Apps.change(10, 42, "com.example.app", Apps.Action.CLEAR_DATA, cmd -> {
            if (cmd.equals("cmd user list -v")) return new Shell.Result(0, userList);
            if (cmd.equals("dumpsys user")) return new Shell.Result(0, dumpUser);
            if (cmd.equals("pm list packages --user 10")) return new Shell.Result(0, "package:com.example.app\n");
            if (cmd.equals("pm clear --user 10 'com.example.app'")) return new Shell.Result(0, "Failed\n");
            return new Shell.Result(-1, "unexpected: " + cmd);
        });
        check(!dataFail.ok(), "clear data fails when output lacks Success");
    }

    private static void testProfilesContaining() {
        Inventory.Profile p1 = new Inventory.Profile(
                new Clones.Clone(10, "Work", "(parentId=0)"), 1L,
                set("com.lixingchi.appclone", "com.example.a"), Collections.emptySet());
        Inventory.Profile p2 = new Inventory.Profile(
                new Clones.Clone(11, "Alt", "(parentId=0)"), 2L,
                set("com.example.a"), Collections.emptySet());
        Inventory inv = new Inventory(Arrays.asList(p1, p2), Collections.emptyList());
        List<Inventory.Profile> leaked = inv.profilesContaining("com.lixingchi.appclone");
        check(leaked.size() == 1 && leaked.get(0).clone.id == 10, "finds leaked profile");
        check(inv.profilesContaining("com.other.pkg").isEmpty(), "empty when not present");
    }

    private static Set<String> set(String... items) {
        return new HashSet<>(Arrays.asList(items));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
