package tremor.client.lair;

import java.util.List;

import net.minecraft.client.Minecraft;
import tremor.core.lair.LairShape;
import tremor.core.math.Vec3;
import tremor.core.shape.AwakeningField;
import tremor.core.shape.GroundField;

/**
 * The heart's cave flinching as its node is taken (the owner, 2026-11-21: the lair's body reacting to its wound): its
 * walls, roof and floor heave out once into the cave and settle, a smaller swell after, each patch of the rock a little
 * out of step; drawn by the deformation renderer as the hollow's moving walls are (copies of the blocks pushed out
 * along their faces, the world untouched). Its ground is scanned and baked while the last fingers of the grip stand
 * (the heart beating at its fastest, or torn off), so the heave shows whole from its first frame; it is over a few
 * seconds after the node is taken ({@link WorldLairClient.Known#takenAt}). Render thread.
 */
public final class LairHeave implements GroundField {
    /** How far the rock heaves out at the top (blocks), over how long it comes and settles (s), and the swell after it. */
    static final double HIGH = 0.38, RISE = 0.35, FALL = 1.3, AFTER = 0.14, AFTER_AT = 1.0, AFTER_FALL = 0.8;
    /** Its ground is scanned ahead once the heart beats this fast (its stage: two fingers gone), or is torn off. */
    static final int ARM_STAGE = 3;

    private final WorldLairClient.Known known;
    /** Seconds since the node was taken (negative: not yet), the cave's middle and reach. */
    private final double seconds;
    private final Vec3 center;
    private final double radius;
    private final int height;

    private LairHeave(WorldLairClient.Known known, double seconds) {
        this.known = known;
        this.seconds = seconds;
        LairShape shape = known.shape();
        LairShape.Chamber cave = shape.heart;
        radius = cave.radius + 1.5;
        height = cave.height / 2 + 2;
        center = new Vec3(known.x + cave.x + 0.5, known.y + cave.y + cave.height / 2.0, known.z + cave.z + 0.5);
    }

    /** The heave of the heart's cave the camera is in at {@code gameTime} (with the partial tick), or null. */
    public static GroundField frame(double gameTime) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || WorldLairClient.KNOWN.isEmpty()) {
            return null;
        }
        net.minecraft.world.phys.Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            LairShape.Chamber cave = known.level == mc.level ? known.shape().heart : null;
            if (cave == null || Math.hypot(cam.x - known.x - cave.x - 0.5, cam.z - known.z - cave.z - 0.5) > cave.radius + 8
                    || Math.abs(cam.y - known.y - cave.y) > cave.height + 8) {
                continue;
            }
            double since = known.takenAt == Long.MIN_VALUE ? -1 : (gameTime - known.takenAt) / 20.0;
            boolean armed = known.stage >= ARM_STAGE || !Double.isNaN(known.tornAt);
            if (since > AFTER_AT + AFTER_FALL + 0.5 || since < 0 && !armed) {
                continue;
            }
            return new LairHeave(known, since);
        }
        return null;
    }

    /** How far out it stands {@code t} seconds after the node was taken. */
    static double heave(double t) {
        return HIGH * swell(t, RISE, FALL) + AFTER * swell(t - AFTER_AT, 0.25, AFTER_FALL);
    }

    private static double swell(double t, double rise, double fall) {
        return t < 0 ? 0 : t < rise ? smooth(t / rise) : 1 - smooth((t - rise) / fall);
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    @Override
    public double at(double x, double y, double z) {
        if (seconds < 0) {
            return 0;
        }
        // Each patch of the rock its own share and a little late: the cave flinches, not a box swelling.
        double patch = 0.5 + 0.5 * Math.sin(x * 0.71 + y * 1.37 + known.seed % 7) * Math.sin(z * 0.93 - y * 0.51);
        return heave(seconds - 0.12 * patch) * (0.55 + 0.45 * patch);
    }

    @Override
    public boolean mayRaise(double minX, double minZ, double maxX, double maxZ) {
        return seconds >= 0;
    }

    @Override
    public double maxHeight() {
        return HIGH + AFTER;
    }

    @Override
    public double ahead(double x, double y, double z) {
        return HIGH;
    }

    @Override
    public Vec3 scanCenter() {
        return center;
    }

    @Override
    public double scanRadius() {
        return radius;
    }

    @Override
    public int scanHeight() {
        return height;
    }

    @Override
    public boolean scanFollows() {
        return false;
    }

    @Override
    public List<AwakeningField.Ring> rings() {
        return List.of();
    }

    @Override
    public double ringShare(double x, double y, double z) {
        return 0;
    }

    /** As it comes, the rock shakes its dust off. */
    @Override
    public List<Heave> heaves() {
        return seconds >= 0 && seconds < RISE ? List.of(new Heave(center, radius, HIGH / RISE)) : List.of();
    }
}
