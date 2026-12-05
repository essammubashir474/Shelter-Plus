package net.typeblog.shelter.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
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
public abstract class PlusPage extends WorkSettingsFragments.Base {
    // The colour of this page's icons
    protected int pageColor() {
        return R.color.colorAccent;
    }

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
                        message(getString(R.string.plus_notifications_needed),
                                getString(R.string.plus_notifications_needed_desc));
                    }
                    if (after != null) after.run();
                });
        super.onCreate(savedInstanceState);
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

    protected PreferenceCategory section(PreferenceGroup parent, CharSequence title) {
        PreferenceCategory category = new PreferenceCategory(requireContext());
        category.setTitle(title);
        category.setIconSpaceReserved(false);
        parent.addPreference(category);
        return category;
    }

    protected PreferenceCategory section(PreferenceGroup parent, int title) {
        return section(parent, getString(title));
    }

    protected Drawable icon(int res) {
        if (res == 0) return null;
        Drawable d = ContextCompat.getDrawable(requireContext(), res);
        if (d == null) return null;
        d = d.mutate();
        d.setTint(ContextCompat.getColor(requireContext(), pageColor()));
        return d;
    }

    protected Preference item(PreferenceGroup group, CharSequence title, CharSequence summary, int icon, Runnable action) {
        Preference pref = new Preference(requireContext());
        pref.setPersistent(false);
        pref.setTitle(title);
        if (summary != null) pref.setSummary(summary);
        Drawable d = icon(icon);
        if (d != null) pref.setIcon(d);
        pref.setIconSpaceReserved(d != null);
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
        return item(group, getString(title), summary == 0 ? null : getString(summary), icon, action);
    }

    // A plain explanation, not clickable
    protected Preference text(PreferenceGroup group, CharSequence text) {
        Preference pref = new Preference(requireContext());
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
        pref.setChecked(checked);
        pref.setOnPreferenceChangeListener((p, value) -> action.set((Boolean) value));
        group.addPreference(pref);
        return pref;
    }

    protected CheckBoxPreference toggle(PreferenceGroup group, int title, int summary, int icon,
                                        boolean checked, BoolAction action) {
        return toggle(group, getString(title), summary == 0 ? null : getString(summary), icon, checked, action);
    }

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
        if (r == null) toast(getString(R.string.work_profile_unreachable));
        else if (!r.getBoolean("ok", false)) toast(getString(R.string.command_failed, r.getString("error")));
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

    // Rebuild the page after a change. The rows are rebuilt inside the screen the list already
    // shows: a new screen would give the list a new adapter, and it would jump back to the top.
    // This way the list only hears "everything changed" and keeps its place.
    protected void refresh() {
        if (!isAdded()) return;
        PreferenceScreen screen = getPreferenceScreen();
        if (screen == null) {
            screen = getPreferenceManager().createPreferenceScreen(requireContext());
            setPreferenceScreen(screen);
        } else {
            screen.removeAll();
        }
        build(screen);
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

    protected String labelOf(List<App> apps, String pkg) {
        for (App app : apps) if (app.pkg.equals(pkg)) return app.label;
        return pkg;
    }

    protected String labels(List<App> apps, Set<String> pkgs, int max) {
        List<String> names = new ArrayList<>();
        for (App app : apps) if (pkgs.contains(app.pkg)) names.add(app.label);
        if (names.isEmpty()) return getString(R.string.plus_none_chosen);
        if (names.size() > max) {
            return String.join(", ", names.subList(0, max)) + " " + getString(R.string.plus_and_more, names.size() - max);
        }
        return String.join(", ", names);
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
                .setTitle(title)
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
                .setTitle(title)
                .setItems(names, (d, which) -> done.done(apps.get(which).pkg))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- dialogs ----

    protected void message(CharSequence title, CharSequence text) {
        if (!isAdded()) return;
        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setMessage(text)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    protected void confirm(CharSequence title, CharSequence text, CharSequence yes, Runnable action) {
        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setMessage(text)
                .setPositiveButton(yes, (d, w) -> action.run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    protected void chooseOne(CharSequence title, String[] labels, int checked, IntAction action) {
        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    d.dismiss();
                    action.pick(which);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    protected void input(CharSequence title, CharSequence hint, String initial, boolean number, StringAction done) {
        Context context = requireContext();
        EditText edit = new EditText(context);
        edit.setHint(hint);
        if (initial != null) edit.setText(initial);
        edit.setInputType(number ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        android.widget.FrameLayout frame = new android.widget.FrameLayout(context);
        frame.setPadding(pad, pad / 2, pad, 0);
        frame.addView(edit);
        new AlertDialog.Builder(context)
                .setTitle(title)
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
        new android.app.TimePickerDialog(requireContext(), (view, h, m) -> done.pick(h * 60 + m),
                initial / 60, initial % 60, android.text.format.DateFormat.is24HourFormat(requireContext())).show();
    }
}
