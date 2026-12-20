package app.inairos.toolkit;

import android.content.Context;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.StatFs;
import android.util.Log;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Records the USB camera to an MP4 (H.264, no sound) beside the camera photos. Frames come from
 * the native stream's recording tap. The recorder has its own thread and its own reference to the
 * tap, so the camera stream can end first: the recording then stops and is saved.
 */
final class CameraRecorder {
    /** Where frames come from: the camera stream's tap, or a test source. */
    interface Frames {
        /** Same contract as {@link UvcStream#tapCopy}. */
        int copy(int last, int timeoutMs, ByteBuffer y, int yRow, ByteBuffer u, ByteBuffer v, int uvRow, int uvPixel);
        /** Called once, last. */
        void release();
    }

    /** Frames from a native recording tap ({@link UvcStream#tapAttach}). */
    static Frames fromTap(long tap) {
        return new Frames() {
            @Override public int copy(int last, int timeoutMs, ByteBuffer y, int yRow, ByteBuffer u, ByteBuffer v,
                    int uvRow, int uvPixel) {
                return UvcStream.tapCopy(tap, last, timeoutMs, y, yRow, u, v, uvRow, uvPixel);
            }
            @Override public void release() { UvcStream.tapRelease(tap); }
        };
    }

    interface Listener {
        /** Once, on the recorder thread, after the recording has ended and been saved or dropped. */
        void ended(CameraRecorder recorder, boolean saved, String message);
    }

    static final long MAX_MS = 30L * 60_000L;
    private static final long START_FREE_BYTES = 200L << 20, STOP_FREE_BYTES = 100L << 20;
    private static final String TAG = "INAIRPodCamera";
    private static final int FRAME_RATE = 30, FRAME_WAIT_MS = 100;
    private static final long EOS_WAIT_NS = 3_000_000_000L, SPACE_CHECK_NS = 2_000_000_000L;

    private final Context context;
    private final Frames frames;
    private final int width, height, frameRate;
    private final Listener listener;
    private final int orientation;
    private final boolean fullScope;
    private final Thread thread;
    private volatile boolean stopping, paused;
    private volatile Uri savedUri;

    CameraRecorder(Context context, Frames frames, int width, int height, Listener listener) {
        this(context, frames, width, height, FRAME_RATE, listener);
    }

    CameraRecorder(Context context, Frames frames, int width, int height, int frameRate, Listener listener) {
        this(context, frames, width, height, frameRate, 0, false, listener);
    }

    CameraRecorder(Context context, Frames frames, int width, int height, int frameRate,
                   int turns, boolean fullScope, Listener listener) {
        orientation = ((-turns)&3)*90;
        this.fullScope = fullScope;
        this.frameRate = frameRate;
        this.context = context.getApplicationContext();
        this.frames = frames;
        this.width = width;
        this.height = height;
        this.listener = listener;
        thread = new Thread(this::run, "INAIRCameraRecorder");
    }

    void start() { thread.start(); }
    /** Ends the recording; it is saved on the recorder thread. */
    void finish() { stopping = true; }
    void pause(boolean value) { paused = value; }
    /** The saved video, once {@link Listener#ended} reported it saved. */
    Uri savedUri() { return savedUri; }

    /** Enough free storage to start a recording. */
    static boolean roomToStart() { return freeBytes() >= START_FREE_BYTES; }

    private static long freeBytes() {
        try { return new StatFs(Environment.getDataDirectory().getPath()).getAvailableBytes(); }
        catch (RuntimeException unknown) { return Long.MAX_VALUE; }
    }

    private void run() {
        boolean saved = false;
        String message = "Couldn't record video";
        Uri uri = null;
        ParcelFileDescriptor file = null;
        MediaCodec codec = null;
        MediaMuxer muxer = null;
        boolean codecStarted = false, muxing = false;
        try {
            uri = WidgetScreenshotStore.createCameraVideo(context);
            file = context.getContentResolver().openFileDescriptor(uri, "rw");
            if (file == null) throw new IOException("No video file");
            MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            format.setInteger(MediaFormat.KEY_FRAME_RATE, frameRate);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            codec = encoder(format);
            codecStarted = true;
            muxer = new MediaMuxer(file.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            if (orientation != 0) muxer.setOrientationHint(orientation);
            Log.i(TAG, "Recording started " + width + "x" + height);

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            String note = "";
            int track = -1, lastFrame = 0, held = -1, samples = 0;
            Image heldImage = null;
            int heldSize = 0;
            long startNs = -1, pausedNs = 0, pauseAt = -1, lastUs = -1, eosDeadline = 0;
            long stopDeadline = 0;
            long spaceCheckedAt = System.nanoTime();
            boolean inputDone = false, outputDone = false;
            while (!outputDone) {
                long now = System.nanoTime();
                if (!inputDone) {
                    boolean pausedNow = paused;
                    if (pausedNow && pauseAt < 0) pauseAt = now;
                    if (!pausedNow && pauseAt >= 0) { pausedNs += now - pauseAt; pauseAt = -1; }
                    long recordedNs = startNs < 0 ? 0 : (pauseAt >= 0 ? pauseAt : now) - startNs - pausedNs;
                    if (recordedNs >= MAX_MS * 1_000_000L) { note = " (30 min limit)"; stopping = true; }
                    if (now - spaceCheckedAt > SPACE_CHECK_NS) {
                        spaceCheckedAt = now;
                        if (freeBytes() < STOP_FREE_BYTES) { note = " (storage almost full)"; stopping = true; }
                    }
                    if (stopping) {
                        // An encoder that never returns an input slot must not own
                        // the recording session indefinitely after Stop or detach.
                        if (stopDeadline == 0) stopDeadline = now + EOS_WAIT_NS;
                        if (now >= stopDeadline) throw new IllegalStateException("Encoder stop timed out");
                        if (held < 0) held = codec.dequeueInputBuffer(100_000);
                        if (held >= 0) {
                            codec.queueInputBuffer(held, 0, 0, Math.max(lastUs + 1, 0),
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            held = -1;
                            heldImage = null;
                            inputDone = true;
                            eosDeadline = now + EOS_WAIT_NS;
                        }
                    } else if (pausedNow) {
                        try { Thread.sleep(30); } catch (InterruptedException interrupted) { stopping = true; }
                    } else {
                        if (held < 0) {
                            held = codec.dequeueInputBuffer(20_000);
                            if (held >= 0) {
                                ByteBuffer whole = codec.getInputBuffer(held);
                                heldSize = whole == null ? width * height * 3 / 2 : whole.capacity();
                                heldImage = codec.getInputImage(held);
                                if (heldImage == null) throw new IllegalStateException("No input image");
                            }
                        }
                        if (held >= 0) {
                            Image.Plane[] planes = heldImage.getPlanes();
                            if (planes.length != 3 || planes[0].getPixelStride() != 1
                                    || planes[1].getPixelStride() != planes[2].getPixelStride()
                                    || planes[1].getRowStride() != planes[2].getRowStride()
                                    || heldImage.getWidth() < width || heldImage.getHeight() < height)
                                throw new IllegalStateException("Unexpected encoder layout");
                            int got = frames.copy(lastFrame, FRAME_WAIT_MS,
                                    planes[0].getBuffer(), planes[0].getRowStride(),
                                    planes[1].getBuffer(), planes[2].getBuffer(),
                                    planes[1].getRowStride(), planes[1].getPixelStride());
                            if (got == -1) {
                                stopping = true; // The camera stream ended (page left, unplugged, error).
                            } else if (got < -1) {
                                throw new IllegalStateException("Frame copy refused");
                            } else if (got > 0) {
                                lastFrame = got;
                                // A pause/stop can arrive during scaling. Keep the slot, drop
                                // that sample and let the outer loop handle the new state.
                                if (paused || stopping) continue;
                                long arrived = System.nanoTime();
                                if (startNs < 0) { startNs = arrived; pausedNs = 0; }
                                long us = (arrived - startNs - pausedNs) / 1000L;
                                if (us <= lastUs) us = lastUs + 1;
                                lastUs = us;
                                codec.queueInputBuffer(held, 0, heldSize, us, 0);
                                held = -1;
                                heldImage = null;
                            }
                        }
                    }
                }
                for (;;) {
                    int out = codec.dequeueOutputBuffer(info, inputDone ? 10_000 : 0);
                    if (out == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (inputDone && System.nanoTime() > eosDeadline) outputDone = true;
                        break;
                    }
                    if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxing) {
                            track = muxer.addTrack(codec.getOutputFormat());
                            muxer.start();
                            muxing = true;
                        }
                        continue;
                    }
                    if (out < 0) continue;
                    ByteBuffer data = codec.getOutputBuffer(out);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0;
                    if (info.size > 0 && muxing && data != null) {
                        data.position(info.offset);
                        data.limit(info.offset + info.size);
                        muxer.writeSampleData(track, data, info);
                        samples++;
                    }
                    codec.releaseOutputBuffer(out, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) { outputDone = true; break; }
                }
            }
            if (muxing && samples > 0) {
                muxer.stop();
                muxing = false;
                muxer.release();
                muxer = null;
                file.close();
                file = null;
                WidgetScreenshotStore.publishCameraVideo(context, uri);
                savedUri = uri;
                saved = true;
                message = "Video saved" + note;
                Log.i(TAG, "Recording saved, " + samples + " samples");
            } else {
                message = "Recording was empty";
            }
        } catch (IOException | RuntimeException failure) {
            Log.w(TAG, "Recording failed: " + failure.getClass().getSimpleName());
        } finally {
            if (muxer != null) {
                try { if (muxing) muxer.stop(); } catch (RuntimeException ignored) {}
                try { muxer.release(); } catch (RuntimeException ignored) {}
            }
            if (codec != null) {
                try { if (codecStarted) codec.stop(); } catch (RuntimeException ignored) {}
                try { codec.release(); } catch (RuntimeException ignored) {}
            }
            if (file != null) { try { file.close(); } catch (IOException ignored) {} }
            if (!saved && uri != null) WidgetScreenshotStore.discardCameraVideo(context, uri);
            frames.release();
            listener.ended(this, saved, message);
        }
    }

    /** About 0.33 bits per pixel per frame: 3 Mbit/s at 640 x 480. */
    // Targets observed for DEPSTECHCAM 1.90. Only Full camera view uses these rates.
    static int target(int width, int height, boolean fullScope) {
        if (fullScope && width == 2560 && height == 1440) return 27_648_000;
        if (fullScope && width == 1920 && height == 1080) return 15_552_000;
        return bitRate(width,height);
    }

    private MediaCodec encoder(MediaFormat format) throws IOException {
        int fallback = bitRate(width,height);
        int rate = target(width,height,fullScope);
        while (true) {
            MediaCodec next = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            try {
                if (rate != fallback) {
                    MediaCodecInfo.VideoCapabilities caps = next.getCodecInfo()
                            .getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).getVideoCapabilities();
                    rate = caps.getBitrateRange().clamp(rate);
                }
                format.setInteger(MediaFormat.KEY_BIT_RATE, rate);
                next.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                next.start();
                return next;
            } catch (RuntimeException rejected) {
                try { next.release(); } catch (RuntimeException ignored) {}
                if (rate == fallback) throw rejected;
                // One fallback before polling any frames or starting the muxer.
                rate = fallback;
            }
        }
    }

    private static int bitRate(int width, int height) {
        long rate = (long) width * height * FRAME_RATE / 3L;
        return (int) Math.max(1_000_000L, Math.min(12_000_000L, rate));
    }
}
