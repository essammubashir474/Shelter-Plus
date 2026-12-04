package net.typeblog.shelter.util;

import android.app.Activity;
import android.content.pm.PackageInstaller;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ProgressBar;

import androidx.appcompat.app.AlertDialog;

import net.typeblog.shelter.R;

public class InstallationProgressListener extends PackageInstaller.SessionCallback {
    private AlertDialog mDialog;
    private ProgressBar mProgress;
    private int mSessionId;
    private PackageInstaller mPi;
    private Runnable mOnCancel = null;

    // Create a listener from an activity, and show a progress dialog for the sessionId
    // Only cares about the one sessionId provided here.
    // The caller is responsible for registering the callback;
    // however, this class will remove itself once the session has been finished.
    public InstallationProgressListener(Activity activity, PackageInstaller pi, int sessionId) {
        mPi = pi;
        mSessionId = sessionId;

        ViewGroup layout = (ViewGroup) LayoutInflater.from(activity)
                .inflate(R.layout.progress_dialog, (ViewGroup) activity.getWindow().getDecorView(), false);
        mProgress = layout.findViewById(R.id.progress);

        mDialog = new AlertDialog.Builder(activity)
                .setCancelable(true)
                .setTitle(R.string.app_installing)
                .setView(layout)
                .setOnCancelListener((dialog) -> {
                    if (mOnCancel != null) mOnCancel.run();
                })
                .create();
        mDialog.setCanceledOnTouchOutside(false);
        mDialog.show();
    }

    // Called when the user dismisses the progress dialog with the back button
    public void setOnCancelListener(Runnable onCancel) {
        mOnCancel = onCancel;
    }

    // The system's own install prompt is a small window on top of us. While it is up, our box
    // would show through behind it and compete for attention, so it steps aside.
    public void setCovered(boolean covered) {
        try {
            if (covered) {
                mDialog.hide();
            } else if (!mDismissed) {
                mDialog.show();
            }
        } catch (RuntimeException e) {
            // The owning activity is gone already
        }
    }

    private boolean mDismissed = false;

    // Stop listening and remove the dialog; safe to call more than once
    public void dismiss() {
        mDismissed = true;
        try {
            mPi.unregisterSessionCallback(this);
        } catch (RuntimeException e) {
            // Not registered any more
        }
        try {
            if (mDialog.isShowing()) mDialog.dismiss();
        } catch (RuntimeException e) {
            // The owning activity is gone already
        }
    }

    @Override
    public void onCreated(int sessionId) {

    }

    @Override
    public void onBadgingChanged(int sessionId) {

    }

    @Override
    public void onActiveChanged(int sessionId, boolean active) {

    }

    @Override
    public void onProgressChanged(int sessionId, float progress) {
        mProgress.setProgress((int) (progress * 100));
    }

    @Override
    public void onFinished(int sessionId, boolean success) {
        if (sessionId != mSessionId) {
            return;
        }

        dismiss();
    }
}
