package tremor.client.wasteland;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.event.TickEvent;
import tremor.network.TremorWastelandPayload;

/**
 * A script's tool for the proof, never part of play ({@code /tremor depth autopilot jump|run|walk|back|dodge}): it goes
 * on the way the player faces until the wave comes, then makes straight for the oil's shaft, sprint-jumping, sprinting,
 * walking, or walking backwards facing the wave, so that a run at the normal tick rate shows how the wave paces itself after a fast player
 * and slow ones. {@code dodge} sprint-jumps too, steering round the sleeping hills it sees ahead (a few blocks past
 * where they wake), and swerves hard away from one that wakes all the same; {@code graze} passes them a few blocks
 * inside where they wake and keeps on whatever they do; {@code flinch} passes as near and swerves hard away from the
 * one it wakes; {@code bump} runs into each sleeping hill ahead in turn (its touch, for the films), then for the oil;
 * {@code brush} into the first only, then round the rest as {@code dodge} does, swerving from the one it woke.
 */
public final class WastelandPilot {
    private static boolean driving;
    /** The autopilot's modes that steer round the sleeping hills, past them too near, and too near then away. */
    private static final int DODGE = 8, GRAZE = 9, FLINCH = 10, BUMP = 11, BRUSH = 12;
    /** Blocks it keeps outside a hill's waking reach (the edge of its stain) as it passes, or (grazing) inside it. */
    private static final double CLEAR = 1.5, GRAZE_IN = 3;

    private WastelandPilot() {
    }

    /**
     * The way to go from (px, pz), the oil lying (dx, dz) off: hard away from a hill that has woken near, else past
     * the nearest sleeping hill whose reach the straight way crosses, on the side the way already leans to.
     */
    private static double[] dodge(double px, double pz, double dx, double dz, double clear, boolean flinch) {
        tremor.core.shape.WaveHills.Frame hills = WastelandGround.hillsNow();
        double far = Math.hypot(dx, dz);
        if (hills == null || far < 1) {
            return new double[]{dx, dz};
        }
        double ux = dx / far, uz = dz / far, nearest = Double.MAX_VALUE;
        double[] way = {dx, dz};
        for (int i = 0; i < tremor.core.shape.WaveHills.COUNT; i++) {
            double hx = hills.x(i) - px, hz = hills.z(i) - pz, ahead = hx * ux + hz * uz, side = -hx * uz + hz * ux;
            double reach = hills.wakeReach(i) + clear;
            if (hills.cover(i) < 0.5) {
                continue;
            }
            if (!hills.asleep(i)) {
                if (flinch && Math.hypot(hx, hz) < reach + 6) {
                    // Woken all the same: hard away from it, still a little forward (70 degrees off the way to it).
                    double s = side > 0 ? -1 : 1;
                    return new double[]{ux * 0.34 - uz * s * 0.94, uz * 0.34 + ux * s * 0.94};
                }
                continue;
            }
            if (ahead > -2 && ahead < 70 && Math.abs(side) < reach && ahead < nearest) {
                // Aim beside it, on the side the way passes it now (or the right, dead ahead).
                double s = side > 0 ? -1 : 1;
                way = new double[]{hx - uz * s * reach * 1.15, hz + ux * s * reach * 1.15};
                nearest = ahead;
            }
        }
        return way;
    }

    /** The way into the nearest sleeping hill ahead from (px, pz), the oil lying (dx, dz) off; to the oil when none is left. */
    private static double[] bump(double px, double pz, double dx, double dz) {
        tremor.core.shape.WaveHills.Frame hills = WastelandGround.hillsNow();
        double far = Math.hypot(dx, dz), nearest = Double.MAX_VALUE;
        double[] way = {dx, dz};
        if (hills == null || far < 1) {
            return way;
        }
        double ux = dx / far, uz = dz / far;
        for (int i = 0; i < tremor.core.shape.WaveHills.COUNT; i++) {
            double hx = hills.x(i) - px, hz = hills.z(i) - pz, ahead = hx * ux + hz * uz;
            if (hills.asleep(i) && hills.cover(i) >= 0.5 && ahead > 0 && ahead < nearest
                    && Math.abs(-hx * uz + hz * ux) < 25) {
                nearest = ahead;
                way = new double[]{hx, hz};
            }
        }
        return way;
    }

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        int mode = tremor.client.depth.DepthClient.hunt().pilot();
        TremorWastelandPayload s = WastelandGround.state();
        boolean on = p != null && !mc.isPaused() && (mode >= 3 && mode <= 6 || mode >= DODGE && mode <= BRUSH)
                && (s.phase() == TremorWastelandPayload.WAVE || s.phase() == TremorWastelandPayload.CALM);
        if (!on) {
            if (driving) {
                mc.options.keyUp.setDown(false);
                mc.options.keyDown.setDown(false);
                mc.options.keySprint.setDown(false);
                mc.options.keyJump.setDown(false);
                driving = false;
            }
            return;
        }
        driving = true;
        boolean backwards = mode == 5 && s.phase() == TremorWastelandPayload.WAVE;
        mc.options.keyUp.setDown(!backwards);
        mc.options.keyDown.setDown(backwards);
        boolean hills = mode >= DODGE && mode <= BRUSH;
        boolean sprint = mode == 3 || mode == 6 || hills;
        mc.options.keySprint.setDown(sprint);
        // Sprint-jumping: the jump held, so it hops again as it lands, the fastest one goes on open ground.
        mc.options.keyJump.setDown((mode == 6 || hills) && s.phase() == TremorWastelandPayload.WAVE);
        if (s.phase() == TremorWastelandPayload.CALM) {
            return; // on the way it faces until the wave comes (it comes after some 40 blocks)
        }
        double dx = s.holeX() - p.getX(), dz = s.holeZ() - p.getZ();
        if (hills) {
            double[] way = mode == BUMP || mode == BRUSH && s.touched() < 0 ? bump(p.getX(), p.getZ(), dx, dz)
                    : dodge(p.getX(), p.getZ(), dx, dz, mode == DODGE || mode == BRUSH ? CLEAR : -GRAZE_IN, mode != GRAZE);
            dx = way[0];
            dz = way[1];
        }
        // Walking backwards, it faces the wave: away from the oil.
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz)) + (backwards ? 180 : 0);
        float turn = net.minecraft.util.Mth.wrapDegrees(yaw - p.getYRot());
        p.setYRot(p.getYRot() + Math.max(-16, Math.min(16, turn)));
        p.setXRot(p.getXRot() * 0.8f);
        if (!sprint && p.isSprinting()) {
            p.setSprinting(false);
        }
    }
}
