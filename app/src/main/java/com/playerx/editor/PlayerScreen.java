package com.playerx.editor;

import android.app.PictureInPictureParams;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Bitmap.CompressFormat;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.GradientDrawable.Orientation;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.PresetReverb;
import android.media.audiofx.Virtualizer;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore.Images.Media;
import android.util.Rational;
import android.view.Gravity;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
import androidx.media3.common.AuxEffectInfo;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.slider.Slider;
import com.google.common.collect.UnmodifiableIterator;
import java.io.IOException;
import java.io.OutputStream;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Collections;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;

@UnstableApi
final class PlayerScreen {
   private final MainActivity a;
   private final int white = -855058;
   private final int gray = -5394264;
   private TextureView surface;
   private FrameLayout viewport;
   private static final int VIDEO_GLASS = 0xb8101114;
   private static final int VIDEO_SOLID = 0xff202429;
   private static final int VIDEO_EDGE = 0x38ffffff;
   private static final int PLAYER_BLACK = 0xff090a0b;
   private LinearLayout header;
   private LinearLayout top;
   private LinearLayout bottom;
   private LinearLayout quick;
   private HorizontalScrollView strip;
   private View unlock;
   private boolean videoControlsShown;
   private View shade;
   private TextView play;
   private TextView elapsed;
   private TextView speedLabelView;
   private TextView total;
   private TextView captions;
   private TextView songTitle;
   private TextView songArtist;
   private TextView videoFeedback;
   private FrameLayout albumDisc;
   private FrameLayout modeButton;
   private FrameLayout favoriteButton;
   private FrameLayout toolsButton;
   private Slider progress;
   private long shownPosition = -1L;
   private long shownDuration = -1L;
   private int shownMode = -1;
   private boolean seeking;
   private boolean locked;
   private boolean controls = true;
   private boolean toolsExpanded;
   private boolean night;
   private boolean mirror;
   private boolean pip;
   private boolean hold;
   private int ratio;
   private int filter;
   private long markA = -1L;
   private long markB = -1L;
   private long lastSaved;
   private float previousSpeed = 1.0F;
   private float volume = 1.0F;
   private Runnable sleep;
   private Equalizer equalizer;
   private BassBoost bass;
   private Virtualizer virtualizer;
   private PresetReverb reverb;
   private int audioSession;
   private AlertDialog effectsDialog;
   private final Runnable hideVideoFeedback = () -> {
      if (this.videoFeedback != null) {
         this.videoFeedback.setVisibility(View.GONE);
      }

   };
   private final Player.Listener videoListener = new Player.Listener() {
      public void onVideoSizeChanged(VideoSize size) {
         PlayerScreen.this.fit();
      }

      public void onCues(CueGroup cues) {
         if (PlayerScreen.this.captions != null) {
            String text = (String)cues.cues.stream().filter((c) -> c.text != null).map((c) -> c.text.toString()).collect(Collectors.joining("\n"));
            PlayerScreen.this.captions.setText(text);
            PlayerScreen.this.captions.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
         }
      }
   };
   private final Runnable ticker = new Runnable() {
      public void run() {
         if (PlayerScreen.this.a.page.equals("player")) {
            PlayerScreen.this.update();
            PlayerScreen.this.a.handler.postDelayed(this, 250L);
         }
      }
   };
   private static final String[] MODE_NAMES = new String[]{"In order", "Repeat all", "Repeat one", "Shuffle all"};
   private static final String[] MODE_ICONS = new String[]{"order", "repeat", "repeatOne", "shuffle"};

   PlayerScreen(MainActivity a) {
      this.a = a;
   }

   void trackChanged() {
      MediaLibrary.Item item = this.a.current();
      if (item != null) {
         if (!item.video() && this.songTitle != null && this.albumDisc != null) {
            this.songTitle.setText(item.name());
            this.songArtist.setText(item.artist());
            this.updateFavoriteButton(this.a.isFavorite(item));
            this.viewport.removeView(this.albumDisc);
            this.addDisc(item);
            this.shownPosition = this.shownDuration = -1L;
            this.seeking = false;
            this.update();
         } else {
            this.show();
         }
      }
   }

   void show() {
        MediaLibrary.Item item = a.current();
        if (item == null) return;
        detach();
        shownMode = -1;
        shownPosition = shownDuration = -1;
        a.screen("player", true);
        applyOrientation(item.video());
        a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (item.video() && !a.prefs.getBoolean("status", true)) {
            a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }

        if (!item.video()) addAudioHeader();
        viewport = new FrameLayout(a);
        a.root.addView(viewport, new LinearLayout.LayoutParams(-1, 0, 1));
        if (item.video()) {
            addVideo();
            addVideoHeader(item);
        } else {
            addDisc(item);
        }

        bottom = a.ui.column();
        a.ui.pad(bottom, item.video() ? 11 : 9, item.video() ? 2 : 9);
        if (!item.video()) addMusicTitle(item);
        addTransport(item.video());
        a.ui.floatingSurface(bottom, playbackSurface(item.video()), VIDEO_EDGE, Ui.PANEL_RADIUS);
        FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        placement.setMargins(a.ui.dp(12), 0, a.ui.dp(12), a.ui.dp(10));
        if (item.video()) {
            viewport.addView(bottom, placement);
            bottom.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> updateCaptionPosition());
            viewport.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
                if (r - l != or - ol) sizeTransport(r - l);
            });
        } else {
            FrameLayout musicControls = new FrameLayout(a);
            musicControls.addView(bottom, placement);
            a.root.addView(musicControls, -1, -2);
            musicControls.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
                if (r - l != or - ol) sizeTransport(r - l);
            });
            viewport.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
                if (r - l != or - ol || b - t != ob - ot) sizeAlbum();
            });
            a.ui.enter(header, -5);
            a.ui.enter(bottom, 8);
        }
        visibility();
        ticker.run();
   }

   private int playbackSurface(boolean video) {
        return a.prefs.getBoolean(video ? "solidVideoControls" : "solidAudioControls", false) ? VIDEO_SOLID : VIDEO_GLASS;
   }

   private void addAudioHeader() {
        header = a.ui.row();
        LinearLayout titleGroup = a.ui.row();
        a.ui.floatingSurface(titleGroup, playbackSurface(false), VIDEO_EDGE, 24);
        titleGroup.addView(icon("back", "Back", this::leave));
        TextView title = a.ui.label("Now playing", 15, Ui.VIDEO_TEXT, true);
        a.ui.single(title);
        title.setPadding(0, 0, a.ui.dp(12), 0);
        a.ui.expand(titleGroup, title);
        header.addView(titleGroup, new LinearLayout.LayoutParams(0, -2, 1));
        a.ui.gap(header, 8);

        LinearLayout actions = a.ui.row();
        a.ui.floatingSurface(actions, playbackSurface(false), VIDEO_EDGE, 24);
        actions.addView(icon("mix", "Equalizer", this::equalizer));
        actions.addView(icon("more", "Playback options", this::options));
        header.addView(actions);

        LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-1, -2);
        placement.setMargins(a.ui.dp(12), a.ui.dp(8), a.ui.dp(12), 0);
        a.root.addView(header, placement);
   }

   private void addVideoHeader(MediaLibrary.Item item) {
        top = a.ui.column();
        header = a.ui.row();
        LinearLayout titleGroup = a.ui.row();
        a.ui.floatingSurface(titleGroup, playbackSurface(true), VIDEO_EDGE, 24);
        titleGroup.addView(icon("back", "Back", this::leave));
        TextView title = a.ui.label(item.name(), 14, Ui.VIDEO_TEXT, true);
        a.ui.single(title);
        title.setPadding(0, 0, a.ui.dp(12), 0);
        a.ui.expand(titleGroup, title);
        header.addView(titleGroup, new LinearLayout.LayoutParams(0, -2, 1));
        a.ui.gap(header, 8);

        LinearLayout actions = a.ui.row();
        a.ui.floatingSurface(actions, playbackSurface(true), VIDEO_EDGE, 24);
        toolsButton = a.ui.iconButton("expand", "Show video tools", Ui.VIDEO_TEXT, this::toggleTools);
        actions.addView(toolsButton);
        actions.addView(icon("subtitles", "Subtitles", this::subtitles));
        actions.addView(icon("more", "Playback options", this::options));
        header.addView(actions);
        top.addView(header, -1, -2);
        addVideoTools();

        FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        placement.setMargins(a.ui.dp(12), a.ui.dp(8), a.ui.dp(12), 0);
        viewport.addView(top, placement);
   }

   private void sizeTransport(int viewportWidth) {
        if (bottom == null) return;
        FrameLayout.LayoutParams placement = (FrameLayout.LayoutParams) bottom.getLayoutParams();
        int width = Math.max(0, Math.min(a.ui.dp(448), viewportWidth - placement.leftMargin - placement.rightMargin));
        if (placement.width == width) return;
        placement.width = width;
        bottom.setLayoutParams(placement);
   }

   private void addVideo() {
      this.surface = new TextureView(this.a);
      this.viewport.addView(this.surface, new FrameLayout.LayoutParams(-1, -1));
      this.a.player.setVideoTextureView(this.surface);
      this.a.player.addListener(this.videoListener);
      this.viewport.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
         if (r - l != or - ol || b - t != ob - ot) {
            this.fit();
         }

      });
      this.gestures();
      this.shade = new View(this.a);
      this.shade.setBackgroundColor(1711276032);
      this.viewport.addView(this.shade, new FrameLayout.LayoutParams(-1, -1));
      this.shade.setVisibility(this.night ? View.VISIBLE : View.GONE);
      this.captions = this.a.ui.label("", this.captionSize(), -855058, true);
      this.captions.setGravity(17);
      this.a.ui.pad(this.captions, 8, 5);
      this.a.ui.background(this.captions, -1342177280, 5.0F, false);
      FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2, 81);
      cp.setMargins(this.a.ui.dp(10.0F), 0, this.a.ui.dp(10.0F), this.a.ui.dp(11.0F));
      this.viewport.addView(this.captions, cp);
      this.videoListener.onCues(this.a.player.getCurrentCues());
      unlock = icon("lock", "Unlock controls", this::lock);
      a.ui.floatingSurface(unlock, playbackSurface(true), VIDEO_EDGE, 24);
      FrameLayout.LayoutParams lockPlacement = new FrameLayout.LayoutParams(a.ui.dp(48), a.ui.dp(48), Gravity.END | Gravity.BOTTOM);
      lockPlacement.setMargins(a.ui.dp(12), 0, a.ui.dp(12), a.ui.dp(10));
      viewport.addView(unlock, lockPlacement);
      this.videoFeedback = this.a.ui.centeredLabel("", 14, this.a.ui.accent, true);
      this.a.ui.pad(this.videoFeedback, 15, 10);
      this.a.ui.background(this.videoFeedback, -333438426, 20.0F, false);
      this.videoFeedback.setVisibility(View.GONE);
      this.viewport.addView(this.videoFeedback, new FrameLayout.LayoutParams(-2, -2, 17));
   }

   private int captionSize() {
      byte var10000;
      switch (this.a.prefs.getString("captionSize", "Medium")) {
         case "Small" -> var10000 = 15;
         case "Large" -> var10000 = 24;
         default -> var10000 = 18;
      }

      return var10000;
   }

   private void addDisc(MediaLibrary.Item item) {
        FrameLayout artworkArea = viewport;
        a.root.setBackgroundColor(PLAYER_BLACK);
        albumDisc = a.thumbnail(item, 24, bitmap -> {
            if (viewport == artworkArea) applyAlbumColor(bitmap);
        });
        a.ui.floatingSurface(albumDisc, VIDEO_SOLID, 0x26ffffff, 24);
        albumDisc.getChildAt(0).setLayoutParams(new FrameLayout.LayoutParams(a.ui.dp(64), a.ui.dp(64), Gravity.CENTER));
        viewport.addView(albumDisc, new FrameLayout.LayoutParams(0, 0, Gravity.CENTER));
        sizeAlbum();
   }

   private void sizeAlbum() {
        if (albumDisc == null || viewport == null) return;
        int size = Math.max(0, Math.min(a.ui.dp(328), Math.min(viewport.getWidth() - a.ui.dp(44), viewport.getHeight() - a.ui.dp(14))));
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) albumDisc.getLayoutParams();
        if (size == params.width) return;
        params.width = params.height = size;
        albumDisc.setLayoutParams(params);
   }

   private void applyAlbumColor(Bitmap bitmap) {
        if (bitmap.isRecycled() || bitmap.getConfig() == Bitmap.Config.HARDWARE) return;
        int red = 0, green = 0, blue = 0;
        for (int x = 1; x <= 3; x++) {
            for (int y = 1; y <= 3; y++) {
                int pixel = bitmap.getPixel((bitmap.getWidth() - 1) * x / 4, (bitmap.getHeight() - 1) * y / 4);
                red += Color.red(pixel);
                green += Color.green(pixel);
                blue += Color.blue(pixel);
            }
        }
        int tint = Color.rgb(11 + red / 42, 12 + green / 42, 14 + blue / 42);
        a.root.setBackground(new GradientDrawable(Orientation.TOP_BOTTOM, new int[]{tint, PLAYER_BLACK, tint}));
   }

   private void addMusicTitle(MediaLibrary.Item item) {
      LinearLayout row = this.a.ui.row();
      row.addView(this.icon("clock", "Sleep timer", this::timer));
      LinearLayout text = this.a.ui.column();
      text.setGravity(17);
      this.songTitle = this.a.ui.centeredLabel(item.name(), 23, Ui.VIDEO_TEXT, true);
      this.a.ui.single(this.songTitle);
      text.addView(this.songTitle);
      this.a.ui.gap(text, 6);
      this.songArtist = this.a.ui.centeredLabel(item.artist(), 14, -5394264, false);
      this.a.ui.single(this.songArtist);
      text.addView(this.songArtist);
      this.a.ui.expand(row, text);
      this.favoriteButton = this.a.ui.iconButton("heart", "Add to favorites", -855058, () -> {
         MediaLibrary.Item current = this.a.current();
         if (current != null) {
            this.updateFavoriteButton(this.a.toggleFavorite(current));
         }

      });
      this.updateFavoriteButton(this.a.isFavorite(item));
      row.addView(this.favoriteButton);
      this.bottom.addView(row);
      this.a.ui.gap(this.bottom, 3);
   }

   private void updateFavoriteButton(boolean favorite) {
      if (this.favoriteButton != null) {
         ((Ui.Icon)this.favoriteButton.getChildAt(0)).setAppearance(favorite ? "heartFilled" : "heart", favorite ? this.a.ui.accent : -855058);
         this.favoriteButton.setSelected(favorite);
         this.favoriteButton.setContentDescription(favorite ? "Remove from favorites" : "Add to favorites");
         ViewCompat.setStateDescription(this.favoriteButton, favorite ? "In favorites" : "Not in favorites");
      }
   }

   private void addTransport(boolean video) {
      LinearLayout seek = this.a.ui.row();
      this.elapsed = this.a.ui.label("00:00", 12, video ? -855058 : -5394264, true);
      this.total = this.a.ui.label("00:00", 12, video ? -855058 : -5394264, true);
      this.progress = new Slider(this.a);
      this.progress.setContentDescription("Playback position");
      this.progress.setValueTo(1000.0F);
      this.progress.setLabelBehavior(com.google.android.material.slider.LabelFormatter.LABEL_GONE);
      ColorStateList accent = ColorStateList.valueOf(this.a.ui.accent);
      this.progress.setTrackActiveTintList(accent);
      this.progress.setTrackInactiveTintList(ColorStateList.valueOf(video ? 0x99ededed : 0xff4c504d));
      this.progress.setThumbTintList(accent);
      if (video) {
         this.progress.setTrackHeight(this.a.ui.dp(4.0F));
         this.progress.setThumbWidth(this.a.ui.dp(4.0F));
         this.progress.setThumbHeight(this.a.ui.dp(16.0F));
      }

      this.progress.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
         public void onStartTrackingTouch(Slider slider) {
            PlayerScreen.this.seeking = true;
         }

         public void onStopTrackingTouch(Slider slider) {
            if (PlayerScreen.this.a.player.getDuration() > 0L) {
               PlayerScreen.this.a.player.seekTo((long)((float)PlayerScreen.this.a.player.getDuration() * slider.getValue() / 1000.0F));
            }

            PlayerScreen.this.seeking = false;
            PlayerScreen.this.shownPosition = -1L;
         }
      });
      this.progress.addOnChangeListener((Slider.OnChangeListener)(slider, value, user) -> {
         if (user && this.a.player.getDuration() > 0L) {
            long position = (long)((float)this.a.player.getDuration() * value / 1000.0F);
            this.elapsed.setText(MainActivity.time(position));
            if (!this.seeking) {
               this.a.player.seekTo(position);
            }

         }
      });
      seek.addView(this.elapsed);
      this.a.ui.expand(seek, this.progress);
      seek.addView(this.total);
      this.bottom.addView(seek);
      LinearLayout controls = this.a.ui.row();
      controls.setGravity(17);
      if (video) {
         controls.addView(this.icon("lock", "Lock controls", this::lock));
      } else {
         this.modeButton = this.a.ui.iconButton("order", "Playback mode", -5394264, this::cycleRepeat);
         controls.addView(this.modeButton);
         this.updateModeButton();
      }

      this.a.ui.gap(controls, video ? 1 : 3);
      controls.addView(this.icon("previous", "Previous", () -> {
         this.remember();
         this.a.player.seekToPrevious();
      }));
      this.a.ui.gap(controls, video ? 1 : 3);
      Ui var10001 = this.a.ui;
      MainActivity var10004 = this.a;
      Objects.requireNonNull(var10004);
      this.play = var10001.action("\u25b6", true, var10004::togglePlay);
      this.play.setTextSize(video ? 20.0F : 25.0F);
      this.play.setPadding(0, 0, 0, 0);
      this.play.setContentDescription("Play");
      int playSize = this.a.ui.dp(video ? 48.0F : 56.0F);
      controls.addView(this.play, playSize, playSize);
      this.a.ui.gap(controls, video ? 1 : 3);
      controls.addView(this.icon("next", "Next", () -> {
         this.remember();
         this.a.player.seekToNext();
      }));
      this.a.ui.gap(controls, video ? 1 : 3);
      controls.addView(video ? this.icon("screen", "Aspect ratio", this::aspect) : this.icon("playlist", "Playing queue", this::queue));
      this.bottom.addView(controls, -1, this.a.ui.dp(video ? 50.0F : 60.0F));
      if (!video) {
         LinearLayout row = this.a.ui.row();
         row.setGravity(17);
         row.addView(audioPill("−" + interval() / 1000L + "s", () -> seek(-interval())));
         this.a.ui.gap(row, 9);
         speedLabelView = audioPill(speedLabel(), this::speed);
         speedLabelView.setContentDescription("Playback speed " + speedLabel());
         row.addView(speedLabelView);
         this.a.ui.gap(row, 9);
         row.addView(audioPill("+" + interval() / 1000L + "s", () -> seek(interval())));
         this.bottom.addView(row);
      }

   }

   private TextView audioPill(String text, Runnable click) {
        TextView button = a.ui.centeredLabel(text, 14, Ui.VIDEO_TEXT, true);
        a.ui.background(button, 0x28f2f3ee, 24, true);
        button.setMinimumHeight(a.ui.dp(48));
        button.setMinimumWidth(a.ui.dp(54));
        a.ui.pad(button, 12, 0);
        button.setOnClickListener(view -> click.run());
        return button;
   }

   private View icon(String icon, String label, Runnable action) {
      return this.a.ui.iconButton(icon, label, -855058, action);
   }

   private void addVideoTools() {
      this.strip = new HorizontalScrollView(this.a);
      this.strip.setHorizontalScrollBarEnabled(false);
      this.quick = this.a.ui.row();
      this.a.ui.pad(this.quick, 10, 4);
      this.quick("Rotate", "screen", this::rotate);
      this.quick("Queue", "playlist", this::queue);
      if (a.prefs.getBoolean("screenshot", true)) this.quick("Save frame", "camera", this::screenshot);
      this.quick("Mute", "volume", this::mute);
      this.quick("Background", "music", this::background);
      speedLabelView = quick(speedLabel(), "speed", this::speed);
      this.quick("Night", "clock", this::night);
      this.quick("A\u2013B repeat", "convert", this::loop);
      this.quick("Pop-up", "screen", this::pip);
      this.quick("Equalizer", "mix", this::equalizer);
      this.quick("Mirror", "convert", () -> {
         this.mirror = !this.mirror;
         this.fit();
      });
      this.strip.addView(this.quick);
      a.ui.floatingSurface(strip, playbackSurface(true), VIDEO_EDGE, Ui.PANEL_RADIUS);
      LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-1, -2);
      placement.topMargin = a.ui.dp(6);
      top.addView(strip, placement);
   }

   private void toggleTools() {
      this.toolsExpanded = !this.toolsExpanded;
      this.visibility();
   }

   private TextView quick(String title, String icon, Runnable action) {
      LinearLayout button = this.a.ui.column();
      button.setGravity(17);
      this.a.ui.background(button, 0x219ca3a1, 12, true);
      button.addView(this.a.ui.icon(icon, -855058), this.a.ui.dp(19.0F), this.a.ui.dp(19.0F));
      this.a.ui.gap(button, 5);
      TextView label = a.ui.centeredLabel(title, 12, Ui.VIDEO_TEXT, true);
      button.addView(label);
      button.setOnClickListener((v) -> action.run());
      this.quick.addView(button, this.a.ui.dp(70.0F), this.a.ui.dp(51.0F));
      this.a.ui.gap(this.quick, 6);
      return label;
   }

   void reset(boolean video) {
      this.locked = false;
      this.controls = true;
      this.hold = false;
      this.filter = 0;
      this.clearLoop();
      if (!this.a.prefs.getBoolean("rememberRatio", false)) {
         this.ratio = 0;
      } else {
         this.ratio = this.a.prefs.getInt("ratio", 0);
      }

      this.a.player.setPlaybackSpeed(this.a.prefs.getBoolean("rememberSpeed", false) ? this.a.prefs.getFloat("speed", 1.0F) : 1.0F);
      this.a.player.setPauseAtEndOfMediaItems(video && !this.a.prefs.getBoolean("autoplay", true));
      if (video && this.a.prefs.getBoolean("rememberBrightness", true) && this.a.prefs.contains("brightness")) {
         this.brightness(this.a.prefs.getFloat("brightness", 0.5F));
      }

      this.applyLanguages();
   }

   void clearLoop() {
      this.markA = this.markB = -1L;
   }

   void applyLanguages() {
      if (this.a.player != null) {
         String audio = this.a.prefs.getString("audioLanguage", "Device default");
         String text = this.a.prefs.getString("subtitleLanguage", "Device default");
         this.a.player.setTrackSelectionParameters(this.a.player.getTrackSelectionParameters().buildUpon().setPreferredAudioLanguage(audio.equals("Device default") ? null : audio).setPreferredTextLanguage(text.equals("Device default") ? null : text).setTrackTypeDisabled(3, !this.a.prefs.getBoolean("subtitles", true)).build());
      }
   }

   void update() {
      if (this.a.player != null && this.play != null && this.progress != null) {
         long now = this.a.player.getCurrentPosition();
         long end = Math.max(0L, this.a.player.getDuration());
         if (this.markA >= 0L && this.markB > this.markA && now >= this.markB) {
            this.a.player.seekTo(this.markA);
         }

         if (!this.seeking) {
            if (this.shownPosition != now / 1000L) {
               this.shownPosition = now / 1000L;
               this.elapsed.setText(MainActivity.time(now));
            }

            if (this.shownDuration != end / 1000L) {
               this.shownDuration = end / 1000L;
               this.total.setText(MainActivity.time(end));
            }

            this.progress.setValue(end > 0L ? Math.max(0.0F, (float)Math.min(now, end) * 1000.0F / (float)end) : 0.0F);
         }

         boolean playing = this.a.player.getPlayWhenReady() && this.a.player.getPlaybackState() != Player.STATE_ENDED;
         String glyph = playing ? "\u2161" : "\u25b6";
         if (!glyph.contentEquals(this.play.getText())) {
            this.play.setText(glyph);
            this.play.setContentDescription(playing ? "Pause" : "Play");
         }

         this.updateModeButton();
         if (SystemClock.elapsedRealtime() - this.lastSaved > 5000L) {
            this.remember();
         }

      }
   }

   void remember() {
      this.lastSaved = SystemClock.elapsedRealtime();
      MediaLibrary.Item item = this.a.current();
      if (item != null && this.a.prefs.getBoolean("history", true)) {
         long pos = this.a.player.getCurrentPosition();
         if (pos > 0L) {
            this.a.prefs.edit().putLong("position:" + item.uri(), pos).putLong("played:" + item.uri(), System.currentTimeMillis()).apply();
         }

      }
   }

   void leave() {
      if (this.locked) {
         this.a.toast("Unlock controls to go back");
      } else {
         this.remember();
         if (this.a.current() != null && this.a.current().video() && !this.a.prefs.getBoolean("background", false)) {
            this.a.player.pause();
         }

         WindowManager.LayoutParams attrs = this.a.getWindow().getAttributes();
         attrs.screenBrightness = -1.0F;
         this.a.getWindow().setAttributes(attrs);
         a.returnFromPlayer();
      }
   }

   void detach() {
      this.a.handler.removeCallbacks(this.ticker);
      this.a.handler.removeCallbacks(this.hideVideoFeedback);
      if (this.a.player != null) {
         if (this.hold) {
            this.a.player.setPlaybackSpeed(this.previousSpeed);
         }

         if (this.surface != null) {
            this.a.player.clearVideoTextureView(this.surface);
         }

         this.a.player.removeListener(this.videoListener);
      }

      this.surface = null;
      this.viewport = null;
      this.captions = null;
      this.play = null;
      speedLabelView = null;
      this.progress = null;
      this.albumDisc = this.modeButton = this.favoriteButton = this.toolsButton = null;
      this.songTitle = this.songArtist = this.videoFeedback = null;
      this.header = this.top = this.bottom = this.quick = null;
      this.strip = null;
      this.unlock = this.shade = null;
      videoControlsShown = false;
      this.toolsExpanded = false;
      this.seeking = this.hold = false;
      this.a.getWindow().clearFlags(1152);
   }

   private void visibility() {
      if (this.header != null) {
         int state = !pip && (top == null || controls && !locked) ? View.VISIBLE : View.GONE;
         (this.top == null ? this.header : this.top).setVisibility(state);
         this.bottom.setVisibility(state);
         this.updateCaptionPosition();
         if (this.strip != null) {
            this.strip.setVisibility(this.toolsExpanded ? state : View.GONE);
         }

         if (this.toolsButton != null) {
            ((Ui.Icon)this.toolsButton.getChildAt(0)).setAppearance(this.toolsExpanded ? "collapse" : "expand", this.toolsExpanded ? this.a.ui.accent : -855058);
            this.toolsButton.setContentDescription(this.toolsExpanded ? "Hide video tools" : "Show video tools");
         }

         if (this.unlock != null) {
            this.unlock.setVisibility(this.locked && !this.pip ? View.VISIBLE : View.GONE);
         }

         if (top != null) {
            if (state == View.VISIBLE && !videoControlsShown) {
               a.ui.enter(top, -5);
               a.ui.enter(bottom, 8);
            } else if (state != View.VISIBLE) {
               top.animate().cancel();
               bottom.animate().cancel();
               top.setTranslationY(0f);
               bottom.setTranslationY(0f);
               top.setAlpha(1f);
               bottom.setAlpha(1f);
            }
            videoControlsShown = state == View.VISIBLE;
         }
      }
   }

   private void updateCaptionPosition() {
      if (this.captions != null) {
         this.captions.setTranslationY(this.bottom.getVisibility() == View.VISIBLE ? -(bottom.getHeight() + a.ui.dp(10)) : 0.0F);
      }

   }

   private void lock() {
      this.locked = !this.locked;
      this.controls = true;
      this.toolsExpanded = false;
      this.visibility();
      this.showVideoFeedback(this.locked ? "Controls locked" : "Controls unlocked", 1);
      this.dismissVideoFeedbackSoon();
   }

   private void showVideoFeedback(String message, int horizontalGravity) {
      if (this.videoFeedback != null && !this.pip) {
         this.a.handler.removeCallbacks(this.hideVideoFeedback);
         FrameLayout.LayoutParams position = (FrameLayout.LayoutParams)this.videoFeedback.getLayoutParams();
         int gravity = horizontalGravity | 16;
         if (position.gravity != gravity) {
            position.gravity = gravity;
            position.setMargins(this.a.ui.dp(16.0F), 0, this.a.ui.dp(16.0F), 0);
            this.videoFeedback.setLayoutParams(position);
         }

         if (!message.contentEquals(this.videoFeedback.getText())) {
            this.videoFeedback.setText(message);
         }

         this.videoFeedback.setVisibility(View.VISIBLE);
      }
   }

   private void dismissVideoFeedbackSoon() {
      this.a.handler.removeCallbacks(this.hideVideoFeedback);
      this.a.handler.postDelayed(this.hideVideoFeedback, 1100L);
   }

   void pip() {
      if (this.a.current() != null && this.a.current().video() && this.a.getPackageManager().hasSystemFeature("android.software.picture_in_picture")) {
         if (!this.a.page.equals("player")) {
            this.show();
         }

         try {
            VideoSize size = this.a.player.getVideoSize();
            float aspect = size.height == 0 ? 1.77F : (float)size.width / (float)size.height;
            this.a.enterPictureInPictureMode((new PictureInPictureParams.Builder()).setAspectRatio(new Rational(Math.round(Math.max(0.43F, Math.min(2.34F, aspect)) * 100.0F), 100)).build());
         } catch (IllegalArgumentException | IllegalStateException var3) {
            this.a.toast("Couldn't open picture-in-picture");
         }

      } else {
         this.a.toast("Picture-in-picture is unavailable");
      }
   }

   void setPip(boolean active) {
      this.pip = active;
      if (active) {
         this.toolsExpanded = false;
         this.hideVideoFeedback.run();
      }

      this.visibility();
      this.fit();
   }

   private void fit() {
      if (this.surface != null && this.viewport != null && this.a.player != null) {
         int w = this.viewport.getWidth();
         int h = this.viewport.getHeight();
         if (w != 0 && h != 0) {
            VideoSize size = this.a.player.getVideoSize();
            float frame = (float)w / (float)h;
            float source = size.height == 0 ? frame : (float)size.width * size.pixelWidthHeightRatio / (float)size.height;
            float target = this.ratio == 3 ? 1.7777778F : (this.ratio == 4 ? 1.3333334F : source);
            float x = Math.min(1.0F, target / frame);
            float y = Math.min(1.0F, frame / target);
            if (this.ratio == 1) {
               float zoom = Math.min(x, y);
               x /= zoom;
               y /= zoom;
            }

            if (this.ratio == 2) {
               x = 1.0F;
               y = 1.0F;
            }

            Matrix matrix = new Matrix();
            matrix.setScale(this.mirror ? -x : x, y, (float)w / 2.0F, (float)h / 2.0F);
            this.surface.setTransform(matrix);
            ColorMatrix colors = new ColorMatrix();
            if (this.filter == 1) {
               colors.setSaturation(0.0F);
            }

            if (this.filter == 2) {
               colors.setScale(1.08F, 1.0F, 0.83F, 1.0F);
            }

            if (this.filter == 3) {
               colors.setSaturation(1.4F);
            }

            Paint paint = new Paint();
            paint.setColorFilter(new ColorMatrixColorFilter(colors));
            this.surface.setLayerType(View.LAYER_TYPE_HARDWARE, paint);
         }
      }
   }

   private void aspect() {
        String[] choices = {"Fit", "Fill / crop", "Stretch", "16:9", "4:3"};
        a.choosePlayback("Aspect ratio", choices, ratio, choice -> {
            ratio = choice;
            a.prefs.edit().putInt("ratio", ratio).apply();
            fit();
        });
   }

   private void rotate() {
        String[] choices = {"Auto rotate", "Landscape", "Portrait"};
        int selected = Arrays.asList(choices).indexOf(a.prefs.getString("orientation", choices[0]));
        a.choosePlayback("Screen orientation", choices, Math.max(0, selected), choice -> {
            a.prefs.edit().putString("orientation", choices[choice]).apply();
            applyOrientation(true);
        });
   }

   private void applyOrientation(boolean video) {
        int orientation = video ? switch (a.prefs.getString("orientation", "Auto rotate")) {
            case "Portrait" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
            case "Landscape" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
            default -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR;
        } : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
        if (a.getRequestedOrientation() != orientation) a.setRequestedOrientation(orientation);
   }

   private void gestures() {
      final TextureView video = this.surface;
      GestureDetector detector = new GestureDetector(this.a, new GestureDetector.SimpleOnGestureListener() {
         float startVolume;
         float startBrightness;
         long startPosition;
         Swipe swipe;

         private boolean canHandleGesture() {
            return PlayerScreen.this.surface == video && PlayerScreen.this.a.player != null && !PlayerScreen.this.locked && !PlayerScreen.this.pip;
         }

         public boolean onDown(MotionEvent e) {
            if (!this.canHandleGesture()) {
               return false;
            } else {
               this.swipe = null;
               this.startVolume = PlayerScreen.this.a.player.getVolume();
               this.startBrightness = PlayerScreen.this.a.getWindow().getAttributes().screenBrightness;
               if (this.startBrightness < 0.0F) {
                  this.startBrightness = 0.5F;
               }

               this.startPosition = PlayerScreen.this.a.player.getCurrentPosition();
               return true;
            }
         }

         public boolean onSingleTapConfirmed(MotionEvent e) {
            if (!this.canHandleGesture()) {
               return false;
            } else {
               PlayerScreen.this.controls = !PlayerScreen.this.controls;
               if (!PlayerScreen.this.controls) {
                  PlayerScreen.this.toolsExpanded = false;
               }

               PlayerScreen.this.visibility();
               return true;
            }
         }

         public boolean onDoubleTap(MotionEvent e) {
            if (this.canHandleGesture() && video.getWidth() != 0) {
               float position = e.getX() / (float)video.getWidth();
               if (position >= 0.33333334F && position <= 0.6666667F) {
                  PlayerScreen.this.a.togglePlay();
                  PlayerScreen.this.showVideoFeedback(PlayerScreen.this.a.player.getPlayWhenReady() ? "Playing" : "Paused", 1);
                  PlayerScreen.this.dismissVideoFeedbackSoon();
               } else if (PlayerScreen.this.a.prefs.getBoolean("doubleTap", true)) {
                  PlayerScreen.this.seek(position < 0.33333334F ? -PlayerScreen.this.interval() : PlayerScreen.this.interval());
               }

               return true;
            } else {
               return false;
            }
         }

         public void onLongPress(MotionEvent e) {
            if (this.canHandleGesture() && PlayerScreen.this.a.prefs.getBoolean("longPress", true)) {
               PlayerScreen.this.hold = true;
               PlayerScreen.this.previousSpeed = PlayerScreen.this.a.player.getPlaybackParameters().speed;
               PlayerScreen.this.a.player.setPlaybackSpeed(PlayerScreen.this.a.prefs.getFloat("longSpeed", 2.0F));
               if (PlayerScreen.this.a.prefs.getBoolean("vibration", true)) {
                  video.performHapticFeedback(0);
               }

            }
         }

         public boolean onScroll(MotionEvent start, MotionEvent end, float dx, float dy) {
            if (this.canHandleGesture() && !PlayerScreen.this.hold && PlayerScreen.this.a.prefs.getBoolean("gestures", true) && start != null) {
               int width = video.getWidth();
               int height = video.getHeight();
               if (width != 0 && height != 0) {
                  float x = end.getX() - start.getX();
                  float y = start.getY() - end.getY();
                  if (this.swipe == null) {
                     if (Math.abs(x) > Math.abs(y)) {
                        this.swipe = PlayerScreen.Swipe.SEEK;
                     } else {
                        this.swipe = start.getX() < (float)width / 2.0F ? PlayerScreen.Swipe.BRIGHTNESS : PlayerScreen.Swipe.VOLUME;
                     }
                  }

                  switch (this.swipe) {
                     case SEEK -> {
                        long duration = a.player.getDuration();
                        long target = this.startPosition + (long) (x / width * 60000);
                        if (duration > 0) a.player.seekTo(Math.max(0, Math.min(duration, target)));
                     }
                     case BRIGHTNESS -> {
                        float level = brightness(this.startBrightness + y / height);
                        showVideoFeedback("Brightness " + Math.round(level * 100) + "%", 3);
                     }
                     case VOLUME -> {
                        float level = Math.max(0, Math.min(1, this.startVolume + y / height));
                        a.player.setVolume(level);
                        showVideoFeedback("Volume " + Math.round(level * 100) + "%", 5);
                     }
                  }

                  return true;
               } else {
                  return false;
               }
            } else {
               return false;
            }
         }
      });
      video.setOnTouchListener((v, e) -> {
         if (this.surface == video && this.a.player != null) {
            detector.onTouchEvent(e);
            if (e.getActionMasked() == 1 || e.getActionMasked() == 3) {
               if (this.hold) {
                  this.hold = false;
                  this.a.player.setPlaybackSpeed(this.previousSpeed);
               }

               if (this.videoFeedback != null && this.videoFeedback.isShown()) {
                  this.dismissVideoFeedbackSoon();
               }
            }

            return true;
         } else {
            return false;
         }
      });
   }

   private long interval() {
      return 1000L * (long)this.a.prefs.getInt("interval", 10);
   }

   private void seek(long delta) {
      if (this.a.player.getDuration() > 0L) {
         this.a.player.seekTo(Math.max(0L, Math.min(this.a.player.getDuration(), this.a.player.getCurrentPosition() + delta)));
      }

   }

   private String speedLabel() {
      return (new DecimalFormat("0.##")).format((double)this.a.player.getPlaybackParameters().speed) + "\u00d7";
   }

   private void speed() {
        String[] choices = {"0.25×", "0.5×", "0.75×", "1×", "1.25×", "1.5×", "1.75×", "2×", "3×", "4×"};
        int selected = Arrays.asList(choices).indexOf(speedLabel());
        a.choosePlayback("Playback speed", choices, selected, choice -> {
            float speed = Float.parseFloat(choices[choice].replace("×", ""));
            a.player.setPlaybackSpeed(speed);
            a.prefs.edit().putFloat("speed", speed).apply();
            if (speedLabelView != null) {
                speedLabelView.setText(speedLabel());
                if (songTitle != null) speedLabelView.setContentDescription("Playback speed " + speedLabel());
            }
        });
   }

   private void mute() {
      if (this.a.player.getVolume() == 0.0F) {
         this.a.player.setVolume(this.volume);
      } else {
         this.volume = this.a.player.getVolume();
         this.a.player.setVolume(0.0F);
      }

   }

   private void background() {
      this.a.prefs.edit().putBoolean("background", true).apply();
      this.leave();
   }

   private void night() {
      this.night = !this.night;
      if (this.shade != null) {
         this.shade.setVisibility(this.night ? View.VISIBLE : View.GONE);
      }

   }

   private float brightness(float value) {
      float level = Math.max(0.02F, Math.min(1.0F, value));
      WindowManager.LayoutParams params = this.a.getWindow().getAttributes();
      if (params.screenBrightness == level) {
         return level;
      } else {
         params.screenBrightness = level;
         this.a.getWindow().setAttributes(params);
         if (this.a.prefs.getBoolean("rememberBrightness", true)) {
            this.a.prefs.edit().putFloat("brightness", level).apply();
         }

         return level;
      }
   }

   void queue() {
      if (this.a.player != null && this.a.player.getMediaItemCount() != 0) {
         RecyclerView list = this.a.ui.recycler();
         this.a.ui.pad(list, 14, 4);
         LinearLayout box = this.a.ui.column();
         int count = this.a.player.getMediaItemCount();
         int maxHeight = Math.min(this.a.ui.dp(320.0F), this.a.getResources().getDisplayMetrics().heightPixels / 2);
         box.addView(list, -1, Math.min(maxHeight, this.a.ui.dp((float)(Math.min(count, 7) * 48 + 8))));
         AlertDialog dialog = this.a.dialog().setTitle("Playing queue").setView(box).setNegativeButton("Done", (DialogInterface.OnClickListener)null).setNeutralButton(this.a.player.getShuffleModeEnabled() ? "Shuffle off" : "Shuffle all", (DialogInterface.OnClickListener)null).create();
         this.a.ui.bindRows(list, (View)null, count, (index) -> {
            LinearLayout row = this.a.ui.row();
            if (this.a.player != null && index < this.a.player.getMediaItemCount()) {
               MediaItem media = this.a.player.getMediaItemAt(index);
               TextView name = this.a.ui.label(index + 1 + "   " + media.mediaMetadata.title, 14, index == this.a.player.getCurrentMediaItemIndex() ? this.a.ui.accent : this.a.ui.text, true);
               name.setMinHeight(this.a.ui.dp(44.0F));
               name.setGravity(16);
               this.a.ui.single(name);
               name.setOnClickListener((v) -> {
                  if (!media.equals(this.a.player.getMediaItemAt(index))) {
                     dialog.dismiss();
                     this.queue();
                  } else {
                     this.remember();
                     this.a.player.seekToDefaultPosition(index);
                     this.a.player.play();
                     dialog.dismiss();
                     if (!this.a.page.equals("player")) {
                        this.show();
                     }

                  }
               });
               name.setOnLongClickListener((v) -> {
                  dialog.dismiss();
                  this.a.choose("Move in queue", new String[]{"Move up", "Move down", "Move to top"}, (action) -> {
                     int target = action.equals("Move to top") ? 0 : index + (action.equals("Move up") ? -1 : 1);
                     if (target >= 0 && target < this.a.player.getMediaItemCount()) {
                        this.a.player.moveMediaItem(index, target);
                     }

                     this.queue();
                  });
                  return true;
               });
               this.a.ui.expand(row, name);
               row.addView(this.a.ui.iconButton("close", "Remove from queue", this.a.ui.muted, () -> {
                  this.a.player.removeMediaItem(index);
                  dialog.dismiss();
                  if (this.a.player.getMediaItemCount() > 0) {
                     this.queue();
                  } else {
                     this.a.showLibrary();
                  }

               }));
               return row;
            } else {
               return row;
            }
         });
         list.scrollToPosition(this.a.player.getCurrentMediaItemIndex());
         dialog.show();
         Button shuffle = dialog.getButton(-3);
         shuffle.setOnClickListener((v) -> {
            this.setPlaybackMode(this.a.player.getShuffleModeEnabled() ? 0 : 3);
            shuffle.setText(this.a.player.getShuffleModeEnabled() ? "Shuffle off" : "Shuffle all");
         });
      } else {
         this.a.toast("The queue is empty");
      }
   }

   private int playbackMode() {
      if (this.a.player.getShuffleModeEnabled()) {
         return 3;
      } else {
         byte var10000;
         switch (this.a.player.getRepeatMode()) {
            case 1 -> var10000 = 2;
            case 2 -> var10000 = 1;
            default -> var10000 = 0;
         }

         return var10000;
      }
   }

   private void setPlaybackMode(int mode) {
        a.player.setShuffleModeEnabled(mode == 3);
        int repeatMode = switch (mode) {
            case 1, 3 -> Player.REPEAT_MODE_ALL;
            case 2 -> Player.REPEAT_MODE_ONE;
            default -> Player.REPEAT_MODE_OFF;
        };
        a.player.setRepeatMode(repeatMode);
        updateModeButton();
   }

   private void cycleRepeat() {
      if (this.a.player != null) {
         this.setPlaybackMode((this.playbackMode() + 1) % MODE_NAMES.length);
      }

   }

   private void updateModeButton() {
      if (this.modeButton != null && this.a.player != null) {
         int mode = this.playbackMode();
         if (mode != this.shownMode) {
            this.shownMode = mode;
            ((Ui.Icon)this.modeButton.getChildAt(0)).setAppearance(MODE_ICONS[mode], mode == 0 ? -5394264 : this.a.ui.accent);
            ViewCompat.setStateDescription(this.modeButton, MODE_NAMES[mode]);
            this.modeButton.setTooltipText(MODE_NAMES[mode]);
         }
      }
   }

   private void repeat() {
      this.a.choose("Repeat mode", MODE_NAMES, (mode) -> this.setPlaybackMode(Arrays.asList(MODE_NAMES).indexOf(mode)));
   }

   private void loop() {
      this.a.choose("A\u2013B repeat", new String[]{"Set start A", "Set end B", "Clear loop"}, (choice) -> {
         long pos = this.a.player.getCurrentPosition();
         if (choice.equals("Set start A")) {
            this.markA = pos;
            this.markB = -1L;
            this.a.toast("Start set at " + MainActivity.time(pos));
         } else if (choice.equals("Set end B")) {
            if (this.markA >= 0L && pos > this.markA) {
               this.markB = pos;
               this.a.player.seekTo(this.markA);
            } else {
               this.a.toast("Set A before B");
            }
         } else {
            this.clearLoop();
         }

      });
   }

   private void timer() {
      this.a.choose("Sleep timer", new String[]{"Off", "5 min", "15 min", "30 min", "45 min", "60 min", "90 min"}, (value) -> {
         if (this.sleep != null) {
            this.a.handler.removeCallbacks(this.sleep);
         }

         if (value.equals("Off")) {
            this.sleep = null;
         } else {
            this.sleep = () -> {
               if (this.a.player != null) {
                  this.a.player.pause();
               }

            };
            this.a.handler.postDelayed(this.sleep, Long.parseLong(value.split(" ")[0]) * 60000L);
            this.a.toast("Pausing in " + value);
         }
      });
   }

   private void bookmark() {
      String key = "bookmarks:" + this.a.current().uri();
      List<Long> marks = (List)this.a.prefs.getStringSet(key, Collections.emptySet()).stream().map(Long::parseLong).sorted().collect(Collectors.toList());
      List<String> labels = new ArrayList(Arrays.asList("Save current position"));

      for(long mark : marks) {
         labels.add(MainActivity.time(mark));
      }

      this.a.dialog().setTitle("Bookmarks").setItems((CharSequence[])labels.toArray(new String[0]), (d, i) -> {
         if (i == 0) {
            Set<String> result = new HashSet(this.a.prefs.getStringSet(key, Collections.emptySet()));
            result.add(Long.toString(this.a.player.getCurrentPosition()));
            this.a.prefs.edit().putStringSet(key, result).apply();
            this.a.toast("Bookmark saved");
         } else {
            this.a.player.seekTo((Long)marks.get(i - 1));
         }

      }).setNegativeButton("Cancel", (DialogInterface.OnClickListener)null).show();
   }

   private void subtitles() {
      this.a.choose("Subtitles", new String[]{"Subtitle tracks", "Open SRT / VTT / ASS", "Subtitle off", "Caption size"}, (value) -> {
         switch (value) {
            case "Subtitle tracks":
               this.tracks(3);
               break;
            case "Open SRT / VTT / ASS":
               this.a.picked = this::attachSubtitle;
               this.a.startActivityForResult((new Intent("android.intent.action.OPEN_DOCUMENT")).addCategory("android.intent.category.OPENABLE").setType("*/*"), 31);
               break;
            case "Subtitle off":
               this.a.player.setTrackSelectionParameters(this.a.player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(3, true).build());
               break;
            case "Caption size":
               this.a.choose("Caption size", new String[]{"Small", "Medium", "Large"}, (size) -> {
                  this.a.prefs.edit().putString("captionSize", size).apply();
                  if (this.captions != null) {
                     this.captions.setTextSize((float)this.captionSize());
                  }

               });
         }

      });
   }

   private void attachSubtitle(List<Uri> uris) {
      Uri uri = (Uri)uris.get(0);
      String name = uri.toString().toLowerCase(Locale.ROOT);

      try {
         Cursor row = this.a.getContentResolver().query(uri, new String[]{"_display_name"}, (String)null, (String[])null, (String)null);

         try {
            if (row != null && row.moveToFirst() && row.getString(0) != null) {
               name = row.getString(0).toLowerCase(Locale.ROOT);
            }
         } catch (Throwable var10) {
            if (row != null) {
               try {
                  row.close();
               } catch (Throwable var9) {
                  var10.addSuppressed(var9);
               }
            }

            throw var10;
         }

         if (row != null) {
            row.close();
         }
      } catch (RuntimeException var11) {
      }

      String mime = name.endsWith(".vtt") ? "text/vtt" : (!name.endsWith(".ass") && !name.endsWith(".ssa") ? "application/x-subrip" : "text/x-ssa");
      int index = this.a.player.getCurrentMediaItemIndex();
      long pos = this.a.player.getCurrentPosition();
      MediaItem item = this.a.player.getCurrentMediaItem();
      if (item != null) {
         this.a.player.replaceMediaItem(index, item.buildUpon().setSubtitleConfigurations(Arrays.asList((new MediaItem.SubtitleConfiguration.Builder(uri)).setMimeType(mime).setSelectionFlags(androidx.media3.common.C.SELECTION_FLAG_DEFAULT).build())).build());
         this.a.player.setTrackSelectionParameters(this.a.player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(3).setTrackTypeDisabled(3, false).build());
         this.a.player.seekTo(index, pos);
         this.a.player.prepare();
      }
   }

   private void tracks(int type) {
      record Track(TrackGroup group, int index, String name) {
      }

      List<Track> tracks = new ArrayList();
      UnmodifiableIterator var3 = this.a.player.getCurrentTracks().getGroups().iterator();

      while(var3.hasNext()) {
         Tracks.Group group = (Tracks.Group)var3.next();
         if (group.getType() == type) {
            for(int i = 0; i < group.length; ++i) {
               if (group.isTrackSupported(i)) {
                  Format format = group.getTrackFormat(i);
                  String name = MediaLibrary.value(format.label, MediaLibrary.value(format.language, "Track " + (tracks.size() + 1)));
                  tracks.add(new Track(group.getMediaTrackGroup(), i, (group.isTrackSelected(i) ? "\u2713  " : "") + name));
               }
            }
         }
      }

      if (tracks.isEmpty()) {
         this.a.toast("No tracks available");
      } else {
         String[] names = (String[])tracks.stream().map(Track::name).toArray((x$0) -> new String[x$0]);
         this.a.dialog().setTitle(type == 1 ? "Audio track" : "Subtitle tracks").setItems(names, (d, ix) -> {
            Track track = (Track)tracks.get(ix);
            this.a.player.setTrackSelectionParameters(this.a.player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(type, false).setOverrideForType(new TrackSelectionOverride(track.group(), track.index())).build());
         }).setNegativeButton("Cancel", (DialogInterface.OnClickListener)null).show();
      }
   }

   private void screenshot() {
        a.withMediaWriteAccess(this::saveScreenshot);
   }

   private void saveScreenshot() {
        if (surface == null) return;
        Bitmap bitmap = surface.getBitmap();
        if (bitmap == null) { a.toast("No frame available"); return; }
        a.worker.execute(() -> {
            try {
                MediaOutput.save(a, Media.EXTERNAL_CONTENT_URI, "Pictures",
                    "Player X " + System.currentTimeMillis() + ".png", "image/png", output -> {
                        if (!bitmap.compress(CompressFormat.PNG, 100, output)) throw new IOException("Couldn't save frame");
                    });
                a.runOnUiThread(() -> a.toast("Frame saved to Pictures"));
            } catch (Exception error) {
                a.runOnUiThread(() -> a.toast("Couldn't save frame"));
            } finally { bitmap.recycle(); }
        });
   }

   private void options() {
      MediaLibrary.Item item = this.a.current();
      if (item != null) {
         if (!item.video()) {
            this.a.itemOptions(item);
         } else {
            LinearLayout box = a.ui.column();
            BottomSheetDialog dialog = a.playbackSheet("Playback options", box);
            String[] names = new String[]{"Playing queue", "Audio track", "Subtitles", "Background play", "Pop-up play", "Cast screen", "Bookmark", "Favorites", "A\u2013B repeat", "Equalizer", "Sleep timer", "Repeat mode", "Visual enhancer", "Decoder", "Edit", "Share", "Other file options", "Delete"};
            Runnable[] actions = new Runnable[]{this::queue, () -> this.tracks(1), this::subtitles, this::background, this::pip, this::cast, this::bookmark, () -> this.a.toast(this.a.toggleFavorite(item) ? "Added to favorites" : "Removed from favorites"), this::loop, this::equalizer, this::timer, this::repeat, this::color, this::decoder, () -> this.a.editor.toolsFor(item), () -> this.a.share(item.uri(), "video/*"), () -> this.a.itemOptions(item), () -> this.a.delete(item)};

            for(int i = 0; i < names.length; ++i) {
               Runnable action = actions[i];
               box.addView(this.a.groupRow("arrow", names[i], "", () -> {
                  dialog.dismiss();
                  action.run();
               }, (Runnable)null));
               if (i == 12) {
                  float light = this.a.getWindow().getAttributes().screenBrightness;
                  this.slider(box, "Brightness", 100, light < 0.0F ? 50 : (int)(100.0F * light), (n) -> this.brightness((float)n / 100.0F));
                  this.slider(box, "Volume", 100, Math.round(100.0F * this.a.player.getVolume()), (n) -> this.a.player.setVolume((float)n / 100.0F));
               }
            }

            dialog.show();
         }
      }
   }

   private void decoder() {
      this.a.choose("Decoder", new String[]{"Hardware preferred", "Software preferred"}, (value) -> {
         this.a.prefs.edit().putString("decoder", value).apply();
         int index = this.a.player.getCurrentMediaItemIndex();
         long position = this.a.player.getCurrentPosition();
         this.a.player.stop();
         this.a.player.seekTo(index, position);
         this.a.player.prepare();
      });
   }

   private void cast() {
      try {
         this.a.startActivity(new Intent("android.settings.CAST_SETTINGS"));
      } catch (ActivityNotFoundException var2) {
         this.a.toast("Screen casting is unavailable");
      }

   }

   private void color() {
      String[] names = new String[]{"Original", "Black and white", "Warm", "Vivid"};
      this.a.choose("Color filter", names, (value) -> {
         this.filter = Arrays.asList(names).indexOf(value);
         this.fit();
      });
   }

   void equalizer() {
      if (this.a.player != null && this.a.player.getAudioSessionId() > 0) {
         int session = this.a.player.getAudioSessionId();

         try {
            if (this.equalizer == null || this.audioSession != session) {
               this.release();
               this.audioSession = session;
               this.equalizer = new Equalizer(0, session);
               this.equalizer.setEnabled(this.a.prefs.getBoolean("eq", true));
            }
         } catch (RuntimeException var11) {
            this.a.toast("Equalizer is unavailable on this device");
            return;
         }

         ScrollView scroll = new ScrollView(this.a);
         LinearLayout box = this.a.ui.column();
         this.a.ui.pad(box, 18, 10);
         scroll.addView(box);
         MaterialSwitch toggle = new MaterialSwitch(this.a);
         toggle.setText("Equalizer");
         toggle.setChecked(this.equalizer.getEnabled());
         toggle.setOnCheckedChangeListener((v, on) -> {
            this.equalizer.setEnabled(on);
            this.a.prefs.edit().putBoolean("eq", on).apply();
         });
         box.addView(toggle);
         if (this.equalizer.getNumberOfPresets() > 0) {
            box.addView(this.a.ui.action("Presets", false, () -> {
               String[] names = new String[this.equalizer.getNumberOfPresets()];

               for(short i = 0; i < names.length; ++i) {
                  names[i] = this.equalizer.getPresetName(i);
               }

               this.a.choose("Preset", names, (name) -> {
                  this.equalizer.usePreset((short)Arrays.asList(names).indexOf(name));
                  this.effectsDialog.dismiss();
                  this.equalizer();
               });
            }));
         }

         short[] levels = this.equalizer.getBandLevelRange();

         for(short i = 0; i < this.equalizer.getNumberOfBands(); ++i) {
            final short band = i;
            this.slider(box, this.equalizer.getCenterFreq(band) / 1000 + " Hz", levels[1] - levels[0], this.equalizer.getBandLevel(band) - levels[0], (n) -> this.equalizer.setBandLevel(band, (short)(n + levels[0])));
         }

         try {
            if (this.bass == null) {
               this.bass = new BassBoost(0, session);
               this.bass.setEnabled(true);
            }

            if (this.bass.getStrengthSupported()) {
               this.slider(box, "Bass boost", 1000, this.bass.getRoundedStrength(), (n) -> this.bass.setStrength((short)n));
            }
         } catch (RuntimeException var10) {
         }

         try {
            if (this.virtualizer == null) {
               this.virtualizer = new Virtualizer(0, session);
               this.virtualizer.setEnabled(true);
            }

            if (this.virtualizer.getStrengthSupported()) {
               this.slider(box, "Virtualizer", 1000, this.virtualizer.getRoundedStrength(), (n) -> this.virtualizer.setStrength((short)n));
            }
         } catch (RuntimeException var9) {
         }

         try {
            if (this.reverb == null) {
               this.reverb = new PresetReverb(0, 0);
               this.reverb.setEnabled(true);
            }

            this.a.player.setAuxEffectInfo(new AuxEffectInfo(this.reverb.getId(), 0.5F));
            box.addView(this.a.ui.action("Reverb", false, () -> {
               String[] presets = new String[]{"None", "Small room", "Medium room", "Large room", "Medium hall", "Large hall", "Plate"};
               this.a.choose("Reverb", presets, (value) -> this.reverb.setPreset((short)Arrays.asList(presets).indexOf(value)));
            }));
         } catch (RuntimeException var8) {
         }

         this.effectsDialog = this.a.dialog().setTitle("Audio effects").setView(scroll).setPositiveButton("Done", (DialogInterface.OnClickListener)null).show();
      } else {
         this.a.toast("Open a file to use the equalizer");
      }
   }

   private void slider(LinearLayout box, String title, int max, int value, final IntConsumer update) {
      box.addView(this.a.ui.label(title, 13, -855058, true));
      SeekBar bar = new SeekBar(this.a);
      bar.setContentDescription(title);
      bar.setMax(max);
      bar.setProgress(value);
      bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
         public void onStartTrackingTouch(SeekBar b) {
         }

         public void onStopTrackingTouch(SeekBar b) {
         }

         public void onProgressChanged(SeekBar b, int n, boolean user) {
            if (user) {
               update.accept(n);
            }

         }
      });
      box.addView(bar, -1, this.a.ui.dp(34.0F));
      this.a.ui.gap(box, 7);
   }

   void release() {
      if (this.equalizer != null) {
         this.equalizer.release();
      }

      if (this.bass != null) {
         this.bass.release();
      }

      if (this.virtualizer != null) {
         this.virtualizer.release();
      }

      if (this.reverb != null) {
         this.reverb.release();
      }

      this.equalizer = null;
      this.bass = null;
      this.virtualizer = null;
      this.reverb = null;
   }

   private static enum Swipe {
      SEEK,
      BRIGHTNESS,
      VOLUME;

      // $FF: synthetic method
      private static Swipe[] $values() {
         return new Swipe[]{SEEK, BRIGHTNESS, VOLUME};
      }
   }
}
