package net.typeblog.shelter.plus;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Collections;
import java.util.Set;

// One group of Shelter Plus features (see Features). Every method has a do-nothing default, so a
// group only overrides what it needs, and the app behaves as before until it does. Commands of a
// group are reachable from Shelter's own pages (PlusPage.work(...)) and from automation apps
// (plus/Api.java, docs/AUTOMATION.md) alike.
//
// Rules for every hook below:
// - Shelter calls each group in turn (the order of Features.GROUPS) and catches what a group
//   throws (RuntimeException), so one broken group cannot stop the others. Still, do not throw on
//   purpose: a hook that throws counts as "not handled", except where its comment says
//   otherwise (onAlarm: handled; isDangerous / wakesApps: the stricter answer). handleWork and
//   handleMain are not wrapped: a throw there reaches the caller.
// - "Main thread" hooks must return within a few milliseconds. Put anything slower (disk, network,
//   Shizuku, package lists) on a thread of your own.
// - Work side = the Shelter inside the work profile (Utility.isProfileOwner(context) is true).
//   Personal side = the Shelter in the personal profile. A hook says where it is called; a hook
//   called "in both profiles" must check the side itself.
public abstract class FeatureGroup {

    // ==== commands ====

    // Work profile: answer a command, or return null if it is not one of this group's.
    // Must return null for every command that is not the group's own: groups are asked in turn,
    // and the first answer that is not null wins.
    public Bundle handleWork(Context context, String method, Bundle args) {
        return null;
    }

    // Personal profile: answer a command (method names start with "main."), or return null.
    // The context is an Activity when the command came from an automation app (CommandActivity),
    // except for slowCommands(), which get the Application. args may be null when Shelter's own
    // pages call Features.handleMain directly.
    public Bundle handleMain(Context context, String method, Bundle args) {
        return null;
    }

    // Commands that can delete data, weaken protection or expose private data: refused to
    // automation apps unless the user allowed such commands ("Allow commands that can delete or
    // expose data"). Only the command name counts here; see isDangerous() for rules that look at
    // the arguments.
    public Set<String> dangerousCommands() {
        return Collections.emptySet();
    }

    // Commands that wake (unfreeze, unpause, unlock) work apps: they are behind Shelter's app lock
    // when an automation app sends them. Only the name counts here; see wakesApps() below.
    public Set<String> wakingCommands() {
        return Collections.emptySet();
    }

    // Argument-aware version of dangerousCommands(): is this request dangerous? The default asks
    // dangerousCommands(). Override it to make, for example, "on=false" dangerous and "on=true"
    // or a plain read normal.
    // - Called by Api.access for every automation request, for every command (core ones too), on
    //   the PERSONAL side (CommandActivity) and again on the work side (DummyActivity) for work
    //   commands. Decide from method and args only: do not read settings of one profile, because
    //   the other profile must come to the same answer.
    // - args are the request's arguments after Api.argsFrom (never null): "true"/"false" text is
    //   already a Boolean, plain whole numbers are Integer (Long from 10 digits on), except for
    //   the names in textArgs(). Treat anything unexpected (a missing argument, a wrong type) as
    //   the dangerous case: return true when in doubt.
    // - Groups can only add: a command is dangerous if the core or any group says so.
    // - Called on the main thread; must be quick and must not change anything.
    public boolean isDangerous(String method, Bundle args) {
        return dangerousCommands().contains(method);
    }

    // Argument-aware version of wakingCommands(): does this request wake work apps (and so need
    // Shelter's app lock)? The default asks wakingCommands(). The same rules as isDangerous():
    // personal side (CommandActivity, before the work side is asked), method and args only,
    // never null args, main thread, no side effects, return true when in doubt. Groups can only
    // add to what the core says.
    public boolean wakesApps(String method, Bundle args) {
        return wakingCommands().contains(method);
    }

    // Commands of this group that only the owner may send while a kids mode is on. Your
    // handleWork must refuse them itself with PlusCommands.kidsLocked(context, args, message),
    // which lets them through when "owner" is set. Listing them here makes CommandActivity ask
    // for the phone's lock ("Kids mode is on: unlock to make this change") when an automation
    // app sends one in a kids mode, and send it again on the owner's behalf, as for
    // plus.modePut. Without it the automation app only gets the refusal (kidsLocked=true).
    // Shelter's own pages use PlusPage.asOwner for the same. Only the name counts, and while the
    // personal side knows a kids mode is on it asks before sending: so only list commands that
    // are refused in a kids mode whatever their arguments (not ones whose reads stay open).
    // Personal side, main thread: return a constant set.
    public Set<String> kidsOwnerCommands() {
        return Collections.emptySet();
    }

    // Argument names that must stay text when an automation app sends them (Api.argsFrom would
    // otherwise turn "0123" into the number 123 and "true" into a Boolean). Merged with the core
    // list (Api.TEXT_ARGS). The names count for every command of every group, so only add names
    // that are text wherever they are used. Names Shelter treats as switches (on, enabled,
    // frozen, suspended, soft, all, value) cannot be made text and are ignored here.
    // Read on the personal side for each automation request: return a constant set.
    public Set<String> textArgs() {
        return Collections.emptySet();
    }

    // Personal side: "main." commands that take long (key derivation, network, big files).
    // When an automation app sends one, CommandActivity runs handleMain on a thread of its own
    // and sends the answer when it returns, instead of blocking the screen's main thread.
    // - context is then the Application, not an Activity: do not show dialogs or start
    //   activities that need an Activity from such a command.
    // - handleMain must still return the final answer (not "started"); it may take up to about a
    //   minute. The automation app gets the answer even if Android recreates the screen meanwhile.
    // - Only affects automation requests; Shelter's own pages call Features.handleMain directly
    //   and choose their own thread.
    public Set<String> slowCommands() {
        return Collections.emptySet();
    }

    // ==== the work profile's watcher (services/AutomationService + Watch) ====
    //
    // The watcher is a foreground service in the work profile ("Shelter is watching..."
    // notification). It runs while any feature needs it: a core feature, or a group whose
    // wantsWatcher() or wantsForeground() is true. When the answer of either changes, call
    // Watch.sync(context) so the service starts, stops or picks up the change.
    //
    // What it does, exactly:
    // - Fast look, every 4 seconds while the screen is on, only when some feature needs the
    //   foreground (a core feature, or any group's wantsForeground()) AND the work profile's
    //   Shelter has usage access. Each look calls, in this order: onAppLeft (for each work app
    //   that was on screen at the previous look and is not now), onScreenChanged (always, with
    //   the full current set, even when nothing changed), then onTick for every group.
    // - Screen off: one last look, then onAppLeft for every app that was on screen and
    //   onScreenChanged with an empty set. No fast looks until the screen is on again.
    // - Slow tick, about once a minute (60 s) while the watcher runs and the screen is on: onTick
    //   for each group whose wantsWatcher() or wantsForeground() is true, but only if no fast
    //   look has ticked in the last 55 seconds. It needs no usage access. While the screen is off
    //   it pauses, unless a group's wantsTicksWhileScreenOff() is true; even then Shelter takes
    //   no wake lock, so in deep sleep the ticks wait until the phone wakes. Use an alarm
    //   (Plus.setAlarm) when something must happen at an exact time.
    // So: a group whose wantsWatcher() is true gets onTick at least about once a minute while
    // the screen is on; every 4 seconds when the foreground is being watched. Do not count on
    // ticks when neither wantsWatcher() nor wantsForeground() is true. Everything here runs on
    // the main thread of the work profile's process.

    // Work profile: does this group need the watcher service running (for onTick, for
    // onPackageAdded / onPackageRemoved, or just to keep the process alive)?
    public boolean wantsWatcher() {
        return false;
    }

    // Work profile: does this group need to know which work app is on screen (onScreenChanged,
    // onAppLeft, and onTick every 4 seconds)? Needs usage access in the work profile; without it
    // only the slow tick runs. Starts the watcher by itself (no need to also return true from
    // wantsWatcher()).
    public boolean wantsForeground() {
        return false;
    }

    // Work profile: whenever wantsWatcher() or wantsForeground() is true, add the title
    // (R.string) of each setting that is the reason, as its page shows it. The watcher's
    // notification names them, so the user knows what to switch off to be rid of it.
    public void watcherReasons(java.util.Set<Integer> titles) {
    }

    // Work profile: keep the slow tick (about once a minute) going while the screen is off.
    // Costs battery: only return true while a feature really needs it.
    public boolean wantsTicksWhileScreenOff() {
        return false;
    }

    // Work profile, main thread: see the cadence above. now = System.currentTimeMillis().
    // Called for every group on the fast look, so check your own settings first.
    public void onTick(Context context, long now) {
    }

    // Work profile, main thread: the work apps on screen, after every fast look (every 4 s, also
    // when nothing changed: compare with what you saw last time), and an empty set when the
    // screen goes off.
    public void onScreenChanged(Context context, Set<String> onScreen) {
    }

    // Work profile, main thread: a work app left the screen (it was on screen at the previous
    // look and is not any more, or the screen went off while it was on screen).
    public void onAppLeft(Context context, String pkg) {
    }

    // Work profile, main thread: an app was installed (replacing = false) or updated
    // (replacing = true) in the work profile. Called for every group, whatever strict start or
    // other settings say, after Shelter's own handling of new apps (strict start).
    // - Only while the watcher service runs (return true from wantsWatcher() if you need this).
    //   Apps installed while it does not run are never reported; catch up yourself if needed
    //   (for example with PackageManager.getChangedPackages in onProcessStart or onTick).
    // - Not called when an app is unfrozen (Android announces that as "added" too). An app
    //   frozen and unfrozen while the watcher was starting may rarely be reported as new: make
    //   the handling safe to run twice.
    // - Apps cloned into the work profile count as installed.
    public void onPackageAdded(Context context, String pkg, boolean replacing) {
    }

    // Work profile, main thread: an app was uninstalled from the work profile. Same limits as
    // onPackageAdded (only while the watcher runs). Not called for updates or when an app is
    // frozen (Android announces freezing as "removed" too).
    public void onPackageRemoved(Context context, String pkg) {
    }

    // Both profiles: the names of this group's settings (Plus.store()) that keep something for
    // single apps, so that Shelter forgets an app once it is uninstalled (plus/AppLeftovers).
    // Otherwise the settings come back, unseen, when the app is installed again.
    // - Check the side with Utility.isProfileOwner(context): only list settings kept on this side
    //   about apps of this side (never a list of the other profile's apps).
    // - Shelter takes the app out of each of them when Android says it was fully removed from
    //   this profile, data and all (not for an update; not when it is frozen or paused, such
    //   apps are still installed; not when it is archived or uninstalled with "keep app data"),
    //   whether the watcher runs or not. Once, after the update that brought this, it also took
    //   out every app they named that was no longer installed.
    // - A name is a JSON list of package names (Plus.putSet: the package is taken out), a JSON
    //   object whose keys are package names (Plus.putObject: the key is removed), or a prefix
    //   ending with "*" (the setting "<prefix><package>" is removed). Entries that are not plain
    //   package names ("kind:package") are never matched; nothing else is touched. Do whatever
    //   else the removal needs (alarms, policies) in onPackageRemoved.
    // - Any thread: return a constant set, quickly.
    public Set<String> appSettings(Context context) {
        return Collections.emptySet();
    }

    // ==== alarms, broadcasts and starts ====

    // Both profiles, main thread: after a reboot, an update or a clock / time zone change. Set
    // your alarms again.
    public void onReschedule(Context context) {
    }

    // Both profiles: an alarm or broadcast sent to PlusReceiver with an action of this group.
    // Return true if it was handled. Main thread, unless the action is in asyncAlarms().
    // A group that throws counts as having handled it (nothing else is asked).
    public boolean onAlarm(Context context, String action, Intent intent) {
        return false;
    }

    // Both profiles: PlusReceiver actions whose onAlarm needs more time than a broadcast gets on
    // the main thread (Shizuku, network, waiting for Android). For these PlusReceiver calls
    // goAsync() and runs Features.onAlarm on a thread of its own. Shelter lets the broadcast go
    // when onAlarm returns, or after 40 seconds at the latest (8 seconds for a broadcast that was
    // sent as a foreground broadcast). After that limit Android may stop the process at any
    // moment, so write down progress and let a later alarm finish the job. context is then the
    // Application. Return a constant set.
    public Set<String> asyncAlarms() {
        return Collections.emptySet();
    }

    // Both profiles, main thread: once per process, at the end of ShelterApplication.onCreate
    // (after Shelter's own set-up), whatever started the process (a screen, a service, an alarm,
    // a broadcast). Re-register listeners a restarted process has lost here. context is the
    // Application. Must be cheap: every start of the app waits for it. Check the side with
    // Utility.isProfileOwner(context). If the profile's storage is still locked (before the first
    // unlock after a reboot) the call waits until it is unlocked.
    public void onProcessStart(Context context) {
    }

    // ==== the work profile's policies ====

    // Work profile: Shelter has just re-applied its own policies, and may have wiped yours.
    // Called at the end of Utility.enforceWorkProfilePolicies (after it cleared every
    // cross-profile intent filter and added Shelter's own back) and at the end of
    // ProfilePolicies.applyAll (which re-applies the user's switches: restrictions, caller ID,
    // camera, screenshots, lock-screen notifications...). Put back your own cross-profile intent
    // filters and policies here.
    // - Called often: every time Shelter's work side opens a screen (each open of Shelter, tile,
    //   shortcut, automation command), usually twice in a row. Keep it to a few quick calls and
    //   skip what is already in place. It must be safe to call any number of times.
    // - Any thread (main thread, or a binder thread of ShelterService). context may be an
    //   Activity, a Service or the Application: keep context.getApplicationContext() if you hold
    //   on to it.
    // - Calls that would enforce the policies again from inside this hook (for example
    //   ProfilePolicies.set of a sharing switch) do not call it again.
    // - Also called after ProfilePolicies.set(...) of the caller ID switch (BLOCK_CALLER_ID), which
    //   rewrites Android's caller ID list as a whole. Not called after set(...) of another single
    //   switch that is not about sharing or links (for example BLOCK_CAMERA): put your policy
    //   back yourself if you change one.
    // - Lock-screen flags (setKeyguardDisabledFeatures): Shelter only sets or clears its own bit
    //   (KEYGUARD_DISABLE_UNREDACTED_NOTIFICATIONS) and keeps the others. Do the same: read the
    //   flags, change only your bits.
    public void onPoliciesEnforced(Context context) {
    }

    // ==== the link from the work profile (Link.java) ====

    // Personal side: the work profile sent something over the link (Link.send(kind, data)) of a
    // kind Shelter's core does not know. Return true if it is yours: the first group that returns
    // true wins. data is never null. Runs on a binder thread while the work side waits for the
    // answer: return quickly, and post to the main thread for anything that touches the screen.
    // The core kinds (notification, notification_removed, state, api_event, personal_apps) never
    // arrive here. Use kinds that start with your group's name. context is the Application.
    // (Named handleLinkEvent, not onLinkEvent: FeatAuto and FeatNotify already have methods of
    // that name with other return types.)
    public boolean handleLinkEvent(Context context, String kind, Bundle data) {
        return false;
    }

    // ==== work notifications (WorkNotificationService) ====

    // Work profile, main thread: a work app posted or updated a notification. Called before
    // Shelter's own handling (mute, break-through, digest, after-hours answer, history, watch
    // relay), and after the passive note the incoming-call check keeps. Return true to take it
    // over: Shelter's own handling then skips it completely. The first group that returns true
    // wins. Shelter's own notifications are never passed here. Needs notification access in the
    // work profile. service is the listener (to cancel or snooze notifications).
    public boolean onNotificationPosted(Context context, StatusBarNotification sbn,
                                        NotificationListenerService service) {
        return false;
    }

    // Work profile, main thread: a notification of a work app is gone (removed by the app, the
    // user or Shelter). Every group is told. Shelter's own notifications are not passed here.
    public void onNotificationRemoved(Context context, StatusBarNotification sbn,
                                      NotificationListenerService service) {
    }

    // ==== Shelter's main screen ====

    // Personal side, main thread: Shelter's main screen came to the front, after the user passed
    // Shelter's own lock (if one is set) and only once the work profile is set up. At most once a
    // minute for all groups together. The activity is MainActivity: use it to start work
    // commands quietly (for example a background sync), but keep it quick and do not hold on to
    // it.
    public void onMainOpened(Activity activity) {
    }
}
