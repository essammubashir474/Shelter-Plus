package net.typeblog.shelter.ui;

import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;

// When someone else holds your phone (FeatSafety)
public class SafetyPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_safety;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_quarantine;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        text(screen, getString(R.string.hub_safety_desc));
    }
}
