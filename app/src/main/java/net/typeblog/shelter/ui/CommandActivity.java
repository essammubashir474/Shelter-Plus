package net.typeblog.shelter.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.SystemClock;
import android.widget.Toast;

import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.Api;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.plus.PlusConditionsMain;
import net.typeblog.shelter.plus.Updater;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.AppLock;
import net.typeblog.shelter.util.AuthenticationUtility;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

// The door for automation apps (MacroDroid, Tasker, Automate, adb): runs one command of the
// automation API (plus/Api.java, docs/AUTOMATION.md) and broadcasts the answer. Has no screen;
// it only stays until the work profile has answered, or until the lock was answered.
// Requests that Android hands to a screen that is still busy (onNewIntent) wait their turn and
// are answered in the order they came.
public class CommandActivity extends Activity {
    // Work requests use REQUEST_WORK + a number of their own, so that a late result of an earlier
    // request is never taken for the answer to the current one
    private static final int REQUEST_WORK = 0x5e1;
    private static int sWorkSeq = 0;

    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private String mCommand, mRequestId;
    // The command as the caller named it (main.group runs setFrozen under the hood)
    private String mAsked;
    private Bundle mArgs;
    private boolean mDone = false;
    // The app that sent the command, as Android names it (null: not known), and whether the
    // answer must not go to everyone (a delete/expose command): see Api.sendResult
    private String mCaller;
    private boolean mPrivate = false;

    // Switches of the personal side that automation apps may flip (main.setBool)
    private static final Set<String> MAIN_BOOLS = new HashSet<>(Arrays.asList(
            ListStyle.PREF_GRID, ListStyle.PREF_COMPACT, ListStyle.PREF_SWIPE, ListStyle.PREF_GREY,
            ListStyle.PREF_HAPTICS, ListStyle.PREF_SOUNDS, ListStyle.PREF_EGG, ListStyle.PREF_SIMPLE,
            net.typeblog.shelter.plus.Seasons.PREF, Updater.PREF_AUTO, QuarantinePage.PREF_STRIP_LOCATION,
            Api.PREF_EVENTS));

    // Commands that only the owner may send while a kids mode is on: they switch modes, or could
    // end the kids mode later (a changed or deleted mode, the calendar mode, a new, changed or
    // deleted rule, an import).
    // The work side refuses them (kidsLocked) unless the owner unlocked the phone first.
    // The feature groups add their own (FeatureGroup.kidsOwnerCommands).
    private static final Set<String> KIDS_OWNER = new HashSet<>(Arrays.asList(
            PlusCommands.MODE_APPLY, PlusCommands.MODE_PUT, PlusCommands.MODE_DELETE,
            PlusCommands.F_CALENDAR, PlusCommands.R_PUT, PlusCommands.R_DELETE, PlusCommands.IMPORT));

    private static boolean ownerOnlyInKids(String command) {
        return KIDS_OWNER.contains(command) || net.typeblog.shelter.plus.Features.isKidsOwnerCommand(command);
    }
    // The owner was already asked for this request
    private boolean mOwnerAsked = false;
    // Shelter's lock is asking for this command: "owner" (kids mode) or "launch" (waking work
    // apps). Kept when Android rebuilds this screen: the answer went to the old one, so the new
    // one asks again instead of leaving the app that sent the command without an answer.
    private String mChecking = null;
    // That check's own mark, kept with it (checkPassed())
    private String mCheckKey = null;
    // Stopped (Android's own PIN screen in front, on Android 9 and 10): what was saved then
    // still says "asking"
    private boolean mStopped = false;
    // The check passed while this screen was stopped: the command runs once it is back (onStart())
    private boolean mRunWhenBack = false;
    // Checks that passed while their screen was stopped, with when (AppLock.moment()). Android may
    // rebuild that screen from what was saved before the answer (the phone was turned meanwhile):
    // the new one runs the command instead of asking again, and the old one never ran it. Not
    // after the screen went off meanwhile (AppLock.stillNow()). Main thread only.
    private static final Map<String, long[]> sChecksPassed = new HashMap<>();
    // Checks refused while Android rebuilt their screen: the new one answers so (main thread)
    private static final Set<String> sChecksRefused = new HashSet<>();
    // The questions that are up, by the mark of their check (AppLock.isOpen()), and the screen
    // that takes each one's answer: the one that asked, or the one Android rebuilt it as. A
    // rebuilt screen takes over the question still up instead of asking again (the PIN typed
    // before the phone was turned is not lost, and on Android 10 an answer that comes just
    // after the rebuild still finds a screen). Main thread only.
    private static final Map<String, Object> sChecksOpen = new HashMap<>();
    private static final Map<String, CommandActivity> sCheckOwners = new HashMap<>();
    private static final int CHECK_PASSED = 1;
    private static final int CHECK_REFUSED = 2;
    private static final int CHECK_TAKEN_AWAY = 3;
    // This screen took its question over from the screen it was rebuilt from (asked again once,
    // if Android takes that one away)
    private boolean mAdopted = false;
    // askOwner(): the work side's answer to give if the owner's check is not passed
    private Bundle mOwnerRefused = null;
    // A question that waits until this screen is in front (whenInFront()), and what is done
    // instead once its time is up
    private Runnable mAskWhenFocused = null;
    private Runnable mAskTimedOut = null;
    // Until when a question asked again may still be put up (elapsed time, which goes on while
    // the phone sleeps; 0: no such question waits). Kept when Android rebuilds this screen.
    private long mAskDeadline = 0;
    // Questions Android took away from this request so far (asked again twice at most)
    private int mTakenAway = 0;
    // The mark of this request (one per request, kept when Android rebuilds this screen)
    private String mRequestKey = null;
    // When this request came (elapsed time; kept when Android rebuilds this screen)
    private long mRequestAt = 0;
    // A screen rebuilt from what was saved long ago does not put a question up any more
    private static final long STALE_REQUEST = 5 * 60 * 1000;
    // Requests answered, by their mark: a screen Android rebuilds from what it saved before the
    // answer (when it was stopped, behind Android's PIN screen) must not ask or run them again,
    // nor answer them twice. Kept until this screen closes for good. Main thread only.
    private static final Set<String> sAnswered = new HashSet<>();
    private final ArrayList<String> mAnsweredKeys = new ArrayList<>();
    // The next request in line waits until this screen is back (afterAnswer())
    private boolean mNextWhenBack = false;

    // ---- requests that arrive while this screen is busy ----
    // Android hands a new request to this screen instead of a new one in some cases (a caller
    // that does not ask for a new task, for example). Each waits here, with the app that sent it
    // as Android named it on arrival ("" = not known), and runs once the one before is answered.
    private final ArrayList<Intent> mQueue = new ArrayList<>();
    private final ArrayList<String> mQueueCallers = new ArrayList<>();

    // A request this screen can no longer run (it is closing) goes to a new screen. The app that
    // sent it goes along through this map: only this process can fill it, so an app cannot claim
    // to be another one with a made-up token. Main thread only.
    private static final String EXTRA_HANDOVER = "net.typeblog.shelter.api.HANDOVER";
    private static final Map<String, String> sHandedOver = new HashMap<>();

    // ---- work requests ----
    // The work side answers with the activity result. A request Android hands to a work screen
    // that is busy with another one never gets a result; that screen answers through this channel
    // instead (DummyActivity.EXTRA_REPLY). Main thread only.
    private String mWorkToken = null;
    private int mWorkCode = -1;
    // When the work request was sent (SystemClock.elapsedRealtime()): see WORK_DEADLINE
    private long mWorkSentAt = 0;
    private static final Map<String, CommandActivity> sWorkWaiting = new HashMap<>();

    // One trip to the work profile at a time from this process. A request still on its way there
    // (through Android's ForwardIntentToManagedProfile) is dropped when the next command screen
    // starts its own, so two commands sent close together lost one of them. A screen sends its
    // work request only once the one before was answered or ran out of time (WORK_DEADLINE); the
    // others wait in line, each for its own answer. Main thread only.
    // The token of the work request on its way (null: none), and when it was sent (elapsed time)
    private static String sWorkBusyToken = null;
    private static long sWorkBusySince = 0;
    // The screen picked to send next, between the end of the one before and its run()
    private static CommandActivity sWorkReserved = null;
    private static final ArrayList<CommandActivity> sWorkLine = new ArrayList<>();

    // A work request whose screen was lost while it was on its way (rebuilt by Android from what
    // it saved before sending it): nobody waits for that answer any more, and the line must not
    // wait for it for ever
    private static void dropStaleWork() {
        if (sWorkBusyToken != null && SystemClock.elapsedRealtime() - sWorkBusySince > WORK_DEADLINE + 10_000) {
            DebugLog.d("API: the work profile's answer to the command before is not waited for any more");
            sWorkBusyToken = null;
        }
    }

    // Whether this screen may send its work request now; if not, it waits in line
    private boolean mayGoToWork() {
        dropStaleWork();
        if (sWorkBusyToken != null || (sWorkReserved != null && sWorkReserved != this)) {
            if (!sWorkLine.contains(this)) sWorkLine.add(this);
            DebugLog.d("API: " + mCommand + " waits until the work profile answered the command before");
            // The wait can last until the one before runs out of time: taps go to the app below
            letTouchesThrough();
            lookAtLineLater();
            return false;
        }
        sWorkLine.remove(this);
        if (sWorkReserved == this) sWorkReserved = null;
        return true;
    }

    // Waiting in line: looked at again once the request on its way must be over, whatever became
    // of its screen (one that was lost never moves the line on, and the app that sent this
    // command would wait for ever)
    private void lookAtLineLater() {
        long left = sWorkBusyToken == null ? 0
                : sWorkBusySince + WORK_DEADLINE + 10_000 - SystemClock.elapsedRealtime();
        mHandler.postDelayed(() -> {
            if (mDone || isFinishing() || isDestroyed() || !sWorkLine.contains(this)) return;
            dropStaleWork();
            nextToWork();
            if (sWorkLine.contains(this)) lookAtLineLater();
        }, Math.max(0, left) + 1000);
    }

    // This screen is done with the work profile (token: its request that ended, or null): the next
    // screen in line sends its own
    private void releaseWork(@Nullable String token) {
        sWorkLine.remove(this);
        if (sWorkReserved == this) sWorkReserved = null;
        if (token != null && token.equals(sWorkBusyToken)) sWorkBusyToken = null;
        nextToWork();
    }

    // The next screen in line sends its request, if none is on its way. Also from a screen that
    // is stopped (the phone locked or its screen off, as when a macro freezes and then locks):
    // nothing would bring it back, and its command would never run.
    private static void nextToWork() {
        if (sWorkBusyToken != null || sWorkReserved != null) return;
        while (!sWorkLine.isEmpty()) {
            CommandActivity next = sWorkLine.remove(0);
            if (next.isDestroyed() || next.isFinishing() || next.mDone) continue;
            sWorkReserved = next;
            next.mHandler.post(next::run);
            return;
        }
    }

    // A work request is signed, and the work side accepts it only until the signature runs out
    // (AuthenticationUtility.SIGNATURE_VALIDITY after it was sent). If the work profile is locked,
    // Android first shows its PIN screen: this screen's request then comes back empty, and the
    // work side answers through the reply channel once the PIN is typed (or refuses the request
    // because the PIN took too long, and says so). If the PIN screen is closed, nothing comes
    // back at all. So whatever has not come by this time will not come any more, and the caller
    // is told then (watchWork()). The extra time is for the work side to run the command.
    private static final long WORK_DEADLINE = AuthenticationUtility.SIGNATURE_VALIDITY + 15_000L;
    private static Messenger sReplyChannel = null;

    private static Messenger replyChannel() {
        if (sReplyChannel == null) {
            sReplyChannel = new Messenger(new Handler(Looper.getMainLooper()) {
                @Override
                public void handleMessage(Message msg) {
                    try {
                        Bundle data = msg.getData();
                        data.setClassLoader(CommandActivity.class.getClassLoader());
                        String token = data.getString("token");
                        if (token == null) return;
                        CommandActivity waiting = sWorkWaiting.get(token);
                        if (waiting == null || waiting.isDestroyed() || !token.equals(waiting.mWorkToken)) return;
                        waiting.workAnswered(data.getBundle("result"));
                    } catch (RuntimeException e) {
                        DebugLog.e("API: could not read the work profile's answer", e);
                    }
                }
            });
        }
        return sReplyChannel;
    }

    private void forgetWork() {
        if (mWorkToken != null && sWorkWaiting.get(mWorkToken) == this) sWorkWaiting.remove(mWorkToken);
        mWorkToken = null;
        mWorkCode = -1;
        mWorkEmpty = false;
    }

    // ---- slow commands (main.updateCheck, FeatureGroup.slowCommands) ----
    // They run on a thread of their own. The answer goes to whichever copy of this screen is
    // waiting for it (Android may recreate the screen meanwhile); if none is, it is sent from
    // here. All of this is touched on the main thread only.
    private static final Map<String, CommandActivity> sSlowWaiting = new HashMap<>();
    // Still working on these
    private static final Set<String> sSlowRunning = new HashSet<>();
    // Answers already sent while no screen was waiting (a recreated screen then just closes)
    private static final Set<String> sSlowSent = new HashSet<>();
    private String mSlowToken = null;

    private interface SlowWork {
        Bundle run() throws Exception;
    }

    private void runSlow(SlowWork work) {
        final String token = java.util.UUID.randomUUID().toString();
        mSlowToken = token;
        sSlowWaiting.put(token, this);
        sSlowRunning.add(token);
        final android.content.Context app = getApplicationContext();
        final String asked = mAsked == null ? "" : mAsked;
        final String request = mRequestId;
        final boolean isPrivate = mPrivate;
        final String caller = mCaller;
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            Bundle r;
            try {
                r = work.run();
            } catch (Exception e) {
                DebugLog.e("API: " + asked + " failed", e);
                r = PlusCommands.error(e.toString());
            }
            final Bundle answer = r != null ? r : PlusCommands.error("Unknown command " + asked);
            main.post(() -> {
                sSlowRunning.remove(token);
                CommandActivity waiting = sSlowWaiting.remove(token);
                if (waiting != null && !waiting.isDestroyed()) {
                    waiting.done(answer);
                } else {
                    // Nobody on screen waits for it: answer the automation app from here
                    Api.sendResult(app, asked, request, answer, isPrivate, caller);
                    if (sSlowSent.size() > 20) sSlowSent.clear();
                    sSlowSent.add(token);
                }
            });
        }, "Shelter API").start();
        letTouchesThrough();
    }

    // A slow command can take up to a minute. This screen stays meanwhile (it keeps Shelter
    // running at full speed), but it must not take the user's taps: they go to the app below.
    // Android 12 and later only let taps through another app's window when it is fully
    // transparent, so it is made so. Back still closes it; the answer is then sent anyway.
    private void letTouchesThrough() {
        android.view.Window window = getWindow();
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        android.view.WindowManager.LayoutParams params = window.getAttributes();
        params.alpha = 0f;
        window.setAttributes(params);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mHandler.removeCallbacksAndMessages(null);
        // Never keep a closed screen around; a recreated one takes over (see onCreate)
        if (mSlowToken != null && sSlowWaiting.get(mSlowToken) == this) sSlowWaiting.remove(mSlowToken);
        if (mWorkToken != null && sWorkWaiting.get(mWorkToken) == this) sWorkWaiting.remove(mWorkToken);
        // Still waiting in line for another command's trip to the work profile
        boolean queued = sWorkLine.contains(this) || sWorkReserved == this;
        if (isChangingConfigurations()) {
            // Recreated: the new screen keeps the request on its way, and takes this one's place
            // in line (onCreate)
            sWorkLine.remove(this);
            if (sWorkReserved == this) sWorkReserved = null;
        } else {
            // Gone: the next command in line goes to the work profile
            releaseWork(mWorkToken);
        }
        // Closed for good (Back) with requests still waiting their turn: each gets an answer.
        // (Android may not let a screen that is gone start new ones.) A screen that is only
        // recreated keeps them (onSaveInstanceState).
        if (isFinishing() && !isChangingConfigurations()) {
            // Closed while the work profile had not answered (Back while Android's work PIN
            // screen was up, for example), or before its turn came: its answer could no longer
            // find this screen. Likewise while Shelter's lock was asking (its answer goes nowhere
            // now), or after it passed, before the command ran.
            if (mCheckKey != null) forgetCheck(mCheckKey);
            if (mRequestKey != null) sAnswered.remove(mRequestKey);
            sAnswered.removeAll(mAnsweredKeys);
            if (!mDone && (mWorkToken != null || queued || mChecking != null || mRunWhenBack)) {
                mDone = true;
                String why = mWorkToken != null || queued ? getString(R.string.api_work_no_answer)
                        : mChecking != null ? getString(R.string.api_lock_refused)
                        : "Shelter was closed before this command ran. Send it again.";
                try {
                    Api.sendResult(getApplicationContext(), mAsked == null ? "" : mAsked, mRequestId,
                            PlusCommands.error(why), mPrivate, mCaller);
                } catch (RuntimeException e) {
                    DebugLog.e("API: could not answer a request", e);
                }
            }
            while (!mQueue.isEmpty()) {
                notRun(mQueue.remove(0), mQueueCallers.remove(0), "Shelter was closed before this command ran. Send it again.");
            }
        }
    }

    // Answers a request that could not run
    private void notRun(Intent request, @Nullable String caller, String why) {
        try {
            String command = request.getStringExtra(Api.EXTRA_COMMAND);
            Api.sendResult(getApplicationContext(), command == null ? "" : command,
                    request.getStringExtra(Api.EXTRA_REQUEST), PlusCommands.error(why),
                    Api.isPrivateAnswer(command, null), caller == null || caller.isEmpty() ? null : caller);
        } catch (RuntimeException e) {
            DebugLog.e("API: could not answer a request", e);
        }
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            // Recreated (rotation) while waiting: the answer still arrives here
            mCommand = savedInstanceState.getString("command");
            mAsked = savedInstanceState.getString("asked", mCommand);
            mRequestId = savedInstanceState.getString("request");
            mArgs = savedInstanceState.getBundle("args");
            mSlowToken = savedInstanceState.getString("slow");
            mOwnerAsked = savedInstanceState.getBoolean("ownerAsked", false);
            mChecking = savedInstanceState.getString("checking");
            mCheckKey = savedInstanceState.getString("checkKey");
            mRequestKey = savedInstanceState.getString("requestKey");
            mRequestAt = savedInstanceState.getLong("requestAt", 0);
            mTakenAway = savedInstanceState.getInt("takenAway", 0);
            mAskDeadline = savedInstanceState.getLong("askDeadline", 0);
            ArrayList<String> answeredKeys = savedInstanceState.getStringArrayList("answeredKeys");
            if (answeredKeys != null) mAnsweredKeys.addAll(answeredKeys);
            mOwnerRefused = savedInstanceState.getBundle("ownerRefused");
            mCaller = savedInstanceState.getString("caller");
            // Unknown: the safe side
            mPrivate = savedInstanceState.getBoolean("private", true);
            mDone = savedInstanceState.getBoolean("done", false);
            mWorkToken = savedInstanceState.getString("work");
            mWorkCode = savedInstanceState.getInt("workCode", -1);
            ArrayList<Intent> queue = savedInstanceState.getParcelableArrayList("queue");
            ArrayList<String> callers = savedInstanceState.getStringArrayList("queueCallers");
            if (queue != null && callers != null && queue.size() == callers.size()) {
                mQueue.addAll(queue);
                mQueueCallers.addAll(callers);
            }
            // Answered after this was saved (the old screen was stopped, and Android rebuilt it
            // from what it had saved then): not asked, run or answered again
            if (mRequestKey != null && sAnswered.contains(mRequestKey)) {
                mDone = true;
                mChecking = null;
                if (mCheckKey != null) forgetCheck(mCheckKey);
            }
            if (mDone) {
                // Answered; the next request was about to start
                afterAnswer();
                return;
            }
            // The work side's answer may still come through the reply channel
            if (mWorkToken != null) {
                sWorkWaiting.put(mWorkToken, this);
                mWorkSentAt = savedInstanceState.getLong("workSentAt", SystemClock.elapsedRealtime());
                if (savedInstanceState.getBoolean("workEmpty", false)) {
                    mWorkEmpty = true;
                    waitForReply();
                } else {
                    watchWork();
                }
            }
            if (mSlowToken != null) {
                if (sSlowSent.remove(mSlowToken)) {
                    // Answered while the screen was being recreated
                    mDone = true;
                    afterAnswer();
                } else if (sSlowRunning.contains(mSlowToken)) {
                    sSlowWaiting.put(mSlowToken, this);
                    letTouchesThrough();
                } else {
                    // Shelter was restarted meanwhile: the work was lost
                    done(PlusCommands.error("Shelter was restarted before the answer was ready. Send the command again."));
                }
            }
            // Was waiting for another command's trip to the work profile: back in line
            if (savedInstanceState.getBoolean("workQueued", false) && mWorkToken == null && mSlowToken == null
                    && mCommand != null && mArgs != null) {
                if (mRequestAt > 0 && SystemClock.elapsedRealtime() - mRequestAt > STALE_REQUEST) {
                    // Brought back long after (Shelter's process had ended meanwhile): its check,
                    // if it needed one, was for then
                    DebugLog.d("API: " + mCommand + " did not run, it was brought back too late");
                    done(PlusCommands.error("Shelter was closed before this command ran. Send it again."));
                } else {
                    run();
                }
            } else if (mChecking != null && mWorkToken == null && mSlowToken == null
                    && mCommand != null && mArgs != null) {
                boolean owner = "owner".equals(mChecking);
                long[] passedAt = mCheckKey == null ? null : sChecksPassed.remove(mCheckKey);
                if (passedAt != null) {
                    // Rebuilt after the check passed behind Android's PIN screen (or while this
                    // screen was being rebuilt): the old screen left the command to this one
                    forgetCheck(mCheckKey);
                    if (owner) mArgs.putBoolean("owner", true);
                    mChecking = null;
                    runIfStill(passedAt);
                } else if (mCheckKey != null && sChecksRefused.remove(mCheckKey)) {
                    // Refused while this screen was being rebuilt
                    forgetCheck(mCheckKey);
                    mChecking = null;
                    refuseCheck(owner);
                } else if (mCheckKey != null && AppLock.isOpen(sChecksOpen.get(mCheckKey))) {
                    // The old screen's question is still up (Android 11 and later keep it over a
                    // turned screen), or its answer is on its way: this screen takes it
                    sCheckOwners.put(mCheckKey, this);
                    mAdopted = true;
                } else {
                    // Rebuilt while Shelter's lock was asking, and that question is gone: ask
                    // again. Not once its time is up (a question taken away, then Shelter's
                    // process ended while the phone slept), nor for a request from long ago.
                    long now = SystemClock.elapsedRealtime();
                    boolean again = mAskDeadline > 0 || mTakenAway > 0;
                    if ((mAskDeadline > 0 && now > mAskDeadline) || (mRequestAt > 0 && now - mRequestAt > STALE_REQUEST)) {
                        DebugLog.d("API: " + mCommand + " was not back in front to be asked again");
                        if (mCheckKey != null) forgetCheck(mCheckKey);
                        mChecking = null;
                        refuseCheck(owner);
                    } else if (owner) {
                        askOwner(mOwnerRefused, again);
                    } else {
                        askLaunch(again);
                    }
                }
            }
            return;
        }
        start(getIntent(), callerPackage());
    }

    // Another request while this screen is still here. The app that sent it can only be read
    // now: Android names it while onNewIntent runs.
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String caller = newCaller(intent);
        if (isFinishing() || isDestroyed()) {
            // Answered the last one and closing: a new screen takes it
            handOver(intent, caller);
            return;
        }
        DebugLog.d("API: a request came while another one runs, it waits its turn");
        mQueue.add(intent);
        mQueueCallers.add(caller == null ? "" : caller);
    }

    // After an answer: the next request that waits, or close
    private void afterAnswer() {
        if (mQueue.isEmpty()) {
            finish();
            return;
        }
        if (mStopped && !isFinishing() && !isDestroyed()) {
            // Answered behind Android's PIN screen: Android may yet rebuild this screen from what
            // it saved before (with the request just answered, and the next ones in line), and
            // one started now would run twice. Started once this screen is back, or in the
            // rebuilt one. Not back after a while with the phone awake and unlocked (the home
            // screen was pressed): closed, which answers the ones in line (onDestroy()); started
            // in the background, their questions came up over whatever app was in front. With
            // the phone locked or its screen off (a macro that runs then), nothing brings this
            // screen back and nobody is in another app: started all the same.
            mNextWhenBack = true;
            mHandler.postDelayed(() -> {
                if (!mNextWhenBack || !mStopped || isFinishing() || isDestroyed()) return;
                mNextWhenBack = false;
                if (awakeAndUnlocked()) {
                    DebugLog.d("API: this screen did not come back, the requests in line are answered");
                    finish();
                } else {
                    next();
                }
            }, 30_000);
            return;
        }
        // Not from inside the callback that answered
        mHandler.post(this::next);
    }

    private void next() {
        if (mQueue.isEmpty()) {
            if (!isFinishing()) finish();
            return;
        }
        Intent in = mQueue.remove(0);
        String caller = mQueueCallers.remove(0);
        if (isFinishing() || isDestroyed()) {
            // Closing meanwhile: new screens take this one and the rest
            handOver(in, caller);
            while (!mQueue.isEmpty()) handOver(mQueue.remove(0), mQueueCallers.remove(0));
            return;
        }
        // A clean slate for the new request (the answered one stays known until this screen
        // closes: see sAnswered)
        mNextWhenBack = false;
        if (mRequestKey != null) mAnsweredKeys.add(mRequestKey);
        mRequestKey = null;
        mRequestAt = 0;
        mAskDeadline = 0;
        mAskTimedOut = null;
        forgetWork();
        mCommand = null;
        mAsked = null;
        mRequestId = null;
        mArgs = null;
        mDone = false;
        mCaller = null;
        mPrivate = false;
        mOwnerAsked = false;
        mChecking = null;
        if (mCheckKey != null) forgetCheck(mCheckKey);
        mCheckKey = null;
        mRunWhenBack = false;
        mAdopted = false;
        mOwnerRefused = null;
        mAskWhenFocused = null;
        mTakenAway = 0;
        mSlowToken = null;
        android.view.Window window = getWindow();
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        android.view.WindowManager.LayoutParams params = window.getAttributes();
        params.alpha = 1f;
        window.setAttributes(params);
        start(in, caller.isEmpty() ? null : caller);
    }

    // Gives a request to a new screen of its own, with the app that sent it
    private void handOver(Intent request, @Nullable String caller) {
        String token = java.util.UUID.randomUUID().toString();
        try {
            sHandedOver.put(token, caller == null ? "" : caller);
            Intent again = new Intent(request.getAction());
            again.setComponent(new android.content.ComponentName(this, CommandActivity.class));
            if (request.getExtras() != null) again.putExtras(request.getExtras());
            again.putExtra(EXTRA_HANDOVER, token);
            again.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            startActivity(again);
        } catch (RuntimeException e) {
            sHandedOver.remove(token);
            DebugLog.e("API: could not pass a request on", e);
            notRun(request, caller, "Shelter was busy. Send the command again.");
        }
    }

    // The app a request handed over by this process came from ("" = not known), or null when the
    // request was not handed over
    @Nullable
    private static String handedOverCaller(Intent in) {
        try {
            String token = in.getStringExtra(EXTRA_HANDOVER);
            return token == null ? null : sHandedOver.remove(token);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // The app that sent a request that arrived through onNewIntent (null: not known). Only the
    // referrer: getCallingPackage() would name the app of this screen's first request.
    @Nullable
    private String newCaller(Intent intent) {
        try {
            String handedOver = handedOverCaller(intent);
            if (handedOver != null) return handedOver.isEmpty() ? null : handedOver;
            if (intent.hasExtra(Intent.EXTRA_REFERRER) || intent.hasExtra(Intent.EXTRA_REFERRER_NAME)) return null;
            // getReferrer() looks at the screen's intent first, then at the app Android names for
            // the intent being delivered now
            Intent current = getIntent();
            setIntent(intent);
            try {
                android.net.Uri referrer = getReferrer();
                if (referrer != null && "android-app".equals(referrer.getScheme())) {
                    String host = referrer.getHost();
                    if (host != null && !host.isEmpty()) return host;
                }
            } finally {
                setIntent(current);
            }
        } catch (RuntimeException e) {
            DebugLog.d("API: could not tell which app sent the command: " + e);
        }
        return null;
    }

    // Runs one request. caller: the app that sent it (null: not known).
    private void start(Intent in, @Nullable String caller) {
        mRequestKey = java.util.UUID.randomUUID().toString();
        mRequestAt = SystemClock.elapsedRealtime();
        mCommand = in.getStringExtra(Api.EXTRA_COMMAND);
        mAsked = mCommand;
        mRequestId = in.getStringExtra(Api.EXTRA_REQUEST);
        mCaller = caller;
        // By the name until the arguments are known (then again below)
        mPrivate = Api.isPrivateAnswer(mCommand, null);
        if (Utility.isProfileOwner(this)) {
            // Automation apps talk to the personal side; it passes work commands on
            mQueue.clear();
            mQueueCallers.clear();
            finish();
            return;
        }
        if (!Api.allowed()) {
            Toast.makeText(this, R.string.api_not_allowed, Toast.LENGTH_LONG).show();
            done(PlusCommands.error(getString(R.string.api_not_allowed)));
            return;
        }
        if (!LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_HAS_SETUP)) {
            done(PlusCommands.error(getString(R.string.work_profile_not_found)));
            return;
        }
        try {
            mArgs = Api.argsFrom(in);
        } catch (IllegalArgumentException e) {
            done(PlusCommands.error(e.getMessage()));
            return;
        }
        // Judged once, on the request as it came (later steps add arguments of their own)
        mPrivate = Api.isPrivateAnswer(mCommand, mArgs);
        switch (Api.access(mCommand, mArgs)) {
            case UNKNOWN:
                done(PlusCommands.error("No command given (extra \"command\")"));
                return;
            case NEVER:
                done(PlusCommands.error(mCommand + " is not available to other apps"));
                return;
            case DANGEROUS:
                if (!Api.dangerousAllowed()) {
                    done(PlusCommands.error(getString(R.string.api_dangerous_off)));
                    return;
                }
                break;
            default:
                break;
        }
        String invalid = Api.validate(mCommand, mArgs);
        if (invalid != null) {
            done(PlusCommands.error(invalid));
            return;
        }
        if (PlusCommands.MODE_APPLY.equals(mCommand)) mArgs.putBoolean("automation", true);

        // Leaving a kids mode, or changing what could end it, needs the owner, every time
        if (ownerOnlyInKids(mCommand) && PlusConditionsMain.kidsMode() && AppLock.isAvailable(this)) {
            askOwner(null);
            return;
        }
        // Waking work apps is behind the same check as opening them
        if (Api.wakesApps(mCommand, mArgs) && AppLock.isLaunchLocked() && !AppLock.recentlyUnlocked()) {
            askLaunch();
            return;
        }
        run();
    }

    private void askLaunch() {
        askLaunch(false);
    }

    // again: asked again after Android took the question away (whenInFront())
    private void askLaunch(boolean again) {
        if (AppLock.recentlyUnlocked()) {
            // Passed a moment ago (the screen was rebuilt after the answer)
            mChecking = null;
            run();
            return;
        }
        mChecking = "launch";
        ask(newCheckKey(), getString(R.string.app_lock_launch_title), again);
    }

    private String newCheckKey() {
        // The question before (asked by the screen this one was rebuilt from) is not waited for
        if (mCheckKey != null) forgetCheck(mCheckKey);
        mAdopted = false;
        mCheckKey = java.util.UUID.randomUUID().toString();
        return mCheckKey;
    }

    // Shelter's lock for this command, once this screen is in front. Its answers go to whichever
    // screen holds the check then (checkAnswered()). again: see whenInFront().
    private void ask(final String key, String title, boolean again) {
        sCheckOwners.put(key, this);
        Runnable question = () -> {
            if (!key.equals(mCheckKey) || mChecking == null || mDone) return;
            mAskDeadline = 0;
            Object asked = AppLock.authenticateHandedOn(this, title,
                    () -> checkAnswered(key, CHECK_PASSED),
                    () -> checkAnswered(key, CHECK_REFUSED),
                    () -> checkAnswered(key, CHECK_TAKEN_AWAY));
            if (asked != null && sCheckOwners.containsKey(key)) sChecksOpen.put(key, asked);
        };
        if (!again) {
            mAskDeadline = 0;
            whenInFront(question, question, 2000);
            return;
        }
        // A minute of real time (or what is left of it, in a screen Android rebuilt)
        long now = SystemClock.elapsedRealtime();
        if (mAskDeadline <= now) mAskDeadline = now + 60_000;
        whenInFront(question, () -> {
            DebugLog.d("API: " + mCommand + " was not back in front to be asked again");
            mAskDeadline = 0;
            checkAnswered(key, CHECK_REFUSED);
        }, mAskDeadline - now);
    }

    // Put up while this screen is still on its way to the front, the question can be taken away
    // by Android at once (it still counts the app below as in front). Asked once this screen has
    // the focus; not within wait (ms): timedOut. A first question is asked after two seconds all
    // the same (a phone that is locked, for example). One asked again after Android took the
    // first away waits a minute, then counts as not answered: what took it away may still be in
    // front (on Android 10, a PIN screen left over from the one taken away). That minute is real
    // time: the timer stops while the phone sleeps, and an old command must not ask hours later.
    // No check possible on this phone (no screen lock): nothing to wait for.
    private void whenInFront(Runnable ask, Runnable timedOut, long wait) {
        if (hasWindowFocus() || !AppLock.isAvailable(this)) {
            ask.run();
            return;
        }
        mAskWhenFocused = ask;
        mAskTimedOut = timedOut;
        mHandler.postDelayed(() -> {
            if (mAskWhenFocused != ask) return;
            mAskWhenFocused = null;
            mAskTimedOut = null;
            if (!isFinishing() && !isDestroyed()) timedOut.run();
        }, wait);
    }

    // When this screen last got the focus (elapsed time)
    private long mFocusSince = 0;

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            mFocusSince = SystemClock.elapsedRealtime();
            watchAdopted();
        }
        if (!hasFocus || mAskWhenFocused == null) return;
        Runnable ask = mAskWhenFocused;
        Runnable timedOut = mAskTimedOut;
        mAskWhenFocused = null;
        mAskTimedOut = null;
        if (isFinishing() || isDestroyed()) return;
        if (mAskDeadline > 0 && SystemClock.elapsedRealtime() > mAskDeadline && timedOut != null) {
            // Its time ran out while the timer stood still (the phone slept, Shelter was on hold)
            timedOut.run();
        } else {
            ask.run();
        }
    }

    // A question taken over from the screen this one was rebuilt from (mAdopted) is up over this
    // screen (a prompt holds the focus) or answered. This screen in front for a few seconds while
    // it still waits: that question went without an answer (Android always answers; one that did
    // not would leave this see-through screen over the app, and the app that sent the command
    // waiting). Taken away, then: asked again.
    private void watchAdopted() {
        if (!mAdopted || mChecking == null || mCheckKey == null) return;
        final String key = mCheckKey;
        mHandler.postDelayed(() -> {
            if (!mAdopted || !key.equals(mCheckKey) || mChecking == null || mDone || isFinishing()
                    || isDestroyed() || !hasWindowFocus() || SystemClock.elapsedRealtime() - mFocusSince < 3000) return;
            DebugLog.d("API: the question taken over is not up any more, asking again");
            checkAnswered(key, CHECK_TAKEN_AWAY);
        }, 3000);
    }

    // The answer to a check, for the screen that holds it now
    private static void checkAnswered(String key, int answer) {
        sChecksOpen.remove(key);
        CommandActivity holder = sCheckOwners.get(key);
        // Closed for good meanwhile: the app that sent the command was answered then
        if (holder == null) return;
        if (holder.isDestroyed()) {
            // Being rebuilt by Android: the new screen takes the answer (onCreate()). Taken away,
            // it asks again.
            if (answer == CHECK_PASSED) sChecksPassed.put(key, AppLock.moment());
            if (answer == CHECK_REFUSED) sChecksRefused.add(key);
            return;
        }
        if (holder.isFinishing() || !key.equals(holder.mCheckKey) || holder.mChecking == null) return;
        holder.checkAnswered(answer);
    }

    private void checkAnswered(int answer) {
        boolean owner = "owner".equals(mChecking);
        if (answer == CHECK_PASSED) {
            sCheckOwners.remove(mCheckKey);
            mChecking = null;
            if (owner) mArgs.putBoolean("owner", true);
            checkPassed(mCheckKey);
            return;
        }
        if (answer == CHECK_TAKEN_AWAY && ++mTakenAway <= 2) {
            // Taken away by Android, not by the person: with a rebuild (of the screen that asked,
            // or of Android's own PIN screen on Android 10), the screen going off, another app's
            // question in its place. Asked again once this screen is in front again, twice at
            // most. (After the focus has moved: what took the question away has it.)
            final String was = mCheckKey;
            mHandler.postDelayed(() -> {
                if (!was.equals(mCheckKey) || mChecking == null || mDone || isFinishing() || isDestroyed()) return;
                if (leftForGood()) {
                    // The person went elsewhere (the home screen): no use waiting a minute
                    DebugLog.d("API: " + mCommand + " was left while Shelter's lock asked");
                    sCheckOwners.remove(mCheckKey);
                    mChecking = null;
                    refuseCheck(owner);
                    return;
                }
                if (owner) {
                    askOwner(mOwnerRefused, true);
                } else {
                    askLaunch(true);
                }
            }, 500);
            return;
        }
        // Refused, or taken away once too often
        sCheckOwners.remove(mCheckKey);
        mChecking = null;
        refuseCheck(owner);
    }

    // Stopped with the phone awake and unlocked, on Android 11 or later (which has no PIN screens
    // of its own over this one): the person went to another app or the home screen, and this
    // screen is not in the recent apps to come back from
    private boolean leftForGood() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mStopped && awakeAndUnlocked();
    }

    // The screen is on and the lock screen is not up (false when that cannot be told)
    private boolean awakeAndUnlocked() {
        try {
            android.os.PowerManager power = getSystemService(android.os.PowerManager.class);
            android.app.KeyguardManager keyguard = getSystemService(android.app.KeyguardManager.class);
            return power != null && power.isInteractive() && keyguard != null && !keyguard.isKeyguardLocked();
        } catch (RuntimeException e) {
            return false;
        }
    }

    // The lock was not passed: the app that sent the command hears so
    private void refuseCheck(boolean owner) {
        if (!owner) {
            done(PlusCommands.error(getString(R.string.api_lock_refused)));
            return;
        }
        if (mOwnerRefused != null) {
            done(mOwnerRefused);
            return;
        }
        Bundle r = PlusCommands.error(getString(PlusCommands.MODE_APPLY.equals(mCommand)
                ? R.string.modes_kids_locked : R.string.api_lock_refused));
        r.putBoolean("kidsLocked", true);
        done(r);
    }

    // Done with a check: nothing waits for its answer any more
    private static void forgetCheck(String key) {
        sChecksPassed.remove(key);
        sChecksRefused.remove(key);
        sChecksOpen.remove(key);
        sCheckOwners.remove(key);
    }

    // The lock's check passed. Behind Android's PIN screen (stopped), this screen may yet be
    // rebuilt from what was saved before the answer, which would ask again and run the command a
    // second time: it runs once this screen is back instead, or in the rebuilt one (onCreate()).
    private void checkPassed(String key) {
        if (mStopped && !isFinishing() && !isDestroyed()) {
            sChecksPassed.put(key, AppLock.moment());
            mRunWhenBack = true;
            // Not back after a while (the home screen was pressed as the PIN passed, and this
            // screen is not in the recent apps to come back from): closed, which answers the app
            // that sent the command (onDestroy())
            mHandler.postDelayed(() -> {
                if (!mRunWhenBack || !mStopped || mDone || isFinishing() || isDestroyed()
                        || !key.equals(mCheckKey)) return;
                DebugLog.d("API: " + mCommand + " did not run, its screen did not come back after the check");
                finish();
            }, 30_000);
            return;
        }
        run();
    }

    @Override
    protected void onStart() {
        super.onStart();
        mStopped = false;
        if (mRunWhenBack) {
            mRunWhenBack = false;
            long[] passedAt = mCheckKey == null ? null : sChecksPassed.remove(mCheckKey);
            if (!mDone && !isFinishing()) runIfStill(passedAt);
        }
        if (mNextWhenBack) {
            mNextWhenBack = false;
            mHandler.post(this::next);
        }
    }

    // A check passed while this screen was stopped (behind Android's PIN screen): the command
    // runs now only if the screen stayed on since, and within half a minute. A phone put away
    // after the PIN (the power button as it passed) may be in other hands when this screen is
    // back, as everywhere else in Shelter's lock.
    private void runIfStill(@Nullable long[] passedAt) {
        if (AppLock.stillNow(passedAt, 30_000)) {
            run();
            return;
        }
        DebugLog.d("API: " + mCommand + " did not run, the screen went off after the check");
        done(PlusCommands.error("The screen went off before this command ran. Send it again."));
    }

    @Override
    protected void onStop() {
        super.onStop();
        mStopped = true;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("command", mCommand);
        outState.putString("asked", mAsked);
        outState.putString("request", mRequestId);
        outState.putBundle("args", mArgs);
        outState.putString("slow", mSlowToken);
        outState.putBoolean("ownerAsked", mOwnerAsked);
        outState.putString("checking", mChecking);
        outState.putString("checkKey", mCheckKey);
        outState.putString("requestKey", mRequestKey);
        outState.putLong("requestAt", mRequestAt);
        outState.putInt("takenAway", mTakenAway);
        outState.putLong("askDeadline", mAskDeadline);
        outState.putStringArrayList("answeredKeys", new ArrayList<>(mAnsweredKeys));
        outState.putBundle("ownerRefused", mOwnerRefused);
        outState.putString("caller", mCaller);
        outState.putBoolean("private", mPrivate);
        outState.putBoolean("done", mDone);
        outState.putString("work", mWorkToken);
        outState.putInt("workCode", mWorkCode);
        outState.putLong("workSentAt", mWorkSentAt);
        outState.putBoolean("workEmpty", mWorkEmpty);
        outState.putBoolean("workQueued", sWorkLine.contains(this) || sWorkReserved == this);
        outState.putParcelableArrayList("queue", new ArrayList<>(mQueue));
        outState.putStringArrayList("queueCallers", new ArrayList<>(mQueueCallers));
    }

    // The app that sent this command, as Android names it: the caller when this screen was
    // started for a result, otherwise the app that started it. Not when the intent names a
    // referrer itself (any app can write that). null: not known.
    private String callerPackage() {
        // A request a closing screen of this process passed on: the app it named
        String handedOver = handedOverCaller(getIntent());
        if (handedOver != null) return handedOver.isEmpty() ? null : handedOver;
        try {
            String calling = getCallingPackage();
            if (calling != null && !calling.isEmpty()) return calling;
            Intent in = getIntent();
            if (in.hasExtra(Intent.EXTRA_REFERRER) || in.hasExtra(Intent.EXTRA_REFERRER_NAME)) return null;
            android.net.Uri referrer = getReferrer();
            if (referrer != null && "android-app".equals(referrer.getScheme())) {
                String host = referrer.getHost();
                if (host != null && !host.isEmpty()) return host;
            }
        } catch (RuntimeException e) {
            DebugLog.d("API: could not tell which app sent the command: " + e);
        }
        return null;
    }

    private void run() {
        DebugLog.d("API: " + mCommand + " (from another app)");
        // A private event of this request may come back before its answer (Api.emit)
        if (mPrivate) Api.privateRequestRuns(mCaller);
        if (mCommand.startsWith("main.")) {
            runMain();
            return;
        }
        // Another command's trip to the work profile first (releaseWork() runs this again)
        if (mDone || !mayGoToWork()) return;
        Intent work = new Intent(DummyActivity.RUN_COMMAND);
        try {
            Utility.transferIntentToProfile(this, work);
        } catch (RuntimeException e) {
            done(PlusCommands.error(getString(R.string.work_profile_unreachable)));
            return;
        }
        work.putExtra("method", mCommand);
        work.putExtra("args", mArgs);
        work.putExtra("quiet", true);
        Utility.attachLink(this, work);
        forgetWork();
        mWorkToken = java.util.UUID.randomUUID().toString();
        sWorkBusyToken = mWorkToken;
        sWorkBusySince = SystemClock.elapsedRealtime();
        sWorkSeq = (sWorkSeq + 1) % 1000;
        mWorkCode = REQUEST_WORK + sWorkSeq;
        sWorkWaiting.put(mWorkToken, this);
        work.putExtra(DummyActivity.EXTRA_REPLY, replyChannel());
        work.putExtra(DummyActivity.EXTRA_REPLY_TOKEN, mWorkToken);
        try {
            startActivityForResult(work, mWorkCode);
        } catch (RuntimeException e) {
            String token = mWorkToken;
            forgetWork();
            releaseWork(token);
            done(PlusCommands.error(getString(R.string.work_profile_unreachable)));
            return;
        }
        mWorkSentAt = SystemClock.elapsedRealtime();
        watchWork();
    }

    // The caller always gets an answer: if the work side's has not come by WORK_DEADLINE, it
    // will not come (see there). Runs on the main thread even while this screen is behind
    // Android's PIN screen.
    private void watchWork() {
        final String token = mWorkToken;
        if (token == null) return;
        long left = mWorkSentAt + WORK_DEADLINE - SystemClock.elapsedRealtime();
        mHandler.postDelayed(() -> {
            if (!token.equals(mWorkToken) || mDone) return;
            DebugLog.d("API: no answer from the work profile for " + mCommand);
            workAnswered(PlusCommands.error(getString(R.string.api_work_no_answer)));
        }, Math.max(0, left));
    }

    // The activity result came without an answer
    private boolean mWorkEmpty = false;

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // Only the result of the request that waits now (not a late one of an earlier request)
        if (mWorkToken == null || requestCode != mWorkCode) return;
        Bundle result = data != null ? data.getBundleExtra("result") : null;
        if (result == null) {
            // Nothing came back. If the work side took the request on a screen that was busy, or
            // Android showed the work PIN screen (or "turn on work apps") first, its answer comes
            // through the reply channel: wait for it before saying it failed.
            mWorkEmpty = true;
            waitForReply();
            return;
        }
        workAnswered(result);
    }

    // Until WORK_DEADLINE (watchWork()), and at least 6 seconds: the work profile's process may
    // still be starting. This screen lets taps through meanwhile, as for slow commands.
    private void waitForReply() {
        letTouchesThrough();
        final String token = mWorkToken;
        if (token == null) return;
        long left = mWorkSentAt + WORK_DEADLINE - SystemClock.elapsedRealtime();
        mHandler.postDelayed(() -> {
            if (!token.equals(mWorkToken) || mDone) return;
            workAnswered(PlusCommands.error(getString(R.string.api_work_no_answer)));
        }, Math.max(6000, left));
    }

    // The work side's answer (null: none came)
    private void workAnswered(@Nullable Bundle result) {
        String token = mWorkToken;
        forgetWork();
        // The next command in line may go to the work profile now
        releaseWork(token);
        if (mDone) return;
        // The work side knows best whether a kids mode is on (this side's copy can be old):
        // if it refused for that reason, ask the owner and send the command once more
        if (result != null && result.getBoolean("kidsLocked", false) && ownerOnlyInKids(mCommand)
                && !mOwnerAsked && !isFinishing() && AppLock.isAvailable(this)) {
            askOwner(result);
            return;
        }
        if (result != null && result.getBoolean("ok", false)) afterWork();
        done(result != null ? result : PlusCommands.error(getString(R.string.work_profile_unreachable)));
    }

    // A work command went through: the personal side's copy of what it changed follows
    private void afterWork() {
        if (ServiceCommands.SET_SCREENSHOT_SYNC.equals(mCommand) && mArgs != null) {
            // "Sync Work Screenshots" is kept in both profiles: the personal side accepts the
            // pictures and offers the link only while its own copy is on
            try {
                boolean enabled = mArgs.getBoolean("enabled");
                net.typeblog.shelter.util.SettingsManager.getInstance().setScreenshotSyncEnabled(enabled);
                if (enabled) {
                    net.typeblog.shelter.services.ScreenshotSinkService.startIfEnabled(this);
                } else {
                    net.typeblog.shelter.services.ScreenshotSinkService.stop(this);
                }
                net.typeblog.shelter.services.Tiles.refresh(this);
            } catch (RuntimeException e) {
                DebugLog.e("API: could not change the personal side's screenshot sync", e);
            }
        }
    }

    // Shelter's lock for a command only the owner may send in a kids mode; then sends it on the
    // owner's behalf. refused: the work side's answer to give if the lock is not answered (null:
    // a refusal made here, with kidsLocked=true like the work side's).
    private void askOwner(@Nullable Bundle refused) {
        askOwner(refused, false);
    }

    // again: asked again after Android took the question away (whenInFront())
    private void askOwner(@Nullable Bundle refused, boolean again) {
        mOwnerAsked = true;
        mChecking = "owner";
        mOwnerRefused = refused;
        String title = getString(PlusCommands.MODE_APPLY.equals(mCommand)
                ? R.string.modes_kids_leave : R.string.modes_kids_owner_title);
        ask(newCheckKey(), title, again);
    }

    // ---- commands the personal side answers itself ----
    private void runMain() {
        LocalStorageManager storage = LocalStorageManager.getInstance();
        switch (mCommand) {
            case "main.status": {
                Bundle r = PlusCommands.ok();
                r.putString("mode", PlusConditionsMain.mode());
                r.putBoolean("kids", PlusConditionsMain.kidsMode());
                r.putBoolean("focus", PlusConditionsMain.focusRunning());
                r.putLong("focusUntil", PlusConditionsMain.focusUntil());
                r.putLong("minutesToday", PlusConditionsMain.minutesToday());
                r.putString("notificationCounts", storage.getString(PlusConditionsMain.PREF_COUNTS, "{}"));
                r.putString("version", Updater.currentVersion(this));
                r.putInt("apiVersion", Api.VERSION);
                r.putBoolean("dangerousAllowed", Api.dangerousAllowed());
                r.putBoolean("eventsOn", storage.getBoolean(Api.PREF_EVENTS, true));
                r.putBoolean("receiversOnly", Api.receiversRestricted());
                r.putBoolean("link", net.typeblog.shelter.util.SettingsManager.getInstance().getScreenshotSyncEnabled());
                done(r);
                return;
            }
            case Api.CMD_RECEIVERS: {
                // Who may receive answers and events, and which app Shelter saw sending this
                Bundle r = Api.receiversAnswer(this);
                r.putString("caller", mCaller == null ? "" : mCaller);
                done(r);
                return;
            }
            case Api.CMD_SET_RECEIVERS: {
                // only: just the chosen apps (default when packages are given) or everyone.
                // packages: the chosen apps, replacing the list (without it the list is kept).
                Object only = mArgs.get("only");
                if (only != null && !(only instanceof Boolean)) {
                    done(PlusCommands.error("only must be true or false"));
                    return;
                }
                String[] list = null;
                if (mArgs.containsKey("packages")) {
                    Object value = mArgs.get("packages");
                    if (!(value instanceof String[])) {
                        done(PlusCommands.error("packages must be a list of package names"));
                        return;
                    }
                    list = (String[]) value;
                }
                String error = Api.setReceivers(only == null || (Boolean) only, list);
                if (error != null) {
                    done(PlusCommands.error(error));
                    return;
                }
                // The answer already follows the new choice
                Bundle r = Api.receiversAnswer(this);
                r.putString("caller", mCaller == null ? "" : mCaller);
                done(r);
                return;
            }
            case "main.setBool": {
                String key = mArgs.getString("key", "");
                if (!MAIN_BOOLS.contains(key)) {
                    done(PlusCommands.error("Unknown switch " + key));
                    return;
                }
                boolean value = mArgs.getBoolean("value");
                storage.setBoolean(key, value);
                if (Updater.PREF_AUTO.equals(key)) Updater.schedule(this);
                if (QuarantinePage.PREF_STRIP_LOCATION.equals(key)) {
                    // The work profile's copy decides for photos sent from work apps
                    Bundle a = new Bundle();
                    a.putString("key", key);
                    a.putBoolean("value", value);
                    toWork(PlusCommands.SET_BOOL, a);
                }
                done(PlusCommands.ok());
                return;
            }
            case "main.setTheme": {
                int theme = mArgs.getInt("theme", -1);
                if (theme < 0 || theme > 2) {
                    done(PlusCommands.error("theme must be 0 (system), 1 (light) or 2 (dark)"));
                    return;
                }
                storage.setInt(LookPage.PREF_THEME, theme);
                LookPage.applyTheme();
                done(PlusCommands.ok());
                return;
            }
            case "main.launch": {
                // Unfreeze a work app and open it, like its home-screen shortcut
                Intent launch = new Intent(DummyActivity.PUBLIC_UNFREEZE_AND_LAUNCH);
                launch.setComponent(new android.content.ComponentName(this, DummyActivity.class));
                launch.putExtra("packageName", mArgs.getString("package"));
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(launch);
                    done(PlusCommands.ok());
                } catch (RuntimeException e) {
                    done(PlusCommands.error(e.toString()));
                }
                return;
            }
            case "main.groups": {
                // The app groups (kept on the personal side) and their members
                Bundle r = PlusCommands.ok();
                String[] names = net.typeblog.shelter.util.AppGroups.names();
                r.putStringArray("names", names);
                Bundle members = new Bundle();
                for (String n : names) members.putStringArray(n, net.typeblog.shelter.util.AppGroups.members(n));
                r.putBundle("members", members);
                done(r);
                return;
            }
            case "main.group": {
                // Freeze or unfreeze every app of a group
                String name = mArgs.getString("name", "");
                if (!net.typeblog.shelter.util.AppGroups.exists(name)) {
                    done(PlusCommands.error(getString(R.string.api_no_such_group)));
                    return;
                }
                mCommand = ServiceCommands.SET_FROZEN;
                mArgs.putStringArray("packages", net.typeblog.shelter.util.AppGroups.members(name));
                run();
                return;
            }
            case "main.autoFreezeList": {
                // Read, or (with "packages") replace, the Auto Freeze list
                if (mArgs.containsKey("packages")) {
                    String[] list = mArgs.getStringArray("packages");
                    if (list == null) list = new String[0];
                    storage.setStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE, list);
                    Bundle a = new Bundle();
                    a.putStringArray(net.typeblog.shelter.util.FreezeAutomation.PREF_LIST, list);
                    // If this fails, the work profile gets the list the next time the Automation
                    // page opens
                    toWork(ServiceCommands.SET_AUTOMATION, a);
                    // The home screen widget shows the Auto Freeze list when there is one
                    net.typeblog.shelter.util.WidgetData.refresh(this);
                }
                Bundle r = PlusCommands.ok();
                r.putStringArray("packages", storage.getStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE));
                done(r);
                return;
            }
            case "main.setQuietMode": {
                // Pause (enabled=true) or resume the work profile from the personal side, which
                // also works while the work profile is paused
                int workUser = -1;
                android.os.UserManager um = getSystemService(android.os.UserManager.class);
                for (android.os.UserHandle h : um.getUserProfiles()) {
                    if (!h.equals(android.os.Process.myUserHandle())) workUser = h.hashCode();
                }
                Bundle a = new Bundle();
                a.putBoolean("enabled", mArgs.getBoolean("enabled"));
                a.putInt("userId", workUser);
                done(ServiceCommands.handle(this, ServiceCommands.SET_QUIET_MODE, a));
                return;
            }
            case "main.updateCheck": {
                final android.content.Context app = getApplicationContext();
                runSlow(() -> {
                    Updater.Release release = Updater.fetchLatest();
                    Bundle r = PlusCommands.ok();
                    r.putString("latest", release.tag);
                    r.putString("installed", Updater.currentVersion(app));
                    r.putBoolean("newer", Updater.isNewer(app, release));
                    r.putString("news", release.summary());
                    return r;
                });
                return;
            }
            default: {
                // The feature groups (plus/Features.java). Slow ones run on a thread of their own
                // and get the Application, not this screen (FeatureGroup.slowCommands).
                if (net.typeblog.shelter.plus.Features.isSlowCommand(mCommand)) {
                    final android.content.Context app = getApplicationContext();
                    final String command = mCommand;
                    // A copy: the screen may save its own while the thread works
                    final Bundle args = new Bundle(mArgs);
                    runSlow(() -> net.typeblog.shelter.plus.Features.handleMain(app, command, args));
                    return;
                }
                Bundle r = net.typeblog.shelter.plus.Features.handleMain(this, mCommand, mArgs);
                done(r != null ? r : PlusCommands.error("Unknown command " + mCommand));
            }
        }
    }

    // Hands a command to the work profile as an automation request, without waiting for its
    // answer: the work side checks it like one. (Utility.runInWorkProfile only gets the few
    // commands of the tiles and shortcuts through.)
    private void toWork(String method, Bundle args) {
        try {
            Intent work = new Intent(DummyActivity.RUN_COMMAND);
            Utility.transferIntentToProfile(this, work);
            work.putExtra("method", method);
            work.putExtra("args", args);
            work.putExtra("quiet", true);
            Utility.attachLink(this, work);
            startActivity(work);
        } catch (RuntimeException e) {
            DebugLog.e("API: could not hand " + method + " to the work profile", e);
        }
    }

    private void done(Bundle result) {
        if (mDone) return;
        mDone = true;
        if (mRequestKey != null) sAnswered.add(mRequestKey);
        String token = mWorkToken;
        forgetWork();
        releaseWork(token);
        Api.sendResult(this, mAsked == null ? "" : mAsked, mRequestId, result, mPrivate, mCaller);
        afterAnswer();
    }
}
