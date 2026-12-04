package net.typeblog.shelter.plus;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import net.typeblog.shelter.ui.DummyActivity;
import net.typeblog.shelter.util.DebugLog;

import java.util.List;

// Work media controls. Launchers' media widgets and other players of the personal profile only
// see media sessions of their own profile, so music or a podcast playing in a work app is missing
// there. The work side (with its notification access) follows the work apps' media sessions and
// passes what plays over the link; the personal side shows it as a media session of its own and
// sends play, pause, skip and seek back.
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
            d.putString("feat", "media_gone");
            Link.send("notification", d);
            return;
        }
        d.putString("feat", "media");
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
        Link.send("notification", d);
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

    // Work side: a button pressed on the personal side
    static void control(Context context, String action, long position) {
        MediaController c = sController;
        if (c == null) return;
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

    // ---- personal profile ----

    private static MediaSession sSession;
    private static String sPackage = "";

    // Personal side: what plays in the work profile changed
    static void onEvent(Context context, Bundle d) {
        sMain.post(() -> {
            try {
                if ("media_gone".equals(d.getString("feat"))) {
                    release();
                    return;
                }
                NotifyReply.setWork(d.getParcelable("back"));
                show(context.getApplicationContext(), d);
            } catch (RuntimeException e) {
                DebugLog.e("Work media: could not show it", e);
            }
        });
    }

    private static void release() {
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
