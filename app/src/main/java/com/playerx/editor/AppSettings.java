package com.playerx.editor;

import com.google.android.material.materialswitch.MaterialSwitch;
import android.appwidget.AppWidgetManager;
import android.content.*;
import android.net.Uri;
import android.text.Html;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;
import static com.playerx.editor.MediaLibrary.Item;

@androidx.media3.common.util.UnstableApi
final class AppSettings {
    private AppSettings() { }

    static void show(MainActivity a) {
        a.screen("settings", false);
        a.header("Settings", a::showLibrary);
        LinearLayout list = a.scrollBody(20);
        label(a, list, "App");
        list.addView(a.groupRow("folder", "Manage scan list", "Show or hide folders", () -> scanList(a, true), null));
        list.addView(a.groupRow("mix", "Theme", a.prefs.getString("theme", "Dark"), () -> theme(a), null));
        list.addView(a.groupRow("mix", "General", "History and editor preferences", () -> general(a), null));
        label(a, list, "Media");
        list.addView(a.groupRow("video", "Video", "Display, playback, and gestures", () -> video(a), null));
        list.addView(a.groupRow("music", "Music", "Scan and equalizer", () -> music(a), null));
        list.addView(a.groupRow("subtitles", "Subtitles", "Track and language preferences", () -> subtitle(a), null));
        list.addView(a.groupRow("grid", "Widgets", "Add playback controls to the home screen", () -> widgets(a), null));
        list.addView(a.groupRow("bell", "Ringtone manager", "", a.editor::ringtoneManager, null));
    }

    static void theme(MainActivity a) {
        boolean fromSettings = a.page.equals("settings");
        a.choose("Theme", new String[]{"Dark", "Light", "Blue"}, theme -> {
            a.prefs.edit().putString("theme", theme).apply();
            a.applyTheme(theme);
            if (fromSettings) show(a); else a.showLibrary();
        });
    }

    private static LinearLayout subpage(MainActivity a, String title) {
        a.screen("settingsDetail", false);
        a.header(title, () -> show(a));
        LinearLayout list = a.scrollBody(20);
        a.ui.gap(list, 10);
        return list;
    }

    private static void general(MainActivity a) {
        LinearLayout list = subpage(a, "General");
        toggle(a, list, "Show watch history", "history", true);
        toggle(a, list, "Skip editor video preview", "skipVideoPreview", false);
        list.addView(a.groupRow("clock", "Clear watch history", "", () ->
            a.dialog().setTitle("Clear watch history?")
                .setNegativeButton("Cancel", null).setPositiveButton("Clear", (d,w) -> {
                    SharedPreferences.Editor edit = a.prefs.edit();
                    for (String key : a.prefs.getAll().keySet()) if (key.startsWith("played:") || key.startsWith("position:")) edit.remove(key);
                    edit.apply(); a.toast("History cleared");
                }).show(), null));
        list.addView(a.groupRow("lock", "Privacy policy", "", () -> privacy(a), null));
        list.addView(a.groupRow("video", "Player X Editor", "Version 1.2.1", () -> a.toast("Player X Editor 1.2.1"), null));
    }

    private static void privacy(MainActivity a) {
        try (var policy = a.getResources().openRawResource(R.raw.privacy_policy)) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int read; (read = policy.read(buffer)) != -1;) bytes.write(buffer, 0, read);
            String html = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            String body = html.substring(html.indexOf("<main>") + "<main>".length(), html.indexOf("</main>"));
            a.dialog().setTitle("Privacy policy")
                .setMessage(Html.fromHtml(body, Html.FROM_HTML_MODE_LEGACY))
                .setPositiveButton("Done", null).show();
        } catch (IOException error) {
            a.toast("Couldn't open the privacy policy");
        }
    }

    private static void video(MainActivity a) {
        LinearLayout list = subpage(a, "Video settings");
        label(a, list, "Display");
        toggle(a, list, "Show status bar in playback", "status", true);
        toggle(a, list, "Solid playback controls", "solidVideoControls", false);
        preference(a, list, "Screen orientation", "orientation", "Auto rotate",
            new String[]{"Auto rotate", "Landscape", "Portrait"}, () -> video(a));
        label(a, list, "Playback");
        preference(a, list, "Resume position", "resume", "Ask every time",
            new String[]{"Ask every time", "Always resume", "Start over"}, () -> video(a));
        toggle(a, list, "Auto picture-in-picture", "autoPip", false);
        toggle(a, list, "Auto play next", "autoplay", true);
        toggle(a, list, "Background video play", "background", false);
        label(a, list, "Gestures");
        toggle(a, list, "Swipe to seek or adjust brightness and volume", "gestures", true);
        toggle(a, list, "Double-tap edges to seek", "doubleTap", true);
        list.addView(a.groupRow("clock", "Seek interval", a.prefs.getInt("interval", 10) + " seconds",
            () -> a.choose("Seek interval", new String[]{"5", "10", "15", "20", "30"}, value -> {
                a.prefs.edit().putInt("interval", Integer.parseInt(value)).apply(); video(a);
            }), null));
        toggle(a, list, "Long press to speed up", "longPress", true);
        list.addView(a.groupRow("speed", "Long-press speed", a.prefs.getFloat("longSpeed", 2f) + "×",
            () -> a.choose("Long-press speed", new String[]{"1.5", "2", "2.5", "3"}, value -> {
                a.prefs.edit().putFloat("longSpeed", Float.parseFloat(value)).apply(); video(a);
            }), null));
        toggle(a, list, "Long-press vibration", "vibration", true);
        label(a, list, "Remember");
        toggle(a, list, "Remember aspect ratio", "rememberRatio", false);
        toggle(a, list, "Remember speed", "rememberSpeed", false);
        toggle(a, list, "Remember brightness", "rememberBrightness", true);
        toggle(a, list, "Show screenshot button", "screenshot", true);
        preference(a, list, "Default decoder", "decoder", "Hardware preferred",
            new String[]{"Hardware preferred", "Software preferred"}, () -> video(a));
        language(a, list, "Preferred audio language", "audioLanguage", () -> video(a));
    }

    private static void music(MainActivity a) {
        LinearLayout list = subpage(a, "Music settings");
        toggle(a, list, "Solid playback controls", "solidAudioControls", false);
        list.addView(a.groupRow("folder", "Scan music", "", a::requestScan, null));
        list.addView(a.groupRow("folder", "Manage music folders", "", () -> scanList(a, false), null));
        list.addView(a.groupRow("mix", "Equalizer", "", a.playback::equalizer, null));
    }

    private static void subtitle(MainActivity a) {
        LinearLayout list = subpage(a, "Subtitle settings");
        toggle(a, list, "Enable subtitles", "subtitles", true);
        preference(a, list, "Caption size", "captionSize", "Medium",
            new String[]{"Small", "Medium", "Large"}, () -> subtitle(a));
        language(a, list, "Preferred subtitle language", "subtitleLanguage", () -> subtitle(a));
    }

    private static void language(MainActivity a, LinearLayout list, String label, String key, Runnable refresh) {
        String[] names = {"Device default", "English", "French", "Spanish", "Portuguese", "Arabic", "Hindi", "Yoruba", "Japanese", "Korean"};
        String[] codes = {"Device default", "en", "fr", "es", "pt", "ar", "hi", "yo", "ja", "ko"};
        int selected = Math.max(0, Arrays.asList(codes).indexOf(a.prefs.getString(key, "Device default")));
        list.addView(a.groupRow("mix", label, names[selected], () -> a.choose(label, names, value -> {
            a.prefs.edit().putString(key, codes[Arrays.asList(names).indexOf(value)]).apply();
            a.playback.applyLanguages();
            refresh.run();
        }), null));
    }

    private static void scanList(MainActivity a, boolean video) {
        LinearLayout list = subpage(a, "Manage scan list");
        a.tabs(list, new String[]{"Video", "Music"}, video ? "Video" : "Music", value -> scanList(a, value.equals("Video")));
        a.ui.gap(list, 13);
        Map<String, Integer> folders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Item item : a.items) if (item.video() == video) folders.merge(item.folder(), 1, Integer::sum);
        if (folders.isEmpty()) list.addView(a.ui.action("Scan device", true, a::requestScan));
        for (var folder : folders.entrySet()) {
            String key = "hidden:" + video + ":" + folder.getKey();
            boolean hidden = a.library.prefs.getBoolean(key, false);
            list.addView(a.groupRow("folder", folder.getKey(), folder.getValue() + " files  ·  " + (hidden ? "Hidden" : "Shown"), () -> {
                a.library.prefs.edit().putBoolean(key, !hidden).apply(); scanList(a, video);
            }, null));
        }
    }

    private static void toggle(MainActivity a, LinearLayout list, String text, String key, boolean defaultValue) {
        MaterialSwitch toggle = new MaterialSwitch(a);
        toggle.setText(text);
        toggle.setTextColor(a.ui.text);
        a.ui.pad(toggle, 8, 11);
        toggle.setMinHeight(a.ui.dp(47));
        toggle.setChecked(a.prefs.getBoolean(key, defaultValue));
        toggle.setOnCheckedChangeListener((v, checked) -> {
            a.prefs.edit().putBoolean(key, checked).apply();
            if (key.equals("subtitles")) a.playback.applyLanguages();
        });
        list.addView(toggle);
    }

    private static void preference(MainActivity a, LinearLayout list, String title, String key, String defaultValue, String[] choices, Runnable refresh) {
        list.addView(a.groupRow("mix", title, a.prefs.getString(key, defaultValue), () -> a.choose(title, choices, value -> {
            a.prefs.edit().putString(key, value).apply(); refresh.run();
        }), null));
    }

    private static void label(MainActivity a, LinearLayout list, String title) {
        a.ui.gap(list, 12); list.addView(a.ui.label(title, 13, a.ui.accent, true));
    }

    static void widgets(MainActivity a) {
        LinearLayout list = subpage(a, "Widgets");
        String[] names = {"Mini", "Standard", "Search", "Library"};
        String[] descriptions = {"Compact playback controls", "Track title and playback controls", "Open search or browse media", "Open your video, music, and playlists"};
        Class<?>[] providers = {PlayerWidget.Mini.class, PlayerWidget.Standard.class, PlayerWidget.Search.class, PlayerWidget.Library.class};
        AppWidgetManager manager = AppWidgetManager.getInstance(a);
        for (int i = 0; i < names.length; i++) {
            Class<?> provider = providers[i];
            list.addView(a.groupRow("grid", names[i], descriptions[i], () -> {
                if (manager.isRequestPinAppWidgetSupported()) manager.requestPinAppWidget(new ComponentName(a, provider), null, null);
                else a.toast("Add Player X from your launcher’s widget picker");
            }, null));
        }
    }
}
