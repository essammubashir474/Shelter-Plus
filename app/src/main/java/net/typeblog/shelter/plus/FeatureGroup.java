package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import java.util.Collections;
import java.util.Set;

// One group of Shelter Plus features (see Features). Every method has a do-nothing default, so a
// group only overrides what it needs. Commands of a group are reachable from Shelter's own pages
// (PlusPage.work(...)) and from automation apps (plus/Api.java, docs/AUTOMATION.md) alike.
public abstract class FeatureGroup {
    // Work profile: answer a command, or return null if it is not one of this group's
    public Bundle handleWork(Context context, String method, Bundle args) {
        return null;
    }

    // Personal profile: answer a command (method names start with "main."), or return null.
    // The context is an Activity when the command came from an automation app.
    public Bundle handleMain(Context context, String method, Bundle args) {
        return null;
    }

    // Commands that can delete data, weaken protection or expose private data: refused to
    // automation apps unless the user allowed such commands
    public Set<String> dangerousCommands() {
        return Collections.emptySet();
    }

    // Commands that wake (unfreeze, unpause, unlock) work apps: behind Shelter's app lock
    public Set<String> wakingCommands() {
        return Collections.emptySet();
    }

    // Work profile watcher (AutomationService): does this group need it to run?
    public boolean wantsWatcher() {
        return false;
    }

    // Work profile watcher, every few seconds while it runs
    public void onTick(Context context, long now) {
    }

    // Work profile watcher: the set of work apps on screen changed
    public void onScreenChanged(Context context, Set<String> onScreen) {
    }

    // Work profile watcher: a work app left the screen
    public void onAppLeft(Context context, String pkg) {
    }

    // Both profiles: after a reboot, an update or a clock change; set alarms again
    public void onReschedule(Context context) {
    }

    // Both profiles: an alarm or broadcast sent to PlusReceiver with an action of this group.
    // Return true if it was handled.
    public boolean onAlarm(Context context, String action, Intent intent) {
        return false;
    }
}
