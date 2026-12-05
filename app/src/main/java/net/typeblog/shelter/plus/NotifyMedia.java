package net.typeblog.shelter.plus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Messenger;
import android.os.RemoteException;

import net.typeblog.shelter.R;
import net.typeblog.shelter.ui.DummyActivity;
import net.typeblog.shelter.util.DebugLog;

import java.util.List;

// Work media controls. Launchers' media widgets and other players of the personal profile only
// see media sessions of their own profile, so music or a podcast playing in a work app is missing
// there. The work side (with its notification access) follows the work apps' media sessions and
// passes what plays over the link; the personal side shows it as a media session of its own, with
// a media notification for the system's player, and sends play, pause, skip and seek back.
public final class NotifyMedia {
    private NotifyMedia() {
    }

    static final String PREF_ON = "plus_work_media";
    private static final Handler sMain = new Handler(Looper.getMainLooper());

    static boolean on() {
        return Plus.store().getBoolean(PREF_ON, false);
    }

    // ---- work profile ----

    private static MediaSessionManager.OnActiveSessionsChangedListener sListener;
    private static MediaController sController;
    private static Context sContext;
    private static boolean sReportPending = false;
    private static Bitmap sLastArt;
    private static MediaSession.Token sToken;

    private static final MediaController.Callback sCallback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            report(false);
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            report(true);
        }

        @Override
        public void onSessionDestroyed() {
            follow(null);
        }
    };

    // Work side: start following (the listener just connected, or the switch went on)
    static void start(Context context) {
        if (!on()) return;
        sMain.post(() -> {
            try {
                sContext = context.getApplicationContext();
                if (sListener != null) return;
                MediaSessionManager msm = context.getSystemService(MediaSessionManager.class);
                ComponentName listener = new ComponentName(context, WorkNotificationService.class);
                sListener = NotifyMedia::follow;
                msm.addOnActiveSessionsChangedListener(sListener, listener, sMain);
                follow(msm.getActiveSessions(listener));
            } catch (RuntimeException e) {
                // No notification access in the work profile yet
                DebugLog.e("Work media: could not follow the media sessions", e);
                sListener = null;
            }
        });
    }

    static void stop(Context context) {
        sMain.post(() -> {
            try {
                if (sListener != null) {
                    context.getSystemService(MediaSessionManager.class).removeOnActiveSessionsChangedListener(sListener);
                }
            } catch (RuntimeException e) {
                // Gone already
            }
            sListener = null;
            follow(null);
        });
    }

    // The session worth showing: one that plays, else the most recent one
    private static void follow(List<MediaController> controllers) {
        MediaController best = null;
        if (controllers != null && sContext != null) {
            for (MediaController c : controllers) {
                if (c == null || sContext.getPackageName().equals(c.getPackageName())) continue;
                PlaybackState s = c.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) {
                    best = c;
                    break;
                }
                if (best == null) best = c;
            }
        }
        MediaSession.Token token = best == null ? null : best.getSessionToken();
        if (best != null && token.equals(sToken) && sController != null) return;
        if (sController != null) {
            try {
                sController.unregisterCallback(sCallback);
            } catch (RuntimeException e) {
                // Its app went away
            }
        }
        sController = best;
        sToken = token;
        sLastArt = null;
        if (best != null) best.registerCallback(sCallback, sMain);
        report(true);
    }

    // Tell the personal side, at most a few times a second
    private static boolean sArtChanged = false;

    private static void report(boolean metadataChanged) {
        sArtChanged |= metadataChanged;
        if (sReportPending) return;
        sReportPending = true;
        sMain.postDelayed(() -> {
            sReportPending = false;
            boolean art = sArtChanged;
            sArtChanged = false;
            try {
                send(art);
            } catch (RuntimeException e) {
                DebugLog.e("Work media: could not report", e);
            }
        }, 300);
    }

    private static void send(boolean withArt) {
        Context context = sContext;
        if (context == null) return;
        MediaController c = sController;
        Bundle d = new Bundle();
        PlaybackState state = c == null ? null : c.getPlaybackState();
        if (c == null || state == null || state.getState() == PlaybackState.STATE_NONE
                || state.getState() == PlaybackState.STATE_STOPPED || state.getState() == PlaybackState.STATE_ERROR) {
            Link.send(FeatNotify.LINK_MEDIA_GONE, d);
            return;
        }
        d.putString("package", c.getPackageName());
        d.putString("label", Plus.label(context, c.getPackageName()));
        MediaMetadata m = c.getMetadata();
        if (m != null) {
            d.putString("title", text(m, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE));
            d.putString("artist", text(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE));
            d.putString("album", text(m, MediaMetadata.METADATA_KEY_ALBUM, null));
            d.putLong("duration", m.getLong(MediaMetadata.METADATA_KEY_DURATION));
            if (withArt) {
                Bitmap art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
                if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                if (art != null && art != sLastArt) {
                    sLastArt = art;
                    d.putParcelable("art", small(art));
                }
            }
        }
        d.putInt("state", state.getState());
        d.putLong("position", state.getPosition());
        d.putFloat("speed", state.getPlaybackSpeed());
        d.putLong("updated", state.getLastPositionUpdateTime());
        d.putLong("actions", state.getActions());
        d.putParcelable("back", NotifyReply.messenger(context));
        Link.send(FeatNotify.LINK_MEDIA, d);
    }

    private static String text(MediaMetadata m, String key, String fallback) {
        CharSequence t = m.getText(key);
        if ((t == null || t.length() == 0) && fallback != null) t = m.getText(fallback);
        return t == null ? "" : t.toString();
    }

    // Small enough to cross between the profiles in one go
    private static Bitmap small(Bitmap art) {
        int max = 192;
        int w = art.getWidth(), h = art.getHeight();
        if (w <= max && h <= max) return art;
        float scale = Math.min((float) max / w, (float) max / h);
        try {
            return Bitmap.createScaledBitmap(art, Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)), true);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // The last play, pause or stop passed to the work app, and when (elapsed time)
    private static String sLastToggle = "";
    private static long sLastToggleAt = 0;

    // Work side: a button pressed on the personal side
    static void control(Context context, String action, long position) {
        MediaController c = sController;
        if (c == null) return;
        if (repeated(c, action)) {
            DebugLog.d("Work media: " + action + " asked again, the app already did it");
            // The copy may show an old state: send the real one again
            report(false);
            return;
        }
        MediaController.TransportControls t = c.getTransportControls();
        switch (action) {
            case "play":
                t.play();
                break;
            case "pause":
                t.pause();
                break;
            case "next":
                t.skipToNext();
                break;
            case "previous":
                t.skipToPrevious();
                break;
            case "stop":
                t.stop();
                break;
            case "seek":
                if (position >= 0) t.seekTo(position);
                break;
            default:
                break;
        }
    }

    // One tap on Pause in the system's player reached the work app twice (seen on Android 16;
    // Next only once). The copy's state only turns to "paused" when the work app has reported
    // back, a moment later, and until then the copy still says "playing", so a second pause can
    // come in meanwhile. Play, pause and stop are therefore dropped when the work app is already
    // in that state, or when the same one came less than a second ago. Skip, seek and a play
    // after a pause always go through.
    private static boolean repeated(MediaController c, String action) {
        if (!"play".equals(action) && !"pause".equals(action) && !"stop".equals(action)) return false;
        long now = android.os.SystemClock.elapsedRealtime();
        boolean again = action.equals(sLastToggle) && now - sLastToggleAt < 1000;
        sLastToggle = action;
        sLastToggleAt = now;
        if (again) return true;
        PlaybackState state;
        try {
            state = c.getPlaybackState();
        } catch (RuntimeException e) {
            return false;
        }
        if (state == null) return false;
        int s = state.getState();
        switch (action) {
            case "pause":
                return s == PlaybackState.STATE_PAUSED;
            case "stop":
                return s == PlaybackState.STATE_STOPPED;
            default:
                return s == PlaybackState.STATE_PLAYING;
        }
    }

    // ---- personal profile ----

    // The player is a media session plus a media notification that carries it: since Android 11
    // the system's media player (quick settings, lock screen) only shows sessions that have one.
    static final String ACTION_BUTTON = "net.typeblog.shelter.plus.NOTIFY.MEDIA";
    private static final String CHANNEL = "work_media";
    private static final int ID_PLAYER = 0x5e1a20;

    private static MediaSession sSession;
    private static String sPackage = "";
    private static Context sAppContext;
    // The work process's end of the line: when it dies (the work profile was paused, its
    // process ended), nothing will report that the music stopped, so the player goes
    private static IBinder sWatched;
    private static IBinder.DeathRecipient sDeath;

    // Personal side: what plays in the work profile changed; gone = nothing plays any more
    static void onEvent(Context context, Bundle d, boolean gone) {
        sMain.post(() -> {
            try {
                if (gone) {
                    release();
                    return;
                }
                Messenger back = d.getParcelable("back");
                NotifyReply.setWork(back);
                if (!watch(back)) {
                    release();
                    return;
                }
                sAppContext = context.getApplicationContext();
                show(sAppContext, d);
                post(sAppContext);
            } catch (RuntimeException e) {
                DebugLog.e("Work media: could not show it", e);
            }
        });
    }

    // Follow the work side's process; false if it already ended
    private static boolean watch(Messenger back) {
        IBinder b = back == null ? null : back.getBinder();
        if (b == null) return false;
        if (b == sWatched) return b.isBinderAlive();
        unwatch();
        IBinder.DeathRecipient death = () -> sMain.post(() -> {
            // Only if this is still the line in use (not an older process's, reported late)
            if (sWatched != b) return;
            DebugLog.d("Work media: the work side is gone, removing the player");
            sWatched = null;
            sDeath = null;
            release();
        });
        try {
            b.linkToDeath(death, 0);
            sWatched = b;
            sDeath = death;
            return true;
        } catch (RemoteException e) {
            return false;
        }
    }

    private static void unwatch() {
        if (sWatched == null) return;
        try {
            sWatched.unlinkToDeath(sDeath, 0);
        } catch (RuntimeException e) {
            // Gone already
        }
        sWatched = null;
        sDeath = null;
    }

    private static void release() {
        unwatch();
        if (sAppContext != null) {
            try {
                NotificationManager nm = sAppContext.getSystemService(NotificationManager.class);
                if (nm != null) nm.cancel(ID_PLAYER);
            } catch (RuntimeException e) {
                // Nothing shown
            }
        }
        if (sSession == null) return;
        try {
            sSession.setActive(false);
            sSession.release();
        } catch (RuntimeException e) {
            // Released already
        }
        sSession = null;
        sPackage = "";
    }

    // A button of the media notification (PlusReceiver hands it over). Shelter's process may have
    // been restarted since the notification was posted: then the line to the work side is gone
    // and the button takes the notification away.
    static void onButton(Context context, Intent intent) {
        android.net.Uri data = intent.getData();
        String action = data == null ? null : data.getLastPathSegment();
        if (action == null) return;
        Context app = context.getApplicationContext();
        sMain.post(() -> {
            if (sAppContext == null) sAppContext = app;
            // Swiped away: the player goes until something new plays
            if ("dismiss".equals(action)) release();
            else toWork(action, -1);
        });
    }

    private static PendingIntent button(Context context, String action) {
        Intent intent = new Intent(context, PlusReceiver.class).setAction(ACTION_BUTTON)
                .setData(android.net.Uri.parse("plus://media/" + action));
        return PendingIntent.getBroadcast(context, ID_PLAYER, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static Notification.Action action(Context context, int icon, int title, String action) {
        return new Notification.Action.Builder(Icon.createWithResource("android", icon),
                context.getString(title), button(context, action)).build();
    }

    // The media notification of the personal profile for the session, with its buttons
    private static void post(Context context) {
        if (sSession == null) return;
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL) == null) {
            // Low: shown without a sound, like every music player's notification
            NotificationChannel channel = new NotificationChannel(CHANNEL,
                    context.getString(R.string.fn_media_channel), NotificationManager.IMPORTANCE_LOW);
            channel.setDescription(context.getString(R.string.fn_media_channel_desc));
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);
        }
        MediaController controller = sSession.getController();
        MediaMetadata m = controller.getMetadata();
        PlaybackState state = controller.getPlaybackState();
        int s = state == null ? PlaybackState.STATE_NONE : state.getState();
        boolean playing = s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING;
        long actions = state == null ? 0 : state.getActions();

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, CHANNEL) : new Notification.Builder(context);
        b.setSmallIcon(R.drawable.ic_notification_white_24dp)
                .setContentTitle(m == null ? "" : m.getString(MediaMetadata.METADATA_KEY_TITLE))
                .setContentText(m == null ? "" : m.getString(MediaMetadata.METADATA_KEY_ARTIST))
                .setSubText(m == null ? "" : m.getString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION))
                .setContentIntent(controller.getSessionActivity())
                .setDeleteIntent(button(context, "dismiss"))
                .setShowWhen(false)
                .setOnlyAlertOnce(true)
                // Playing: it stays, as a music app's does; paused: it may be swiped away
                .setOngoing(playing)
                .setCategory(Notification.CATEGORY_TRANSPORT);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) b.setPriority(Notification.PRIORITY_LOW);
        Bitmap art = m == null ? null : m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (art != null) b.setLargeIcon(art);

        int count = 0;
        if ((actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0) {
            b.addAction(action(context, android.R.drawable.ic_media_previous, R.string.fn_media_previous, "previous"));
            count++;
        }
        if (playing && (actions & (PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE)) != 0) {
            b.addAction(action(context, android.R.drawable.ic_media_pause, R.string.fn_media_pause, "pause"));
            count++;
        } else if (!playing && (actions & (PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PLAY_PAUSE)) != 0) {
            b.addAction(action(context, android.R.drawable.ic_media_play, R.string.fn_media_play, "play"));
            count++;
        }
        if ((actions & PlaybackState.ACTION_SKIP_TO_NEXT) != 0) {
            b.addAction(action(context, android.R.drawable.ic_media_next, R.string.fn_media_next, "next"));
            count++;
        }
        Notification.MediaStyle style = new Notification.MediaStyle().setMediaSession(sSession.getSessionToken());
        if (count == 3) style.setShowActionsInCompactView(0, 1, 2);
        else if (count == 2) style.setShowActionsInCompactView(0, 1);
        else if (count == 1) style.setShowActionsInCompactView(0);
        b.setStyle(style);
        try {
            nm.notify(ID_PLAYER, b.build());
        } catch (RuntimeException e) {
            // Notifications not allowed for Shelter: the session alone still reaches some widgets
            DebugLog.e("Work media: could not show the player", e);
        }
    }

    private static void show(Context context, Bundle d) {
        if (sSession == null) {
            sSession = new MediaSession(context, "ShelterWorkMedia");
            sSession.setCallback(new MediaSession.Callback() {
                @Override
                public void onPlay() {
                    toWork("play", -1);
                }

                @Override
                public void onPause() {
                    toWork("pause", -1);
                }

                @Override
                public void onSkipToNext() {
                    toWork("next", -1);
                }

                @Override
                public void onSkipToPrevious() {
                    toWork("previous", -1);
                }

                @Override
                public void onStop() {
                    toWork("stop", -1);
                }

                @Override
                public void onSeekTo(long pos) {
                    toWork("seek", pos);
                }
            }, sMain);
        }
        String pkg = d.getString("package", "");
        if (!pkg.equals(sPackage)) {
            sPackage = pkg;
            // Tapping the player opens the work app, as the copies of work notifications do
            Intent launch = new Intent(DummyActivity.PUBLIC_UNFREEZE_AND_LAUNCH)
                    .setComponent(new ComponentName(context, DummyActivity.class))
                    .putExtra("packageName", pkg)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            sSession.setSessionActivity(PendingIntent.getActivity(context, 0x5e1e, launch,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        if (d.containsKey("title")) {
            MediaMetadata.Builder m = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, d.getString("title", ""))
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, d.getString("artist", ""))
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, d.getString("album", ""))
                    .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, d.getString("title", ""))
                    .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, d.getString("artist", ""))
                    .putString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION, d.getString("label", ""))
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, d.getLong("duration"));
            Bitmap art = d.getParcelable("art");
            if (art == null && sSession.getController().getMetadata() != null) {
                // Unchanged picture: keep the one shown
                art = sSession.getController().getMetadata().getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            }
            if (art != null) m.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art);
            sSession.setMetadata(m.build());
        }
        long actions = d.getLong("actions") & (PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_STOP | PlaybackState.ACTION_SEEK_TO);
        sSession.setPlaybackState(new PlaybackState.Builder()
                .setActions(actions)
                // Both profiles share the clock these times are counted on
                .setState(d.getInt("state"), d.getLong("position"), d.getFloat("speed", 1f), d.getLong("updated"))
                .build());
        if (!sSession.isActive()) sSession.setActive(true);
    }

    private static void toWork(String action, long position) {
        Bundle b = new Bundle();
        b.putString("action", action);
        b.putLong("position", position);
        if (!NotifyReply.toWork(NotifyReply.MSG_MEDIA, b)) release();
    }
}
