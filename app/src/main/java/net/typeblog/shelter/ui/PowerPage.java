package net.typeblog.shelter.ui;

import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;

// Automation, home screen and power users (FeatAuto)
public class PowerPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_power;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_automation;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        text(screen, getString(R.string.hub_power_desc));
    }
}
