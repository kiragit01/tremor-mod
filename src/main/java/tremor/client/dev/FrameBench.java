package tremor.client.dev;

import java.util.Arrays;
import java.util.Locale;
import tremor.client.render.RenderStats;

/**
 * One {@code bench} step: frame intervals (start of a frame to start of the next, so ticking, rendering, blit and
 * buffer swap are all included) over a fixed number of client ticks, plus {@link RenderStats} over exactly the same
 * frames. The first {@link #WARMUP_FRAMES} frames after the step starts are skipped.
 */
final class FrameBench {
    static final int WARMUP_FRAMES = 5;

    final String label;
    final int ticks;

    private int warmupLeft = WARMUP_FRAMES;
    private int ticksLeft;
    private boolean measuring;
    private boolean stopRequested;
    private boolean done;
    private boolean incomplete;
    private long frameStart;
    private long[] intervals = new long[1024];
    private int count;
    /** Of each interval: the part spent drawing the frame, and the part spent in client ticks before the next. */
    private long[] drawing = new long[1024], ticking = new long[1024];
    private long drawn, ticked, tickStart;
    private RenderStats.Snapshot stats = new RenderStats.Snapshot(0, 0, 0, 0);
    /**
     * The integrated server's ticks finished over the same window ({@link #onServer}): the last one counted, how many,
     * and each one's time and when in the window it was seen (nanoseconds).
     */
    private int serverSeen = Integer.MIN_VALUE, serverTicks;
    private long[] serverNanos = new long[256], serverAt = new long[256];
    private long windowStart;

    FrameBench(String label, int ticks) {
        this.label = label;
        this.ticks = ticks;
        this.ticksLeft = ticks;
    }

    /** Called at the start of every frame ({@code RenderFrameEvent.Pre}). */
    void onFrameStart(long now) {
        if (done) {
            return;
        }
        if (!measuring) {
            if (warmupLeft-- > 0) {
                return;
            }
            measuring = true;
            frameStart = windowStart = now;
            RenderStats.reset();
            return;
        }
        if (count == intervals.length) {
            intervals = Arrays.copyOf(intervals, count * 2);
            drawing = Arrays.copyOf(drawing, count * 2);
            ticking = Arrays.copyOf(ticking, count * 2);
        }
        drawing[count] = drawn;
        ticking[count] = ticked;
        intervals[count++] = now - frameStart;
        frameStart = now;
        drawn = 0;
        ticked = 0;
        if (stopRequested) {
            stats = RenderStats.snapshot();
            done = true;
        }
    }

    /** Called at the end of every frame's drawing ({@code RenderFrameEvent.Post}), before the buffers are swapped. */
    void onFrameEnd(long now) {
        if (measuring && !done) {
            drawn = now - frameStart;
        }
    }

    /** Called as a client tick starts and ends: the ticks between two frames are part of the later one's interval. */
    void onTickStart(long now) {
        tickStart = now;
    }

    void onTickEnd(long now) {
        if (measuring && !done && tickStart != 0) {
            ticked += now - tickStart;
        }
    }

    /**
     * Called once per client tick with the integrated server: its ticks finished since the last call, read from its
     * own record of the last hundred ({@code getTickTimesNanos}, each tick's time written as it ends), while the window
     * is open. The tick under way has not written its time yet, so it is counted at the next call.
     */
    void onServer(net.minecraft.server.MinecraftServer server, long now) {
        int last = server.getTickCount() - 1;
        if (!measuring || done) {
            return;
        }
        if (serverSeen == Integer.MIN_VALUE) {
            serverSeen = last; // the window opens here: only the ticks from now on
            return;
        }
        long[] times = server.getTickTimesNanos();
        for (int t = Math.max(serverSeen + 1, last - times.length + 1); t <= last; t++) {
            if (serverTicks == serverNanos.length) {
                serverNanos = Arrays.copyOf(serverNanos, serverTicks * 2);
                serverAt = Arrays.copyOf(serverAt, serverTicks * 2);
            }
            serverNanos[serverTicks] = times[Math.floorMod(t, times.length)];
            serverAt[serverTicks++] = now - windowStart;
        }
        serverSeen = Math.max(serverSeen, last);
    }

    /** The server's ticks over the window: how many, mean and longest (ms), and the longest few as text. */
    private String server(int most) {
        if (serverTicks == 0) {
            return "no ticks seen";
        }
        Integer[] order = new Integer[serverTicks];
        for (int i = 0; i < serverTicks; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (a, b) -> Long.compare(serverNanos[b], serverNanos[a]));
        StringBuilder out = new StringBuilder(String.format(Locale.ROOT, "%d ticks | mean %.2f ms | max %.2f ms | worst",
                serverTicks, serverMean(), serverMax()));
        for (int n = 0; n < Math.min(most, serverTicks); n++) {
            out.append(String.format(Locale.ROOT, "%s %.2f ms at %.2f s", n == 0 ? "" : " |",
                    serverNanos[order[n]] / 1e6, serverAt[order[n]] / 1e9));
        }
        return out.toString();
    }

    private double serverMean() {
        long total = 0;
        for (int i = 0; i < serverTicks; i++) {
            total += serverNanos[i];
        }
        return serverTicks == 0 ? 0 : total / 1e6 / serverTicks;
    }

    private double serverMax() {
        long most = 0;
        for (int i = 0; i < serverTicks; i++) {
            most = Math.max(most, serverNanos[i]);
        }
        return most / 1e6;
    }

    /**
     * The longest intervals, longest first: each one's length, when in the window it began, and how much of it went
     * to drawing the frame and to client ticks (the rest: the swap, the packets handled between frames, pauses).
     */
    String worst(int most) {
        Integer[] order = new Integer[count];
        long[] began = new long[count];
        long at = 0;
        for (int i = 0; i < count; i++) {
            order[i] = i;
            began[i] = at;
            at += intervals[i];
        }
        Arrays.sort(order, (a, b) -> Long.compare(intervals[b], intervals[a]));
        StringBuilder out = new StringBuilder();
        for (int n = 0; n < Math.min(most, count); n++) {
            int i = order[n];
            out.append(String.format(Locale.ROOT, "%s%.2f ms at %.2f s (drawing %.2f, ticks %.2f)", n == 0 ? "" : " | ",
                    intervals[i] / 1e6, began[i] / 1e9, drawing[i] / 1e6, ticking[i] / 1e6));
        }
        return out.toString();
    }

    /** Called once per client tick; the window closes at the first frame start after the last tick. */
    void onTick() {
        if (measuring && !stopRequested && --ticksLeft <= 0) {
            stopRequested = true;
        }
    }

    /** Ends the bench with whatever was collected (no frames are being rendered, or the run is aborting). */
    void forceFinish() {
        if (!done) {
            stats = RenderStats.snapshot();
            incomplete = true;
            done = true;
        }
    }

    boolean isDone() {
        return done;
    }

    boolean isMeasuring() {
        return measuring;
    }

    Result result() {
        long[] sorted = Arrays.copyOf(intervals, count);
        Arrays.sort(sorted);
        long total = 0;
        for (long v : sorted) {
            total += v;
        }
        double seconds = total / 1e9;
        return new Result(label, ticks, count, seconds, total == 0 ? 0 : count / seconds,
                count == 0 ? 0 : total / 1e6 / count, percentile(sorted, 0.50), percentile(sorted, 0.95),
                percentile(sorted, 0.99), count == 0 ? 0 : sorted[count - 1] / 1e6, stats, incomplete, worst(5),
                serverTicks, serverMean(), serverMax(), server(3));
    }

    /** Nearest-rank percentile in milliseconds. */
    private static double percentile(long[] sorted, double p) {
        if (sorted.length == 0) {
            return 0;
        }
        int rank = (int) Math.ceil(p * sorted.length);
        return sorted[Math.max(0, Math.min(sorted.length - 1, rank - 1))] / 1e6;
    }

    record Result(String label, int ticks, int frames, double seconds, double avgFps, double meanMs, double p50Ms,
                  double p95Ms, double p99Ms, double maxMs, RenderStats.Snapshot renderer, boolean incomplete,
                  String worst, int serverTicks, double serverMeanMs, double serverMaxMs, String server) {
        String csvRow() {
            return String.format(Locale.ROOT, "%s,%d,%d,%.3f,%.1f,%.3f,%.3f,%.3f,%.3f,%.3f,%d,%.4f,%.1f,%.1f,%d,%.3f,%.3f",
                    label.replace(',', '_'), ticks, frames, seconds, avgFps, meanMs, p50Ms, p95Ms, p99Ms, maxMs,
                    renderer.frames(), renderer.avgMillis(), renderer.avgCopies(), renderer.avgVertices(),
                    serverTicks, serverMeanMs, serverMaxMs);
        }
    }
}
