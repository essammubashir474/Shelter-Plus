package net.typeblog.shelter.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.util.DebugLog;

public class SettingsActivity extends AppCompatActivity
        implements PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {
    private IShelterService mServiceWork = null;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        // The pages talk to the work profile through a Binder handed over by MainActivity.
        // After the process has been killed that Binder is dead, and so would be every restored
        // page; start over from the root instead (see below).
        super.onCreate(null);

        Bundle extras = getIntent().getParcelableExtra("extras");
        IBinder binder = extras != null ? extras.getBinder("profile_service") : null;
        // Brought back by Android in a new process (from the recent apps) while Shelter's lock is
        // on: no check has passed here, so it goes through the main screen, which asks. Not while
        // Shelter's screens wait for a question's answer: this one stays hidden until it comes,
        // and is shown or closed then (AppLock.awaiting()); going through the main screen
        // meanwhile only sent it back here, again and again.
        boolean unchecked = net.typeblog.shelter.util.AppLock.isShelterLocked()
                && net.typeblog.shelter.util.AppLock.isAvailable(this)
                && !net.typeblog.shelter.util.AppLock.passedHere()
                && !net.typeblog.shelter.util.AppLock.awaiting();
        if (binder == null || !binder.pingBinder() || unchecked) {
            // Nothing in here works without the work profile; let MainActivity reconnect, and
            // open the page asked for once it has
            if (binder != null) {
                reconnect(requestedPage(), requestedArgs());
            } else {
                finish();
            }
            return;
        }
        mServiceWork = IShelterService.Stub.asInterface(binder);
        // The language may have been changed while this window was open (it is then recreated):
        // the work copy follows (Android 13+)
        if (savedInstanceState != null) net.typeblog.shelter.util.AppLocales.pushToWork(this, mServiceWork);

        setContentView(R.layout.activity_settings);
        setSupportActionBar(findViewById(R.id.settings_toolbar));
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        // The title is shown by a view of our own, which can take two lines (onTitleChanged())
        getSupportActionBar().setDisplayShowTitleEnabled(false);
        TextView title = findViewById(R.id.settings_title);
        ViewCompat.setAccessibilityHeading(title, true);
        title.setText(getTitle());

        // The same activity also hosts pages that are opened directly, such as the one for
        // managing a single work app
        Fragment root;
        if ("manage".equals(getIntent().getStringExtra("page"))) {
            root = new AppManageFragment();
            Bundle args = new Bundle();
            args.putString("package", getIntent().getStringExtra("package"));
            args.putString("label", getIntent().getStringExtra("label"));
            root.setArguments(args);
        } else if (getIntent().getStringExtra("page") != null) {
            // A page opened directly, for example from the Plus tab
            root = getSupportFragmentManager().getFragmentFactory()
                    .instantiate(getClassLoader(), getIntent().getStringExtra("page"));
            root.setArguments(getIntent().getBundleExtra("args"));
        } else {
            root = new SettingsFragment();
        }
        final boolean isSettingsRoot = root instanceof SettingsFragment;
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.settings_container, root)
                .commit();
        // Rebuilt by Android in this process (a new theme or language): back on the page that was
        // open, not on the first one (only our own key is kept, see onSaveInstanceState())
        String openPage = savedInstanceState != null ? savedInstanceState.getString(STATE_PAGE) : null;
        if (openPage != null) {
            try {
                Fragment page = getSupportFragmentManager().getFragmentFactory().instantiate(getClassLoader(), openPage);
                page.setArguments(savedInstanceState.getBundle(STATE_PAGE_ARGS));
                getSupportFragmentManager().beginTransaction()
                        .replace(R.id.settings_container, page)
                        .addToBackStack(null)
                        .commit();
            } catch (RuntimeException e) {
                DebugLog.e("SettingsActivity: could not open " + openPage + " again", e);
            }
        }
        getSupportFragmentManager().addOnBackStackChangedListener(() -> {
            if (getSupportFragmentManager().getBackStackEntryCount() == 0 && isSettingsRoot) {
                setTitle(SettingsFragment.title(this));
            }
            invalidateOptionsMenu();
        });
    }

    private static final String STATE_PAGE = "plus_open_page";
    private static final String STATE_PAGE_ARGS = "plus_open_page_args";

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.clear();
        // The page opened on top of the first one, to open it again (onCreate())
        if (getSupportFragmentManager().getBackStackEntryCount() > 0) {
            Fragment page = getSupportFragmentManager().findFragmentById(R.id.settings_container);
            if (page != null) {
                outState.putString(STATE_PAGE, page.getClass().getName());
                if (page.getArguments() != null) outState.putBundle(STATE_PAGE_ARGS, new Bundle(page.getArguments()));
            }
        }
    }

    // The answers of system screens a page opened (a certificate or file picked, a place to save
    // to). Not once Shelter's lock closed this window on the way back (it asks again): someone
    // else may have picked it. Back from such a screen on Android 14 and later, they wait a
    // moment for a screen-off Android may still hand over (AppLock.holdResults()).
    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        if (isFinishing() || isDestroyed()) return;
        long hold = net.typeblog.shelter.util.AppLock.holdResults();
        if (hold > 0) {
            mHandler.postDelayed(() -> {
                if (!isFinishing() && !isDestroyed()) super.onActivityResult(requestCode, resultCode, data);
            }, hold);
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        if (isFinishing() || isDestroyed()) return;
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    IShelterService getWorkService() {
        return mServiceWork;
    }

    // Pages set the title with setTitle(): show it in the title bar, whole where it fits
    @Override
    protected void onTitleChanged(CharSequence title, int color) {
        super.onTitleChanged(title, color);
        TextView view = findViewById(R.id.settings_title);
        if (view != null) view.setText(title);
    }

    // ---- the link to the work profile died ----
    // The pages talk to the work profile through one Binder, handed over by MainActivity. It dies
    // with the work profile's process: an emergency cold lock (panic, border, repair, the duress
    // code, a panic app) restarts the work profile, for example. A new link can only come from
    // the work profile itself, as an activity result (DummyActivity.START_SERVICE), and the main
    // screen sets up much more around it (KillerService, the app lists, the log). So this window
    // closes and the main screen reconnects, which asks for the work PIN if needed, and then
    // opens the page that was showing again (MainActivity.reopenPage()).

    private final android.os.Handler mHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean mWorkLost = false;

    @Override
    protected void onResume() {
        super.onResume();
        // The work profile may have restarted while this window was in the background
        if (mServiceWork != null && !mWorkLost && !mServiceWork.asBinder().pingBinder()) workLost();
    }

    // A page found the link dead (WorkSettingsFragments.Base.workLost()). Any thread; once only.
    void workLost() {
        // After the current click has been handled: the page may still be busy with its answer
        mHandler.post(() -> {
            if (mWorkLost || isFinishing() || isDestroyed()) return;
            // The page on screen, with what it was opened with (a single section, an app...)
            Fragment page = getSupportFragmentManager().findFragmentById(R.id.settings_container);
            if (page != null) {
                Bundle args = page.getArguments();
                reconnect(page.getClass().getName(), args == null ? null : new Bundle(args));
            } else {
                reconnect(requestedPage(), requestedArgs());
            }
        });
    }

    // Close this window, have the main screen connect again and open this page again
    private void reconnect(String page, @Nullable Bundle args) {
        mWorkLost = true;
        DebugLog.d("SettingsActivity: the link to the work profile is dead, reconnecting for " + page);
        MainActivity.reopenPage(page, args);
        Toast.makeText(this, R.string.work_profile_reconnecting, Toast.LENGTH_LONG).show();
        if (isTaskRoot()) {
            // The main screen is gone already (it closes itself in the background): start it.
            // Otherwise it is right below this window, and connects again by itself once it is
            // back in front and finds its own link dead (MainActivity.onResume()). Starting it
            // from here would clear it from under itself, and its end would stop the services
            // the new one just connected to.
            Intent main = new Intent(this, MainScreenActivity.class);
            main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(main);
        }
        finish();
    }

    // The page this window was opened for (see onCreate())
    private String requestedPage() {
        if ("manage".equals(getIntent().getStringExtra("page"))) return AppManageFragment.class.getName();
        String page = getIntent().getStringExtra("page");
        return page != null ? page : SettingsFragment.class.getName();
    }

    @Nullable
    private Bundle requestedArgs() {
        if ("manage".equals(getIntent().getStringExtra("page"))) {
            Bundle args = new Bundle();
            args.putString("package", getIntent().getStringExtra("package"));
            args.putString("label", getIntent().getStringExtra("label"));
            return args;
        }
        return getIntent().getBundleExtra("args");
    }

    @Override
    public boolean onPreferenceStartFragment(@NonNull PreferenceFragmentCompat caller, @NonNull Preference pref) {
        if (pref.getFragment() == null) return false;
        Fragment fragment = getSupportFragmentManager().getFragmentFactory()
                .instantiate(getClassLoader(), pref.getFragment());
        fragment.setArguments(pref.getExtras());
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.settings_container, fragment)
                .addToBackStack(null)
                .commit();
        return true;
    }

    // Push a page on top of the current one
    void openPage(Fragment fragment) {
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.settings_container, fragment)
                .addToBackStack(null)
                .commit();
    }

    // Shelter Plus: search across all settings (feature 86)
    @Override
    public boolean onCreateOptionsMenu(android.view.Menu menu) {
        android.view.MenuItem search = menu.add(0, R.id.settings_menu_search, 0, R.string.search_settings_title);
        search.setIcon(R.drawable.ic_search_tinted_24dp);
        search.setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(android.view.Menu menu) {
        android.view.MenuItem search = menu.findItem(R.id.settings_menu_search);
        if (search != null) {
            search.setVisible(!(getSupportFragmentManager().findFragmentById(R.id.settings_container) instanceof SearchPage));
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull android.view.MenuItem item) {
        if (item.getItemId() == R.id.settings_menu_search) {
            openPage(new SearchPage());
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public boolean onSupportNavigateUp() {
        if (getSupportFragmentManager().getBackStackEntryCount() > 0) {
            getSupportFragmentManager().popBackStack();
        } else {
            finish();
        }
        return true;
    }
}
