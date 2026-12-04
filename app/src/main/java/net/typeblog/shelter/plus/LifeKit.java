package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.ProfilePolicies;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

// Small-team set-up kit (idea 64). A shop owner puts the business apps and a few restrictions in
// one small file; each employee imports it into their own Shelter. There is no server and no
// admin access: the owner never sees the phone. Leaving the job removes only the apps that came
// with the kit (and with them their data; apps that were there before are kept) and lifts only
// the restrictions the kit switched on (unless the assisted space wants them, see LifeChecks).
public final class LifeKit {
    private LifeKit() {
    }

    public static final String KIND = "shelter-team-kit";
    static final String PREF_KIT = "life_kit";                       // work side: the kit in use
    static final String PREF_KIT_POLICIES = "life_kit_policies";     // restrictions it switched on
    // Apps of the kit that were in the work profile before the kit came: the user's own, so
    // leaving the job never removes them
    static final String PREF_KIT_KEEP = "life_kit_keep";
    static final String ACTION_REMOVED = "net.typeblog.shelter.plus.LIFE.KIT_REMOVED";
    private static final int ID_NOTIFY = 0x5e1b00;                   // + hash

    // Restrictions a kit may ask for. Only ever switched on: a kit cannot open anything up.
    public static final String[] POLICIES = {ProfilePolicies.BLOCK_SCREENSHOTS, ProfilePolicies.BLOCK_CLIPBOARD_OUT,
            ProfilePolicies.BLOCK_UNKNOWN_SOURCES, ProfilePolicies.BLOCK_PRINTING,
            ProfilePolicies.HIDE_LOCKSCREEN_NOTIFICATIONS};

    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");

    // A kit file, checked: {kind, version, name, apps: [...], policies: [...]}
    public static JSONObject parse(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        if (!KIND.equals(o.optString("kind"))) throw new JSONException("Not a Shelter team kit");
        String name = o.optString("name", "").trim();
        if (name.isEmpty() || name.length() > 60) throw new JSONException("The kit needs a short name");
        JSONArray apps = o.optJSONArray("apps");
        if (apps == null || apps.length() == 0 || apps.length() > 50) throw new JSONException("The kit lists no apps");
        JSONArray cleanApps = new JSONArray();
        for (int i = 0; i < apps.length(); i++) {
            String p = apps.optString(i);
            if (!PACKAGE.matcher(p).matches()) throw new JSONException("Not an app: " + p);
            cleanApps.put(p);
        }
        JSONArray cleanPolicies = new JSONArray();
        JSONArray policies = o.optJSONArray("policies");
        if (policies != null) {
            for (int i = 0; i < policies.length(); i++) {
                String p = policies.optString(i);
                if (Arrays.asList(POLICIES).contains(p)) cleanPolicies.put(p);
            }
        }
        JSONObject kit = new JSONObject();
        kit.put("kind", KIND);
        kit.put("version", 1);
        kit.put("name", name);
        kit.put("apps", cleanApps);
        kit.put("policies", cleanPolicies);
        return kit;
    }

    public static String make(String name, Collection<String> apps, Collection<String> policies) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("kind", KIND);
        o.put("version", 1);
        o.put("name", name);
        o.put("apps", new JSONArray(apps));
        o.put("policies", new JSONArray(policies));
        return parse(o.toString()).toString(2);
    }

    // ---- work side ----

    private static List<String> strings(JSONArray a) {
        List<String> out = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        return out;
    }

    private static boolean installed(Context context, String pkg) {
        try {
            return (context.getPackageManager().getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES).flags
                    & android.content.pm.ApplicationInfo.FLAG_INSTALLED) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static Bundle apply(Context context, String json) {
        if (json == null) return PlusCommands.error("Missing argument: kit");
        JSONObject kit;
        try {
            kit = parse(json);
        } catch (JSONException e) {
            return PlusCommands.error(e.getMessage());
        }
        // Apps of the new kit that are already here are the user's own (or came with the kit in use
        // before, and stay as they were): "leave" only ever removes apps that came with a kit
        JSONObject old = activeKit();
        Set<String> oldApps = old == null ? new HashSet<>() : new HashSet<>(strings(old.optJSONArray("apps")));
        Set<String> oldKeep = old == null ? new HashSet<>() : Plus.getSet(PREF_KIT_KEEP);
        Set<String> keep = new HashSet<>();
        for (String p : strings(kit.optJSONArray("apps"))) {
            if (!installed(context, p)) continue;
            if (oldApps.contains(p) && !oldKeep.contains(p)) continue;
            keep.add(p);
        }
        // A different kit replaces the old one; its restrictions stay until "leave". A restriction
        // that is on already (the user's, or the assisted space's) is not the kit's to lift.
        Set<String> switchedOn = Plus.getSet(PREF_KIT_POLICIES);
        ArrayList<String> failed = new ArrayList<>();
        for (String key : strings(kit.optJSONArray("policies"))) {
            if (ProfilePolicies.get(key)) continue;
            String error = ProfilePolicies.set(context, key, true);
            if (error == null) switchedOn.add(key);
            else failed.add(key + ": " + error);
        }
        Plus.putSet(PREF_KIT_POLICIES, switchedOn);
        Plus.putSet(PREF_KIT_KEEP, keep);
        Plus.store().setString(PREF_KIT, kit.toString());
        DebugLog.d("Team kit: " + kit.optString("name") + " applied");
        Bundle r = info(context);
        if (!failed.isEmpty()) r.putString("warning", String.join("; ", failed));
        return r;
    }

    // The kit in use, or null
    private static JSONObject activeKit() {
        String raw = Plus.store().getString(PREF_KIT, "");
        if (raw.isEmpty()) return null;
        try {
            return new JSONObject(raw);
        } catch (JSONException e) {
            return null;
        }
    }

    // The restrictions the kit in use asks for (whoever switched them on)
    static Set<String> wantedPolicies() {
        JSONObject kit = activeKit();
        return kit == null ? new HashSet<>() : new HashSet<>(strings(kit.optJSONArray("policies")));
    }

    static Bundle info(Context context) {
        Bundle r = PlusCommands.ok();
        JSONObject kit = activeKit();
        if (kit == null) {
            r.putBoolean("active", false);
            return r;
        }
        List<String> apps = strings(kit.optJSONArray("apps"));
        Set<String> keep = Plus.getSet(PREF_KIT_KEEP);
        ArrayList<String> missing = new ArrayList<>(), remove = new ArrayList<>(), kept = new ArrayList<>();
        for (String p : apps) {
            if (!installed(context, p)) missing.add(p);
            else if (keep.contains(p)) kept.add(p);
            else remove.add(p);
        }
        r.putBoolean("active", true);
        r.putString("name", kit.optString("name"));
        r.putStringArray("apps", apps.toArray(new String[0]));
        r.putStringArrayList("missing", missing);
        // What "leave" would remove, and the user's own apps it keeps
        r.putStringArrayList("remove", remove);
        r.putStringArrayList("kept", kept);
        r.putStringArray("policies", strings(kit.optJSONArray("policies")).toArray(new String[0]));
        return r;
    }

    // Leaving the job: the apps that came with the kit are removed from the work profile (their
    // data goes with them) and the restrictions the kit switched on are lifted. Nothing else is
    // touched: apps that were there before the kit stay, and so do restrictions the assisted
    // space still wants.
    static Bundle leave(Context context) {
        Bundle state = info(context);
        if (!state.getBoolean("active")) return PlusCommands.error("No team kit in use");
        ArrayList<String> apps = state.getStringArrayList("remove");
        int asked = 0;
        if (apps != null) {
            for (String pkg : apps) {
                if (!installed(context, pkg)) continue;
                Plus.store().setString("life_kit_label_" + pkg, Plus.label(context, pkg));
                if (uninstall(context, pkg)) {
                    asked++;
                } else {
                    // Could not even ask: at least freeze it and empty it
                    clearData(context, pkg);
                    Plus.setFrozen(context, Collections.singletonList(pkg), true);
                }
            }
        }
        Set<String> owned = Plus.getSet(PREF_KIT_POLICIES);
        Set<String> stay = LifeChecks.takeOver(owned);
        for (String key : owned) {
            if (stay.contains(key)) continue;
            String error = ProfilePolicies.set(context, key, false);
            if (error != null) DebugLog.d("Team kit: could not lift " + key + ": " + error);
        }
        Plus.putSet(PREF_KIT_POLICIES, new HashSet<>());
        Plus.putSet(PREF_KIT_KEEP, new HashSet<>());
        Plus.store().remove(PREF_KIT);
        DebugLog.d("Team kit: left, " + asked + " app(s) being removed");
        Bundle r = PlusCommands.ok();
        r.putInt("count", asked);
        r.putStringArrayList("kept", state.getStringArrayList("kept"));
        return r;
    }

    private static boolean uninstall(Context context, String pkg) {
        try {
            PackageInstaller installer = context.getPackageManager().getPackageInstaller();
            Intent intent = new Intent(context, PlusReceiver.class).setAction(ACTION_REMOVED)
                    .setData(android.net.Uri.parse("plus://kit/" + android.net.Uri.encode(pkg)));
            android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(context, pkg.hashCode(), intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT
                            | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? android.app.PendingIntent.FLAG_MUTABLE : 0));
            installer.uninstall(pkg, pi.getIntentSender());
            return true;
        } catch (RuntimeException e) {
            DebugLog.e("Team kit: could not remove " + pkg, e);
            return false;
        }
    }

    private static void clearData(Context context, String pkg) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return;
        try {
            Plus.dpm(context).clearApplicationUserData(Plus.admin(context), pkg, context.getMainExecutor(),
                    (p, ok) -> DebugLog.d("Team kit: data of " + p + (ok ? " cleared" : " not cleared")));
        } catch (RuntimeException e) {
            DebugLog.e("Team kit: could not clear " + pkg, e);
        }
    }

    // The answer to an uninstall request
    static void onRemoved(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String pkg = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME);
        if (pkg == null && intent.getData() != null) pkg = android.net.Uri.decode(intent.getData().getLastPathSegment());
        if (pkg == null) return;
        String label = Plus.store().getString("life_kit_label_" + pkg, pkg);
        int id = ID_NOTIFY + pkg.hashCode();
        if (status == PackageInstaller.STATUS_SUCCESS) {
            Plus.store().remove("life_kit_label_" + pkg);
            PlusNotify.post(context, id, context.getString(R.string.life_kit_removed_title, label),
                    context.getString(R.string.life_kit_removed_desc), null);
        } else if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // Android wants the user to confirm: empty and freeze it now, and let a tap on the
            // notification open the confirmation
            clearData(context, pkg);
            Plus.setFrozen(context, Collections.singletonList(pkg), true);
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            android.app.PendingIntent tap = confirm == null ? null : android.app.PendingIntent.getActivity(
                    context, pkg.hashCode(), confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            PlusNotify.post(context, id, context.getString(R.string.life_kit_confirm_title, label),
                    context.getString(R.string.life_kit_confirm_desc), tap);
        } else {
            DebugLog.d("Team kit: removing " + pkg + " failed with status " + status);
            clearData(context, pkg);
            Plus.setFrozen(context, Collections.singletonList(pkg), true);
        }
    }
}
