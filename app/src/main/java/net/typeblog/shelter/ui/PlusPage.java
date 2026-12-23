package net.typeblog.shelter.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.CheckBoxPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusCommands;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Base of the Shelter Plus pages: the same building blocks everywhere, so every page looks and
// behaves alike (coloured icons, plain-language summaries, the same pickers and dialogs).
// The page template (hero card, folded sections, notes) lives in WorkSettingsFragments.Base;
// pageColor() and pageIcon() are set there too.
public abstract class PlusPage extends WorkSettingsFragments.Base {
    protected interface BoolAction {
        // Return false to keep the switch where it was
        boolean set(boolean value);
    }

    protected interface IntAction {
        void pick(int index);
    }

    protected interface StringAction {
        void done(String text);
    }

    protected interface SetAction {
        void done(Set<String> chosen);
    }

    // ---- permission to show notifications (personal profile, Android 13 and later) ----

    private androidx.activity.result.ActivityResultLauncher<String> mNotifPermission;
    private Runnable mAfterNotifPermission;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        mNotifPermission = registerForActivityResult(
                new androidx.activity.result.contract.ActivityResultContracts.RequestPermission(), granted -> {
                    Runnable after = mAfterNotifPermission;
                    mAfterNotifPermission = null;
                    if (!granted && isAdded()) {
                        // After two refusals Android stops asking; then only its settings can
                        // allow notifications, so the card leads there
                        card(getString(R.string.plus_notifications_needed),
                                getString(R.string.plus_notifications_needed_desc), pageIcon(), pageColor())
                                .setPositiveButton(R.string.access_open_settings, (d, w) -> openOwnNotificationSettings())
                                .setNegativeButton(android.R.string.cancel, null)
                                .show();
                    }
                    if (after != null) after.run();
                });
        super.onCreate(savedInstanceState);
    }

    // Android's notification settings for Shelter Plus itself (this profile)
    protected void openOwnNotificationSettings() {
        if (!isAdded()) return;
        expectReturn();
        String self = requireContext().getPackageName();
        try {
            startActivity(new android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, self)
                    // Android 7 knows this screen only by these older names
                    .putExtra("app_package", self)
                    .putExtra("app_uid", requireContext().getApplicationInfo().uid));
        } catch (RuntimeException e) {
            // No such screen on this phone: the app's own page has the notification switches
            try {
                startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + self)));
            } catch (RuntimeException e2) {
                android.widget.Toast.makeText(requireContext(), R.string.settings_screen_unavailable,
                        android.widget.Toast.LENGTH_LONG).show();
            }
        }
    }

    // Features that notify in the personal profile ask first
    protected void ensureNotifications(Runnable then) {
        if (android.os.Build.VERSION.SDK_INT < 33 || requireContext().checkSelfPermission(
                android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            if (then != null) then.run();
            return;
        }
        mAfterNotifPermission = then;
        mNotifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS);
    }

    // ---- rows ----

    // A section titled with a text made in code: it has no id, so it never folds and is not
    // shown on a single-section screen
    protected PreferenceCategory section(PreferenceGroup parent, CharSequence title) {
        PreferenceCategory category = new InfoCategory(requireContext());
        category.setTitle(title);
        parent.addPreference(category);
        return category;
    }

    // A section; its title id is also its id (folding, openSection(), search)
    protected PreferenceCategory section(PreferenceGroup parent, int title) {
        return section(parent, title, 0);
    }

    // The same, titled with the shorter shortTitle where this language has it
    protected PreferenceCategory section(PreferenceGroup parent, int title, int shortTitle) {
        int shown = ShortText.pickRes(requireContext(), shortTitle, title);
        PreferenceCategory category = section(parent, getText(shown));
        category.getExtras().putInt(EXTRA_SECTION, title);
        if (shown != title) category.getExtras().putCharSequence(EXTRA_SEARCH_TITLE, getText(title));
        return category;
    }

    // The same with the section's own symbol (shortTitle may be 0), shown on its row under
    // "More on this page"; else that row borrows the symbol of the section's first row
    protected PreferenceCategory section(PreferenceGroup parent, int title, int shortTitle, int icon) {
        PreferenceCategory category = section(parent, title, shortTitle);
        if (icon != 0) category.getExtras().putInt(EXTRA_ICON, icon);
        return category;
    }

    // A row; without an action it only shows something (InfoPreference: its title keeps the
    // normal colour instead of the pale one of a row that is off)
    protected Preference item(PreferenceGroup group, CharSequence title, CharSequence summary, int icon, Runnable action) {
        Preference pref = new InfoPreference(requireContext());
        pref.setPersistent(false);
        pref.setTitle(title);
        if (summary != null) pref.setSummary(summary);
        Drawable d = icon(icon);
        if (d != null) pref.setIcon(d);
        pref.setIconSpaceReserved(d != null);
        if (icon != 0) pref.getExtras().putInt(EXTRA_ICON, icon);
        if (action != null) {
            pref.setOnPreferenceClickListener(p -> {
                action.run();
                return true;
            });
        } else {
            pref.setSelectable(false);
        }
        group.addPreference(pref);
        return pref;
    }

    protected Preference item(PreferenceGroup group, int title, int summary, int icon, Runnable action) {
        return item(group, title, summary, 0, icon, action);
    }

    // With a shorter summary: shown where this language has it, the long one becomes the
    // row's details (long press, the section's (i))
    protected Preference item(PreferenceGroup group, int title, int summary, int summaryShort, int icon, Runnable action) {
        Preference pref = item(group, getString(title), null, icon, action);
        pref.getExtras().putInt(EXTRA_TITLE_RES, title);
        summary(pref, summary, summaryShort);
        return pref;
    }

    // A plain explanation, not clickable
    protected Preference text(PreferenceGroup group, CharSequence text) {
        Preference pref = new InfoPreference(requireContext());
        pref.setPersistent(false);
        pref.setSummary(text);
        pref.setSelectable(false);
        pref.setIconSpaceReserved(false);
        group.addPreference(pref);
        return pref;
    }

    protected CheckBoxPreference toggle(PreferenceGroup group, CharSequence title, CharSequence summary,
                                        int icon, boolean checked, BoolAction action) {
        CheckBoxPreference pref = new CheckBoxPreference(requireContext());
        pref.setPersistent(false);
        pref.setTitle(title);
        if (summary != null) pref.setSummary(summary);
        Drawable d = icon(icon);
        if (d != null) pref.setIcon(d);
        pref.setIconSpaceReserved(d != null);
        if (icon != 0) pref.getExtras().putInt(EXTRA_ICON, icon);
        pref.setChecked(checked);
        pref.setOnPreferenceChangeListener((p, value) -> action.set((Boolean) value));
        group.addPreference(pref);
        return pref;
    }

    protected CheckBoxPreference toggle(PreferenceGroup group, int title, int summary, int icon,
                                        boolean checked, BoolAction action) {
        return toggle(group, title, summary, 0, icon, checked, action);
    }

    // With a shorter summary, as item()
    protected CheckBoxPreference toggle(PreferenceGroup group, int title, int summary, int summaryShort,
                                        int icon, boolean checked, BoolAction action) {
        CheckBoxPreference pref = toggle(group, getString(title), null, icon, checked, action);
        pref.getExtras().putInt(EXTRA_TITLE_RES, title);
        summary(pref, summary, summaryShort);
        return pref;
    }

    // retitle(), details() and mark() (with MARK_OK, MARK_WARN, MARK_INFO, MARK_OFF) are in
    // WorkSettingsFragments.Base, so the work settings pages can use them too

    // ---- talking to the work profile ----

    protected Bundle work(String method, Bundle args) {
        return call(method, args == null ? new Bundle() : args, true);
    }

    protected Bundle workQuiet(String method, Bundle args) {
        return call(method, args == null ? new Bundle() : args, false);
    }

    protected interface Answer {
        // result: the work side's answer, or null if it could not be reached
        void done(Bundle result);
    }

    // A change that only the owner may make while a kids mode is on (modes, rules, the calendar
    // mode): the work side then refuses it with kidsLocked. Asks for the phone's lock, as for
    // leaving a kids mode, and sends it again on the owner's behalf. Errors are shown as by
    // work(). after is not called if the lock is not answered.
    protected void asOwner(String method, Bundle args, Answer after) {
        // A copy: "owner" must not stay in a bundle the page keeps using
        Bundle a = args == null ? new Bundle() : new Bundle(args);
        Bundle r = workQuiet(method, a);
        if (r != null && r.getBoolean("kidsLocked", false)) {
            Runnable send = () -> {
                a.putBoolean("owner", true);
                after.done(work(method, a));
            };
            if (getActivity() != null && net.typeblog.shelter.util.AppLock.isAvailable(requireContext())) {
                net.typeblog.shelter.util.AppLock.authenticate(requireActivity(),
                        getString(R.string.modes_kids_owner_title), send, () -> { });
            } else {
                // No screen lock to ask for: as for leaving a kids mode, Shelter's own screens
                // act for the owner
                send.run();
            }
            return;
        }
        if (r == null) {
            // A dead link is mended by itself (workLost())
            if (!mLinkLost) toast(getString(R.string.work_profile_unreachable));
        } else if (!r.getBoolean("ok", false)) toast(getString(R.string.command_failed, r.getString("error")));
        after.done(r);
    }

    protected static Bundle args(Object... keyValues) {
        Bundle bundle = new Bundle();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            String key = (String) keyValues[i];
            Object value = keyValues[i + 1];
            if (value instanceof String) bundle.putString(key, (String) value);
            else if (value instanceof Integer) bundle.putInt(key, (Integer) value);
            else if (value instanceof Long) bundle.putLong(key, (Long) value);
            else if (value instanceof Boolean) bundle.putBoolean(key, (Boolean) value);
            else if (value instanceof String[]) bundle.putStringArray(key, (String[]) value);
            else if (value instanceof Bundle) bundle.putBundle(key, (Bundle) value);
            else if (value instanceof ArrayList) bundle.putStringArrayList(key, castList(value));
        }
        return bundle;
    }

    @SuppressWarnings("unchecked")
    private static ArrayList<String> castList(Object value) {
        return (ArrayList<String>) value;
    }

    // How often the page was rebuilt (so a page that rebuilt itself on its return is not rebuilt twice)
    private int mRefreshes = 0;

    // Back from one of this page's sections on its own screen: a setting changed there also
    // shows in "More on this page" here. This runs after the page's own onResume(), and only
    // when that did not rebuild the page already.
    @Override
    protected void onBackFromSection() {
        final int before = mRefreshes;
        android.view.View view = getView();
        if (view == null) return;
        view.post(() -> {
            if (isAdded() && mRefreshes == before) refresh();
        });
    }

    // Rebuild the page after a change. It keeps its place in the list and stays as it was
    // arranged (WorkSettingsFragments.Base.rebuildInPlace()).
    protected void refresh() {
        if (!isAdded()) return;
        mRefreshes++;
        rebuildInPlace();
    }

    // ---- apps of the work profile ----

    public static class App {
        public final String pkg, label;
        public final boolean frozen, paused;

        App(String pkg, String label, boolean frozen, boolean paused) {
            this.pkg = pkg;
            this.label = label;
            this.frozen = frozen;
            this.paused = paused;
        }
    }

    // The apps the user installed or cloned into the work profile, sorted by name
    protected List<App> workApps() {
        List<App> apps = new ArrayList<>();
        Bundle result = workQuiet(PlusCommands.LIST_APPS, null);
        if (result == null || !result.getBoolean("ok")) return apps;
        String[] pkgs = result.getStringArray("packages");
        String[] labels = result.getStringArray("labels");
        boolean[] frozen = result.getBooleanArray("frozen");
        boolean[] paused = result.getBooleanArray("paused");
        if (pkgs == null || labels == null || frozen == null || paused == null) return apps;
        for (int i = 0; i < pkgs.length; i++) apps.add(new App(pkgs[i], labels[i], frozen[i], paused[i]));
        return apps;
    }

    // How many of these apps the user put into the work profile: the count every page shows as
    // "work apps" (the Plus tab's too), without the Play Store and the other apps that come with
    // every work profile (Plus.addedApps())
    protected static int countAdded(java.util.Collection<String> pkgs) {
        int n = 0;
        for (String pkg : pkgs) if (!net.typeblog.shelter.plus.Plus.comesWithProfile(pkg)) n++;
        return n;
    }

    protected String labelOf(List<App> apps, String pkg) {
        for (App app : apps) if (app.pkg.equals(pkg)) return app.label;
        return pkg;
    }

    protected String labels(List<App> apps, Set<String> pkgs, int max) {
        List<String> names = new ArrayList<>();
        for (App app : apps) if (pkgs.contains(app.pkg)) names.add(app.label);
        if (names.isEmpty()) return getString(R.string.plus_none_chosen);
        if (names.size() > max) {
            return ShortText.join(requireContext(), names.subList(0, max)) + " "
                    + getString(R.string.plus_and_more, names.size() - max);
        }
        return ShortText.join(requireContext(), names);
    }

    protected void pickWorkApps(CharSequence title, Set<String> preselected, SetAction done) {
        List<App> apps = workApps();
        if (apps.isEmpty()) {
            message(title, getString(R.string.plus_no_work_apps));
            return;
        }
        String[] names = new String[apps.size()];
        boolean[] checked = new boolean[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            names[i] = apps.get(i).label;
            checked[i] = preselected.contains(apps.get(i).pkg);
        }
        new AlertDialog.Builder(requireContext())
                .setCustomTitle(dialogTitle(title))
                .setMultiChoiceItems(names, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    Set<String> chosen = new HashSet<>();
                    for (int i = 0; i < apps.size(); i++) if (checked[i]) chosen.add(apps.get(i).pkg);
                    done.done(chosen);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    protected void pickOneWorkApp(CharSequence title, StringAction done) {
        List<App> apps = workApps();
        if (apps.isEmpty()) {
            message(title, getString(R.string.plus_no_work_apps));
            return;
        }
        String[] names = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) names[i] = apps.get(i).label;
        new AlertDialog.Builder(requireContext())
                .setCustomTitle(dialogTitle(title))
                .setItems(names, (d, which) -> done.done(apps.get(which).pkg))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- dialogs (the PlusDialogs look, in this page's colour and symbol) ----

    // Longer texts than this go in a box that scrolls
    private static final int LONG_TEXT = 300;

    // The coloured header of a list dialog, as its title
    protected android.view.View dialogTitle(CharSequence title) {
        android.view.View header = PlusDialogs.header(requireContext(), pageIcon(), pageColor(), title, null);
        int pad = ListStyle.dp(requireContext(), 24);
        header.setPadding(pad, pad, pad, ListStyle.dp(requireContext(), 8));
        return header;
    }

    private AlertDialog.Builder card(CharSequence title, CharSequence text, int icon, int color) {
        return text != null && text.length() > LONG_TEXT
                ? PlusDialogs.scrollCard(requireContext(), icon, color, title, text)
                : PlusDialogs.card(requireContext(), icon, color, title, text);
    }

    protected void message(CharSequence title, CharSequence text) {
        if (!isAdded()) return;
        card(title, text, pageIcon(), pageColor())
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    // A long text (a guide, the glossary) in a box that scrolls
    protected void longMessage(CharSequence title, CharSequence text) {
        if (!isAdded()) return;
        PlusDialogs.scrollCard(requireContext(), pageIcon(), pageColor(), title, text)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    // yes: the verb of what happens ("Lock now"), not "OK"
    protected void confirm(CharSequence title, CharSequence text, CharSequence yes, Runnable action) {
        if (!isAdded()) return;
        card(title, text, pageIcon(), pageColor())
                .setPositiveButton(yes, (d, w) -> action.run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // For anything that deletes, wipes or removes: red symbol, red button that names the loss
    protected void confirmDanger(CharSequence title, CharSequence text, CharSequence yes, Runnable action) {
        if (!isAdded()) return;
        AlertDialog shown = card(title, text, R.drawable.ic_p_warning, PlusDialogs.DANGER)
                .setPositiveButton(yes, (d, w) -> action.run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        PlusDialogs.danger(shown);
    }

    // A menu of what can be done with something: a row with a symbol per entry (icons may be
    // null or hold 0s). The entry at dangerIndex (-1: none) is red and comes last.
    protected void actions(CharSequence title, CharSequence[] labels, int[] icons, int dangerIndex, IntAction pick) {
        if (!isAdded()) return;
        PlusDialogs.actions(requireContext(), pageIcon(), pageColor(), title, labels, icons, dangerIndex, pick::pick);
    }

    // Big tiles for up to 6 short choices (the current one marked), a list otherwise
    protected void chooseOne(CharSequence title, String[] labels, int checked, IntAction action) {
        if (!isAdded()) return;
        boolean tiles = labels.length <= 6;
        for (String l : labels) tiles &= l != null && l.length() <= 14;
        if (tiles) {
            PlusDialogs.tiles(requireContext(), pageIcon(), pageColor(), title, null, labels, checked, action::pick);
            return;
        }
        new AlertDialog.Builder(requireContext())
                .setCustomTitle(dialogTitle(title))
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    d.dismiss();
                    action.pick(which);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    protected void input(CharSequence title, CharSequence hint, String initial, boolean number, StringAction done) {
        input(title, hint, initial, number, 0, done);
    }

    // maxLength: 0 for any length
    protected void input(CharSequence title, CharSequence hint, String initial, boolean number, int maxLength, StringAction done) {
        Context context = requireContext();
        EditText edit = new EditText(context);
        edit.setHint(hint);
        if (initial != null) edit.setText(initial);
        edit.setInputType(number ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT);
        if (maxLength > 0) edit.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(maxLength)});
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        android.widget.FrameLayout frame = new android.widget.FrameLayout(context);
        frame.setPadding(pad, pad / 2, pad, 0);
        frame.addView(edit);
        new AlertDialog.Builder(context)
                .setCustomTitle(dialogTitle(title))
                .setView(frame)
                .setPositiveButton(android.R.string.ok, (d, w) -> done.done(edit.getText().toString().trim()))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // "15 min", "1 h 30 min"
    protected String minutes(int minutes) {
        if (minutes < 60) return getString(R.string.plus_minutes_short, minutes);
        int h = minutes / 60, m = minutes % 60;
        return m == 0 ? getString(R.string.plus_hours_short, h) : getString(R.string.plus_hours_minutes_short, h, m);
    }

    // How long ago: "just now", "5 minutes ago", then Android's own "2 hours ago", "Yesterday"...
    protected String ago(long at) {
        long now = System.currentTimeMillis();
        long diff = now - at;
        // Under a minute (or a clock that moved back) reads "just now", not "0 minutes ago"
        if (diff < 60_000L) return getString(R.string.plus_just_now);
        if (diff < 60 * 60_000L) {
            int m = (int) (diff / 60_000L);
            return getResources().getQuantityString(R.plurals.plus_minutes_ago, m, m);
        }
        return android.text.format.DateUtils.getRelativeTimeSpanString(at, now,
                android.text.format.DateUtils.MINUTE_IN_MILLIS).toString();
    }

    // A time of day ("22:00" or "10:00 PM"), as the phone's 12/24-hour setting says. Only for
    // showing: commands take "HH:mm" (FeatNotify.hhmm) or minutes of the day.
    protected String timeOfDay(int minuteOfDay) {
        return timeOfDay(requireContext(), minuteOfDay);
    }

    static String timeOfDay(Context context, int minuteOfDay) {
        int m = ((minuteOfDay % (24 * 60)) + 24 * 60) % (24 * 60);
        java.text.DateFormat format = android.text.format.DateFormat.getTimeFormat(context);
        // UTC, so a daylight saving change today cannot move the time shown
        format.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return format.format(new java.util.Date(m * 60_000L));
    }

    // A date-and-time format whose time follows the phone's 12/24-hour setting (java.text's own
    // formats only follow the language). date: the date part as a getBestDateTimePattern
    // skeleton: "" for none, "yMd" short, "yMMMd" medium.
    static java.text.DateFormat clockFormat(Context context, String date, boolean seconds) {
        java.util.Locale locale = java.util.Locale.getDefault();
        String skeleton = date + (android.text.format.DateFormat.is24HourFormat(context) ? "Hm" : "hm")
                + (seconds ? "s" : "");
        return new java.text.SimpleDateFormat(
                android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton), locale);
    }

    protected void pickTime(CharSequence title, int initialMinuteOfDay, IntAction done) {
        int initial = initialMinuteOfDay < 0 ? 22 * 60 : initialMinuteOfDay;
        android.app.TimePickerDialog dialog = new android.app.TimePickerDialog(requireContext(),
                (view, h, m) -> done.pick(h * 60 + m), initial / 60, initial % 60,
                android.text.format.DateFormat.is24HourFormat(requireContext()));
        sayAbove(dialog, title);
        dialog.show();
    }

    // Often two clocks follow each other ("Freeze at", "Unfreeze at"), so each says what it sets.
    // As a message: Android's style for this dialog never shows a title.
    static void sayAbove(android.app.TimePickerDialog clock, CharSequence what) {
        clock.setMessage(what);
    }
}
