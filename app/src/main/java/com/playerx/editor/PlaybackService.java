package com.playerx.editor;

import android.app.*;
import android.content.*;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.media.MediaMetadata;
import android.os.*;
import androidx.media3.common.*;
import androidx.media3.exoplayer.ExoPlayer;

@androidx.media3.common.util.UnstableApi
public final class PlaybackService extends Service {
    private static final String CHANNEL = "playback";
    private static final int ID = 54;
    private MediaSession session;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable publishPlayback = this::update;
    private record NotificationState(String title, String artist, boolean playing) {}
    private NotificationState notificationState;
    ExoPlayer player;

    final class Connection extends Binder {
        ExoPlayer player() { return player; }
    }

    @Override public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL, "Media playback", NotificationManager.IMPORTANCE_LOW));
        SharedPreferences prefs = getSharedPreferences("player", MODE_PRIVATE);
        var renderers = new androidx.media3.exoplayer.DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector((mime, secure, tunnel) -> {
                var selector = prefs.getString("decoder", "Hardware preferred").equals("Software preferred")
                    ? androidx.media3.exoplayer.mediacodec.MediaCodecSelector.PREFER_SOFTWARE
                    : androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT;
                return selector.getDecoderInfos(mime, secure, tunnel);
            });
        player = new ExoPlayer.Builder(this, renderers).build();
        player.setAudioAttributes(AudioAttributes.DEFAULT, true);
        player.setHandleAudioBecomingNoisy(true);
        session = new MediaSession(this, "Player X");
        session.setSessionActivity(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE));
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { player.play(); }
            @Override public void onPause() { player.pause(); }
            @Override public void onSeekTo(long position) { player.seekTo(position); }
            @Override public void onSkipToNext() { player.seekToNextMediaItem(); }
            @Override public void onSkipToPrevious() { player.seekToPreviousMediaItem(); }
            @Override public void onStop() { player.pause(); player.clearMediaItems(); stopSelf(); }
        });
        player.addListener(new Player.Listener() {
            @Override public void onEvents(Player player, Player.Events events) {
                if (!events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_MEDIA_METADATA_CHANGED,
                        Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED,
                        Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
                        Player.EVENT_TIMELINE_CHANGED)) return;
                handler.removeCallbacks(publishPlayback);
                handler.post(publishPlayback);
            }
        });
    }

    @Override public IBinder onBind(Intent intent) { return new Connection(); }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if ("toggle".equals(action)) {
            if (player.getPlayWhenReady()) player.pause(); else player.play();
        } else if ("next".equals(action)) {
            player.seekToNextMediaItem();
        } else if ("previous".equals(action)) {
            player.seekToPreviousMediaItem();
        }
        return START_NOT_STICKY;
    }

    // Every notification here uses MediaStyle and the active media session, which Android exempts from POST_NOTIFICATIONS.
    @android.annotation.SuppressLint("NotificationPermission")
    private void update() {
        MediaItem item = player.getCurrentMediaItem();
        if (item == null) {
            notificationState = null;
            PlayerWidget.refresh(this, "Player X", false, false);
            session.setActive(false);
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }
        boolean playing = player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED;
        String title = item.mediaMetadata.title == null ? "Player X" : item.mediaMetadata.title.toString();
        String artist = item.mediaMetadata.artist == null ? "" : item.mediaMetadata.artist.toString();
        session.setActive(true);
        session.setMetadata(new MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, Math.max(0, player.getDuration())).build());
        session.setPlaybackState(new PlaybackState.Builder().setState(
            playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
            player.getCurrentPosition(), playing ? player.getPlaybackParameters().speed : 0)
            .setActions(PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
            .build());
        NotificationState next = new NotificationState(title, artist, playing);
        if (next.equals(notificationState)) return;
        notificationState = next;
        PlayerWidget.refresh(this, title, playing, true);
        Notification notification = new Notification.Builder(this, CHANNEL)
            .setContentTitle(title).setContentText(artist).setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(session.getController().getSessionActivity()).setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0,1,2))
            .addAction(action(android.R.drawable.ic_media_previous, "Previous", "previous"))
            .addAction(action(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                playing ? "Pause" : "Play", "toggle"))
            .addAction(action(android.R.drawable.ic_media_next, "Next", "next")).build();
        if (playing) {
            try { startForeground(ID, notification); }
            catch (IllegalStateException ignored) { }
        } else {
            stopForeground(STOP_FOREGROUND_DETACH);
            getSystemService(NotificationManager.class).notify(ID, notification);
        }
    }

    private Notification.Action action(int icon, String label, String key) {
        PendingIntent intent = PendingIntent.getService(this, key.hashCode(), new Intent(this, PlaybackService.class)
            .setAction(key), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), label, intent).build();
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(publishPlayback);
        player.release();
        session.release();
        getSystemService(NotificationManager.class).cancel(ID);
        super.onDestroy();
    }
}
