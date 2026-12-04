package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import androidx.appcompat.app.AlertDialog;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatGuide;

// Small pieces the "Set-up and trust" pages share
final class GuideUi {
    private GuideUi() {
    }

    // Open a settings screen of the work profile itself (see FeatGuide.OPEN_SETTINGS)
    static void openWorkScreen(PlusPage page, String screen, String pkg) {
        Bundle args = new Bundle();
        args.putString("screen", screen);
        if (pkg != null) args.putString("package", pkg);
        page.expectReturn();
        if (!FeatGuide.runInWork(page.requireActivity(), FeatGuide.OPEN_SETTINGS, args)) {
            page.toast(page.getString(R.string.work_profile_unreachable));
        }
    }

    // An app's page in the work profile's app store
    static void openWorkStore(PlusPage page, String pkg) {
        Bundle args = new Bundle();
        args.putString("package", pkg);
        page.expectReturn();
        if (!FeatGuide.runInWork(page.requireActivity(), FeatGuide.OPEN_STORE, args)) {
            page.toast(page.getString(R.string.work_profile_unreachable));
        }
    }

    static void openUrl(PlusPage page, String url) {
        page.expectReturn();
        try {
            page.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (RuntimeException e) {
            page.message(page.getString(R.string.guide_no_browser), url);
        }
    }

    static String time(Context context, long at) {
        if (at <= 0) return context.getString(R.string.guide_never);
        java.util.Date d = new java.util.Date(at);
        return android.text.format.DateFormat.getMediumDateFormat(context).format(d) + " "
                + android.text.format.DateFormat.getTimeFormat(context).format(d);
    }

    static String clock(Context context, long at) {
        return android.text.format.DateFormat.getTimeFormat(context).format(new java.util.Date(at));
    }

    static String size(Context context, long bytes) {
        if (bytes < 0) return context.getString(R.string.guide_unknown);
        return android.text.format.Formatter.formatShortFileSize(context, bytes);
    }

    // ---- "Report how an app behaves" (idea 97) ----

    private static void copy(Context context, String text) {
        android.content.ClipboardManager clipboard = context.getSystemService(android.content.ClipboardManager.class);
        if (clipboard == null || text == null) return;
        try {
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText(context.getString(R.string.guide_report), text));
        } catch (RuntimeException e) {
            // Nothing to paste then; the form still opens
        }
    }

    static void reportApp(PlusPage page) {
        page.pickOneWorkApp(page.getString(R.string.guide_report_pick), pkg -> {
            String[] labels = {page.getString(R.string.guide_report_works), page.getString(R.string.guide_report_fails),
                    page.getString(R.string.guide_report_fix)};
            String[] values = {"works", "fails", "fix"};
            page.chooseOne(page.getString(R.string.guide_report_how), labels, -1, which ->
                    page.input(page.getString(R.string.guide_report_note), page.getString(R.string.guide_report_note_hint),
                            null, false, note -> {
                                Bundle r = page.work(FeatGuide.REPORT_URL, PlusPage.args("package", pkg,
                                        "result", values[which], "note", note));
                                if (r == null || !r.getBoolean("ok")) return;
                                String url = r.getString("url");
                                String form = r.getString("formUrl");
                                String text = r.getString("text");
                                new AlertDialog.Builder(page.requireContext())
                                        .setTitle(R.string.guide_report_preview)
                                        .setMessage(page.getString(R.string.guide_report_preview_desc) + "\n\n"
                                                + r.getString("title") + "\n\n" + r.getString("body"))
                                        // The private way: the text only goes where the user pastes it
                                        .setPositiveButton(R.string.guide_report_copy_open, (d, w) -> {
                                            copy(page.requireContext(), text);
                                            page.toast(page.getString(R.string.guide_report_copied));
                                            openUrl(page, form);
                                        })
                                        // The quick way: the link itself carries the text to GitHub
                                        .setNeutralButton(R.string.guide_report_open_filled, (d, w) -> openUrl(page, url))
                                        .setNegativeButton(android.R.string.cancel, null)
                                        .show();
                            }));
        });
    }
}
