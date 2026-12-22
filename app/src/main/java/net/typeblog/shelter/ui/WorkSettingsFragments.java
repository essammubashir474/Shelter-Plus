package net.typeblog.shelter.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.DeadObjectException;
import android.os.RemoteException;
import android.os.SystemClock;
import android.text.InputType;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.MenuProvider;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.CheckBoxPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;
import androidx.preference.TwoStatePreference;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.BlockVpnService;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.ProfilePolicies;
import net.typeblog.shelter.util.Utility;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// The settings pages that act on the work profile. They are built in code instead of XML because
// most of their rows are the same thing: a switch bound to one ProfilePolicies key.
public class WorkSettingsFragments {
    public static abstract class Base extends PreferenceFragmentCompat {
        // ---- the page template of the "make it simple" redesign ----
        // A page opts in by calling hero() in build() or by overriding openSections(); nothing
        // changes for a page that does neither (All settings, AppManageFragment).

        // Argument (int, the R.string id of a section's title): show only that section
        static final String ARG_ONLY = "plus_only";
        // Extras of preferences
        static final String EXTRA_SECTION = "plus_section";          // int, on a section: its title id
        static final String EXTRA_ICON = "plus_icon";                // int drawable, on rows made with an icon, and on sections with their own
        static final String EXTRA_NOTE = "plus_note";                // boolean: an explanation shown by the section's (i)
        // boolean: never turned into a note by itself; a titled row with it shows its whole
        // description (data, steps), never cut after a few lines
        static final String EXTRA_KEEP = "plus_keep";
        static final String EXTRA_TAG = "plus_tag";                  // int string id put before the section's state
        static final String EXTRA_SEARCH_TITLE = "plus_search_title";// CharSequence: the long title of a row shown short
        static final String EXTRA_NEEDS = "plus_needs_row";          // boolean: a needs() row
        static final String EXTRA_INDEX = "plus_index_row";          // int: on a "More on this page" row, its section
        static final String EXTRA_TITLE_RES = "plus_title_res";      // int: the title id of a row (for retitle())
        // Hidden by arrange() (and only these are shown again by it): what a page hides itself stays hidden
        private static final String EXTRA_ARRANGED = "plus_arranged_hidden";
        // LocalStorageManager boolean, default true: fold long pages (Look and feel)
        static final String PREF_FOLD = "plus_fold_pages";
        private static final int MENU_AUTOMATE = 0x504c5501;

        // A command an automation app can run, for "Automate this page"
        static final class Cmd {
            final String command;
            final int label;

            Cmd(String command, int label) {
                this.command = command;
                this.label = label;
            }
        }

        protected IShelterService mWork = null;
        protected Bundle mPolicies = new Bundle();

        // State of the page template (see arrange())
        HeroPreference mHero = null;
        int mOnly = 0;
        boolean mShowEverything = false;
        PreferenceCategory mIndex = null;
        final Map<Integer, Preference> mIndexRows = new HashMap<>();
        PreferenceScreen mArrangedFor = null;
        private boolean mOnlyShown = false;

        protected abstract int getTitle();

        protected abstract void build(PreferenceScreen screen);

        // ---- what a page may override ----

        // The colour of this page's icons, hero card and dialogs (a colour resource)
        protected int pageColor() {
            return R.color.colorAccent;
        }

        // The symbol of this page (hero tile, dialogs, rows of folded sections without an icon)
        protected int pageIcon() {
            return R.drawable.ic_p_settings;
        }

        // The page's title in the title bar and on its hero's Learn more
        protected CharSequence titleText() {
            return getString(getTitle());
        }

        // The sections (R.string ids of their titles) shown open; the others are listed under
        // "More on this page". null (the default): nothing folds. new int[0]: everything folds.
        protected int[] openSections() {
            return null;
        }

        // The state of a folded section, on its row under "More on this page"; null: worked
        // out from its rows (switches on, first summary)
        protected CharSequence sectionStatus(int section, PreferenceCategory category) {
            return null;
        }

        // The commands of this page, listed by "Automate this page" in the menu; null: no menu item
        protected Cmd[] commands() {
            return null;
        }

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            mWork = ((SettingsActivity) requireActivity()).getWorkService();
            Bundle result = call(ServiceCommands.GET_POLICIES, null, false);
            if (result != null && result.getBundle("policies") != null) {
                mPolicies = result.getBundle("policies");
            }
            Bundle args = getArguments();
            mOnly = args != null ? args.getInt(ARG_ONLY, 0) : 0;
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(requireContext());
            setPreferenceScreen(screen);
            build(screen);
            arrange();
        }

        @Override
        public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
            super.onViewCreated(view, savedInstanceState);
            ViewCompat.setOnApplyWindowInsetsListener(
                    view.findViewById(androidx.preference.R.id.recycler_view), (v, windowInsets) -> {
                        Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
                        v.setPaddingRelative(0, 0, 0, insets.bottom);
                        return WindowInsetsCompat.CONSUMED;
                    });
            // Shelter Plus: cards, switches, readable descriptions
            SettingsStyle.apply(this);
            // A rebuild keeps the list's place, until the user touches the list (rebuildInPlace())
            forgetPlaceOnTouch(getListView());
            // Opened from the settings search: point at the row
            SearchPage.highlight(this);
            // "Automate this page": the commands of the page, for MacroDroid and the like
            Cmd[] commands = commands();
            if (commands != null && commands.length > 0) {
                requireActivity().addMenuProvider(new MenuProvider() {
                    @Override
                    public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
                        menu.add(Menu.NONE, MENU_AUTOMATE, 200, R.string.plus_automate)
                                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                    }

                    @Override
                    public boolean onMenuItemSelected(@NonNull MenuItem item) {
                        if (item.getItemId() != MENU_AUTOMATE) return false;
                        showCommands();
                        return true;
                    }
                }, getViewLifecycleOwner());
            }
        }

        @Override
        public void onResume() {
            super.onResume();
            requireActivity().setTitle(screenTitle());
            if (mExpectingReturn) {
                mExpectingReturn = false;
                MainActivity.endOperation();
            }
            if (mSectionAway) {
                mSectionAway = false;
                onBackFromSection();
            }
        }

        // Set while one of this page's sections is open on its own screen (openSection(int))
        private boolean mSectionAway = false;

        // Back from one of this page's sections on its own screen. A page that folds rebuilds
        // itself here (PlusPage, AutomationFragment, NetworkFragment), so the hero and the
        // states in "More on this page" follow what was changed there.
        protected void onBackFromSection() {
        }

        // The title bar: the section's name on a single-section screen, else the page's title
        CharSequence screenTitle() {
            if (mOnly != 0 && mOnlyShown && getPreferenceScreen() != null) {
                PreferenceCategory c = findSection(getPreferenceScreen(), mOnly);
                if (c != null && !TextUtils.isEmpty(c.getTitle())) return c.getTitle();
            }
            return titleText();
        }

        // Shelter drops its connection to the work profile when the user leaves it. A system
        // screen this page opens itself (a file picker, a permission switch) is not the user
        // leaving: say so before opening one, or whatever follows the return has nobody to talk to.
        private boolean mExpectingReturn = false;

        protected void expectReturn() {
            mExpectingReturn = true;
            MainActivity.beginOperation();
        }

        // Run a command in the work profile. Returns null when it could not even be delivered.
        protected Bundle call(String method, Bundle args, boolean reportErrors) {
            try {
                Bundle result = mWork.call(method, args);
                if (result != null && !result.getBoolean("ok", false) && reportErrors) {
                    toast(getString(R.string.command_failed, result.getString("error")));
                }
                return result;
            } catch (RemoteException | RuntimeException e) {
                DebugLog.e("Could not reach the work profile for " + method, e);
                // A dead link is mended by itself: SettingsActivity says so and reopens the page
                if (!workLost(e) && reportErrors) toast(getString(R.string.work_profile_unreachable));
                return null;
            }
        }

        // Set once workLost() found the link dead: the window is about to close
        protected volatile boolean mLinkLost = false;

        // Whether a failed call to the work profile failed because the link to it is dead: the
        // work profile's process ended (an emergency cold lock restarts the work profile, for
        // example). A link cannot be made again from here. SettingsActivity then closes this
        // window, has the main screen connect again and opens this page again
        // (SettingsActivity.workLost()). Any thread.
        protected boolean workLost(Exception e) {
            boolean dead;
            try {
                dead = e instanceof DeadObjectException
                        || (mWork != null && !mWork.asBinder().isBinderAlive());
            } catch (RuntimeException ignored) {
                dead = false;
            }
            if (!dead) return false;
            mLinkLost = true;
            android.app.Activity activity = getActivity();
            if (activity instanceof SettingsActivity) ((SettingsActivity) activity).workLost();
            return true;
        }

        protected boolean succeeded(Bundle result) {
            return result != null && result.getBoolean("ok", false);
        }

        protected void toast(String message) {
            Context context = getContext();
            if (context != null) Toast.makeText(context, message, Toast.LENGTH_LONG).show();
        }

        // A section; its title id is also its id (EXTRA_SECTION) for folding and openSection()
        protected PreferenceCategory addCategory(PreferenceScreen screen, int title) {
            return addCategory(screen, title, 0);
        }

        // The same, titled with the shorter shortTitle where this language has it
        protected PreferenceCategory addCategory(PreferenceScreen screen, int title, int shortTitle) {
            InfoCategory category = new InfoCategory(requireContext());
            int shown = ShortText.pickRes(requireContext(), shortTitle, title);
            category.setTitle(shown);
            category.getExtras().putInt(EXTRA_SECTION, title);
            if (shown != title) category.getExtras().putCharSequence(EXTRA_SEARCH_TITLE, getText(title));
            screen.addPreference(category);
            return category;
        }

        // The same with the section's own symbol, shown on its row under "More on this page"
        // (else that row borrows the symbol of the section's first row)
        protected PreferenceCategory addCategory(PreferenceScreen screen, int title, int shortTitle, int icon) {
            PreferenceCategory category = addCategory(screen, title, shortTitle);
            if (icon != 0) category.getExtras().putInt(EXTRA_ICON, icon);
            return category;
        }

        // A switch bound to one policy of the work profile
        protected CheckBoxPreference addPolicy(PreferenceGroup group, String key, int title, int summary) {
            return addPolicy(group, key, title, summary, 0);
        }

        // The same with a shorter summary (the long one is kept as its details)
        protected CheckBoxPreference addPolicy(PreferenceGroup group, String key, int title, int summary,
                                               int summaryShort) {
            CheckBoxPreference pref = new CheckBoxPreference(requireContext());
            pref.setKey("policy_" + key);
            pref.setPersistent(false);
            pref.setTitle(title);
            pref.getExtras().putInt(EXTRA_TITLE_RES, title);
            summary(pref, summary, summaryShort);
            pref.setIconSpaceReserved(false);
            pref.setChecked(mPolicies.getBoolean(key, ProfilePolicies.defaultValue(key)));
            pref.setOnPreferenceChangeListener((p, value) -> {
                Bundle args = new Bundle();
                args.putString("key", key);
                args.putBoolean("value", (boolean) value);
                Bundle result = call(ServiceCommands.SET_POLICY, args, true);
                if (succeeded(result)) {
                    mPolicies.putBoolean(key, (boolean) value);
                    return true;
                }
                return false;
            });
            group.addPreference(pref);
            return pref;
        }

        protected Preference addAction(PreferenceGroup group, int title, int summary, Runnable action) {
            return addAction(group, title, summary, 0, action);
        }

        // The same with a shorter summary (the long one is kept as its details)
        protected Preference addAction(PreferenceGroup group, int title, int summary, int summaryShort, Runnable action) {
            Preference pref = new Preference(requireContext());
            pref.setPersistent(false);
            pref.setTitle(title);
            pref.getExtras().putInt(EXTRA_TITLE_RES, title);
            summary(pref, summary, summaryShort);
            pref.setIconSpaceReserved(false);
            pref.setOnPreferenceClickListener((p) -> {
                action.run();
                return true;
            });
            group.addPreference(pref);
            return pref;
        }

        protected void openWorkSettings(String target) {
            expectReturn();
            Utility.openWorkProfileSettings(requireContext(), target, null);
        }

        // Whether Android's notification access screen lets the user allow Shelter's listener in
        // the work profile: on no version tested. Android 7 to 9 list the personal side's entries
        // there, and Android 10 and later close the screen for work profile apps.
        static boolean workListenerScreenWorks() {
            return false;
        }

        // A few features need a special access for the Shelter inside the work profile ("usage",
        // "all_files", "overlay", "write_settings", "notification_listener": the names
        // DummyActivity's settings screens know). With Shizuku Shelter takes it itself and
        // "granted" runs; otherwise the user is shown why and sent to the settings screen where
        // it is switched on.
        protected void requestWorkAccess(final String access, final int explanation, final Runnable granted) {
            boolean shizuku = net.typeblog.shelter.util.SettingsManager.getInstance().getShizukuCloneEnabled()
                    && net.typeblog.shelter.util.ShizukuHelper.isAvailable();
            if (!shizuku) {
                showAccessDialog(access, explanation);
                return;
            }
            net.typeblog.shelter.util.ShizukuHelper.requestPermission((allowed) -> {
                if (!isAdded()) return;
                if (!allowed) {
                    showAccessDialog(access, explanation);
                    return;
                }
                final int userId;
                try {
                    mWork.setShellAccessAllowed(true);
                    userId = mWork.getUserId();
                } catch (RemoteException | RuntimeException e) {
                    if (!workLost(e)) toast(getString(R.string.work_profile_unreachable));
                    return;
                }
                net.typeblog.shelter.util.ShizukuHelper.runInShell("grant " + access + " access",
                        (shell) -> shell.grantOwnAccess(access, userId), (success, output) -> {
                            if (!isAdded()) return;
                            if (success) {
                                toast(getString(R.string.access_granted));
                                if (granted != null) granted.run();
                            } else {
                                showAccessDialog(access, explanation);
                            }
                        });
            });
        }

        private void showAccessDialog(final String access, int explanation) {
            if ("notification_listener".equals(access) && !workListenerScreenWorks()) {
                // Android's screen for it closes at once in the work profile (Android 12 and
                // later: "NLSes aren't allowed in work profiles"), or lists the wrong entry
                // (Android 7). Only Shizuku can allow it there.
                new AlertDialog.Builder(requireContext())
                        .setMessage(getString(R.string.notif_access_work_blocked, getString(R.string.settings_shizuku_clone)))
                        .setPositiveButton(R.string.settings, (dialog, which) -> {
                            // All settings, scrolled to the Shizuku switch
                            SettingsFragment page = new SettingsFragment();
                            Bundle at = new Bundle();
                            at.putInt(SearchPage.ARG_HIGHLIGHT, R.string.settings_shizuku_clone);
                            page.setArguments(at);
                            ((SettingsActivity) requireActivity()).openPage(page);
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return;
            }
            new AlertDialog.Builder(requireContext())
                    .setMessage(explanation)
                    .setPositiveButton(R.string.access_open_settings, (dialog, which) -> openWorkSettings(access))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        protected static String size(Context context, long bytes) {
            return android.text.format.Formatter.formatShortFileSize(context, bytes);
        }

        // ---- building blocks of the page template ----

        // A symbol in this page's colour
        protected Drawable icon(int res) {
            if (res == 0) return null;
            Drawable d = ContextCompat.getDrawable(requireContext(), res);
            if (d == null) return null;
            d = d.mutate();
            d.setTint(symbolColor(requireContext(), pageColor()));
            return d;
        }

        // The colour of a symbol drawn straight on a card: at night a lighter shade, so it
        // stands out on the dark card. (Tiles keep the full colour: their symbol is white.)
        static int symbolColor(Context c, int colorRes) {
            return HubFragment.night(c) ? PlusDialogs.accentText(c, colorRes) : ContextCompat.getColor(c, colorRes);
        }

        // Shows the short summary where this language has it, and keeps the long one as the
        // row's details (long press, the section's (i))
        void summary(Preference p, int summary, int summaryShort) {
            if (summary == 0 && summaryShort == 0) return;
            int shown = ShortText.pickRes(requireContext(), summaryShort, summary);
            p.setSummary(shown);
            if (shown != summary && summary != 0) {
                p.getExtras().putCharSequence(SettingsStyle.EXTRA_DETAILS, getText(summary));
            }
        }

        // The card at the top of the page. lead: one sentence about what the page is for,
        // shown as ShortText.pick(lead, intro); intro: the page's full explanation, behind
        // Learn more (0: none). The hero shows the page's Plus-tab picture when it has one
        // (.art(0) for the icon tile instead). Set its state with .status(), its button with
        // .button(). Calling it opts the page into the template: see arrange().
        protected HeroPreference hero(PreferenceScreen screen, int lead, int intro) {
            CharSequence leadText = lead != 0 ? ShortText.pick(requireContext(), lead, intro)
                    : intro != 0 ? getText(intro) : null;
            return hero(screen, leadText, intro != 0 ? getText(intro) : null);
        }

        protected HeroPreference hero(PreferenceScreen screen, CharSequence lead, CharSequence learnMore) {
            if (mHero != null && mHero.getParent() != null) mHero.getParent().removePreference(mHero);
            HeroPreference hero = new HeroPreference(requireContext(), pageColor(), pageIcon());
            hero.lead(lead).learnMore(learnMore).title(titleText());
            int art = HubFragment.art(getClass().getName());
            if (art != 0) hero.art(art);
            screen.addPreference(hero);
            mHero = hero;
            return hero;
        }

        // A row for a missing permission, pinned under the hero (at most two per page). The page
        // builds it only while the need is not met; it goes away when the page is rebuilt.
        protected Preference needs(PreferenceScreen screen, int title, int why, Runnable fix) {
            Preference p = new Preference(requireContext());
            p.setPersistent(false);
            p.setTitle(title);
            if (why != 0) p.setSummary(why);
            p.setIcon(SettingsStyle.tile(requireContext(), R.drawable.ic_p_warning, R.color.cat_notifications));
            p.getExtras().putBoolean(EXTRA_NEEDS, true);
            p.getExtras().putInt(EXTRA_ICON, R.drawable.ic_p_warning);
            p.getExtras().putInt(EXTRA_TITLE_RES, title);
            int n = 0;
            for (int i = 0; i < screen.getPreferenceCount(); i++) if (flag(screen.getPreference(i), EXTRA_NEEDS)) n++;
            p.setOrder(-90 + n);
            p.setOnPreferenceClickListener(x -> {
                if (fix != null) fix.run();
                return true;
            });
            screen.addPreference(p);
            return p;
        }

        // The same, with the row's old title and text (titleOld, whyOld) where this language has
        // those and not the new ones: the row is never half in English
        protected Preference needs(PreferenceScreen screen, int title, int titleOld, int why, int whyOld, Runnable fix) {
            boolean fresh = ShortText.pickRes(requireContext(), title, titleOld) == title;
            return needs(screen, fresh ? title : titleOld, fresh ? why : whyOld, fix);
        }

        // An explanation kept off the page: shown by the section's (i), or added to the hero's
        // Learn more when group is the screen
        protected Preference note(PreferenceGroup group, CharSequence text) {
            Preference p = new InfoPreference(requireContext());
            p.setPersistent(false);
            p.setSummary(text);
            p.setSelectable(false);
            p.setIconSpaceReserved(false);
            p.getExtras().putBoolean(EXTRA_NOTE, true);
            group.addPreference(p);
            return p;
        }

        // Something to read before acting: always shown in full, in red with a warning sign
        protected Preference warning(PreferenceGroup group, CharSequence text) {
            Preference p = new Preference(requireContext());
            p.setPersistent(false);
            SpannableString s = new SpannableString(text);
            s.setSpan(new ForegroundColorSpan(PlusDialogs.accentText(requireContext(), PlusDialogs.DANGER)),
                    0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            p.setSummary(s);
            Drawable d = ContextCompat.getDrawable(requireContext(), R.drawable.ic_p_warning);
            if (d != null) {
                d = d.mutate();
                d.setTint(symbolColor(requireContext(), PlusDialogs.DANGER));
                p.setIcon(d);
            }
            p.setIconSpaceReserved(d != null);
            p.setSelectable(false);
            p.getExtras().putBoolean(EXTRA_KEEP, true);
            group.addPreference(p);
            return p;
        }

        // A word put before a section's state in "More on this page" (R.string.plus_needs_shizuku)
        protected void tag(PreferenceCategory category, int tagRes) {
            category.getExtras().putInt(EXTRA_TAG, tagRes);
        }

        // A row that opens another page, or one section of it (section 0: the whole page)
        protected Preference link(PreferenceGroup group, int title, int summary, int icon,
                                  Class<? extends Base> page, int section) {
            Preference p = new Preference(requireContext());
            p.setPersistent(false);
            p.setTitle(title);
            if (summary != 0) p.setSummary(summary);
            Drawable d = icon(icon);
            if (d != null) p.setIcon(d);
            p.setIconSpaceReserved(d != null);
            if (icon != 0) p.getExtras().putInt(EXTRA_ICON, icon);
            p.getExtras().putInt(EXTRA_TITLE_RES, title);
            p.setOnPreferenceClickListener(x -> {
                if (getActivity() instanceof SettingsActivity) {
                    openSection((SettingsActivity) getActivity(), page, section);
                }
                return true;
            });
            group.addPreference(p);
            return p;
        }

        // A shorter title where this language has it; the search still finds the row by its old
        // title (rows made from a title id choose as ShortText.pick() does)
        protected Preference retitle(Preference p, int shortTitle) {
            if (shortTitle == 0) return p;
            Context c = requireContext();
            int titleRes = intExtra(p, EXTRA_TITLE_RES);
            boolean useShort = titleRes != 0 ? ShortText.pickRes(c, shortTitle, titleRes) == shortTitle
                    : ShortText.translated(c, shortTitle);
            if (!useShort) return p;
            CharSequence old = p.getTitle();
            p.setTitle(shortTitle);
            if (old != null && !TextUtils.equals(old, p.getTitle())) {
                p.getExtras().putCharSequence(EXTRA_SEARCH_TITLE, old);
            }
            return p;
        }

        // The full explanation of a row: long press, and the section's (i)
        protected Preference details(Preference p, CharSequence text) {
            if (text == null) p.getExtras().remove(SettingsStyle.EXTRA_DETAILS);
            else p.getExtras().putCharSequence(SettingsStyle.EXTRA_DETAILS, text);
            return p;
        }

        protected Preference details(Preference p, int text) {
            return details(p, text == 0 ? null : getText(text));
        }

        // A state symbol instead of a typed check mark or warning sign: done (a green check),
        // needs a fix (an amber warning), good to know (an (i)), not done yet (an empty circle,
        // like an empty box on a list). The summary must also say the state in words, for screen
        // readers.
        static final int MARK_OK = 1, MARK_WARN = 2, MARK_INFO = 3, MARK_OFF = 4;

        protected Preference mark(Preference p, int state) {
            Context c = requireContext();
            int icon, color;
            switch (state) {
                case MARK_OK:
                    icon = R.drawable.ic_p_check;
                    color = symbolColor(c, R.color.cat_health);
                    break;
                case MARK_WARN:
                    icon = R.drawable.ic_p_warning;
                    color = symbolColor(c, R.color.cat_notifications);
                    break;
                case MARK_INFO:
                    icon = R.drawable.ic_p_about;
                    color = symbolColor(c, R.color.cat_help);
                    break;
                default:
                    icon = R.drawable.ic_p_circle;
                    color = ContextCompat.getColor(c, R.color.colorTextSecondary);
                    break;
            }
            Drawable d = ContextCompat.getDrawable(c, icon);
            if (d != null) {
                d = d.mutate();
                d.setTint(color);
                p.setIcon(d);
            }
            p.setIconSpaceReserved(true);
            return p;
        }

        // ---- going to one section ----

        // This page again, showing only that section (with the same arguments)
        protected void openSection(int section) {
            if (!(getActivity() instanceof SettingsActivity)) return;
            Base page = create(getClass());
            if (page == null) return;
            Bundle args = getArguments() != null ? new Bundle(getArguments()) : new Bundle();
            args.remove(SearchPage.ARG_HIGHLIGHT);
            args.remove(SearchPage.ARG_HIGHLIGHT_SECTION);
            page.setArguments(args);
            openSection(page, section);
        }

        // The same with a copy of this page made by the page itself (arguments of its own, such
        // as a search or a filter). Coming back rebuilds this page: see onBackFromSection().
        protected void openSection(Base page, int section) {
            if (!(getActivity() instanceof SettingsActivity) || page == null) return;
            mSectionAway = true;
            ((SettingsActivity) getActivity()).openPage(only(page, section));
        }

        // Another page, or one section of it (section 0: the whole page)
        static void openSection(SettingsActivity activity, Class<? extends Base> page, int section) {
            Base f = create(page);
            if (f == null) return;
            activity.openPage(section != 0 ? only(f, section) : f);
        }

        // Puts ARG_ONLY in the page's arguments
        static <T extends Base> T only(T page, int section) {
            Bundle args = page.getArguments() != null ? page.getArguments() : new Bundle();
            args.putInt(ARG_ONLY, section);
            page.setArguments(args);
            return page;
        }

        private static Base create(Class<? extends Base> page) {
            try {
                // Pages have a public no-argument constructor (kept by proguard-rules.pro)
                return page.getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException | RuntimeException e) {
                DebugLog.e("Could not open " + page.getName(), e);
                return null;
            }
        }

        // For the search: when p sits in a folded section, switch this screen to that section.
        // True when it did (the row appears once the list has caught up).
        boolean reveal(Preference p) {
            PreferenceScreen screen = getPreferenceScreen();
            if (p == null || screen == null || flag(p, EXTRA_NOTE)) return false;
            if (mHero == null && openSections() == null && mOnly == 0) return false;
            Preference top = p;
            PreferenceGroup parent = p.getParent();
            while (parent != null && parent != screen) {
                top = parent;
                parent = parent.getParent();
            }
            if (parent == null || top.isVisible() || !flag(top, EXTRA_ARRANGED)) return false;
            int id = top instanceof PreferenceCategory ? sectionId(top) : 0;
            if (id != 0) {
                mOnly = id;
            } else if (mOnly != 0) {
                mOnly = 0;
            } else {
                return false;
            }
            arrange();
            if (isAdded()) requireActivity().setTitle(screenTitle());
            return true;
        }

        // Pages call this after a background load added or changed rows: the states in "More on
        // this page" are worked out again, and sections that were empty appear
        protected void rearrange() {
            if (isAdded()) arrange();
        }

        // Forget the arrangement of the rows that were just removed (rebuildInPlace())
        void resetArrangement() {
            mHero = null;
            mIndex = null;
            mIndexRows.clear();
        }

        // Build the page again after a change, for every page the same way. The rows are rebuilt
        // inside the screen the list already shows (a new screen would give the list a new
        // adapter), and the list keeps its place: the row at the top of the list before is at
        // the top again, even when rows above it came or went, or when the page fills in its
        // rows in the background (rearrange()). The page stays as it was arranged: on the same
        // single section, folded or showing everything.
        protected final void rebuildInPlace() {
            if (!isAdded()) return;
            PreferenceScreen screen = getPreferenceScreen();
            if (screen == null) {
                screen = getPreferenceManager().createPreferenceScreen(requireContext());
                setPreferenceScreen(screen);
            } else {
                rememberPlace();
                screen.removeAll();
            }
            resetArrangement();
            build(screen);
            arrange();
        }

        // ---- keeping the list's place across a rebuild ----

        // Which row was at the top of the list, and how far it was scrolled past the top edge
        private static final class Place {
            final String row;       // identity() of the row, or null
            final int position;     // its position in the list
            final int offset;       // its top edge, from the list's top edge (0 or less)
            final long until;       // uptime after which the place is forgotten

            Place(String row, int position, int offset, long until) {
                this.row = row;
                this.position = position;
                this.offset = offset;
                this.until = until;
            }
        }

        // Rows a page loads in the background arrive within this time
        private static final long PLACE_KEPT_MS = 5000;
        private Place mPlace = null;

        // A row's identity across a rebuild: its key, else its title's id, else its section,
        // else its title. null for a row without any (the hero).
        private static String identity(Preference p) {
            if (!TextUtils.isEmpty(p.getKey())) return "k:" + p.getKey();
            int title = intExtra(p, EXTRA_TITLE_RES);
            if (title != 0) return "t:" + title;
            int section = sectionId(p);
            if (section != 0) return "s:" + section;
            return TextUtils.isEmpty(p.getTitle()) ? null : "x:" + p.getTitle();
        }

        // Before the rows are removed: remember the row at the top of the list
        private void rememberPlace() {
            // A place not restored yet (the list may be at the top meanwhile) is the right one
            if (mPlace != null && SystemClock.uptimeMillis() < mPlace.until) return;
            mPlace = null;
            RecyclerView list = getView() != null ? getListView() : null;
            if (list == null || !(list.getLayoutManager() instanceof LinearLayoutManager)) {
                return;
            }
            LinearLayoutManager lm =
                    (LinearLayoutManager) list.getLayoutManager();
            int first = lm.findFirstVisibleItemPosition();
            View view = first == RecyclerView.NO_POSITION ? null : lm.findViewByPosition(first);
            if (view == null) return;
            int offset = lm.getDecoratedTop(view)
                    - ((RecyclerView.LayoutParams) view.getLayoutParams()).topMargin
                    - list.getPaddingTop();
            // At the very top: the rebuilt page starts there anyway
            if (first == 0 && offset >= 0) return;
            Preference row = rowAt(list, getPreferenceScreen(), first);
            mPlace = new Place(row == null ? null : identity(row), first, offset,
                    SystemClock.uptimeMillis() + PLACE_KEPT_MS);
        }

        // Once the list has taken the new rows (its adapter catches up with a post of its own,
        // queued before this one): scroll back to the remembered row
        private void restorePlaceSoon() {
            if (mPlace == null || getView() == null) return;
            getListView().post(this::restorePlace);
        }

        private void restorePlace() {
            Place place = mPlace;
            if (place == null || !isAdded() || getView() == null) return;
            if (SystemClock.uptimeMillis() > place.until) {
                mPlace = null;
                return;
            }
            RecyclerView list = getListView();
            if (list == null || list.getAdapter() == null
                    || !(list.getLayoutManager() instanceof LinearLayoutManager)) {
                return;
            }
            LinearLayoutManager lm =
                    (LinearLayoutManager) list.getLayoutManager();
            int found = place.row == null ? RecyclerView.NO_POSITION
                    : findRow(list, getPreferenceScreen(), place.row, place.position);
            if (found != RecyclerView.NO_POSITION) {
                lm.scrollToPositionWithOffset(found, place.offset);
                mPlace = null;
                return;
            }
            // Not there (yet): stay at the same position for now; rows loaded in the background
            // call rearrange(), which looks for the row again
            if (list.getAdapter().getItemCount() > place.position) {
                lm.scrollToPositionWithOffset(place.position, place.offset);
            }
        }

        // The user touches the list (to scroll, or to tap a row that opens a section): whatever
        // the list showed before a rebuild no longer matters. A tap that changes something and
        // rebuilds the page remembers the place again after this.
        private void forgetPlaceOnTouch(RecyclerView list) {
            list.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
                @Override
                public boolean onInterceptTouchEvent(@NonNull RecyclerView rv, @NonNull android.view.MotionEvent e) {
                    if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) mPlace = null;
                    return false;
                }
            });
        }

        private static int adapterPosition(RecyclerView list, Preference p) {
            return list.getAdapter() instanceof PreferenceGroup.PreferencePositionCallback
                    ? ((PreferenceGroup.PreferencePositionCallback) list.getAdapter()).getPreferenceAdapterPosition(p)
                    : RecyclerView.NO_POSITION;
        }

        // The row shown at this position of the list
        private static Preference rowAt(RecyclerView list, PreferenceGroup group, int position) {
            if (group == null) return null;
            for (int i = 0; i < group.getPreferenceCount(); i++) {
                Preference p = group.getPreference(i);
                if (adapterPosition(list, p) == position) return p;
                if (p instanceof PreferenceGroup) {
                    Preference inner = rowAt(list, (PreferenceGroup) p, position);
                    if (inner != null) return inner;
                }
            }
            return null;
        }

        // The position of the row with this identity (the one nearest to near, if several), or
        // NO_POSITION
        private static int findRow(RecyclerView list, PreferenceGroup group, String row, int near) {
            int best = RecyclerView.NO_POSITION;
            if (group == null) return best;
            for (int i = 0; i < group.getPreferenceCount(); i++) {
                Preference p = group.getPreference(i);
                if (row.equals(identity(p))) {
                    int pos = adapterPosition(list, p);
                    if (pos != RecyclerView.NO_POSITION
                            && (best == RecyclerView.NO_POSITION
                            || Math.abs(pos - near) < Math.abs(best - near))) {
                        best = pos;
                    }
                }
                if (p instanceof PreferenceGroup) {
                    int inner = findRow(list, (PreferenceGroup) p, row, near);
                    if (inner != RecyclerView.NO_POSITION
                            && (best == RecyclerView.NO_POSITION
                            || Math.abs(inner - near) < Math.abs(best - near))) {
                        best = inner;
                    }
                }
            }
            return best;
        }

        // ---- arrange(): fold the page (spec 2.3). It only shows and hides rows and fills the
        // "More on this page" list: it never changes a value, removes a row or runs a command.

        static boolean flag(Preference p, String key) {
            Bundle e = p.peekExtras();
            return e != null && e.getBoolean(key, false);
        }

        static int intExtra(Preference p, String key) {
            Bundle e = p.peekExtras();
            return e != null ? e.getInt(key, 0) : 0;
        }

        static int sectionId(Preference p) {
            return p instanceof PreferenceCategory ? intExtra(p, EXTRA_SECTION) : 0;
        }

        // Shows what arrange() hid, or hides (and remembers it did)
        private static void show(Preference p, boolean visible) {
            if (visible) {
                Bundle e = p.peekExtras();
                if (e != null && e.getBoolean(EXTRA_ARRANGED, false)) {
                    e.remove(EXTRA_ARRANGED);
                    p.setVisible(true);
                }
            } else if (p.isVisible()) {
                p.getExtras().putBoolean(EXTRA_ARRANGED, true);
                p.setVisible(false);
            }
        }

        static PreferenceCategory findSection(PreferenceGroup group, int id) {
            for (int i = 0; i < group.getPreferenceCount(); i++) {
                Preference p = group.getPreference(i);
                if (sectionId(p) == id) return (PreferenceCategory) p;
                if (p instanceof PreferenceCategory) {
                    PreferenceCategory inner = findSection((PreferenceGroup) p, id);
                    if (inner != null) return inner;
                }
            }
            return null;
        }

        private static boolean contains(PreferenceGroup group, Preference target) {
            for (Preference p = target.getParent(); p != null; p = p.getParent()) if (p == group) return true;
            return false;
        }

        private static boolean isNote(Preference p) {
            return flag(p, EXTRA_NOTE);
        }

        // The rows of a section that are on screen (explanations kept off the page do not count)
        private static List<Preference> visibleRows(PreferenceGroup c) {
            List<Preference> rows = new ArrayList<>();
            for (int i = 0; i < c.getPreferenceCount(); i++) {
                Preference p = c.getPreference(i);
                if (p.isVisible() && !isNote(p)) rows.add(p);
            }
            return rows;
        }

        // Whether p is the only row of the group on screen
        private static boolean onlyRow(PreferenceGroup group, Preference p) {
            for (int i = 0; i < group.getPreferenceCount(); i++) {
                Preference q = group.getPreference(i);
                if (q != p && q.isVisible() && !isNote(q)) return false;
            }
            return true;
        }

        private static boolean hasNote(PreferenceGroup c) {
            for (int i = 0; i < c.getPreferenceCount(); i++) {
                Preference p = c.getPreference(i);
                if (isNote(p) && !p.isVisible() && !TextUtils.isEmpty(p.getSummary())) return true;
                if (p instanceof PreferenceCategory && hasNote((PreferenceGroup) p)) return true;
            }
            return false;
        }

        private static boolean hasDetails(PreferenceGroup c) {
            for (Preference p : visibleRows(c)) {
                Bundle e = p.peekExtras();
                if (e != null && !TextUtils.isEmpty(e.getCharSequence(SettingsStyle.EXTRA_DETAILS))) return true;
            }
            return false;
        }

        private static CharSequence firstLine(CharSequence s) {
            if (s == null) return null;
            int nl = TextUtils.indexOf(s, '\n');
            return nl < 0 ? s : s.subSequence(0, nl);
        }

        private static boolean listed(int[] ids, int id) {
            if (ids == null) return false;
            for (int i : ids) if (i == id) return true;
            return false;
        }

        final void arrange() {
            arrangeRows();
            // After a rebuild (rebuildInPlace) or rows loaded in the background: back to the
            // row the list showed before
            restorePlaceSoon();
        }

        private void arrangeRows() {
            PreferenceScreen screen = getPreferenceScreen();
            if (screen == null || getContext() == null) return;
            // Left over from an earlier build of the rows
            if (mHero != null && mHero.getParent() != screen) mHero = null;
            int[] open = openSections();
            if (mHero == null && open == null && mOnly == 0) return; // not converted: page unchanged
            if (screen != mArrangedFor || mIndex != null && mIndex.getParent() != screen) {
                mIndex = null;
                mIndexRows.clear();
                mArrangedFor = screen;
            }

            // 1. Explanations: kept off the page where an (i) or Learn more can show them
            List<CharSequence> screenNotes = new ArrayList<>();
            notes(screen, screen, screenNotes, 0);
            if (mHero != null) mHero.notes(screenNotes);
            // Text lines up: in a card where rows have symbols, rows without one keep the space
            alignIcons(screen, 0);

            // 2. Fold or not
            boolean fold = open != null && !mShowEverything
                    && LocalStorageManager.getInstance().getBoolean(PREF_FOLD, true);

            // 3. Which rows of the screen are shown
            PreferenceCategory only = mOnly != 0 ? findSection(screen, mOnly) : null;
            mOnlyShown = only != null;
            for (int i = 0; i < screen.getPreferenceCount(); i++) {
                Preference p = screen.getPreference(i);
                if (p == mIndex) continue;
                int id = sectionId(p);
                if (only != null) {
                    // A single-section screen: the needs rows, and that section
                    show(p, flag(p, EXTRA_NEEDS) || p == only
                            || p instanceof PreferenceGroup && contains((PreferenceGroup) p, only));
                } else if (fold && id != 0) {
                    PreferenceCategory c = (PreferenceCategory) p;
                    // A section hidden by arrange() still has its rows' own visibility
                    if (visibleRows(c).isEmpty()) {
                        show(c, false);
                        dropIndexRow(id);
                    } else if (listed(open, id)) {
                        show(c, true);
                        dropIndexRow(id);
                    } else {
                        show(c, false);
                        indexRow(c, id);
                    }
                } else {
                    show(p, true);
                    if (id != 0) dropIndexRow(id);
                }
            }
            if (mIndex != null) {
                boolean any = false;
                for (Preference row : mIndexRows.values()) any |= row.getParent() == mIndex;
                mIndex.setVisible(fold && only == null && any);
            }
            if (mOnly != 0 && isResumed()) requireActivity().setTitle(screenTitle());
        }

        private void notes(PreferenceGroup group, PreferenceScreen screen, List<CharSequence> screenNotes, int depth) {
            // Only where something can show them: the hero's Learn more, or a section's (i)
            boolean reachable = group == screen ? mHero != null : group instanceof InfoCategory;
            for (int i = 0; i < group.getPreferenceCount(); i++) {
                Preference p = group.getPreference(i);
                if (p == mHero || p == mIndex) continue;
                if (p instanceof PreferenceGroup) {
                    // Sections, and sections inside a section
                    if (p instanceof PreferenceCategory && depth < 2) {
                        notes((PreferenceGroup) p, screen, screenNotes, depth + 1);
                    }
                    continue;
                }
                CharSequence summary = p.getSummary();
                // A long paragraph nobody turned into a note or marked to keep. Not the only row
                // of a section ("Nothing here yet, because…"): the section would be left empty.
                if (reachable && !isNote(p) && !flag(p, EXTRA_KEEP) && TextUtils.isEmpty(p.getTitle())
                        && !p.isSelectable() && summary != null && summary.length() > 140
                        && (group == screen || !onlyRow(group, p))) {
                    p.getExtras().putBoolean(EXTRA_NOTE, true);
                }
                if (isNote(p) && reachable) {
                    if (p.isVisible()) p.setVisible(false);
                    if (group == screen && !TextUtils.isEmpty(summary)) screenNotes.add(summary);
                }
            }
            if (group instanceof InfoCategory) {
                InfoCategory c = (InfoCategory) group;
                c.setInfo(hasNote(c) || hasDetails(c), () -> showSectionInfo(c));
            }
        }

        // Rows of one section share a card: when any of them shows a symbol, the others keep the
        // symbol's space, so their text starts at the same place (and does not jump to the
        // card's edge). Sections inside a section are done the same way.
        private void alignIcons(PreferenceGroup group, int depth) {
            boolean any = false;
            for (int i = 0; i < group.getPreferenceCount(); i++) {
                Preference p = group.getPreference(i);
                if (p instanceof PreferenceGroup || p == mHero) continue;
                if (p.isVisible() && !isNote(p) && p.getIcon() != null) {
                    any = true;
                    break;
                }
            }
            for (int i = 0; i < group.getPreferenceCount(); i++) {
                Preference p = group.getPreference(i);
                if (p == mHero || p == mIndex || p instanceof ArtPreference) continue;
                if (p instanceof PreferenceCategory) {
                    if (depth < 2) alignIcons((PreferenceGroup) p, depth + 1);
                } else if (any && !(p instanceof PreferenceGroup) && p.getIcon() == null
                        && !p.isIconSpaceReserved()) {
                    p.setIconSpaceReserved(true);
                }
            }
        }

        private PreferenceCategory index() {
            if (mIndex == null) {
                Context c = requireContext();
                mIndex = new PreferenceCategory(c);
                mIndex.setTitle(R.string.plus_more_here);
                mIndex.setIconSpaceReserved(false);
                mIndex.setOrder(Integer.MAX_VALUE - 1);
                Preference all = new Preference(c);
                all.setPersistent(false);
                all.setTitle(R.string.plus_show_everything);
                all.setIcon(SettingsStyle.tile(c, R.drawable.ic_p_list, pageColor()));
                // Last. Not Integer.MAX_VALUE: that is Preference.DEFAULT_ORDER, which the list
                // replaces with "next in line" (0 here), putting the row first.
                all.setOrder(Integer.MAX_VALUE - 1);
                all.setOnPreferenceClickListener(x -> {
                    mShowEverything = true;
                    arrange();
                    return true;
                });
                getPreferenceScreen().addPreference(mIndex);
                mIndex.addPreference(all);
            }
            return mIndex;
        }

        private void dropIndexRow(int id) {
            Preference row = mIndexRows.remove(id);
            if (row != null && mIndex != null) mIndex.removePreference(row);
        }

        // 4. The row of a folded section under "More on this page"
        private void indexRow(PreferenceCategory c, int id) {
            Context ctx = requireContext();
            Preference row = mIndexRows.get(id);
            if (row == null) {
                row = new Preference(ctx);
                row.setPersistent(false);
                row.setOrder(c.getOrder());
                row.getExtras().putInt(EXTRA_INDEX, id);
                mIndexRows.put(id, row);
                index().addPreference(row);
            }
            if (!TextUtils.equals(row.getTitle(), c.getTitle())) row.setTitle(c.getTitle());
            List<Preference> rows = visibleRows(c);
            int icon = sectionIcon(c, rows);
            if (intExtra(row, EXTRA_ICON) != icon) {
                row.getExtras().putInt(EXTRA_ICON, icon);
                row.setIcon(SettingsStyle.tile(ctx, icon, pageColor()));
            }
            CharSequence status = status(c, id, rows);
            if (!TextUtils.equals(row.getSummary(), status)) row.setSummary(status);
            // A section with a single row that does something: the index row does it directly
            final Preference single = rows.size() == 1 && rows.get(0).getOnPreferenceClickListener() != null
                    && !hasNote(c) ? rows.get(0) : null;
            row.setOnPreferenceClickListener(x -> {
                if (single != null && single.getOnPreferenceClickListener() != null) {
                    return single.getOnPreferenceClickListener().onPreferenceClick(single);
                }
                openSection(id);
                return true;
            });
        }

        // The symbol of a section: its own, else its first row's, else the page's
        private int sectionIcon(PreferenceCategory c, List<Preference> rows) {
            int icon = intExtra(c, EXTRA_ICON);
            if (icon == 0 && !rows.isEmpty()) icon = intExtra(rows.get(0), EXTRA_ICON);
            return icon != 0 ? icon : pageIcon();
        }

        // 5. The state of a folded section, in a few words
        private CharSequence status(PreferenceCategory c, int id, List<Preference> rows) {
            CharSequence s = sectionStatus(id, c);
            if (s == null) s = autoStatus(rows);
            s = dropFullStop(s);
            int tag = intExtra(c, EXTRA_TAG);
            if (tag != 0) s = TextUtils.isEmpty(s) ? getString(tag) : TextUtils.concat(getString(tag), " · ", s);
            return s;
        }

        // A state of one sentence reads as a label: without its full stop. Text of several
        // sentences, and "…", stay as they are.
        static CharSequence dropFullStop(CharSequence s) {
            if (s == null) return null;
            int n = s.length();
            if (n < 2 || !isFullStop(s.charAt(n - 1)) || isFullStop(s.charAt(n - 2))) return s;
            for (int i = 0; i < n - 1; i++) {
                char ch = s.charAt(i);
                if (ch == '\n' || ch == '。' || ch == '!' || ch == '?' || ch == '؟'
                        || ch == '.' && Character.isWhitespace(s.charAt(i + 1))) {
                    return s;
                }
            }
            return s.subSequence(0, n - 1);
        }

        private static boolean isFullStop(char ch) {
            return ch == '.' || ch == '。';
        }

        private CharSequence autoStatus(List<Preference> rows) {
            if (rows.isEmpty()) return null;
            boolean anyEnabled = false;
            for (Preference p : rows) anyEnabled |= p.isEnabled();
            if (!anyEnabled) {
                CharSequence s = rows.get(0).getSummary();
                return TextUtils.isEmpty(s) ? getString(R.string.plus_not_on_phone) : firstLine(s);
            }
            int n = 0, k = 0;
            for (Preference p : rows) {
                if (p instanceof TwoStatePreference) {
                    n++;
                    if (((TwoStatePreference) p).isChecked()) k++;
                }
            }
            if (n == 1) return getString(k == 1 ? R.string.plus_on : R.string.plus_off);
            if (n > 1) return k == 0 ? getString(R.string.plus_off) : getString(R.string.plus_n_of_m_on, k, n);
            for (Preference p : rows) {
                if (TextUtils.isEmpty(p.getTitle())) continue;
                return TextUtils.isEmpty(p.getSummary()) ? p.getTitle() : firstLine(p.getSummary());
            }
            return null;
        }

        // The (i) of a section: its explanations, then the full text of each row that shows a
        // shorter one
        void showSectionInfo(PreferenceCategory c) {
            if (!isAdded()) return;
            SpannableStringBuilder body = new SpannableStringBuilder();
            addNotes(body, c);
            for (Preference p : visibleRows(c)) {
                Bundle e = p.peekExtras();
                CharSequence details = e != null ? e.getCharSequence(SettingsStyle.EXTRA_DETAILS) : null;
                if (TextUtils.isEmpty(details)) continue;
                if (body.length() > 0) body.append("\n\n");
                if (!TextUtils.isEmpty(p.getTitle())) {
                    int start = body.length();
                    body.append(p.getTitle());
                    body.setSpan(new StyleSpan(Typeface.BOLD), start, body.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    body.append("\n");
                }
                body.append(details);
            }
            if (body.length() == 0) return;
            int icon = sectionIcon(c, visibleRows(c));
            PlusDialogs.scrollCard(requireContext(), icon, pageColor(),
                    getString(R.string.plus_about_section, c.getTitle()), body)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }

        private static void addNotes(SpannableStringBuilder body, PreferenceGroup g) {
            for (int i = 0; i < g.getPreferenceCount(); i++) {
                Preference p = g.getPreference(i);
                if (isNote(p) && !p.isVisible() && !TextUtils.isEmpty(p.getSummary())) {
                    if (body.length() > 0) body.append("\n\n");
                    body.append(p.getSummary());
                } else if (p instanceof PreferenceCategory) {
                    addNotes(body, (PreferenceGroup) p);
                }
            }
        }

        // "Automate this page": the page's commands, copied with a tap
        void showCommands() {
            Cmd[] commands = commands();
            if (commands == null || !isAdded()) return;
            Context c = requireContext();
            CharSequence[] labels = new CharSequence[commands.length];
            int[] icons = new int[commands.length];
            int secondary = ContextCompat.getColor(c, R.color.colorTextSecondary);
            for (int i = 0; i < commands.length; i++) {
                SpannableStringBuilder b = new SpannableStringBuilder(commands[i].command);
                b.setSpan(new TypefaceSpan("monospace"), 0, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (commands[i].label != 0) {
                    b.append("\n");
                    int start = b.length();
                    b.append(getText(commands[i].label));
                    b.setSpan(new RelativeSizeSpan(0.87f), start, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    b.setSpan(new ForegroundColorSpan(secondary), start, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                labels[i] = b;
                icons[i] = R.drawable.ic_p_copy;
            }
            PlusDialogs.actions(c, R.drawable.ic_p_code, pageColor(), getString(R.string.plus_automate),
                    getString(R.string.plus_automate_intro), labels, icons, -1,
                    which -> copy(commands[which].command), getString(R.string.plus_automate_recipes), () -> {
                        if (getActivity() instanceof SettingsActivity) {
                            openSection((SettingsActivity) getActivity(), HelpPage.class, R.string.help_recipes);
                        }
                    });
        }

        private void copy(String text) {
            Context c = getContext();
            if (c == null) return;
            ClipboardManager clipboard = c.getSystemService(ClipboardManager.class);
            if (clipboard == null) return;
            clipboard.setPrimaryClip(ClipData.newPlainText(text, text));
            // Android 13 and later confirm a copy themselves
            if (android.os.Build.VERSION.SDK_INT < 33) {
                Toast.makeText(c, R.string.plus_copied, Toast.LENGTH_SHORT).show();
            }
        }
    }

    // A symbol in the page's colour for a row made without one (addPolicy, addAction, a switch
    // made by hand); a section uses its first row's symbol under "More on this page"
    static <T extends Preference> T withIcon(Base page, T p, int icon) {
        Drawable d = page.icon(icon);
        if (d != null) p.setIcon(d);
        p.setIconSpaceReserved(d != null);
        if (icon != 0) p.getExtras().putInt(Base.EXTRA_ICON, icon);
        return p;
    }

    // ------------------------------------------------------------------------------------------
    public static class SharingFragment extends Base {
        private void addSyncSwitch(PreferenceCategory category, final String arg, boolean checked,
                                   int title, int summary, int summaryShort, int icon, final boolean needsAllFiles) {
            CheckBoxPreference pref = new CheckBoxPreference(requireContext());
            pref.setPersistent(false);
            pref.setTitle(title);
            pref.getExtras().putInt(EXTRA_TITLE_RES, title);
            summary(pref, summary, summaryShort);
            withIcon(this, pref, icon);
            pref.setChecked(checked);
            pref.setOnPreferenceChangeListener((p, value) -> {
                Bundle args = new Bundle();
                args.putBoolean(arg, (boolean) value);
                if (!succeeded(call(ServiceCommands.SET_SYNC_OPTIONS, args, true))) return false;
                if ((boolean) value && needsAllFiles) {
                    // Android only lets an app delete other apps' pictures with this access
                    new AlertDialog.Builder(requireContext())
                            .setMessage(R.string.sync_delete_needs_access)
                            .setPositiveButton(R.string.sync_delete_open_settings,
                                    (dialog, which) -> openWorkSettings("all_files"))
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                }
                return true;
            });
            category.addPreference(pref);
        }

        // One switch for both profiles: this side is changed directly, the work side by command
        private void addEntrySwitch(PreferenceCategory category, final String pref, final String arg,
                                    boolean defaultValue, int title, int summary, int summaryShort, int icon) {
            CheckBoxPreference entry = new CheckBoxPreference(requireContext());
            entry.setPersistent(false);
            entry.setTitle(title);
            entry.getExtras().putInt(EXTRA_TITLE_RES, title);
            summary(entry, summary, summaryShort);
            withIcon(this, entry, icon);
            entry.setChecked(net.typeblog.shelter.util.LocalStorageManager.getInstance().getBoolean(pref, defaultValue));
            entry.setOnPreferenceChangeListener((p, value) -> {
                Bundle args = new Bundle();
                args.putBoolean(arg, (boolean) value);
                if (!succeeded(call(ServiceCommands.SET_TRANSFER_ENTRIES, args, true))) return false;
                net.typeblog.shelter.util.LocalStorageManager.getInstance().setBoolean(pref, (boolean) value);
                Utility.applyTransferEntries(requireContext());
                return true;
            });
            category.addPreference(entry);
        }

        @Override
        protected int getTitle() {
            return R.string.settings_page_sharing;
        }

        @Override
        protected int pageColor() {
            return R.color.cat_files;
        }

        @Override
        protected int pageIcon() {
            return R.drawable.ic_p_sharing;
        }

        // The share menus and the clipboard are what people come for; the rest is listed under
        // "More on this page"
        @Override
        protected int[] openSections() {
            return new int[]{R.string.category_share_menu, R.string.category_clipboard};
        }

        @Override
        protected void build(PreferenceScreen screen) {
            hero(screen, R.string.sharing_lead, 0);

            // ---- what the screenshot sync also carries ----
            Bundle sync = call(ServiceCommands.GET_SYNC_OPTIONS, null, false);
            if (succeeded(sync)) {
                PreferenceCategory syncCategory = addCategory(screen, R.string.category_sync);
                addSyncSwitch(syncCategory, "recordings", sync.getBoolean("recordings"),
                        R.string.sync_recordings, R.string.sync_recordings_desc, R.string.sync_recordings_desc_short,
                        R.drawable.ic_p_screenshot, false);
                final String[] available = sync.getStringArray("available") == null
                        ? new String[0] : sync.getStringArray("available");
                final java.util.ArrayList<String> chosen = new java.util.ArrayList<>();
                if (sync.getStringArray("folders") != null) {
                    chosen.addAll(java.util.Arrays.asList(sync.getStringArray("folders")));
                }
                final Preference[] folders = new Preference[1];
                folders[0] = addAction(syncCategory, R.string.sync_folders, 0, () -> {
                    // Offer what exists now, plus anything chosen earlier that is empty at the moment
                    final java.util.ArrayList<String> items = new java.util.ArrayList<>(java.util.Arrays.asList(available));
                    for (String folder : chosen) if (!items.contains(folder)) items.add(folder);
                    if (items.isEmpty()) {
                        toast(getString(R.string.sync_folders_none));
                        return;
                    }
                    final boolean[] checked = new boolean[items.size()];
                    for (int i = 0; i < checked.length; i++) checked[i] = chosen.contains(items.get(i));
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.sync_folders)
                            .setMultiChoiceItems(items.toArray(new String[0]), checked,
                                    (dialog, which, isChecked) -> checked[which] = isChecked)
                            .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                                java.util.ArrayList<String> selection = new java.util.ArrayList<>();
                                for (int i = 0; i < checked.length; i++) if (checked[i]) selection.add(items.get(i));
                                Bundle args = new Bundle();
                                args.putStringArray("folders", selection.toArray(new String[0]));
                                if (succeeded(call(ServiceCommands.SET_SYNC_OPTIONS, args, true))) {
                                    chosen.clear();
                                    chosen.addAll(selection);
                                    folders[0].setSummary(chosen.isEmpty() ? getString(R.string.sync_folders_desc)
                                            : ShortText.join(requireContext(), chosen));
                                }
                            })
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                });
                folders[0].setSummary(chosen.isEmpty() ? getString(R.string.sync_folders_desc)
                        : ShortText.join(requireContext(), chosen));
                withIcon(this, folders[0], R.drawable.ic_p_folder_shared);
                addSyncSwitch(syncCategory, "delete", sync.getBoolean("delete"),
                        R.string.sync_delete, R.string.sync_delete_desc, 0, R.drawable.ic_p_delete,
                        !sync.getBoolean("allFiles"));

                // ---- the other direction ----
                PreferenceCategory toWork = addCategory(screen, R.string.category_sync_to_work);
                mToWorkPref = withIcon(this, addAction(toWork, R.string.sync_to_work_folders, 0, this::chooseFoldersToWork),
                        R.drawable.ic_p_folder_shared);
                updateToWorkSummary();
                withIcon(this, addAction(toWork, R.string.copy_folder, R.string.copy_folder_desc,
                        R.string.copy_folder_desc_short, () -> {
                            try {
                                expectReturn();
                                mPickFolder.launch(null);
                            } catch (RuntimeException e) {
                                toast(getString(R.string.settings_screen_unavailable));
                            }
                        }), R.drawable.ic_p_files);
            }

            // ---- Shelter's own entries in share menus ----
            PreferenceCategory entries = addCategory(screen, R.string.category_transfer);
            addEntrySwitch(entries, Utility.PREF_SHARE_ENTRY, "share", true, R.string.transfer_share_entry,
                    R.string.transfer_share_entry_desc, R.string.transfer_share_entry_desc_short, R.drawable.ic_p_sharing);
            addEntrySwitch(entries, Utility.PREF_LINK_ENTRY, "links", false, R.string.transfer_link_entry,
                    R.string.transfer_link_entry_desc, R.string.transfer_link_entry_desc_short, R.drawable.ic_p_link);

            PreferenceCategory clipboard = addCategory(screen, R.string.category_clipboard);
            withIcon(this, addPolicy(clipboard, ProfilePolicies.BLOCK_CLIPBOARD_OUT, R.string.policy_block_clipboard_out,
                    R.string.policy_block_clipboard_out_desc, R.string.policy_block_clipboard_out_desc_short), R.drawable.ic_p_copy);

            // ---- Samsung Keyboard: its clipboard lists of the two profiles ----
            // Only where that keyboard's port is installed: the row is of no use to anyone
            // else, and a Samsung phone's own keyboard is left alone. The switch shows what
            // Android says now (also in onResume()), never a saved value.
            net.typeblog.shelter.plus.FeatKeyboard.State keyboard =
                    net.typeblog.shelter.plus.FeatKeyboard.read(requireContext());
            mKeyboardPref = null;
            if (keyboard.offered()) {
                mKeyboardPref = new CheckBoxPreference(requireContext());
                mKeyboardPref.setPersistent(false);
                mKeyboardPref.setTitle(R.string.kbclip);
                // (For the settings search; showKeyboard() sets what the row shows)
                mKeyboardPref.setSummary(R.string.kbclip_desc);
                mKeyboardPref.getExtras().putInt(EXTRA_TITLE_RES, R.string.kbclip);
                withIcon(this, mKeyboardPref, R.drawable.ic_p_keyboard);
                showKeyboard(keyboard);
                mKeyboardPref.setOnPreferenceChangeListener((p, value) -> {
                    changeKeyboard((boolean) value);
                    // The switch follows what Android says afterwards (showKeyboard())
                    return false;
                });
                clipboard.addPreference(mKeyboardPref);
            }

            PreferenceCategory share = addCategory(screen, R.string.category_share_menu);
            withIcon(this, addPolicy(share, ProfilePolicies.SHARE_WORK_TO_PERSONAL,
                    R.string.policy_share_work_to_personal, R.string.policy_share_work_to_personal_desc), R.drawable.ic_p_sharing);
            withIcon(this, addPolicy(share, ProfilePolicies.SHARE_PERSONAL_TO_WORK, R.string.policy_share_personal_to_work,
                    R.string.policy_share_personal_to_work_desc, R.string.policy_share_personal_to_work_desc_short),
                    R.drawable.ic_p_sharing);

            withIcon(this, addPolicy(share, ProfilePolicies.PICK_WORK_FROM_PERSONAL, R.string.policy_pick_work_from_personal,
                    R.string.policy_pick_work_from_personal_desc, R.string.policy_pick_work_from_personal_desc_short),
                    R.drawable.ic_p_files);

            PreferenceCategory links = addCategory(screen, R.string.category_links);
            withIcon(this, addPolicy(links, ProfilePolicies.LINKS_WORK_TO_PERSONAL_WEB, R.string.policy_links_work_to_personal_web,
                    R.string.policy_links_work_to_personal_web_desc, R.string.policy_links_work_to_personal_web_desc_short),
                    R.drawable.ic_p_link);
            withIcon(this, addPolicy(links, ProfilePolicies.LINKS_WORK_TO_PERSONAL_OTHER,
                    R.string.policy_links_work_to_personal_other, R.string.policy_links_other_desc), R.drawable.ic_p_link);
            withIcon(this, addPolicy(links, ProfilePolicies.LINKS_PERSONAL_TO_WORK_OTHER,
                    R.string.policy_links_personal_to_work_other, R.string.policy_links_other_desc), R.drawable.ic_p_link);

            PreferenceCategory other = addCategory(screen, R.string.category_other_sharing);
            withIcon(this, addPolicy(other, ProfilePolicies.BLOCK_CALLER_ID,
                    R.string.policy_block_caller_id, R.string.policy_block_caller_id_desc), R.drawable.ic_p_contacts);
            withIcon(this, addPolicy(other, ProfilePolicies.ALLOW_BLUETOOTH_SHARING,
                    R.string.policy_allow_bluetooth_sharing, R.string.policy_allow_bluetooth_sharing_desc), R.drawable.ic_p_sharing);
            mListenersPref = withIcon(this, addAction(other, R.string.listeners_title, 0, this::chooseListeners),
                    R.drawable.ic_p_notifications);
            updateListenersSummary();
        }

        // ---- Samsung Keyboard: sync clipboard between profiles (plus/FeatKeyboard) ----
        private CheckBoxPreference mKeyboardPref = null;
        // The row's question or message that is open (a second tap must not open another)
        private android.app.Dialog mKeyboardDialog = null;

        private boolean keyboardAsking() {
            return mKeyboardDialog != null && mKeyboardDialog.isShowing();
        }
        // What a change started here ended with, when it did not end as asked: said by the
        // Sharing page that is in front when it ends, or by the next one that is, within a few
        // minutes (the page may have been left, or rebuilt, meanwhile). Main thread.
        private static String sKeyboardProblem = null;
        // What was asked then (on or off), whether the text is about "Copy apps with Shizuku",
        // and when
        private static boolean sKeyboardProblemOn = false;
        private static boolean sKeyboardProblemClone = false;
        private static long sKeyboardProblemAt = 0;
        // Told when a change has ended, whoever asked for it (this page, an automation app)
        private final Runnable mKeyboardWatcher = () -> {
            if (!isAdded()) return;
            refreshKeyboard();
            showKeyboardProblem();
        };

        @Override
        public void onResume() {
            super.onResume();
            // What Android says now: the permission may have changed while this page was away
            net.typeblog.shelter.plus.FeatKeyboard.watch(mKeyboardWatcher);
            refreshKeyboard();
            showKeyboardProblem();
        }

        @Override
        public void onPause() {
            net.typeblog.shelter.plus.FeatKeyboard.unwatch(mKeyboardWatcher);
            super.onPause();
        }

        // The row as Android has it now. While a change is on its way (started here, or by an
        // automation app) the row waits for it: the watcher comes back here when it has ended.
        private void refreshKeyboard() {
            if (mKeyboardPref == null || !isAdded()) return;
            boolean busy = net.typeblog.shelter.plus.FeatKeyboard.busy();
            mKeyboardPref.setEnabled(!busy);
            if (!busy) showKeyboard(net.typeblog.shelter.plus.FeatKeyboard.read(requireContext()));
        }

        // The switch is on only while the keyboard has the permission in both profiles. What
        // stands out comes first in the row: half on, the keyboard missing in a profile, or a
        // build that cannot sync.
        private void showKeyboard(net.typeblog.shelter.plus.FeatKeyboard.State s) {
            if (mKeyboardPref == null) return;
            mKeyboardPref.setChecked(s.on());
            int status = keyboardStatus(s);
            if (status != 0) {
                mKeyboardPref.setSummary(status);
                mKeyboardPref.getExtras().putCharSequence(SettingsStyle.EXTRA_DETAILS, getText(R.string.kbclip_desc));
            } else {
                mKeyboardPref.getExtras().remove(SettingsStyle.EXTRA_DETAILS);
                summary(mKeyboardPref, R.string.kbclip_desc, R.string.kbclip_desc_short);
            }
        }

        // A permission still held in one profile is said before a keyboard that is missing; a
        // build that cannot sync comes last (with the permission in both profiles or in none:
        // half on, it is said after a tap).
        private static int keyboardStatus(net.typeblog.shelter.plus.FeatKeyboard.State s) {
            if (!s.on()) {
                if (s.personalGranted && !s.workGranted) return R.string.kbclip_personal_only;
                if (s.workGranted && !s.personalGranted) return R.string.kbclip_work_only;
                if (!s.personalInstalled) return R.string.kbclip_not_in_personal;
                if (!s.workInstalled) return R.string.kbclip_not_in_work;
            }
            return s.tooOld() ? R.string.kbclip_old_build : 0;
        }

        // Why the last change did not end as asked, once, to whoever is looking at this page
        private void showKeyboardProblem() {
            if (sKeyboardProblem == null || !isResumed() || mKeyboardPref == null) return;
            if (net.typeblog.shelter.plus.FeatKeyboard.busy()) return;
            String problem = sKeyboardProblem;
            boolean recent = android.os.SystemClock.elapsedRealtime() - sKeyboardProblemAt < 5 * 60_000L;
            sKeyboardProblem = null;
            net.typeblog.shelter.plus.FeatKeyboard.State now =
                    net.typeblog.shelter.plus.FeatKeyboard.read(requireContext());
            // Put right meanwhile (another try, an automation app): nothing left to say
            if (!recent || (sKeyboardProblemOn ? now.on() : !now.any())) return;
            if (sKeyboardProblemClone) {
                keyboardNeedsClone(problem);
            } else {
                keyboardMessage(problem);
            }
        }

        private void changeKeyboard(boolean on) {
            if (!isAdded() || keyboardAsking()) return;
            if (net.typeblog.shelter.plus.FeatKeyboard.busy()) {
                // A change is on its way (an automation app's, for example): the row waits for it
                refreshKeyboard();
                return;
            }
            net.typeblog.shelter.plus.FeatKeyboard.State now =
                    net.typeblog.shelter.plus.FeatKeyboard.read(requireContext());
            showKeyboard(now);
            if (!now.any() || now.on()) {
                runKeyboard(on);
                return;
            }
            // Half on (the keyboard was put in again in one profile, for example): the switch
            // shows off, and only asking tells which way is meant
            int stuck = net.typeblog.shelter.plus.FeatKeyboard.missing(now, false);
            if (stuck != 0) {
                // Neither way is open (all that is left is with a frozen copy): where it is on,
                // and what to do first
                keyboardMessage(getString(keyboardStatus(now)) + "\n\n" + getString(stuck));
                return;
            }
            int missing = net.typeblog.shelter.plus.FeatKeyboard.missing(now, true);
            AlertDialog.Builder ask = new AlertDialog.Builder(requireContext())
                    .setNegativeButton(R.string.kbclip_partial_off, (dialog, which) -> runKeyboard(false))
                    .setNeutralButton(android.R.string.cancel, null);
            if (missing != 0) {
                // It cannot be switched on as things are: where it is on, why not in both, and
                // the one way left
                ask.setMessage(getString(keyboardStatus(now)) + "\n\n" + getString(missing));
            } else {
                ask.setMessage(R.string.kbclip_partial)
                        .setPositiveButton(R.string.kbclip_partial_on, (dialog, which) -> runKeyboard(true));
            }
            mKeyboardDialog = ask.show();
        }

        // Every reason it cannot be done is said in a dialog. (A tap while another change is on
        // its way only greys the row until that one has ended.)
        private void runKeyboard(final boolean on) {
            if (!isAdded()) return;
            if (net.typeblog.shelter.plus.FeatKeyboard.busy()) {
                refreshKeyboard();
                return;
            }
            final net.typeblog.shelter.plus.FeatKeyboard.State now =
                    net.typeblog.shelter.plus.FeatKeyboard.read(requireContext());
            if (on ? now.on() : !now.mayHold()) {
                // As asked already
                showKeyboard(now);
                return;
            }
            int missing = net.typeblog.shelter.plus.FeatKeyboard.missing(now, on);
            if (missing != 0) {
                keyboardMessage(getString(missing));
                return;
            }
            if (!net.typeblog.shelter.util.ShizukuHelper.isAvailable()) {
                keyboardMessage(getString(R.string.appcare_shizuku_not_running));
                return;
            }
            if (!on) {
                // (Taken away also while "Copy apps with Shizuku" is off: the personal
                // profile's needs no way into the work profile, and what is left is said)
                startKeyboard(false);
                return;
            }
            if (!net.typeblog.shelter.util.SettingsManager.getInstance().getShizukuCloneEnabled()) {
                // The work profile keeps the shell out until that setting is on. Not switched
                // on from here: it is the person's choice.
                keyboardNeedsClone(getString(R.string.kbclip_needs_clone, getString(R.string.settings_shizuku_clone)));
                return;
            }
            // Before it is given: said plainly what it is, with the name the installed app
            // gives itself
            CharSequence name = getString(R.string.kbclip_name);
            try {
                android.content.pm.PackageManager pm = requireContext().getPackageManager();
                name = pm.getApplicationLabel(pm.getApplicationInfo(net.typeblog.shelter.plus.FeatKeyboard.PACKAGE, 0));
            } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException e) {
                // The usual name then
            }
            mKeyboardDialog = new AlertDialog.Builder(requireContext())
                    .setMessage(getString(R.string.kbclip_confirm, name))
                    .setPositiveButton(R.string.kbclip_confirm_ok, (dialog, which) -> startKeyboard(true))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        // What was chosen is done, also when another change (an automation app's) started
        // meanwhile: it takes its turn after that one
        private void startKeyboard(final boolean on) {
            if (!isAdded()) return;
            final Context app = requireContext().getApplicationContext();
            net.typeblog.shelter.util.ShizukuHelper.requestPermission((allowed) -> {
                if (!isAdded()) return;
                if (!allowed) {
                    keyboardMessage(getString(R.string.shizuku_permission_denied));
                    return;
                }
                net.typeblog.shelter.plus.FeatKeyboard.State now = net.typeblog.shelter.plus.FeatKeyboard.read(app);
                // Still on while Shizuku asked? (never lifted behind the person's back)
                boolean shellMayReachWork = net.typeblog.shelter.util.SettingsManager.getInstance().getShizukuCloneEnabled();
                if (on && !shellMayReachWork) {
                    keyboardNeedsClone(getString(R.string.kbclip_needs_clone, getString(R.string.settings_shizuku_clone)));
                    return;
                }
                if (shellMayReachWork && net.typeblog.shelter.plus.FeatKeyboard.reachesWork(now, on)) {
                    try {
                        // As that setting says (applied again, like the other Shizuku features do)
                        if (mWork == null) throw new IllegalStateException("no work service");
                        mWork.setShellAccessAllowed(true);
                    } catch (RemoteException | RuntimeException e) {
                        if (on) {
                            if (!workLost(e)) keyboardMessage(getString(R.string.work_profile_unreachable));
                            return;
                        }
                        // Taking it away goes on: the personal profile's needs no work profile
                    }
                }
                // (An older reason is not said after a new try)
                sKeyboardProblem = null;
                net.typeblog.shelter.plus.FeatKeyboard.set(app, on, (after, problem) -> {
                    // Kept for the page that is in front when the change has ended: this one, or
                    // the one opened meanwhile (the watcher, or its onResume(), shows it)
                    sKeyboardProblem = problem;
                    sKeyboardProblemOn = on;
                    // Taken away in the personal profile only: with the way to the rest
                    sKeyboardProblemClone = problem != null && after.workGranted
                            && !net.typeblog.shelter.util.SettingsManager.getInstance().getShizukuCloneEnabled();
                    sKeyboardProblemAt = android.os.SystemClock.elapsedRealtime();
                });
                // Greyed out until it has ended
                refreshKeyboard();
            });
        }

        private void keyboardMessage(CharSequence text) {
            if (!isAdded()) return;
            mKeyboardDialog = new AlertDialog.Builder(requireContext())
                    .setMessage(text)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }

        // The same, with the way to "Copy apps with Shizuku"
        private void keyboardNeedsClone(CharSequence text) {
            if (!isAdded()) return;
            mKeyboardDialog = new AlertDialog.Builder(requireContext())
                    .setMessage(text)
                    .setPositiveButton(R.string.settings, (dialog, which) -> {
                        // All settings, scrolled to the Shizuku switch
                        SettingsFragment page = new SettingsFragment();
                        Bundle at = new Bundle();
                        at.putInt(SearchPage.ARG_HIGHLIGHT, R.string.settings_shizuku_clone);
                        page.setArguments(at);
                        ((SettingsActivity) requireActivity()).openPage(page);
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        // ---- personal folders that are copied into the work profile as new files appear ----
        private Preference mToWorkPref = null;
        private final ActivityResultLauncher<String[]> mMediaPermission = registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(), (result) -> {
                    if (net.typeblog.shelter.util.PersonalFolderSync.hasPermission(requireContext())) {
                        chooseFoldersToWork();
                    } else {
                        toast(getString(R.string.sync_to_work_permission));
                    }
                });

        private void updateToWorkSummary() {
            String[] chosen = net.typeblog.shelter.util.PersonalFolderSync.folders();
            mToWorkPref.setSummary(chosen.length == 0 ? getString(R.string.sync_to_work_folders_desc)
                    : ShortText.join(requireContext(), chosen));
        }

        private void chooseFoldersToWork() {
            if (!net.typeblog.shelter.util.SettingsManager.getInstance().getScreenshotSyncEnabled()) {
                toast(getString(R.string.sync_to_work_needs_sync));
                return;
            }
            if (!net.typeblog.shelter.util.PersonalFolderSync.hasPermission(requireContext())) {
                expectReturn();
                mMediaPermission.launch(android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
                        ? new String[]{android.Manifest.permission.READ_MEDIA_IMAGES,
                        android.Manifest.permission.READ_MEDIA_VIDEO}
                        : new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE});
                return;
            }
            final java.util.List<String> chosen = new java.util.ArrayList<>(
                    java.util.Arrays.asList(net.typeblog.shelter.util.PersonalFolderSync.folders()));
            final java.util.ArrayList<String> items = new java.util.ArrayList<>(java.util.Arrays.asList(
                    net.typeblog.shelter.util.PersonalFolderSync.availableFolders(requireContext())));
            for (String folder : chosen) if (!items.contains(folder)) items.add(folder);
            if (items.isEmpty()) {
                toast(getString(R.string.sync_to_work_none));
                return;
            }
            final boolean[] checked = new boolean[items.size()];
            for (int i = 0; i < checked.length; i++) checked[i] = chosen.contains(items.get(i));
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.sync_to_work_folders)
                    .setMultiChoiceItems(items.toArray(new String[0]), checked,
                            (dialog, which, isChecked) -> checked[which] = isChecked)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        java.util.ArrayList<String> selection = new java.util.ArrayList<>();
                        for (int i = 0; i < checked.length; i++) if (checked[i]) selection.add(items.get(i));
                        net.typeblog.shelter.util.PersonalFolderSync.setFolders(requireContext(),
                                selection.toArray(new String[0]));
                        // The line to the work profile, and the service that watches the folders
                        Bundle link = call(ServiceCommands.GET_SYNC_LINK, null, false);
                        if (link != null) {
                            net.typeblog.shelter.services.ScreenshotSinkService.setWorkLink(
                                    requireContext().getApplicationContext(), link.getBinder("link"));
                        }
                        net.typeblog.shelter.services.ScreenshotSinkService.startIfEnabled(requireContext());
                        updateToWorkSummary();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        // ---- copy one personal folder into the work profile, once ----
        private final ActivityResultLauncher<Uri> mPickFolder = registerForActivityResult(
                new ActivityResultContracts.OpenDocumentTree(), this::onFolderPicked);

        private void onFolderPicked(final Uri tree) {
            if (tree == null) return;
            // "primary:Android/media/com.example/Backups" -> the same place in the work profile
            String id = android.provider.DocumentsContract.getTreeDocumentId(tree);
            final String base;
            if (id != null && id.startsWith("primary:") && id.length() > "primary:".length()) {
                base = id.substring("primary:".length());
            } else {
                // Another storage (SD card, USB) or the top of the storage: keep it together
                String name = id == null ? "" : id.substring(id.indexOf(':') + 1);
                base = net.typeblog.shelter.util.FileStore.FALLBACK + (name.isEmpty() ? "Copied" : name);
            }
            Bundle sync = call(ServiceCommands.GET_SYNC_OPTIONS, null, false);
            boolean allFiles = sync != null && sync.getBoolean("allFiles");
            if (!allFiles) {
                // Only with this access can Shelter put files at the same place in the work
                // profile, which is the point for an app's backup folder
                new AlertDialog.Builder(requireContext())
                        .setMessage(getString(R.string.copy_folder_access, base))
                        .setPositiveButton(R.string.copy_folder_give_access, (dialog, which) ->
                                requestWorkAccess("all_files", R.string.access_all_files, () -> copyFolder(tree, base)))
                        .setNeutralButton(R.string.copy_folder_anyway, (dialog, which) -> copyFolder(tree, base))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return;
            }
            copyFolder(tree, base);
        }

        private void copyFolder(final Uri tree, final String base) {
            final android.app.ProgressDialog progress = new android.app.ProgressDialog(requireContext());
            progress.setMessage(getString(R.string.copy_folder_running));
            progress.setCancelable(false);
            final boolean[] cancelled = new boolean[]{false};
            progress.setButton(android.content.DialogInterface.BUTTON_NEGATIVE, getString(android.R.string.cancel),
                    (dialog, which) -> cancelled[0] = true);
            progress.show();
            final Context context = requireContext().getApplicationContext();
            new Thread(() -> {
                final int[] counts = new int[2]; // copied, failed
                try {
                    copyTree(context, tree, android.provider.DocumentsContract.getTreeDocumentId(tree),
                            base.endsWith("/") ? base : base + "/", counts, cancelled, progress, 0);
                } catch (Exception e) {
                    DebugLog.e("Copy folder: stopped", e);
                }
                DebugLog.d("Copy folder: " + counts[0] + " copied, " + counts[1] + " failed, into " + base);
                android.app.Activity activity = getActivity();
                if (activity == null) return;
                activity.runOnUiThread(() -> {
                    try {
                        progress.dismiss();
                    } catch (RuntimeException e) {
                        // The window is gone already
                    }
                    if (!isAdded()) return;
                    new AlertDialog.Builder(requireContext())
                            .setMessage(getString(R.string.copy_folder_done, counts[0], counts[1], base))
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                });
            }, "CopyFolder").start();
        }

        // One folder of the picked tree, and the folders below it
        private void copyTree(final Context context, final Uri tree, String documentId, String path,
                              final int[] counts, boolean[] cancelled, final android.app.ProgressDialog progress,
                              int depth) {
            if (depth > 24) return;
            Uri children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId);
            java.util.ArrayList<String[]> entries = new java.util.ArrayList<>(); // id, name, mime
            try (android.database.Cursor cursor = context.getContentResolver().query(children, new String[]{
                    android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null)) {
                while (cursor != null && cursor.moveToNext()) {
                    entries.add(new String[]{cursor.getString(0), cursor.getString(1), cursor.getString(2)});
                }
            } catch (RuntimeException e) {
                DebugLog.e("Copy folder: could not list " + path, e);
                return;
            }
            for (String[] entry : entries) {
                if (cancelled[0]) return;
                if (android.provider.DocumentsContract.Document.MIME_TYPE_DIR.equals(entry[2])) {
                    copyTree(context, tree, entry[0], path + entry[1] + "/", counts, cancelled, progress, depth + 1);
                    continue;
                }
                final Uri document = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, entry[0]);
                net.typeblog.shelter.util.IUriOpener.Stub opener = new net.typeblog.shelter.util.IUriOpener.Stub() {
                    @Override
                    public android.os.ParcelFileDescriptor openFile(String mode) {
                        try {
                            return context.getContentResolver().openFileDescriptor(document, "r");
                        } catch (Exception e) {
                            return null;
                        }
                    }
                };
                Bundle args = new Bundle();
                args.putBinder("opener", opener);
                args.putString("name", entry[1]);
                args.putString("mime", entry[2]);
                args.putString("path", path);
                boolean stored = false;
                try {
                    Bundle result = mWork.call(ServiceCommands.STORE_FILE, args);
                    stored = result != null && result.getBoolean("ok");
                } catch (RemoteException | RuntimeException e) {
                    DebugLog.e("Copy folder: the work profile did not answer for " + entry[1], e);
                }
                counts[stored ? 0 : 1]++;
                final int done = counts[0] + counts[1];
                android.app.Activity activity = getActivity();
                if (activity != null && done % 5 == 0) {
                    activity.runOnUiThread(() -> progress.setMessage(
                            getString(R.string.copy_folder_running) + " " + done));
                }
            }
        }

        // ---- which personal apps may read the notifications of work apps ----
        private Preference mListenersPref = null;

        private void updateListenersSummary() {
            Bundle state = call(ServiceCommands.GET_LISTENERS, null, false);
            if (!succeeded(state)) return;
            String[] packages = state.getStringArray("packages");
            int count = packages == null ? 0 : packages.length;
            if (!state.getBoolean("restricted")) {
                mListenersPref.setSummary(R.string.listeners_all);
            } else if (count == 0) {
                mListenersPref.setSummary(R.string.listeners_none);
            } else {
                mListenersPref.setSummary(getResources().getQuantityString(R.plurals.listeners_some, count, count));
            }
        }

        private void setListeners(boolean restricted, String[] packages) {
            Bundle args = new Bundle();
            args.putBoolean("restricted", restricted);
            args.putStringArray("packages", packages);
            if (succeeded(call(ServiceCommands.SET_LISTENERS, args, true))) {
                mPolicies.putBoolean(ProfilePolicies.BLOCK_NOTIFICATION_LISTENERS, restricted);
                updateListenersSummary();
            }
        }

        private void chooseListeners() {
            Bundle state = call(ServiceCommands.GET_LISTENERS, null, true);
            if (!succeeded(state)) return;
            final java.util.List<String> allowed = new java.util.ArrayList<>();
            if (state.getStringArray("packages") != null) {
                allowed.addAll(java.util.Arrays.asList(state.getStringArray("packages")));
            }
            int selected = !state.getBoolean("restricted") ? 0 : (allowed.isEmpty() ? 1 : 2);
            String[] choices = new String[]{getString(R.string.listeners_all),
                    getString(R.string.listeners_none), getString(R.string.listeners_choose)};
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.listeners_title)
                    .setSingleChoiceItems(choices, selected, (dialog, which) -> {
                        dialog.dismiss();
                        if (which == 0) {
                            setListeners(false, allowed.toArray(new String[0]));
                        } else if (which == 1) {
                            setListeners(true, new String[0]);
                        } else {
                            chooseListenerApps(allowed);
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        // The personal apps that can read notifications at all (watch apps, launchers and so on)
        private void chooseListenerApps(java.util.List<String> allowed) {
            android.content.pm.PackageManager pm = requireContext().getPackageManager();
            final java.util.ArrayList<String> packages = new java.util.ArrayList<>();
            final java.util.ArrayList<String> labels = new java.util.ArrayList<>();
            try {
                for (android.content.pm.ResolveInfo info : pm.queryIntentServices(
                        new Intent("android.service.notification.NotificationListenerService"), 0)) {
                    String pkg = info.serviceInfo.packageName;
                    if (packages.contains(pkg)) continue;
                    // System apps are allowed by Android whatever the list says
                    if ((info.serviceInfo.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                    packages.add(pkg);
                    labels.add(info.serviceInfo.applicationInfo.loadLabel(pm).toString());
                }
            } catch (RuntimeException e) {
                DebugLog.e("Could not list the notification readers", e);
            }
            if (packages.isEmpty()) {
                new AlertDialog.Builder(requireContext())
                        .setMessage(R.string.listeners_no_apps)
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
                return;
            }
            final boolean[] checked = new boolean[packages.size()];
            for (int i = 0; i < checked.length; i++) checked[i] = allowed.contains(packages.get(i));
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.listeners_choose)
                    .setMultiChoiceItems(labels.toArray(new String[0]), checked,
                            (dialog, which, isChecked) -> checked[which] = isChecked)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        java.util.ArrayList<String> selection = new java.util.ArrayList<>();
                        for (int i = 0; i < checked.length; i++) if (checked[i]) selection.add(packages.get(i));
                        setListeners(true, selection.toArray(new String[0]));
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }
    }

    // ------------------------------------------------------------------------------------------
    public static class PrivacyFragment extends Base {
        @Override
        protected int getTitle() {
            return R.string.settings_page_privacy;
        }

        @Override
        protected int pageColor() {
            return R.color.cat_exposure;
        }

        @Override
        protected int pageIcon() {
            return R.drawable.ic_p_privacy;
        }

        // What work apps may use is open; the lockdown switches and the backup are listed under
        // "More on this page"
        @Override
        protected int[] openSections() {
            return new int[]{R.string.category_work_apps_may};
        }

        @Override
        protected void build(PreferenceScreen screen) {
            hero(screen, R.string.privacy_lead, 0);

            PreferenceCategory apps = addCategory(screen, R.string.category_work_apps_may);
            withIcon(this, addPolicy(apps, ProfilePolicies.BLOCK_SCREENSHOTS, R.string.policy_block_screenshots,
                    R.string.policy_block_screenshots_desc, R.string.policy_block_screenshots_desc_short),
                    R.drawable.ic_p_screenshot);
            withIcon(this, addPolicy(apps, ProfilePolicies.BLOCK_CAMERA,
                    R.string.policy_block_camera, R.string.policy_block_camera_desc), R.drawable.ic_p_camera);
            withIcon(this, addPolicy(apps, ProfilePolicies.BLOCK_LOCATION,
                    R.string.policy_block_location, R.string.policy_block_location_desc), R.drawable.ic_p_location);
            withIcon(this, addPolicy(apps, ProfilePolicies.BLOCK_PRINTING,
                    R.string.policy_block_printing, 0), R.drawable.ic_p_print);
            withIcon(this, addPolicy(apps, ProfilePolicies.HIDE_LOCKSCREEN_NOTIFICATIONS,
                    R.string.policy_hide_lockscreen_notifications, R.string.policy_hide_lockscreen_notifications_desc),
                    R.drawable.ic_p_notifications);

            PreferenceCategory lockdown = addCategory(screen, R.string.category_lockdown);
            withIcon(this, addPolicy(lockdown, ProfilePolicies.BLOCK_ADD_ACCOUNTS,
                    R.string.policy_block_add_accounts, R.string.policy_block_add_accounts_desc), R.drawable.ic_p_person_off);
            withIcon(this, addPolicy(lockdown, ProfilePolicies.BLOCK_INSTALL_APPS,
                    R.string.policy_block_install_apps, R.string.policy_block_install_apps_desc), R.drawable.ic_p_download);
            withIcon(this, addPolicy(lockdown, ProfilePolicies.BLOCK_UNINSTALL_APPS,
                    R.string.policy_block_uninstall_apps, R.string.policy_block_uninstall_apps_desc), R.drawable.ic_p_delete);
            withIcon(this, addPolicy(lockdown, ProfilePolicies.BLOCK_UNKNOWN_SOURCES,
                    R.string.policy_block_unknown_sources, R.string.policy_block_unknown_sources_desc), R.drawable.ic_p_privacy);

            // What happens when an app asks for a permission, for every app of the profile
            final int[] policyValues = new int[]{
                    android.app.admin.DevicePolicyManager.PERMISSION_POLICY_PROMPT,
                    android.app.admin.DevicePolicyManager.PERMISSION_POLICY_AUTO_DENY,
                    android.app.admin.DevicePolicyManager.PERMISSION_POLICY_AUTO_GRANT,
            };
            final int[] policyLabels = new int[]{
                    R.string.permission_policy_prompt, R.string.permission_policy_deny,
                    R.string.permission_policy_grant,
            };
            Bundle status = call(ServiceCommands.GET_STATUS, null, false);
            final int[] currentPolicy = new int[]{status == null
                    ? policyValues[0] : status.getInt("permissionPolicy", policyValues[0])};
            final Preference[] permissionPolicy = new Preference[1];
            permissionPolicy[0] = addAction(apps, R.string.permission_policy, 0, () -> {
                String[] choices = new String[policyLabels.length];
                int selected = 0;
                for (int i = 0; i < policyLabels.length; i++) {
                    choices[i] = getString(policyLabels[i]);
                    if (policyValues[i] == currentPolicy[0]) selected = i;
                }
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.permission_policy)
                        .setSingleChoiceItems(choices, selected, (dialog, which) -> {
                            dialog.dismiss();
                            Bundle args = new Bundle();
                            args.putInt("policy", policyValues[which]);
                            if (succeeded(call(ServiceCommands.SET_PERMISSION_POLICY, args, true))) {
                                currentPolicy[0] = policyValues[which];
                                permissionPolicy[0].setSummary(policyLabels[which]);
                            }
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
            for (int i = 0; i < policyValues.length; i++) {
                if (policyValues[i] == currentPolicy[0]) permissionPolicy[0].setSummary(policyLabels[i]);
            }
            withIcon(this, permissionPolicy[0], R.drawable.ic_p_privacy);

            PreferenceCategory backup = addCategory(screen, R.string.category_backup);
            withIcon(this, addPolicy(backup, ProfilePolicies.BACKUP_SERVICE, R.string.policy_backup_service,
                    R.string.policy_backup_service_desc, R.string.policy_backup_service_desc_short), R.drawable.ic_p_backup);
        }
    }

    // ------------------------------------------------------------------------------------------
    public static class SecurityFragment extends Base {
        private static final int[] WIPE_CHOICES = new int[]{0, 5, 10, 15, 30};
        private Preference mWipePref = null;
        private int mMaxFailed = 0;

        @Override
        protected int getTitle() {
            return R.string.settings_page_security;
        }

        @Override
        protected int pageColor() {
            return R.color.cat_lock;
        }

        @Override
        protected int pageIcon() {
            return R.drawable.ic_p_lock;
        }

        @Override
        protected void build(PreferenceScreen screen) {
            hero(screen, R.string.security_lead, 0);
            Bundle status = call(ServiceCommands.GET_STATUS, null, false);
            if (status != null) mMaxFailed = status.getInt("maxFailedForWipe", 0);

            PreferenceCategory lock = addCategory(screen, R.string.category_work_lock);
            withIcon(this, addAction(lock, R.string.security_set_work_lock, R.string.security_set_work_lock_desc,
                    () -> openWorkSettings("lock")), R.drawable.ic_p_lock);
            withIcon(this, addAction(lock, R.string.security_lock_now, R.string.security_lock_now_desc, () -> {
                if (succeeded(call(ServiceCommands.LOCK_NOW, null, true))) {
                    toast(getString(R.string.security_locked));
                }
            }), R.drawable.ic_p_lock);
            mWipePref = withIcon(this, addAction(lock, R.string.security_wipe_after_failures, 0, this::chooseWipeThreshold),
                    R.drawable.ic_p_delete);
            updateWipeSummary();
            // Auto-lock, a stronger work PIN, deep lock and pausing live on the Lock and pause page
            link(lock, R.string.security_more_lock, R.string.security_more_lock_desc, R.drawable.ic_p_settings,
                    LockPlusPage.class, 0);

            PreferenceCategory profile = addCategory(screen, R.string.category_profile);
            withIcon(this, addAction(profile, R.string.security_rename_profile, R.string.security_rename_profile_desc,
                    this::renameProfile), R.drawable.ic_p_work);
            withIcon(this, addAction(profile, R.string.rescue, R.string.rescue_desc, R.string.rescue_desc_short,
                    this::rescueFiles), R.drawable.ic_p_files);
            withIcon(this, addAction(profile, R.string.security_delete_profile, R.string.security_delete_profile_desc,
                    this::deleteProfile), R.drawable.ic_p_delete);

            // ---- Shelter itself (main profile) ----
            PreferenceCategory self = addCategory(screen, R.string.category_shelter_itself);
            addLockSwitch(self, net.typeblog.shelter.util.AppLock.PREF_LOCK_SHELTER,
                    R.string.app_lock_shelter, R.string.app_lock_shelter_desc, 0);
            addLockSwitch(self, net.typeblog.shelter.util.AppLock.PREF_LOCK_LAUNCH,
                    R.string.app_lock_launch, R.string.app_lock_launch_desc, R.string.app_lock_launch_desc_short);

            CheckBoxPreference disguise = new CheckBoxPreference(requireContext());
            disguise.setPersistent(false);
            disguise.setTitle(R.string.disguise);
            disguise.getExtras().putInt(EXTRA_TITLE_RES, R.string.disguise);
            summary(disguise, R.string.disguise_desc, R.string.disguise_desc_short);
            withIcon(this, disguise, R.drawable.ic_p_calculator);
            disguise.setChecked(Utility.isDisguised(requireContext()));
            disguise.setOnPreferenceChangeListener((p, value) -> {
                try {
                    Utility.setDisguised(requireContext(), (boolean) value);
                    toast(getString(R.string.disguise_changed));
                    return true;
                } catch (RuntimeException e) {
                    DebugLog.e("Could not change the launcher entry", e);
                    return false;
                }
            });
            self.addPreference(disguise);

            mGuardPref = new CheckBoxPreference(requireContext());
            mGuardPref.setPersistent(false);
            mGuardPref.setTitle(R.string.uninstall_guard);
            mGuardPref.getExtras().putInt(EXTRA_TITLE_RES, R.string.uninstall_guard);
            summary(mGuardPref, R.string.uninstall_guard_desc, R.string.uninstall_guard_desc_short);
            withIcon(this, mGuardPref, R.drawable.ic_p_privacy);
            mGuardPref.setChecked(isGuardActive());
            mGuardPref.setOnPreferenceChangeListener((p, value) -> {
                android.content.ComponentName guard = guardComponent();
                if ((boolean) value) {
                    // Android asks the user itself; the switch follows what they decide (onResume)
                    Intent intent = new Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
                    intent.putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, guard);
                    intent.putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            getString(R.string.uninstall_guard_explanation));
                    try {
                        expectReturn();
                        startActivity(intent);
                    } catch (RuntimeException e) {
                        toast(getString(R.string.settings_screen_unavailable));
                    }
                    return false;
                } else {
                    requireContext().getSystemService(android.app.admin.DevicePolicyManager.class)
                            .removeActiveAdmin(guard);
                    return true;
                }
            });
            self.addPreference(mGuardPref);
        }

        private CheckBoxPreference mGuardPref = null;

        private android.content.ComponentName guardComponent() {
            return new android.content.ComponentName(requireContext(),
                    net.typeblog.shelter.receivers.UninstallGuardReceiver.class);
        }

        private boolean isGuardActive() {
            return requireContext().getSystemService(android.app.admin.DevicePolicyManager.class)
                    .isAdminActive(guardComponent());
        }

        @Override
        public void onResume() {
            super.onResume();
            if (mGuardPref != null) mGuardPref.setChecked(isGuardActive());
        }

        // A switch that is only changed after the phone's own check has passed, so that someone
        // holding the unlocked phone cannot simply switch the lock off
        private void addLockSwitch(PreferenceCategory category, final String pref, int title, int summary,
                                   int summaryShort) {
            final CheckBoxPreference lock = new CheckBoxPreference(requireContext());
            lock.setPersistent(false);
            lock.setTitle(title);
            lock.getExtras().putInt(EXTRA_TITLE_RES, title);
            summary(lock, summary, summaryShort);
            withIcon(this, lock, R.drawable.ic_p_lock);
            lock.setChecked(net.typeblog.shelter.util.LocalStorageManager.getInstance().getBoolean(pref, false));
            if (android.os.Build.VERSION.SDK_INT < 28 && !lock.isChecked()) {
                // Android's own check for apps came with Android 9: say so instead of asking for a
                // screen lock that would not help
                lock.setSummary(getString(R.string.plus_needs_android, "9"));
                lock.setEnabled(false);
            }
            lock.setOnPreferenceChangeListener((p, value) -> {
                final boolean enabled = (boolean) value;
                if (!net.typeblog.shelter.util.AppLock.isAvailable(requireContext())) {
                    if (!enabled) {
                        // The phone has no screen lock (any more), so there is nothing to check
                        // against; the lock is not in effect and can simply be switched off
                        net.typeblog.shelter.util.LocalStorageManager.getInstance().setBoolean(pref, false);
                        return true;
                    }
                    toast(getString(R.string.app_lock_unavailable));
                    return false;
                }
                net.typeblog.shelter.util.AppLock.authenticate(requireActivity(),
                        getString(R.string.app_lock_title), () -> {
                            net.typeblog.shelter.util.LocalStorageManager.getInstance().setBoolean(pref, enabled);
                            if (enabled) net.typeblog.shelter.util.AppLock.secureOpenScreens();
                            lock.setChecked(enabled);
                        }, () -> {
                        });
                return false;
            });
            category.addPreference(lock);
        }

        private void updateWipeSummary() {
            mWipePref.setSummary(mMaxFailed == 0
                    ? getString(R.string.security_wipe_never)
                    : getResources().getQuantityString(R.plurals.security_wipe_after_tries, mMaxFailed, mMaxFailed));
        }

        private void chooseWipeThreshold() {
            String[] labels = new String[WIPE_CHOICES.length];
            int checked = 0;
            for (int i = 0; i < WIPE_CHOICES.length; i++) {
                labels[i] = WIPE_CHOICES[i] == 0 ? getString(R.string.security_wipe_never)
                        : getResources().getQuantityString(R.plurals.security_wipe_after_tries, WIPE_CHOICES[i], WIPE_CHOICES[i]);
                if (WIPE_CHOICES[i] == mMaxFailed) checked = i;
            }
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.security_wipe_after_failures)
                    .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                        Bundle args = new Bundle();
                        args.putInt("count", WIPE_CHOICES[which]);
                        if (succeeded(call(ServiceCommands.SET_MAX_FAILED_FOR_WIPE, args, true))) {
                            mMaxFailed = WIPE_CHOICES[which];
                            updateWipeSummary();
                        }
                        dialog.dismiss();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        private void renameProfile() {
            final EditText input = new EditText(requireContext());
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            input.setHint(R.string.security_rename_profile_hint);
            int padding = (int) (20 * getResources().getDisplayMetrics().density);
            android.widget.FrameLayout frame = new android.widget.FrameLayout(requireContext());
            frame.setPadding(padding, padding / 2, padding, 0);
            frame.addView(input);
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.security_rename_profile)
                    .setView(frame)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        Bundle args = new Bundle();
                        args.putString("name", input.getText().toString());
                        if (succeeded(call(ServiceCommands.SET_PROFILE_NAME, args, true))) {
                            toast(getString(R.string.security_renamed));
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        // ---- copy everything in the work profile's storage to the personal storage ----
        public static final String RESCUE_FOLDER = "Download/Shelter rescue/";

        private void rescueFiles() {
            Bundle sync = call(ServiceCommands.GET_SYNC_OPTIONS, null, true);
            if (!succeeded(sync)) return;
            if (sync.getBoolean("allFiles")) {
                startRescue();
                return;
            }
            new AlertDialog.Builder(requireContext())
                    .setMessage(R.string.rescue_access)
                    .setPositiveButton(R.string.copy_folder_give_access, (dialog, which) ->
                            requestWorkAccess("all_files", R.string.access_all_files, this::startRescue))
                    .setNeutralButton(R.string.rescue_media_only, (dialog, which) -> startRescue())
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        private void startRescue() {
            final android.app.ProgressDialog progress = new android.app.ProgressDialog(requireContext());
            progress.setMessage(getString(R.string.rescue_running));
            progress.setCancelable(false);
            progress.setProgressStyle(android.app.ProgressDialog.STYLE_HORIZONTAL);
            progress.setIndeterminate(true);
            progress.setButton(android.content.DialogInterface.BUTTON_NEGATIVE, getString(android.R.string.cancel),
                    (dialog, which) -> call(ServiceCommands.RESCUE_CANCEL, null, false));
            final Context context = requireContext().getApplicationContext();
            final android.app.Activity activity = requireActivity();
            net.typeblog.shelter.services.IFileReceiver.Stub receiver = new net.typeblog.shelter.services.IFileReceiver.Stub() {
                @Override
                public boolean store(net.typeblog.shelter.util.IUriOpener opener, String name, String mime,
                                     String relativePath) {
                    try {
                        return net.typeblog.shelter.util.FileStore.store(context, opener, name, mime,
                                RESCUE_FOLDER + (relativePath == null ? "" : relativePath), false, true);
                    } catch (Exception e) {
                        DebugLog.e("Rescue: could not store " + name, e);
                        return false;
                    }
                }

                @Override
                public void progress(final int done, final int total) {
                    activity.runOnUiThread(() -> {
                        progress.setIndeterminate(false);
                        progress.setMax(total);
                        progress.setProgress(done);
                    });
                }

                @Override
                public void finished(final int copied, final int failed, final boolean mediaOnly) {
                    activity.runOnUiThread(() -> {
                        try {
                            progress.dismiss();
                        } catch (RuntimeException e) {
                            // The window is gone already
                        }
                        if (!isAdded()) return;
                        new AlertDialog.Builder(requireContext())
                                .setTitle(R.string.rescue)
                                .setMessage(getString(R.string.rescue_done, copied, failed, RESCUE_FOLDER)
                                        + (mediaOnly ? "\n\n" + getString(R.string.rescue_done_media_only) : ""))
                                .setPositiveButton(android.R.string.ok, null)
                                .show();
                    });
                }
            };
            Bundle args = new Bundle();
            args.putBinder("receiver", receiver);
            if (succeeded(call(ServiceCommands.RESCUE_FILES, args, true))) progress.show();
        }

        private void deleteProfile() {
            // Two deliberate steps: this cannot be undone
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.security_delete_profile)
                    .setMessage(R.string.security_delete_profile_warning)
                    .setPositiveButton(R.string.security_delete_profile_continue, (dialog, which) ->
                            new AlertDialog.Builder(requireContext())
                                    .setMessage(R.string.security_delete_profile_confirm)
                                    .setPositiveButton(R.string.security_delete_profile_yes, (d2, w2) -> {
                                        Bundle result = call(ServiceCommands.WIPE_PROFILE, null, false);
                                        // The call usually cannot return: the process on the other
                                        // side is removed together with the profile
                                        if (result != null && !result.getBoolean("ok", false)) {
                                            toast(getString(R.string.command_failed, result.getString("error")));
                                            return;
                                        }
                                        toast(getString(R.string.security_profile_deleted));
                                        net.typeblog.shelter.util.LocalStorageManager.getInstance()
                                                .setBoolean(net.typeblog.shelter.util.LocalStorageManager.PREF_HAS_SETUP, false);
                                        requireActivity().finishAffinity();
                                    })
                                    .setNegativeButton(android.R.string.cancel, null)
                                    .show())
                    .setNeutralButton(R.string.rescue_first, (dialog, which) -> rescueFiles())
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }
    }

    // ------------------------------------------------------------------------------------------
    public static class NetworkFragment extends Base {
        private Preference mVpnPref = null;
        private Preference mCertPref = null;
        // Personal apps go through a VPN and work apps do not: the VPN section stays open
        private boolean mVpnWarning = false;
        // The state shown on the hero card
        private HeroPreference mNetHero = null;
        private boolean mFilterOn = false;

        private final ActivityResultLauncher<String[]> mPickCert =
                registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onCertPicked);

        @Override
        protected int getTitle() {
            return R.string.settings_page_network;
        }

        // The same text as this page's card on the Plus tab ("Internet and ads")
        @Override
        protected CharSequence titleText() {
            return ShortText.pick(requireContext(), R.string.hub_network_short, R.string.settings_page_network);
        }

        @Override
        protected int pageColor() {
            return R.color.cat_network;
        }

        @Override
        protected int pageIcon() {
            return R.drawable.ic_p_network;
        }

        // Ads and trackers and the internet switches are open; the VPN only when its warning
        // applies, the certificates never
        @Override
        protected int[] openSections() {
            return mVpnWarning
                    ? new int[]{R.string.netplus_category, R.string.category_internet, R.string.category_vpn}
                    : new int[]{R.string.netplus_category, R.string.category_internet};
        }

        @Override
        protected CharSequence sectionStatus(int section, PreferenceCategory category) {
            // How many certificates are installed (the VPN section shows its always-on VPN by itself)
            if (section == R.string.category_certificates && mCertPref != null) return mCertPref.getSummary();
            return null;
        }

        @Override
        protected void build(PreferenceScreen screen) {
            mNetHero = hero(screen, ShortText.pick(requireContext(), R.string.net_lead, R.string.hub_network_desc), null);

            // ---- ads and trackers (Shelter Plus): filter, its log, schedule, VPN check ----
            mFilterOn = NetworkPlus.build(this, screen);

            // ---- internet for work apps ----
            PreferenceCategory internet = addCategory(screen, R.string.category_internet);
            Bundle block = call(ServiceCommands.GET_NET_BLOCK, null, false);
            mBlockMode = block == null ? 0 : block.getInt("mode");
            // The page may be built again (rebuild()): the list starts afresh
            mBlocked.clear();
            if (block != null && block.getStringArray("packages") != null) {
                mBlocked.addAll(java.util.Arrays.asList(block.getStringArray("packages")));
            }

            // Only shows the state: InfoPreference keeps its title in the normal colour
            Preference status = new InfoPreference(requireContext());
            status.setPersistent(false);
            withIcon(this, status, R.drawable.ic_p_privacy);
            status.setSelectable(false);
            boolean personalVpn = false;
            try {
                android.net.ConnectivityManager cm =
                        requireContext().getSystemService(android.net.ConnectivityManager.class);
                android.net.NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
                personalVpn = caps != null && caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN);
            } catch (RuntimeException e) {
                DebugLog.e("Could not tell whether a VPN is active", e);
            }
            // Shelter's own filter or block may hold the work profile's VPN slot: say so, it is not
            // a VPN that carries the work apps' traffic anywhere
            String ownVpn = block == null ? "" : block.getString("shelterVpn", "");
            boolean workVpn = block != null && block.getBoolean("vpnActive") && ownVpn.isEmpty();
            int workState = BlockVpnService.UP_FILTER.equals(ownVpn) ? R.string.net_vpn_shelter_filter
                    : BlockVpnService.UP_BLOCK.equals(ownVpn) ? R.string.net_vpn_shelter_block
                    : workVpn ? R.string.net_vpn_on : R.string.net_vpn_off;
            status.setTitle(R.string.net_vpn_status);
            status.setSummary(getString(R.string.net_vpn_status_desc,
                    getString(personalVpn ? R.string.net_vpn_on : R.string.net_vpn_off),
                    getString(workState)));
            internet.addPreference(status);
            // The warning goes with the VPN section, which then stays open
            mVpnWarning = personalVpn && !workVpn;

            mBlockAllPref = new CheckBoxPreference(requireContext());
            mBlockAllPref.setPersistent(false);
            mBlockAllPref.setTitle(R.string.net_block_all);
            mBlockAllPref.getExtras().putInt(EXTRA_TITLE_RES, R.string.net_block_all);
            summary(mBlockAllPref, R.string.net_block_all_desc, R.string.net_block_all_desc_short);
            retitle(mBlockAllPref, R.string.net_block_all_short);
            withIcon(this, mBlockAllPref, R.drawable.ic_p_network);
            mBlockAllPref.setChecked(mBlockMode == 2);
            mBlockAllPref.setOnPreferenceChangeListener((p, value) -> {
                int mode = (boolean) value ? 2 : (mBlocked.isEmpty() ? 0 : 1);
                if (!setBlock(mode, null)) return false;
                updateVpnSummary();
                updateBlockSummary();
                updateHero();
                return true;
            });
            internet.addPreference(mBlockAllPref);

            mBlockListPref = withIcon(this, addAction(internet, R.string.net_block_apps, 0, this::chooseBlockedApps),
                    R.drawable.ic_p_apps);
            retitle(mBlockListPref, R.string.net_block_apps_short);
            if (ShortText.pickRes(requireContext(), R.string.net_block_apps_desc_short, R.string.net_block_apps_desc)
                    != R.string.net_block_apps_desc) {
                details(mBlockListPref, R.string.net_block_apps_desc);
            }
            updateBlockSummary();

            withIcon(this, addAction(internet, R.string.net_data_usage, R.string.net_data_usage_desc, this::showDataUsage),
                    R.drawable.ic_p_stats);

            // ---- VPN ----
            PreferenceCategory vpn = addCategory(screen, R.string.category_vpn);
            // Its own symbol under "More on this page" (the warning row has none of its own)
            vpn.getExtras().putInt(EXTRA_ICON, R.drawable.ic_p_privacy);
            if (mVpnWarning) warning(vpn, getString(R.string.net_vpn_warning));
            mVpnPref = withIcon(this, addAction(vpn, R.string.network_always_on_vpn, 0, this::chooseVpn),
                    R.drawable.ic_p_privacy);
            retitle(mVpnPref, R.string.network_always_on_vpn_short);
            retitle(withIcon(this, addAction(vpn, R.string.vpn_helper, R.string.vpn_helper_desc, R.string.vpn_helper_desc_short,
                    this::vpnHelper), R.drawable.ic_p_privacy), R.string.vpn_helper_short);
            withIcon(this, addAction(vpn, R.string.network_vpn_settings, R.string.network_vpn_settings_desc,
                    () -> openWorkSettings("vpn")), R.drawable.ic_p_settings);
            updateVpnSummary();

            PreferenceCategory certs = addCategory(screen, R.string.category_certificates);
            certs.getExtras().putInt(EXTRA_ICON, R.drawable.ic_p_key);
            withIcon(this, addAction(certs, R.string.network_install_ca, R.string.network_install_ca_desc,
                    () -> {
                        expectReturn();
                        mPickCert.launch(new String[]{"*/*"});
                    }), R.drawable.ic_p_key);
            mCertPref = withIcon(this, addAction(certs, R.string.network_installed_ca, 0, this::showCerts), R.drawable.ic_p_key);
            updateCertSummary();

            updateHero();
        }

        // Build the page again inside the same screen (so the list keeps its place)
        private void rebuild() {
            if (getPreferenceScreen() == null) return;
            rebuildInPlace();
        }

        // Back from a section on its own screen (Certificates, VPN): a certificate installed or
        // a VPN chosen there shows here too, in its row under "More on this page" and on the hero
        @Override
        protected void onBackFromSection() {
            View view = getView();
            if (view != null) view.post(this::rebuild);
        }

        // The hero's state: the ad filter, and whether every work app is offline
        private void updateHero() {
            if (mNetHero == null || !isAdded()) return;
            String filter = getString(mFilterOn ? R.string.net_status_filter_on : R.string.net_status_filter_off);
            boolean allOffline = mBlockMode == 2;
            mNetHero.status(allOffline ? filter + " · " + getString(R.string.net_status_blocked_all) : filter,
                    allOffline ? HeroPreference.TONE_WARN : HeroPreference.TONE_NORMAL);
        }

        // NetworkPlus: the ad filter was switched on or off
        void filterChanged(boolean on) {
            mFilterOn = on;
            updateHero();
        }

        private int mBlockMode = 0;
        private final java.util.ArrayList<String> mBlocked = new java.util.ArrayList<>();
        private CheckBoxPreference mBlockAllPref = null;
        private Preference mBlockListPref = null;

        private boolean setBlock(int mode, String[] packages) {
            Bundle args = new Bundle();
            args.putInt("mode", mode);
            if (packages != null) args.putStringArray("packages", packages);
            if (!succeeded(call(ServiceCommands.SET_NET_BLOCK, args, true))) return false;
            mBlockMode = mode;
            if (packages != null) {
                mBlocked.clear();
                mBlocked.addAll(java.util.Arrays.asList(packages));
            }
            return true;
        }

        private void updateBlockSummary() {
            if (mBlockListPref == null) return;
            // The list only counts while it is what is in effect
            mBlockListPref.setSummary(mBlockMode != 1 || mBlocked.isEmpty()
                    ? ShortText.pick(requireContext(), R.string.net_block_apps_desc_short, R.string.net_block_apps_desc)
                    : getResources().getQuantityString(R.plurals.net_block_apps_count, mBlocked.size(), mBlocked.size()));
        }

        // The apps of the work profile, to tick the ones that should have no internet
        private void chooseBlockedApps() {
            try {
                mWork.getApps(new net.typeblog.shelter.services.IGetAppsCallback.Stub() {
                    @Override
                    public void callback(java.util.List<net.typeblog.shelter.util.ApplicationInfoWrapper> apps) {
                        requireActivity().runOnUiThread(() -> showBlockedAppsDialog(apps));
                    }
                }, false);
            } catch (RemoteException | RuntimeException e) {
                if (!workLost(e)) toast(getString(R.string.work_profile_unreachable));
            }
        }

        private void showBlockedAppsDialog(java.util.List<net.typeblog.shelter.util.ApplicationInfoWrapper> apps) {
            if (!isAdded()) return;
            final java.util.ArrayList<String> packages = new java.util.ArrayList<>();
            final java.util.ArrayList<String> labels = new java.util.ArrayList<>();
            for (net.typeblog.shelter.util.ApplicationInfoWrapper app : apps) {
                if (!app.isInstalled() && !app.isHidden()) continue;
                packages.add(app.getPackageName());
                labels.add(app.getLabel());
            }
            final boolean[] checked = new boolean[packages.size()];
            for (int i = 0; i < checked.length; i++) checked[i] = mBlocked.contains(packages.get(i));
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.net_block_apps)
                    .setMultiChoiceItems(labels.toArray(new String[0]), checked,
                            (dialog, which, isChecked) -> checked[which] = isChecked)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        java.util.ArrayList<String> selection = new java.util.ArrayList<>();
                        for (int i = 0; i < checked.length; i++) if (checked[i]) selection.add(packages.get(i));
                        // The whole-profile switch, if on, stays in charge
                        int mode = mBlockMode == 2 ? 2 : (selection.isEmpty() ? 0 : 1);
                        if (setBlock(mode, selection.toArray(new String[0]))) {
                            updateBlockSummary();
                            updateVpnSummary();
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        private void showDataUsage() {
            Bundle args = new Bundle();
            args.putInt("days", 30);
            Bundle result = call(ServiceCommands.GET_DATA_USAGE, args, true);
            if (!succeeded(result)) return;
            java.util.ArrayList<String> labels = result.getStringArrayList("labels");
            long[] wifi = result.getLongArray("wifi");
            long[] mobile = result.getLongArray("mobile");
            StringBuilder text = new StringBuilder();
            if (labels == null || wifi == null || mobile == null || labels.isEmpty()) {
                text.append(getString(R.string.net_data_usage_none));
            } else {
                for (int i = 0; i < labels.size() && i < wifi.length; i++) {
                    text.append(labels.get(i)).append("\n    ")
                            .append(getString(R.string.net_data_usage_line,
                                    android.text.format.Formatter.formatShortFileSize(requireContext(), wifi[i]),
                                    android.text.format.Formatter.formatShortFileSize(requireContext(), mobile[i])))
                            .append("\n");
                }
            }
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.net_data_usage)
                    .setMessage(text.toString().trim())
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }

        // ---- "Set up my VPN in the work profile": bring the VPN app of the personal side over ----
        private void vpnHelper() {
            final android.content.pm.PackageManager pm = requireContext().getPackageManager();
            Bundle work = call(ServiceCommands.LIST_VPN_APPS, null, true);
            if (!succeeded(work)) return;
            final ArrayList<String> inWork = work.getStringArrayList("packages") == null
                    ? new ArrayList<>() : work.getStringArrayList("packages");

            final ArrayList<android.content.pm.ApplicationInfo> apps = new ArrayList<>();
            final ArrayList<String> labels = new ArrayList<>();
            try {
                for (android.content.pm.ResolveInfo info : pm.queryIntentServices(new Intent("android.net.VpnService"), 0)) {
                    android.content.pm.ApplicationInfo app = info.serviceInfo.applicationInfo;
                    if (app.packageName.equals(requireContext().getPackageName())) continue;
                    boolean known = false;
                    for (android.content.pm.ApplicationInfo other : apps) known |= other.packageName.equals(app.packageName);
                    if (known) continue;
                    apps.add(app);
                    labels.add(app.loadLabel(pm) + (inWork.contains(app.packageName)
                            ? " " + getString(R.string.vpn_helper_already) : ""));
                }
            } catch (RuntimeException e) {
                DebugLog.e("Could not list the VPN apps", e);
            }
            if (apps.isEmpty()) {
                new AlertDialog.Builder(requireContext())
                        .setMessage(R.string.vpn_helper_none)
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
                return;
            }
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.vpn_helper_pick)
                    .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                        android.content.pm.ApplicationInfo app = apps.get(which);
                        String label = app.loadLabel(pm).toString();
                        if (inWork.contains(app.packageName)) {
                            vpnHelperFinish(app.packageName, label);
                        } else {
                            vpnHelperClone(app, label);
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        private void vpnHelperClone(final android.content.pm.ApplicationInfo app, final String label) {
            boolean shizuku = net.typeblog.shelter.util.SettingsManager.getInstance().getShizukuCloneEnabled()
                    && net.typeblog.shelter.util.ShizukuHelper.isAvailable()
                    && (app.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0;
            if (shizuku) {
                net.typeblog.shelter.util.ShizukuHelper.requestPermission((allowed) -> {
                    if (!isAdded()) return;
                    if (!allowed) {
                        vpnHelperCloneWithInstaller(app, label);
                        return;
                    }
                    final int userId;
                    try {
                        mWork.setShellAccessAllowed(true);
                        userId = mWork.getUserId();
                    } catch (RemoteException | RuntimeException e) {
                        if (!workLost(e)) toast(getString(R.string.work_profile_unreachable));
                        return;
                    }
                    toast(getString(R.string.shizuku_cloning, label));
                    net.typeblog.shelter.util.ShizukuHelper.installExisting(app.packageName, userId, (success, output) -> {
                        if (!isAdded()) return;
                        if (success) {
                            vpnHelperFinish(app.packageName, label);
                        } else {
                            vpnHelperCloneWithInstaller(app, label);
                        }
                    });
                });
            } else {
                vpnHelperCloneWithInstaller(app, label);
            }
        }

        // The ordinary way of cloning: Android's installer asks for confirmation
        private void vpnHelperCloneWithInstaller(final android.content.pm.ApplicationInfo app, final String label) {
            try {
                net.typeblog.shelter.util.ApplicationInfoWrapper wrapper =
                        new net.typeblog.shelter.util.ApplicationInfoWrapper(app)
                                .loadLabel(requireContext().getPackageManager(), app);
                MainActivity.beginOperation();
                mWork.installApp(wrapper, new net.typeblog.shelter.services.IAppInstallCallback.Stub() {
                    @Override
                    public void callback(int result) {
                        MainActivity.endOperation();
                        android.app.Activity activity = getActivity();
                        if (activity == null) return;
                        activity.runOnUiThread(() -> {
                            if (!isAdded()) return;
                            if (result == android.app.Activity.RESULT_OK) {
                                vpnHelperFinish(app.packageName, label);
                            } else {
                                toast(getString(R.string.vpn_helper_clone_failed, label));
                            }
                        });
                    }
                });
            } catch (RemoteException | RuntimeException e) {
                MainActivity.endOperation();
                DebugLog.e("Could not clone " + app.packageName, e);
                toast(getString(R.string.vpn_helper_clone_failed, label));
            }
        }

        // The app is in the work profile: what is left is signing in there and keeping it on
        private void vpnHelperFinish(final String pkg, String label) {
            new AlertDialog.Builder(requireContext())
                    .setTitle(label)
                    .setMessage(getString(R.string.vpn_helper_next, label))
                    .setPositiveButton(R.string.vpn_helper_open, (dialog, which) -> {
                        Intent launch = new Intent(DummyActivity.PUBLIC_UNFREEZE_AND_LAUNCH);
                        launch.setComponent(new android.content.ComponentName(requireContext(), DummyActivity.class));
                        launch.putExtra("packageName", pkg);
                        try {
                            startActivity(launch);
                        } catch (RuntimeException e) {
                            toast(getString(R.string.work_profile_unreachable));
                        }
                    })
                    .setNeutralButton(R.string.vpn_helper_always_on, (dialog, which) -> {
                        Bundle args = new Bundle();
                        args.putString("package", pkg);
                        args.putBoolean("lockdown", false);
                        // While a kids mode keeps the filter on, only the owner may change the
                        // VPN: asOwner asks for the phone's lock
                        NetworkPlus.asOwner(this, ServiceCommands.SET_ALWAYS_ON_VPN, args, r -> {
                            if (!isAdded()) return;
                            if (succeeded(r)) toast(getString(R.string.vpn_helper_always_on_done, label));
                            updateVpnSummary();
                        });
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        private void updateVpnSummary() {
            Bundle result = call(ServiceCommands.LIST_VPN_APPS, null, false);
            String current = result != null ? result.getString("current") : null;
            if (result != null && result.getBoolean("blockActive")) {
                // Shelter holds the slot: say whether for its ad filter or its internet block
                Bundle block = call(ServiceCommands.GET_NET_BLOCK, null, false);
                String own = block == null ? "" : block.getString("shelterVpn", "");
                mVpnPref.setSummary(BlockVpnService.UP_FILTER.equals(own)
                        ? R.string.network_always_on_vpn_filter : R.string.network_always_on_vpn_block);
            } else if (current == null) {
                mVpnPref.setSummary(R.string.network_always_on_vpn_off);
            } else {
                // The app's name; the package name only if the work side could not tell it
                mVpnPref.setSummary(getString(result.getBoolean("lockdown")
                        ? R.string.network_always_on_vpn_on_lockdown
                        : R.string.network_always_on_vpn_on, result.getString("currentLabel", current)));
            }
        }

        private void chooseVpn() {
            Bundle result = call(ServiceCommands.LIST_VPN_APPS, null, true);
            if (!succeeded(result)) return;
            ArrayList<String> packages = result.getStringArrayList("packages");
            ArrayList<String> labels = result.getStringArrayList("labels");
            if (packages == null || packages.isEmpty()) {
                new AlertDialog.Builder(requireContext())
                        .setMessage(R.string.network_no_vpn_apps)
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
                return;
            }

            String[] items = new String[packages.size() + 1];
            items[0] = getString(R.string.network_always_on_vpn_off);
            for (int i = 0; i < packages.size(); i++) items[i + 1] = labels.get(i);
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.network_always_on_vpn)
                    .setItems(items, (dialog, which) -> {
                        if (which == 0) {
                            setVpn(null, false);
                        } else {
                            final String pkg = packages.get(which - 1);
                            new AlertDialog.Builder(requireContext())
                                    .setMessage(R.string.network_vpn_lockdown_question)
                                    .setPositiveButton(R.string.network_vpn_lockdown_yes,
                                            (d2, w2) -> setVpn(pkg, true))
                                    .setNegativeButton(R.string.network_vpn_lockdown_no,
                                            (d2, w2) -> setVpn(pkg, false))
                                    .show();
                        }
                    })
                    .show();
        }

        private void setVpn(String pkg, boolean lockdown) {
            Bundle args = new Bundle();
            args.putString("package", pkg);
            args.putBoolean("lockdown", lockdown);
            // While a kids mode keeps the filter on, only the owner may change the VPN: asOwner
            // asks for the phone's lock
            NetworkPlus.asOwner(this, ServiceCommands.SET_ALWAYS_ON_VPN, args, r -> {
                if (isAdded()) updateVpnSummary();
            });
        }

        private void updateCertSummary() {
            Bundle result = call(ServiceCommands.LIST_CA_CERTS, null, false);
            ArrayList<String> subjects = result != null ? result.getStringArrayList("subjects") : null;
            int count = subjects != null ? subjects.size() : 0;
            mCertPref.setSummary(count == 0 ? getString(R.string.network_ca_none)
                    : getResources().getQuantityString(R.plurals.network_ca_count, count, count));
        }

        private void showCerts() {
            Bundle result = call(ServiceCommands.LIST_CA_CERTS, null, true);
            if (!succeeded(result)) return;
            ArrayList<String> subjects = result.getStringArrayList("subjects");
            if (subjects == null || subjects.isEmpty()) {
                toast(getString(R.string.network_no_ca));
                return;
            }
            AlertDialog list = new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.network_installed_ca)
                    .setItems(subjects.toArray(new String[0]), null)
                    .setNegativeButton(R.string.network_remove_all_ca, (dialog, which) -> confirmRemoveCerts())
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            // The button that removes is red too
            android.widget.Button remove = list.getButton(AlertDialog.BUTTON_NEGATIVE);
            if (remove != null) remove.setTextColor(PlusDialogs.accentText(requireContext(), PlusDialogs.DANGER));
        }

        // Removing every certificate cannot be taken back here: the red window, as for the other
        // things that delete or remove (PlusPage.confirmDanger)
        private void confirmRemoveCerts() {
            if (!isAdded()) return;
            AlertDialog shown = PlusDialogs.card(requireContext(), R.drawable.ic_p_warning, PlusDialogs.DANGER,
                            getString(R.string.network_remove_all_ca_title), getString(R.string.network_remove_all_ca_confirm))
                    .setPositiveButton(R.string.network_remove_all_ca, (d, w) -> {
                        call(ServiceCommands.REMOVE_CA_CERTS, null, true);
                        updateCertSummary();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            PlusDialogs.danger(shown);
        }

        private void onCertPicked(Uri uri) {
            if (uri == null) return;
            byte[] data;
            try (InputStream in = requireContext().getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IllegalStateException("Cannot open the file");
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                // A certificate is a few kilobytes; refuse anything that clearly is not one
                while ((n = in.read(buffer)) > -1 && out.size() <= 256 * 1024) out.write(buffer, 0, n);
                data = out.toByteArray();
            } catch (Exception e) {
                toast(getString(R.string.command_failed, e.toString()));
                return;
            }
            if (data.length > 256 * 1024) {
                toast(getString(R.string.network_ca_too_large));
                return;
            }
            Bundle args = new Bundle();
            args.putByteArray("data", data);
            Bundle result = call(ServiceCommands.INSTALL_CA_CERT, args, true);
            if (succeeded(result)) {
                toast(getString(R.string.network_ca_installed, result.getString("subject")));
                updateCertSummary();
            }
        }
    }
}
