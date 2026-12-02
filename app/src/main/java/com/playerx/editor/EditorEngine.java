package com.playerx.editor;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCrypto;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore.Video.Media;
import android.view.Surface;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.audio.SpeedProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.Presentation;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.DefaultEncoderFactory;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.Transformer;
import androidx.media3.transformer.VideoEncoderSettings;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

@UnstableApi
final class EditorEngine {
   static Transformer export(Context context, Project project, File target, final Runnable complete, final Consumer<String> failed) {
      List<EditedMediaItem> edited = new ArrayList();

      for(Clip clip : project.clips) {
         edited.add(edited(project, clip));
      }

      List<EditedMediaItemSequence> sequences = new ArrayList();
      if (project.tool == EditorEngine.Tool.AUDIO_MIX) {
         for(int i = 0; i < edited.size(); ++i) {
            Clip clip = (Clip)project.clips.get(i);
            EditedMediaItemSequence.Builder sequence = new EditedMediaItemSequence.Builder(Collections.singleton(1));
            if (clip.offset > 0L) {
               sequence.addGap(clip.offset * 1000L);
            }

            sequences.add(sequence.addItem((EditedMediaItem)edited.get(i)).build());
         }
      } else if (project.tool.outputVideo) {
         EditedMediaItemSequence.Builder sequence = new EditedMediaItemSequence.Builder(new java.util.HashSet<>(Arrays.asList(1, 2)));
         if (project.tool == EditorEngine.Tool.VIDEO_MERGE) {
            sequence.experimentalSetForceAudioTrack(true);
         }

         sequences.add(sequence.addItems(edited).build());
      } else {
         sequences.add(EditedMediaItemSequence.withAudioFrom(edited));
      }

      Transformer.Builder builder = (new Transformer.Builder(context)).setPortraitEncodingEnabled(true).setAudioMimeType("audio/mp4a-latm").addListener(new Transformer.Listener() {
         public void onCompleted(Composition composition, ExportResult result) {
            complete.run();
         }

         public void onError(Composition composition, ExportResult result, ExportException error) {
            failed.accept(error.getErrorCodeName());
         }
      });
      if (project.codec != null) {
         builder.setVideoMimeType(project.codec);
      }

      if (project.bitrate > 0) {
         builder.setEncoderFactory((new DefaultEncoderFactory.Builder(context)).setRequestedVideoEncoderSettings((new VideoEncoderSettings.Builder()).setBitrate(project.bitrate).build()).build());
      }

      Transformer transformer = builder.build();
      transformer.start((new Composition.Builder(sequences)).build(), target.getAbsolutePath());
      return transformer;
   }

   private static EditedMediaItem edited(Project project, final Clip clip) {
      MediaItem.Builder item = (new MediaItem.Builder()).setUri(clip.item.uri());
      if (clip.start > 0L || clip.end > 0L && clip.end < clip.item.duration()) {
         MediaItem.ClippingConfiguration.Builder config = (new MediaItem.ClippingConfiguration.Builder()).setStartPositionMs(clip.start);
         if (clip.end > clip.start) {
            config.setEndPositionMs(clip.end);
         }

         item.setClippingConfiguration(config.build());
      }

      List<AudioProcessor> audio = new ArrayList();
      if (clip.gain != 1.0F || clip.fadeIn != 0L || clip.fadeOut != 0L) {
         audio.add(new Gain(clip.gain, clip.sourceLength(), clip.fadeIn, clip.fadeOut));
      }

      List<Effect> video = new ArrayList();
      if (project.tool.outputVideo && project.resolution > 0) {
         if (project.tool == EditorEngine.Tool.VIDEO_MERGE) {
            int width = project.resolution * 16 / 9;
            video.add(Presentation.createForWidthAndHeight(width / 2 * 2, project.resolution, Presentation.LAYOUT_SCALE_TO_FIT));
         } else {
            video.add(Presentation.createForShortSide(project.resolution));
         }
      }

      EditedMediaItem.Builder builder = (new EditedMediaItem.Builder(item.build())).setRemoveVideo(!project.tool.outputVideo).setRemoveAudio(project.tool.outputVideo && clip.gain == 0.0F).setEffects(new Effects(audio, video));
      if (clip.speed != 1.0F) {
         builder.setSpeed(new SpeedProvider() {
            public float getSpeed(long timeUs) {
               return clip.speed;
            }

            public long getNextSpeedChangeTimeUs(long timeUs) {
               return -9223372036854775807L;
            }
         });
      }

      return builder.build();
   }

   static Uri publish(Context context, Project project, String name, File rendered) throws IOException {
        boolean video = project.tool.outputVideo;
        String extension = video ? ".mp4" : project.wav ? ".wav" : ".m4a";
        String mime = video ? "video/mp4" : project.wav ? "audio/wav" : "audio/mp4";
        Uri collection = video ? Media.EXTERNAL_CONTENT_URI : android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        return MediaOutput.save(context, collection, video ? "Movies" : "Music", name + extension, mime, output -> {
            try (InputStream input = new FileInputStream(rendered)) {
                byte[] buffer = new byte[65536];
                for (int read; (read = input.read(buffer)) != -1;) output.write(buffer, 0, read);
            }
        });
   }

   static void writeWav(Context context, File rendered, File output) throws IOException {
      RandomAccessFile target = new RandomAccessFile(output, "rw");

      try {
         target.setLength(0L);
         target.write(new byte[44]);
         int[] format = new int[2];
         decode(context, Uri.fromFile(rendered), (data, time, rate, channels) -> {
            format[0] = rate;
            format[1] = channels;
            byte[] bytes = new byte[data.remaining()];
            data.get(bytes);
            target.write(bytes);
         });
         long length = target.length() - 44L;
         if (length <= 0L || length > 4294967259L) {
            throw new IOException("Unsupported WAV length");
         }

         ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
         header.put(new byte[]{82, 73, 70, 70}).putInt((int)length + 36).put(new byte[]{87, 65, 86, 69, 102, 109, 116, 32}).putInt(16).putShort((short)1).putShort((short)format[1]).putInt(format[0]).putInt(format[0] * format[1] * 2).putShort((short)(format[1] * 2)).putShort((short)16).put(new byte[]{100, 97, 116, 97}).putInt((int)length);
         target.seek(0L);
         target.write(header.array());
      } catch (Throwable var9) {
         try {
            target.close();
         } catch (Throwable var8) {
            var9.addSuppressed(var8);
         }

         throw var9;
      }

      target.close();
   }

   static float[] waveform(Context context, MediaLibrary.Item item, int bins) {
      float[] peaks = new float[bins];
      if (item.duration() > 0L && item.duration() <= 1800000L) {
         try {
            decode(context, item.uri(), (data, time, rate, channels) -> {
               int frame = 0;

               while(data.remaining() >= channels * 2) {
                  int bin = (int)((time + (long)(frame++) * 1000000L / (long)rate) * (long)bins / (item.duration() * 1000L));
                  if (bin >= bins) {
                     break;
                  }

                  if (bin < 0) {
                     data.position(data.position() + channels * 2);
                  } else {
                     for(int channel = 0; channel < channels; ++channel) {
                        peaks[bin] = Math.max(peaks[bin], Math.abs((float)data.getShort() / 32768.0F));
                     }
                  }
               }

            });
         } catch (RuntimeException | IOException var5) {
         }

         return peaks;
      } else {
         return peaks;
      }
   }

   private static void decode(Context context, Uri uri, Pcm pcm) throws IOException {
      MediaExtractor extractor = new MediaExtractor();
      MediaCodec codec = null;

      try {
         extractor.setDataSource(context, uri, (Map)null);
         MediaFormat format = null;

         for(int i = 0; i < extractor.getTrackCount(); ++i) {
            MediaFormat candidate = extractor.getTrackFormat(i);
            String mime = candidate.getString("mime");
            if (mime != null && mime.startsWith("audio/")) {
               format = candidate;
               extractor.selectTrack(i);
               break;
            }
         }

         if (format == null) {
            throw new IOException("No audio track");
         }

         String mime = format.getString("mime");
         codec = MediaCodec.createDecoderByType(mime);
         format.setInteger("pcm-encoding", 2);
         codec.configure(format, (Surface)null, (MediaCrypto)null, 0);
         codec.start();
         MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
         int rate = format.getInteger("sample-rate");
         int channels = format.getInteger("channel-count");
         boolean sentEnd = false;
         boolean done = false;
         long stalled = SystemClock.elapsedRealtime();

         while(!done) {
            if (SystemClock.elapsedRealtime() - stalled > 7000L) {
               throw new IOException("Audio decoder timed out");
            }

            if (!sentEnd) {
               int input = codec.dequeueInputBuffer(10000L);
               if (input >= 0) {
                  ByteBuffer buffer = codec.getInputBuffer(input);
                  int bytes = extractor.readSampleData(buffer, 0);
                  if (bytes < 0) {
                     codec.queueInputBuffer(input, 0, 0, 0L, 4);
                     sentEnd = true;
                  } else {
                     codec.queueInputBuffer(input, 0, bytes, extractor.getSampleTime(), 0);
                     extractor.advance();
                  }

                  stalled = SystemClock.elapsedRealtime();
               }
            }

            int output = codec.dequeueOutputBuffer(info, 10000L);
            if (output == -2) {
               MediaFormat result = codec.getOutputFormat();
               rate = result.getInteger("sample-rate");
               channels = result.getInteger("channel-count");
               if (result.containsKey("pcm-encoding") && result.getInteger("pcm-encoding") != 2) {
                  throw new IOException("Unsupported PCM encoding");
               }
            } else if (output >= 0) {
               ByteBuffer buffer = codec.getOutputBuffer(output);
               if (buffer != null && info.size > 0) {
                  buffer.position(info.offset);
                  buffer.limit(info.offset + info.size);
                  pcm.read(buffer.order(ByteOrder.LITTLE_ENDIAN), info.presentationTimeUs, rate, channels);
               }

               done = (info.flags & 4) != 0;
               codec.releaseOutputBuffer(output, false);
               stalled = SystemClock.elapsedRealtime();
            }
         }
      } finally {
         if (codec != null) {
            codec.release();
         }

         extractor.release();
      }

   }

   static enum Tool {
      VIDEO_TO_AUDIO("Video to audio", "Extract the audio track", "convert", true, false, false),
      VIDEO_CUT("Video cutter", "Trim a video clip", "scissors", true, true, false),
      AUDIO_CUT("Audio cutter", "Trim and fade an audio clip", "wave", false, false, false),
      AUDIO_MIX("Audio mixer", "Layer audio tracks", "mix", false, false, true),
      AUDIO_MERGE("Audio merger", "Join audio in sequence", "merge", false, false, true),
      AUDIO_CONVERT("Audio converter", "Export to AAC or WAV", "convert", false, false, false),
      AUDIO_SPEED("Audio speed", "Change tempo", "speed", false, false, false),
      AUDIO_VOLUME("Audio volume", "Adjust the output level", "volume", false, false, false),
      VIDEO_COMPRESS("Video compressor", "Change resolution and bitrate", "compress", true, true, false),
      VIDEO_MERGE("Video merger", "Join video clips", "merge", true, true, true),
      VIDEO_CONVERT("Video converter", "Export to H.264 or H.265", "convert", true, true, false),
      VIDEO_SPEED("Video speed", "Slow down or speed up a video", "speed", true, true, false),
      RINGTONE("Set ringtone", "Cut a clip for your phone", "bell", false, false, false);

      final String title;
      final String description;
      final String icon;
      final boolean inputVideo;
      final boolean outputVideo;
      final boolean multi;

      private Tool(String title, String description, String icon, boolean inputVideo, boolean outputVideo, boolean multi) {
         this.title = title;
         this.description = description;
         this.icon = icon;
         this.inputVideo = inputVideo;
         this.outputVideo = outputVideo;
         this.multi = multi;
      }

      // $FF: synthetic method
      private static Tool[] $values() {
         return new Tool[]{VIDEO_TO_AUDIO, VIDEO_CUT, AUDIO_CUT, AUDIO_MIX, AUDIO_MERGE, AUDIO_CONVERT, AUDIO_SPEED, AUDIO_VOLUME, VIDEO_COMPRESS, VIDEO_MERGE, VIDEO_CONVERT, VIDEO_SPEED, RINGTONE};
      }
   }

   static final class Clip {
      final MediaLibrary.Item item;
      long start;
      long end;
      long offset;
      long fadeIn;
      long fadeOut;
      float speed = 1.0F;
      float gain = 1.0F;

      Clip(MediaLibrary.Item item) {
         this.item = item;
         this.end = item.duration();
      }

      long sourceLength() {
         return Math.max(0L, this.end - this.start);
      }

      long length() {
         return (long)((float)this.sourceLength() / this.speed);
      }
   }

   static final class Project {
      final Tool tool;
      final List<Clip> clips = new ArrayList();
      int resolution;
      int bitrate;
      String codec;
      boolean wav;

      Project(Tool tool, List<MediaLibrary.Item> items) {
         this.tool = tool;

         for(MediaLibrary.Item item : items) {
            this.clips.add(new Clip(item));
         }

         if (tool == EditorEngine.Tool.VIDEO_COMPRESS) {
            this.resolution = 720;
            this.bitrate = 2500000;
         }

         if (tool == EditorEngine.Tool.VIDEO_MERGE) {
            this.resolution = 720;
         }

         if (tool == EditorEngine.Tool.VIDEO_CONVERT) {
            this.codec = "video/avc";
         }

         if (tool == EditorEngine.Tool.RINGTONE && !this.clips.isEmpty()) {
            Clip clip = (Clip)this.clips.get(0);
            if (clip.end > 30000L) {
               clip.end = 30000L;
            }
         }

      }

      long length() {
         return this.tool == EditorEngine.Tool.AUDIO_MIX ? this.clips.stream().mapToLong((c) -> c.offset + c.length()).max().orElse(0L) : this.clips.stream().mapToLong(Clip::length).sum();
      }
   }

   private static final class Gain extends BaseAudioProcessor {
      final float gain;
      final long duration;
      final long fadeIn;
      final long fadeOut;
      long frames;

      Gain(float gain, long duration, long fadeIn, long fadeOut) {
         this.gain = gain;
         this.duration = duration;
         this.fadeIn = fadeIn;
         this.fadeOut = fadeOut;
      }

      protected AudioProcessor.AudioFormat onConfigure(AudioProcessor.AudioFormat format) throws AudioProcessor.UnhandledAudioFormatException {
         if (format.encoding != 2) {
            throw new AudioProcessor.UnhandledAudioFormatException(format);
         } else {
            return format;
         }
      }

      protected void onFlush(AudioProcessor.StreamMetadata metadata) {
         this.frames = 0L;
      }

      public void queueInput(ByteBuffer input) {
         ByteBuffer output = this.replaceOutputBuffer(input.remaining()).order(ByteOrder.nativeOrder());

         while(input.remaining() >= this.inputAudioFormat.bytesPerFrame) {
            double time = (double)1000.0F * (double)(this.frames++) / (double)this.inputAudioFormat.sampleRate;
            double ramp = (double)1.0F;
            if (this.fadeIn > 0L) {
               ramp = Math.min(ramp, time / (double)this.fadeIn);
            }

            if (this.fadeOut > 0L && this.duration > 0L) {
               ramp = Math.min(ramp, Math.max((double)0.0F, ((double)this.duration - time) / (double)this.fadeOut));
            }

            for(int ch = 0; ch < this.inputAudioFormat.channelCount; ++ch) {
               int value = (int)((double)((float)input.getShort() * this.gain) * ramp);
               output.putShort((short)Math.max(-32768, Math.min(32767, value)));
            }
         }

         output.flip();
      }
   }

   private interface Pcm {
      void read(ByteBuffer var1, long var2, int var4, int var5) throws IOException;
   }
}
