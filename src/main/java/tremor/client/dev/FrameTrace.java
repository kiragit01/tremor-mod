package tremor.client.dev;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import tremor.client.render.RenderStats;

/**
 * Every frame's time, traced for a test of freezes (dev only: {@code -Dtremor.autotest.frames=true}, the Gradle
 * property {@code tremor_autotest_frames}): a line per frame with its whole time (start to the next start), the part
 * spent drawing it, the Depth's scene time and the Depth renderer's own parts of it, written to
 * {@code tremor-autotest/frames-<millis>.csv} in the game's folder. Off, nothing is written or kept.
 */
final class FrameTrace {
    static final boolean ON = Boolean.getBoolean("tremor.autotest.frames");
    private static final String[] PARTS = {"prepare", "skin", "eye blocks", "maw", "tail", "upload and draw",
            "eye texels", "pop counter", "route", "eye rehearsal"};
    private static PrintWriter out;
    private static long start, last, drawn;
    private static int frames;

    private FrameTrace() {
    }

    static void frameStart(long now) {
        if (out == null) {
            try {
                Path file = Path.of("tremor-autotest", "frames-" + System.currentTimeMillis() + ".csv");
                Files.createDirectories(file.getParent());
                out = new PrintWriter(Files.newBufferedWriter(file));
                out.println("frame,at_ms,frame_ms,draw_ms,depth_t," + String.join(",", PARTS).replace(' ', '_') + ",vertices");
                Runtime.getRuntime().addShutdownHook(new Thread(FrameTrace::flush));
                RenderStats.traceParts = new java.util.HashMap<>();
            } catch (IOException e) {
                return;
            }
            start = last = now;
            return;
        }
        Map<String, Long> parts = RenderStats.traceParts;
        StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "%d,%.1f,%.2f,%.2f,%.3f", frames++,
                (now - start) / 1e6, (now - last) / 1e6, drawn / 1e6,
                tremor.client.depth.DepthClient.time(0)));
        for (String p : PARTS) {
            Long n = parts.get(p);
            line.append(',').append(n == null ? "" : String.format(Locale.ROOT, "%.2f", n / 1e6));
        }
        Long v = parts.get("#vertices");
        out.println(line.append(',').append(v == null ? "" : v.toString()));
        parts.clear();
        last = now;
        if (frames % 2000 == 0) {
            out.flush();
        }
    }

    static void frameEnd(long now) {
        drawn = now - last;
    }

    private static synchronized void flush() {
        if (out != null) {
            out.flush();
        }
    }
}
