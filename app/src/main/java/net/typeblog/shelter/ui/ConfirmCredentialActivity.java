package net.typeblog.shelter.ui;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.os.Bundle;

import net.typeblog.shelter.util.DebugLog;

// Shelter's lock on Android 9 when the fingerprint cannot answer: Android 9's prompt for apps
// takes only a fingerprint, never the PIN. Without a fingerprint set up (or locked out after
// too many tries) the lock could only fail, which kept the owner out of Shelter for good. This
// see-through screen asks Android's own screen-lock check instead (the PIN, pattern or
// password) and hands the answer back to whoever asked (AppLock.authenticate()).
public class ConfirmCredentialActivity extends Activity {
    private static final String EXTRA_ID = "id";
    private static final String EXTRA_PROCESS = "process";
    private static final String EXTRA_TITLE = "title";
    private static final String EXTRA_ONCE = "once";
    private static final int REQUEST_CONFIRM = 1;

    // The answers handed back
    public static final int CONFIRMED = 1;
    public static final int REFUSED = 2;
    // Closed without an answer (Shelter's task cleared from under it, swiped away): nobody refused
    public static final int NO_ANSWER = 3;
    // Android's check could not be shown at all (no screen lock any more, or it would not open)
    public static final int UNAVAILABLE = 4;

    public interface Answer {
        void done(int answer);
    }

    // Waiting answers, by number; main thread only, in memory only (nothing outside Shelter can
    // start this screen: it is not exported)
    private static final java.util.Map<Integer, Answer> sWaiting = new java.util.HashMap<>();
    private static int sNext = 1;
    // This process's mark: the numbers start at 1 again in a new process, and a check Android
    // brings back from the old one must not answer a newer question that got the same number
    private static final long sProcess = new java.security.SecureRandom().nextLong();

    // From an activity on the main thread. False if the check could not be started. once: a
    // check for one thing only (AppLock.authenticateOnce()), also when its answer comes back to
    // a new process.
    public static boolean ask(Activity from, CharSequence title, boolean once, Answer answer) {
        int id = sNext++;
        sWaiting.put(id, answer);
        try {
            from.startActivity(new Intent(from, ConfirmCredentialActivity.class)
                    .putExtra(EXTRA_ID, id)
                    .putExtra(EXTRA_PROCESS, sProcess)
                    .putExtra(EXTRA_ONCE, once)
                    .putExtra(EXTRA_TITLE, title == null ? null : title.toString()));
            return true;
        } catch (RuntimeException e) {
            sWaiting.remove(id);
            DebugLog.e("App lock: could not start the screen-lock check", e);
            return false;
        }
    }

    private int mId = 0;
    private boolean mAnswered = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mId = getIntent().getIntExtra(EXTRA_ID, 0);
        // Rebuilt by Android while Android's check is in front: its answer comes back here
        if (savedInstanceState != null) return;
        if (!ours() || !sWaiting.containsKey(mId)) {
            // Nobody is waiting any more (Shelter's process was restarted meanwhile)
            mAnswered = true;
            finish();
            return;
        }
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        @SuppressWarnings("deprecation")
        Intent check = keyguard == null ? null
                : keyguard.createConfirmDeviceCredentialIntent(getIntent().getStringExtra(EXTRA_TITLE), null);
        if (check == null) {
            // No screen lock (any more): nothing to check against, as everywhere in Shelter's lock
            answer(UNAVAILABLE);
            return;
        }
        try {
            startActivityForResult(check, REQUEST_CONFIRM);
        } catch (RuntimeException e) {
            DebugLog.e("App lock: Android's screen-lock check did not open", e);
            answer(UNAVAILABLE);
        }
    }

    // Asked in this process (see sProcess)
    private boolean ours() {
        return getIntent().getLongExtra(EXTRA_PROCESS, 0) == sProcess;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CONFIRM) answer(resultCode == RESULT_OK ? CONFIRMED : REFUSED);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Closed without an answer. Not when Android only takes this screen down for a while
        // (turned, or "Don't keep activities"): it comes back with the answer.
        if (isFinishing()) answer(NO_ANSWER);
    }

    private void answer(int answer) {
        if (mAnswered) return;
        mAnswered = true;
        if (!isFinishing()) finish();
        // Asked in an earlier process: whoever asked is gone, and the number may be another's now.
        // The phone's own check passed all the same: the screen that asks again now (rebuilt in
        // this process) need not have the PIN typed twice.
        if (!ours()) {
            if (answer == CONFIRMED) {
                net.typeblog.shelter.util.AppLock.confirmedElsewhere(this, getIntent().getBooleanExtra(EXTRA_ONCE, false));
            }
            return;
        }
        Answer waiting = sWaiting.remove(mId);
        if (waiting != null) waiting.done(answer);
    }
}
