package tremor.core.wasteland;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The petals over the eyes on arrival in the wasteland (the owner's idea): as the black lifts the whole view is full of
 * the wasteland's petals, which a gust then blows off to one side over about a second and a half, thinning as they go,
 * and at once if the player moves. Each petal is its own sprite drawn over the screen (so it covers the hand and the
 * hotbar too); here only where each is, in shares of the screen: {@code x} of its width, {@code y} of its height
 * (down), its size of the height.
 */
public final class PetalGust {
    /**
     * How many petals: enough to fill the view with only a few gaps. The game's petal is three texels across, so they
     * are kept small enough to read as petals (a few texels of the screen each), and many.
     */
    public static final int COUNT = 2600;
    /** Seconds they hang over the eyes, fluttering, as the black lifts, before the gust takes them. */
    public static final double HOLD = 0.6;
    /** Seconds after the hold by which the last is gone. */
    public static final double GONE = 1.6;

    /**
     * One petal: where it starts, its size, which of the game's twelve petal sprites, how long after the hold the gust
     * takes it, how hard it is blown (screens a second, each second), how it drifts up or down, its turn and spin,
     * and how much of the light it catches (each a little unlike the next, so they never read as one flat sheet).
     */
    public record Petal(double x, double y, double size, int sprite, double delay, double push, double drift,
                        double angle, double spin, double flutter, double shade) {
    }

    private PetalGust() {
    }

    /** The petals of one arrival, the gust blowing toward {@code side} (+1 right, -1 left). */
    public static List<Petal> of(long seed, int side) {
        Random r = new Random(seed);
        List<Petal> out = new ArrayList<>(COUNT);
        for (int i = 0; i < COUNT; i++) {
            double x = -0.03 + 1.06 * r.nextDouble(), y = -0.04 + 1.08 * r.nextDouble();
            // Many small, a few big ones close to the eyes.
            double u = r.nextDouble(), size = 0.015 + 0.085 * u * u * u;
            // The side the gust blows toward clears first, the far side last; the nearer (bigger), the harder blown.
            double downwind = side > 0 ? x : 1 - x;
            double delay = Math.max(0, 0.04 + 0.38 * r.nextDouble() - 0.16 * downwind);
            double push = (1.8 + 1.6 * r.nextDouble()) * (0.85 + 1.4 * size);
            out.add(new Petal(x, y, size, r.nextInt(12), delay, push, -0.14 + 0.2 * r.nextDouble(),
                    r.nextDouble() * 360, (r.nextBoolean() ? 1 : -1) * (15 + 40 * r.nextDouble()), r.nextDouble() * 100,
                    0.8 + 0.2 * r.nextDouble()));
        }
        return out;
    }

    /** Where petal {@code p} is {@code t} seconds into the arrival, the gust blowing toward {@code side}: x, y, angle. */
    public static double[] at(Petal p, double t, int side) {
        double blown = Math.max(0, t - HOLD - p.delay());
        double x = p.x() + side * p.push() * blown * blown / 2;
        double y = p.y() + p.drift() * blown + 0.006 * Math.sin(p.flutter() + t * 5.3);
        double angle = p.angle() + p.spin() * t + side * 260 * blown * blown;
        return new double[]{x, y, angle};
    }

    /** Whether petal {@code p} is still over the screen at {@code (x, y)}. */
    public static boolean shown(Petal p, double[] at) {
        double half = p.size() + 0.02; // generous: turned, and the size is a share of the height, not the width
        return at[0] > -half && at[0] < 1 + half && at[1] > -half - 0.1 && at[1] < 1 + half + 0.1;
    }

    /**
     * How fast the arrival's clock runs for a player moving {@code speed} blocks a tick: as it is while they stand,
     * and the faster they move the quicker the petals are off their face (a sprint some six times as fast).
     */
    public static double rate(double speed) {
        return 1 + 20 * Math.max(0, speed - 0.02);
    }
}
