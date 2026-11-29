package tremor.lair;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * How the lairs' small ones move, traced for a test (dev only: {@code -Dtremor.autotest.minitrace=true}, the Gradle
 * property {@code tremor_autotest_minitrace}): a line for each frame a small one is drawn in (where it is drawn), for
 * each place the server tells a client of as it comes, and for its place each tick on either side, written to
 * {@code tremor-autotest/minitrace-<millis>.csv} in the game's folder. Off, nothing is written or kept.
 */
public final class MotionTrace {
    public static final boolean ON = Boolean.getBoolean("tremor.autotest.minitrace");
    private static PrintWriter out;
    private static int lines;

    private MotionTrace() {
    }

    /**
     * One line: {@code kind} F (a frame: where it is drawn, {@code pt} the frame's partial tick), U (a place the
     * server told, {@code more} its steps), T (its place after a client tick, {@code more} the steps left) or S (its
     * place after a server tick).
     */
    public static synchronized void line(String kind, MiniTremor mini, double pt, double x, double y, double z,
                                         String more) {
        if (out == null) {
            try {
                Path file = Path.of("tremor-autotest", "minitrace-" + System.currentTimeMillis() + ".csv");
                Files.createDirectories(file.getParent());
                out = new PrintWriter(Files.newBufferedWriter(file));
                out.println("kind,nanos,gameTime,pt,id,state,x,y,z,more");
                Runtime.getRuntime().addShutdownHook(new Thread(MotionTrace::flush));
            } catch (IOException e) {
                return;
            }
        }
        out.printf(Locale.ROOT, "%s,%d,%d,%.4f,%d,%d,%.5f,%.5f,%.5f,%s%n", kind, System.nanoTime(),
                mini.level().getGameTime(), pt, mini.getId(), mini.state(), x, y, z, more);
        if (++lines % 2000 == 0) {
            out.flush();
        }
    }

    private static synchronized void flush() {
        if (out != null) {
            out.flush();
        }
    }
}
