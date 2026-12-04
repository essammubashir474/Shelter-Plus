package net.typeblog.shelter.ui;

import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;

// Who can see into the profile (FeatExposure)
public class ExposurePage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_exposure;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_work;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        text(screen, getString(R.string.hub_exposure_desc));
    }
}
