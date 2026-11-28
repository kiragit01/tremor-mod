package tremor.client.hollow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import tremor.client.ClientTremor;
import tremor.config.TremorConfig;
import tremor.core.behavior.Stage;
import tremor.core.math.Vec3;
import tremor.core.shape.BumpFrame;
import tremor.core.shape.BumpParams;
import tremor.hollow.HollowEntities;
import tremor.hollow.SleeperSwell;
import tremor.hollow.WallSleeper;

/**
 * What a client draws of the hollow's sleepers in the walls ({@link WallSleeper}): a bump of the wall's own blocks
 * with the wall's normal, handed to the hill renderer as the lair's sleepers are, as far out of its wall as its box
 * ({@link WallSleeper#out}: breathing, flinching, swelling across the way, slack) and never beyond it: only the six
 * blocks of the wall its box spans are moved, none farther than the box reaches ({@link #cap}). So what is drawn and
 * what a player bumps into agree, and since the box never grows into a player, nothing of it is ever drawn in a
 * player's eyes. Asleep it is a soft swell of those blocks (the middle ones out, the side ones less); woken it pushes
 * out as one. Render thread.
 */
public final class WallSleepers {
    private static final Vec3 UP = new Vec3(0, 1, 0);
    /** Its outline: up and down the wall, along it; a little torn. Its height is set each frame. */
    private static final BumpParams SHAPE = new BumpParams(0.34, 0.85, 0.85, 1.05, 0, 1, 0, 0.1, 0.35);
    /**
     * The bump is drawn this many times as high as the box reaches, then cut at the box: asleep the side blocks stay
     * lower (a swell, not a slab), swollen all six reach the box.
     */
    static final double OVER_ASLEEP = 3.5, OVER_SWOLLEN = 6.0;

    private static final List<WallSleeper> SEEN = new ArrayList<>();
    /** This frame's cut of each sleeper's bump, by its instance ({@link #cap}). */
    private static final Map<Integer, double[]> CAPS = new HashMap<>();
    private static long scanned = Long.MIN_VALUE;
    private static ClientLevel scannedLevel;

    private WallSleepers() {
    }

    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(HollowEntities.WALL_SLEEPER.get(), NoopRenderer::new);
    }

    /** Out of the world: nothing of it is kept (the sleepers seen hold their level). */
    public static void forget() {
        SEEN.clear();
        CAPS.clear();
        scannedLevel = null;
    }

    /** The bumps of this frame: every sleeper near the camera (looked for once a tick). */
    public static List<ClientTremor.RenderState> states(ClientLevel level, float partialTick) {
        CAPS.clear();
        if (level == null || !level.dimension().equals(tremor.hollow.HollowDimension.KEY)) {
            return List.of();
        }
        long tick = level.getGameTime();
        if (tick != scanned || level != scannedLevel) {
            scanned = tick;
            scannedLevel = level;
            SEEN.clear();
            net.minecraft.world.phys.Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double across = 2 * TremorConfig.CLIENT.deformationDistance();
            SEEN.addAll(level.getEntitiesOfClass(WallSleeper.class, AABB.ofSize(camera, across, across, across)));
        }
        if (SEEN.isEmpty()) {
            return List.of();
        }
        double ticks = tick + partialTick;
        double now = ticks / 20.0;
        List<ClientTremor.RenderState> states = new ArrayList<>(SEEN.size());
        for (WallSleeper s : SEEN) {
            if (s.isRemoved()) {
                continue;
            }
            double out = s.out(ticks);
            net.minecraft.world.phys.Vec3 middle = s.middle();
            Vec3 normal = new Vec3(s.facing().getStepX(), 0, s.facing().getStepZ());
            int instance = Integer.MIN_VALUE / 4 + s.getId();
            CAPS.put(instance, cap(s.getX(), s.getY(), s.getZ(), s.facing().getStepX(), s.facing().getStepZ(), out));
            states.add(new ClientTremor.RenderState(new BumpFrame(new Vec3(middle.x, middle.y, middle.z), normal, UP),
                    shape(out, s.swell(ticks)), s.reach() + SleeperSwell.OVERLAP, now, instance, Stage.HUNTING,
                    Double.NaN, null));
        }
        return states;
    }

    /** The bump drawn for a sleeper standing {@code out} blocks out of its wall, swollen {@code swell} (before the cut). */
    public static BumpParams shape(double out, double swell) {
        double over = OVER_ASLEEP + (OVER_SWOLLEN - OVER_ASLEEP) * Math.min(1, swell * 3);
        return SHAPE.withAmplitude(out * over);
    }

    /**
     * The cut of the bump of the sleeper whose wall face is at {@code (x, y, z)} (its floor, the middle of its span)
     * facing {@code (ox, oz)}, standing {@code out} blocks out: a box of the wall's blocks it moves (their middles,
     * half a block behind the face, within its span along the wall and its height) and how far they may go
     * ({@code tremor.client.render.HeightField#capAt}). Nothing else of the wall is moved.
     */
    public static double[] cap(double x, double y, double z, int ox, int oz, double out) {
        double along = WallSleeper.HALF_WIDTH - 0.25; // the middles of the three blocks, not the next ones
        double cx = x - ox * 0.5, cz = z - oz * 0.5;
        double ax = Math.abs(oz) * along + Math.abs(ox) * 0.25, az = Math.abs(ox) * along + Math.abs(oz) * 0.25;
        return new double[] {cx - ax, y, cz - az, cx + ax, y + WallSleeper.HEIGHT, cz + az, out};
    }

    /** This frame's cut of the bump of {@code instance}, or null if it is no sleeper's ({@link #cap}). */
    public static double[] cap(int instance) {
        return CAPS.get(instance);
    }
}
