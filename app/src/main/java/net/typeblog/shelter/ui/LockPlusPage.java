package net.typeblog.shelter.ui;

import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;

// Locking and unlocking the profile (FeatLock)
public class LockPlusPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_lockplus;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_quarantine;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        text(screen, getString(R.string.hub_lockplus_desc));
    }
}
