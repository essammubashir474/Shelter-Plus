package net.typeblog.shelter.ui;

import android.app.ProgressDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.Updater;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;

import java.io.File;

// Updates (feature 81, plus the in-app installer)
public class UpdatesPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_update;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_update;
    }

    private Updater.Release mRelease = null;
    private String mError = null;
    private boolean mChecking = false;

    @Override
    protected void build(PreferenceScreen screen) {
        text(screen, getString(R.string.update_intro));
        PreferenceCategory now = section(screen, R.string.update_this);
        item(now, getString(R.string.update_installed, Updater.currentVersion(requireContext())), null, R.drawable.ic_p_about, null);

        if (mChecking) {
            item(now, R.string.update_checking, 0, R.drawable.ic_p_update, null);
        } else if (mRelease != null && Updater.isNewer(requireContext(), mRelease)) {
            now.addPreference(new ArtPreference(requireContext(), R.drawable.art_update_available, 120));
            item(now, getString(R.string.update_new, mRelease.tag),
                    getString(R.string.update_new_desc), R.drawable.ic_p_download, this::confirmInstall);
            if (mRelease.notes != null && !mRelease.notes.isEmpty()) {
                item(now, R.string.update_whats_new, 0, R.drawable.ic_p_sparkle,
                        () -> message(mRelease.name, mRelease.notes));
            }
        } else if (mRelease != null) {
            item(now, getString(R.string.update_latest), getString(R.string.update_latest_desc, mRelease.tag),
                    R.drawable.ic_p_update, this::check);
        } else {
            item(now, R.string.update_check, R.string.update_check_desc, R.drawable.ic_p_update, this::check);
        }
        if (mError != null) text(now, getString(R.string.update_error, mError));

        PreferenceCategory auto = section(screen, R.string.update_auto_title);
        toggle(auto, R.string.update_auto, R.string.update_auto_desc, R.drawable.ic_p_schedule,
                LocalStorageManager.getInstance().getBoolean(Updater.PREF_AUTO, false), value -> {
                    LocalStorageManager.getInstance().setBoolean(Updater.PREF_AUTO, value);
                    Updater.schedule(requireContext());
                    if (value) ensureNotifications(null);
                    return true;
                });

        PreferenceCategory other = section(screen, R.string.update_other);
        item(other, R.string.update_obtainium, R.string.update_obtainium_desc, R.drawable.ic_p_download, this::addToObtainium);
        item(other, R.string.update_releases, R.string.update_releases_desc, R.drawable.ic_p_link,
                () -> open(Updater.RELEASES));
        text(other, getString(R.string.update_privacy));
    }

    private void open(String url) {
        expectReturn();
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (RuntimeException e) {
            message(getString(R.string.hub_update), url);
        }
    }

    private void addToObtainium() {
        boolean installed;
        try {
            requireContext().getPackageManager().getApplicationInfo("dev.imranr.obtainium", 0);
            installed = true;
        } catch (PackageManager.NameNotFoundException e) {
            installed = false;
        }
        if (!installed) {
            confirm(getString(R.string.update_obtainium), getString(R.string.update_obtainium_missing),
                    getString(R.string.update_obtainium_get), () -> open("https://github.com/ImranR98/Obtainium/releases"));
            return;
        }
        open("obtainium://add/https://github.com/" + Updater.REPO);
    }

    private void check() {
        mChecking = true;
        mError = null;
        refresh();
        new Thread(() -> {
            Updater.Release r = null;
            String err = null;
            try {
                r = Updater.fetchLatest();
            } catch (Exception e) {
                DebugLog.d("Update check failed: " + e);
                err = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final Updater.Release fr = r;
            final String fe = err;
            new Handler(Looper.getMainLooper()).post(() -> {
                mChecking = false;
                mRelease = fr;
                mError = fe;
                if (fr != null) LocalStorageManager.getInstance().setString(Updater.PREF_SEEN, fr.tag);
                refresh();
            });
        }, "UpdateCheck").start();
    }

    private void confirmInstall() {
        if (mRelease == null) return;
        if (mRelease.apkUrl == null) {
            message(getString(R.string.hub_update), getString(R.string.update_no_apk));
            return;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(getString(R.string.update_new, mRelease.tag))
                .setMessage(getString(R.string.update_confirm, android.text.format.Formatter.formatShortFileSize(
                        requireContext(), mRelease.apkSize)))
                .setPositiveButton(R.string.update_install, (d, w) -> downloadAndInstall())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @SuppressWarnings("deprecation")
    private void downloadAndInstall() {
        final ProgressDialog progress = new ProgressDialog(requireContext());
        progress.setMessage(getString(R.string.update_downloading));
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setMax(100);
        progress.setCancelable(false);
        progress.show();
        final Updater.Release r = mRelease;
        final android.content.Context app = requireContext().getApplicationContext();
        // The page may be gone (turned screen, changed theme) by the time the download is done:
        // nothing below may need it
        final String installing = app.getString(R.string.update_installing);
        new Thread(() -> {
            String err = null;
            try {
                File f = Updater.download(app, r, (done, total) -> {
                    if (total > 0) new Handler(Looper.getMainLooper()).post(() -> progress.setProgress((int) (done * 100 / total)));
                });
                new Handler(Looper.getMainLooper()).post(() -> {
                    try {
                        progress.setMessage(installing);
                    } catch (RuntimeException e) {
                        // The dialog is gone with its screen
                    }
                });
                // The installer kills Shelter when it replaces it; the work profile follows
                MainActivity.beginOperation();
                Updater.install(app, f);
            } catch (Exception e) {
                DebugLog.e("Update failed", e);
                err = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final String fe = err;
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    progress.dismiss();
                } catch (RuntimeException e) {
                    // Gone
                }
                if (fe != null) {
                    MainActivity.endOperation();
                    if (isAdded()) message(getString(R.string.update_failed_title), fe);
                }
            });
        }, "UpdateInstall").start();
    }
}
