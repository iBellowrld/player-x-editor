package com.playerx.editor;

import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Size;
import java.io.File;
import java.util.*;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

final class MediaLibrary {
    record Item(Uri uri, String name, boolean video, long duration, long size, long date,
                String folder, String album, String artist) {}
    final Context context;
    final SharedPreferences prefs;

    MediaLibrary(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE);
    }

    List<Item> scan(Consumer<List<Item>> onVideos) {
        Map<String, Item> all = new LinkedHashMap<>();
        scanMediaStore(true, all);
        if (onVideos != null) onVideos.accept(new ArrayList<>(all.values()));
        scanMediaStore(false, all);
        for (String saved : prefs.getStringSet("imports", Collections.emptySet())) {
            Uri uri = Uri.parse(saved);
            if (!all.containsKey(saved)) {
                try (var descriptor = context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
                    if (descriptor != null) all.put(saved, read(uri, null));
                } catch (Exception ignored) { }
            }
        }
        return new ArrayList<>(all.values());
    }

    private void scanMediaStore(boolean video, Map<String, Item> all) {
        Uri base = video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        boolean scopedStorage = Build.VERSION.SDK_INT >= 29;
        String pathColumn = scopedStorage ? "relative_path" : "_data";
        String[] fields = video
            ? new String[]{"_id", "_display_name", "duration", "_size", "date_modified", pathColumn}
            : new String[]{"_id", "_display_name", "duration", "_size", "date_modified", pathColumn, "album", "artist"};
        try (Cursor cursor = context.getContentResolver().query(base, fields, null, null, null)) {
            if (cursor == null) return;
            while (cursor.moveToNext()) {
                Uri uri = ContentUris.withAppendedId(base, cursor.getLong(0));
                String folder = cursor.getString(5);
                if (!scopedStorage && folder != null) folder = new File(folder).getParent();
                all.put(uri.toString(), new Item(uri, value(cursor.getString(1), "Untitled"), video, cursor.getLong(2),
                    cursor.getLong(3), cursor.getLong(4), value(folder, "Device"),
                    video ? "" : value(cursor.getString(6), "Unknown album"),
                    video ? "" : value(cursor.getString(7), "Unknown artist")));
            }
        } catch (RuntimeException ignored) { }
    }

    Item read(Uri uri, String hint) {
        String name = uri.getLastPathSegment();
        long size = 0, duration = 0;
        String mime = hint;
        if (mime == null) {
            try { mime = context.getContentResolver().getType(uri); }
            catch (RuntimeException ignored) { }
        }
        String album = "Unknown album", artist = "Unknown artist";
        if ("content".equals(uri.getScheme())) {
            try (Cursor row = context.getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
                if (row != null && row.moveToFirst()) {
                    name = row.getString(0);
                    size = row.getLong(1);
                }
            } catch (RuntimeException ignored) { }
        }
        name = value(name, "Untitled");
        boolean video = mime != null && mime.startsWith("video/");
        if (mime == null || !mime.startsWith("audio/") && !mime.startsWith("video/")) {
            video = name.toLowerCase(Locale.ROOT).matches(".*\\.(mp4|m4v|mov|mkv|avi|webm|3gp|ts|flv|mpeg)$");
        }
        if ("content".equals(uri.getScheme()) || "file".equals(uri.getScheme())) {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(context, uri);
                duration = Long.parseLong(value(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION), "0"));
                video = "yes".equals(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO));
                album = value(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM), album);
                artist = value(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST), artist);
            } catch (Exception ignored) { }
            finally { releaseRetriever(retriever); }
        }
        return new Item(uri, name, video, duration, size, System.currentTimeMillis() / 1000, "Imported", album, artist);
    }

    void remember(Uri uri) {
        Set<String> imports = new LinkedHashSet<>(prefs.getStringSet("imports", Collections.emptySet()));
        imports.add(uri.toString());
        prefs.edit().putStringSet("imports", imports).apply();
    }

    Bitmap artwork(Item item) {
        try {
            String cover = prefs.getString("cover:" + item.uri(), "");
            if (!cover.isEmpty()) {
                Uri uri = Uri.parse(cover);
                if (Build.VERSION.SDK_INT >= 29) return context.getContentResolver().loadThumbnail(uri, new Size(480, 480), null);
                BitmapFactory.Options options = new BitmapFactory.Options();
                try (var input = context.getContentResolver().openInputStream(uri)) {
                    options.inJustDecodeBounds = true;
                    BitmapFactory.decodeStream(input, null, options);
                }
                options.inSampleSize = 1;
                while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 768) options.inSampleSize *= 2;
                options.inJustDecodeBounds = false;
                try (var input = context.getContentResolver().openInputStream(uri)) {
                    Bitmap bitmap = BitmapFactory.decodeStream(input, null, options);
                    if (bitmap != null) return bitmap;
                }
            }
            if (item.video() && Build.VERSION.SDK_INT >= 29) {
                return context.getContentResolver().loadThumbnail(item.uri(), new Size(360, 220), null);
            }
        } catch (Exception ignored) { }
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, item.uri());
            if (item.video()) return scaledFrame(retriever, 0, 320, 180);
            byte[] art = retriever.getEmbeddedPicture();
            if (art != null) {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(art, 0, art.length, options);
                options.inSampleSize = 1;
                while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 768) options.inSampleSize *= 2;
                options.inJustDecodeBounds = false;
                return BitmapFactory.decodeByteArray(art, 0, art.length, options);
            }
        } catch (Exception ignored) { }
        finally { releaseRetriever(retriever); }
        return null;
    }

    static Bitmap scaledFrame(MediaMetadataRetriever retriever, long timeUs, int width, int height) {
        if (Build.VERSION.SDK_INT >= 27) {
            return retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, width, height);
        }
        Bitmap frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        if (frame == null) return null;
        float scale = Math.min(1f, Math.min(width / (float) frame.getWidth(), height / (float) frame.getHeight()));
        Bitmap scaled = Bitmap.createScaledBitmap(frame, Math.max(1, Math.round(frame.getWidth() * scale)),
            Math.max(1, Math.round(frame.getHeight() * scale)), true);
        if (scaled != frame) frame.recycle();
        return scaled;
    }

    static void releaseRetriever(MediaMetadataRetriever retriever) {
        try { retriever.release(); }
        catch (Exception ignored) { }
    }

    LinkedHashMap<String, List<String>> playlists() {
        LinkedHashMap<String, List<String>> result = new LinkedHashMap<>();
        result.put("My Favorites", new ArrayList<>());
        try {
            JSONArray lists = new JSONArray(prefs.getString("playlists", "[]"));
            for (int i = 0; i < lists.length(); i++) {
                JSONObject entry = lists.getJSONObject(i);
                JSONArray tracks = entry.getJSONArray("items");
                List<String> items = new ArrayList<>();
                for (int j = 0; j < tracks.length(); j++) items.add(tracks.getString(j));
                result.put(entry.getString("name"), items);
            }
        } catch (Exception ignored) { }
        return result;
    }

    void savePlaylists(Map<String, List<String>> playlists) {
        JSONArray json = new JSONArray();
        for (var entry : playlists.entrySet()) {
            try { json.put(new JSONObject().put("name", entry.getKey()).put("items", new JSONArray(entry.getValue()))); }
            catch (Exception ignored) { }
        }
        prefs.edit().putString("playlists", json.toString()).apply();
    }

    static String value(String value, String fallback) {
        return value == null || value.trim().isEmpty() || "<unknown>".equals(value) ? fallback : value;
    }
}
