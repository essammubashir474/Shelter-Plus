package net.typeblog.shelter.plus;

import android.content.Context;
import android.os.Build;
import android.os.Bundle;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;

import java.util.ArrayList;
import java.util.Set;

// Work profile: the keep-alive list. Apps that must never be stopped (a driver app, a
// messenger): Android 11 and later refuse to force-stop them or clear their data, and keeps them
// out of the standby buckets; Shelter's own auto-freeze and "stop all work apps" leave them alone.
final class AppCareKeep {
    private AppCareKeep() {
    }

    static final String PREF_KEEP = "plus_appcare_keep";             // kept in backups
    static final String PREF_RULE_OURS = "appcare_keep_rule";         // "never freeze" rules we set

    static Bundle get(Context context) {
        Bundle r = PlusCommands.ok();
        r.putStringArray("packages", Plus.toArray(Plus.getSet(PREF_KEEP)));
        r.putBoolean("supported", Build.VERSION.SDK_INT >= Build.VERSION_CODES.R);
        boolean applied = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                applied = !Plus.dpm(context).getUserControlDisabledPackages(Plus.admin(context)).isEmpty();
            } catch (RuntimeException e) {
                applied = false;
            }
        }
        r.putBoolean("systemProtection", applied);
        return r;
    }

    static Bundle set(Context context, String[] packages) {
        if (packages == null) return PlusCommands.error("Missing argument: packages (empty to clear the list)");
        Set<String> wanted = Plus.setOf(packages);
        wanted.remove(context.getPackageName());
        Set<String> old = Plus.getSet(PREF_KEEP);
        Set<String> ours = Plus.getSet(PREF_RULE_OURS);
        // Shelter's auto-freeze must not stop them either
        for (String p : wanted) {
            if (old.contains(p)) continue;
            if (FreezeAutomation.getRule(p) == FreezeAutomation.RULE_DEFAULT) {
                FreezeAutomation.setRule(context, p, FreezeAutomation.RULE_NEVER);
                ours.add(p);
            }
        }
        for (String p : old) {
            if (wanted.contains(p)) continue;
            if (ours.remove(p) && FreezeAutomation.getRule(p) == FreezeAutomation.RULE_NEVER) {
                FreezeAutomation.setRule(context, p, FreezeAutomation.RULE_DEFAULT);
            }
        }
        Plus.putSet(PREF_RULE_OURS, ours);
        Plus.putSet(PREF_KEEP, wanted);
        // Tell the personal side, so that "stop all work apps" leaves them alone. Without the link
        // it learns the list the next time the App care page is opened.
        Bundle data = new Bundle();
        data.putStringArray("packages", Plus.toArray(wanted));
        Link.send(FeatAppCare.LINK_KEEP, data);
        String problem = apply(context);
        Bundle r = get(context);
        r.putBoolean("systemProtection", problem == null && !wanted.isEmpty());
        r.putString("problem", problem == null ? "" : problem);
        return r;
    }

    // Hand the list to Android. Returns null, or why Android would not take it.
    static String apply(Context context) {
        Set<String> keep = Plus.getSet(PREF_KEEP);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return keep.isEmpty() ? null : context.getString(R.string.appcare_keep_needs_11);
        }
        try {
            Plus.dpm(context).setUserControlDisabledPackages(Plus.admin(context), new ArrayList<>(keep));
            return null;
        } catch (SecurityException e) {
            // Some Android versions allow this only to the owner of a company phone
            DebugLog.e("Keep-alive: Android refused the list", e);
            return keep.isEmpty() ? null : context.getString(R.string.appcare_keep_refused);
        } catch (RuntimeException e) {
            DebugLog.e("Keep-alive: could not set the list", e);
            return keep.isEmpty() ? null : e.toString();
        }
    }
}
