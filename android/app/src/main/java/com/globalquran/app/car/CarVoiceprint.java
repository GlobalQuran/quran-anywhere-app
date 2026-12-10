package com.globalquran.app.car;

import android.media.MediaCodec;
import android.media.MediaDataSource;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.util.LruCache;

import androidx.annotation.Nullable;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSourceUtil;
import androidx.media3.datasource.DataSpec;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * A verse's voiceprint (design H2): how loud the reciter is through the verse, as 64 values from 0 to 1, read from the verse's own recording
 * before it plays. Android Auto may not show moving pictures (Google's car quality rule SA-1), so instead of the Listen view's moving ripples
 * each verse gets a still picture drawn from its own recitation. The file is read through the player's cache, so it is downloaded once.
 */
@UnstableApi
final class CarVoiceprint {
    static final int BINS = 64;
    private static final LruCache<String, float[]> cache = new LruCache<>(48);

    @Nullable static float[] cached(String url) { return cache.get(url); }

    /** Background thread. Null when the file cannot be read or decoded. */
    @Nullable static float[] load(DataSource.Factory files, String url) {
        float[] c = cache.get(url);
        if (c != null) return c;
        byte[] bytes;
        DataSource ds = files.createDataSource();
        try { ds.open(new DataSpec(Uri.parse(url))); bytes = DataSourceUtil.readToEnd(ds); }
        catch (Exception e) { return null; }
        finally { try { ds.close(); } catch (Exception ignored) { } }
        float[] env = decode(bytes);
        if (env != null) cache.put(url, env);
        return env;
    }

    @Nullable private static float[] decode(byte[] bytes) {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        List<Float> levels = new ArrayList<>();
        try {
            ex.setDataSource(new MediaDataSource() {
                @Override public int readAt(long pos, byte[] buf, int off, int size) {
                    if (pos >= bytes.length) return -1;
                    int n = (int) Math.min(size, bytes.length - pos);
                    System.arraycopy(bytes, (int) pos, buf, off, n);
                    return n;
                }
                @Override public long getSize() { return bytes.length; }
                @Override public void close() { }
            });
            if (ex.getTrackCount() == 0) return null;
            MediaFormat fmt = ex.getTrackFormat(0);
            ex.selectTrack(0);
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            codec.configure(fmt, null, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false;
            int idle = 0;
            while (!outDone && idle < 200) {
                if (!inDone) {
                    int i = codec.dequeueInputBuffer(5000);
                    if (i >= 0) {
                        ByteBuffer in = codec.getInputBuffer(i);
                        int n = in == null ? -1 : ex.readSampleData(in, 0);
                        if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true; }
                        else { codec.queueInputBuffer(i, 0, n, ex.getSampleTime(), 0); ex.advance(); }
                    }
                }
                int o = codec.dequeueOutputBuffer(info, 5000);
                if (o >= 0) {
                    idle = 0;
                    ByteBuffer out = codec.getOutputBuffer(o);
                    if (out != null && info.size > 0) {
                        out.position(info.offset); out.limit(info.offset + info.size);
                        java.nio.ShortBuffer pcm = out.order(ByteOrder.nativeOrder()).asShortBuffer();
                        double sum = 0; int count = 0;
                        for (int k = 0; k < pcm.remaining(); k += 4) { double v = pcm.get(k) / 32768.0; sum += v * v; count++; }
                        if (count > 0) levels.add((float) Math.sqrt(sum / count));
                    }
                    codec.releaseOutputBuffer(o, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                } else idle++;
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (codec != null) { try { codec.stop(); } catch (Exception ignored) { } codec.release(); }
            ex.release();
        }
        if (levels.size() < 4) return null;
        // 64 bins through the verse, scaled to the verse's loudest moment so the shape shows for quiet and loud reciters alike
        float[] env = new float[BINS];
        float max = 0;
        for (int b = 0; b < BINS; b++) {
            int from = b * levels.size() / BINS, to = Math.max(from + 1, (b + 1) * levels.size() / BINS);
            float s = 0; for (int k = from; k < to; k++) s += levels.get(k);
            env[b] = s / (to - from); max = Math.max(max, env[b]);
        }
        if (max <= 0) return null;
        for (int b = 0; b < BINS; b++) env[b] /= max;
        return env;
    }
}
