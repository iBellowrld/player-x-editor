package com.playerx.editor;

import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.ContactsContract.Contacts;
import android.provider.Settings.System;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;
import java.io.File;
import java.io.IOException;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

@UnstableApi
final class EditorScreen {
   private final MainActivity a;
   private final Ui ui;
   private final Map<Uri, float[]> waves = new HashMap();
   private final Map<Uri, List<Bitmap>> frames = new HashMap();
   private final Set<Uri> loading = new HashSet();
   private final List<ExoPlayer> previews = new ArrayList();
   private EditorEngine.Project project;
   private Transformer transformer;
   private File temp;
   private boolean publishing;
   private boolean playing;
   private boolean scrubbing;
   private int selectedTrack;
   private long position;
   private long startedAt;
   private long startPosition;
   private TextView transport;
   private TextView positionLabel;
   private SeekBar scrub;
   private Timeline timeline;
   private Runnable pickerBack = this::home;
   private String historyFilter = "All";
   private final Runnable ticker = new Runnable() {
      public void run() {
         if (EditorScreen.this.a.page.equals("editorProject") && !EditorScreen.this.previews.isEmpty()) {
            if (EditorScreen.this.playing) {
               EditorScreen.this.position = Math.min(EditorScreen.this.project.length(), EditorScreen.this.startPosition + SystemClock.elapsedRealtime() - EditorScreen.this.startedAt);
               EditorScreen.this.synchronize(false);
               if (EditorScreen.this.position >= EditorScreen.this.project.length()) {
                  EditorScreen.this.pause();
               }
            }

            EditorScreen.this.refresh();
            EditorScreen.this.a.handler.postDelayed(this, 95L);
         }
      }
   };
   private Runnable refreshPicker;
   private Uri contactSound;

   EditorScreen(MainActivity a) {
      this.a = a;
      this.ui = a.ui;
   }

   void home() {
      this.releasePreview();
      this.a.screen("editorHome", false);
      this.a.header("Editor", (Runnable)null).addView(this.ui.iconButton("clock", "Export history", this.ui.accent, this::history));
      LinearLayout body = this.a.scrollBody(20);
      this.ui.gap(body, 13);
      LinearLayout hero = this.ui.column();
      this.ui.pad(hero, 16, 16);
      ui.floatingSurface(hero, ui.panel, ui.line, Ui.PANEL_RADIUS);
      LinearLayout heading = this.ui.row();
      Ui var10000 = this.ui;
      Objects.requireNonNull(this.ui);
      TextView label = var10000.label("Quick edits", 23, ui.text, true);
      label.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
      label.setLetterSpacing(-0.04F);
      this.ui.expand(heading, label);
      Ui var10001 = this.ui;
      Objects.requireNonNull(this.ui);
      heading.addView(var10001.icon("scissors", ui.accent), this.ui.dp(29.0F), this.ui.dp(29.0F));
      hero.addView(heading);
      this.ui.gap(hero, 13);
      LinearLayout features = this.ui.row();

      for(EditorEngine.Tool tool : new EditorEngine.Tool[]{EditorEngine.Tool.VIDEO_TO_AUDIO, EditorEngine.Tool.VIDEO_CUT, EditorEngine.Tool.AUDIO_CUT}) {
         if (features.getChildCount() > 0) {
            this.ui.gap(features, 6);
         }

         LinearLayout button = this.ui.column();
         button.setGravity(17);
         this.ui.pad(button, 3, 9);
         this.ui.background(button, ui.raised, 12, true);
         button.setMinimumHeight(ui.dp(60));
         var10001 = this.ui;
         String var10002 = tool.icon;
         Objects.requireNonNull(this.ui);
         button.addView(var10001.icon(var10002, ui.accent), this.ui.dp(22.0F), this.ui.dp(22.0F));
         this.ui.gap(button, 5);
         var10000 = this.ui;
         String var17 = tool.title;
         Objects.requireNonNull(this.ui);
         TextView name = var10000.label(var17, 12, ui.text, true);
         name.setGravity(17);
         button.addView(name);
         button.setOnClickListener((v) -> this.chooseInput(tool));
         this.ui.expand(features, button);
      }

      hero.addView(features);
      body.addView(hero);
      this.section(body, "Audio tools");
      this.tools(body, EditorEngine.Tool.AUDIO_MIX, EditorEngine.Tool.AUDIO_MERGE, EditorEngine.Tool.AUDIO_CONVERT, EditorEngine.Tool.AUDIO_SPEED, EditorEngine.Tool.AUDIO_VOLUME, EditorEngine.Tool.RINGTONE);
      this.section(body, "Video tools");
      this.tools(body, EditorEngine.Tool.VIDEO_COMPRESS, EditorEngine.Tool.VIDEO_MERGE, EditorEngine.Tool.VIDEO_CONVERT, EditorEngine.Tool.VIDEO_SPEED);
      this.section(body, "Saved media");
      body.addView(this.a.groupRow("bell", "Ringtone manager", "", this::ringtoneManager, (Runnable)null));
      List<MediaLibrary.Item> recent = (List)this.a.items.stream().filter((i) -> !this.a.hidden(i)).sorted(Comparator.comparingLong(MediaLibrary.Item::date).reversed()).limit(6L).collect(Collectors.toList());
      if (!recent.isEmpty()) {
         this.section(body, "Recent files");

         for(MediaLibrary.Item item : recent) {
            body.addView(this.a.itemRow(item, () -> this.toolsFor(item), () -> this.a.itemOptions(item)));
         }
      }

      this.ui.gap(body, 15);
      this.a.miniPlayer();
      this.a.navigation();
   }

   private void section(LinearLayout body, String title) {
      this.ui.gap(body, 18);
      body.addView(this.ui.title(title, 19));
      this.ui.gap(body, 8);
   }

   private void tools(LinearLayout body, EditorEngine.Tool... tools) {
      for(int i = 0; i < tools.length; i += 2) {
         LinearLayout row = this.ui.row();

         for(int col = 0; col < 2; ++col) {
            EditorEngine.Tool tool = tools[i + col];
            if (col > 0) {
               this.ui.gap(row, 8);
            }

            LinearLayout button = this.ui.row();
            this.ui.pad(button, 9, 8);
            this.ui.background(button, this.ui.panel, 12.0F, true);
            button.setMinimumHeight(this.ui.dp(50.0F));
            button.addView(this.ui.icon(tool.icon, this.ui.accent), this.ui.dp(21.0F), this.ui.dp(21.0F));
            this.ui.gap(button, 8);
            this.ui.expand(button, this.ui.label(tool.title, 12, this.ui.text, true));
            button.setOnClickListener((v) -> this.chooseInput(tool));
            this.ui.expand(row, button);
         }

         body.addView(row);
         this.ui.gap(body, 7);
      }

   }

   void toolsFor(MediaLibrary.Item item) {
      List<EditorEngine.Tool> tools = (List)Arrays.stream(EditorEngine.Tool.values()).filter((t) -> t.inputVideo == item.video()).collect(Collectors.toList());
      this.a.choose("Edit " + item.name(), (String[])tools.stream().map((t) -> t.title).toArray((x$0) -> new String[x$0]), (value) -> {
         EditorEngine.Tool tool = (EditorEngine.Tool)tools.stream().filter((t) -> t.title.equals(value)).findFirst().orElseThrow(java.util.NoSuchElementException::new);
         this.start(tool, Arrays.asList(item));
      });
   }

   private void chooseInput(EditorEngine.Tool tool) {
      this.picker(tool, tool.multi, (items) -> this.start(tool, items), this::home);
   }

   private void picker(EditorEngine.Tool tool, boolean multi, Consumer<List<MediaLibrary.Item>> done, Runnable back) {
      this.releasePreview();
      this.pickerBack = back;
      List<MediaLibrary.Item> selected = new ArrayList();
      String[] filter = new String[]{"Recent"};
      String[] folder = new String[]{null};
      Runnable[] redraw = new Runnable[1];
      redraw[0] = () -> {
         this.a.screen("editorPicker", false);
         LinearLayout header = this.a.header(folder[0] == null ? (tool.inputVideo ? "Select video" : "Select audio") : folder[0], back);
         Runnable browse = () -> this.a.pick(tool.inputVideo ? "video/*" : "audio/*", multi, (uris) -> this.a.load(uris, (items) -> {
                  for(MediaLibrary.Item item : items) {
                     this.a.library.remember(item.uri());
                  }

                  this.a.scan();
                  if (multi) {
                     for(MediaLibrary.Item item : items) {
                        if (!selected.contains(item)) {
                           selected.add(item);
                        }
                     }

                     redraw[0].run();
                  } else {
                     this.confirm((MediaLibrary.Item)items.get(0), done);
                  }

               }));
         header.addView(this.ui.iconButton("folder", "Browse files", this.ui.accent, browse));
         LinearLayout body = this.a.scrollBody(18);
         this.ui.gap(body, 12);
         if (folder[0] == null) {
            this.a.tabs(body, new String[]{"Recent", "Name", "Folder"}, filter[0], (value) -> {
               filter[0] = value;
               redraw[0].run();
            });
         } else {
            body.addView(this.ui.action("All folders", false, () -> {
               folder[0] = null;
               redraw[0].run();
            }));
         }

         this.ui.gap(body, 10);
         List<MediaLibrary.Item> files = (List)this.a.items.stream().filter((i) -> i.video() == tool.inputVideo && !this.a.hidden(i)).filter((i) -> folder[0] == null || folder[0].equals(i.folder())).sorted(filter[0].equals("Name") ? Comparator.comparing(MediaLibrary.Item::name, String.CASE_INSENSITIVE_ORDER) : Comparator.comparingLong(MediaLibrary.Item::date).reversed()).collect(Collectors.toList());
         if (files.isEmpty()) {
            this.section(body, "No files in the library");
            body.addView(this.ui.action("Browse files", true, browse));
            this.ui.gap(body, 8);
            Ui var10001 = this.ui;
            MainActivity var10004 = this.a;
            Objects.requireNonNull(var10004);
            body.addView(var10001.action("Scan device", false, var10004::requestScan));
         } else if (filter[0].equals("Folder") && folder[0] == null) {
            for(String key : files.stream().map(MediaLibrary.Item::folder).distinct().sorted().collect(Collectors.toList())) {
               body.addView(this.a.groupRow("folder", key, "", () -> {
                  folder[0] = key;
                  redraw[0].run();
               }, (Runnable)null));
            }
         } else {
            for(MediaLibrary.Item item : files) {
               Runnable select = () -> {
                  if (!multi) {
                     this.confirm(item, done);
                  } else {
                     if (!selected.remove(item)) {
                        selected.add(item);
                     }

                     redraw[0].run();
                  }
               };
               if (multi) {
                  LinearLayout row = this.ui.row();
                  this.ui.expand(row, this.a.itemRow(item, select, (Runnable)null));
                  TextView check = this.ui.label(selected.contains(item) ? String.valueOf(selected.indexOf(item) + 1) : "\u25a1", 17, this.ui.accent, true);
                  check.setGravity(17);
                  check.setContentDescription("Select " + item.name());
                  check.setOnClickListener((v) -> select.run());
                  row.addView(check, this.ui.dp(39.0F), this.ui.dp(45.0F));
                  body.addView(row);
               } else {
                  body.addView(this.a.itemRow(item, select, (Runnable)null));
               }
            }
         }

         if (multi) {
            LinearLayout footer = this.ui.row();
            this.ui.pad(footer, 18, 9);
            this.ui.expand(footer, this.ui.label(selected.size() + " selected", 13, this.ui.muted, true));
            footer.addView(this.ui.action("Next", true, () -> {
               if (selected.isEmpty()) {
                  this.a.toast("Select at least one file");
               } else {
                  done.accept(new ArrayList(selected));
               }

            }));
            this.a.root.addView(footer);
         }

      };
      this.refreshPicker = redraw[0];
      redraw[0].run();
   }

   void libraryChanged() {
      if (this.a.page.equals("editorPicker") && this.refreshPicker != null) {
         this.refreshPicker.run();
      }

   }

   private void confirm(MediaLibrary.Item item, Consumer<List<MediaLibrary.Item>> done) {
      if (item.video() && !this.a.prefs.getBoolean("skipVideoPreview", false)) {
         if (this.a.player != null) {
            this.a.player.pause();
         }

         ExoPlayer player = (new ExoPlayer.Builder(this.a)).build();
         player.setMediaItem(MediaItem.fromUri(item.uri()));
         final TextureView view = new TextureView(this.a);
         player.setVideoTextureView(view);
         player.prepare();
         player.addListener(new Player.Listener() {
            public void onVideoSizeChanged(VideoSize size) {
               EditorScreen.this.fit(view, size);
            }
         });
         view.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> this.fit(view, player.getVideoSize()));
         LinearLayout box = this.ui.column();
         this.ui.pad(box, 16, 6);
         box.addView(view, -1, this.ui.dp(177.0F));
         box.addView(this.ui.action("Play / pause", false, () -> {
            if (player.getPlayWhenReady()) {
               player.pause();
            } else {
               player.play();
            }

         }));
         CheckBox skip = new CheckBox(this.a);
         skip.setText("Skip this preview next time");
         box.addView(skip);
         AlertDialog dialog = this.a.dialog().setTitle(item.name()).setView(box).setNegativeButton("Cancel", (DialogInterface.OnClickListener)null).setPositiveButton("Use video", (d, w) -> {
            this.a.prefs.edit().putBoolean("skipVideoPreview", skip.isChecked()).apply();
            player.pause();
            done.accept(Arrays.asList(item));
         }).create();
         dialog.setOnDismissListener((d) -> player.release());
         dialog.show();
      } else {
         done.accept(Arrays.asList(item));
      }
   }

   private void start(EditorEngine.Tool tool, List<MediaLibrary.Item> files) {
      if (!files.isEmpty() && !files.stream().anyMatch((i) -> i.duration() <= 0L)) {
         if (this.a.player != null) {
            this.a.player.pause();
         }

         this.project = new EditorEngine.Project(tool, files);
         this.selectedTrack = 0;
         this.position = 0L;
         this.projectPage();
      } else {
         this.a.toast("Couldn't read media duration");
      }
   }

   private void projectPage() {
      this.releasePreview();
      this.a.screen("editorProject", false);
      this.a.header(this.project.tool.title, this::home).addView(this.ui.action("Export", true, this::exportDialog));
      LinearLayout body = this.a.scrollBody(17);
      this.ui.gap(body, 11);
      EditorEngine.Clip clip = (EditorEngine.Clip)this.project.clips.get(this.selectedTrack);
      TextureView video = null;
      if (this.project.tool.inputVideo) {
         video = new TextureView(this.a);
         FrameLayout frame = new FrameLayout(this.a);
         ui.floatingSurface(frame, 0xff090a0b, ui.line, Ui.PANEL_RADIUS);
         frame.setClipToOutline(true);
         frame.addView(video, new FrameLayout.LayoutParams(-1, -1));
         body.addView(frame, -1, this.ui.dp(175.0F));
         this.ui.gap(body, 11);
      }

      TextView name = this.ui.label(clip.item.name(), 15, this.ui.text, true);
      this.ui.single(name);
      body.addView(name);
      this.ui.gap(body, 5);
      body.addView(this.ui.label(this.project.tool.description + "  \u00b7  " + MainActivity.time(this.project.length()), 12, this.ui.muted, false));
      this.ui.gap(body, 12);
      this.timeline = new Timeline();
      ui.background(timeline, ui.panel, 15, false);
      timeline.setClipToOutline(true);
      boolean mixing = this.project.tool == EditorEngine.Tool.AUDIO_MIX;
      body.addView(this.timeline, -1, this.ui.dp(mixing ? (float)(43 + Math.min(6, this.project.clips.size()) * 34) : 104.0F));

      for(EditorEngine.Clip source : this.project.clips) {
         this.analyze(source.item);
      }

      LinearLayout row = this.ui.row();
      row.addView(this.ui.iconButton("previous", "Go to start", this.ui.text, () -> this.seek(0L)));
      this.transport = this.ui.action("Play", false, this::toggle);
      row.addView(this.transport);
      this.ui.gap(row, 9);
      this.positionLabel = this.ui.label(MainActivity.time(this.position), 12, this.ui.muted, true);
      this.ui.expand(row, this.positionLabel);
      row.addView(this.ui.label(MainActivity.time(this.project.length()), 12, this.ui.muted, true));
      body.addView(row);
      this.scrub = this.slider("Preview position", 1000, 0, (value) -> {
         long next = this.project.length() * (long)value / 1000L;
         if (this.scrubbing) {
            this.position = next;
            this.refresh();
         } else {
            this.seek(next);
         }

      }, () -> {
         this.scrubbing = true;
         this.pause();
      }, () -> {
         this.scrubbing = false;
         this.seek(this.position);
      });
      body.addView(this.scrub, -1, this.ui.dp(33.0F));
      if (this.project.tool.multi) {
         this.section(body, mixing ? "Tracks" : "Clips");

         for(int i = 0; i < this.project.clips.size(); ++i) {
            final int trackIndex = i;
            EditorEngine.Clip entry = (EditorEngine.Clip)this.project.clips.get(i);
            body.addView(this.a.groupRow(entry.item.video() ? "video" : "wave", entry.item.name(), (i == this.selectedTrack ? "Selected  \u00b7  " : "") + MainActivity.time(entry.length()) + (entry.offset > 0L ? "  \u00b7  +" + MainActivity.time(entry.offset) : ""), () -> {
               this.selectedTrack = trackIndex;
               this.projectPage();
            }, () -> this.trackOptions(trackIndex)));
         }

         body.addView(this.ui.action(mixing ? "Add tracks" : "Add clips", false, () -> this.picker(this.project.tool, true, (files) -> {
               for(MediaLibrary.Item item : files) {
                  if (item.duration() > 0L) {
                     this.project.clips.add(new EditorEngine.Clip(item));
                  }
               }

               this.projectPage();
            }, this::projectPage)));
      }

      this.controls(body, clip);
      this.ui.gap(body, 20);
      this.initPreview(video);
   }

   private void trackOptions(int index) {
      EditorEngine.Clip clip = (EditorEngine.Clip)this.project.clips.get(index);
      this.a.choose(clip.item.name(), new String[]{"Replace", "Move up", "Move down", "Delete"}, (choice) -> {
         if (choice.equals("Replace")) {
            this.picker(this.project.tool, false, (files) -> {
               if (((MediaLibrary.Item)files.get(0)).duration() <= 0L) {
                  this.a.toast("Couldn't read media duration");
                  this.projectPage();
               } else {
                  EditorEngine.Clip next = new EditorEngine.Clip((MediaLibrary.Item)files.get(0));
                  next.gain = clip.gain;
                  next.offset = clip.offset;
                  this.project.clips.set(index, next);
                  this.projectPage();
               }
            }, this::projectPage);
         } else if (choice.equals("Delete")) {
            if (this.project.clips.size() == 1) {
               this.a.toast("Keep at least one clip");
               return;
            }

            this.project.clips.remove(index);
            this.selectedTrack = Math.min(this.selectedTrack, this.project.clips.size() - 1);
            this.projectPage();
         } else {
            int target = index + (choice.equals("Move up") ? -1 : 1);
            if (target >= 0 && target < this.project.clips.size()) {
               Collections.swap(this.project.clips, index, target);
               this.selectedTrack = target;
               this.projectPage();
            }
         }

      });
   }

   private void controls(LinearLayout body, EditorEngine.Clip clip) {
      switch (this.project.tool) {
         case VIDEO_CUT:
         case AUDIO_CUT:
         case RINGTONE:
            this.trim(body, clip);
            break;
         case AUDIO_SPEED:
         case VIDEO_SPEED:
            this.section(body, "Speed");
            this.a.tabs(body, new String[]{"0.5\u00d7", "0.75\u00d7", "1\u00d7", "1.5\u00d7", "2\u00d7"}, this.speedText(clip), (value) -> {
               clip.speed = Float.parseFloat(value.replace("\u00d7", ""));
               this.projectPage();
            });
            body.addView(this.a.groupRow("speed", "Custom speed", this.speedText(clip), () -> this.speed(clip), (Runnable)null));
            break;
         case AUDIO_VOLUME:
            this.gain(body, clip, 500);
            break;
         case VIDEO_COMPRESS:
            this.section(body, "Output quality");
            this.resolution(body);
            body.addView(this.a.groupRow("compress", "Bitrate", (float)this.project.bitrate / 1000000.0F + " Mbps", () -> this.a.choose("Bitrate (Mbps)", new String[]{"0.5", "1", "1.5", "2.5", "4", "6", "8"}, (value) -> {
                  this.project.bitrate = (int)(Float.parseFloat(value) * 1000000.0F);
                  this.projectPage();
               }), (Runnable)null));
            break;
         case VIDEO_CONVERT:
            this.section(body, "Output format");
            body.addView(this.a.groupRow("convert", "MP4 codec", "video/hevc".equals(this.project.codec) ? "H.265 / HEVC" : "H.264 / AVC", () -> this.a.choose("Video codec", new String[]{"H.264 / AVC", "H.265 / HEVC"}, (value) -> {
                  this.project.codec = value.startsWith("H.265") ? "video/hevc" : "video/avc";
                  this.projectPage();
               }), (Runnable)null));
            this.resolution(body);
            break;
         case AUDIO_CONVERT:
         case VIDEO_TO_AUDIO:
            this.section(body, "Output format");
            body.addView(this.a.groupRow("convert", "Audio format", this.project.wav ? "WAV" : "AAC / M4A", () -> this.a.choose("Audio format", new String[]{"AAC / M4A", "WAV"}, (value) -> {
                  this.project.wav = value.equals("WAV");
                  this.projectPage();
               }), (Runnable)null));
            break;
         case AUDIO_MIX:
            this.gain(body, clip, 200);
            body.addView(this.a.groupRow("clock", "Track start", this.detail(clip.offset), () -> this.number("Track start", "Seconds", (float)clip.offset / 1000.0F, 0.0F, 3600.0F, (n) -> {
                  clip.offset = (long)Math.round(n * 1000.0F);
                  this.projectPage();
               }), (Runnable)null));
            break;
         case VIDEO_MERGE:
            this.resolution(body);
         case AUDIO_MERGE:
      }

   }

   private void resolution(LinearLayout body) {
      body.addView(this.a.groupRow("screen", "Resolution", this.project.resolution == 0 ? "Original" : this.project.resolution + "p", () -> {
         String[] sizes = this.project.tool == EditorEngine.Tool.VIDEO_MERGE ? new String[]{"360p", "480p", "720p", "1080p"} : new String[]{"Original", "360p", "480p", "720p", "1080p"};
         this.a.choose("Resolution", sizes, (value) -> {
            this.project.resolution = value.equals("Original") ? 0 : Integer.parseInt(value.replace("p", ""));
            this.projectPage();
         });
      }, (Runnable)null));
   }

   private boolean trimMode() {
      return this.project.tool == EditorEngine.Tool.AUDIO_CUT || this.project.tool == EditorEngine.Tool.VIDEO_CUT || this.project.tool == EditorEngine.Tool.RINGTONE;
   }

   private void trim(LinearLayout body, EditorEngine.Clip clip) {
      this.section(body, "Trim");
      TextView range = this.ui.label(this.detail(clip.start) + "  \u2014  " + this.detail(clip.end), 16, this.ui.accent, true);
      body.addView(range);

      for(boolean start : new boolean[]{true, false}) {
         String label = start ? "Start" : "End";
         body.addView(this.ui.label(label, 12, this.ui.muted, true));
         body.addView(this.slider("Trim " + label.toLowerCase(Locale.ROOT), 1000, (int)((start ? clip.start : clip.end) * 1000L / clip.item.duration()), (value) -> {
            this.trimTo(clip, start, clip.item.duration() * (long)value / 1000L);
            range.setText(this.detail(clip.start) + "  \u2014  " + this.detail(clip.end));
            this.timeline.invalidate();
         }, this::pause, this::rebuild));
      }

      LinearLayout row = this.ui.row();
      this.ui.expand(row, this.ui.action("Set start", false, () -> this.trimDialog(clip, true)));
      this.ui.gap(row, 7);
      this.ui.expand(row, this.ui.action("Set end", false, () -> this.trimDialog(clip, false)));
      body.addView(row);
      this.gain(body, clip, 200);
      if (this.project.tool != EditorEngine.Tool.VIDEO_CUT) {
         body.addView(this.a.groupRow("wave", "Fade in", this.detail(clip.fadeIn), () -> this.fade(clip, true), (Runnable)null));
         body.addView(this.a.groupRow("wave", "Fade out", this.detail(clip.fadeOut), () -> this.fade(clip, false), (Runnable)null));
         body.addView(this.a.groupRow("speed", "Speed", this.speedText(clip), () -> this.speed(clip), (Runnable)null));
      }

   }

   private void trimTo(EditorEngine.Clip clip, boolean start, long value) {
      long min = Math.min(100L, clip.item.duration());
      if (start) {
         clip.start = Math.max(0L, Math.min(clip.end - min, value));
      } else {
         clip.end = Math.min(clip.item.duration(), Math.max(clip.start + min, value));
      }

      clip.fadeIn = Math.min(clip.fadeIn, clip.sourceLength());
      clip.fadeOut = Math.min(clip.fadeOut, clip.sourceLength());
   }

   private void trimDialog(EditorEngine.Clip clip, boolean start) {
      this.number(start ? "Trim start" : "Trim end", "Seconds", (float)(start ? clip.start : clip.end) / 1000.0F, 0.0F, (float)clip.item.duration() / 1000.0F, (n) -> {
         this.trimTo(clip, start, (long)Math.round(n * 1000.0F));
         this.rebuild();
      });
   }

   private void fade(EditorEngine.Clip clip, boolean in) {
      this.number(in ? "Fade in" : "Fade out", "Seconds", (float)(in ? clip.fadeIn : clip.fadeOut) / 1000.0F, 0.0F, (float)clip.sourceLength() / 1000.0F, (n) -> {
         if (in) {
            clip.fadeIn = (long)Math.round(n * 1000.0F);
         } else {
            clip.fadeOut = (long)Math.round(n * 1000.0F);
         }

         this.projectPage();
      });
   }

   private String speedText(EditorEngine.Clip clip) {
      return (new DecimalFormat("0.##")).format((double)clip.speed) + "\u00d7";
   }

   private void speed(EditorEngine.Clip clip) {
      this.number("Speed", "Multiplier", clip.speed, 0.25F, 4.0F, (n) -> {
         clip.speed = n;
         this.projectPage();
      });
   }

   private void gain(LinearLayout body, EditorEngine.Clip clip, int max) {
      this.section(body, "Volume");
      TextView value = this.ui.label(Math.round(clip.gain * 100.0F) + "%", 15, this.ui.accent, true);
      body.addView(value);
      body.addView(this.slider("Volume", max, Math.round(clip.gain * 100.0F), (n) -> {
         clip.gain = (float)n / 100.0F;
         value.setText(n + "%");
         this.synchronize(false);
      }, (Runnable)null, (Runnable)null));
   }

   private void number(String name, String hint, float value, float min, float max, Consumer<Float> done) {
      this.a.prompt(name, hint, Float.toString(value), (text) -> {
         try {
            float n = Float.parseFloat(text.replace(',', '.'));
            if (!Float.isFinite(n) || n < min || n > max) {
               throw new NumberFormatException();
            }

            done.accept(n);
         } catch (NumberFormatException var6) {
            this.a.toast("Enter a number from " + min + " to " + max);
         }

      });
   }

   private SeekBar slider(String name, int max, int value, final IntConsumer update, final Runnable start, final Runnable stop) {
      SeekBar bar = new SeekBar(this.a);
      bar.setMax(max);
      bar.setProgress(value);
      bar.setContentDescription(name);
      bar.setThumbTintList(ColorStateList.valueOf(this.ui.accent));
      bar.setProgressTintList(ColorStateList.valueOf(this.ui.accent));
      bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
         public void onStartTrackingTouch(SeekBar b) {
            if (start != null) {
               start.run();
            }

         }

         public void onStopTrackingTouch(SeekBar b) {
            if (stop != null) {
               stop.run();
            }

         }

         public void onProgressChanged(SeekBar b, int n, boolean user) {
            if (user) {
               update.accept(n);
            }

         }
      });
      return bar;
   }

   private void initPreview(final TextureView view) {
      boolean mixing = this.project.tool == EditorEngine.Tool.AUDIO_MIX;
      if (mixing) {
         for(EditorEngine.Clip clip : this.project.clips) {
            ExoPlayer player = this.preview();
            player.setMediaItem(this.media(clip));
            player.prepare();
            this.previews.add(player);
         }
      } else {
         ExoPlayer player = this.preview();
         player.setMediaItems((List)this.project.clips.stream().map(this::media).collect(Collectors.toList()));
         if (view != null) {
            player.setVideoTextureView(view);
            player.addListener(new Player.Listener() {
               public void onVideoSizeChanged(VideoSize size) {
                  EditorScreen.this.fit(view, size);
               }
            });
            view.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> this.fit(view, player.getVideoSize()));
         }

         player.prepare();
         this.previews.add(player);
      }

      this.seek(this.position);
      this.ticker.run();
   }

   private ExoPlayer preview() {
      ExoPlayer player = (new ExoPlayer.Builder(this.a)).build();
      player.addListener(new Player.Listener() {
         public void onPlayerError(PlaybackException error) {
            EditorScreen.this.a.toast("Preview unavailable for this file");
         }
      });
      return player;
   }

   private MediaItem media(EditorEngine.Clip clip) {
      MediaItem.Builder builder = (new MediaItem.Builder()).setUri(clip.item.uri());
      if (clip.start > 0L || clip.end < clip.item.duration()) {
         builder.setClippingConfiguration((new MediaItem.ClippingConfiguration.Builder()).setStartPositionMs(clip.start).setEndPositionMs(clip.end).build());
      }

      return builder.build();
   }

   private void fit(TextureView view, VideoSize size) {
      if (size.width != 0 && size.height != 0 && view.getWidth() != 0 && view.getHeight() != 0) {
         float frame = (float)view.getWidth() / (float)view.getHeight();
         float media = (float)size.width * size.pixelWidthHeightRatio / (float)size.height;
         Matrix matrix = new Matrix();
         matrix.setScale(Math.min(1.0F, media / frame), Math.min(1.0F, frame / media), (float)view.getWidth() / 2.0F, (float)view.getHeight() / 2.0F);
         view.setTransform(matrix);
      }
   }

   private void toggle() {
      if (this.playing) {
         this.pause();
      } else if (this.project.length() > 0L) {
         if (this.a.player != null) {
            this.a.player.pause();
         }

         if (this.position >= this.project.length() - 100L) {
            this.position = 0L;
         }

         this.playing = true;
         this.startPosition = this.position;
         this.startedAt = SystemClock.elapsedRealtime();
         this.synchronize(true);
         this.refresh();
      }
   }

   void pause() {
      this.playing = false;

      for(ExoPlayer player : this.previews) {
         player.pause();
      }

      this.refresh();
   }

   private void seek(long time) {
      this.position = Math.min(this.project.length(), Math.max(0L, time));
      if (this.playing) {
         this.startPosition = this.position;
         this.startedAt = SystemClock.elapsedRealtime();
      }

      this.synchronize(true);
      this.refresh();
   }

   private void synchronize(boolean seek) {
      if (!this.previews.isEmpty()) {
         if (this.project.tool == EditorEngine.Tool.AUDIO_MIX) {
            for(int i = 0; i < this.previews.size(); ++i) {
               ExoPlayer player = (ExoPlayer)this.previews.get(i);
               EditorEngine.Clip clip = (EditorEngine.Clip)this.project.clips.get(i);
               long relative = this.position - clip.offset;
               boolean active = relative >= 0L && relative < clip.length();
               if (seek || this.playing && active && !player.getPlayWhenReady()) {
                  player.seekTo(Math.max(0L, Math.min(clip.sourceLength(), relative)));
               }

               player.setVolume(Math.min(1.0F, clip.gain));
               player.setPlayWhenReady(this.playing && active);
            }
         } else {
            ExoPlayer player = (ExoPlayer)this.previews.get(0);
            long relative = this.position;

            int index;
            for(index = 0; index < this.project.clips.size() - 1 && relative >= ((EditorEngine.Clip)this.project.clips.get(index)).length(); relative -= ((EditorEngine.Clip)this.project.clips.get(index++)).length()) {
            }

            EditorEngine.Clip clip = (EditorEngine.Clip)this.project.clips.get(index);
            long source = Math.min(clip.sourceLength(), (long)((float)relative * clip.speed));
            float volume = clip.gain;
            if (clip.fadeIn > 0L) {
               volume *= Math.min(1.0F, (float)source / (float)clip.fadeIn);
            }

            if (clip.fadeOut > 0L) {
               volume *= Math.min(1.0F, (float)(clip.sourceLength() - source) / (float)clip.fadeOut);
            }

            player.setVolume(Math.max(0.0F, Math.min(1.0F, volume)));
            if (seek || index != player.getCurrentMediaItemIndex()) {
               player.setPlaybackSpeed(clip.speed);
               player.seekTo(index, source);
               player.setPlayWhenReady(this.playing);
            }
         }

      }
   }

   private void refresh() {
      if (this.transport != null && this.scrub != null && this.project != null) {
         this.transport.setText(this.playing ? "Pause" : "Play");
         this.positionLabel.setText(MainActivity.time(this.position));
         if (!this.scrubbing) {
            this.scrub.setProgress(this.project.length() <= 0L ? 0 : (int)(this.position * 1000L / this.project.length()));
         }

         if (this.timeline != null) {
            this.timeline.invalidate();
         }

      }
   }

   private void rebuild() {
      this.position = 0L;
      this.projectPage();
   }

   private void releasePreview() {
      this.a.handler.removeCallbacks(this.ticker);

      for(ExoPlayer player : this.previews) {
         player.release();
      }

      this.previews.clear();
      this.playing = false;
      this.scrubbing = false;
      this.transport = this.positionLabel = null;
      this.scrub = null;
      this.timeline = null;
   }

   private void analyze(MediaLibrary.Item item) {
        Uri uri = item.uri();
        if (frames.containsKey(uri) || waves.containsKey(uri) || !loading.add(uri)) return;
        a.worker.execute(() -> {
            if (item.video()) {
                List<Bitmap> strip = new ArrayList<>();
                MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                try {
                    retriever.setDataSource(a, uri);
                    for (int i = 0; i < 8; i++) {
                        Bitmap frame = MediaLibrary.scaledFrame(retriever, item.duration() * 1000 * i / 8, 150, 96);
                        if (frame != null) strip.add(frame);
                    }
                } catch (Exception ignored) { }
                finally { MediaLibrary.releaseRetriever(retriever); }
                a.runOnUiThread(() -> {
                    if (frames.size() > 14) frames.clear();
                    frames.put(uri, strip);
                    analysisFinished(uri);
                });
            } else {
                float[] samples = EditorEngine.waveform(a, item, 140);
                a.runOnUiThread(() -> {
                    if (waves.size() > 35) waves.clear();
                    waves.put(uri, samples);
                    analysisFinished(uri);
                });
            }
        });
   }

   private void analysisFinished(Uri uri) {
      this.loading.remove(uri);
      if (this.timeline != null) {
         this.timeline.invalidate();
      }

   }

   private void exportDialog() {
      if (this.transformer == null && !this.publishing) {
         if (this.project.tool.multi && this.project.clips.size() < 2) {
            this.a.toast("Add at least two clips");
         } else if (this.project.length() <= 0L) {
            this.a.toast("Select a clip with a valid duration");
         } else {
            this.pause();
            String original = ((EditorEngine.Clip)this.project.clips.get(0)).item.name().replaceFirst("\\.[^.]+$", "");
            String type = this.project.tool.outputVideo ? "MP4" : (this.project.wav ? "WAV" : "M4A");
            this.a.prompt("Export " + type, "File name", original + " - " + this.project.tool.title, (value) -> {
               String name = value.replaceAll("[\\p{Cntrl}/\\\\:*?\"<>|]", "_").trim();
               if (name.length() > 120) {
                  name = name.substring(0, 120);
               }

               if (!name.isEmpty()) {
                  String outputName = name;
                  EditorEngine.Project job = this.project;
                  this.a.withMediaWriteAccess(() -> this.export(job, outputName));
               }

            });
         }
      }
   }

   private void export(EditorEngine.Project job, String name) {
      final ProgressHolder holder = new ProgressHolder();
      final ProgressBar progress = new ProgressBar(this.a, (AttributeSet)null, 16842872);
      progress.setIndeterminate(true);
      progress.setMax(100);
      LinearLayout view = this.ui.column();
      this.ui.pad(view, 22, 14);
      view.addView(progress);
      final AlertDialog dialog = this.a.dialog().setTitle("Exporting").setView(view).setCancelable(false).setNegativeButton("Cancel export", (d, w) -> {
         this.cancel();
         this.projectPage();
      }).create();

      try {
         this.temp = File.createTempFile("player-x-", ".mp4", this.a.getCacheDir());
         File input = this.temp;
         if (!input.delete()) {
            throw new IOException("Couldn't prepare export");
         }

         this.releasePreview();
         this.transformer = EditorEngine.export(this.a, job, input, () -> {
            this.transformer = null;
            this.publishing = true;
            dialog.getButton(-2).setEnabled(false);
            dialog.setTitle("Saving file");
            this.a.worker.execute(() -> this.save(job, name, input, dialog));
         }, (message) -> {
            this.transformer = null;
            this.temp = null;
            input.delete();
            dialog.dismiss();
            this.projectPage();
            this.a.toast("Export failed. " + message);
         });
         dialog.show();
         this.a.handler.post(new Runnable() {
            public void run() {
               if (EditorScreen.this.transformer != null && dialog.isShowing()) {
                  if (EditorScreen.this.transformer.getProgress(holder) == 2) {
                     progress.setIndeterminate(false);
                     progress.setProgress(holder.progress);
                  }

                  EditorScreen.this.a.handler.postDelayed(this, 220L);
               }
            }
         });
      } catch (Exception var8) {
         this.cancel();
         this.projectPage();
         this.a.toast("Couldn't start export");
      }

   }

   private void save(EditorEngine.Project job, String name, File input, AlertDialog dialog) {
      File output = input;

      try {
         if (job.wav) {
            output = File.createTempFile("player-x-", ".wav", this.a.getCacheDir());
            EditorEngine.writeWav(this.a, input, output);
         }

         Uri uri = EditorEngine.publish(this.a, job, name, output);
         this.record(uri, job.tool.title);
         this.a.runOnUiThread(() -> {
            this.publishing = false;
            this.temp = null;
            if (!this.a.isDestroyed()) {
               dialog.dismiss();
               this.a.scan();
               this.history();
               if (job.tool == EditorEngine.Tool.RINGTONE) {
                  this.ringtoneActions(uri);
               } else {
                  this.a.toast("Export saved");
               }

            }
         });
      } catch (Exception var10) {
         this.a.runOnUiThread(() -> {
            this.publishing = false;
            this.temp = null;
            if (!this.a.isDestroyed()) {
               dialog.dismiss();
               this.projectPage();
               this.a.toast("Couldn't save export");
            }
         });
      } finally {
         input.delete();
         if (output != input) {
            output.delete();
         }

      }

   }

   private void cancel() {
      if (this.transformer != null) {
         this.transformer.cancel();
         this.transformer = null;
      }

      if (!this.publishing && this.temp != null) {
         this.temp.delete();
         this.temp = null;
      }

   }

   private JSONArray records() {
      try {
         return new JSONArray(this.a.prefs.getString("exports", "[]"));
      } catch (JSONException var2) {
         return new JSONArray();
      }
   }

   private void record(Uri uri, String tool) {
      JSONArray old = this.records();
      JSONArray updated = new JSONArray();

      try {
         updated.put((new JSONObject()).put("uri", uri.toString()).put("tool", tool));
      } catch (JSONException var6) {
      }

      for(int i = 0; i < old.length(); ++i) {
         updated.put(old.optJSONObject(i));
      }

      this.a.prefs.edit().putString("exports", updated.toString()).apply();
   }

   private void history() {
      this.releasePreview();
      this.a.screen("editorHistory", false);
      this.a.header("Export history", this::home).addView(this.ui.iconButton("sort", "Filter exports", this.ui.accent, () -> {
         List<String> options = new ArrayList(Arrays.asList("All"));

         for(EditorEngine.Tool tool : EditorEngine.Tool.values()) {
            options.add(tool.title);
         }

         this.a.choose("Filter exports", (String[])options.toArray(new String[0]), (value) -> {
            this.historyFilter = value;
            this.history();
         });
      }));
      LinearLayout body = this.a.scrollBody(20);
      this.ui.gap(body, 13);
      JSONArray records = this.records();
      String filter = this.historyFilter;
      if (!filter.equals("All")) {
         body.addView(this.ui.label(filter, 14, this.ui.accent, true));
      }

      if (records.length() == 0) {
         body.addView(this.ui.title("No exports yet", 20));
      } else {
         this.a.worker.execute(() -> {
            List<MediaLibrary.Item> items = new ArrayList();

            for(int i = 0; i < records.length(); ++i) {
               JSONObject entry = records.optJSONObject(i);
               if (entry != null && (filter.equals("All") || filter.equals(entry.optString("tool")))) {
                  Uri uri = Uri.parse(entry.optString("uri"));

                  try {
                     AssetFileDescriptor descriptor = this.a.getContentResolver().openAssetFileDescriptor(uri, "r");

                     try {
                        if (descriptor != null) {
                           items.add(this.a.library.read(uri, (String)null));
                        }
                     } catch (Throwable var12) {
                        if (descriptor != null) {
                           try {
                              descriptor.close();
                           } catch (Throwable var11) {
                              var12.addSuppressed(var11);
                           }
                        }

                        throw var12;
                     }

                     if (descriptor != null) {
                        descriptor.close();
                     }
                  } catch (Exception var13) {
                  }
               }
            }

            this.a.runOnUiThread(() -> {
               if (this.a.page.equals("editorHistory") && body.isAttachedToWindow()) {
                  if (items.isEmpty()) {
                     body.addView(this.ui.title("No matching exports", 20));
                  }

                  for(MediaLibrary.Item item : items) {
                     body.addView(this.a.itemRow(item, () -> this.a.play(Arrays.asList(item), 0), () -> {
                        if (item.video()) {
                           this.a.itemOptions(item);
                        } else {
                           this.a.choose(item.name(), new String[]{"Set as tone", "Share", "File options"}, (value) -> {
                              if (value.equals("Set as tone")) {
                                 this.ringtoneActions(item.uri());
                              } else if (value.equals("Share")) {
                                 this.a.share(item.uri(), "audio/*");
                              } else {
                                 this.a.itemOptions(item);
                              }

                           });
                        }

                     }));
                  }

               }
            });
         });
      }
   }

   private void ringtoneActions(Uri uri) {
      this.a.choose("Use as tone", new String[]{"Ringtone", "Notification", "Alarm", "Contact"}, (value) -> {
         if (value.equals("Contact")) {
            this.contactTone(uri);
         } else {
            this.setTone(uri, value);
         }

      });
   }

   private void contactTone(Uri sound) {
      this.contactSound = sound;
      if (this.a.checkSelfPermission("android.permission.WRITE_CONTACTS") == android.content.pm.PackageManager.PERMISSION_GRANTED) {
         this.contactPermission(true);
      } else {
         this.a.requestPermissions(new String[]{"android.permission.WRITE_CONTACTS"}, 35);
      }

   }

   void contactPermission(boolean granted) {
      if (!granted) {
         this.contactSound = null;
      } else if (this.contactSound != null) {
         try {
            this.a.startActivityForResult(new Intent("android.intent.action.PICK", Contacts.CONTENT_URI), 34);
         } catch (ActivityNotFoundException var3) {
            this.contactSound = null;
            this.a.toast("Contacts picker is unavailable");
         }

      }
   }

   void applyContactTone(Uri contact) {
      Uri sound = this.contactSound;
      this.contactSound = null;
      if (sound != null && contact != null) {
         try {
            ContentValues update = new ContentValues();
            update.put("custom_ringtone", sound.toString());
            int changed = this.a.getContentResolver().update(contact, update, (String)null, (String[])null);
            this.a.toast(changed > 0 ? "Contact ringtone updated" : "Couldn't set the contact ringtone");
         } catch (RuntimeException var5) {
            this.a.toast("Couldn't set the contact ringtone");
         }

      }
   }

   private int type(String name) {
      byte var10000;
      switch (name) {
         case "Notification" -> var10000 = 2;
         case "Alarm" -> var10000 = 4;
         default -> var10000 = 1;
      }

      return var10000;
   }

   private void setTone(Uri uri, String name) {
      if (!System.canWrite(this.a)) {
         this.a.dialog().setTitle("Allow changing system sounds").setMessage("Enable permission for Player X Editor, then select the tone again.").setNegativeButton("Cancel", (DialogInterface.OnClickListener)null).setPositiveButton("Open settings", (d, w) -> this.a.startActivity(new Intent("android.settings.action.MANAGE_WRITE_SETTINGS", Uri.parse("package:" + this.a.getPackageName())))).show();
      } else {
         try {
            ContentValues flags = new ContentValues();
            flags.put(name.equals("Alarm") ? "is_alarm" : (name.equals("Notification") ? "is_notification" : "is_ringtone"), 1);

            try {
               this.a.getContentResolver().update(uri, flags, (String)null, (String[])null);
            } catch (RuntimeException var5) {
            }

            RingtoneManager.setActualDefaultRingtoneUri(this.a, this.type(name), uri);
            this.a.toast(name + " updated");
            if (this.a.page.equals("editorRingtones") || this.a.page.equals("editorPicker")) {
               this.ringtoneManager();
            }
         } catch (RuntimeException var6) {
            this.a.toast("Couldn't set this file as a tone");
         }

      }
   }

   void ringtoneManager() {
      this.a.screen("editorRingtones", false);
      this.a.header("Ringtone manager", this::home);
      LinearLayout body = this.a.scrollBody(20);
      this.ui.gap(body, 12);

      for(String name : new String[]{"Ringtone", "Notification", "Alarm"}) {
         Uri uri = RingtoneManager.getActualDefaultRingtoneUri(this.a, this.type(name));
         Ringtone ringtone = uri == null ? null : RingtoneManager.getRingtone(this.a, uri);
         body.addView(this.a.groupRow("bell", name, ringtone == null ? "Silent" : ringtone.getTitle(this.a), () -> this.picker(EditorEngine.Tool.RINGTONE, false, (items) -> this.setTone(((MediaLibrary.Item)items.get(0)).uri(), name), this::ringtoneManager), (Runnable)null));
      }

      this.ui.gap(body, 14);
      body.addView(this.ui.action("Cut a new ringtone", true, () -> this.picker(EditorEngine.Tool.RINGTONE, false, (items) -> this.start(EditorEngine.Tool.RINGTONE, items), this::ringtoneManager)));
   }

   private String detail(long ms) {
      return MainActivity.time(ms) + "." + Math.max(0L, ms / 100L % 10L);
   }

   void back() {
      switch (this.a.page) {
         case "editorHome" -> this.a.showLibrary();
         case "editorPicker" -> this.pickerBack.run();
         default -> this.home();
      }

   }

   void release() {
      this.releasePreview();
      this.cancel();
   }

   private final class Timeline extends View {
      private final Paint paint = new Paint(1);
      private final int[] colors = new int[]{-3672230, -7484417, -20616, -2970116};
      private int handle;

      Timeline() {
         super(EditorScreen.this.a);
         EditorScreen.this.ui.background(this, EditorScreen.this.ui.panel, 13.0F, false);
         this.setClipToOutline(true);
         this.setContentDescription("Editing timeline");
      }

      protected void onDraw(Canvas canvas) {
         float left = (float)EditorScreen.this.ui.dp(13.0F);
         float width = (float)this.getWidth() - left * 2.0F;
         float top = (float)EditorScreen.this.ui.dp(24.0F);
         float bottom = (float)(this.getHeight() - EditorScreen.this.ui.dp(12.0F));
         EditorEngine.Clip clip = (EditorEngine.Clip)EditorScreen.this.project.clips.get(EditorScreen.this.selectedTrack);
         boolean trim = EditorScreen.this.trimMode();
         long length = Math.max(1L, trim ? clip.item.duration() : EditorScreen.this.project.length());
         this.paint.setTextSize((float)EditorScreen.this.ui.dp(10.0F));
         this.paint.setColor(EditorScreen.this.ui.muted);
         canvas.drawText("00:00", left, (float)EditorScreen.this.ui.dp(15.0F), this.paint);
         String end = MainActivity.time(length);
         canvas.drawText(end, left + width - this.paint.measureText(end), (float)EditorScreen.this.ui.dp(15.0F), this.paint);
         this.paint.setColor(EditorScreen.this.ui.line);
         this.paint.setStrokeWidth((float)EditorScreen.this.ui.dp(1.0F));

         for(int i = 0; i <= 36; ++i) {
            float x = left + width * (float)i / 36.0F;
            canvas.drawLine(x, top - (float)EditorScreen.this.ui.dp(i % 6 == 0 ? 5.0F : 2.0F), x, top, this.paint);
         }

         if (EditorScreen.this.project.tool == EditorEngine.Tool.AUDIO_MIX) {
            for(int i = 0; i < Math.min(6, EditorScreen.this.project.clips.size()); ++i) {
               EditorEngine.Clip track = (EditorEngine.Clip)EditorScreen.this.project.clips.get(i);
               float start = left + width * (float)track.offset / (float)length;
               float finish = start + width * (float)track.length() / (float)length;
               float y = top + (float)EditorScreen.this.ui.dp((float)(6 + i * 34));
               int color = this.colors[i % this.colors.length];
               this.paint.setColor(color & 16777215 | 1073741824);
               canvas.drawRoundRect(start, y, finish, y + (float)EditorScreen.this.ui.dp(29.0F), 5.0F, 5.0F, this.paint);
               this.waveform(canvas, track, start, finish, y + (float)EditorScreen.this.ui.dp(18.0F), (float)EditorScreen.this.ui.dp(9.0F), color);
               this.paint.setColor(EditorScreen.this.ui.text);
               canvas.save();
               canvas.clipRect(start, y, finish, y + (float)EditorScreen.this.ui.dp(29.0F));
               canvas.drawText(track.item.name(), start + (float)EditorScreen.this.ui.dp(4.0F), y + (float)EditorScreen.this.ui.dp(10.0F), this.paint);
               canvas.restore();
            }
         } else if (clip.item.video()) {
            List<Bitmap> strip = (List)EditorScreen.this.frames.getOrDefault(clip.item.uri(), Collections.emptyList());
            this.paint.setColor(EditorScreen.this.ui.raised);
            if (strip.isEmpty()) {
               canvas.drawRect(left, top + (float)EditorScreen.this.ui.dp(5.0F), left + width, bottom, this.paint);
            } else {
               for(int i = 0; i < strip.size(); ++i) {
                  canvas.drawBitmap((Bitmap)strip.get(i), (Rect)null, new RectF(left + width * (float)i / (float)strip.size(), top + (float)EditorScreen.this.ui.dp(5.0F), left + width * (float)(i + 1) / (float)strip.size(), bottom), this.paint);
               }
            }
         } else {
            this.waveform(canvas, clip, left, left + width, (top + bottom) / 2.0F, (bottom - top) / 2.0F, EditorScreen.this.ui.accent);
         }

         if (trim) {
            float start = left + width * (float)clip.start / (float)length;
            float finish = left + width * (float)clip.end / (float)length;
            this.paint.setColor(-1609559788);
            canvas.drawRect(left, top, start, bottom, this.paint);
            canvas.drawRect(finish, top, left + width, bottom, this.paint);
            this.paint.setColor(EditorScreen.this.ui.accent);
            this.paint.setStrokeWidth((float)EditorScreen.this.ui.dp(3.0F));
            canvas.drawLine(start, top, start, bottom, this.paint);
            canvas.drawLine(finish, top, finish, bottom, this.paint);
            canvas.drawRoundRect(start - (float)EditorScreen.this.ui.dp(5.0F), top, start + (float)EditorScreen.this.ui.dp(5.0F), top + (float)EditorScreen.this.ui.dp(16.0F), 4.0F, 4.0F, this.paint);
            canvas.drawRoundRect(finish - (float)EditorScreen.this.ui.dp(5.0F), bottom - (float)EditorScreen.this.ui.dp(16.0F), finish + (float)EditorScreen.this.ui.dp(5.0F), bottom, 4.0F, 4.0F, this.paint);
         }

         float cursor = left + width * (trim ? (float)clip.start + (float)EditorScreen.this.position * clip.speed : (float)EditorScreen.this.position) / (float)length;
         this.paint.setColor(EditorScreen.this.ui.text);
         this.paint.setStrokeWidth((float)EditorScreen.this.ui.dp(1.0F));
         canvas.drawLine(cursor, top - (float)EditorScreen.this.ui.dp(4.0F), cursor, bottom, this.paint);
      }

      private void waveform(Canvas c, EditorEngine.Clip clip, float start, float end, float center, float height, int color) {
         float[] samples = (float[])EditorScreen.this.waves.get(clip.item.uri());
         this.paint.setColor(color);
         this.paint.setStrokeWidth((float)EditorScreen.this.ui.dp(1.0F));
         if (samples == null) {
            c.drawLine(start, center, end, center, this.paint);
         } else {
            for(int i = 0; i < samples.length; ++i) {
               float x = start + (end - start) * (float)i / (float)samples.length;
               float amplitude = Math.max(1.0F, height * samples[i]);
               c.drawLine(x, center - amplitude, x, center + amplitude, this.paint);
            }

         }
      }

      public boolean onTouchEvent(MotionEvent event) {
         int action = event.getActionMasked();
         float margin = (float)EditorScreen.this.ui.dp(13.0F);
         float width = (float)this.getWidth() - margin * 2.0F;
         if (width <= 0.0F) {
            return false;
         } else {
            EditorEngine.Clip clip = (EditorEngine.Clip)EditorScreen.this.project.clips.get(EditorScreen.this.selectedTrack);
            boolean trim = EditorScreen.this.trimMode();
            long length = trim ? clip.item.duration() : EditorScreen.this.project.length();
            long ms = (long)((float)length * Math.max(0.0F, Math.min(1.0F, (event.getX() - margin) / width)));
            if (action == 0) {
               EditorScreen.this.pause();
               this.getParent().requestDisallowInterceptTouchEvent(true);
               this.handle = 0;
               if (trim) {
                  double slop = (double)((float)(length * (long)EditorScreen.this.ui.dp(15.0F)) / width);
                  if ((double)Math.abs(ms - clip.start) < slop && Math.abs(ms - clip.start) <= Math.abs(ms - clip.end)) {
                     this.handle = 1;
                  } else if ((double)Math.abs(ms - clip.end) < slop) {
                     this.handle = 2;
                  }
               }
            }

            if (action == 0 || action == 2 || action == 1) {
               if (this.handle != 0) {
                  EditorScreen.this.trimTo(clip, this.handle == 1, ms);
                  this.invalidate();
               } else {
                  EditorScreen.this.seek(trim ? (long)((float)(ms - clip.start) / clip.speed) : ms);
               }
            }

            if (action == 1 || action == 3) {
               this.getParent().requestDisallowInterceptTouchEvent(false);
               if (this.handle != 0) {
                  EditorScreen.this.rebuild();
               }
            }

            return true;
         }
      }
   }
}
