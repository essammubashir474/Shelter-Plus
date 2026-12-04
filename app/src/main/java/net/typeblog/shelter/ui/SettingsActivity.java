package net.typeblog.shelter.ui;

import android.os.Bundle;
import android.os.IBinder;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.IShelterService;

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
        if (binder == null || !binder.pingBinder()) {
            // Nothing in here works without the work profile; let MainActivity reconnect
            finish();
            return;
        }
        mServiceWork = IShelterService.Stub.asInterface(binder);

        setContentView(R.layout.activity_settings);
        setSupportActionBar(findViewById(R.id.settings_toolbar));
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);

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
        getSupportFragmentManager().addOnBackStackChangedListener(() -> {
            if (getSupportFragmentManager().getBackStackEntryCount() == 0 && isSettingsRoot) {
                setTitle(R.string.settings);
            }
        });
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.clear();
    }

    IShelterService getWorkService() {
        return mServiceWork;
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
