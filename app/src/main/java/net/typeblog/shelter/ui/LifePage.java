package net.typeblog.shelter.ui;

import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;

// Contacts, files, two numbers, gig work and families (FeatLife)
public class LifePage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_life;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_dual;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        text(screen, getString(R.string.hub_life_desc));
    }
}
