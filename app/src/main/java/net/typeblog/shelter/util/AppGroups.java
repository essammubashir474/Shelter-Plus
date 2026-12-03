package net.typeblog.shelter.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// Named groups of work-profile apps ("Banking", "Social", ...) that can be frozen or unfrozen
// together. Kept in the preferences of the main profile, next to the auto freeze list.
public class AppGroups {
    private static final String PREF_GROUPS = "app_groups";
    private static final String PREF_GROUP_PREFIX = "app_group_";

    // Names end up in a comma separated list and in a preference key
    public static String cleanName(String name) {
        if (name == null) return "";
        return name.replace(',', ' ').replace('\n', ' ').trim();
    }

    public static String[] names() {
        return LocalStorageManager.getInstance().getStringList(PREF_GROUPS);
    }

    public static boolean exists(String name) {
        return LocalStorageManager.getInstance().stringListContains(PREF_GROUPS, name);
    }

    public static String[] members(String name) {
        return LocalStorageManager.getInstance().getStringList(PREF_GROUP_PREFIX + name);
    }

    public static void add(String name, List<String> packages) {
        name = cleanName(name);
        if (name.isEmpty()) return;
        LocalStorageManager storage = LocalStorageManager.getInstance();
        if (!exists(name)) storage.appendStringList(PREF_GROUPS, name);
        List<String> members = new ArrayList<>(Arrays.asList(members(name)));
        for (String pkg : packages) {
            if (!members.contains(pkg)) members.add(pkg);
        }
        storage.setStringList(PREF_GROUP_PREFIX + name, members.toArray(new String[0]));
    }

    public static void removeMember(String name, String pkg) {
        LocalStorageManager.getInstance().removeFromStringList(PREF_GROUP_PREFIX + name, pkg);
    }

    public static void delete(String name) {
        LocalStorageManager storage = LocalStorageManager.getInstance();
        storage.removeFromStringList(PREF_GROUPS, name);
        storage.remove(PREF_GROUP_PREFIX + name);
    }

    // The groups an app belongs to
    public static List<String> groupsOf(String pkg) {
        List<String> result = new ArrayList<>();
        for (String name : names()) {
            if (Arrays.asList(members(name)).contains(pkg)) result.add(name);
        }
        return result;
    }
}
