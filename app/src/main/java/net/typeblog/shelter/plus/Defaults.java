package net.typeblog.shelter.plus;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;

import net.typeblog.shelter.util.DebugLog;

import java.util.ArrayList;
import java.util.List;

// Default apps inside the work profile: which browser, mail or maps app work apps open links
// with. The profile owner may pin a default for its profile.
public final class Defaults {
    private Defaults() {
    }

    static final String[] KINDS = {"browser", "mail", "maps"};

    static Intent probe(String kind) {
        switch (kind) {
            case "mail":
                return new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:someone@example.com"));
            case "maps":
                return new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=Berlin"));
            default:
                return new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/"))
                        .addCategory(Intent.CATEGORY_BROWSABLE);
        }
    }

    static IntentFilter[] filters(String kind) {
        List<IntentFilter> list = new ArrayList<>();
        switch (kind) {
            case "mail": {
                IntentFilter f = new IntentFilter(Intent.ACTION_SENDTO);
                f.addCategory(Intent.CATEGORY_DEFAULT);
                f.addDataScheme("mailto");
                list.add(f);
                break;
            }
            case "maps": {
                IntentFilter f = new IntentFilter(Intent.ACTION_VIEW);
                f.addCategory(Intent.CATEGORY_DEFAULT);
                f.addDataScheme("geo");
                list.add(f);
                break;
            }
            default: {
                IntentFilter f = new IntentFilter(Intent.ACTION_VIEW);
                f.addCategory(Intent.CATEGORY_DEFAULT);
                f.addCategory(Intent.CATEGORY_BROWSABLE);
                f.addDataScheme("http");
                f.addDataScheme("https");
                list.add(f);
            }
        }
        return list.toArray(new IntentFilter[0]);
    }

    static Bundle handlers(Context context, String kind) {
        PackageManager pm = context.getPackageManager();
        ArrayList<String> pkgs = new ArrayList<>(), labels = new ArrayList<>(), activities = new ArrayList<>();
        for (ResolveInfo ri : pm.queryIntentActivities(probe(kind), PackageManager.MATCH_ALL)) {
            if (ri.activityInfo == null || pkgs.contains(ri.activityInfo.packageName)) continue;
            if (ri.activityInfo.packageName.equals(context.getPackageName())) continue;
            pkgs.add(ri.activityInfo.packageName);
            activities.add(ri.activityInfo.name);
            labels.add(ri.loadLabel(pm).toString());
        }
        Bundle result = PlusCommands.ok();
        result.putStringArrayList("packages", pkgs);
        result.putStringArrayList("labels", labels);
        result.putStringArrayList("activities", activities);
        result.putString("current", Plus.store().getString("plus_default_" + kind, ""));
        return result;
    }

    static Bundle set(Context context, String kind, String pkg, String activity) {
        String old = Plus.store().getString("plus_default_" + kind, "");
        try {
            if (!old.isEmpty()) Plus.dpm(context).clearPackagePersistentPreferredActivities(Plus.admin(context), old);
            if (pkg != null && !pkg.isEmpty()) {
                for (IntentFilter f : filters(kind)) {
                    Plus.dpm(context).addPersistentPreferredActivity(Plus.admin(context), f, new ComponentName(pkg, activity));
                }
            }
            Plus.store().setString("plus_default_" + kind, pkg == null ? "" : pkg);
            // Other kinds pinned to the same app were cleared with it: pin them again
            for (String k : KINDS) {
                if (k.equals(kind)) continue;
                String p = Plus.store().getString("plus_default_" + k, "");
                if (!p.isEmpty() && p.equals(old)) {
                    Bundle h = handlers(context, k);
                    int i = h.getStringArrayList("packages").indexOf(p);
                    if (i >= 0) for (IntentFilter f : filters(k)) {
                        Plus.dpm(context).addPersistentPreferredActivity(Plus.admin(context), f,
                                new ComponentName(p, h.getStringArrayList("activities").get(i)));
                    }
                }
            }
            return PlusCommands.ok();
        } catch (RuntimeException e) {
            DebugLog.e("Defaults: could not set " + kind, e);
            return PlusCommands.error(e.toString());
        }
    }
}
