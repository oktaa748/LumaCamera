package com.luma.camera;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.graphics.ImageFormat;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import androidx.camera.core.ImageProxy;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import kotlin.Pair;

/**
 * Live Photo capture and packaging engine.
 * CameraX supplies analysis frames; this class buffers them, encodes AVC,
 * and packages the MP4 as a Google Motion Photo JPEG.
 */
public final class LivePhotoEngine {
    public static final int FPS = 15;
    private static final long BUFFER_NS = 6_500_000_000L;
    private static final long FRAME_INTERVAL_NS = 1_000_000_000L / FPS;

    private LivePhotoEngine() {}
    private static volatile String lastError = "unknown";
    public static String lastError() { return lastError; }

    public static final class Frame {
        public final long tNs;
        public final byte[] jpeg;
        public Frame(long timestampNs, byte[] data) {
            tNs = timestampNs;
            jpeg = data;
        }
    }

    public static final class FrameRing {
        private final ArrayDeque<Frame> frames = new ArrayDeque<>();
        private volatile int width;
        private volatile int height;
        private volatile int rotation;
        private long lastNs;

        public void onFrame(ImageProxy image) {
            long now = System.nanoTime();
            if (now - lastNs < FRAME_INTERVAL_NS) return;
            lastNs = now;
            try {
                byte[] nv21 = yuvToNv21(image);
                ByteArrayOutputStream out = new ByteArrayOutputStream(90_000);
                new YuvImage(nv21, ImageFormat.NV21, image.getWidth(), image.getHeight(), null)
                        .compressToJpeg(new Rect(0, 0, image.getWidth(), image.getHeight()), 90, out);
                width = image.getWidth();
                height = image.getHeight();
                rotation = image.getImageInfo().getRotationDegrees();
                synchronized (frames) {
                    frames.addLast(new Frame(now, out.toByteArray()));
                    while (!frames.isEmpty() && now - frames.peekFirst().tNs > BUFFER_NS) {
                        frames.removeFirst();
                    }
                }
            } catch (Exception ignored) {
                // A dropped analysis frame must not interrupt the camera pipeline.
            }
        }

        public int count() {
            synchronized (frames) { return frames.size(); }
        }

        /** True only when the rolling buffer already contains the requested pre-shutter interval. */
        public boolean hasPreRoll(long markNs, long requiredNs) {
            synchronized (frames) {
                return !frames.isEmpty() && frames.peekFirst().tNs <= markNs - requiredNs;
            }
        }

        public List<Frame> snapshot(long fromNs, long toNs) {
            synchronized (frames) {
                List<Frame> result = new ArrayList<>();
                for (Frame frame : frames) {
                    if (frame.tNs >= fromNs && frame.tNs <= toNs) result.add(frame);
                }
                return result;
            }
        }

        public int getWidth() { return width; }
        public int getHeight() { return height; }
        public int getRotation() { return rotation; }
    }

    /**
     * Selects the cleanest still-like frame from the complete Live Photo window.
     * Sharpness is estimated with sampled Laplacian variance; exposure and clipped
     * highlights/shadows temper the score so noisy or badly exposed frames do not win.
     */
    public static Frame selectBestFrame(List<Frame> frames) {
        if (frames == null || frames.isEmpty()) return null;
        Frame best = null;
        double bestScore = -1.0;
        for (Frame frame : frames) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 4;
            Bitmap bitmap = BitmapFactory.decodeByteArray(frame.jpeg, 0, frame.jpeg.length, options);
            if (bitmap == null) continue;
            try {
                int w = bitmap.getWidth(), h = bitmap.getHeight();
                if (w < 8 || h < 8) continue;
                int[] px = new int[w * h];
                bitmap.getPixels(px, 0, w, 0, 0, w, h);
                long sum = 0L;
                int clipped = 0, total = 0;
                int[] gray = new int[px.length];
                for (int i = 0; i < px.length; i++) {
                    int c = px[i];
                    int y = ((((c >> 16) & 255) * 77) + (((c >> 8) & 255) * 150)
                            + ((c & 255) * 29)) >> 8;
                    gray[i] = y;
                    sum += y;
                    if (y < 8 || y > 247) clipped++;
                    total++;
                }
                double mean = (double) sum / Math.max(1, total);
                double lapSum = 0.0, lapSq = 0.0;
                int samples = 0;
                for (int y = 2; y < h - 2; y += 2) {
                    int row = y * w;
                    for (int x = 2; x < w - 2; x += 2) {
                        int i = row + x;
                        int lap = (4 * gray[i]) - gray[i - 1] - gray[i + 1]
                                - gray[i - w] - gray[i + w];
                        lapSum += lap;
                        lapSq += (double) lap * lap;
                        samples++;
                    }
                }
                if (samples == 0) continue;
                double variance = Math.max(0.0, lapSq / samples
                        - (lapSum / samples) * (lapSum / samples));
                double exposure = Math.max(0.18, 1.0 - Math.abs(mean - 124.0) / 170.0);
                double clipping = (double) clipped / Math.max(1, total);
                double score = Math.log1p(variance) * exposure * Math.max(0.15, 1.0 - clipping * 2.5);
                if (score > bestScore) {
                    bestScore = score;
                    best = frame;
                }
            } finally {
                bitmap.recycle();
            }
        }
        return best != null ? best : frames.get(frames.size() / 2);
    }

    private static byte[] yuvToNv21(ImageProxy image) {
        int w = image.getWidth();
        int h = image.getHeight();
        byte[] out = new byte[w * h * 3 / 2];
        ImageProxy.PlaneProxy[] planes = image.getPlanes();
        ImageProxy.PlaneProxy yp = planes[0], up = planes[1], vp = planes[2];
        ByteBuffer y = yp.getBuffer().duplicate();
        ByteBuffer u = up.getBuffer().duplicate();
        ByteBuffer v = vp.getBuffer().duplicate();
        int pos = 0;
        for (int row = 0; row < h; row++) {
            y.position(row * yp.getRowStride());
            y.get(out, pos, w);
            pos += w;
        }
        for (int row = 0; row < h / 2; row++) {
            for (int col = 0; col < w / 2; col++) {
                out[pos++] = v.get(row * vp.getRowStride() + col * vp.getPixelStride());
                out[pos++] = u.get(row * up.getRowStride() + col * up.getPixelStride());
            }
        }
        return out;
    }

    private static void fillYuv(Image image, Bitmap bitmap) {
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        int[] pixels = new int[w * h];
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
        Image.Plane[] planes = image.getPlanes();
        Image.Plane yp = planes[0], up = planes[1], vp = planes[2];
        ByteBuffer y = yp.getBuffer(), u = up.getBuffer(), v = vp.getBuffer();
        for (int row = 0; row < h; row++) {
            for (int col = 0; col < w; col++) {
                int c = pixels[row * w + col];
                int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
                int yi = ((66 * r + 129 * g + 25 * b + 128) >> 8) + 16;
                y.put(row * yp.getRowStride() + col * yp.getPixelStride(), (byte) clamp(yi));
                if ((row & 1) == 0 && (col & 1) == 0) {
                    int ui = ((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128;
                    int vi = ((112 * r - 94 * g - 18 * b + 128) >> 8) + 128;
                    u.put((row / 2) * up.getRowStride() + (col / 2) * up.getPixelStride(), (byte) clamp(ui));
                    v.put((row / 2) * vp.getRowStride() + (col / 2) * vp.getPixelStride(), (byte) clamp(vi));
                }
            }
        }
    }

    private static int clamp(int value) { return Math.max(0, Math.min(255, value)); }

    public static boolean encodeFramesToMp4(
            List<Frame> frames, int width, int height, int rotation, File output,
            List<Pair<Float, Float>> corrections) {
        MediaCodec codec = null;
        MediaMuxer muxer = null;
        boolean muxerStarted = false;
        try {
            MediaFormat format = MediaFormat.createVideoFormat(
                    MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            format.setInteger(MediaFormat.KEY_BIT_RATE, 10_000_000);
            format.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);

            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();

            muxer = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            muxer.setOrientationHint(rotation);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long frameUs = 1_000_000L / FPS;
            long firstFrameNs = frames.isEmpty() ? 0L : frames.get(0).tNs;
            long previousPtsUs = -1L;
            int track = -1, index = 0;
            boolean inputDone = false, outputDone = false;

            while (!outputDone) {
                if (!inputDone) {
                    int inputIndex = codec.dequeueInputBuffer(10_000);
                    if (inputIndex >= 0) {
                        if (index >= frames.size()) {
                            long endPtsUs = Math.max(0L, previousPtsUs + frameUs);
                            codec.queueInputBuffer(inputIndex, 0, 0, endPtsUs,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            Frame frame = frames.get(index);
                            Bitmap bitmap = BitmapFactory.decodeByteArray(frame.jpeg, 0, frame.jpeg.length);
                            Image inputImage = codec.getInputImage(inputIndex);
                            Pair<Float, Float> shift = corrections != null && index < corrections.size()
                                    ? corrections.get(index) : null;
                            Bitmap use = bitmap;
                            if (bitmap != null && shift != null && bitmap.getWidth() == width
                                    && bitmap.getHeight() == height) {
                                use = stabilizedFrame(bitmap, shift);
                            }
                            if (use == null || inputImage == null
                                    || use.getWidth() != width || use.getHeight() != height) {
                                if (use != null && use != bitmap) use.recycle();
                                if (bitmap != null) bitmap.recycle();
                                throw new IllegalStateException("Invalid Live Photo input frame");
                            }
                            fillYuv(inputImage, use);
                            if (use != bitmap) use.recycle();
                            bitmap.recycle();
                            // Preserve real capture intervals. A fixed index/FPS timestamp compresses
                            // dropped or delayed analysis frames and makes the Live Photo play too fast.
                            long ptsUs = Math.max(previousPtsUs + 1L,
                                    Math.max(0L, (frame.tNs - firstFrameNs) / 1_000L));
                            codec.queueInputBuffer(inputIndex, 0, width * height * 3 / 2,
                                    ptsUs, 0);
                            previousPtsUs = ptsUs;
                            index++;
                        }
                    }
                }

                int outputIndex = codec.dequeueOutputBuffer(info, 10_000);
                if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                    muxerStarted = true;
                } else if (outputIndex >= 0) {
                    ByteBuffer buffer = codec.getOutputBuffer(outputIndex);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0;
                    if (buffer != null && info.size > 0 && muxerStarted) {
                        buffer.position(info.offset);
                        buffer.limit(info.offset + info.size);
                        muxer.writeSampleData(track, buffer, info);
                    }
                    codec.releaseOutputBuffer(outputIndex, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
                }
            }
            return muxerStarted;
        } catch (Exception error) {
            lastError = error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage());
            return false;
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignored) {}
                try { codec.release(); } catch (Exception ignored) {}
            }
            if (muxer != null) {
                if (muxerStarted) try { muxer.stop(); } catch (Exception ignored) {}
                try { muxer.release(); } catch (Exception ignored) {}
            }
        }
    }

    private static Bitmap stabilizedFrame(Bitmap source, Pair<Float, Float> shift) {
        int w = source.getWidth(), h = source.getHeight();
        Bitmap result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        android.graphics.Matrix matrix = new android.graphics.Matrix();
        matrix.postTranslate(-w / 2f, -h / 2f);
        matrix.postScale(1.07f, 1.07f);
        matrix.postTranslate(w / 2f + shift.getFirst(), h / 2f + shift.getSecond());
        new android.graphics.Canvas(result).drawBitmap(
                source, matrix, new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        return result;
    }

    private static final float STAB_ZOOM = 1.07f;

    private static final class Gray {
        final int width, height;
        final byte[] data;
        Gray(int width, int height, byte[] data) { this.width = width; this.height = height; this.data = data; }
    }

    /** Estimates and smooths inter-frame movement for the Live Photo stabilization crop. */
    public static List<Pair<Float, Float>> stabilizationPath(List<Frame> frames, int frameWidth, int frameHeight) {
        int n = frames.size();
        List<Pair<Float, Float>> zero = new ArrayList<>();
        for (int i = 0; i < n; i++) zero.add(new Pair<>(0f, 0f));
        if (n < 4) return zero;
        List<Gray> coarse = new ArrayList<>(n), fine = new ArrayList<>(n);
        for (Frame frame : frames) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 2;
            Bitmap bitmap = BitmapFactory.decodeByteArray(frame.jpeg, 0, frame.jpeg.length, options);
            if (bitmap == null) return zero;
            coarse.add(toGray(bitmap, 90));
            fine.add(toGray(bitmap, 180));
            bitmap.recycle();
        }
        float[] px = new float[n], py = new float[n];
        for (int i = 1; i < n; i++) {
            int[] c = searchShift(coarse.get(i - 1), coarse.get(i), 0, 0, 6, 1);
            int[] f = searchShift(fine.get(i - 1), fine.get(i), c[0] * 2, c[1] * 2, 2, 1);
            px[i] = px[i - 1] + f[0];
            py[i] = py[i - 1] + f[1];
        }
        float scale = frameWidth / 180f;
        float limit = (STAB_ZOOM - 1f) / 2f * Math.min(frameWidth, frameHeight) * .9f;
        List<Pair<Float, Float>> result = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int from = Math.max(0, i - 7), to = Math.min(n - 1, i + 7);
            float sx = 0f, sy = 0f;
            for (int k = from; k <= to; k++) { sx += px[k]; sy += py[k]; }
            float count = to - from + 1;
            float dx = clampFloat((sx / count - px[i]) * scale, -limit, limit);
            float dy = clampFloat((sy / count - py[i]) * scale, -limit, limit);
            result.add(new Pair<>(dx, dy));
        }
        return result;
    }

    private static float clampFloat(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static Gray toGray(Bitmap bitmap, int targetWidth) {
        int targetHeight = Math.max(8, Math.round(targetWidth * (float) bitmap.getHeight() / bitmap.getWidth()));
        Bitmap scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true);
        int[] pixels = new int[targetWidth * targetHeight];
        scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight);
        if (scaled != bitmap) scaled.recycle();
        byte[] data = new byte[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            int c = pixels[i];
            data[i] = (byte) ((((c >> 16) & 255) * 77 + ((c >> 8) & 255) * 150 + (c & 255) * 29) >> 8);
        }
        return new Gray(targetWidth, targetHeight, data);
    }

    private static int[] searchShift(Gray ref, Gray cur, int dx0, int dy0, int radius, int stride) {
        int w = ref.width, h = ref.height;
        long best = Long.MAX_VALUE;
        int bestX = dx0, bestY = dy0;
        for (int dy = dy0 - radius; dy <= dy0 + radius; dy++) {
            for (int dx = dx0 - radius; dx <= dx0 + radius; dx++) {
                int x0 = Math.max(w / 4, -dx), x1 = Math.min(w * 3 / 4, w - dx);
                int y0 = Math.max(h / 4, -dy), y1 = Math.min(h * 3 / 4, h - dy);
                if (x1 <= x0 || y1 <= y0) continue;
                long sad = 0L;
                int count = 0;
                for (int y = y0; y < y1; y += stride) {
                    int ro = y * w, co = (y + dy) * w + dx;
                    for (int x = x0; x < x1; x += stride) {
                        sad += Math.abs((ref.data[ro + x] & 255) - (cur.data[co + x] & 255));
                        count++;
                    }
                }
                if (count == 0) continue;
                long score = sad * 1024L / count;
                if (score < best) { best = score; bestX = dx; bestY = dy; }
            }
        }
        return new int[]{bestX, bestY};
    }

    /** Packages a JPEG and its MP4 motion segment using Google Motion Photo XMP metadata. */
    public static byte[] buildMotionPhoto(byte[] jpeg, byte[] mp4, long presentationUs) {
        String xmp = "<?xpacket begin=\"\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>"
                + "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"><rdf:Description rdf:about=\"\" xmlns:GCamera=\"http://ns.google.com/photos/1.0/camera/\" xmlns:Container=\"http://ns.google.com/photos/1.0/container/\" xmlns:Item=\"http://ns.google.com/photos/1.0/container/item/\" GCamera:MotionPhoto=\"1\" GCamera:MotionPhotoVersion=\"1\" GCamera:MotionPhotoPresentationTimestampUs=\"" + presentationUs
                + "\" GCamera:MicroVideo=\"1\" GCamera:MicroVideoVersion=\"1\" GCamera:MicroVideoOffset=\"" + mp4.length
                + "\" GCamera:MicroVideoPresentationTimestampUs=\"" + presentationUs
                + "\"><Container:Directory><rdf:Seq><rdf:li rdf:parseType=\"Resource\"><Container:Item Item:Mime=\"image/jpeg\" Item:Semantic=\"Primary\" Item:Length=\"0\" Item:Padding=\"0\"/></rdf:li><rdf:li rdf:parseType=\"Resource\"><Container:Item Item:Mime=\"video/mp4\" Item:Semantic=\"MotionPhoto\" Item:Length=\"" + mp4.length
                + "\" Item:Padding=\"0\"/></rdf:li></rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta><?xpacket end=\"w\"?>";
        byte[] header = "http://ns.adobe.com/xap/1.0/\0".getBytes(Charset.forName("ISO-8859-1"));
        byte[] xmpBytes = xmp.getBytes(StandardCharsets.UTF_8);
        int segmentLength = 2 + header.length + xmpBytes.length;
        int at = 2;
        while (at + 4 < jpeg.length && (jpeg[at] & 255) == 255) {
            int marker = jpeg[at + 1] & 255;
            if (marker != 0xE0 && marker != 0xE1) break;
            int length = ((jpeg[at + 2] & 255) << 8) | (jpeg[at + 3] & 255);
            at += 2 + length;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(jpeg.length + mp4.length + segmentLength + 4);
        try {
            out.write(jpeg, 0, at);
            out.write(0xFF); out.write(0xE1);
            out.write((segmentLength >> 8) & 255); out.write(segmentLength & 255);
            out.write(header); out.write(xmpBytes);
            out.write(jpeg, at, jpeg.length - at);
            out.write(mp4);
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
        return out.toByteArray();
    }
}
