package com.playerx.editor;

import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.view.View;
import android.widget.RemoteViews;

public abstract @androidx.media3.common.util.UnstableApi
class PlayerWidget extends AppWidgetProvider {
    public static final class Mini extends PlayerWidget { }
    public static final class Standard extends PlayerWidget { }
    public static final class Search extends PlayerWidget { }
    public static final class Library extends PlayerWidget { }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        update(context, manager, ids, getClass(), "Player X", false, false);
    }

    static void refresh(Context context, String title, boolean playing, boolean hasTrack) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        for (Class<?> type : new Class<?>[]{Mini.class, Standard.class, Search.class, Library.class}) {
            int[] ids = manager.getAppWidgetIds(new ComponentName(context, type));
            if (ids.length > 0) update(context, manager, ids, type, title, playing, hasTrack);
        }
    }

    private static void update(Context context, AppWidgetManager manager, int[] ids, Class<?> type,
                               String title, boolean playing, boolean hasTrack) {
        boolean media = type == Mini.class || type == Standard.class;
        RemoteViews view = new RemoteViews(context.getPackageName(), media ? R.layout.widget_media : R.layout.widget_library);
        if (media) {
            view.setTextViewText(R.id.widget_title, type == Mini.class ? "Player X" : title);
            view.setTextViewText(R.id.widget_play, playing ? "Ⅱ" : "▶");
            view.setOnClickPendingIntent(R.id.widget_title, open(context, "Video"));
            view.setOnClickPendingIntent(R.id.widget_play, hasTrack ? playback(context, "toggle") : open(context, "Music"));
            view.setOnClickPendingIntent(R.id.widget_previous, hasTrack ? playback(context, "previous") : open(context, "Music"));
            view.setOnClickPendingIntent(R.id.widget_next, hasTrack ? playback(context, "next") : open(context, "Music"));
        } else {
            view.setTextViewText(R.id.widget_search, type == Search.class ? "Search Player X" : "Player X Library");
            view.setOnClickPendingIntent(R.id.widget_search, open(context, type == Search.class ? "Search" : "Video"));
            view.setOnClickPendingIntent(R.id.widget_video, open(context, "Video"));
            view.setOnClickPendingIntent(R.id.widget_music, open(context, "Music"));
            view.setOnClickPendingIntent(R.id.widget_playlists, open(context, "Playlists"));
        }
        manager.updateAppWidget(ids, view);
    }

    private static PendingIntent open(Context context, String section) {
        Intent intent = new Intent(context, MainActivity.class).putExtra("widgetSection", section)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(context, section.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static PendingIntent playback(Context context, String action) {
        return PendingIntent.getService(context, action.hashCode(), new Intent(context, PlaybackService.class).setAction(action),
            PendingIntent.FLAG_IMMUTABLE);
    }
}
