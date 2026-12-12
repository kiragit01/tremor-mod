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
 * spent drawing it, the Depth's scene time and the Depth renderer's own parts of it, then each of the mod's renderers'
 * whole time ({@link RenderStats#stage}) and the script's last {@code log} line (its section), written to
 * {@code tremor-autotest/frames-<millis>.csv} in the game's folder. Off, nothing is written or kept.
 */
final class FrameTrace {
    static final boolean ON = Boolean.getBoolean("tremor.autotest.frames");
    private static final String[] DEPTH = {"prepare", "skin", "eye blocks", "maw throat", "maw whirl", "maw teeth",
            "tail", "upload and draw", "eye texels", "pop counter", "route", "eye rehearsal"};
    private static String[] columns;
    private static PrintWriter out;
    private static long start, last, drawn;
    private static int frames;
    /** The script's last {@code log} line, written with every frame after it. */
    private static String section = "";

    private FrameTrace() {
    }

    static void frameStart(long now) {
        if (out == null) {
            try {
                Path file = Path.of("tremor-autotest", "frames-" + System.currentTimeMillis() + ".csv");
                Files.createDirectories(file.getParent());
                out = new PrintWriter(Files.newBufferedWriter(file));
                java.util.List<String> all = new java.util.ArrayList<>(java.util.List.of(DEPTH));
                all.addAll(RenderStats.STAGES);
                all.add("collect"); // the ground's own lap: its bumps' collections and its zone's scan
                all.add("lair tentacles");
                all.add("lair stain scan");
                all.add("vine carpets beat");
                all.add("oil cells");
                all.add("oil ink");
                all.add("oil ink keep");
                all.add("oil draw");
                columns = all.toArray(String[]::new);
                out.println("frame,at_ms,frame_ms,draw_ms,depth_t," + String.join(",", columns).replace(' ', '_') + ",vertices,section");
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
        for (String p : columns) {
            Long n = parts.get(p);
            line.append(',').append(n == null ? "" : String.format(Locale.ROOT, "%.2f", n / 1e6));
        }
        Long v = parts.get("#vertices");
        out.println(line.append(',').append(v == null ? "" : v.toString()).append(',').append(section));
        parts.clear();
        last = now;
        if (frames % 2000 == 0) {
            out.flush();
        }
    }

    /** The script logged {@code text}: the frames from now on are of that section. */
    static void section(String text) {
        section = text.replace(',', ';');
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
