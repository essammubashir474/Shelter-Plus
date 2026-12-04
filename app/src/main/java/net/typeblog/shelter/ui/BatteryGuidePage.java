package net.typeblog.shelter.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;

import java.util.Locale;

// Battery settings per phone maker, so the system does not stop work apps (feature 39)
public class BatteryGuidePage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.notif_battery;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_notifications;
    }

    static int brandText() {
        String m = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.ROOT);
        if (m.contains("honor") || m.contains("huawei")) return R.string.battery_honor;
        if (m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")) return R.string.battery_xiaomi;
        if (m.contains("samsung")) return R.string.battery_samsung;
        if (m.contains("oppo") || m.contains("realme") || m.contains("oneplus")) return R.string.battery_oppo;
        if (m.contains("vivo") || m.contains("iqoo")) return R.string.battery_vivo;
        if (m.contains("google")) return R.string.battery_pixel;
        return R.string.battery_other;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        text(screen, getString(R.string.battery_intro));
        PreferenceCategory yours = section(screen, getString(R.string.battery_your_phone, Build.MANUFACTURER));
        text(yours, getString(brandText()));
        PreferenceCategory open = section(screen, R.string.battery_open);
        item(open, R.string.battery_open_optimization, R.string.battery_open_optimization_desc, R.drawable.ic_p_battery, () -> {
            expectReturn();
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (RuntimeException e) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        });
        item(open, R.string.battery_open_app_info, R.string.battery_open_app_info_desc, R.drawable.ic_p_settings, () -> {
            expectReturn();
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + requireContext().getPackageName())));
        });
        item(open, R.string.battery_open_work_apps, R.string.battery_open_work_apps_desc, R.drawable.ic_p_work, null);
    }
}
