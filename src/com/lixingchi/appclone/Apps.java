package com.lixingchi.appclone;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Installed launcher apps plus the per-clone app operations. */
final class Apps {
    static final class App {
        final String label;
        final String pkg;
        final String activity;

        App(String label, String pkg, String activity) {
            this.label = label;
            this.pkg = pkg;
            this.activity = activity;
        }
    }

    static final class PackageSet {
        final Set<String> all;
        final Set<String> disabled;
        PackageSet(Set<String> all, Set<String> disabled) {
            this.all = all;
            this.disabled = disabled;
        }
    }

    static Set<String> packages(int userId, String flags, Function<String, Shell.Result> run) {
        Shell.Result result = run.apply("pm list packages " + flags + "--user " + userId);
        if (!result.ok()) throw new IllegalStateException(result.trim());
        Set<String> packages = new HashSet<>();
        for (String line : result.out.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            if (!trimmed.startsWith("package:") || !validPackage(trimmed.substring(8))) {
                throw new IllegalStateException("Could not read apps for user " + userId + ": " + trimmed);
            }
            packages.add(trimmed.substring(8));
        }
        return packages;
    }

    static final int PACKAGE_BATCH_CHUNK_SIZE = 5;

    /** Reads installed and disabled packages for multiple clone users in chunked shell calls. */
    static Map<Integer, PackageSet> packagesBatch(List<Integer> userIds, Function<String, Shell.Result> run) {
        if (userIds == null || userIds.isEmpty()) return Collections.emptyMap();
        java.util.List<Integer> unique = new java.util.ArrayList<>(userIds.size());
        Set<Integer> seen = new HashSet<>();
        for (int userId : userIds) {
            if (userId <= 0) throw new IllegalArgumentException("Invalid clone profile: " + userId);
            if (seen.add(userId)) unique.add(userId);
        }
        Map<Integer, PackageSet> out = new HashMap<>(unique.size());
        for (int start = 0; start < unique.size(); start += PACKAGE_BATCH_CHUNK_SIZE) {
            int end = Math.min(unique.size(), start + PACKAGE_BATCH_CHUNK_SIZE);
            packagesBatchChunk(unique.subList(start, end), run, out);
        }
        return out;
    }

    private static void packagesBatchChunk(List<Integer> userIds, Function<String, Shell.Result> run,
                                           Map<Integer, PackageSet> out) {
        StringBuilder script = new StringBuilder();
        Set<String> expectedMarkers = new HashSet<>();
        for (int userId : userIds) {
            out.put(userId, new PackageSet(new HashSet<>(), new HashSet<>()));
            String allMarker = "@U:" + userId + ":A";
            String disMarker = "@U:" + userId + ":D";
            expectedMarkers.add(allMarker);
            expectedMarkers.add(disMarker);
            if (script.length() > 0) script.append(" && ");
            script.append("echo '").append(allMarker).append("' && pm list packages --user ").append(userId)
                    .append(" && echo '").append(disMarker).append("' && pm list packages -d --user ").append(userId);
        }
        Shell.Result result = run.apply(script.toString());
        if (!result.ok()) throw new IllegalStateException(result.trim());
        Set<String> seenMarkers = new HashSet<>();
        int currentUser = -1;
        Set<String> target = null;
        for (String line : result.out.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            if (trimmed.startsWith("@U:")) {
                if (!expectedMarkers.contains(trimmed)) {
                    throw new IllegalStateException("Unexpected package section marker: " + trimmed);
                }
                seenMarkers.add(trimmed);
                int lastColon = trimmed.lastIndexOf(':');
                currentUser = Integer.parseInt(trimmed.substring(3, lastColon));
                boolean isDisabled = trimmed.endsWith(":D");
                PackageSet set = out.get(currentUser);
                target = isDisabled ? set.disabled : set.all;
                continue;
            }
            if (target == null || !trimmed.startsWith("package:") || !validPackage(trimmed.substring(8))) {
                throw new IllegalStateException("Could not read apps for user " + currentUser + ": " + trimmed);
            }
            target.add(trimmed.substring(8));
        }
        if (seenMarkers.size() != expectedMarkers.size()) {
            throw new IllegalStateException("Incomplete package inventory output.");
        }
    }

    static boolean validPackage(String pkg) {
        return pkg != null && pkg.matches("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)*");
    }

    enum Action { INSTALL, REMOVE, DISABLE, ENABLE, DEFAULT, FORCE_STOP, CLEAR_CACHE, CLEAR_DATA }

    static Shell.Result change(int id, long serial, String pkg, Action action) {
        synchronized (Clones.class) { return change(id, serial, pkg, action, Shell::root); }
    }

    static Shell.Result change(int id, long serial, String pkg, Action action,
                               Function<String, Shell.Result> run) {
        if (!validPackage(pkg) || action == null) return new Shell.Result(-1, "Invalid app action.");
        Shell.Result checked = Clones.verify(id, serial, run);
        if (!checked.ok()) return checked;
        try {
            boolean installed = packages(id, "", run).contains(pkg);
            if (action == Action.INSTALL && installed) return new Shell.Result(-1, "Already in this profile.");
            if (action != Action.INSTALL && !installed) return new Shell.Result(-1, "App is no longer in this profile.");
            String command;
            switch (action) {
                case INSTALL: command = "pm install-existing"; break;
                case REMOVE: command = "pm uninstall"; break;
                case DISABLE: command = "pm disable-user"; break;
                case ENABLE: command = "pm enable"; break;
                case DEFAULT: command = "pm default-state"; break;
                case CLEAR_CACHE: command = "pm clear --cache-only"; break;
                case CLEAR_DATA: command = "pm clear"; break;
                default: command = "am force-stop";
            }
            Shell.Result result = run.apply(command + " --user " + id + " " + Clones.quote(pkg));
            if (!result.ok()) return result;
            if (action == Action.INSTALL || action == Action.REMOVE) {
                boolean present = packages(id, "", run).contains(pkg);
                if (present != (action == Action.INSTALL)) return new Shell.Result(-1, "App installation state did not change.\n" + result.out);
            } else if (action == Action.CLEAR_CACHE || action == Action.CLEAR_DATA) {
                if (!result.out.contains("Success")) {
                    return new Shell.Result(-1, "Could not clear app storage.\n" + result.out);
                }
            } else if (action != Action.FORCE_STOP) {
                String state = action == Action.DISABLE ? "disabled-user" : action == Action.ENABLE ? "enabled" : "default";
                if (!result.trim().equals("Package " + pkg + " new state: " + state)) {
                    return new Shell.Result(-1, "Could not verify app state.\n" + result.out);
                }
                if (action != Action.DEFAULT && packages(id, "-d ", run).contains(pkg) != (action == Action.DISABLE)) {
                    return new Shell.Result(-1, "App enabled state did not change.");
                }
            } else {
                Shell.Result dump = run.apply("dumpsys package " + Clones.quote(pkg));
                if (!dump.ok()) return dump;
                java.util.regex.Matcher state = java.util.regex.Pattern.compile(
                        "(?m)^\\s*User " + id + ": ([^\\r\\n]*)").matcher(dump.out);
                if (!state.find() || !state.group(1).contains("stopped=true")) {
                    return new Shell.Result(-1, "Could not verify force-stop. Refresh before retrying.");
                }
            }
            return result;
        } catch (IllegalStateException error) { return new Shell.Result(-1, error.getMessage()); }
    }

    static Shell.Result launch(int userId, long serial, App app) {
        synchronized (Clones.class) {
            Shell.Result result = launch(userId, serial, app, Shell::root);
            if (result.ok()) CloneNetwork.ensureBypass(userId);
            return result;
        }
    }

    static Shell.Result launch(int userId, long serial, App app, Function<String, Shell.Result> run) {
        if (app == null || !validPackage(app.pkg) || app.activity == null)
            return new Shell.Result(-1, "Invalid app shortcut.");
        try { return run.apply(AppCommand.command("launch", userId, serial, app.pkg, app.activity)); }
        catch (RuntimeException error) { return new Shell.Result(-1, error.toString()); }
    }

    private Apps() {}
}
