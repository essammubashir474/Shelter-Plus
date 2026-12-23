package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.Spanned;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;

import androidx.core.content.ContextCompat;
import androidx.core.text.BidiFormatter;
import androidx.core.text.TextDirectionHeuristicsCompat;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.Updater;

// Who makes Shelter Plus, how to support it and where to report a problem: used by About in the
// settings, and by the three round buttons in the corner of the Plus tab's top card. Those have
// no label, so each opens a window that says what it is before anything leaves Shelter.
final class AboutLinks {
    private AboutLinks() {
    }

    static void open(Context c, String url) {
        try {
            c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (RuntimeException e) {
            // No browser: show the address, so it can be copied
            PlusDialogs.card(c, R.drawable.ic_p_link, R.color.cat_help, c.getString(R.string.guide_no_browser), url)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }
    }

    // "Shelter Plus by Essam": the version, where its code is, and whose app it is built on
    static void credits(Context c) {
        String version = BidiFormatter.getInstance().unicodeWrap(Updater.currentVersion(c),
                TextDirectionHeuristicsCompat.LTR);
        PlusDialogs.card(c, R.drawable.ic_p_sparkle, R.color.cat_stats, c.getString(R.string.settings_fork),
                        c.getString(R.string.settings_version) + " " + version
                                + "\n" + c.getString(R.string.settings_fork_desc)
                                + "\n\n" + c.getString(R.string.settings_original_project)
                                + "\n" + c.getString(R.string.settings_source_code_desc))
                .setPositiveButton(R.string.launch, (d, w) -> open(c, c.getString(R.string.settings_fork_url)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // Where people can support Shelter Plus. The names are brands, so they are not translated;
    // the line under each says what kind of gift it is. (GitHub Sponsors is left out until it
    // is approved.)
    static void donate(Context c) {
        String[] names = {"Ko-fi", "Liberapay"};
        int[] lines = {R.string.settings_donate_kofi_desc, R.string.settings_donate_liberapay_desc};
        int[] urls = {R.string.settings_donate_kofi_url, R.string.settings_donate_liberapay_url};
        CharSequence[] labels = new CharSequence[names.length];
        int[] icons = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            SpannableStringBuilder label = new SpannableStringBuilder(names[i]).append('\n');
            int start = label.length();
            label.append(c.getText(lines[i]));
            label.setSpan(new RelativeSizeSpan(0.875f), start, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            label.setSpan(new ForegroundColorSpan(ContextCompat.getColor(c, R.color.colorTextSecondary)),
                    start, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            labels[i] = label;
            icons[i] = R.drawable.ic_p_favorite;
        }
        PlusDialogs.actions(c, R.drawable.ic_p_support, R.color.cat_support,
                c.getString(R.string.settings_donate), labels, icons, -1, which -> open(c, c.getString(urls[which])));
    }

    // GitHub's form for a new report, with the phone and the version filled in. Nothing is
    // published until the user sends it there.
    static Uri newReport(Context c) {
        return Uri.parse("https://github.com/" + Updater.REPO + "/issues/new").buildUpon()
                .appendQueryParameter("body", "**What happened**\n\n\n**What I expected**\n\n\n**Phone**\n"
                        + CrashReport.deviceInfo(c)).build();
    }

    // Says where a report goes; the health check is offered too, as it often finds the cause
    static void report(Context c, Runnable healthCheck) {
        PlusDialogs.card(c, R.drawable.ic_p_bug, R.color.cat_quarantine, c.getString(R.string.settings_bug_report),
                        c.getString(R.string.settings_bug_report_desc) + "\n\n"
                                + c.getString(R.string.health_report_issue_desc))
                .setPositiveButton(R.string.launch, (d, w) -> open(c, newReport(c).toString()))
                // Stacked buttons run positive, negative, neutral: Cancel comes last
                .setNegativeButton(R.string.hub_health, (d, w) -> healthCheck.run())
                .setNeutralButton(android.R.string.cancel, null)
                .show();
    }
}
