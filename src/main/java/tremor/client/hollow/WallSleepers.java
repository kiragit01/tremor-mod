package tremor.client.hollow;

import java.util.ArrayList;
import java.util.List;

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
import tremor.hollow.WallSleeper;

/**
 * What a client draws of the hollow's sleepers in the walls ({@link WallSleeper}): a bump of the wall's own blocks
 * with the wall's normal, handed to the hill renderer as the lair's sleepers are, breathing slowly in and out while it
 * sleeps (a hand's breadth, so it reads as alive from a few blocks), swelling across the way when woken and sinking
 * back with its box ({@link tremor.hollow.SleeperSwell}). Ragged, never a neat dome. Render thread.
 */
public final class WallSleepers {
    private static final Vec3 UP = new Vec3(0, 1, 0);
    /** Asleep it stands out this far (blocks), swinging by this share of it with each breath. */
    private static final double ASLEEP = 0.34, BREATH = 0.45;
    /** Swollen it reaches this much past the way's width, into the far wall. */
    private static final double OVERLAP = 0.3;
    /** Its outline: up and down the wall, along it; a little torn. */
    private static final BumpParams SHAPE = new BumpParams(ASLEEP, 0.85, 0.85, 1.05, 0, 1, 0, 0.1, 0.35);

    private static final List<WallSleeper> SEEN = new ArrayList<>();
    private static long scanned = Long.MIN_VALUE;
    private static ClientLevel scannedLevel;

    private WallSleepers() {
    }

    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(HollowEntities.WALL_SLEEPER.get(), NoopRenderer::new);
    }

    /** The bumps of this frame: every sleeper near the camera (looked for once a tick). */
    public static List<ClientTremor.RenderState> states(ClientLevel level, float partialTick) {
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
            double height = height(ticks, s.getId(), s.swell(ticks), s.reach());
            net.minecraft.world.phys.Vec3 middle = s.middle();
            Vec3 out = new Vec3(s.facing().getStepX(), 0, s.facing().getStepZ());
            states.add(new ClientTremor.RenderState(new BumpFrame(new Vec3(middle.x, middle.y, middle.z), out, UP),
                    SHAPE.withAmplitude(height), s.reach() + OVERLAP, now, Integer.MIN_VALUE / 4 + s.getId(),
                    Stage.HUNTING, Double.NaN, null));
        }
        return states;
    }

    /** How far it stands out of its wall: its breath while it sleeps, the way's width (and a little) swollen. */
    static double height(double ticks, int id, double swell, double reach) {
        double breath = ASLEEP * (1 + BREATH * Math.sin(2 * Math.PI * ticks / WallSleeper.BREATH_TICKS + id * 1.7));
        return breath + ((reach + OVERLAP) - breath) * swell;
    }
}
