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
    private static final String EXTRA_TITLE = "title";
    private static final int REQUEST_CONFIRM = 1;

    public interface Answer {
        void done(boolean confirmed);
    }

    // Waiting answers, by number; main thread only, in memory only (nothing outside Shelter can
    // start this screen: it is not exported)
    private static final java.util.Map<Integer, Answer> sWaiting = new java.util.HashMap<>();
    private static int sNext = 1;

    // From an activity on the main thread. False if the check could not be started.
    public static boolean ask(Activity from, CharSequence title, Answer answer) {
        int id = sNext++;
        sWaiting.put(id, answer);
        try {
            from.startActivity(new Intent(from, ConfirmCredentialActivity.class)
                    .putExtra(EXTRA_ID, id)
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
        if (!sWaiting.containsKey(mId)) {
            // Nobody is waiting any more (Shelter's process was restarted meanwhile)
            finish();
            return;
        }
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        @SuppressWarnings("deprecation")
        Intent check = keyguard == null ? null
                : keyguard.createConfirmDeviceCredentialIntent(getIntent().getStringExtra(EXTRA_TITLE), null);
        if (check == null) {
            // No screen lock (any more): nothing to check against, as everywhere in Shelter's lock
            answer(true);
            return;
        }
        try {
            startActivityForResult(check, REQUEST_CONFIRM);
        } catch (RuntimeException e) {
            DebugLog.e("App lock: Android's screen-lock check did not open", e);
            answer(false);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CONFIRM) answer(resultCode == RESULT_OK);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Closed without an answer (not when Android only rebuilds this screen)
        if (!isChangingConfigurations()) answer(false);
    }

    private void answer(boolean confirmed) {
        if (mAnswered) return;
        mAnswered = true;
        Answer answer = sWaiting.remove(mId);
        if (!isFinishing()) finish();
        if (answer != null) answer.done(confirmed);
    }
}
