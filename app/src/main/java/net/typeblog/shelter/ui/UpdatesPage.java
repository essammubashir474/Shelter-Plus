package net.typeblog.shelter.ui;

import android.app.ProgressDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.core.text.BidiFormatter;
import androidx.core.text.TextDirectionHeuristicsCompat;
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

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_update;
    }

    // This phone's version and checking by itself; other ways to update are a tap away
    @Override
    protected int[] openSections() {
        return new int[]{R.string.update_this, R.string.update_auto_title};
    }

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.update_other) return getString(R.string.update_other_status);
        return null;
    }

    private Updater.Release mRelease = null;
    private String mError = null;
    private boolean mChecking = false;

    @Override
    protected void build(PreferenceScreen screen) {
        // What the last check found, without asking again (opened from the notification or the
        // Plus tab's card: the new version and its Install button are there at once)
        if (mRelease == null && !mChecking) mRelease = Updater.known(requireContext());
        Updater.seen(requireContext(), mRelease);
        // The version reads left to right in every language ("2.1.0-preview1", not "preview1-2.1.0")
        String installed = getString(R.string.update_installed, BidiFormatter.getInstance().unicodeWrap(
                Updater.currentVersion(requireContext()), TextDirectionHeuristicsCompat.LTR));
        boolean newer = !mChecking && mRelease != null && Updater.isNewer(requireContext(), mRelease);
        // The hero shows the installed version until there is something else to say
        boolean heroShowsInstalled = !mChecking && mRelease == null
                && !(mError != null && ShortText.translated(requireContext(), R.string.update_status_error));
        // On top: what the page does, where things stand, and the one button for it
        HeroPreference hero = hero(screen, R.string.update_intro, 0);
        if (mChecking) {
            hero.status(getString(R.string.update_checking), HeroPreference.TONE_NORMAL);
        } else if (newer) {
            hero.art(R.drawable.art_update_available)
                    .status(getString(R.string.update_new, mRelease.tag), HeroPreference.TONE_WARN)
                    .button(ShortText.pick(requireContext(), R.string.update_hero_install, R.string.update_install),
                            this::confirmInstall);
        } else if (mRelease != null) {
            hero.status(getString(R.string.update_latest), HeroPreference.TONE_GOOD)
                    .button(ShortText.pick(requireContext(), R.string.update_hero_check, R.string.update_check), this::check);
        } else {
            hero.status(heroShowsInstalled ? installed : getString(R.string.update_status_error),
                    mError != null ? HeroPreference.TONE_WARN : HeroPreference.TONE_NORMAL)
                    .button(ShortText.pick(requireContext(), R.string.update_hero_check, R.string.update_check), this::check);
        }

        // This phone: what the hero does not say already (it has the Check now button too)
        boolean anyRow = !heroShowsInstalled || mChecking || mRelease != null || mError != null;
        PreferenceCategory now = anyRow ? section(screen, R.string.update_this) : null;
        if (!heroShowsInstalled) item(now, installed, null, R.drawable.ic_p_about, null);

        if (mChecking) {
            item(now, R.string.update_checking, 0, R.drawable.ic_p_update, null);
        } else if (newer) {
            item(now, getString(R.string.update_new, mRelease.tag), ShortText.pick(requireContext(),
                    R.string.update_new_desc_short, R.string.update_new_desc), R.drawable.ic_p_download, this::confirmInstall);
            if (mRelease.notes != null && !mRelease.notes.isEmpty()) {
                item(now, R.string.update_whats_new, 0, R.drawable.ic_p_sparkle,
                        () -> longMessage(mRelease.name, readable(mRelease.notes)));
            }
            // The version may have been heard of a while ago: there can be a newer one by now
            item(now, ShortText.pick(requireContext(), R.string.update_hero_check, R.string.update_check), null,
                    R.drawable.ic_p_update, this::check);
        } else if (mRelease != null) {
            item(now, getString(R.string.update_latest), getString(R.string.update_latest_desc, mRelease.tag),
                    R.drawable.ic_p_update, this::check);
        }
        if (mError != null) text(now, getString(R.string.update_error, mError)).getExtras().putBoolean(EXTRA_KEEP, true);

        PreferenceCategory auto = section(screen, R.string.update_auto_title);
        toggle(auto, R.string.update_auto, R.string.update_auto_desc, R.string.update_auto_desc_short, R.drawable.ic_p_schedule,
                LocalStorageManager.getInstance().getBoolean(Updater.PREF_AUTO, false), value -> {
                    LocalStorageManager.getInstance().setBoolean(Updater.PREF_AUTO, value);
                    Updater.schedule(requireContext());
                    if (value) {
                        // The check comes after Android's question, so its news can be shown
                        ensureNotifications(() -> {
                            if (isAdded()) Updater.onOpen(requireContext());
                        });
                    }
                    return true;
                });

        PreferenceCategory other = section(screen, R.string.update_other);
        item(other, R.string.update_obtainium, R.string.update_obtainium_desc, R.drawable.ic_p_download, this::addToObtainium);
        item(other, R.string.update_releases, R.string.update_releases_desc, R.drawable.ic_p_link,
                () -> open(Updater.RELEASES));
        note(other, getString(R.string.update_privacy));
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
                if (!isAdded()) return;
                // No answer: a newer version heard of before can still be installed
                mRelease = fr != null ? fr : Updater.known(requireContext());
                mError = fe;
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
        confirm(getString(R.string.update_new, mRelease.tag),
                getString(R.string.update_confirm, android.text.format.Formatter.formatShortFileSize(
                        requireContext(), mRelease.apkSize)),
                getString(R.string.update_install), this::downloadAndInstall);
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

    // The release text is written for GitHub (Markdown). Shown as it is, its "## " headings,
    // "**" and "- " marks were plain to see. Here headings and **words** turn bold, list items
    // get a bullet, and [text](address) keeps its text with the address in brackets.
    private static final java.util.regex.Pattern MD_HEADING = java.util.regex.Pattern.compile("^#{1,6}\\s+(.*)$");
    private static final java.util.regex.Pattern MD_ITEM = java.util.regex.Pattern.compile("^\\s*[-*]\\s+(.*)$");
    private static final java.util.regex.Pattern MD_LINK = java.util.regex.Pattern.compile("\\[([^\\]]+)\\]\\(([^)\\s]+)\\)");
    private static final java.util.regex.Pattern MD_BOLD = java.util.regex.Pattern.compile("\\*\\*(.+?)\\*\\*");

    static CharSequence readable(String markdown) {
        android.text.SpannableStringBuilder out = new android.text.SpannableStringBuilder();
        if (markdown == null) return out;
        String[] lines = markdown.replace("\r", "").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            boolean heading = false;
            java.util.regex.Matcher h = MD_HEADING.matcher(line);
            java.util.regex.Matcher item = MD_ITEM.matcher(line);
            if (h.matches()) {
                line = h.group(1);
                heading = true;
            } else if (item.matches()) {
                line = "• " + item.group(1);
            }
            java.util.regex.Matcher link = MD_LINK.matcher(line);
            StringBuffer plain = new StringBuffer();
            while (link.find()) {
                String text = link.group(1), url = link.group(2);
                link.appendReplacement(plain, java.util.regex.Matcher.quoteReplacement(
                        text.equals(url) ? url : text + " (" + url + ")"));
            }
            link.appendTail(plain);
            line = plain.toString().replace("`", "");
            int start = out.length();
            java.util.regex.Matcher bold = MD_BOLD.matcher(line);
            int last = 0;
            while (bold.find()) {
                out.append(line, last, bold.start());
                int b = out.length();
                out.append(bold.group(1));
                out.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), b, out.length(),
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                last = bold.end();
            }
            out.append(line.substring(last));
            if (heading && out.length() > start) {
                out.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, out.length(),
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (i < lines.length - 1) out.append('\n');
        }
        return out;
    }
}
