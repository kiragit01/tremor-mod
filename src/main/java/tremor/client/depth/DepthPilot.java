package tremor.client.depth;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import tremor.core.depth.DepthTunnels;

/**
 * A film's tool, never part of play ({@code /tremor depth pilot}): the client swims the player through the Depth's
 * tunnels as a player who breathes only what is needed would, so a scripted run follows the winding way at a real
 * sprint-swim and its times are a real player's. It holds the keys and turns the view toward a point a little ahead
 * along the way (never faster than a quick turn of the head); at a pocket, if the air left would not last to the next
 * one (or the cave) with a couple of seconds over, it stops, rises up the neck into the air, breathes until it would,
 * sinks again and swims on; in the cave, with its head out of the water, it climbs out onto the floor and turns to the
 * pool. It uses the ultraviolet as a careful player would: from a pocket, looking down the neck, once the oil comes
 * within the beam's reach, for as long as it breathes there; and in the tunnel, if the oil comes within a few blocks
 * behind, it turns, holds it off and swims on. It switches the lantern with the swap-hands key itself (a click of the
 * key, the game's own path).
 */
final class DepthPilot {
    private enum Mode { SWIM, RISE, BREATHE, SINK, HOLD, CLIMB, OUT }

    /** How far ahead along the way it aims (cells), and the most it turns the view in a tick (degrees). */
    private static final double AHEAD = 1.4, TURN = 16;
    private static Mode mode = Mode.SWIM;
    private static int index, pocketDone = -1, modeTicks, need;
    private static boolean driving;
    /** Ticks since it last clicked the swap-hands key: it waits for the server's answer before clicking again. */
    private static int sinceSwap = 100;
    /** Whether the beam has found the oil from the pocket it is in. */
    private static boolean found;
    /** The ultraviolet holds the oil off within this many blocks; the oil this close behind is turned on. */
    private static final double REACH = 9.5, TOO_CLOSE = 3.5;

    private DepthPilot() {
    }

    static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        DepthTunnels t = DepthClient.tunnels();
        boolean on = DepthClient.oil().pilot() && DepthClient.state().active() && t != null && p != null;
        if (!on) {
            if (driving) {
                keys(mc.options, false, false, false, false);
                driving = false;
            }
            if (!on) {
                mode = Mode.SWIM;
                index = 0;
                pocketDone = -1;
            }
            return;
        }
        driving = true;
        List<int[]> way = t.way();
        double[] c = DepthClient.cellOf(p.getX(), p.getY() + p.getBbHeight() / 2, p.getZ());
        double[] eye = DepthClient.cellOf(p.getX(), p.getEyeY(), p.getZ());
        int[] at = way.get(index);
        boolean lost = Math.pow(at[0] + 0.5 - c[0], 2) + Math.pow(at[1] + 0.5 - c[1], 2) + Math.pow(at[2] + 0.5 - c[2], 2) > 9;
        // Put somewhere further on (a film's jump), it finds its place along the whole way.
        for (int i = lost && c[2] > 0 ? 0 : index; i < (lost && c[2] > 0 ? way.size() : Math.min(way.size(), index + 4)); i++) {
            int[] w = way.get(i);
            if (Math.pow(w[0] + 0.5 - c[0], 2) + Math.pow(w[1] + 0.5 - c[1], 2) + Math.pow(w[2] + 0.5 - c[2], 2) < 0.8 * 0.8) {
                index = i;
            }
        }
        modeTicks++;
        sinceSwap++;
        Options o = mc.options;
        var oil = DepthClient.oil();
        Vec3 headAt = oil.on() ? new Vec3(oil.x(), oil.y(), oil.z()) : null;
        double near = headAt == null ? Double.MAX_VALUE : headAt.distanceTo(p.getEyePosition());
        boolean seen = headAt != null && near < REACH && !oil.inRock() && mc.level.clip(new net.minecraft.world.level.ClipContext(
                p.getEyePosition(), headAt, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, p)).getType() == net.minecraft.world.phys.HitResult.Type.MISS;
        switch (mode) {
            case SWIM -> {
                int next = nextStop(t, index);
                if (isPocket(t, index) && pocketDone != index) {
                    need = (int) Math.round((next - index) / 3.3 * 20 + 40);
                    if (p.getAirSupply() < need) {
                        found = false;
                        set(Mode.RISE);
                        return;
                    }
                    pocketDone = index;
                }
                if (t.inCaveAir(eye[0], eye[1], eye[2])) {
                    uv(o, false, oil.uv());
                    set(Mode.CLIMB);
                    return;
                }
                if (near < TOO_CLOSE && oil.charge() > 0.35 && index < way.size() - 2) {
                    set(Mode.HOLD);
                    return;
                }
                // Up the shaft, then aside over the pool toward the cave's middle, away from the mouth.
                double[] middle = t.caveAir();
                double[] aim = index >= way.size() - 1 ? new double[]{middle[0], way.get(index)[1] + 3.2, middle[2]}
                        : ahead(way, c);
                steer(p, aim);
                keys(o, true, true, false, false);
            }
            case RISE -> {
                int[] w = way.get(index);
                steer(p, new double[]{w[0] + 0.5, w[1] + 3, w[2] + 0.5 + 0.01});
                keys(o, false, false, true, false);
                int kind = t.kind((int) Math.floor(eye[0]), (int) Math.floor(eye[1]), (int) Math.floor(eye[2]));
                if (kind == DepthTunnels.POCKET_AIR || kind == DepthTunnels.POCKET_LIGHT || modeTicks > 40) {
                    set(Mode.BREATHE);
                }
            }
            case BREATHE -> {
                keys(o, false, false, false, false);
                // Looking down the neck, the beam on the water under it: the ultraviolet once the oil is in reach.
                int[] w = way.get(index);
                steer(p, new double[]{w[0] + 0.5, w[1] + 0.3, w[2] + 0.51}, 10);
                uv(o, seen && oil.charge() > 0.08, oil.uv());
                boolean breathed = p.getAirSupply() >= Math.min(p.getMaxAirSupply(), need + 10);
                found |= oil.held();
                // Breathed enough, it goes down when the oil is not about to come under the neck: far off, or found by
                // the beam and fleeing; or when there is no charge left to hold it.
                if (breathed && (near > 7 || found && near > 4.5 || oil.charge() < 0.1 && !oil.uv())) {
                    set(Mode.SINK);
                }
            }
            case HOLD -> {
                // Turned on the oil close behind: the ultraviolet on it until it has drawn back or the charge is low.
                keys(o, false, false, false, false);
                double[] h = DepthClient.cellOf(headAt == null ? p.getX() : headAt.x, headAt == null ? p.getY() : headAt.y,
                        headAt == null ? p.getZ() : headAt.z);
                steer(p, h, 30);
                if (seen) {
                    uv(o, true, oil.uv());
                }
                if (near > 7 || oil.charge() < 0.06 || modeTicks > 70 || headAt == null) {
                    uv(o, false, oil.uv());
                    set(Mode.SWIM);
                }
            }
            case SINK -> {
                keys(o, false, false, false, true);
                int[] w = way.get(index);
                uv(o, seen && oil.charge() > 0.08, oil.uv());
                if (p.isUnderWater() && c[1] < w[1] + 0.9 || modeTicks > 30) {
                    uv(o, false, oil.uv());
                    pocketDone = index;
                    set(Mode.SWIM);
                }
            }
            case CLIMB -> {
                // Out of the pool onto the cave's floor, away from the shaft.
                int[] top = way.get(way.size() - 1);
                double[] middle = t.caveAir();
                double dx = middle[0] - top[0] - 0.5, dz = middle[2] - top[2] - 0.5, len = Math.max(1e-6, Math.hypot(dx, dz));
                steer(p, new double[]{top[0] + 0.5 + dx / len * 3.4, top[1] + 3.6, top[2] + 0.5 + dz / len * 3.4});
                keys(o, true, false, true, false);
                if (p.onGround() && !p.isInWater() && modeTicks > 3 || modeTicks > 60) {
                    keys(o, false, false, false, false);
                    set(Mode.OUT);
                }
            }
            case OUT -> {
                // Out: it turns slowly round to the pool behind and looks down into it, the lantern on it, and holds.
                int[] top = way.get(way.size() - 1);
                steer(p, new double[]{top[0] + 0.5, top[1] + 2.4, top[2] + 0.5}, 6);
            }
        }
    }

    /** Clicks the swap-hands key if the lantern is not as wanted (once, then waits for the server to answer). */
    private static void uv(Options o, boolean want, boolean on) {
        if (want != on && sinceSwap > 8) {
            net.minecraft.client.KeyMapping.click(o.keySwapOffhand.getKey());
            sinceSwap = 0;
        }
    }

    private static void set(Mode m) {
        mode = m;
        modeTicks = 0;
    }

    private static boolean isPocket(DepthTunnels t, int i) {
        for (int p : t.pockets()) {
            if (p == i) {
                return true;
            }
        }
        return false;
    }

    /** The next place to breathe after cell {@code i}: the next pocket, or the cave. */
    private static int nextStop(DepthTunnels t, int i) {
        for (int p : t.pockets()) {
            if (p > i) {
                return p;
            }
        }
        return t.way().size() + 2;
    }

    /** The point {@link #AHEAD} cells further along the way than the player at {@code c} (in cells). */
    private static double[] ahead(List<int[]> way, double[] c) {
        int i = Math.min(index, way.size() - 2);
        int[] a = way.get(i), b = way.get(i + 1);
        double f = (c[0] - a[0] - 0.5) * (b[0] - a[0]) + (c[1] - a[1] - 0.5) * (b[1] - a[1]) + (c[2] - a[2] - 0.5) * (b[2] - a[2]);
        double along = Math.min(way.size() - 1, i + Math.max(0, Math.min(1, f)) + AHEAD);
        int j = (int) Math.floor(along);
        int[] p = way.get(j), q = way.get(Math.min(way.size() - 1, j + 1));
        double g = along - j;
        return new double[]{p[0] + 0.5 + (q[0] - p[0]) * g, p[1] + 0.5 + (q[1] - p[1]) * g, p[2] + 0.5 + (q[2] - p[2]) * g};
    }

    /** Turns the view toward a point in cells, no faster than {@link #TURN} a tick. */
    private static void steer(LocalPlayer p, double[] cell) {
        steer(p, cell, TURN);
    }

    private static void steer(LocalPlayer p, double[] cell, double turn) {
        double[] w = DepthClient.tunnelPoint(cell[0], cell[1], cell[2]);
        Vec3 to = new Vec3(w[0], w[1], w[2]).subtract(p.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
        float pitch = (float) Math.toDegrees(-Math.atan2(to.y, Math.hypot(to.x, to.z)));
        float dy = net.minecraft.util.Mth.wrapDegrees(yaw - p.getYRot());
        p.setYRot(p.getYRot() + (float) Math.max(-turn, Math.min(turn, dy)));
        p.setXRot(p.getXRot() + (float) Math.max(-turn, Math.min(turn, pitch - p.getXRot())));
    }

    private static void keys(Options o, boolean forward, boolean sprint, boolean jump, boolean sneak) {
        o.keyUp.setDown(forward);
        o.keySprint.setDown(sprint);
        o.keyJump.setDown(jump);
        o.keyShift.setDown(sneak);
    }
}
