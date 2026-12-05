package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import net.typeblog.shelter.util.DebugLog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

// Finds well-known advertising, analytics and crash-reporting libraries inside apps, offline, by
// the names of their classes. Like Exodus Privacy's scanner, it sees what is built in, not
// whether the app actually uses it.
public final class Trackers {
    private Trackers() {
    }

    // name, kind (a = advertising, s = analytics / profiling, c = crash reports), class prefixes
    static final String[][] LIST = {
            {"Google AdMob", "a", "Lcom/google/android/gms/ads/"},
            {"AppLovin", "a", "Lcom/applovin/"},
            {"Unity Ads", "a", "Lcom/unity3d/ads/", "Lcom/unity3d/services/"},
            {"ironSource", "a", "Lcom/ironsource/"},
            {"Vungle / Liftoff", "a", "Lcom/vungle/"},
            {"Chartboost", "a", "Lcom/chartboost/"},
            {"InMobi", "a", "Lcom/inmobi/"},
            {"AdColony", "a", "Lcom/adcolony/"},
            {"Mintegral", "a", "Lcom/mbridge/msdk/"},
            {"Pangle (ByteDance)", "a", "Lcom/bytedance/sdk/openadsdk/"},
            {"Meta Audience Network", "a", "Lcom/facebook/ads/"},
            {"Start.io", "a", "Lcom/startapp/"},
            {"Smaato", "a", "Lcom/smaato/"},
            {"Tapjoy", "a", "Lcom/tapjoy/"},
            {"Digital Turbine (Fyber)", "a", "Lcom/fyber/"},
            {"Yandex Ads", "a", "Lcom/yandex/mobile/ads/"},
            {"Huawei Ads", "a", "Lcom/huawei/hms/ads/"},
            {"Amazon Ads", "a", "Lcom/amazon/device/ads/"},
            {"Criteo", "a", "Lcom/criteo/"},
            {"Taboola", "a", "Lcom/taboola/"},
            {"Outbrain", "a", "Lcom/outbrain/"},
            {"MoPub", "a", "Lcom/mopub/"},
            {"Tencent Ads (GDT)", "a", "Lcom/qq/e/"},
            {"Baidu Ads", "a", "Lcom/baidu/mobads/"},
            {"Kuaishou Ads", "a", "Lcom/kwad/sdk/"},
            {"Google Firebase Analytics", "s", "Lcom/google/firebase/analytics/"},
            {"Google Analytics", "s", "Lcom/google/android/gms/analytics/"},
            {"Meta (Facebook) SDK", "s", "Lcom/facebook/appevents/"},
            {"AppsFlyer", "s", "Lcom/appsflyer/"},
            {"Adjust", "s", "Lcom/adjust/sdk/"},
            {"Branch", "s", "Lio/branch/"},
            {"Kochava", "s", "Lcom/kochava/"},
            {"Singular", "s", "Lcom/singular/sdk/"},
            {"Mixpanel", "s", "Lcom/mixpanel/"},
            {"Amplitude", "s", "Lcom/amplitude/"},
            {"Segment", "s", "Lcom/segment/analytics/"},
            {"Flurry", "s", "Lcom/flurry/"},
            {"AppMetrica (Yandex)", "s", "Lcom/yandex/metrica/", "Lio/appmetrica/"},
            {"myTracker (VK)", "s", "Lcom/my/tracker/"},
            {"Umeng", "s", "Lcom/umeng/"},
            {"Huawei Analytics", "s", "Lcom/huawei/hms/analytics/"},
            {"App Center Analytics", "s", "Lcom/microsoft/appcenter/analytics/"},
            {"Heap", "s", "Lcom/heapanalytics/"},
            {"CleverTap", "s", "Lcom/clevertap/"},
            {"Braze", "s", "Lcom/braze/", "Lcom/appboy/"},
            {"MoEngage", "s", "Lcom/moengage/"},
            {"OneSignal", "s", "Lcom/onesignal/"},
            {"Airship", "s", "Lcom/urbanairship/"},
            {"Leanplum", "s", "Lcom/leanplum/"},
            {"Localytics", "s", "Lcom/localytics/"},
            {"Smartlook", "s", "Lcom/smartlook/"},
            {"UXCam", "s", "Lcom/uxcam/"},
            {"FullStory", "s", "Lcom/fullstory/"},
            {"AppDynamics", "s", "Lcom/appdynamics/"},
            {"Dynatrace", "s", "Lcom/dynatrace/"},
            {"New Relic", "s", "Lcom/newrelic/"},
            {"Pendo", "s", "Lsdk/pendo/"},
            {"Swrve", "s", "Lcom/swrve/"},
            {"JPush", "s", "Lcn/jpush/"},
            {"Getui", "s", "Lcom/igexin/"},
            {"Google Firebase Crashlytics", "c", "Lcom/google/firebase/crashlytics/", "Lcom/crashlytics/"},
            {"Bugsnag", "c", "Lcom/bugsnag/"},
            {"Sentry", "c", "Lio/sentry/"},
            {"Instabug", "c", "Lcom/instabug/"},
            {"Datadog", "c", "Lcom/datadog/"},
            {"Tencent Bugly", "c", "Lcom/tencent/bugly/"},
    };

    // ---- reading class names out of the dex files ----

    private static long u32(byte[] b, int off) {
        return (b[off] & 0xffL) | (b[off + 1] & 0xffL) << 8 | (b[off + 2] & 0xffL) << 16 | (b[off + 3] & 0xffL) << 24;
    }

    // Adds the names of trackers whose classes appear in one dex file
    static void scanDex(byte[] dex, Set<String> found) {
        if (dex.length < 0x70 || dex[0] != 'd' || dex[1] != 'e' || dex[2] != 'x') return;
        long count = u32(dex, 0x38), idsOff = u32(dex, 0x3C);
        for (long i = 0; i < count; i++) {
            int idOff = (int) (idsOff + i * 4);
            if (idOff + 4 > dex.length) break;
            int p = (int) u32(dex, idOff);
            if (p <= 0 || p >= dex.length) continue;
            // Skip the uleb128 length
            while (p < dex.length && (dex[p] & 0x80) != 0) p++;
            p++;
            if (p >= dex.length || dex[p] != 'L') continue;
            for (String[] t : LIST) {
                if (found.contains(t[0])) continue;
                for (int k = 2; k < t.length; k++) {
                    if (startsWith(dex, p, t[k])) {
                        found.add(t[0]);
                        break;
                    }
                }
            }
        }
    }

    private static boolean startsWith(byte[] b, int off, String prefix) {
        if (off + prefix.length() > b.length) return false;
        for (int i = 0; i < prefix.length(); i++) if (b[off + i] != (byte) prefix.charAt(i)) return false;
        return true;
    }

    static Set<String> scanApk(String path) {
        Set<String> found = new LinkedHashSet<>();
        try (ZipFile zip = new ZipFile(path)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                String name = e.getName();
                if (!name.startsWith("classes") || !name.endsWith(".dex")) continue;
                try (InputStream in = zip.getInputStream(e)) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.max(e.getSize(), 1024));
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    scanDex(out.toByteArray(), found);
                }
            }
        } catch (Exception | OutOfMemoryError e) {
            DebugLog.e("Trackers: could not read " + path, e);
        }
        return found;
    }

    public static String kindOf(String name) {
        for (String[] t : LIST) if (t[0].equals(name)) return t[1];
        return "s";
    }

    // Scan every user app of this profile, frozen ones too; results are kept per app version.
    // "notChecked": the names of the apps that could not be read.
    public static Bundle scanAll(Context context) {
        PackageManager pm = context.getPackageManager();
        JSONObject cache = Plus.getObject("plus_tracker_cache");
        ArrayList<Bundle> apps = new ArrayList<>();
        ArrayList<String> notChecked = new ArrayList<>();
        for (ApplicationInfo info : Plus.userApps(context)) {
            try {
                // A frozen (hidden) app is only found with MATCH_UNINSTALLED_PACKAGES
                PackageInfo pi = pm.getPackageInfo(info.packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                String key = info.packageName + "@" + pi.lastUpdateTime;
                List<String> names = new ArrayList<>();
                JSONArray cached = cache.optJSONArray(key);
                if (cached != null) {
                    for (int i = 0; i < cached.length(); i++) names.add(cached.getString(i));
                } else {
                    Set<String> found = scanApk(info.sourceDir);
                    if (info.splitSourceDirs != null) for (String s : info.splitSourceDirs) found.addAll(scanApk(s));
                    names.addAll(found);
                    cache.put(key, new JSONArray(names));
                }
                Bundle b = new Bundle();
                b.putString("package", info.packageName);
                b.putString("label", net.typeblog.shelter.util.AppLocales.label(pm, info).toString());
                b.putStringArrayList("trackers", new ArrayList<>(names));
                apps.add(b);
            } catch (Exception e) {
                DebugLog.e("Trackers: could not scan " + info.packageName, e);
                notChecked.add(net.typeblog.shelter.util.AppLocales.label(pm, info).toString());
            }
        }
        Plus.putObject("plus_tracker_cache", cache);
        apps.sort((a, b) -> Integer.compare(b.getStringArrayList("trackers").size(), a.getStringArrayList("trackers").size()));
        Bundle result = PlusCommands.ok();
        result.putParcelableArrayList("apps", apps);
        result.putStringArrayList("notChecked", notChecked);
        return result;
    }

    // One app (also used on the app's Manage page)
    public static ArrayList<String> scanPackage(Context context, String pkg) {
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            Set<String> found = scanApk(info.sourceDir);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && info.splitSourceDirs != null) {
                for (String s : info.splitSourceDirs) found.addAll(scanApk(s));
            }
            return new ArrayList<>(found);
        } catch (PackageManager.NameNotFoundException e) {
            return new ArrayList<>();
        }
    }
}
