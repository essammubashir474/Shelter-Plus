package net.typeblog.shelter.util;

import android.app.Activity;
import android.app.Application;
import android.app.KeyguardManager;
import android.content.Context;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.RequiresApi;

import net.typeblog.shelter.R;

// Asks for the fingerprint, face or screen lock of the phone before Shelter shows its contents
// or opens a work app. This is the phone's own check; Shelter never sees or stores anything.
public class AppLock {
    public static final String PREF_LOCK_SHELTER = "lock_shelter";
    public static final String PREF_LOCK_LAUNCH = "lock_launch";

    // After a successful check, do not ask again for this long
    private static final long GRACE_PERIOD = 60 * 1000;
    private static volatile long sLastUnlock = 0;
    // How long the phone had slept when that check passed (slept())
    private static volatile long sSleptAtUnlock = 0;

    public static boolean isShelterLocked() {
        return LocalStorageManager.getInstance().getBoolean(PREF_LOCK_SHELTER, false);
    }

    public static boolean isLaunchLocked() {
        return LocalStorageManager.getInstance().getBoolean(PREF_LOCK_LAUNCH, false);
    }

    // The owner is here without a check, for example right after they set up the work profile
    // (Android's own screens take over a minute; asking then, twice, only got in the way)
    public static void ownerPresent() {
        noteUnlock(false);
    }

    // real: the phone's own check passed (not only "the owner is here")
    private static void noteUnlock(boolean real) {
        long now = SystemClock.elapsedRealtime();
        sSleptAtUnlock = slept();
        sWallAtUnlock = System.currentTimeMillis();
        sLastUnlock = now;
        if (real) {
            sRealCheckAt = now;
            sSleptAtRealCheck = slept();
            sMustAsk = false;
        }
        watchGrace();
    }

    // The same clock time as sLastUnlock (for Android's usage records, screenOffSince())
    private static volatile long sWallAtUnlock = 0;

    // A check of the phone's own passed for a question Shelter asked before its process was
    // restarted (Android 9's screen-lock check, ConfirmCredentialActivity): the person is the owner,
    // and hears about failed attempts meanwhile, as after any check that passed. once: the
    // question was for one thing only (authenticateOnce()): it lets nothing else through.
    public static void confirmedElsewhere(Context context, boolean once) {
        if (once) {
            endPasses();
            return;
        }
        noteUnlock(true);
        net.typeblog.shelter.plus.SafetyMain.onOwner(context.getApplicationContext());
    }

    // A check for one thing only, which lets nothing else through after it: no minute without
    // questions, nor a free pass for Shelter's own screens. A parent approving more time on a
    // child's phone must not open Shelter for the child a moment later. Whatever the answer
    // finds (the screen that asked may be gone meanwhile, turned or rebuilt), and after an
    // earlier free minute too: the phone goes back to the child. That ends the passes of this
    // profile's side of Shelter: a work app's limit is approved in the work profile, whose
    // Shelter cannot reach the personal side's.
    // Nor does it count as the owner's own check: the intruder alerts wait for that one (the
    // child, who gets the phone back, could swipe them away unseen). No check possible here (no
    // screen lock, or it could not be shown): refused, unlike the owner's own lock.
    public static void authenticateOnce(Activity activity, String title, Runnable onSuccess, Runnable onFailure) {
        ask(activity, title, onSuccess, onFailure, onFailure, true, false);
    }

    // After a check for one thing only passed: the minute without questions, a carry-over and the
    // return to Shelter's screens left open within the minute all ask again
    private static void endPasses() {
        sLastUnlock = 0;
        sCarryOver = 0;
        if (sShown == 0 && sAwaySince != 0) sScreenWentOff = true;
    }

    // For a screen that hands its question on when Android rebuilds it (CommandActivity): the
    // answers come even after the screen that asked is gone, and must find the screen that took
    // over themselves. Returns the question (isOpen()), or null if none was needed (no check is
    // possible on this phone: let through at once).
    public static Object authenticateHandedOn(Activity activity, String title, Runnable onSuccess, Runnable onFailure,
                                              Runnable onInterrupted) {
        return ask(activity, title, onSuccess, onFailure, onInterrupted, false, true);
    }

    // The question is still up, or its answer is on its way (main thread)
    public static boolean isOpen(Object question) {
        Object[] q = question == null ? null : sQuestions.get(question);
        return q != null && SystemClock.elapsedRealtime() - (Long) q[0] < QUESTION_TIMEOUT;
    }

    // On the elapsed clock: setting the phone's date back must not skip the lock. Not after the
    // phone slept meanwhile (the screen was off), not while a screen-off Android may still hand
    // over is possible (graceBroken()), and not once the lock must ask again (sMustAsk).
    public static boolean recentlyUnlocked() {
        long at = sLastUnlock;
        return at > 0 && SystemClock.elapsedRealtime() - at < GRACE_PERIOD && !sleptSince(sSleptAtUnlock)
                && !graceBroken() && !sMustAsk;
    }

    // When the phone's own check last passed (elapsed time; 0: never in this process), and how
    // long the phone had slept then (slept())
    private static long sRealCheckAt = 0;
    private static long sSleptAtRealCheck = 0;
    // A screen-off was heard only after Shelter's screens were let back (lateScreenOff()): no
    // free pass (grace, carry-over, a rebuilt screen, an open settings window) until a real check
    private static volatile boolean sMustAsk = false;

    // ---- the grace and Android 14's held-back broadcasts ----
    // Android 14 and later hold the screen-off broadcast back while Shelter's process is cached
    // (in the background with nothing running), and hand it over only after Shelter is back in
    // front: a shortcut or tile tapped then would still find the grace. So the grace holds only
    // while the process kept running: a tick every second notes whether Android put it in the
    // cache or froze it (a tick that came late). Then Android's usage records, when Shelter may
    // read them, still tell whether the screen went off meanwhile (screenOffSince()).
    // The ticks run on a thread of their own: on the main thread, a few busy seconds (the lists
    // loading on a slow phone) made them late and broke the grace for nothing. A frozen process
    // stops every thread.
    private static volatile long sTickAt = 0;
    private static volatile boolean sGraceBroken = false;
    private static final Object sTickLock = new Object();
    private static android.os.Handler sTickHandler = null;
    private static final Runnable sTick = new Runnable() {
        @Override
        public void run() {
            long seen = sTickAt;
            // (A call to Android: not while holding the lock the main thread may wait for)
            boolean cached = cachedNow();
            synchronized (sTickLock) {
                // A check passed meanwhile (watchGrace()): its own tick is on its way, and this
                // reading came before it
                if (sTickAt != seen) return;
                long now = SystemClock.uptimeMillis();
                if (now - sTickAt > 3000 || cached) sGraceBroken = true;
                sTickAt = now;
                if (!sGraceBroken && sLastUnlock > 0 && SystemClock.elapsedRealtime() - sLastUnlock < GRACE_PERIOD) {
                    tickHandler().postDelayed(this, 1000);
                }
            }
        }
    };

    private static android.os.Handler tickHandler() {
        synchronized (sTickLock) {
            if (sTickHandler == null) {
                android.os.HandlerThread thread = new android.os.HandlerThread("Shelter lock");
                thread.start();
                sTickHandler = new android.os.Handler(thread.getLooper());
            }
            return sTickHandler;
        }
    }

    private static void watchGrace() {
        synchronized (sTickLock) {
            sGraceBroken = false;
            sTickAt = SystemClock.uptimeMillis();
            if (Build.VERSION.SDK_INT < 34) return;
            tickHandler().removeCallbacks(sTick);
            tickHandler().postDelayed(sTick, 1000);
        }
        // Whether this phone keeps the screen's records, found out here rather than on the main
        // thread when Shelter is opened next, and the screen-off just before this check. On a
        // thread of their own: a slow first look at a week of records must not make the ticks late.
        final long wallAt = sWallAtUnlock;
        final long at = sLastUnlock;
        try {
            RECORDS.execute(() -> {
                // The screen-off first: the week of records may take a while the first time
                noteOffBefore(wallAt, at);
                prepareRecords();
            });
        } catch (RuntimeException e) {
            // Found out on the main thread then; no screen-off before is known (asks more often)
        }
    }

    private static final java.util.concurrent.ThreadPoolExecutor RECORDS = new java.util.concurrent.ThreadPoolExecutor(
            0, 1, 30, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<>(),
            r -> new Thread(r, "Shelter lock records"));

    // The newest screen-off in the records from just before the last check passed (the few
    // seconds screenOffSince() looks back, for the records' own clock): it came before that check
    // (the screen off and on, then the face), and must not end the check's minute. For the check
    // at this clock time (sWallAtUnlock).
    private static volatile long sOffBefore = 0;
    private static volatile long sOffBeforeFor = 0;

    @android.annotation.SuppressLint("InlinedApi")
    private static void noteOffBefore(long wallAt, long at) {
        // Only the records up to the check itself: a screen-off a moment after it (the shortcut
        // opened, then the power button) must still end the minute, also while Android holds the
        // broadcast back. And only soon after the check: the records' own clock may differ from
        // the phone's a little (screenOffSince()), and a screen-off much later must not slip in.
        if (sApp == null || wallAt <= 0 || at <= 0 || SystemClock.elapsedRealtime() - at > 2000) return;
        try {
            if (!Utility.checkUsageStatsPermission(sApp)) return;
            android.app.usage.UsageStatsManager usage = sApp.getSystemService(android.app.usage.UsageStatsManager.class);
            if (usage == null) return;
            android.app.usage.UsageEvents events = usage.queryEvents(wallAt - 3000, wallAt + 1);
            android.app.usage.UsageEvents.Event event = new android.app.usage.UsageEvents.Event();
            long newest = 0;
            while (events != null && events.hasNextEvent()) {
                events.getNextEvent(event);
                int type = event.getEventType();
                if (type == android.app.usage.UsageEvents.Event.SCREEN_NON_INTERACTIVE
                        || type == android.app.usage.UsageEvents.Event.KEYGUARD_SHOWN) {
                    newest = Math.max(newest, event.getTimeStamp());
                }
            }
            if (newest > 0 && wallAt == sWallAtUnlock) {
                sOffBefore = newest;
                sOffBeforeFor = wallAt;
            }
        } catch (RuntimeException e) {
            // None known: the minute ends at the screen-off before the check (asks more often)
        }
    }

    // The last answer of graceBroken(), for the check it was about: one tap asks a few times
    private static volatile long sBrokenFor = 0;
    private static volatile long sBrokenAskedAt = 0;
    private static volatile boolean sBrokenSaid = false;

    private static boolean graceBroken() {
        if (Build.VERSION.SDK_INT < 34) return false;
        synchronized (sTickLock) {
            if (!sGraceBroken && SystemClock.uptimeMillis() - sTickAt <= 3000) return false;
        }
        long unlock = sLastUnlock;
        long now = SystemClock.elapsedRealtime();
        if (unlock == sBrokenFor && now - sBrokenAskedAt < 1000) return sBrokenSaid;
        Boolean off = screenOffSince(unlock, sWallAtUnlock);
        DebugLog.d("App lock: Shelter was put on hold since the last check, "
                + (off == null ? "asking again" : off ? "the screen went off, asking again" : "the screen stayed on (usage records)"));
        boolean broken = off == null || off;
        sBrokenSaid = broken;
        sBrokenFor = unlock;
        sBrokenAskedAt = now;
        return broken;
    }

    // Whether the screen went off (or the lock screen came up) since then (elapsed time, with the
    // clock time it was), as Android's usage records tell at once (Android 14 and later may hold
    // the broadcast back). null: they cannot tell (no usage access, the clock was changed since,
    // or this phone keeps no such records, or not all of them).
    @android.annotation.SuppressLint("InlinedApi")
    private static Boolean screenOffSince(long elapsedAt, long wallAt) {
        if (sApp == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P || elapsedAt <= 0 || wallAt <= 0) return null;
        try {
            if (!Utility.checkUsageStatsPermission(sApp)) return null;
            long now = System.currentTimeMillis();
            // How far the phone's clock was set since then (the elapsed clock goes on regardless)
            long moved = (now - wallAt) - (SystemClock.elapsedRealtime() - elapsedAt);
            // Set by more than a few seconds: the records cannot be matched up any more
            if (Math.abs(moved) > 5000) return null;
            android.app.usage.UsageStatsManager usage = sApp.getSystemService(android.app.usage.UsageStatsManager.class);
            if (usage == null || !screenRecordsKept(usage)) return null;
            // From a little before: Android stamps the records with a clock of its own, which
            // follows the phone's clock only once it was set by more than two seconds, and a
            // clock set back since then took the records with it
            long from = wallAt - 3000 - Math.max(0, -moved);
            android.app.usage.UsageEvents events = usage.queryEvents(from, now + 60_000);
            android.app.usage.UsageEvents.Event event = new android.app.usage.UsageEvents.Event();
            String own = sApp.getPackageName();
            boolean ownSeen = false;
            // A screen-off from just before the check itself does not count (noteOffBefore()).
            // Not once the clock was set: the records may have moved with it.
            long before = wallAt == sOffBeforeFor && Math.abs(moved) < 2000 ? sOffBefore : 0;
            while (events != null && events.hasNextEvent()) {
                events.getNextEvent(event);
                int type = event.getEventType();
                if ((type == android.app.usage.UsageEvents.Event.SCREEN_NON_INTERACTIVE
                        || type == android.app.usage.UsageEvents.Event.KEYGUARD_SHOWN)
                        && (before == 0 || event.getTimeStamp() > before)) return true;
                if (own.equals(event.getPackageName())) ownSeen = true;
            }
            // Shelter's own screen left in that time, so the records must say so. If not even
            // that is there, this phone hands out only part of them: they cannot tell.
            return ownSeen ? Boolean.FALSE : null;
        } catch (RuntimeException e) {
            DebugLog.d("App lock: could not read the usage records (" + e + ")");
            return null;
        }
    }

    // Whether this phone keeps the screen's records at all: some screen went off in the last
    // week. A yes is kept; a no is looked at again after ten minutes. Any thread.
    private static volatile Boolean sScreenRecordsKept = null;
    private static volatile long sScreenRecordsCheckedAt = 0;
    // When there were no records at all (elapsed time; 0: not so)
    private static volatile long sScreenRecordsEmptyAt = 0;

    @RequiresApi(Build.VERSION_CODES.P)
    private static boolean screenRecordsKept(android.app.usage.UsageStatsManager usage) {
        Boolean kept = sScreenRecordsKept;
        if (kept != null && (kept || SystemClock.elapsedRealtime() - sScreenRecordsCheckedAt < 10 * 60 * 1000)) {
            return kept;
        }
        // None at all a moment ago: not looked at again for half a minute (a week of them is a
        // slow look, and the main thread asks on every return)
        long empty = sScreenRecordsEmptyAt;
        if (empty > 0 && SystemClock.elapsedRealtime() - empty < 30_000) return false;
        long now = System.currentTimeMillis();
        boolean found = false;
        java.util.List<android.app.usage.EventStats> stats = usage.queryEventStats(
                android.app.usage.UsageStatsManager.INTERVAL_BEST, now - 7L * 24 * 3600 * 1000, now);
        // No records at all: Android has not loaded them yet (a moment after the phone started).
        // Not known yet, rather than a no for ten minutes.
        if (stats == null || stats.isEmpty()) {
            sScreenRecordsEmptyAt = SystemClock.elapsedRealtime();
            return false;
        }
        sScreenRecordsEmptyAt = 0;
        for (android.app.usage.EventStats s : stats) {
            if (s.getEventType() == android.app.usage.UsageEvents.Event.SCREEN_NON_INTERACTIVE
                    && s.getCount() > 0) found = true;
        }
        sScreenRecordsCheckedAt = SystemClock.elapsedRealtime();
        sScreenRecordsKept = found;
        return found;
    }

    // (On a thread of its own, RECORDS)
    private static void prepareRecords() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || sApp == null) return;
        try {
            if (!Utility.checkUsageStatsPermission(sApp)) return;
            android.app.usage.UsageStatsManager usage = sApp.getSystemService(android.app.usage.UsageStatsManager.class);
            if (usage != null) screenRecordsKept(usage);
        } catch (RuntimeException e) {
            // Found out on the main thread then
        }
    }

    // (Used on Android 14 and later only)
    @android.annotation.SuppressLint("InlinedApi")
    private static boolean cachedNow() {
        try {
            android.app.ActivityManager.RunningAppProcessInfo info = new android.app.ActivityManager.RunningAppProcessInfo();
            android.app.ActivityManager.getMyMemoryState(info);
            return info.importance >= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED;
        } catch (RuntimeException e) {
            return true;
        }
    }

    // How long the phone has slept since it started: the processor stops only with the screen
    // off. Android 14 and later hold the screen-off broadcast back while Shelter is in the
    // background (its process put on hold) and hand it over only once Shelter is back in front,
    // after the screens decided to show; the time asleep is there at once. (A screen off for a
    // short while only, or kept awake by another app, is not seen this way: see lateScreenOff().)
    private static long slept() {
        return SystemClock.elapsedRealtime() - SystemClock.uptimeMillis();
    }

    private static boolean sleptSince(long before) {
        return slept() - before > 1000;
    }

    // How many times the screen went off in this process (main thread)
    private static int sScreenOffs = 0;

    // This moment, to come back to with stillNow(): the elapsed time, how long the phone had
    // slept, and the screen-offs so far
    public static long[] moment() {
        return new long[]{SystemClock.elapsedRealtime(), slept(), sScreenOffs};
    }

    // Less than maxAge since then, with the screen on all along (main thread). A check passed then
    // still counts: a command it was for may run now (CommandActivity).
    public static boolean stillNow(long[] then, long maxAge) {
        return then != null && then.length == 3 && SystemClock.elapsedRealtime() - then[0] < maxAge
                && !sleptSince(then[1]) && sScreenOffs == then[2] && !sMustAsk;
    }

    // ---- asking again when Shelter comes back ----
    // The main screen asks once, when it opens; back from the home screen or the recent apps,
    // even an hour later, Shelter showed everything without asking. Now, while the lock is on and
    // can ask (a screen lock, Android 9 or later), a return after more than the grace period
    // away, or after the screen went off, closes the settings windows and makes the main screen
    // ask again before it shows anything (askAgain()). It is decided when Shelter comes back, on the elapsed
    // clock, so a timer the sleeping phone held back cannot let it through; a timer also closes
    // Shelter's screens while it is away, which takes their dialogs with them. Not after leaving
    // for a system screen Shelter opened a moment before (a permission, a file picker, an
    // installer) and is still waiting for: its answer must find Shelter's screen still there.
    // While the lock is on, Shelter's windows stay out of screenshots and the recent apps' pictures.

    // Shelter's screens in front: the guarded ones and the set-up wizard
    private static int sShown = 0;
    // The last of them that came to the front
    private static java.lang.ref.WeakReference<Activity> sLastStarted = null;
    // When the last of them left (elapsed time); 0 while one is shown
    private static long sAwaySince = 0;
    // How long the phone had slept then (slept()), and the clock time it was
    private static long sSleptAtAway = 0;
    private static long sWallAtAway = 0;
    private static boolean sScreenWentOff = false;
    private static boolean sAwayForOperation = false;
    // Left while one of their own questions was open (Android 10's PIN screen, Android 9's
    // screen-lock check: screens of their own, which stop Shelter's)
    private static boolean sAwayForQuestion = false;
    // When Shelter's screens last came back to the front from none (elapsed time)
    private static long sReturnAt = 0;
    // Back from a system screen Shelter opened: its answer waits until then (holdResults())
    private static long sHoldResultsUntil = 0;
    // A check passed in this process (MainActivity.init()): a settings page brought back by
    // Android in a new process has had none
    private static volatile boolean sPassed = false;
    private static Context sApp = null;
    private static final android.os.Handler sHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final Runnable sCloseAway = AppLock::closeWhileAway;
    private static final java.util.Set<Activity> sGuarded =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    public static void install(Application app) {
        sApp = app;
        try {
            androidx.core.content.ContextCompat.registerReceiver(app, new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context context, android.content.Intent intent) {
                    // The phone was put away: the next return asks, and the screens close now if
                    // none is in front any more (otherwise when the last one stops). A check
                    // passed before does not let the next opening through any more: someone else
                    // may pick the phone up (Smart Lock, a lock screen that waits). Screens left
                    // open keep what they passed; they close or ask again on their own.
                    sLastUnlock = 0;
                    sCarryOver = 0;
                    sScreenOffs++;
                    // Heard only now, with the screen on again and Shelter in front
                    boolean late = sShown > 0 && interactive();
                    if (isShelterLocked()) {
                        DebugLog.d("App lock: the screen went off" + (late ? " (heard only now)" : ""));
                    }
                    if (late) {
                        lateScreenOff();
                        return;
                    }
                    sScreenWentOff = true;
                    if (sShown == 0) {
                        sHandler.removeCallbacks(sCloseAway);
                        sHandler.post(sCloseAway);
                    }
                }
            }, new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF),
                    androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        } catch (RuntimeException e) {
            DebugLog.e("App lock: could not watch the screen going off", e);
        }
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
                if (!guarded(activity)) return;
                sGuarded.add(activity);
                secure(activity);
            }

            @Override
            public void onActivityStarted(Activity activity) {
                sStartedScreens.add(activity);
                if (!counted(activity)) return;
                sLastStarted = new java.lang.ref.WeakReference<>(activity);
                if (sShown++ == 0) {
                    sHandler.removeCallbacks(sCloseAway);
                    long now = SystemClock.elapsedRealtime();
                    sReturnAt = now;
                    long away = sAwaySince == 0 ? 0 : now - sAwaySince;
                    boolean screenOff = sScreenWentOff || (sAwaySince != 0 && sleptSince(sSleptAtAway));
                    if (!screenOff && sAwaySince != 0 && Build.VERSION.SDK_INT >= 34 && lockDue()
                            && (away <= GRACE_PERIOD || sAwayForOperation || sAwayForQuestion)) {
                        // Android may still hold the screen-off back (lateScreenOff()); its usage
                        // records, when Shelter may read them, tell before anything shows. (Not
                        // when the return asks anyway: away too long, for nothing of its own.)
                        Boolean off = screenOffSince(sAwaySince, sWallAtAway);
                        if (off != null && off) {
                            DebugLog.d("App lock: the screen went off while Shelter was away (usage records)");
                            screenOff = true;
                        }
                    }
                    // A system screen Shelter opened (file picker, installer), or one of their own
                    // questions answered with the right fingerprint or PIN, lets the return
                    // through, but not after the screen went off: someone else may have it now
                    boolean forOperation = !screenOff && sAwayForOperation
                            && net.typeblog.shelter.ui.MainActivity.operationPending();
                    boolean forQuestion = !screenOff && sAwayForQuestion && questionPassedJustNow();
                    // The question is still open: its answer is on its way (the PIN screen closed
                    // a moment ago), or nobody answered it
                    boolean awaitAnswer = !screenOff && sAwayForQuestion && !forQuestion && guardedQuestionOpen();
                    sAwaySince = 0;
                    sScreenWentOff = false;
                    sAwayForOperation = false;
                    sAwayForQuestion = false;
                    if ((screenOff || away > GRACE_PERIOD) && !forOperation && !forQuestion && dueToClose()) {
                        if (awaitAnswer) {
                            // Nothing shows until it comes: right, the screens come back as they
                            // were; refused or not there in a few seconds, they ask again
                            awaitAnswer();
                        } else {
                            // The screens left open must not show: the main screen asks again
                            sHiddenAway.clear();
                            askAgain(activity);
                            if (activity.isFinishing()) return;
                        }
                    } else {
                        // (Still waiting for a question's answer: that shows them, or asks)
                        if (!sAwaiting) showHiddenAway();
                        // Back from a system screen Shelter opened: its answer comes right after
                        // this, a screen-off Android held back may come a moment later
                        // (lateScreenOff()). Within the first minute too: Shelter's process may
                        // have been put on hold meanwhile all the same.
                        if (forOperation && Build.VERSION.SDK_INT >= 34 && dueToClose()) {
                            sHoldResultsUntil = now + 1000;
                        }
                    }
                }
                // A screen that comes up while the screens wait for a question's answer shows
                // nothing either until it comes (a settings page opened meanwhile, one Android
                // rebuilt, one that came back): the answer shows it, or closes it (askAgain())
                if (sAwaiting && guarded(activity) && !activity.isFinishing()
                        && !(activity instanceof net.typeblog.shelter.ui.MainActivity
                        && !((net.typeblog.shelter.ui.MainActivity) activity).unlockedHere())) {
                    hideScreen(activity, sHiddenContent);
                }
                if (guarded(activity)) secure(activity);
            }

            @Override
            public void onActivityStopped(Activity activity) {
                sStartedScreens.remove(activity);
                // Android 10: Android's PIN screen for this screen's question came over it (see
                // settling()). Not a screen that is closing after its answer, nor one stopped
                // by the phone's screen going off.
                if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && !activity.isChangingConfigurations()
                        && !activity.isFinishing() && interactive() && underPinScreen(activity)) {
                    sCoveredScreens.add(activity);
                }
                if (!counted(activity)) return;
                if (activity.isChangingConfigurations()) {
                    // Rebuilt by Android while in front (a new theme or language, split screen):
                    // not away, the new screen comes at once (stillPassed())
                    sShown = Math.max(0, sShown - 1);
                    sRebuiltAt = SystemClock.elapsedRealtime();
                    return;
                }
                if (--sShown <= 0) {
                    sShown = 0;
                    sHandler.removeCallbacks(sCloseAway);
                    if (!holdsContent()) {
                        // Only a main screen that is still asking: nothing to hide. On Android 10
                        // the question is a screen of its own, which stopped Shelter: a minute
                        // spent on the PIN closed Shelter behind it, and the PIN had to be typed
                        // twice. The clock starts once it has passed (markPassed()).
                        sAwaySince = 0;
                        sAwayForOperation = false;
                        sAwayForQuestion = false;
                        return;
                    }
                    sAwaySince = SystemClock.elapsedRealtime();
                    sWallAtAway = System.currentTimeMillis();
                    sSleptAtAway = slept();
                    // Left for a system screen Shelter opened a moment ago and is waiting for, or
                    // for one of Android's own screens that asks Shelter's question
                    sAwayForOperation = net.typeblog.shelter.ui.MainActivity.operationPendingWithin(30_000);
                    sAwayForQuestion = guardedQuestionOpen();
                    // Their dialogs and menus out of sight while away: back too late, they would
                    // show again before the screen is rebuilt to ask (on a slow phone, seconds)
                    if (dueToClose()) hideAway();
                    if (sScreenWentOff || !interactive()) sHandler.post(sCloseAway);
                    else sHandler.postDelayed(sCloseAway, GRACE_PERIOD);
                }
            }

            @Override
            public void onActivityResumed(Activity activity) {
                // Back from under Android's PIN screen (see settling()), itself or the screen
                // Android rebuilt it as
                boolean moved = sCoverMovesAt != 0 && SystemClock.elapsedRealtime() - sCoverMovesAt < 20_000;
                sCoverMovesAt = 0;
                if (sCoveredScreens.remove(activity) || moved) uncovered();
                // A dialog such a screen opens as it comes up stays out of sight too. (This runs
                // as its onResume() begins; the dialog comes later in it, and shows only with the
                // next frame: just before that.)
                if (!sAwaiting || !guarded(activity)) return;
                sHandler.postAtFrontOfQueue(() -> {
                    if (sAwaiting && !activity.isFinishing() && !activity.isDestroyed()
                            && !(activity instanceof net.typeblog.shelter.ui.MainActivity
                            && !((net.typeblog.shelter.ui.MainActivity) activity).unlockedHere())) {
                        hideDialogsOf(activity, sHiddenContent);
                    }
                });
            }

            @Override
            public void onActivityPaused(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
                sStartedScreens.remove(activity);
                sPromptedAt.remove(activity);
                if (sCoveredScreens.remove(activity) && activity.isChangingConfigurations()) {
                    sCoverMovesAt = SystemClock.elapsedRealtime();
                }
                sGuarded.remove(activity);
            }
        });
    }

    // The screens that show what Shelter holds: the main screen and the settings pages
    private static boolean guarded(Activity activity) {
        return activity instanceof net.typeblog.shelter.ui.MainActivity
                || activity instanceof net.typeblog.shelter.ui.SettingsActivity;
    }

    // The screens whose time in front is not time away
    private static boolean counted(Activity activity) {
        return guarded(activity) || activity instanceof net.typeblog.shelter.ui.SetupWizardActivity;
    }

    // Closing only helps when the next opening really asks: without a screen lock (or before
    // Android 9) the check lets everyone through, and closing would only lose the page
    private static boolean dueToClose() {
        return lockDue() && holdsContent();
    }

    // A screen of Shelter's that shows, or showed, what Shelter holds: not a main screen that is
    // still asking (it has loaded nothing)
    private static boolean holdsContent() {
        for (Activity a : new java.util.ArrayList<>(sGuarded)) {
            if (a.isFinishing() || a.isDestroyed()) continue;
            if (a instanceof net.typeblog.shelter.ui.MainActivity
                    && ((net.typeblog.shelter.ui.MainActivity) a).holdsNothing()) continue;
            return true;
        }
        return false;
    }

    private static boolean interactive() {
        try {
            android.os.PowerManager power = sApp == null ? null
                    : (android.os.PowerManager) sApp.getSystemService(Context.POWER_SERVICE);
            return power == null || power.isInteractive();
        } catch (RuntimeException e) {
            return true;
        }
    }

    // While the lock is on: no screenshots, no picture in the recent apps
    private static void secure(Activity activity) {
        if (isShelterLocked()) activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    // The lock was just switched on: the screens already open get the flag too
    public static void secureOpenScreens() {
        for (Activity a : new java.util.ArrayList<>(sGuarded)) {
            if (!a.isFinishing() && !a.isDestroyed()) secure(a);
        }
    }

    // A check passed in this process (MainActivity.init(), main thread). The screen shows what
    // Shelter holds from now on: time away counts from here, not from before the question.
    public static void markPassed() {
        sPassed = true;
        sScreenWentOff = false;
        sAwayForOperation = false;
        sAwayForQuestion = false;
        sCarryOver = 0;
        sHandler.removeCallbacks(sCloseAway);
        if (sShown > 0) {
            sAwaySince = 0;
        } else {
            // Passed while not in front (Android 10's own PIN screen was): normally back at once
            sAwaySince = SystemClock.elapsedRealtime();
            sWallAtAway = System.currentTimeMillis();
            sSleptAtAway = slept();
            sHandler.postDelayed(sCloseAway, GRACE_PERIOD);
        }
    }

    // A main screen Android rebuilt while Shelter's screens were in front (a new theme or
    // language, split screen): it had passed, and nothing since asked for the check again. Also
    // when it was the one in front itself (stopped and rebuilt a moment ago).
    // Not while the screens wait for a question's answer (awaitAnswer()): it decides.
    public static boolean stillPassed() {
        return sPassed && !sScreenWentOff && !sMustAsk && !sAwaiting
                && (sShown > 0 || (sRebuiltAt > 0 && SystemClock.elapsedRealtime() - sRebuiltAt < 5000));
    }

    // When a screen in front was last rebuilt by Android (onActivityStopped())
    private static long sRebuiltAt = 0;

    // Activity results to wait with for this long (ms; 0: none). Back from a system screen
    // Shelter opened, Android 14 and later may hand over a screen-off they held back only after
    // that screen's answer (lateScreenOff()): a certificate picked by someone else must not be
    // installed first.
    public static long holdResults() {
        long left = sHoldResultsUntil - SystemClock.elapsedRealtime();
        return left > 0 && left <= 1000 ? left : 0;
    }

    // Shelter's screens wait for the answer to one of their questions (awaitAnswer()): a screen
    // that comes up meanwhile is hidden until it comes, then shown or closed (onActivityStarted())
    public static boolean awaiting() {
        return sAwaiting && !sMustAsk;
    }

    public static boolean passedHere() {
        if (sMustAsk || sAwaiting) return false;
        if (sPassed) return true;
        // A main screen that is open and past its check (a settings window opened from it)
        for (Activity a : new java.util.ArrayList<>(sGuarded)) {
            if (a instanceof net.typeblog.shelter.ui.MainActivity && !a.isFinishing() && !a.isDestroyed()
                    && ((net.typeblog.shelter.ui.MainActivity) a).unlockedHere()) return true;
        }
        return false;
    }

    // A main screen past its check is replaced by a new one (its link to the work profile died):
    // the new one takes over without asking, once, within a few seconds. Unlike ownerPresent(),
    // this lets nothing else through (the lock on opening work apps keeps asking).
    private static volatile long sCarryOver = 0;
    private static long sSleptAtCarryOver = 0;

    public static void carryOver() {
        sSleptAtCarryOver = slept();
        sCarryOver = SystemClock.elapsedRealtime();
    }

    public static boolean takeCarryOver() {
        long at = sCarryOver;
        sCarryOver = 0;
        return at > 0 && SystemClock.elapsedRealtime() - at < 15_000 && !sleptSince(sSleptAtCarryOver)
                && !sMustAsk && !sAwaiting;
    }

    // Away: close Shelter's screens (they take their dialogs with them); the next opening asks
    private static void closeWhileAway() {
        if (sShown > 0 || !dueToClose()) return;
        if ((sAwayForOperation && net.typeblog.shelter.ui.MainActivity.operationPending())
                || (sAwayForQuestion && guardedQuestionOpen())) {
            // Waiting for a system screen Shelter opened, or for the answer to its question:
            // look again later (the return still asks if the screen went off meanwhile)
            sHandler.postDelayed(sCloseAway, GRACE_PERIOD);
            return;
        }
        DebugLog.d("App lock: Shelter was away, closing its screens (the next opening asks)");
        forget();
        for (Activity a : new java.util.ArrayList<>(sGuarded)) {
            // Not a main screen that is still asking (Android 10's PIN screen in front of it):
            // its answer would find nothing, and the PIN would have to be typed again
            if (a instanceof net.typeblog.shelter.ui.MainActivity
                    && ((net.typeblog.shelter.ui.MainActivity) a).holdsNothing()) continue;
            if (!a.isFinishing()) a.finish();
        }
    }

    // Dialogs and menus hidden while Shelter was away, with how they were: shown again when
    // the return is let through, dropped when the screen is rebuilt to ask
    private static final java.util.List<Object[]> sHiddenAway = new java.util.ArrayList<>();

    private static void hideAway() {
        // Left again while waiting for a question's answer: what was hidden the first time is
        // still hidden, and must come back with the rest (hide() skips it now)
        if (!sAwaiting) sHiddenAway.clear();
        for (Activity a : new java.util.ArrayList<>(sGuarded)) {
            if (a.isFinishing() || a.isDestroyed()) continue;
            hideDialogsOf(a, sHiddenAway);
        }
    }

    private static void showHiddenAway() {
        for (Object[] entry : sHiddenAway) {
            View view = (View) ((java.lang.ref.WeakReference<?>) entry[0]).get();
            if (view != null && view.isAttachedToWindow()) view.setVisibility((Integer) entry[1]);
        }
        sHiddenAway.clear();
    }

    // The dialogs and menus of a screen that is about to be rebuilt (MainActivity.relock()):
    // out of sight at once. Until the rebuild has run (seconds behind a see-through screen of
    // Shelter's on Android 10 and 11) they still showed what they held. Android has no list of
    // an app's windows for apps; when this one cannot be read, the rebuild still takes them away.
    public static void hideDialogsOf(Activity activity) {
        hideDialogsOf(activity, null);
    }

    private static void hideDialogsOf(Activity activity, java.util.List<Object[]> remember) {
        try {
            Class<?> global = Class.forName("android.view.WindowManagerGlobal");
            Object instance = global.getMethod("getInstance").invoke(null);
            java.lang.reflect.Field field = global.getDeclaredField("mViews");
            field.setAccessible(true);
            Object list = field.get(instance);
            if (!(list instanceof java.util.List)) return;
            View own = activity.getWindow().peekDecorView();
            int hidden = 0;
            for (Object o : new java.util.ArrayList<>((java.util.List<?>) list)) {
                if (!(o instanceof View) || o == own) continue;
                View root = (View) o;
                if (ownerOf(root) != activity) continue;
                hide(root, remember);
                if (root instanceof android.view.ViewGroup) {
                    // A window's root gets the touches whatever it looks like; its children
                    // only while they are visible
                    android.view.ViewGroup group = (android.view.ViewGroup) root;
                    for (int i = 0; i < group.getChildCount(); i++) hide(group.getChildAt(i), remember);
                }
                hidden++;
            }
            if (hidden > 0) DebugLog.d("App lock: hid " + hidden + " dialog(s) of " + activity.getClass().getSimpleName());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            DebugLog.d("App lock: could not reach the dialogs (" + e + ")");
        }
    }

    // A screen's own window out of sight: all it shows, the bar of a selection (it lies beside
    // the content) included; not the colours behind the status and navigation bars
    public static void hideScreen(Activity activity) {
        hideScreen(activity, null);
    }

    private static void hideScreen(Activity activity, java.util.List<Object[]> remember) {
        View decor = activity.getWindow().peekDecorView();
        if (!(decor instanceof android.view.ViewGroup)) {
            View content = activity.findViewById(android.R.id.content);
            if (content != null) hide(content, remember);
            return;
        }
        android.view.ViewGroup group = (android.view.ViewGroup) decor;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            int id = child.getId();
            if (id == android.R.id.statusBarBackground || id == android.R.id.navigationBarBackground
                    || child.getVisibility() != View.VISIBLE) continue;
            if (child instanceof android.view.ViewGroup && child.getClass().getName().endsWith("DecorCaptionView")) {
                // A free-form window with Android's own title bar: the bar is kept when the
                // screen is rebuilt (it would stay hidden); what lies under it goes
                android.view.ViewGroup caption = (android.view.ViewGroup) child;
                int under = 0;
                for (int j = 0; j < caption.getChildCount(); j++) {
                    View inner = caption.getChildAt(j);
                    if (inner.findViewById(android.R.id.content) != null) {
                        hide(inner, remember);
                        under++;
                    }
                }
                if (under > 0) continue;
            }
            hide(child, remember);
        }
    }

    private static void hide(View view, java.util.List<Object[]> remember) {
        if (view.getVisibility() == View.INVISIBLE) return;
        if (remember != null) remember.add(new Object[]{new java.lang.ref.WeakReference<>(view), view.getVisibility()});
        view.setVisibility(View.INVISIBLE);
    }

    private static Activity ownerOf(View root) {
        Context c = root.getContext();
        if (root instanceof android.view.ViewGroup && ((android.view.ViewGroup) root).getChildCount() > 0) {
            // A window's own root may carry a context of its own; its content carries the screen's
            c = ((android.view.ViewGroup) root).getChildAt(0).getContext();
        }
        for (int i = 0; i < 20 && c != null; i++) {
            if (c instanceof Activity) return (Activity) c;
            if (!(c instanceof android.content.ContextWrapper)) return null;
            c = ((android.content.ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    // Back after being away, but the screens are still there. The settings windows close; the
    // main screen is rebuilt in place and asks (MainActivity.relock()), in its own task: a new
    // task made Android take the question away at once (the screens changing over counted as
    // leaving the app), and Shelter closed instead of asking. A main screen that has not passed
    // the check yet (opened anew) asks by itself.
    private static void askAgain(Activity started) {
        forget();
        endAwaiting(false);
        // What a system screen Shelter opened answers now is dropped (MainActivity and
        // SettingsActivity.onActivityResult()): it waits for nothing any more
        net.typeblog.shelter.ui.MainActivity.endOperation();
        net.typeblog.shelter.ui.MainActivity main = null;
        for (Activity a : new java.util.ArrayList<>(sGuarded)) {
            if (a instanceof net.typeblog.shelter.ui.MainActivity && !a.isFinishing() && !a.isDestroyed()) {
                main = (net.typeblog.shelter.ui.MainActivity) a;
            }
        }
        try {
            if (main == null) {
                // Only a settings window is left (the main screen closed in the background)
                DebugLog.d("App lock: back after being away, a new main screen asks");
                started.startActivity(new android.content.Intent(started, net.typeblog.shelter.ui.MainScreenActivity.class)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION));
            }
            for (Activity a : new java.util.ArrayList<>(sGuarded)) {
                if (a != main && !a.isFinishing()) a.finish();
            }
            if (main != null && main.unlockedHere()) {
                DebugLog.d("App lock: back after being away, the main screen asks again");
                main.relock();
            }
        } catch (RuntimeException e) {
            DebugLog.e("App lock: could not ask again", e);
            // Never leave the screens showing without the check
            for (Activity a : new java.util.ArrayList<>(sGuarded)) {
                if (!a.isFinishing()) a.finish();
            }
        }
    }

    // The screen went off while Shelter was away, but Android said so only now that Shelter is
    // back in front (Android 14 and later hold broadcasts back for an app in the background):
    // the screens were let back without knowing. They ask now; what showed for that moment was
    // what the person in front would have seen before the screen went off.
    // Unless the phone's own check passed after the screens came back: then the person in front
    // proved who they are after that screen-off. Until a check passes, nothing gets a free pass
    // (sMustAsk): a screen being replaced at that moment (its link to the work profile died, a
    // new main screen on its way) cannot carry the old pass over.
    // A screen-off Android held back is handed over as soon as Shelter is in front again, before
    // or just after a check put up then. One heard much later than the check came after it (the
    // power button pressed twice on Shelter's own screen, heard only once the screen was back on).
    private static void lateScreenOff() {
        if (!lockDue()) return;
        // (Unless the phone slept after that check: then this screen-off came after it too)
        if (sRealCheckAt > 0 && sRealCheckAt >= sReturnAt && !sleptSince(sSleptAtRealCheck)
                && SystemClock.elapsedRealtime() - sRealCheckAt < 10_000) return;
        DebugLog.d("App lock: the screen went off while Shelter was away (heard late), asking again");
        sMustAsk = true;
        sHoldResultsUntil = 0;
        sHiddenAway.clear();
        if (!holdsContent()) {
            // Only a main screen that is still asking: it asks anyway
            forget();
            return;
        }
        Activity from = sLastStarted == null ? null : sLastStarted.get();
        if (from == null || from.isDestroyed()) {
            from = null;
            for (Activity a : new java.util.ArrayList<>(sGuarded)) {
                if (!a.isDestroyed()) from = a;
            }
        }
        if (from != null) {
            askAgain(from);
        } else {
            forget();
            for (Activity a : new java.util.ArrayList<>(sGuarded)) {
                if (!a.isFinishing()) a.finish();
            }
        }
    }

    // The lock is on, can ask, and Shelter is set up
    private static boolean lockDue() {
        return isShelterLocked() && sApp != null && isAvailable(sApp)
                && LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_HAS_SETUP);
    }

    private static void forget() {
        sLastUnlock = 0;
        sPassed = false;
        sCarryOver = 0;
    }

    // Without a screen lock there is nothing to check against
    public static boolean isAvailable(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false;
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        return keyguard != null && keyguard.isDeviceSecure();
    }

    @SuppressWarnings("deprecation")
    @android.annotation.SuppressLint("MissingPermission")
    private static boolean fingerprintReady(Context context) {
        try {
            android.hardware.fingerprint.FingerprintManager fingerprints =
                    context.getSystemService(android.hardware.fingerprint.FingerprintManager.class);
            return fingerprints != null && fingerprints.isHardwareDetected() && fingerprints.hasEnrolledFingerprints();
        } catch (RuntimeException e) {
            // Could not tell: the PIN check works in any case
            return false;
        }
    }

    // Android's own screen-lock check (PIN, pattern or password), through a see-through screen
    // of Shelter's that waits for its answer (Android 9 without a usable fingerprint).
    // fingerprintFailures: wrong fingerprints just before (Android 9 locked the sensor), noted
    // as an intruder unless this check passes: the owner often gets there this way.
    private static void confirmCredential(Activity activity, String title, Runnable onSuccess, Runnable onFailure,
                                          Runnable onInterrupted, int fingerprintFailures, boolean once) {
        boolean started = net.typeblog.shelter.ui.ConfirmCredentialActivity.ask(activity, title, once, answer -> {
            switch (answer) {
                case net.typeblog.shelter.ui.ConfirmCredentialActivity.CONFIRMED:
                    if (!once) {
                        noteUnlock(true);
                        net.typeblog.shelter.plus.SafetyMain.onOwner(activity);
                    }
                    onSuccess.run();
                    return;
                case net.typeblog.shelter.ui.ConfirmCredentialActivity.NO_ANSWER:
                    DebugLog.d("App lock: the screen-lock check was closed without an answer");
                    break;
                case net.typeblog.shelter.ui.ConfirmCredentialActivity.UNAVAILABLE:
                    DebugLog.d("App lock: no check could be shown" + (once ? "" : ", letting through"));
                    break;
                default:
                    DebugLog.d("App lock: not unlocked (screen-lock check)");
                    break;
            }
            // Wrong fingerprints before, and the PIN not given either (refused, closed, swiped away)
            if (fingerprintFailures > 0) {
                net.typeblog.shelter.plus.SafetyMain.recordIntruder(activity, "lock", fingerprintFailures);
            }
            if (answer == net.typeblog.shelter.ui.ConfirmCredentialActivity.NO_ANSWER) {
                onInterrupted.run();
            } else if (answer == net.typeblog.shelter.ui.ConfirmCredentialActivity.UNAVAILABLE && !once) {
                onSuccess.run();
            } else {
                onFailure.run();
            }
        });
        if (!started) {
            // Never lock the owner out of their own app because no check could be shown (a
            // check for one thing only is refused: authenticateOnce())
            DebugLog.d("App lock: no check could be shown" + (once ? "" : ", letting through"));
            if (once) {
                onFailure.run();
            } else {
                onSuccess.run();
            }
        }
    }

    // Runs onSuccess after the user has proven who they are (or right away if the check is not
    // possible on this phone any more, e.g. the screen lock was removed), onFailure otherwise
    public static void authenticate(Activity activity, String title, Runnable onSuccess, Runnable onFailure) {
        authenticate(activity, title, onSuccess, onFailure, onFailure);
    }

    // Shelter's own questions that are open (asked, not answered yet): when each was asked, and
    // which screen asked; main thread. One that never gets an answer counts for ten minutes at most.
    private static final java.util.Map<Object, Object[]> sQuestions = new java.util.HashMap<>();
    private static final long QUESTION_TIMEOUT = 10 * 60 * 1000;
    // When one was last answered with the right fingerprint, face or PIN
    private static long sQuestionPassedAt = 0;

    // ---- Android 10: a PIN screen that closes late ----
    // Android 10's PIN screen for a question is a screen of Android's own, over the one that
    // asked. Closed, it tells Android it was cancelled only once it is gone, up to a second after
    // Shelter's screen is back in front, and Android hands that to the question up then: a new
    // one put up at once (asked again after the first was taken away, or by a screen Android
    // rebuilt meanwhile) was refused that way, and its own PIN screen was left behind, answering
    // nothing. So a question waits until that PIN screen is surely gone. Android closes it for
    // good once Shelter's screen, back in front, has nothing left to do (its main thread idle:
    // that is when Android is told), or after ten seconds whatever happens; on a slow phone both
    // can come many seconds late. The wait: a moment after Shelter's main thread was first idle,
    // or SETTLE_MAX after the screen came back. Main thread.
    private static final long SETTLE = 2000;
    private static final long SETTLE_MAX = 12_000;
    // A cancel that comes this soon after a question that waited was put up is still the PIN
    // screen's from before
    private static final long SETTLE_LATE = 2500;
    // Android's prompts that are up or were taken away, by the screen that asked: when each was
    // put up or taken away (elapsed time). Dropped once the person answered it.
    private static final java.util.Map<Activity, Long> sPromptedAt = new java.util.WeakHashMap<>();
    // Screens of Shelter's that one of Android's PIN screens for their question came over
    private static final java.util.Set<Activity> sCoveredScreens =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    // One of them is being rebuilt by Android, since then (elapsed time; 0: none): the new screen
    // comes back in its place at once
    private static long sCoverMovesAt = 0;
    // When one of them came back from under the PIN screen (elapsed time), and when Shelter's
    // main thread first had nothing to do after that (0: not yet)
    private static long sUncoveredAt = 0;
    private static long sIdleAfterUncover = 0;

    // A screen came back from under Android's PIN screen
    private static void uncovered() {
        final long at = SystemClock.elapsedRealtime();
        sUncoveredAt = at;
        sIdleAfterUncover = 0;
        try {
            android.os.Looper.myQueue().addIdleHandler(() -> {
                if (sUncoveredAt == at) sIdleAfterUncover = SystemClock.elapsedRealtime();
                return false;
            });
        } catch (RuntimeException e) {
            sIdleAfterUncover = at;
        }
    }
    // Shelter's screens between onStart() and onStop(), all of them
    private static final java.util.Set<Activity> sStartedScreens =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    // This screen's own question is up, or Android took it away a moment ago (the PIN screen
    // Android rebuilt stays in front): a screen stopped now is under that PIN screen
    private static boolean underPinScreen(Activity activity) {
        Long at = sPromptedAt.get(activity);
        if (at == null) return false;
        long now = SystemClock.elapsedRealtime();
        if (now - at < 5000) return true;
        for (Object[] q : sQuestions.values()) {
            if (now - (Long) q[0] < QUESTION_TIMEOUT && ((java.lang.ref.WeakReference<?>) q[1]).get() == activity) return true;
        }
        return false;
    }

    // How long a question must wait still (ms; 0: none)
    private static long settling() {
        if (Build.VERSION.SDK_INT != Build.VERSION_CODES.Q || sUncoveredAt == 0) return 0;
        long until = sUncoveredAt + SETTLE_MAX;
        if (sIdleAfterUncover != 0) until = Math.min(until, sIdleAfterUncover + SETTLE);
        long left = until - SystemClock.elapsedRealtime();
        return left > 0 && left <= SETTLE_MAX ? left : 0;
    }

    private static boolean keyguardLocked() {
        try {
            KeyguardManager keyguard = sApp == null ? null : sApp.getSystemService(KeyguardManager.class);
            return keyguard == null || keyguard.isKeyguardLocked();
        } catch (RuntimeException e) {
            return true;
        }
    }

    // ---- a question nobody answers ----
    // A question that is up takes the focus from the screen that asked: Android's prompt, or its
    // PIN screen, comes over it. That screen back in front with the focus for a while, and still
    // no answer: the question went without one (SystemUI restarted under it, for example), and
    // none would ever come. Shelter's see-through screens stayed over the app below, taking its
    // taps. Taken away then (the screen asks again, or closes), and what may be left of it put
    // down. Sooner once the focus was seen to go (the prompt came up) than when it never went: a
    // prompt that does not take the focus, on some phone, gets a full minute. Not in a window
    // beside others or on another display, where the prompt need not take this screen's focus,
    // and not on Android 9.
    private static final long UNANSWERED_AFTER = 15_000;
    private static final long UNANSWERED_NEVER_UP = 60_000;
    // Android 11 and later: the screen that asked is stopped with the phone awake and unlocked
    // (the person went elsewhere), and Android, which answers at once then, did not. Two
    // minutes: a phone maker's own full-screen PIN page would look the same, and must not be
    // cut off while the PIN is typed.
    private static final long UNANSWERED_AWAY = 120_000;

    private static void watchUnanswered(Object question, Activity activity, CancellationSignal cancel,
                                        Runnable onInterrupted) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        sHandler.postDelayed(new Runnable() {
            private boolean mPromptSeen = false;
            private long mFocusedSince = 0;
            private long mAwaySince = 0;

            @Override
            public void run() {
                Object[] q = sQuestions.get(question);
                long now = SystemClock.elapsedRealtime();
                if (q == null || now - (Long) q[0] >= QUESTION_TIMEOUT || activity.isFinishing()
                        || activity.isDestroyed()) return;
                boolean gone = false;
                if (!activity.hasWindowFocus()) {
                    mPromptSeen = true;
                    mFocusedSince = 0;
                } else if (aloneOnOwnDisplay(activity)) {
                    if (mFocusedSince == 0) {
                        mFocusedSince = now;
                    } else if (now - mFocusedSince >= (mPromptSeen ? UNANSWERED_AFTER : UNANSWERED_NEVER_UP)) {
                        gone = true;
                    }
                } else {
                    mFocusedSince = 0;
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !sStartedScreens.contains(activity)
                        && interactive() && !keyguardLocked()) {
                    if (mAwaySince == 0) {
                        mAwaySince = now;
                    } else if (now - mAwaySince >= UNANSWERED_AWAY) {
                        gone = true;
                    }
                } else {
                    mAwaySince = 0;
                }
                if (gone) {
                    DebugLog.d("App lock: the question is not up any more and nothing answered it, it counts as taken away");
                    onInterrupted.run();
                    try {
                        cancel.cancel();
                    } catch (RuntimeException e) {
                        // Gone already
                    }
                    return;
                }
                sHandler.postDelayed(this, 500);
            }
        }, 500);
    }

    // On the phone's own display, not in split screen or a free window
    @SuppressWarnings("deprecation")
    private static boolean aloneOnOwnDisplay(Activity activity) {
        try {
            return !activity.isInMultiWindowMode()
                    && activity.getWindowManager().getDefaultDisplay().getDisplayId() == android.view.Display.DEFAULT_DISPLAY;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // A question asked by one of the screens that show what Shelter holds is open
    private static boolean guardedQuestionOpen() {
        long now = SystemClock.elapsedRealtime();
        for (Object[] q : sQuestions.values()) {
            Activity asker = (Activity) ((java.lang.ref.WeakReference<?>) q[1]).get();
            if (now - (Long) q[0] < QUESTION_TIMEOUT && asker != null && !asker.isDestroyed()
                    && sGuarded.contains(asker)) return true;
        }
        return false;
    }

    // Answered right a moment ago: Shelter's screen comes back right after the PIN screen.
    // Not a refusal, nor a question taken away: the next person in would be let through too.
    private static boolean questionPassedJustNow() {
        return sQuestionPassedAt > 0 && SystemClock.elapsedRealtime() - sQuestionPassedAt < 30_000;
    }

    // The answer, once (Android 9's Cancel button may be followed or preceded by an error for the
    // same question): it goes to the screen that asked only while that screen is still there (one
    // closed meanwhile cannot take it any more), unless the question was handed on
    // (authenticateHandedOn()). once: see authenticateOnce().
    // takenAway: by Android, not answered by the person.
    private static Runnable answered(Object question, Activity activity, Runnable then, boolean passed,
                                     boolean once, boolean handedOn, boolean takenAway) {
        return () -> {
            if (sQuestions.remove(question) == null) return;
            // (For Android 10's PIN screen: see underPinScreen())
            if (!takenAway) {
                sPromptedAt.remove(activity);
            } else if (sPromptedAt.containsKey(activity)) {
                sPromptedAt.put(activity, SystemClock.elapsedRealtime());
            }
            if (once) {
                // Nothing else gets through on it: Shelter's screens that wait for their own
                // question's answer (awaitAnswer()) go on waiting for that one
                if (passed) endPasses();
            } else {
                if (passed) sQuestionPassedAt = SystemClock.elapsedRealtime();
                // Shelter came back before this answer (awaitAnswer()): it decides now
                verdict(passed);
            }
            if (activity.isDestroyed() && !handedOn) {
                DebugLog.d("App lock: the screen that asked is gone, its answer is dropped");
                return;
            }
            then.run();
        };
    }

    // ---- back while the question is still open ----
    // Shelter's screens came back after more than the grace period while one of their questions
    // was still open: its answer is on its way (Android's PIN screen closed a moment ago), or
    // nobody answered (the phone was left on that PIN screen). The screens show nothing until it
    // comes: right, they come back as they were; refused, taken away or not there within a few
    // seconds, they ask again (askAgain()).
    private static boolean sAwaiting = false;
    private static final java.util.List<Object[]> sHiddenContent = new java.util.ArrayList<>();
    private static final Runnable sAwaitTimeout = () -> {
        if (!sAwaiting) return;
        DebugLog.d("App lock: no answer came back, asking again");
        verdict(false);
    };

    private static void awaitAnswer() {
        DebugLog.d("App lock: back while a question is open, waiting for its answer");
        sAwaiting = true;
        for (Activity a : new java.util.ArrayList<>(sGuarded)) {
            if (a.isFinishing() || a.isDestroyed()) continue;
            // A main screen that is still asking shows nothing anyway
            if (a instanceof net.typeblog.shelter.ui.MainActivity
                    && !((net.typeblog.shelter.ui.MainActivity) a).unlockedHere()) continue;
            hideScreen(a, sHiddenContent);
        }
        sHandler.removeCallbacks(sAwaitTimeout);
        sHandler.postDelayed(sAwaitTimeout, 5000);
    }

    private static void verdict(boolean passed) {
        if (!sAwaiting) return;
        if (passed) {
            endAwaiting(true);
            showHiddenAway();
            return;
        }
        Activity from = null;
        for (Activity a : new java.util.ArrayList<>(sGuarded)) {
            if (!a.isDestroyed()) from = a;
        }
        if (from != null && dueToClose()) {
            sHiddenAway.clear();
            askAgain(from);
        } else {
            endAwaiting(true);
            showHiddenAway();
        }
    }

    // show: put the hidden screens back (not when they are about to close or be rebuilt)
    private static void endAwaiting(boolean show) {
        sAwaiting = false;
        sHandler.removeCallbacks(sAwaitTimeout);
        if (show) {
            for (Object[] entry : sHiddenContent) {
                View view = (View) ((java.lang.ref.WeakReference<?>) entry[0]).get();
                if (view != null) view.setVisibility((Integer) entry[1]);
            }
        }
        sHiddenContent.clear();
    }

    // onInterrupted: the question was taken away by Android, not by the person (another prompt
    // took its place, or one of Android's own screens came up)
    public static void authenticate(Activity activity, String title, Runnable onSuccess, Runnable onFailure,
                                    Runnable onInterrupted) {
        ask(activity, title, onSuccess, onFailure, onInterrupted, false, false);
    }

    // The question itself (see authenticate(), authenticateOnce(), authenticateHandedOn()).
    // Returns it, or null if none was needed (no check is possible on this phone).
    private static Object ask(Activity activity, String title, Runnable onSuccess, Runnable onFailure,
                              Runnable onInterrupted, boolean once, boolean handedOn) {
        // (isAvailable() is false before Android 9 as well; said here again so that lint sees it)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !isAvailable(activity)) {
            // Nothing to check against: let through, the owner is never locked out. Not a check
            // for one thing only (authenticateOnce()): without a screen lock anyone could pass it.
            if (once) {
                onFailure.run();
            } else {
                onSuccess.run();
            }
            return null;
        }
        // Open until answered: time on Android's own screen for it is not time away (Android 10's
        // PIN screen, Android 9's screen-lock check)
        Object question = new Object();
        sQuestions.put(question, new Object[]{SystemClock.elapsedRealtime(), new java.lang.ref.WeakReference<>(activity)});
        Runnable passed = answered(question, activity, onSuccess, true, once, handedOn, false);
        Runnable refused = answered(question, activity, onFailure, false, once, handedOn, false);
        Runnable interrupted = answered(question, activity, onInterrupted, false, once, handedOn, true);
        long settle = settling();
        if (settle <= 0) {
            prompt(question, activity, title, passed, refused, interrupted, once, false);
            return question;
        }
        // Android 10's PIN screen from before may still be closing (settling())
        DebugLog.d("App lock: Android's PIN screen from before may still be closing, asking once it is gone");
        final long since = SystemClock.elapsedRealtime();
        sHandler.postDelayed(() -> promptOnceSettled(question, activity, title, passed, refused, interrupted,
                once, since), Math.min(settle, 250));
        return question;
    }

    // Puts a question up once Android 10's PIN screen from before is gone (settling()); looks
    // again every moment until then. since: when the question was asked (elapsed time).
    @RequiresApi(Build.VERSION_CODES.P)
    private static void promptOnceSettled(Object question, Activity activity, String title, Runnable passed,
                                          Runnable refused, Runnable interrupted, boolean once, long since) {
        if (!sQuestions.containsKey(question)) return;
        if (activity.isFinishing() || activity.isDestroyed() || !sStartedScreens.contains(activity)) {
            // Gone meanwhile, or left (the home screen was pressed during the wait: the question
            // would come up over another app): as if Android had taken it away
            interrupted.run();
            return;
        }
        long left = settling();
        // Not while something else has the focus either (the home screen on its way up), for a
        // few seconds more at most
        boolean noFocus = left <= 0 && !activity.hasWindowFocus()
                && SystemClock.elapsedRealtime() - since < SETTLE_MAX + 3000;
        if (left > 0 || noFocus) {
            sHandler.postDelayed(() -> promptOnceSettled(question, activity, title, passed, refused, interrupted,
                    once, since), left > 0 ? Math.min(left, 250) : 250);
            return;
        }
        DebugLog.d("App lock: asking now, " + (SystemClock.elapsedRealtime() - since) + " ms later");
        prompt(question, activity, title, passed, refused, interrupted, once, true);
    }

    // settled: put up after waiting for Android 10's PIN screen from before (settling())
    @RequiresApi(Build.VERSION_CODES.P)
    private static void prompt(Object question, Activity activity, String title, Runnable onSuccess,
                               Runnable onFailure, Runnable onInterrupted, boolean once, boolean settled) {
        sPromptedAt.put(activity, SystemClock.elapsedRealtime());
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.P && !fingerprintReady(activity)) {
            // Android 9's prompt takes only a fingerprint: without one, Android's own screen-lock
            // check (the PIN) instead. Before, the lock could only fail and kept the owner out.
            confirmCredential(activity, title, onSuccess, onFailure, onInterrupted, 0, once);
            return;
        }
        final long shownAt = SystemClock.elapsedRealtime();
        try {
            BiometricPrompt.Builder builder = new BiometricPrompt.Builder(activity)
                    .setTitle(title)
                    .setSubtitle(activity.getString(R.string.app_lock_subtitle));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setDeviceCredentialAllowed(true);
            } else {
                builder.setNegativeButton(activity.getString(android.R.string.cancel),
                        activity.getMainExecutor(), (dialog, which) -> onFailure.run());
            }

            CancellationSignal cancel = new CancellationSignal();
            builder.build().authenticate(cancel, activity.getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        // Fingerprints or faces not recognised in this attempt (Shelter Plus,
                        // intruder alert). A wrong PIN typed here is reported by Android itself
                        // as a failed unlock, which the work profile notes.
                        private int mFailures = 0;

                        @Override
                        public void onAuthenticationFailed() {
                            mFailures++;
                        }

                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            // The owner: a wet finger before does not count, and they hear about
                            // what happened meanwhile. (Not a check for one thing only, a parent's
                            // approval on a child's phone: authenticateOnce().)
                            if (!once) {
                                noteUnlock(true);
                                net.typeblog.shelter.plus.SafetyMain.onOwner(activity);
                            }
                            onSuccess.run();
                        }

                        @Override
                        public void onAuthenticationError(int errorCode, CharSequence errString) {
                            DebugLog.d("App lock: not unlocked (" + errorCode + ": " + errString + ")");
                            // Gave up after wrong fingerprints, or locked out for too many
                            boolean lockout = errorCode == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT
                                    || errorCode == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT;
                            boolean toCredential = Build.VERSION.SDK_INT == Build.VERSION_CODES.P
                                    && (errorCode == BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS
                                    || errorCode == BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT
                                    || errorCode == BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE
                                    || lockout);
                            if (toCredential) {
                                // Android 9: the fingerprint cannot answer (none set up, sensor
                                // gone, too many tries) and its prompt has no PIN: Android's own
                                // screen-lock check instead, so the owner is never kept out. The
                                // wrong fingerprints count only if that is refused too.
                                confirmCredential(activity, title, onSuccess, onFailure, onInterrupted,
                                        mFailures > 0 || lockout ? Math.max(1, mFailures) : 0, once);
                                return;
                            }
                            if (mFailures > 0 || lockout) {
                                net.typeblog.shelter.plus.SafetyMain.recordIntruder(activity, "lock", Math.max(1, mFailures));
                            }
                            if (settled && Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && mFailures == 0
                                    && errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                                    && SystemClock.elapsedRealtime() - shownAt < SETTLE_LATE) {
                                // Android 10: the PIN screen from before closed later still
                                // (settling()), and took this question with it
                                DebugLog.d("App lock: Android's PIN screen from before took this question with it");
                                onInterrupted.run();
                            } else if (errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED && mFailures == 0) {
                                if (Build.VERSION.SDK_INT == Build.VERSION_CODES.P) {
                                    // Android 9: its Cancel button may report a moment after
                                    // this; a refusal it is then, not a question taken away
                                    sHandler.postDelayed(onInterrupted, 300);
                                } else {
                                    onInterrupted.run();
                                }
                            } else {
                                onFailure.run();
                            }
                        }
                    });
            watchUnanswered(question, activity, cancel, onInterrupted);
        } catch (RuntimeException e) {
            // The prompt could not be shown: Android's own screen-lock check instead (and if
            // that cannot be shown either, the owner is let through, never kept out)
            DebugLog.e("App lock: could not show the prompt", e);
            confirmCredential(activity, title, onSuccess, onFailure, onInterrupted, 0, once);
        }
    }
}
