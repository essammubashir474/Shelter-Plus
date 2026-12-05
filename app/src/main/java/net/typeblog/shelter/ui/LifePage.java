package net.typeblog.shelter.ui;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.core.text.BidiFormatter;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatLife;
import net.typeblog.shelter.plus.Features;
import net.typeblog.shelter.plus.LifeBusy;
import net.typeblog.shelter.plus.LifeContacts;
import net.typeblog.shelter.plus.LifeKit;
import net.typeblog.shelter.plus.LifePersonal;
import net.typeblog.shelter.plus.Plus;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.AppLock;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;
import net.typeblog.shelter.util.LocalStorageManager;

import org.json.JSONArray;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

// Contacts, busy times, two numbers, gig work, games, families and older relatives (FeatLife,
// ideas 54-70 of list 3). Every action here is also a command for automation apps
// (docs/automation/life.md).
public class LifePage extends PlusPage {
    // Personal side: driver apps the user added by hand (besides the known ones)
    static final String PREF_DRIVER_APPS = "life_driver_apps";
    // The modes the kids set-up made
    static final String PREF_KIDS_MODE = "life_kids_mode";
    static final String PREF_EVERYDAY_MODE = "life_everyday_mode";

    private ActivityResultLauncher<String> mPermission;
    private Runnable mAfterPermission;
    private ActivityResultLauncher<String> mSaveList;
    private ActivityResultLauncher<String> mSaveKit;
    private ActivityResultLauncher<String[]> mOpenKit;
    private String mKitToSave = null;
    private boolean mAutoChecked = false;

    // What each section shows in the page's list of sections, found while it is built
    private int mContactsCount = 0, mDriverCount = 0;
    private boolean mBusyOn = false, mQsOn = false, mAssistedOn = false;
    private String mKitName = null;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        mPermission = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            Runnable after = mAfterPermission;
            mAfterPermission = null;
            if (!isAdded()) return;
            if (granted && after != null) after.run();
            // Refused for good: Android no longer asks; say where to switch it on
            else if (!granted) message(getString(R.string.life_permission_title), getString(R.string.life_permission_denied));
        });
        mSaveList = registerForActivityResult(new ActivityResultContracts.CreateDocument("text/plain"), this::saveList);
        mSaveKit = registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"), this::saveKit);
        mOpenKit = registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::openKit);
        super.onCreate(savedInstanceState);
    }

    @Override
    protected int getTitle() {
        return R.string.hub_life;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_life;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_contacts;
    }

    // Ten helpers that have little to do with each other: the page is a list of them, each one
    // opens on its own screen
    @Override
    protected int[] openSections() {
        return new int[0];
    }

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.life_contacts) {
            return mContactsCount > 0 ? getResources().getQuantityString(R.plurals.life_contacts_status_n,
                    mContactsCount, mContactsCount) : getString(R.string.life_contacts_status_none);
        }
        if (section == R.string.life_busy) return onOff(mBusyOn, R.string.life_busy_status);
        if (section == R.string.life_qs) return onOff(mQsOn, R.string.life_qs_status);
        if (section == R.string.life_driver) {
            return mDriverCount > 0 ? getResources().getQuantityString(R.plurals.life_driver_status_n,
                    mDriverCount, mDriverCount) : getString(R.string.life_driver_status_none);
        }
        if (section == R.string.life_kit) {
            if (mKitName == null) return getString(R.string.life_kit_status_none);
            // A kit without a name: its row's summary (how many apps) says enough
            return mKitName.isEmpty() ? null
                    : getString(R.string.life_kit_active, BidiFormatter.getInstance().unicodeWrap(mKitName));
        }
        if (section == R.string.life_games) return getString(R.string.life_games_status);
        if (section == R.string.life_families) return getString(R.string.life_families_status);
        if (section == R.string.life_assisted) return onOff(mAssistedOn, R.string.life_assisted_status);
        if (section == R.string.life_room) return getString(R.string.life_room_status);
        // Two numbers: its one row's own summary (and the row opens Two accounts directly)
        return null;
    }

    private CharSequence onOff(boolean on, int text) {
        return TextUtils.concat(getString(on ? R.string.plus_on : R.string.plus_off), " · ", getString(text));
    }

    // "Automate this page": the copies an automation app can make every day
    @Override
    protected Cmd[] commands() {
        return new Cmd[]{new Cmd(FeatLife.M_CONTACTS_SYNC, R.string.life_contacts),
                new Cmd(FeatLife.M_BUSY_SYNC, R.string.life_busy)};
    }

    @Override
    protected void build(PreferenceScreen screen) {
        HeroPreference hero = hero(screen, R.string.life_lead, R.string.life_intro);
        Bundle probe = workQuiet(FeatLife.CONTACTS_INFO, null);
        boolean reachable = probe != null && probe.getBoolean("ok");
        if (!reachable) {
            hero.status(getString(R.string.plus_work_unreachable_short), HeroPreference.TONE_WARN);
            text(screen, getString(R.string.plus_work_unreachable));
        }

        buildContacts(section(screen, R.string.life_contacts), probe);
        buildBusy(section(screen, R.string.life_busy));
        buildQuickShare(section(screen, R.string.life_qs));

        PreferenceCategory two = section(screen, R.string.life_two);
        item(two, R.string.life_two_open, R.string.life_two_open_desc, R.string.life_two_open_desc_short, R.drawable.ic_p_dual,
                () -> ((SettingsActivity) requireActivity()).openPage(new DualPage()));

        List<App> apps = workApps();
        buildDriver(section(screen, R.string.life_driver), apps);
        buildKit(section(screen, R.string.life_kit));
        buildGames(section(screen, R.string.life_games));
        buildFamilies(section(screen, R.string.life_families));
        buildAssisted(section(screen, R.string.life_assisted));
        buildRoom(section(screen, R.string.life_room));

        if (!mAutoChecked && reachable) {
            mAutoChecked = true;
            autoCopy();
        }
    }

    // ---- small helpers ----

    // A section's own icon in "More on this page" (not its first row's)
    private static void sectionIcon(PreferenceCategory section, int icon) {
        section.getExtras().putInt(EXTRA_ICON, icon);
    }

    // "5 minutes ago, 10:20 AM" (the time as the phone's 12/24-hour setting says); under a
    // minute (or a clock that moved back) "just now", not "0 minutes ago"
    private String when(long time) {
        long diff = System.currentTimeMillis() - time;
        if (diff < 60_000L) return getString(R.string.plus_just_now);
        return DateUtils.getRelativeDateTimeString(requireContext(), time, DateUtils.MINUTE_IN_MILLIS,
                DateUtils.WEEK_IN_MILLIS, 0).toString();
    }

    private boolean granted(String permission) {
        return requireContext().checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    // Ask for a permission of the personal side (explained first), then go on
    private void withPermission(String permission, int explanation, Runnable then) {
        if (granted(permission)) {
            then.run();
            return;
        }
        confirm(getString(R.string.life_permission_title), getString(explanation), getString(R.string.life_permission_continue), () -> {
            mAfterPermission = then;
            mPermission.launch(permission);
        });
    }

    // Some work off the main thread, then the answer back on it (if the page is still there)
    private interface Job<T> {
        T run() throws Exception;
    }

    private interface Then<T> {
        void done(T result, Exception error);
    }

    private <T> void background(Job<T> job, Then<T> then) {
        new Thread(() -> {
            T result = null;
            Exception error = null;
            try {
                result = job.run();
            } catch (Exception e) {
                error = e;
            }
            final T r = result;
            final Exception err = error;
            android.app.Activity activity = getActivity();
            if (activity == null) return;
            activity.runOnUiThread(() -> {
                if (!isAdded()) return;
                then.done(r, err);
                // The states in the list of sections follow what was copied
                rearrange();
            });
        }).start();
    }

    private Bundle main(String method, Bundle args) {
        Bundle r = Features.handleMain(requireContext(), method, args == null ? new Bundle() : args);
        if (r != null && !r.getBoolean("ok")) toast(getString(R.string.command_failed, r.getString("error")));
        return r;
    }

    private void withLock(String title, Runnable action) {
        if (AppLock.isAvailable(requireContext())) {
            AppLock.authenticate(requireActivity(), title, action, () -> { });
        } else {
            action.run();
        }
    }

    // For FeatLife.onMainOpened: the main screen's link to the work profile (null until it is
    // connected). Main thread only.
    public static IShelterService workServiceOf(android.app.Activity activity) {
        return activity instanceof MainActivity ? ((MainActivity) activity).getWorkService() : null;
    }

    // ---- contact bridge (idea 54) ----

    private void buildContacts(PreferenceCategory contacts, Bundle info) {
        Set<String> keys = Plus.getSet(LifeContacts.PREF_KEYS), groups = Plus.getSet(LifeContacts.PREF_GROUPS);
        String chosen = keys.isEmpty() && groups.isEmpty() ? getString(R.string.plus_none_chosen)
                : getString(R.string.life_contacts_chosen,
                        getResources().getQuantityString(R.plurals.life_contacts_people, keys.size(), keys.size()),
                        getResources().getQuantityString(R.plurals.life_contacts_labels, groups.size(), groups.size()));
        item(contacts, getString(R.string.life_contacts_choose), chosen, R.drawable.ic_p_contacts,
                () -> withPermission(Manifest.permission.READ_CONTACTS, R.string.life_contacts_permission, this::chooseContacts));
        int count = info == null ? 0 : info.getInt("count");
        mContactsCount = count;
        long last = info == null ? 0 : info.getLong("last");
        String state = last <= 0 ? getString(R.string.life_contacts_never)
                : getResources().getQuantityString(R.plurals.life_contacts_state, count, count, when(last));
        item(contacts, getString(R.string.life_contacts_copy), state, R.drawable.ic_p_update,
                () -> withPermission(Manifest.permission.READ_CONTACTS, R.string.life_contacts_permission, () -> {
                    // Nothing chosen yet: choosing comes first (it copies right after)
                    if (keys.isEmpty() && groups.isEmpty()) chooseContacts();
                    else copyContacts(false);
                }));
        toggle(contacts, R.string.life_contacts_auto, R.string.life_contacts_auto_desc, R.string.life_contacts_auto_desc_short,
                R.drawable.ic_p_schedule, Plus.store().getBoolean(LifeContacts.PREF_AUTO, false), value -> {
                    Plus.store().setBoolean(LifeContacts.PREF_AUTO, value);
                    return true;
                });
        if (count > 0) {
            item(contacts, R.string.life_contacts_remove, R.string.life_contacts_remove_desc,
                    R.string.life_contacts_remove_desc_short, R.drawable.ic_p_delete, () ->
                    confirmDanger(getString(R.string.life_contacts_remove), getResources().getQuantityString(R.plurals.life_contacts_remove_confirm, count, count),
                            getString(R.string.life_remove), () -> {
                                Bundle r = work(FeatLife.CONTACTS_CLEAR, null);
                                if (r != null && r.getBoolean("ok")) Plus.store().setLong(LifeContacts.PREF_LAST, 0);
                                refresh();
                            }));
        }
        note(contacts, getString(R.string.life_contacts_privacy));
    }

    private void chooseContacts() {
        String[] options = {getString(R.string.life_contacts_pick_people), getString(R.string.life_contacts_pick_labels)};
        chooseOne(getString(R.string.life_contacts_choose), options, -1, which -> {
            if (which == 0) {
                background(() -> LifeContacts.people(requireContext()), (people, e) -> pickPeople(people));
            } else {
                background(() -> LifeContacts.labels(requireContext()), (labels, e) -> pickLabels(labels));
            }
        });
    }

    // A list of everyone with a search field on top; the ticks stay while searching
    private void pickPeople(List<String[]> people) {
        if (people == null || people.isEmpty()) {
            message(getString(R.string.life_contacts_choose), getString(R.string.life_contacts_none_found));
            return;
        }
        Context context = requireContext();
        Set<String> chosen = Plus.getSet(LifeContacts.PREF_KEYS);
        List<String[]> shown = new ArrayList<>(people);
        List<String> names = new ArrayList<>();
        for (String[] p : shown) names.add(p[1]);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(context, android.R.layout.simple_list_item_multiple_choice, names);
        ListView list = new ListView(context);
        list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        list.setAdapter(adapter);
        Runnable tick = () -> {
            for (int i = 0; i < shown.size(); i++) list.setItemChecked(i, chosen.contains(shown.get(i)[0]));
        };
        tick.run();
        list.setOnItemClickListener((parent, view, position, id) -> {
            String key = shown.get(position)[0];
            if (list.isItemChecked(position)) chosen.add(key);
            else chosen.remove(key);
        });
        EditText search = new EditText(context);
        search.setHint(R.string.life_contacts_search);
        search.setSingleLine(true);
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                String q = s.toString().trim().toLowerCase();
                shown.clear();
                names.clear();
                for (String[] p : people) {
                    if (q.isEmpty() || p[1].toLowerCase().contains(q)) {
                        shown.add(p);
                        names.add(p[1]);
                    }
                }
                adapter.notifyDataSetChanged();
                list.clearChoices();
                tick.run();
            }
        });
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad / 2, pad, 0);
        layout.addView(search);
        layout.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                (int) (360 * getResources().getDisplayMetrics().density)));
        new AlertDialog.Builder(context)
                .setTitle(R.string.life_contacts_pick_people)
                .setView(layout)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    main(FeatLife.M_CONTACTS_CHOICE, args("keys", chosen.toArray(new String[0])));
                    copyContacts(false);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void pickLabels(List<String[]> labels) {
        if (labels == null || labels.isEmpty()) {
            message(getString(R.string.life_contacts_pick_labels), getString(R.string.life_contacts_no_labels));
            return;
        }
        Set<String> chosen = Plus.getSet(LifeContacts.PREF_GROUPS);
        String[] names = new String[labels.size()];
        boolean[] checked = new boolean[labels.size()];
        for (int i = 0; i < labels.size(); i++) {
            names[i] = getString(R.string.life_contacts_label_row, labels.get(i)[1], labels.get(i)[2]);
            checked[i] = chosen.contains(labels.get(i)[0]);
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.life_contacts_pick_labels)
                .setMultiChoiceItems(names, checked, (d, i, c) -> checked[i] = c)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    List<String> ids = new ArrayList<>();
                    for (int i = 0; i < labels.size(); i++) if (checked[i]) ids.add(labels.get(i)[0]);
                    main(FeatLife.M_CONTACTS_CHOICE, args("groups", ids.toArray(new String[0])));
                    copyContacts(false);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // Read the chosen contacts here and write them in the work profile, away from the main thread
    private void copyContacts(boolean quietly) {
        background(() -> {
            JSONArray contacts = LifeContacts.readChosen(requireContext());
            Bundle r = workQuiet(FeatLife.CONTACTS_WRITE, args("contacts", contacts.toString(), "replace", true));
            if (r != null && r.getBoolean("ok")) Plus.store().setLong(LifeContacts.PREF_LAST, System.currentTimeMillis());
            return r;
        }, (r, e) -> {
            if (e != null) DebugLog.e("Contact bridge: copying failed", e);
            if (!quietly) {
                if (r != null && r.getBoolean("ok")) {
                    toast(getString(R.string.life_contacts_done, r.getInt("added"), r.getInt("updated"), r.getInt("removed")));
                } else {
                    toast(getString(R.string.command_failed, e != null ? e.toString()
                            : r == null ? getString(R.string.work_profile_unreachable) : r.getString("error")));
                }
            }
            refresh();
        });
    }

    // "Keep them up to date", when the page opens. Shelter's main screen does the same when it
    // opens (FeatLife.onMainOpened); a copy it started is not started twice.
    private void autoCopy() {
        if (FeatLife.autoCopying()) return;
        long now = System.currentTimeMillis();
        if (FeatLife.contactsDue(requireContext(), now)) copyContacts(true);
        if (FeatLife.busyDue(requireContext(), now)) copyBusy(true);
    }

    // ---- busy blocks (idea 55) ----

    private void buildBusy(PreferenceCategory busy) {
        Bundle info = workQuiet(FeatLife.BUSY_INFO, null);
        boolean on = info != null && info.getBoolean("on");
        mBusyOn = on;
        long last = info == null ? 0 : info.getLong("last");
        String state = !on || last <= 0 ? getString(R.string.life_busy_never)
                : getResources().getQuantityString(R.plurals.life_busy_state, info.getInt("count"), info.getInt("count"), when(last));
        item(busy, getString(R.string.life_busy_copy), state, R.drawable.ic_p_schedule,
                () -> withPermission(Manifest.permission.READ_CALENDAR, R.string.life_busy_permission, () -> copyBusy(false)));
        int days = Plus.store().getInt(LifeBusy.PREF_DAYS, 14);
        boolean allDay = Plus.store().getBoolean(LifeBusy.PREF_ALL_DAY, false);
        item(busy, getString(R.string.life_busy_options), getResources().getQuantityString(allDay
                ? R.plurals.life_busy_options_all_day_n : R.plurals.life_busy_options_desc_n, days, days),
                R.drawable.ic_p_tune, this::busyOptions);
        toggle(busy, R.string.life_busy_auto, R.string.life_busy_auto_desc, R.string.life_busy_auto_desc_short,
                R.drawable.ic_p_schedule, Plus.store().getBoolean(LifeBusy.PREF_AUTO, false), value -> {
                    Plus.store().setBoolean(LifeBusy.PREF_AUTO, value);
                    return true;
                });
        if (on) {
            item(busy, R.string.life_busy_remove, R.string.life_busy_remove_desc, R.drawable.ic_p_delete, () ->
                    confirmDanger(getString(R.string.life_busy_remove), getString(R.string.life_busy_remove_confirm),
                            getString(R.string.life_remove), () -> {
                                Bundle r = work(FeatLife.BUSY_CLEAR, null);
                                if (r != null && r.getBoolean("ok")) Plus.store().setLong(LifeBusy.PREF_LAST, 0);
                                refresh();
                            }));
        }
        note(busy, getString(R.string.life_busy_privacy));
    }

    private void busyOptions() {
        final int[] days = {7, 14, 30, 60};
        String[] labels = new String[days.length + 1];
        int current = -1;
        int chosenDays = Plus.store().getInt(LifeBusy.PREF_DAYS, 14);
        for (int i = 0; i < days.length; i++) {
            labels[i] = getResources().getQuantityString(R.plurals.life_busy_days_n, days[i], days[i]);
            if (days[i] == chosenDays) current = i;
        }
        boolean allDay = Plus.store().getBoolean(LifeBusy.PREF_ALL_DAY, false);
        labels[days.length] = getString(allDay ? R.string.life_busy_all_day_off : R.string.life_busy_all_day_on);
        // The current number of days is marked
        chooseOne(getString(R.string.life_busy_options), labels, current, which -> {
            if (which == days.length) Plus.store().setBoolean(LifeBusy.PREF_ALL_DAY, !allDay);
            else Plus.store().setInt(LifeBusy.PREF_DAYS, days[which]);
            refresh();
        });
    }

    private void copyBusy(boolean quietly) {
        int days = Plus.store().getInt(LifeBusy.PREF_DAYS, 14);
        boolean allDay = Plus.store().getBoolean(LifeBusy.PREF_ALL_DAY, false);
        background(() -> {
            JSONArray blocks = LifeBusy.readBlocks(requireContext(), days, allDay);
            Bundle r = workQuiet(FeatLife.BUSY_WRITE, args("blocks", blocks.toString()));
            if (r != null && r.getBoolean("ok")) Plus.store().setLong(LifeBusy.PREF_LAST, System.currentTimeMillis());
            return r;
        }, (r, e) -> {
            if (e != null) DebugLog.e("Busy blocks: copying failed", e);
            if (!quietly) {
                if (r != null && r.getBoolean("ok")) {
                    toast(getResources().getQuantityString(R.plurals.life_busy_done, r.getInt("count"), r.getInt("count")));
                } else {
                    toast(getString(R.string.command_failed, e != null ? e.toString()
                            : r == null ? getString(R.string.work_profile_unreachable) : r.getString("error")));
                }
            }
            refresh();
        });
    }

    // ---- Quick Share from work apps (idea 58) ----

    private void buildQuickShare(PreferenceCategory qs) {
        Bundle q = workQuiet(FeatLife.QUICK_SHARE, null);
        boolean on = q != null && q.getBoolean("on");
        mQsOn = on;
        Preference toggle = toggle(qs, R.string.life_qs_toggle, R.string.life_qs_toggle_desc, R.string.life_qs_toggle_desc_short,
                R.drawable.ic_p_sharing, on, value -> {
                    Bundle r = work(FeatLife.QUICK_SHARE, args("on", value));
                    return r != null && r.getBoolean("ok");
                });
        retitle(toggle, R.string.life_qs_toggle_short);
        if (q != null && q.getString("target", "").isEmpty()) text(qs, getString(R.string.life_qs_missing));
        note(qs, getString(R.string.life_qs_desc));
    }

    // ---- driver set-up (idea 62) ----

    private Set<String> driverApps() {
        Set<String> set = new LinkedHashSet<>();
        for (Object[] s : DualPage.SETS) {
            if ((Integer) s[0] == R.string.dual_set_driver) set.addAll(Arrays.asList((String[]) s[1]));
        }
        set.addAll(Plus.getSet(PREF_DRIVER_APPS));
        return set;
    }

    private void buildDriver(PreferenceCategory driver, List<App> apps) {
        sectionIcon(driver, R.drawable.ic_p_work);
        note(driver, getString(R.string.life_driver_intro));
        Set<String> known = driverApps();
        int count = 0;
        for (App app : apps) {
            if (!known.contains(app.pkg)) continue;
            count++;
            item(driver, app.label, getString(R.string.life_driver_check_desc), R.drawable.ic_p_work,
                    () -> driverChecklist(app.pkg));
        }
        mDriverCount = count;
        if (count == 0) text(driver, getString(R.string.life_driver_none));
        item(driver, R.string.life_driver_add, R.string.life_driver_add_desc, R.drawable.ic_p_sparkle, () ->
                pickOneWorkApp(getString(R.string.life_driver_add), pkg -> {
                    Set<String> mine = Plus.getSet(PREF_DRIVER_APPS);
                    mine.add(pkg);
                    Plus.putSet(PREF_DRIVER_APPS, mine);
                    refresh();
                    driverChecklist(pkg);
                }));
        // To read before relying on a second copy of a driver app: in red once one is set up,
        // else behind the section's (i)
        if (count > 0) warning(driver, getString(R.string.life_driver_warning));
        else note(driver, getString(R.string.life_driver_warning));
    }

    // A checklist in words, not marks: the things to fix first, then the ones that are fine
    private void check(List<String> fine, List<String> fix, boolean good, int goodText, int badText) {
        if (good) fine.add(getString(goodText));
        else fix.add(getString(badText));
    }

    private String checklist(List<String> fix, List<String> fine) {
        StringBuilder b = new StringBuilder();
        if (!fix.isEmpty()) b.append(getString(R.string.life_check_fix)).append(bulleted(fix));
        if (!fine.isEmpty()) {
            if (b.length() > 0) b.append("\n\n");
            b.append(getString(R.string.life_check_fine)).append(bulleted(fine));
        }
        return b.toString();
    }

    private static String bulleted(List<String> lines) {
        StringBuilder b = new StringBuilder();
        for (String l : lines) b.append("\n· ").append(l);
        return b.toString();
    }

    private void driverChecklist(String pkg) {
        Bundle c = work(FeatLife.DRIVER_CHECK, args("package", pkg));
        if (c == null || !c.getBoolean("ok")) return;
        List<String> fine = new ArrayList<>(), fix = new ArrayList<>();
        check(fine, fix, !c.getBoolean("frozen") && !c.getBoolean("paused"), R.string.life_driver_awake, R.string.life_driver_asleep);
        check(fine, fix, !c.getBoolean("autoFreeze"), R.string.life_driver_no_autofreeze, R.string.life_driver_autofreeze);
        check(fine, fix, !c.getBoolean("limited"), R.string.life_driver_no_limit, R.string.life_driver_limit);
        check(fine, fix, !c.getBoolean("internetOnlyOpen"), R.string.life_driver_net, R.string.life_driver_no_net);
        if (c.getBoolean("wantsNotifications", true)) {
            check(fine, fix, c.getBoolean("notifications"), R.string.life_driver_notifications, R.string.life_driver_no_notifications);
        } else {
            // It does not ask for notifications: nothing to allow
            fine.add(getString(R.string.life_driver_notifications_unused));
        }
        if (c.getBoolean("wantsBackgroundLocation")) {
            check(fine, fix, c.getBoolean("backgroundLocation"), R.string.life_driver_location_always,
                    c.getBoolean("location") ? R.string.life_driver_location_open : R.string.life_driver_no_location);
        } else {
            check(fine, fix, c.getBoolean("location"), R.string.life_driver_location, R.string.life_driver_no_location);
        }
        check(fine, fix, c.getBoolean("batteryUnrestricted"), R.string.life_driver_battery, R.string.life_driver_no_battery);
        String text = checklist(fix, fine) + "\n\n" + getString(R.string.life_driver_checklist_hint);
        PlusDialogs.scrollCard(requireContext(), R.drawable.ic_p_work, pageColor(), c.getString("label", pkg), text)
                .setPositiveButton(R.string.life_driver_fix, (d, w) -> {
                    Bundle r = work(FeatLife.DRIVER_SETUP, args("package", pkg));
                    if (r == null || !r.getBoolean("ok")) return;
                    // With Shizuku, battery saving goes too (Android keeps one list for both
                    // profiles); without it, More opens the app's battery settings
                    if (!r.getBoolean("batteryUnrestricted") && LifePersonal.shizukuReady()) {
                        FeatLife.driverBattery(pkg, true, (ok, output) -> {
                            if (!isAdded()) return;
                            if (!ok) toast(getString(R.string.life_driver_battery_failed, output));
                            driverChecklist(pkg);
                        });
                    } else {
                        driverChecklist(pkg);
                    }
                })
                .setNeutralButton(R.string.life_driver_more, (d, w) -> driverMore(pkg))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // What only the user can switch on, in the app's own settings inside the work profile. An app
    // the user added by hand can be taken off the list again.
    private void driverMore(String pkg) {
        boolean added = Plus.getSet(PREF_DRIVER_APPS).contains(pkg);
        List<String> options = new ArrayList<>(Arrays.asList(getString(R.string.life_driver_open_location),
                getString(R.string.life_driver_open_battery), getString(R.string.life_driver_open_sound)));
        if (added) options.add(getString(R.string.life_driver_forget));
        chooseOne(getString(R.string.life_driver_more), options.toArray(new String[0]), -1, which -> {
            if (which == 3) {
                Set<String> mine = Plus.getSet(PREF_DRIVER_APPS);
                mine.remove(pkg);
                Plus.putSet(PREF_DRIVER_APPS, mine);
                refresh();
                return;
            }
            expectReturn();
            net.typeblog.shelter.util.Utility.openWorkProfileSettings(requireContext(),
                    which == 2 ? "notifications" : "app_details", pkg);
        });
    }

    // ---- small-team set-up kit (idea 64) ----

    private static final int[] KIT_POLICY_TITLES = {R.string.policy_block_screenshots, R.string.policy_block_clipboard_out,
            R.string.policy_block_unknown_sources, R.string.policy_block_printing, R.string.policy_hide_lockscreen_notifications};

    private String policyTitle(String key) {
        for (int i = 0; i < LifeKit.POLICIES.length; i++) if (LifeKit.POLICIES[i].equals(key)) return getString(KIT_POLICY_TITLES[i]);
        return key;
    }

    private void buildKit(PreferenceCategory team) {
        Bundle kit = workQuiet(FeatLife.KIT_INFO, null);
        mKitName = kit != null && kit.getBoolean("active") ? kit.getString("name", "") : null;
        if (kit != null && kit.getBoolean("active")) {
            String[] apps = kit.getStringArray("apps");
            ArrayList<String> missing = kit.getStringArrayList("missing");
            int count = apps == null ? 0 : apps.length;
            int lacking = missing == null ? 0 : missing.size();
            String summary = getResources().getQuantityString(R.plurals.life_kit_apps, count, count)
                    + (lacking > 0 ? " · " + getString(R.string.life_kit_missing, lacking) : "");
            item(team, getString(R.string.life_kit_active, kit.getString("name", "")), summary, R.drawable.ic_p_work,
                    () -> showKit(kit));
            item(team, R.string.life_kit_leave, R.string.life_kit_leave_desc, R.drawable.ic_p_delete, () ->
                    confirm(getString(R.string.life_kit_leave), leaveText(kit),
                            getString(R.string.life_kit_leave_continue), () ->
                                    // The apps and their data go: red, and the button says so
                                    confirmDanger(getString(R.string.life_kit_leave), getString(R.string.life_kit_leave_sure),
                                            getString(R.string.life_kit_leave_yes), () -> {
                                                Bundle r = work(FeatLife.KIT_LEAVE, null);
                                                if (r != null && r.getBoolean("ok")) {
                                                    message(getString(R.string.life_kit_leave), getString(r.getInt("count") > 0
                                                            ? R.string.life_kit_left : R.string.life_kit_left_none));
                                                }
                                                refresh();
                                            })));
        }
        item(team, R.string.life_kit_make, R.string.life_kit_make_desc, R.drawable.ic_p_sparkle, this::makeKit);
        item(team, R.string.life_kit_import, R.string.life_kit_import_desc, R.drawable.ic_p_download, () -> {
            expectReturn();
            mOpenKit.launch(new String[]{"application/json", "text/plain", "application/octet-stream", "*/*"});
        });
        note(team, getString(R.string.life_kit_desc));
    }

    // "Leaving the job" names every app it removes, and the user's own apps it keeps
    private String leaveText(Bundle kit) {
        ArrayList<String> remove = kit.getStringArrayList("remove"), kept = kit.getStringArrayList("kept");
        String text = remove == null || remove.isEmpty()
                ? getString(R.string.life_kit_leave_none, kit.getString("name", ""))
                : getString(R.string.life_kit_leave_confirm, kit.getString("name", ""), labelList(remove));
        if (kept != null && !kept.isEmpty()) text += "\n\n" + getString(R.string.life_kit_leave_kept, labelList(kept));
        return text;
    }

    private String labelList(List<String> pkgs) {
        StringBuilder b = new StringBuilder();
        for (String p : pkgs) b.append("\n· ").append(CloneHelper.label(requireContext(), p));
        return b.toString();
    }

    private void showKit(Bundle kit) {
        StringBuilder b = new StringBuilder();
        String[] apps = kit.getStringArray("apps");
        ArrayList<String> missing = kit.getStringArrayList("missing");
        ArrayList<String> kept = kit.getStringArrayList("kept");
        if (apps != null) {
            // In words, not marks: the apps still to install first, then the ones in the work profile
            List<String> toInstall = new ArrayList<>(), here = new ArrayList<>();
            for (String p : apps) {
                String line = CloneHelper.label(requireContext(), p);
                if (kept != null && kept.contains(p)) line += " (" + getString(R.string.life_kit_kept) + ")";
                if (missing != null && missing.contains(p)) toInstall.add(line);
                else here.add(line);
            }
            if (!toInstall.isEmpty()) b.append(getString(R.string.life_kit_list_missing)).append(bulleted(toInstall)).append("\n\n");
            if (!here.isEmpty()) b.append(getString(R.string.life_kit_list_here)).append(bulleted(here)).append("\n\n");
        }
        String[] policies = kit.getStringArray("policies");
        if (policies != null && policies.length > 0) {
            b.append(getString(R.string.life_kit_restrictions)).append('\n');
            for (String p : policies) b.append("· ").append(policyTitle(p)).append('\n');
        }
        AlertDialog.Builder d = PlusDialogs.scrollCard(requireContext(), R.drawable.ic_p_work, pageColor(),
                        kit.getString("name", ""), b.toString().trim())
                .setNegativeButton(android.R.string.ok, null);
        if (missing != null && !missing.isEmpty()) {
            d.setPositiveButton(R.string.life_kit_install, (dialog, w) -> installKitApps(missing));
        }
        d.show();
    }

    // The kit's apps that are not in the work profile yet: copied from the personal profile when
    // they are there, otherwise their store page opens inside the work profile
    private void installKitApps(List<String> missing) {
        PackageManager pm = requireContext().getPackageManager();
        List<String> here = new ArrayList<>(), store = new ArrayList<>();
        for (String p : missing) {
            try {
                pm.getApplicationInfo(p, 0);
                here.add(p);
            } catch (PackageManager.NameNotFoundException e) {
                store.add(p);
            }
        }
        if (!here.isEmpty()) {
            CloneHelper.cloneWithChecks(this, here, (ok, failed) -> {
                CloneHelper.report(this, ok, failed);
                if (!store.isEmpty()) openStorePages(store);
            });
        } else {
            openStorePages(store);
        }
    }

    private void openStorePages(List<String> pkgs) {
        if (pkgs.isEmpty() || !isAdded()) return;
        String[] names = pkgs.toArray(new String[0]);
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.life_kit_store)
                .setItems(names, (d, which) -> startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/store/apps/details?id=" + Uri.encode(pkgs.get(which))))
                        .setClass(requireContext(), OpenInProfileActivity.class)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void makeKit() {
        input(getString(R.string.life_kit_name), getString(R.string.life_kit_name_hint), "", false, name -> {
            if (name.isEmpty()) return;
            pickWorkApps(getString(R.string.life_kit_apps_title), new HashSet<>(), apps -> {
                if (apps.isEmpty()) return;
                String[] titles = new String[LifeKit.POLICIES.length];
                boolean[] checked = new boolean[LifeKit.POLICIES.length];
                for (int i = 0; i < titles.length; i++) titles[i] = getString(KIT_POLICY_TITLES[i]);
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.life_kit_restrictions)
                        .setMultiChoiceItems(titles, checked, (d, i, c) -> checked[i] = c)
                        .setPositiveButton(R.string.life_kit_save, (d, w) -> {
                            List<String> policies = new ArrayList<>();
                            for (int i = 0; i < checked.length; i++) if (checked[i]) policies.add(LifeKit.POLICIES[i]);
                            try {
                                mKitToSave = LifeKit.make(name, apps, policies);
                            } catch (org.json.JSONException e) {
                                message(getString(R.string.life_kit_make), e.getMessage());
                                return;
                            }
                            String file = name.replaceAll("[^A-Za-z0-9 _-]", "").trim();
                            expectReturn();
                            mSaveKit.launch((file.isEmpty() ? "team-kit" : file) + ".shelterkit.json");
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
        });
    }

    private void saveKit(Uri uri) {
        String kit = mKitToSave;
        mKitToSave = null;
        if (uri == null || kit == null) return;
        try (OutputStream out = requireContext().getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new IllegalStateException("Cannot write the file");
            out.write(kit.getBytes(StandardCharsets.UTF_8));
            message(getString(R.string.life_kit_make), getString(R.string.life_kit_saved));
        } catch (Exception e) {
            message(getString(R.string.life_kit_make), e.toString());
        }
    }

    private void openKit(Uri uri) {
        if (uri == null) return;
        String json;
        try (java.io.InputStream in = requireContext().getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalStateException("Cannot read the file");
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > -1) {
                bytes.write(buffer, 0, n);
                if (bytes.size() > 64 * 1024) throw new IllegalStateException("The file is too big for a team kit");
            }
            json = LifeKit.parse(bytes.toString("UTF-8")).toString();
        } catch (Exception e) {
            message(getString(R.string.life_kit_import), getString(R.string.life_kit_invalid, e.getMessage()));
            return;
        }
        String text;
        try {
            org.json.JSONObject o = new org.json.JSONObject(json);
            org.json.JSONArray a = o.optJSONArray("apps"), p = o.optJSONArray("policies");
            StringBuilder b = new StringBuilder(getString(R.string.life_kit_import_confirm, o.optString("name"))).append("\n\n");
            for (int i = 0; a != null && i < a.length(); i++) {
                b.append("· ").append(CloneHelper.label(requireContext(), a.optString(i))).append('\n');
            }
            if (p != null && p.length() > 0) {
                b.append('\n').append(getString(R.string.life_kit_restrictions)).append('\n');
                for (int i = 0; i < p.length(); i++) b.append("· ").append(policyTitle(p.optString(i))).append('\n');
            }
            b.append('\n').append(getString(R.string.life_kit_import_note));
            text = b.toString();
        } catch (org.json.JSONException e) {
            return;
        }
        confirm(getString(R.string.life_kit_import), text, getString(R.string.life_kit_import_yes), () -> {
            Bundle r = work(FeatLife.KIT_APPLY, args("kit", json));
            if (r == null || !r.getBoolean("ok")) return;
            if (r.containsKey("warning")) toast(r.getString("warning"));
            refresh();
            ArrayList<String> missing = r.getStringArrayList("missing");
            if (missing != null && !missing.isEmpty()) installKitApps(missing);
        });
    }

    // ---- games in both spaces (idea 63) ----

    private void buildGames(PreferenceCategory games) {
        sectionIcon(games, R.drawable.ic_p_dual);
        Bundle g = workQuiet(FeatLife.GAMES, null);
        ArrayList<String> pkgs = g == null ? null : g.getStringArrayList("packages");
        ArrayList<String> labels = g == null ? null : g.getStringArrayList("labels");
        PackageManager pm = requireContext().getPackageManager();
        boolean any = false;
        if (pkgs != null && labels != null) {
            for (int i = 0; i < pkgs.size(); i++) {
                try {
                    pm.getApplicationInfo(pkgs.get(i), 0);
                } catch (PackageManager.NameNotFoundException e) {
                    continue; // only in the work profile: nothing to mix up
                }
                any = true;
                String label = labels.get(i);
                item(games, label, getString(R.string.life_games_both), R.drawable.ic_p_dual,
                        () -> new AlertDialog.Builder(requireContext())
                                .setTitle(label)
                                .setMessage(getString(R.string.life_games_text, label))
                                .setPositiveButton(R.string.life_games_open_settings, (d, w) -> {
                                    expectReturn();
                                    net.typeblog.shelter.util.Utility.openWorkProfileSettings(requireContext(), "settings", null);
                                })
                                .setNegativeButton(android.R.string.cancel, null)
                                .show());
            }
        }
        if (!any) text(games, getString(R.string.life_games_none));
        note(games, getString(R.string.life_games_desc));
    }

    // ---- families (ideas 66 and 67) ----

    private void buildFamilies(PreferenceCategory families) {
        sectionIcon(families, R.drawable.ic_p_kids);
        item(families, R.string.life_kids_setup, R.string.life_kids_setup_desc, R.drawable.ic_p_kids, this::kidsSetup);
        Preference clash = item(families, R.string.life_parents_clash, R.string.life_parents_clash_desc, R.drawable.ic_p_help,
                () -> longMessage(getString(R.string.life_parents_clash), getString(R.string.life_parents_clash_text)));
        retitle(clash, R.string.life_parents_clash_short);
        Preference time = item(families, R.string.life_kids_time, R.string.life_kids_time_desc, R.drawable.ic_p_focus,
                () -> ((SettingsActivity) requireActivity()).openPage(new FocusPage()));
        retitle(time, R.string.life_kids_time_short);
    }

    private Bundle findMode(ArrayList<Bundle> modes, String prefId, boolean kids) {
        String id = LocalStorageManager.getInstance().getString(prefId, "");
        for (Bundle m : modes) if (m.getString("id", "").equals(id)) return m;
        if (kids) for (Bundle m : modes) if (m.getBoolean("kids")) return m;
        return null;
    }

    // Kids set-up: the apps the child may use, the ones hidden meanwhile, a daily time for each,
    // and downtime at night. Built from modes, limits and the daily freeze times.
    private void kidsSetup() {
        Bundle list = work(PlusCommands.MODES_LIST, null);
        if (list == null) return;
        ArrayList<Bundle> modes = list.getParcelableArrayList("modes") == null ? new ArrayList<>()
                : list.getParcelableArrayList("modes");
        Bundle kids = findMode(modes, PREF_KIDS_MODE, true);
        // A kids mode is on now: changing modes then needs the owner (see applyKids)
        final boolean kidsOn = kidsOn(modes, list.getString("current", ""));
        Set<String> before = new HashSet<>();
        if (kids != null && kids.getStringArray("apps") != null) before.addAll(Arrays.asList(kids.getStringArray("apps")));
        pickWorkApps(getString(R.string.life_kids_allowed), before, allowed -> {
            if (allowed.isEmpty()) return;
            Set<String> others = new HashSet<>();
            for (App a : workApps()) if (!allowed.contains(a.pkg)) others.add(a.pkg);
            pickWorkApps(getString(R.string.life_kids_hidden), others, hidden -> {
                final int[] values = {30, 60, 90, 120, 180, 0};
                String[] labels = new String[values.length];
                for (int i = 0; i < values.length; i++) {
                    labels[i] = values[i] == 0 ? getString(R.string.life_kids_no_limit) : minutes(values[i]);
                }
                chooseOne(getString(R.string.life_kids_daily), labels, -1, which -> {
                    int daily = values[which];
                    String[] down = {getString(R.string.life_kids_downtime_set), getString(R.string.life_kids_downtime_none)};
                    chooseOne(getString(R.string.life_kids_downtime), down, -1, d -> {
                        if (d == 1) {
                            applyKids(modes, kids, allowed, hidden, daily, -1, -1, kidsOn);
                            return;
                        }
                        pickTime(getString(R.string.life_kids_downtime_from), 20 * 60, from ->
                                pickTime(getString(R.string.life_kids_downtime_to), 7 * 60, to ->
                                        applyKids(modes, kids, allowed, hidden, daily, from, to, kidsOn)));
                    });
                });
            });
        });
    }

    private static boolean kidsOn(ArrayList<Bundle> modes, String current) {
        if (current == null || current.isEmpty()) return false;
        for (Bundle m : modes) if (current.equals(m.getString("id", "")) && m.getBoolean("kids")) return true;
        return false;
    }

    // kidsOn: a kids mode was on when the set-up started. Then the work side refuses every change
    // of a mode (kidsLocked) unless the owner unlocks: asOwner asks for the phone's lock and sends
    // the change on the owner's behalf. The later steps wait for its answer.
    private void applyKids(ArrayList<Bundle> modes, Bundle kids, Set<String> allowed, Set<String> hidden,
                           int daily, int from, int to, boolean kidsOn) {
        LocalStorageManager storage = LocalStorageManager.getInstance();
        // 1. The kids mode: only the allowed apps; leaving it needs the owner
        Bundle mode = kids != null ? new Bundle(kids) : new Bundle();
        if (kids == null) {
            mode.putString("name", getString(R.string.life_kids_mode_name));
            mode.putInt("minute", -1);
            mode.putInt("days", 0x7f);
        }
        mode.putBoolean("kids", true);
        mode.putStringArray("apps", allowed.toArray(new String[0]));
        asOwner(PlusCommands.MODE_PUT, args("mode", mode), r -> {
            if (!isAdded() || r == null || !r.getBoolean("ok")) return;
            String kidsId = r.getString("id");
            storage.setString(PREF_KIDS_MODE, kidsId);
            // 2. An everyday mode with everything, so the hidden apps are frozen in kids mode and
            //    come back when the owner leaves it
            if (hidden.isEmpty()) {
                finishKids(kidsId, allowed, daily, from, to);
                return;
            }
            Bundle everyday = findMode(modes, PREF_EVERYDAY_MODE, false);
            Bundle e = everyday != null ? new Bundle(everyday) : new Bundle();
            if (everyday == null) {
                e.putString("name", getString(R.string.life_everyday_mode_name));
                e.putInt("minute", -1);
                e.putInt("days", 0x7f);
                e.putBoolean("kids", false);
            }
            Set<String> all = new HashSet<>(allowed);
            all.addAll(hidden);
            if (everyday != null && everyday.getStringArray("apps") != null) all.addAll(Arrays.asList(everyday.getStringArray("apps")));
            e.putStringArray("apps", all.toArray(new String[0]));
            Bundle everydayArgs = args("mode", e);
            // The owner has just unlocked for step 1 (or the phone has no lock to ask for, and
            // asOwner acts for the owner anyway): do not ask a second time
            if (kidsOn && (AppLock.recentlyUnlocked() || !AppLock.isAvailable(requireContext()))) {
                everydayArgs.putBoolean("owner", true);
            }
            asOwner(PlusCommands.MODE_PUT, everydayArgs, er -> {
                if (!isAdded()) return;
                if (er != null && er.getBoolean("ok")) storage.setString(PREF_EVERYDAY_MODE, er.getString("id"));
                finishKids(kidsId, allowed, daily, from, to);
            });
        });
    }

    // Steps 3 and 4 of the kids set-up, once its modes are saved
    private void finishKids(String kidsId, Set<String> allowed, int daily, int from, int to) {
        LocalStorageManager storage = LocalStorageManager.getInstance();
        // 3. A daily time for each allowed app
        if (daily > 0) for (String pkg : allowed) work(PlusCommands.F_LIMIT, args("package", pkg, "minutes", daily));
        // 4. Downtime: the daily freeze and unfreeze times, for the allowed apps as well
        if (from >= 0 && to >= 0) {
            Set<String> list = new LinkedHashSet<>(Arrays.asList(
                    storage.getStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE)));
            list.addAll(allowed);
            String[] array = list.toArray(new String[0]);
            storage.setStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE, array);
            Bundle a = new Bundle();
            a.putStringArray(FreezeAutomation.PREF_LIST, array);
            a.putInt(FreezeAutomation.PREF_SCHEDULE_FREEZE, from);
            a.putInt(FreezeAutomation.PREF_SCHEDULE_UNFREEZE, to);
            work(ServiceCommands.SET_AUTOMATION, a);
        }
        refresh();
        String text = getString(R.string.life_kids_ready_text);
        if (from >= 0 && to >= 0) text += " " + getString(R.string.life_kids_ready_downtime);
        confirm(getString(R.string.life_kids_ready), text,
                getString(R.string.life_kids_switch_now), () -> ModesPage.switchTo(this, kidsId));
    }

    // ---- assisted space for older relatives (idea 68) ----

    // What the assisted space's set-up switched on in Shelter's own look (main profile), so that
    // turning it off switches back only those, not ones the user had on before. Not "plus_": state,
    // not a setting, so it stays out of backups.
    private static final String PREF_ASSISTED_SET_GRID = "life_assisted_set_grid";
    private static final String PREF_ASSISTED_SET_SIMPLE = "life_assisted_set_simple";

    private static void assistedLookOn() {
        LocalStorageManager storage = LocalStorageManager.getInstance();
        if (!ListStyle.grid()) {
            storage.setBoolean(ListStyle.PREF_GRID, true);
            storage.setBoolean(PREF_ASSISTED_SET_GRID, true);
        }
        if (!ListStyle.simple()) {
            ListStyle.setSimple(true);
            storage.setBoolean(PREF_ASSISTED_SET_SIMPLE, true);
        }
    }

    private static void assistedLookOff() {
        LocalStorageManager storage = LocalStorageManager.getInstance();
        if (storage.getBoolean(PREF_ASSISTED_SET_GRID, false)) storage.setBoolean(ListStyle.PREF_GRID, false);
        if (storage.getBoolean(PREF_ASSISTED_SET_SIMPLE, false)) ListStyle.setSimple(false);
        storage.remove(PREF_ASSISTED_SET_GRID);
        storage.remove(PREF_ASSISTED_SET_SIMPLE);
    }

    private void buildAssisted(PreferenceCategory assisted) {
        Bundle a = workQuiet(FeatLife.ASSISTED, null);
        boolean on = a != null && a.getBoolean("on");
        mAssistedOn = on;
        // Turned off elsewhere (plus.assistedOff): the look its set-up switched on goes back too
        if (a != null && !on) assistedLookOff();
        if (on) {
            item(assisted, R.string.life_assisted_on, R.string.life_assisted_on_desc, R.string.life_assisted_on_desc_short,
                    R.drawable.ic_p_privacy, () ->
                    confirm(getString(R.string.life_assisted_off), getString(R.string.life_assisted_off_confirm),
                            getString(R.string.life_assisted_off), () -> withLock(getString(R.string.life_assisted_off), () -> {
                                Bundle r = work(FeatLife.ASSISTED_OFF, null);
                                // Off for good (nothing left that could not be lifted): big icons
                                // and simple view go back to how they were before the set-up
                                if (r != null && !r.getBoolean("on")) assistedLookOff();
                                refresh();
                            })));
            // A lock was switched off elsewhere since (the Security page): offer it again
            ArrayList<String> missing = a.getStringArrayList("missing");
            if (missing != null && !missing.isEmpty()) {
                item(assisted, R.string.life_assisted_repair, R.string.life_assisted_repair_desc, R.drawable.ic_p_privacy, () -> {
                    work(FeatLife.ASSISTED_ON, null);
                    refresh();
                });
            }
        } else {
            item(assisted, R.string.life_assisted_setup, R.string.life_assisted_setup_desc,
                    R.string.life_assisted_setup_desc_short, R.drawable.ic_p_privacy, () ->
                    confirm(getString(R.string.life_assisted_setup), getString(R.string.life_assisted_confirm),
                            getString(R.string.life_assisted_turn_on), () -> {
                                Bundle r = work(FeatLife.ASSISTED_ON, null);
                                // Big icons and fewer cards on Shelter's own screens (once the
                                // work profile has it on: turning it off undoes them)
                                if (r != null && r.getBoolean("on")) assistedLookOn();
                                if (r != null && r.getBoolean("ok")) toast(getString(R.string.life_assisted_done));
                                refresh();
                            }));
        }
        item(assisted, R.string.life_helper, R.string.life_helper_desc, R.drawable.ic_p_support, this::helperButton);
        note(assisted, getString(R.string.life_assisted_desc));
    }

    private void helperButton() {
        Context context = requireContext();
        EditText name = new EditText(context);
        name.setHint(R.string.life_helper_name_hint);
        name.setSingleLine(true);
        EditText number = new EditText(context);
        number.setHint(R.string.life_helper_number_hint);
        number.setInputType(InputType.TYPE_CLASS_PHONE);
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad / 2, pad, 0);
        layout.addView(name);
        layout.addView(number);
        new AlertDialog.Builder(context)
                .setTitle(R.string.life_helper)
                .setMessage(R.string.life_helper_dialog)
                .setView(layout)
                .setPositiveButton(R.string.life_helper_add, (d, w) -> {
                    Bundle r = main(FeatLife.M_HELPER, args("name", name.getText().toString().trim(),
                            "number", number.getText().toString().trim()));
                    if (r != null && r.getBoolean("ok")) toast(getString(R.string.life_helper_added));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- make room for an employer's profile (idea 65) ----

    // In the order they are done: save the list, copy the files out and remove the profile, or
    // use Private Space instead
    private void buildRoom(PreferenceCategory room) {
        sectionIcon(room, R.drawable.ic_p_backup);
        note(room, getString(R.string.life_room_intro));
        item(room, R.string.life_room_list, R.string.life_room_list_desc, R.string.life_room_list_desc_short,
                R.drawable.ic_p_download, () -> {
                    expectReturn();
                    mSaveList.launch(getString(R.string.life_room_file_name));
                });
        item(room, R.string.life_room_files, R.string.life_room_files_desc, R.string.life_room_files_desc_short,
                R.drawable.ic_p_files,
                () -> ((SettingsActivity) requireActivity()).openPage(new WorkSettingsFragments.SecurityFragment()));
        item(room, R.string.life_room_private, R.string.life_room_private_desc, R.string.life_room_private_desc_short,
                R.drawable.ic_p_help,
                () -> message(getString(R.string.life_room_private), getString(R.string.life_room_private_text)));
    }

    // The work apps, one per line, in a form "Rebuild from a list" reads back later
    private void saveList(Uri uri) {
        if (uri == null) return;
        List<App> apps = workApps();
        StringBuilder b = new StringBuilder(getString(R.string.life_room_file_header)).append('\n');
        for (App app : apps) b.append(app.pkg).append("    # ").append(app.label).append('\n');
        try (OutputStream out = requireContext().getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new IllegalStateException("Cannot write the file");
            out.write(b.toString().getBytes(StandardCharsets.UTF_8));
            toast(getResources().getQuantityString(R.plurals.life_room_saved, apps.size(), apps.size()));
        } catch (Exception e) {
            message(getString(R.string.life_room_list), e.toString());
        }
    }
}
