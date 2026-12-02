package com.playerx.editor;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.radiobutton.MaterialRadioButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import static com.playerx.editor.MediaLibrary.Item;

@UnstableApi
public final class MainActivity extends AppCompatActivity {
    static final int PICK = 31, DELETE = 32, PERMISSION = 33, CONTACT_PICK = 34, CONTACT_PERMISSION = 35;
    private static final int MEDIA_WRITE_PERMISSION = 36;
    private Runnable pendingMediaWrite;
    private Item pendingLegacyDelete;
    Ui ui;
    MediaLibrary library;
    ExoPlayer player;
    SharedPreferences prefs;
    LinearLayout root;
    String section = "Video", group = "All videos", music = "Songs", category, page = "library";
    String search = "", sort = "Name";
    boolean descending, grid, scanning, selecting;
    private boolean libraryLoaded, scanAgain, libraryWaitingForFiles;
    final Set<Item> selected = new LinkedHashSet<>();
    List<Item> items = new ArrayList<>();
    final Map<String, Item> playingItems = new HashMap<>();
    final ExecutorService worker = Executors.newFixedThreadPool(3);
    private final ThreadPoolExecutor artworkWorker = new ThreadPoolExecutor(
        1, 1, 0, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
    private final android.util.LruCache<String, Optional<Bitmap>> artwork =
        new android.util.LruCache<>(12 * 1024 * 1024) {
            @Override protected int sizeOf(String key, Optional<Bitmap> image) {
                return image.map(Bitmap::getAllocationByteCount).orElse(4096);
            }
        };
    final Handler handler = new Handler(Looper.getMainLooper());
    final PlayerScreen playback = new PlayerScreen(this);
    EditorScreen editor;
    private record PlayRequest(List<Item> items, int index) {}
    private PlayRequest pendingOpen;
    private boolean openingPlayer, playbackServiceStarted;
    Consumer<List<Uri>> picked;
    private TextView miniPlay, miniTitle, miniDetail;
    private FrameLayout miniArtwork;
    private LinearLayout miniCapsule;
    private View homeScroller;
    private GlassNavigation glassNavigation;
    private int previousTab = -1;
    private LinearProgressIndicator miniProgress;
    private Item miniItem;
    private String playbackOrigin;
    private Parcelable playbackScroll;
    private int playbackScrollY;

    private final Runnable miniTicker = new Runnable() {
        @Override public void run() {
            updateMiniProgress();
            if (miniProgress != null && player != null && player.isPlaying()) handler.postDelayed(this, 500);
        }
    };

    private final Player.Listener listener = new Player.Listener() {
        @Override public void onEvents(Player value, Player.Events events) {
            if (events.contains(Player.EVENT_TIMELINE_CHANGED) && value.getMediaItemCount() == 0) {
                playbackServiceStarted = false;
            }
            if (!openingPlayer && page.equals("player")) {
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                    playback.clearLoop();
                    if (current() == null) returnFromPlayer(); else playback.trackChanged();
                } else playback.update();
            }
            updateMiniPlayer();
        }
        @Override public void onPlayerError(PlaybackException error) { toast("Couldn't play file. " + error.getErrorCodeName()); }
    };

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            player = ((PlaybackService.Connection)service).player();
            player.addListener(listener);
            if (pendingOpen != null) {
                PlayRequest request = pendingOpen;
                pendingOpen = null;
                play(request.items(), request.index());
            } else if (page.equals("library") && current() != null) showLibrary();
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            player = null;
            playbackServiceStarted = false;
        }
    };

    @Override public void onCreate(Bundle state) {
        prefs = getSharedPreferences("player", MODE_PRIVATE);
        String theme = prefs.getString("theme", "Dark");
        setTheme(themeResource(theme));
        super.onCreate(state);
        ui = new Ui(this);
        ui.theme(theme);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (navigateBack()) return;
                setEnabled(false);
                try { getOnBackPressedDispatcher().onBackPressed(); }
                finally { setEnabled(true); }
            }
        });
        sort = prefs.getString("sort", "Name");
        descending = prefs.getBoolean("descending", false);
        grid = prefs.getBoolean("grid", false);
        library = new MediaLibrary(this);
        editor = new EditorScreen(this);
        scan();
        bindService(new Intent(this, PlaybackService.class), connection, BIND_AUTO_CREATE);
        showLibrary();
        handleIntent(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); handleIntent(intent); }

    private static int themeResource(String name) {
        return switch (name) {
            case "Light" -> R.style.PlayerTheme_Light;
            case "Blue" -> R.style.PlayerTheme_Blue;
            default -> R.style.PlayerTheme;
        };
    }

    void applyTheme(String name) {
        setTheme(themeResource(name));
        ui.theme(name);
    }

    MaterialAlertDialogBuilder dialog() { return new MaterialAlertDialogBuilder(this); }

    private void handleIntent(Intent intent) {
        String widget = intent.getStringExtra("widgetSection");
        if (widget != null) {
            section = Arrays.asList("Video", "Music", "Playlists").contains(widget) ? widget : "Video";
            category = null; search = ""; showLibrary();
            if (widget.equals("Search")) searchDialog();
        }
        Uri uri = intent.getData();
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && uri != null) {
            worker.execute(() -> {
                Item item = library.read(uri, intent.getType());
                runOnUiThread(() -> {
                    play(Collections.singletonList(item), 0);
                });
            });
        }
    }

    void screen(String name, boolean black) {
        if (name.equals("player") && !page.equals("player")) {
            playbackOrigin = page;
            View scroller = contentScroller();
            playbackScroll = scroller instanceof RecyclerView list && list.getLayoutManager() != null
                ? list.getLayoutManager().onSaveInstanceState() : null;
            playbackScrollY = scroller instanceof ScrollView ? scroller.getScrollY() : 0;
        }
        if (page.equals("player") && !name.equals("player")) {
            playback.detach();
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }
        page = name;
        handler.removeCallbacks(miniTicker);
        miniPlay = miniTitle = miniDetail = null;
        miniArtwork = null;
        miniCapsule = null;
        homeScroller = null;
        glassNavigation = null;
        miniProgress = null;
        miniItem = null;
        root = ui.column();
        root.setBackgroundColor(black ? 0xff090a0b : ui.bg);
        boolean light = !black && prefs.getString("theme", "Dark").equals("Light");
        if (Build.VERSION.SDK_INT >= 30) applyModernInsets(light);
        else {
            View decor = getWindow().getDecorView();
            int barFlags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            decor.setSystemUiVisibility((decor.getSystemUiVisibility() & ~barFlags) | (light ? barFlags : 0));
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                if (isInPictureInPictureMode()) view.setPadding(0, 0, 0, 0);
                else view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
                return insets.consumeSystemWindowInsets();
            });
        }
        setContentView(root);
        root.requestApplyInsets();
    }

    @androidx.annotation.RequiresApi(30)
    private void applyModernInsets(boolean light) {
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            // The window controller is available once Android attaches the content view.
            WindowInsetsController bars = view.getWindowInsetsController();
            if (bars != null) {
                int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                bars.setSystemBarsAppearance(light ? lightBars : 0, lightBars);
            }
            var padding = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                | WindowInsets.Type.ime());
            if (isInPictureInPictureMode()) view.setPadding(0, 0, 0, 0);
            else view.setPadding(padding.left, padding.top, padding.right, padding.bottom);
            return WindowInsets.CONSUMED;
        });
    }

    LinearLayout header(String name, Runnable back) {
        LinearLayout row = ui.row(); ui.pad(row, 12, 4);
        if (back != null) row.addView(ui.iconButton("back", "Back", ui.text, back));
        TextView title = ui.title(name, 22); ui.single(title);
        ui.expand(row, title);
        root.addView(row, -1, ui.dp(57));
        return row;
    }

    LinearLayout scrollBody(int padding) {
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = ui.column();
        ui.pad(body, padding, 0);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return body;
    }

    void showLibrary() {
        libraryWaitingForFiles = false;
        screen("library", false);
        LinearLayout top = ui.row(); ui.pad(top, 16, 4);
        if (category != null || !search.isEmpty()) {
            top.addView(ui.iconButton("back", "Clear filter", ui.text, () -> {
                category = null; search = ""; showLibrary();
            }));
        }
        String name = !search.isEmpty() ? "Search results" : category != null ? category :
            section.equals("Playlists") ? "Playlists" : section + " library";
        TextView title = ui.title(name, 25);
        ui.single(title);
        ui.expand(top, title);
        top.addView(ui.iconButton("search", "Search", ui.text, this::searchDialog));
        top.addView(ui.iconButton("add", section.equals("Playlists") ? "New playlist" : "Open files", ui.accent,
            section.equals("Playlists") ? this::createPlaylist : this::openFiles));
        top.addView(ui.iconButton("more", "Library options", ui.text, this::options));
        root.addView(top, -1, ui.dp(64));
        LinearLayout body = scrollBody(20);
        ui.gap(body, 6);
        boolean unfiltered = category == null && search.isEmpty();
        if (unfiltered && section.equals("Video")) {
            recent(body);
            tabs(body, new String[]{"All videos", "Folders", "Recent"}, group, v -> { group = v; showLibrary(); });
        }
        if (unfiltered && section.equals("Music")) tabs(body, new String[]{"Songs", "Folders", "Albums", "Artists"},
            music, v -> { music = v; showLibrary(); });

        if (unfiltered && section.equals("Playlists")) {
            var lists = playlists();
            for (var entry : lists.entrySet()) body.addView(groupRow(entry.getKey().equals("My Favorites") ? "heart" : "playlist",
                entry.getKey(), entry.getValue().size() + " files", () -> { category = entry.getKey(); showLibrary(); },
                () -> playlistOptions(entry.getKey())));
        } else {
            List<Item> list = visible();
            if (selecting) {
                LinearLayout actions = ui.row();
                ui.expand(actions, ui.action(selected.size() + " selected", false, () -> {
                    selecting = false; selected.clear(); showLibrary();
                }));
                ui.gap(actions, 7);
                ui.expand(actions, ui.action("Add to playlist", true, () -> {
                    if (!selected.isEmpty()) addToPlaylist(new ArrayList<>(selected));
                }));
                body.addView(actions);
            }
            if (unfiltered && (section.equals("Video") && group.equals("Folders") || section.equals("Music") && !music.equals("Songs"))) {
                Map<String, Integer> groups = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
                for (Item item : list) groups.merge(groupOf(item), 1, Integer::sum);
                List<Map.Entry<String, Integer>> entries = new ArrayList<>(groups.entrySet());
                if (!entries.isEmpty()) libraryRows(body, entries.size(), index -> {
                    var entry = entries.get(index);
                    return groupRow("folder", entry.getKey(), entry.getValue() + " files",
                        () -> { category = entry.getKey(); showLibrary(); }, null);
                });
                if (groups.isEmpty()) { ui.gap(body, 12); empty(body); }
            } else if (list.isEmpty() && scanning) {
                empty(body);
            } else {
                LinearLayout controls = ui.row();
                ui.expand(controls, ui.label(list.size() + (section.equals("Music") ? " songs" : " files"), 13, ui.muted, true));
                if (!list.isEmpty() && !section.equals("Video")) controls.addView(ui.iconButton("play", "Play all", ui.accent, () -> play(list, 0)));
                controls.addView(ui.iconButton(grid ? "list" : "grid", "Change layout", ui.muted, () -> {
                    grid = !grid; prefs.edit().putBoolean("grid", grid).apply(); showLibrary();
                }));
                controls.addView(ui.iconButton("sort", "Sort by", ui.muted, this::sortDialog));
                body.addView(controls);
                if (list.isEmpty()) empty(body); else render(body, list);
            }
        }
        if (body.getParent() instanceof ScrollView) ui.gap(body, 16);
        miniPlayer(); navigation();
    }

    private void recent(LinearLayout body) {
        if (!prefs.getBoolean("history", true)) return;
        List<Item> recent = items.stream().filter(i -> i.video() && !hidden(i) && prefs.contains("position:" + i.uri()))
            .sorted(Comparator.comparingLong((Item i) -> prefs.getLong("played:" + i.uri(), 0)).reversed())
            .limit(8).collect(Collectors.toList());
        if (recent.isEmpty()) return;
        body.addView(ui.title("Continue watching", 17)); ui.gap(body, 8);
        HorizontalScrollView scroll = new HorizontalScrollView(this); scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = ui.row();
        for (Item item : recent) {
            strip.addView(tile(item, () -> play(recent, recent.indexOf(item))), ui.dp(137), -2);
            ui.gap(strip, 8);
        }
        scroll.addView(strip); body.addView(scroll); ui.gap(body, 14);
    }

    private void empty(LinearLayout body) {
        libraryWaitingForFiles = scanning;
        LinearLayout card = ui.column(); card.setGravity(Gravity.CENTER);
        ui.pad(card, 16, 24); ui.background(card, ui.panel, 18, false);
        card.addView(badge(section.equals("Music") ? "wave" : "video", ui.raised, ui.accent, 61));
        ui.gap(card, 14);
        String loading = section.equals("Video") ? "Loading videos…" : "Scanning your device…";
        TextView title = ui.title(scanning ? loading : !search.isEmpty() ? "No matches" : category != null
            ? "No files here" : section.equals("Music") ? "No music yet" : "No videos yet", 20);
        title.setGravity(Gravity.CENTER);
        card.addView(title);
        if (!scanning && search.isEmpty()) {
            ui.gap(card, 9);
            card.addView(ui.centeredLabel("Open a file or scan your device.", 13, ui.muted, false));
            ui.gap(card, 16);
            LinearLayout actions = ui.row();
            actions.addView(ui.action("Open files", true, this::openFiles)); ui.gap(actions, 8);
            actions.addView(ui.action("Scan", false, this::requestScan));
            card.addView(actions);
        }
        body.addView(card);
    }

    private void render(LinearLayout body, List<Item> list) {
        if (grid && !selecting) {
            libraryRows(body, (list.size() + 1) / 2, rowIndex -> {
                LinearLayout row = ui.row();
                ui.pad(row, 0, 4);
                int first = rowIndex * 2;
                int second = first + 1;
                ui.expand(row, tile(list.get(first), () -> play(list, first)));
                ui.gap(row, 8);
                ui.expand(row, second < list.size() ? tile(list.get(second), () -> play(list, second)) : new View(this));
                return row;
            });
            return;
        }
        libraryRows(body, list.size(), index -> {
            Item item = list.get(index);
            return itemRow(item, () -> {
                if (!selecting) play(list, index);
                else {
                    if (!selected.add(item)) selected.remove(item);
                    showLibrary();
                }
            }, selecting ? null : () -> itemOptions(item));
        });
    }

    private void libraryRows(LinearLayout body, int count, IntFunction<View> rowAt) {
        ScrollView scroll = (ScrollView) body.getParent();
        int index = root.indexOfChild(scroll);
        scroll.removeView(body);
        root.removeViewAt(index);
        int horizontal = body.getPaddingLeft();
        body.setPadding(0, 0, 0, 0);
        RecyclerView list = ui.recycler();
        list.setPadding(horizontal, 0, horizontal, ui.dp(16));
        list.setClipToPadding(false);
        ui.bindRows(list, body, count, rowAt);
        root.addView(list, index, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    LinearLayout itemRow(Item item, Runnable click, Runnable more) {
        LinearLayout row = ui.row(); ui.pad(row, 3, 6);
        ui.background(row, ui.bg, 10, true);
        row.addView(thumbnail(item, 9), ui.dp(item.video() ? 74 : 46), ui.dp(46));
        ui.gap(row, 10);
        LinearLayout text = ui.column();
        TextView name = ui.label(item.name(), 15, ui.text, true); ui.single(name); text.addView(name);
        ui.gap(text, 5);
        TextView info = ui.label(time(item.duration()) + "  ·  " + (item.video() ? size(item.size()) : item.artist()), 12, ui.muted, false);
        ui.single(info); text.addView(info);
        ui.expand(row, text);
        if (more != null) row.addView(ui.iconButton("more", "Options for " + item.name(), ui.muted, more));
        else if (selecting && selected.contains(item)) row.addView(ui.iconButton("check", "Selected", ui.accent, click));
        row.setOnClickListener(v -> click.run());
        if (more != null) row.setOnLongClickListener(v -> { more.run(); return true; });
        return row;
    }

    LinearLayout tile(Item item, Runnable click) {
        LinearLayout tile = ui.column(); ui.background(tile, ui.panel, 12, true);
        FrameLayout thumb = thumbnail(item, 12);
        TextView stamp = ui.label(time(item.duration()), 11, 0xffffffff, true);
        ui.pad(stamp, 5, 3); ui.background(stamp, 0xd0101114, 5, false);
        FrameLayout.LayoutParams edge = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT);
        edge.setMargins(0, 0, ui.dp(5), ui.dp(5)); thumb.addView(stamp, edge);
        tile.addView(thumb, -1, ui.dp(86));
        TextView name = ui.label(item.name(), 13, ui.text, true); ui.single(name); ui.pad(name, 9, 9);
        tile.addView(name, -1, -2);
        tile.setOnClickListener(v -> click.run());
        tile.setOnLongClickListener(v -> { itemOptions(item); return true; });
        return tile;
    }

    FrameLayout thumbnail(Item item, int radius) { return thumbnail(item, radius, bitmap -> { }); }

    FrameLayout thumbnail(Item item, int radius, Consumer<Bitmap> onArtwork) {
        FrameLayout thumb = badge(item.video() ? "video" : "music", ui.raised, ui.muted, 0);
        ui.background(thumb, ui.raised, radius, false); thumb.setClipToOutline(true);
        ImageView image = new ImageView(this); image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.addView(image, new FrameLayout.LayoutParams(-1, -1));
        if ("http".equals(item.uri().getScheme()) || "https".equals(item.uri().getScheme())) return thumb;
        String key = item.uri() + "|" + item.date() + "|" + library.prefs.getString("cover:" + item.uri(), "");
        image.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private FutureTask<Void> request;
            @Override public void onViewAttachedToWindow(View view) {
                Optional<Bitmap> hit = artwork.get(key);
                if (hit != null) {
                    hit.ifPresent(bitmap -> showArtwork(image, bitmap, onArtwork));
                    return;
                }
                if (artworkWorker.isShutdown()) return;
                request = new FutureTask<>(() -> {
                    Optional<Bitmap> result = artwork.get(key);
                    if (result == null) {
                        result = Optional.ofNullable(library.artwork(item));
                        artwork.put(key, result);
                    }
                    result.ifPresent(bitmap -> handler.post(() -> {
                        if (image.isAttachedToWindow()) showArtwork(image, bitmap, onArtwork);
                    }));
                    return null;
                });
                artworkWorker.execute(request);
            }
            @Override public void onViewDetachedFromWindow(View view) {
                if (request == null) return;
                request.cancel(false);
                artworkWorker.remove(request);
                request = null;
            }
        });
        return thumb;
    }

    private void showArtwork(ImageView image, Bitmap artwork, Consumer<Bitmap> onArtwork) {
        image.setImageBitmap(artwork);
        onArtwork.accept(artwork);
        if (glassNavigation != null) glassNavigation.refreshBackdrop();
    }

    private FrameLayout badge(String icon, int background, int foreground, int size) {
        FrameLayout box = new FrameLayout(this);
        ui.background(box, background, size >= 60 ? 18 : 11, false);
        int iconSize = ui.dp(size >= 60 ? 31 : 22);
        box.addView(ui.icon(icon, foreground), new FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER));
        if (size > 0) box.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(size), ui.dp(size)));
        return box;
    }

    LinearLayout groupRow(String icon, String name, String detail, Runnable open, Runnable more) {
        LinearLayout row = ui.row(); ui.pad(row, 5, 7); ui.background(row, ui.bg, 12, true);
        row.addView(badge(icon, ui.panel, ui.accent, 43)); ui.gap(row, 11);
        LinearLayout text = ui.column();
        TextView label = ui.label(name, 15, ui.text, true); ui.single(label); text.addView(label);
        if (!detail.isEmpty()) {
            ui.gap(text, 4);
            TextView subtitle = ui.label(detail, 11, ui.muted, false); ui.single(subtitle); text.addView(subtitle);
        }
        ui.expand(row, text);
        row.addView(ui.iconButton(more == null ? "arrow" : "more", more == null ? "Open " + name : "Options", ui.muted, more == null ? open : more));
        row.setOnClickListener(v -> open.run());
        return row;
    }

    void tabs(LinearLayout body, String[] values, String current, Consumer<String> change) {
        TabLayout tabs = new TabLayout(this);
        tabs.setTabMode(TabLayout.MODE_AUTO);
        tabs.setTabGravity(TabLayout.GRAVITY_FILL);
        ui.background(tabs, ui.panel, 12, false);
        tabs.setClipToOutline(true);
        for (String value : values) {
            tabs.addTab(tabs.newTab().setText(value), value.equals(current));
        }
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) { change.accept(values[tab.getPosition()]); }
            @Override public void onTabUnselected(TabLayout.Tab tab) { }
            @Override public void onTabReselected(TabLayout.Tab tab) { }
        });
        body.addView(tabs);
    }

    void navigation() {
        View scroller = contentScroller();
        if (scroller == null) return;
        homeScroller = scroller;
        int position = root.indexOfChild(scroller);
        root.removeView(scroller);

        FrameLayout stage = new FrameLayout(this);
        stage.addView(scroller, new FrameLayout.LayoutParams(-1, -1));
        root.addView(stage, position, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout dock = ui.column();
        if (miniCapsule != null) {
            root.removeView(miniCapsule);
            LinearLayout.LayoutParams miniPlacement = new LinearLayout.LayoutParams(-1, -2);
            miniPlacement.bottomMargin = ui.dp(7);
            dock.addView(miniCapsule, miniPlacement);
        }

        String[] sections = {"Video", "Music", "Playlists"};
        int selectedTab = page.equals("editorHome") ? sections.length : Math.max(0, Arrays.asList(sections).indexOf(section));
        GlassNavigation bar = new GlassNavigation(ui, scroller, selectedTab, previousTab, tab -> {
            previousTab = selectedTab;
            category = null;
            search = "";
            selected.clear();
            selecting = false;
            if (tab == sections.length) editor.home();
            else {
                section = sections[tab];
                showLibrary();
            }
        });
        glassNavigation = bar;
        previousTab = -1;
        dock.addView(bar, -1, -2);

        int edge = ui.dp(12);
        FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        placement.setMargins(edge, 0, edge, ui.dp(8));
        stage.addView(dock, placement);
        stage.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l == oldR - oldL) return;
            int width = Math.max(0, Math.min(ui.dp(548), r - l - 2 * edge));
            if (width != placement.width) {
                placement.width = width;
                dock.setLayoutParams(placement);
            }
        });

        int originalBottom = scroller.getPaddingBottom();
        if (scroller instanceof ViewGroup group) group.setClipToPadding(false);
        dock.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            int clearance = originalBottom + b - t + placement.bottomMargin;
            if (scroller.getPaddingBottom() != clearance) {
                scroller.setPadding(scroller.getPaddingLeft(), scroller.getPaddingTop(), scroller.getPaddingRight(), clearance);
            }
            bar.refreshBackdrop();
        });
        if (scroller instanceof RecyclerView list) {
            list.addOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override public void onScrolled(RecyclerView recycler, int dx, int dy) { bar.refreshBackdrop(); }
            });
        } else scroller.setOnScrollChangeListener((view, x, y, oldX, oldY) -> bar.refreshBackdrop());
    }

    private String groupOf(Item item) {
        if (section.equals("Music") && music.equals("Artists")) return item.artist();
        if (section.equals("Music") && music.equals("Albums")) return item.album();
        return item.folder();
    }

    boolean hidden(Item item) {
        return library.prefs.getBoolean("private:" + item.uri(), false)
            || library.prefs.getBoolean("hidden:" + item.video() + ":" + item.folder(), false);
    }

    private List<Item> visible() {
        Set<String> members = section.equals("Playlists") && category != null
            ? new HashSet<>(playlists().getOrDefault(category, Collections.emptyList())) : null;
        String query = search.toLowerCase(Locale.ROOT);
        Comparator<Item> order = switch (sort) {
            case "Date" -> Comparator.comparingLong(Item::date);
            case "Size" -> Comparator.comparingLong(Item::size);
            case "Length" -> Comparator.comparingLong(Item::duration);
            default -> Comparator.comparing(Item::name, String.CASE_INSENSITIVE_ORDER);
        };
        if (section.equals("Video") && group.equals("Recent") && category == null) order = Comparator.comparingLong(Item::date).reversed();
        else if (descending) order = order.reversed();
        return items.stream().filter(i -> !hidden(i))
            .filter(i -> members != null ? members.contains(i.uri().toString()) : section.equals("Playlists") || section.equals("Video") == i.video())
            .filter(i -> category == null || members != null || groupOf(i).equals(category))
            .filter(i -> query.isEmpty() || (i.name() + " " + i.artist() + " " + i.album()).toLowerCase(Locale.ROOT)
                .contains(query)).sorted(order).collect(Collectors.toList());
    }

    void scan() {
        if (scanning) {
            scanAgain = true;
            return;
        }
        scanning = true;
        boolean firstScan = !libraryLoaded;
        worker.execute(() -> {
            List<Item> result = library.scan(firstScan ? videos -> runOnUiThread(() -> {
                if (isDestroyed() || videos.isEmpty()) return;
                items = videos;
                if (page.equals("library") && section.equals("Video")) showLibrary();
            }) : null);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                boolean videosAlreadyShown = firstScan && section.equals("Video") && !items.isEmpty()
                    && !libraryWaitingForFiles && result.stream().filter(Item::video).count() == items.size();
                items = result;
                scanning = false;
                libraryLoaded = true;
                editor.libraryChanged();
                if (page.equals("library") && !videosAlreadyShown) showLibrary();
                if (scanAgain) {
                    scanAgain = false;
                    scan();
                }
            });
        });
    }

    void requestScan() {
        String[] required = Build.VERSION.SDK_INT >= 33
            ? new String[]{Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO}
            : new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
        String[] missing = Arrays.stream(required)
            .filter(p -> checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED).toArray(String[]::new);
        if (missing.length == 0) { scan(); toast("Refreshing library"); }
        else requestPermissions(missing, PERMISSION);
    }

    void withMediaWriteAccess(Runnable action) {
        if (Build.VERSION.SDK_INT >= 29 || checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED) {
            action.run();
        } else if (pendingMediaWrite == null) {
            pendingMediaWrite = action;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, MEDIA_WRITE_PERMISSION);
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] result) {
        super.onRequestPermissionsResult(code, permissions, result);
        if (code == PERMISSION) scan();
        if (code == MEDIA_WRITE_PERMISSION) {
            Runnable action = pendingMediaWrite;
            pendingMediaWrite = null;
            if (action != null && result.length > 0 && result[0] == PackageManager.PERMISSION_GRANTED) action.run();
            else toast("Storage permission is needed to save or delete media");
        }
        if (code == CONTACT_PERMISSION) editor.contactPermission(result.length > 0 && result[0] == PackageManager.PERMISSION_GRANTED);
    }

    void pick(String mime, boolean multi, Consumer<List<Uri>> done) {
        picked = done;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(mime).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multi);
        if (mime.equals("*/*")) intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"video/*", "audio/*"});
        startActivityForResult(intent, PICK);
    }

    private void openFiles() {
        String mime = section.equals("Video") ? "video/*" : section.equals("Music") ? "audio/*" : "*/*";
        pick(mime, true, uris -> load(uris, result -> {
            for (Item item : result) library.remember(item.uri());
            scan();
            if (result.size() == 1) play(result, 0);
        }));
    }

    void load(List<Uri> uris, Consumer<List<Item>> done) {
        worker.execute(() -> {
            List<Item> result = uris.stream().map(uri -> library.read(uri, null)).collect(Collectors.toList());
            runOnUiThread(() -> done.accept(result));
        });
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == DELETE) {
            Item retry = pendingLegacyDelete;
            pendingLegacyDelete = null;
            if (result == RESULT_OK) {
                if (retry == null) scan();
                else deleteMediaItem(retry);
            }
            return;
        }
        if (request == CONTACT_PICK) {
            editor.applyContactTone(result == RESULT_OK && data != null ? data.getData() : null);
            return;
        }
        if (request != PICK) return;
        Consumer<List<Uri>> callback = picked; picked = null;
        if (result != RESULT_OK || data == null || callback == null) return;
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) for (int i = 0; i < clip.getItemCount(); i++) uris.add(clip.getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        for (Uri uri : uris) {
            try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch (SecurityException ignored) { }
        }
        if (!uris.isEmpty()) callback.accept(uris);
    }

    MediaItem mediaItem(Item item) {
        playingItems.put(item.uri().toString(), item);
        return new MediaItem.Builder().setUri(item.uri()).setMediaId(item.uri().toString()).setMediaMetadata(
            new MediaMetadata.Builder().setTitle(item.name()).setArtist(item.artist()).build()).build();
    }

    Item current() {
        if (player == null) return null;
        MediaItem item = player.getCurrentMediaItem();
        if (item == null || item.localConfiguration == null) return null;
        Item known = playingItems.get(item.mediaId);
        if (known != null) return known;
        return new Item(item.localConfiguration.uri, String.valueOf(item.mediaMetadata.title),
            player.getCurrentTracks().containsType(C.TRACK_TYPE_VIDEO), Math.max(0, player.getDuration()), 0, 0, "Device", "",
            String.valueOf(item.mediaMetadata.artist));
    }

    void play(List<Item> list, int index) {
        if (list.isEmpty()) return;
        if (player == null) { pendingOpen = new PlayRequest(list, index); return; }
        playback.remember();
        Item item = list.get(index);
        long pos = item.video() ? prefs.getLong("position:" + item.uri(), 0) : 0;
        String resume = prefs.getString("resume", "Ask every time");
        boolean ask = pos > 3000 && pos < item.duration() - 2000 && resume.equals("Ask every time");
        long startPosition = resume.equals("Always resume") ? pos : 0;
        if (!playbackServiceStarted) {
            startService(new Intent(this, PlaybackService.class));
            playbackServiceStarted = true;
        }
        openingPlayer = true;
        try {
            playback.reset(item.video());
            if (matchesQueue(list)) player.seekTo(index, startPosition);
            else {
                playingItems.clear();
                player.setMediaItems(list.stream().map(this::mediaItem).collect(Collectors.toList()), index, startPosition);
            }
            if (player.getPlaybackState() == Player.STATE_IDLE) player.prepare();
            player.setPlayWhenReady(!ask);
        } finally { openingPlayer = false; }
        if (page.equals("player")) playback.trackChanged(); else playback.show();
        if (ask) dialog().setTitle("Resume playback?").setMessage("Continue from " + time(pos))
            .setPositiveButton("Resume", (d,w) -> { player.seekTo(pos); player.play(); })
            .setNegativeButton("Start over", (d,w) -> player.play()).setOnCancelListener(d -> player.play()).show();
    }

    private boolean matchesQueue(List<Item> items) {
        if (player.getMediaItemCount() != items.size()) return false;
        for (int index = 0; index < items.size(); index++) {
            if (!items.get(index).equals(playingItems.get(player.getMediaItemAt(index).mediaId))) return false;
        }
        return true;
    }

    void togglePlay() {
        if (player == null) return;
        if (player.getPlaybackState() == Player.STATE_ENDED) { player.seekTo(0); player.play(); }
        else if (player.getPlayWhenReady()) player.pause();
        else player.play();
    }

    void miniPlayer() {
        if (current() == null) return;
        LinearLayout capsule = ui.column();
        ui.floatingSurface(capsule, ui.raised, ui.line, Ui.PANEL_RADIUS);
        LinearLayout row = ui.row();
        ui.pad(row, 6, 4);
        miniArtwork = new FrameLayout(this);
        row.addView(miniArtwork, ui.dp(40), ui.dp(40));
        ui.gap(row, 10);
        LinearLayout title = ui.column();
        miniTitle = ui.label("", 14, ui.text, true);
        miniDetail = ui.label("", 12, ui.muted, false);
        ui.single(miniTitle);
        ui.single(miniDetail);
        title.addView(miniTitle);
        ui.gap(title, 4);
        title.addView(miniDetail);
        title.setMinimumHeight(ui.dp(48));
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setOnClickListener(v -> openMiniPlayer());
        miniArtwork.setOnClickListener(v -> openMiniPlayer());
        miniArtwork.setContentDescription("Open player");
        ui.expand(row, title);
        miniPlay = ui.label("", 19, ui.accent, true);
        miniPlay.setGravity(Gravity.CENTER);
        ui.background(miniPlay, android.graphics.Color.TRANSPARENT, 24, true);
        miniPlay.setOnClickListener(v -> togglePlay());
        row.addView(miniPlay, ui.dp(48), ui.dp(48));
        row.addView(ui.iconButton("playlist", "Playing queue", ui.muted, playback::queue));
        row.addView(ui.iconButton("close", "Close player", ui.muted, () -> {
            playback.remember();
            player.stop();
            player.clearMediaItems();
            if (page.equals("editorHome")) editor.home(); else showLibrary();
        }));
        capsule.addView(row);
        miniProgress = new LinearProgressIndicator(this);
        miniProgress.setTrackThickness(ui.dp(2));
        miniProgress.setIndicatorColor(ui.accent);
        miniProgress.setTrackColor(ui.line);
        miniProgress.setMax(1000);
        miniProgress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        capsule.addView(miniProgress, -1, ui.dp(2));
        LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-1, -2);
        placement.setMargins(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(4));
        root.addView(capsule, placement);
        miniCapsule = capsule;
        updateMiniPlayer();
    }

    private void openMiniPlayer() {
        if (current() == null) return;
        playback.show();
        ui.enter(root, 6);
    }

    private void updateMiniPlayer() {
        if (miniTitle == null) return;
        Item item = current();
        if (item == null) {
            handler.removeCallbacks(miniTicker);
            miniCapsule.setVisibility(View.GONE);
            miniItem = null;
            return;
        }
        miniCapsule.setVisibility(View.VISIBLE);
        if (!item.equals(miniItem)) {
            miniItem = item;
            miniTitle.setText(item.name());
            miniDetail.setText(item.video() ? "Video" : item.artist());
            miniArtwork.removeAllViews();
            miniArtwork.addView(thumbnail(item, 9), new FrameLayout.LayoutParams(-1, -1));
        }
        boolean playing = player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED;
        String glyph = playing ? "Ⅱ" : "▶";
        if (!glyph.contentEquals(miniPlay.getText())) {
            miniPlay.setText(glyph);
            miniPlay.setContentDescription(playing ? "Pause" : "Play");
        }
        handler.removeCallbacks(miniTicker);
        miniTicker.run();
    }

    private void updateMiniProgress() {
        if (miniProgress == null || player == null) return;
        long duration = player.getDuration();
        int progress = duration > 0 ? Math.round(1000f * Math.min(player.getCurrentPosition(), duration) / duration) : 0;
        if (miniProgress.getProgress() != progress) miniProgress.setProgress(progress);
    }

    private View contentScroller() {
        if (homeScroller != null) return homeScroller;
        if (root != null) {
            for (int i = 0; i < root.getChildCount(); i++) {
                View child = root.getChildAt(i);
                if (child instanceof RecyclerView || child instanceof ScrollView) return child;
            }
        }
        return null;
    }

    void returnFromPlayer() {
        String origin = playbackOrigin;
        Parcelable listState = playbackScroll;
        int scrollY = playbackScrollY;
        playbackOrigin = null;
        playbackScroll = null;
        playbackScrollY = 0;
        if ("editorHome".equals(origin)) editor.home();
        else showLibrary();
        View scroller = contentScroller();
        if (scroller instanceof RecyclerView list && listState != null && list.getLayoutManager() != null) {
            list.getLayoutManager().onRestoreInstanceState(listState);
        } else if (scroller instanceof ScrollView scroll && scrollY != 0) {
            scroll.post(() -> scroll.scrollTo(0, scrollY));
        }
    }

    void itemOptions(Item item) {
        List<String> choices = new ArrayList<>(Arrays.asList("Play next", "Add to queue", "Add to playlist", "Edit",
            "Share", "Properties", "Move to private", "Delete"));
        if (!item.video()) choices.add(4, "Change cover");
        if (section.equals("Playlists") && category != null && page.equals("library")) choices.add(3, "Remove from playlist");
        choose(item.name(), choices.toArray(new String[0]), action -> {
            switch (action) {
                case "Play next", "Add to queue" -> {
                    if (player == null || player.getMediaItemCount() == 0) play(Collections.singletonList(item), 0);
                    else {
                        int index = action.equals("Play next") ? player.getCurrentMediaItemIndex() + 1 : player.getMediaItemCount();
                        player.addMediaItem(index, mediaItem(item)); toast("Added to queue");
                    }
                }
                case "Add to playlist" -> addToPlaylist(Collections.singletonList(item));
                case "Remove from playlist" -> {
                    var lists = playlists();
                    lists.get(category).remove(item.uri().toString()); library.savePlaylists(lists); showLibrary();
                }
                case "Edit" -> editor.toolsFor(item);
                case "Share" -> share(item.uri(), item.video() ? "video/*" : "audio/*");
                case "Properties" -> dialog().setTitle(item.name()).setMessage(
                    "Duration  " + time(item.duration()) + "\nSize  " + size(item.size()) + "\nFolder  " + item.folder()
                    + (item.video() ? "" : "\nArtist  " + item.artist() + "\nAlbum  " + item.album())).setPositiveButton("Done", null).show();
                case "Move to private" -> authorizePrivate(() -> {
                    library.prefs.edit().putBoolean("private:" + item.uri(), true).apply();
                    toast("Moved to private library"); if (page.equals("library")) showLibrary();
                });
                case "Change cover" -> pick("image/*", false, uris -> {
                    library.prefs.edit().putString("cover:" + item.uri(), uris.get(0).toString()).apply();
                    if (page.equals("player")) playback.trackChanged(); else showLibrary();
                });
                case "Delete" -> delete(item);
            }
        });
    }

    void delete(Item item) {
        dialog().setTitle("Delete file?").setMessage(item.name()).setNegativeButton("Cancel", null)
            .setPositiveButton("Delete", (dialog, which) -> withMediaWriteAccess(() -> deleteMediaItem(item))).show();
    }

    private void deleteMediaItem(Item item) {
        try {
            if (MediaStore.AUTHORITY.equals(item.uri().getAuthority()) && Build.VERSION.SDK_INT >= 30) {
                startIntentSenderForResult(MediaStore.createDeleteRequest(getContentResolver(), Collections.singletonList(item.uri()))
                    .getIntentSender(), DELETE, null, 0, 0, 0);
            } else if (MediaStore.AUTHORITY.equals(item.uri().getAuthority())) {
                if (getContentResolver().delete(item.uri(), null, null) > 0) scan();
                else toast("Couldn't delete this file");
            } else if (android.provider.DocumentsContract.isDocumentUri(this, item.uri())) {
                if (android.provider.DocumentsContract.deleteDocument(getContentResolver(), item.uri())) scan();
                else toast("Couldn't delete this file");
            } else toast("This file can't be deleted here");
        } catch (Exception error) {
            if (Build.VERSION.SDK_INT == 29 && error instanceof android.app.RecoverableSecurityException) {
                pendingLegacyDelete = item;
                requestLegacyDelete((android.app.RecoverableSecurityException) error);
            } else toast("This file can't be deleted here");
        }
    }

    @androidx.annotation.RequiresApi(29)
    private void requestLegacyDelete(android.app.RecoverableSecurityException error) {
        try {
            startIntentSenderForResult(error.getUserAction().getActionIntent().getIntentSender(),
                DELETE, null, 0, 0, 0);
        } catch (IntentSender.SendIntentException unavailable) {
            pendingLegacyDelete = null;
            toast("Couldn't request file deletion");
        }
    }

    void share(Uri uri, String mime) {
        Intent intent;
        if ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) {
            intent = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, uri.toString());
        } else {
            intent = new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        startActivity(Intent.createChooser(intent, "Share"));
    }

    private LinkedHashMap<String, List<String>> playlists() {
        var result = library.playlists();
        result.putIfAbsent("Watch Later", new ArrayList<>());
        return result;
    }

    boolean isFavorite(Item item) {
        return library.playlists().get("My Favorites").contains(item.uri().toString());
    }

    boolean toggleFavorite(Item item) {
        var lists = playlists();
        List<String> favorites = lists.get("My Favorites");
        boolean added = !favorites.remove(item.uri().toString());
        if (added) favorites.add(item.uri().toString());
        library.savePlaylists(lists);
        return added;
    }

    void addToPlaylist(List<Item> entries) {
        List<String> options = new ArrayList<>(playlists().keySet()); options.add("New playlist…");
        choose("Add to playlist", options.toArray(new String[0]), value -> {
            if (value.equals("New playlist…")) prompt("New playlist", "Playlist name", "", name -> savePlaylist(name, entries));
            else savePlaylist(value, entries);
        });
    }

    private void savePlaylist(String name, List<Item> entries) {
        var lists = playlists();
        List<String> files = lists.computeIfAbsent(name, ignored -> new ArrayList<>());
        for (Item item : entries) if (!files.contains(item.uri().toString())) files.add(item.uri().toString());
        library.savePlaylists(lists); selected.clear(); selecting = false; toast("Saved to " + name);
        if (page.equals("library")) showLibrary();
    }

    private void createPlaylist() { prompt("New playlist", "Playlist name", "", name -> savePlaylist(name, Collections.emptyList())); }

    private void playlistOptions(String name) {
        if (name.equals("My Favorites") || name.equals("Watch Later")) { category = name; showLibrary(); return; }
        choose(name, new String[]{"Rename", "Delete playlist"}, value -> {
            if (value.equals("Rename")) prompt("Rename playlist", "Playlist name", name, title -> {
                var lists = playlists();
                if (lists.containsKey(title)) { toast("This playlist already exists"); return; }
                lists.put(title, lists.remove(name)); library.savePlaylists(lists); showLibrary();
            }); else dialog().setTitle("Delete " + name + "?").setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d,w) -> {
                    var lists = playlists(); lists.remove(name); library.savePlaylists(lists); showLibrary();
                }).show();
        });
    }

    private void searchDialog() {
        prompt("Search library", "Title, artist, or album", search, value -> { search = value; category = null; showLibrary(); });
    }

    private void sortDialog() {
        choose("Sort by", new String[]{"Name", "Date", "Size", "Length"}, value -> choose("Sort order",
            new String[]{"Ascending", "Descending"}, direction -> {
                sort = value; descending = direction.equals("Descending");
                prefs.edit().putString("sort", sort).putBoolean("descending", descending).apply(); showLibrary();
            }));
    }

    private void options() {
        String[] common = {"Select", "Refresh", "Scan device", "Sort by", "Equalizer", "Widgets", "Theme", "Settings"};
        List<String> choices = new ArrayList<>(Arrays.asList(common));
        if (section.equals("Video")) {
            choices.add(0, "Downloader");
            choices.add(1, "Private library");
        }
        choose("Library options", choices.toArray(new String[0]), value -> {
            switch (value) {
                case "Select" -> { selected.clear(); selecting = !selecting; showLibrary(); }
                case "Refresh" -> scan();
                case "Scan device" -> requestScan();
                case "Sort by" -> sortDialog();
                case "Equalizer" -> playback.equalizer();
                case "Widgets" -> AppSettings.widgets(this);
                case "Theme" -> AppSettings.theme(this);
                case "Settings" -> AppSettings.show(this);
                case "Downloader" -> downloader();
                case "Private library" -> privateLibrary();
            }
        });
    }

    private void authorizePrivate(Runnable done) {
        String pin = prefs.getString("privatePin", "");
        prompt(pin.isEmpty() ? "Set private library PIN" : "Unlock private library", "4–12 digit PIN", "", value -> {
            if (!value.matches("[0-9]{4,12}")) { toast("Enter a 4–12 digit PIN"); return; }
            try {
                byte[] bytes = java.security.MessageDigest.getInstance("SHA-256").digest((getPackageName() + value)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                String hash = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP);
                if (pin.isEmpty()) prefs.edit().putString("privatePin", hash).apply();
                else if (!pin.equals(hash)) { toast("Incorrect PIN"); return; }
                done.run();
            } catch (java.security.GeneralSecurityException ignored) { }
        }, true);
    }

    private void privateLibrary() {
        authorizePrivate(() -> {
            screen("private", false); header("Private library", this::showLibrary);
            LinearLayout body = scrollBody(20); ui.gap(body, 13);
            body.addView(ui.label("Files hidden from the Player X library.", 13, ui.muted, false)); ui.gap(body, 10);
            List<Item> list = items.stream().filter(i -> library.prefs.getBoolean("private:" + i.uri(), false)).collect(Collectors.toList());
            if (list.isEmpty()) body.addView(ui.title("No private files", 20));
            for (Item item : list) body.addView(itemRow(item, () -> play(list, list.indexOf(item)), () ->
                choose(item.name(), new String[]{"Restore to library"}, action -> {
                    library.prefs.edit().remove("private:" + item.uri()).apply(); showLibrary();
                })));
        });
    }

    private void downloader() {
        screen("download", false); header("Downloader", this::showLibrary);
        LinearLayout body = scrollBody(20); ui.gap(body, 13);
        EditText field = input("Direct media URL", "");
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        body.addView(field); ui.gap(body, 10);
        body.addView(ui.action("Download", true, () -> withMediaWriteAccess(() -> {
            Uri uri = webUrl(field.getText().toString());
            if (uri == null) return;
            try {
                var request = new DownloadManager.Request(uri).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,
                        android.webkit.URLUtil.guessFileName(uri.toString(), null, null));
                getSystemService(DownloadManager.class).enqueue(request); toast("Download started");
            } catch (RuntimeException e) { toast("Couldn't start download"); }
        })));
        ui.gap(body, 8);
        body.addView(ui.action("Play stream", false, () -> {
            Uri uri = webUrl(field.getText().toString());
            if (uri == null) return;
            String name = MediaLibrary.value(uri.getLastPathSegment(), uri.getHost());
            boolean video = !name.toLowerCase(Locale.ROOT).matches(".*\\.(mp3|m4a|aac|wav|ogg|flac)$");
            play(Arrays.asList(new Item(uri, name, video, 0, 0, 0, "Network", "", "")), 0);
        }));
        ui.gap(body, 8);
        body.addView(ui.action("Open downloads", false, () -> startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))));
    }

    private Uri webUrl(String value) {
        Uri uri = Uri.parse(value.trim());
        if (uri.getHost() == null || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))) {
            toast("Enter an HTTP or HTTPS URL"); return null;
        }
        return uri;
    }

    void choose(String title, String[] values, Consumer<String> done) {
        dialog().setTitle(title).setItems(values, (d,i) -> done.accept(values[i]))
            .setNegativeButton("Cancel", null).show();
    }

    BottomSheetDialog playbackSheet(String title, LinearLayout options) {
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        LinearLayout panel = ui.column();
        ui.pad(panel, 20, 14);
        panel.addView(ui.title(title, 22));
        ui.gap(panel, 10);
        panel.addView(options);
        androidx.core.view.ViewCompat.setAccessibilityPaneTitle(panel, title);
        androidx.core.widget.NestedScrollView scroll = new androidx.core.widget.NestedScrollView(this);
        scroll.addView(panel);
        sheet.setContentView(scroll);
        sheet.setOnShowListener(dialog -> sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED));
        return sheet;
    }

    void choosePlayback(String title, String[] choices, int selected, Consumer<Integer> choose) {
        LinearLayout options = ui.column();
        BottomSheetDialog sheet = playbackSheet(title, options);
        for (int index = 0; index < choices.length; index++) {
            int choice = index;
            MaterialRadioButton row = new MaterialRadioButton(sheet.getContext());
            row.setText(choices[index]);
            row.setMinimumHeight(ui.dp(48));
            row.setChecked(index == selected);
            row.setOnClickListener(view -> {
                sheet.dismiss();
                choose.accept(choice);
            });
            options.addView(row, -1, -2);
        }
        sheet.show();
    }

    EditText input(String hint, String value) {
        EditText text = new EditText(this);
        text.setSingleLine(); text.setHint(hint); text.setText(value); text.setSelectAllOnFocus(true);
        text.setTextColor(ui.text); text.setHintTextColor(ui.muted);
        ui.pad(text, 13, 12); ui.background(text, ui.raised, 10, false);
        return text;
    }

    void prompt(String title, String hint, String value, Consumer<String> done) { prompt(title, hint, value, done, false); }

    private void prompt(String title, String hint, String value, Consumer<String> done, boolean secret) {
        LinearLayout box = ui.column(); ui.pad(box, 21, 9);
        TextInputLayout field = new TextInputLayout(this);
        field.setHint(hint);
        TextInputEditText text = new TextInputEditText(field.getContext());
        text.setSingleLine();
        text.setText(value);
        text.setSelectAllOnFocus(true);
        if (secret) text.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        field.addView(text, -1, -2);
        box.addView(field);
        AlertDialog dialog = dialog().setTitle(title).setView(box).setNegativeButton("Cancel", null)
            .setPositiveButton("OK", (d,w) -> {
                String entered = text.getText().toString().trim();
                if (!entered.isEmpty() || title.equals("Search library")) done.accept(entered);
            }).create();
        text.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
    }

    static String time(long millis) {
        long seconds = Math.max(0, millis / 1000);
        return seconds >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
            : String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    static String size(long bytes) {
        if (bytes > 1073741824) return String.format(Locale.ROOT, "%.1f GB", bytes / 1073741824d);
        if (bytes > 1048576) return String.format(Locale.ROOT, "%.1f MB", bytes / 1048576d);
        return Math.max(0, bytes / 1024) + " KB";
    }

    void toast(String value) { Toast.makeText(this, value, Toast.LENGTH_SHORT).show(); }

    private boolean navigateBack() {
        if (page.equals("player")) { playback.leave(); return true; }
        if (page.startsWith("editor")) { editor.back(); return true; }
        if (page.equals("settingsDetail")) { AppSettings.show(this); return true; }
        if (!page.equals("library") || category != null || !search.isEmpty() || selecting) {
            category = null; search = ""; selecting = false; selected.clear(); showLibrary(); return true;
        }
        return false;
    }

    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (page.equals("player") && prefs.getBoolean("autoPip", false) && player != null && player.isPlaying()) playback.pip();
    }

    @Override public void onPictureInPictureModeChanged(boolean active, Configuration config) {
        super.onPictureInPictureModeChanged(active, config); playback.setPip(active);
        if (root != null) root.requestApplyInsets();
    }

    @Override protected void onPause() { super.onPause(); playback.remember(); if (editor != null) editor.pause(); }

    @Override protected void onDestroy() {
        playback.detach(); playback.release(); editor.release();
        if (player != null) player.removeListener(listener);
        unbindService(connection);
        handler.removeCallbacksAndMessages(null);
        artworkWorker.shutdownNow();
        worker.shutdown();
        super.onDestroy();
    }
}
