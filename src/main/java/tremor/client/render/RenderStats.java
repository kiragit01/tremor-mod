package tremor.client.render;

import java.util.Arrays;

/**
 * Per-frame cost counters of the deformation renderer and the smoothness of the bump's motion, read by benchmarks
 * (dev autotest). Render thread only.
 * <p>
 * Smoothness: the speed of the drawn bump centre is measured between consecutive frames (displacement / real time).
 * Interpolation that jerks (snapping to snapshots, clock jumps, stalls) shows up as a large spread of these speeds.
 */
public final class RenderStats {
    /** Frame-to-frame speeds kept for percentiles; later frames still count in the mean and maximum. */
    private static final int MAX_SAMPLES = 1 << 16;
    /** Frames whose centre moved less than this (blocks/s) count as standing still and are left out. */
    private static final double MIN_SPEED = 0.05;
    /** Frames closer together than this are skipped: their timing noise would dominate the speed. */
    private static final long MIN_FRAME_NANOS = 200_000;

    private static long frames;
    private static long nanos;
    private static long copies;
    private static long vertices;
    /** Of {@link #nanos}: the part spent working out the frame (heights, bakes, the columns to draw), not drawing. */
    private static long prepare;

    private static boolean hasLast;
    private static double lastX, lastY, lastZ;
    private static long lastNanos;
    private static int motionFrames;
    private static double speedSum;
    private static double speedMax;
    private static double[] speeds = new double[1024];
    private static double lastSpeed = Double.NaN;
    private static double[] jumps = new double[1024];
    private static int jumpCount;

    private RenderStats() {
    }

    /** Called once per rendered frame in which the renderer had something to draw. */
    public static void record(long frameNanos, int frameCopies, int frameVertices) {
        frames++;
        nanos += frameNanos;
        copies += frameCopies;
        vertices += frameVertices;
        worst = Math.max(worst, frameNanos);
        if (traceParts != null) {
            traceParts.put("#vertices", (long) frameVertices);
        }
    }

    /** The longest single frame of {@link #record}, and the named parts of its time ({@link #part}), in order. */
    private static long worst;
    private static final java.util.Map<String, long[]> parts = new java.util.LinkedHashMap<>();

    /** This frame's parts by name, kept only while a frame trace runs (dev: tremor.client.dev.FrameTrace). */
    public static java.util.Map<String, Long> traceParts;

    /** Of a recorded frame's time, the part spent on {@code name} (a renderer's own breakdown, for a bench). */
    public static void part(String name, long partNanos) {
        if (traceParts != null) {
            traceParts.merge(name, partNanos, Long::sum);
        }
        long[] sum = parts.computeIfAbsent(name, k -> new long[2]);
        sum[0] += partNanos;
        sum[1] = Math.max(sum[1], partNanos);
    }

    /** The names of the stage listeners timed while a frame trace runs ({@link #stage}), in order. */
    public static final java.util.List<String> STAGES = new java.util.ArrayList<>();

    /**
     * Registers a renderer's stage listener. While a dev frame trace runs ({@code tremor.client.dev.FrameTrace}) its
     * time is noted each frame as the part {@code name}, for a table of what each of the mod's things costs to draw;
     * otherwise the listener is registered as it is.
     */
    public static void stage(net.neoforged.bus.api.IEventBus bus, String name,
                             java.util.function.Consumer<net.neoforged.neoforge.client.event.RenderLevelStageEvent> listener) {
        java.util.function.Consumer<net.neoforged.neoforge.client.event.RenderLevelStageEvent> timed = listener;
        if (Boolean.getBoolean("tremor.autotest.frames")) {
            STAGES.add(name);
            timed = event -> {
                long start = System.nanoTime();
                listener.accept(event);
                part(name, System.nanoTime() - start);
            };
        }
        bus.addListener(net.neoforged.bus.api.EventPriority.NORMAL, false,
                net.neoforged.neoforge.client.event.RenderLevelStageEvent.class, timed);
    }

    /** The longest recorded frame (ms) and each part's average over the recorded frames with its longest (ms). */
    public static String breakdown() {
        StringBuilder out = new StringBuilder(String.format(java.util.Locale.ROOT, "worst frame %.2f ms", worst / 1e6));
        for (java.util.Map.Entry<String, long[]> p : parts.entrySet()) {
            out.append(String.format(java.util.Locale.ROOT, " | %s %.3f (worst %.2f)", p.getKey(),
                    frames == 0 ? 0 : p.getValue()[0] / 1e6 / frames, p.getValue()[1] / 1e6));
        }
        return out.toString();
    }

    /** Of {@link #nanos}: the part spent handing the drawn vertices to the GPU (the batches ended). */
    private static long upload;

    /** Of a recorded frame's time, the part spent handing its vertices to the GPU ({@link #upload}). */
    public static void recordUpload(long uploadNanos) {
        upload += uploadNanos;
    }

    /** Average of {@link #recordUpload} over the recorded frames, ms. */
    public static double avgUploadMillis() {
        return frames == 0 ? 0 : upload / 1e6 / frames;
    }

    /** Of a recorded frame's time, the part spent working it out ({@link #prepare}). */
    public static void recordPrepare(long prepareNanos) {
        prepare += prepareNanos;
    }

    /** Average of {@link #recordPrepare} over the recorded frames, ms. */
    public static double avgPrepareMillis() {
        return frames == 0 ? 0 : prepare / 1e6 / frames;
    }

    /** Of the recorded frames: ground columns whose height was worked out, and columns drawn raised. */
    private static long evaluated, raised;

    /** Columns of the frame's ground whose height was evaluated, and the columns of the frame drawn raised. */
    public static void recordColumns(int frameEvaluated, int frameRaised) {
        evaluated += frameEvaluated;
        raised += frameRaised;
    }

    /** Average of {@link #recordColumns}' first count over the recorded frames. */
    public static double avgEvaluated() {
        return frames == 0 ? 0 : (double) evaluated / frames;
    }

    /** Average of {@link #recordColumns}' second count over the recorded frames. */
    public static double avgRaised() {
        return frames == 0 ? 0 : (double) raised / frames;
    }

    /** Called once per frame with the interpolated bump centre that frame was drawn with. */
    public static void recordCenter(double x, double y, double z, long nowNanos) {
        if (hasLast) {
            long dt = nowNanos - lastNanos;
            if (dt < MIN_FRAME_NANOS) {
                return; // keep the previous sample as the reference
            }
            double dx = x - lastX, dy = y - lastY, dz = z - lastZ;
            double speed = Math.sqrt(dx * dx + dy * dy + dz * dz) / (dt / 1e9);
            if (speed >= MIN_SPEED) {
                if (!Double.isNaN(lastSpeed) && jumpCount < MAX_SAMPLES) {
                    if (jumpCount == jumps.length) {
                        jumps = Arrays.copyOf(jumps, jumps.length * 2);
                    }
                    jumps[jumpCount++] = Math.abs(speed - lastSpeed);
                }
                lastSpeed = speed;
                if (motionFrames < MAX_SAMPLES) {
                    if (motionFrames == speeds.length) {
                        speeds = Arrays.copyOf(speeds, speeds.length * 2);
                    }
                    speeds[motionFrames] = speed;
                }
                motionFrames++;
                speedSum += speed;
                speedMax = Math.max(speedMax, speed);
            } else {
                lastSpeed = Double.NaN;
            }
        }
        hasLast = true;
        lastX = x;
        lastY = y;
        lastZ = z;
        lastNanos = nowNanos;
    }

    public static void reset() {
        worst = 0;
        parts.clear();
        prepare = 0;
        upload = 0;
        evaluated = 0;
        raised = 0;
        frames = 0;
        nanos = 0;
        copies = 0;
        vertices = 0;
        hasLast = false;
        motionFrames = 0;
        speedSum = 0;
        speedMax = 0;
        lastSpeed = Double.NaN;
        jumpCount = 0;
    }

    public static Snapshot snapshot() {
        Motion motion = motion();
        if (frames == 0) {
            return new Snapshot(0, 0, 0, 0, motion);
        }
        return new Snapshot(frames, nanos / 1e6 / frames, (double) copies / frames, (double) vertices / frames, motion);
    }

    private static Motion motion() {
        int n = Math.min(motionFrames, MAX_SAMPLES);
        if (n == 0) {
            return new Motion(0, 0, 0, 0, 0, 0, 0, 0);
        }
        double mean = speedSum / motionFrames;
        double var = 0;
        for (int i = 0; i < n; i++) {
            double d = speeds[i] - mean;
            var += d * d;
        }
        double[] sorted = Arrays.copyOf(speeds, n);
        Arrays.sort(sorted);
        double p01 = sorted[(int) Math.floor(0.01 * (n - 1))];
        double p99 = sorted[(int) Math.ceil(0.99 * (n - 1))];
        double jumpP99 = 0, jumpMax = 0;
        if (jumpCount > 0) {
            double[] sortedJumps = Arrays.copyOf(jumps, jumpCount);
            Arrays.sort(sortedJumps);
            jumpP99 = sortedJumps[(int) Math.ceil(0.99 * (jumpCount - 1))] / mean;
            jumpMax = sortedJumps[jumpCount - 1] / mean;
        }
        return new Motion(motionFrames, mean, Math.sqrt(var / n) / mean, p01 / mean, p99 / mean, speedMax / mean,
                jumpP99, jumpMax);
    }

    /**
     * @param frames      frames in which the renderer drew something
     * @param avgMillis   average CPU time spent in the renderer per such frame
     * @param avgCopies   average number of block copies drawn per frame
     * @param avgVertices average number of vertices emitted per frame
     * @param motion      smoothness of the bump's motion over the same frames
     */
    public record Snapshot(long frames, double avgMillis, double avgCopies, double avgVertices, Motion motion) {
        public Snapshot(long frames, double avgMillis, double avgCopies, double avgVertices) {
            this(frames, avgMillis, avgCopies, avgVertices, new Motion(0, 0, 0, 0, 0, 0, 0, 0));
        }
    }

    /**
     * Frame-to-frame speed of the drawn bump centre, over frames in which it moved. A perfectly smooth glide at
     * constant speed has {@code cv = 0} and all ratios 1. Speeding up and braking spread the speeds out too; jerks
     * (snaps, stalls) are what makes the speed change a lot from one frame to the next ({@code jumpP99},
     * {@code jumpMax}), while a ramp over a second changes it by a tiny fraction per frame.
     *
     * @param frames    frames in which the centre moved
     * @param meanSpeed blocks per second
     * @param cv        standard deviation / mean
     * @param p01       1st percentile / mean
     * @param p99       99th percentile / mean
     * @param max       maximum / mean
     * @param jumpP99   99th percentile of |speed change between consecutive frames| / mean
     * @param jumpMax   largest speed change between consecutive frames / mean
     */
    public record Motion(long frames, double meanSpeed, double cv, double p01, double p99, double max,
                         double jumpP99, double jumpMax) {
    }
}
