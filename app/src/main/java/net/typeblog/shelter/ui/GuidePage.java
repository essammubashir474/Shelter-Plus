package net.typeblog.shelter.ui;

import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;

// Regions, set-up and trust (FeatGuide)
public class GuidePage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_guide;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_help;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        text(screen, getString(R.string.hub_guide_desc));
    }
}
