package net.typeblog.shelter.ui;

import net.typeblog.shelter.R;

// Symbols that the common icon set (C14 of the fix list) brings: ic_p_sim_card, ic_p_usb,
// ic_p_dialpad, ic_p_build, ic_p_keyboard, ic_p_fingerprint, ic_p_camera, ic_p_location and
// ic_p_key. Until that set is merged, each points at the nearest symbol there is; once it is in,
// point each one at its own symbol (or use the symbols directly and delete this class).
final class WaitingIcons {
    private WaitingIcons() {
    }

    // "The SIM card is removed" (Emergencies, Theft and seizure): ic_p_sim_card
    static final int SIM_CARD = R.drawable.ic_p_sms;
    // "A computer is connected" (Emergencies, Theft and seizure): ic_p_usb
    static final int USB = R.drawable.ic_p_android;
    // "Open Shelter by dialling a code" (Emergencies): ic_p_dialpad
    static final int DIALPAD = R.drawable.ic_p_apps;
    // Repair-shop mode (Emergencies): ic_p_build
    static final int BUILD = R.drawable.ic_p_settings;
    // Keyboards (Who can see in, Apps that can see in): ic_p_keyboard
    static final int KEYBOARD = R.drawable.ic_p_settings;
    // "Fingerprint check" (Lock and pause): ic_p_fingerprint
    static final int FINGERPRINT = R.drawable.ic_p_lock;
    // "Switch off the camera" (Privacy and restrictions): ic_p_camera
    static final int CAMERA = R.drawable.ic_p_visibility;
    // "Switch off location" (Privacy and restrictions): ic_p_location
    static final int LOCATION = R.drawable.ic_p_language;
    // Certificates (Internet and ads): ic_p_key
    static final int KEY = R.drawable.ic_p_lock;
}
