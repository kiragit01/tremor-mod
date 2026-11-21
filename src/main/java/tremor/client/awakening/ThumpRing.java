package tremor.client.awakening;

import tremor.core.math.Vec3;
import tremor.core.shape.AwakeningField;
import tremor.core.shape.GroundField;
import tremor.core.shape.Ripple;
import tremor.core.shape.RippleParams;
import tremor.network.TremorStepRipplePayload;

import java.util.ArrayList;
import java.util.List;

/**
 * The ground's flinch under a thumper's blow ({@code tremor.block.ThumperBlock}): a small ring wave of the ground
 * itself round the column, drawn by the deformation renderer as the step ripples are. The server sends it as a step
 * ripple with the event id {@code ThumperBlock.THUMP_RING}. While blows keep coming the field
 * stays (nothing raised between them), so its region is scanned once and every ring shows from its start. Render
 * thread only.
 */
public final class ThumpRing implements GroundField {
    /**
     * One wide crest and its trough, out to 4 blocks in 0.8 s: some 6 px high where it first shows round the column
     * (the ripple's still middle and its fade take a quarter of the 8), fading to nothing by some 3.5 blocks.
     */
    private static final RippleParams RING = new RippleParams(8 / 16.0, 5, 2.5, 1, 0.8, 3);
    /** The field goes this long (ticks) after the last blow; the scan stays round the first blow heard. */
    private static final long KEEP = 200;
    private static final double RADIUS = 20, REACH = Ripple.maxRadius(RING);
    private static final List<Vec3> origins = new ArrayList<>();
    private static final List<Long> times = new ArrayList<>();
    private static Vec3 center;
    private static long last;

    private final double seconds;
    private final List<Integer> running = new ArrayList<>();

    private ThumpRing(double gameTime) {
        seconds = gameTime / 20.0;
        for (int i = 0; i < origins.size(); i++) {
            if (Ripple.active(RING, seconds - times.get(i) / 20.0)) {
                running.add(i);
            }
        }
    }

    /** A blow heard: its column's foot and game time. */
    public static void accept(TremorStepRipplePayload payload) {
        if (center == null) {
            center = payload.position();
        }
        last = payload.gameTime();
        int i = origins.indexOf(payload.position());
        if (i >= 0) {
            times.set(i, payload.gameTime());
        } else if (payload.position().distance(center) < RADIUS - REACH) {
            origins.add(payload.position());
            times.add(payload.gameTime());
        }
    }

    /** The field at {@code gameTime} (plus the partial tick), or null when no blow came lately. */
    public static GroundField frame(double gameTime) {
        if (center == null || gameTime - last > KEEP || gameTime < last - KEEP) {
            center = null;
            origins.clear();
            times.clear();
            return null;
        }
        return new ThumpRing(gameTime);
    }

    @Override
    public double at(double x, double y, double z) {
        double h = 0;
        for (int i : running) {
            Vec3 o = origins.get(i);
            if (y > o.y() - 2 && y < o.y() + 1) {
                h += Ripple.height(RING, Math.hypot(x - o.x(), z - o.z()), seconds - times.get(i) / 20.0);
            }
        }
        return h;
    }

    @Override
    public boolean mayRaise(double minX, double minZ, double maxX, double maxZ) {
        for (int i : running) {
            Vec3 o = origins.get(i);
            if (o.x() > minX - REACH && o.x() < maxX + REACH && o.z() > minZ - REACH && o.z() < maxZ + REACH) {
                return true;
            }
        }
        return false;
    }

    @Override
    public double maxHeight() {
        return RING.amplitude() * running.size();
    }

    /** Round every column heard, the whole ring: baked ahead, so a ring never waits for its bakes. */
    @Override
    public double ahead(double x, double y, double z) {
        for (Vec3 o : origins) {
            if (Math.hypot(x - o.x(), z - o.z()) < REACH && y > o.y() - 2 && y < o.y() + 1) {
                return RING.amplitude();
            }
        }
        return 0;
    }

    @Override
    public Vec3 scanCenter() {
        return center;
    }

    @Override
    public double scanRadius() {
        return RADIUS;
    }

    @Override
    public int scanHeight() {
        return 3;
    }

    @Override
    public boolean scanFollows() {
        return false;
    }

    /** No ripple dust: the blow's own dust pillars are its dust. */
    @Override
    public List<AwakeningField.Ring> rings() {
        return List.of();
    }

    @Override
    public double ringShare(double x, double y, double z) {
        return 0;
    }

    @Override
    public List<Heave> heaves() {
        return List.of();
    }
}
