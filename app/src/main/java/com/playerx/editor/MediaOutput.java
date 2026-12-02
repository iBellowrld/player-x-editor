package com.playerx.editor;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

final class MediaOutput {
    private MediaOutput() { }

    interface Writer {
        void write(OutputStream output) throws IOException;
    }

    static Uri save(Context context, Uri collection, String directory, String name, String mime, Writer writer)
            throws IOException {
        if (Build.VERSION.SDK_INT < 29) return saveLegacy(context, collection, directory, name, mime, writer);
        var resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, directory + "/Player X");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = resolver.insert(collection, values);
        if (uri == null) throw new IOException("Couldn't create a media file");
        try {
            try (OutputStream output = resolver.openOutputStream(uri)) {
                if (output == null) throw new IOException("Couldn't open the output file");
                writer.write(output);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (resolver.update(uri, values, null, null) == 0) throw new IOException("Couldn't save file");
            return uri;
        } catch (IOException | RuntimeException error) {
            try { resolver.delete(uri, null, null); }
            catch (RuntimeException cleanupError) { error.addSuppressed(cleanupError); }
            throw error;
        }
    }

    private static Uri saveLegacy(Context context, Uri collection, String directory, String name, String mime, Writer writer)
            throws IOException {
        File folder = new File(Environment.getExternalStoragePublicDirectory(directory), "Player X");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Couldn't create the output folder");
        int extensionAt = name.lastIndexOf('.');
        String base = extensionAt > 0 ? name.substring(0, extensionAt) : name;
        String extension = extensionAt > 0 ? name.substring(extensionAt) : "";
        File file = File.createTempFile(base + "-px-", extension, folder);
        boolean saved = false;
        try {
            try (OutputStream output = new FileOutputStream(file)) { writer.write(output); }
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, file.getName());
            values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            values.put(MediaStore.MediaColumns.DATA, file.getAbsolutePath());
            values.put(MediaStore.MediaColumns.SIZE, file.length());
            Uri uri = context.getContentResolver().insert(collection, values);
            if (uri == null) throw new IOException("Couldn't add the saved file to the media library");
            saved = true;
            return uri;
        } finally {
            if (!saved) file.delete();
        }
    }
}
