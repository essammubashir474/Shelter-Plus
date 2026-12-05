package net.typeblog.shelter.ui;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.AppCareAdvice;
import net.typeblog.shelter.plus.Stats;
import net.typeblog.shelter.services.IAppInstallCallback;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.ApplicationInfoWrapper;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.ShizukuHelper;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

// Clone personal apps into the work profile from the Plus pages: through Shizuku when that
// setting is on, otherwise through Android's installer, one app after the other.
final class CloneHelper {
    private CloneHelper() {
    }

    interface Done {
        void done(List<String> cloned, List<String> failed);
    }

    private static final String[] SMS_PERMISSIONS = {"android.permission.RECEIVE_SMS",
            "android.permission.READ_SMS", "android.permission.SEND_SMS"};

    // Apps that verify by SMS: Android never gives work apps access to SMS
    static List<String> smsApps(Context context, List<String> pkgs) {
        List<String> result = new ArrayList<>();
        PackageManager pm = context.getPackageManager();
        for (String pkg : pkgs) {
            try {
                PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
                if (info.requestedPermissions == null) continue;
                outer:
                for (String p : info.requestedPermissions) {
                    for (String s : SMS_PERMISSIONS) {
                        if (s.equals(p)) {
                            result.add(pkg);
                            break outer;
                        }
                    }
                }
            } catch (PackageManager.NameNotFoundException e) {
                // Not installed
            }
        }
        return result;
    }

    static String label(Context context, String pkg) {
        try {
            PackageManager pm = context.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    // Say which apps hold two accounts by themselves, warn about SMS apps, then clone
    static void cloneWithChecks(PlusPage page, List<String> pkgs, Done done) {
        adviseThen(page.requireContext(), pkgs, () -> {
            if (page.isAdded()) checkSmsThenClone(page, pkgs, done);
        });
    }

    // "Do you need a clone?": WhatsApp, Telegram, Instagram and others hold a second account by
    // themselves. Runs "proceed" when there is nothing to say or the user still wants a clone.
    // Used by the Plus pages and by the main app list, so it says where to switch it on again.
    static void adviseThen(Context context, List<String> pkgs, Runnable proceed) {
        String advice = AppCareAdvice.adviceFor(context, pkgs);
        if (advice == null) {
            proceed.run();
            return;
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.appcare_advice_title)
                .setMessage(advice)
                .setPositiveButton(R.string.appcare_advice_clone, (d, w) -> proceed.run())
                .setNeutralButton(R.string.appcare_advice_stop_asking, (d, w) -> {
                    AppCareAdvice.setEnabled(false);
                    Toast.makeText(context, R.string.appcare_advice_off, Toast.LENGTH_LONG).show();
                    proceed.run();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void checkSmsThenClone(PlusPage page, List<String> pkgs, Done done) {
        Context context = page.requireContext();
        List<String> sms = smsApps(context, pkgs);
        if (sms.isEmpty()) {
            clone(page, pkgs, done);
            return;
        }
        List<String> names = new ArrayList<>();
        for (String p : sms) names.add(label(context, p));
        new AlertDialog.Builder(context)
                .setTitle(R.string.clone_sms_title)
                .setMessage(context.getString(R.string.clone_sms_desc, ShortText.join(context, names)))
                .setPositiveButton(R.string.clone_sms_anyway, (d, w) -> clone(page, pkgs, done))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    static void clone(PlusPage page, List<String> pkgs, Done done) {
        if (pkgs.isEmpty()) {
            done.done(new ArrayList<>(), new ArrayList<>());
            return;
        }
        boolean shizuku = LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_SHIZUKU_CLONE);
        if (shizuku && ShizukuHelper.isAvailable()) {
            cloneWithShizuku(page, pkgs, done);
        } else {
            cloneWithInstaller(page, new LinkedList<>(pkgs), new ArrayList<>(), new ArrayList<>(), done);
        }
    }

    private static void cloneWithShizuku(PlusPage page, List<String> pkgs, Done done) {
        IShelterService work = page.mWork;
        ShizukuHelper.requestPermission(granted -> {
            if (!granted) {
                cloneWithInstaller(page, new LinkedList<>(pkgs), new ArrayList<>(), new ArrayList<>(), done);
                return;
            }
            int user;
            try {
                work.setShellAccessAllowed(true);
                Bundle status = work.call(ServiceCommands.GET_STATUS, new Bundle());
                user = status == null ? -1 : status.getInt("userId", -1);
            } catch (Exception e) {
                DebugLog.e("Clone: could not prepare the work profile", e);
                user = -1;
            }
            if (user < 0) {
                cloneWithInstaller(page, new LinkedList<>(pkgs), new ArrayList<>(), new ArrayList<>(), done);
                return;
            }
            final int target = user;
            final List<String> cloned = new ArrayList<>(), failed = new ArrayList<>();
            ShizukuHelper.runInShell("clone " + pkgs.size() + " apps", shell -> {
                StringBuilder out = new StringBuilder();
                for (String p : pkgs) {
                    String r = shell.installExisting(p, target);
                    out.append(p).append(": ").append(r).append('\n');
                    if (ShizukuHelper.installExistingWorked(r)) cloned.add(p);
                    else failed.add(p);
                }
                return out.toString();
            }, (success, output) -> {
                DebugLog.d("Clone through Shizuku: " + output);
                if (!cloned.isEmpty()) Stats.count(Stats.CLONES, cloned.size());
                done.done(cloned, failed);
            });
        });
    }

    private static void cloneWithInstaller(PlusPage page, LinkedList<String> queue, List<String> cloned,
                                           List<String> failed, Done done) {
        String pkg = queue.poll();
        if (pkg == null) {
            if (!cloned.isEmpty()) Stats.count(Stats.CLONES, cloned.size());
            done.done(cloned, failed);
            return;
        }
        Activity activity = page.getActivity();
        if (activity == null) return;
        try {
            PackageManager pm = activity.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            ApplicationInfoWrapper wrapper = new ApplicationInfoWrapper(info).loadLabel(pm, info);
            MainActivity.beginOperation();
            page.mWork.installApp(wrapper, new IAppInstallCallback.Stub() {
                @Override
                public void callback(int result) {
                    MainActivity.endOperation();
                    new Handler(Looper.getMainLooper()).post(() -> {
                        if (result == Activity.RESULT_OK) cloned.add(pkg);
                        else failed.add(pkg);
                        cloneWithInstaller(page, queue, cloned, failed, done);
                    });
                }
            });
        } catch (Exception e) {
            MainActivity.endOperation();
            DebugLog.e("Clone: could not start for " + pkg, e);
            failed.add(pkg);
            cloneWithInstaller(page, queue, cloned, failed, done);
        }
    }

    static void report(PlusPage page, List<String> cloned, List<String> failed) {
        if (!page.isAdded()) return;
        Context context = page.requireContext();
        if (failed.isEmpty()) {
            Toast.makeText(context, context.getResources().getQuantityString(R.plurals.clone_done, cloned.size(),
                    cloned.size()), Toast.LENGTH_LONG).show();
        } else {
            List<String> names = new ArrayList<>();
            for (String p : failed) names.add(label(context, p));
            page.message(context.getString(R.string.clone_some_failed), ShortText.join(context, names));
        }
        page.refresh();
    }
}
