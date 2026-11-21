package tremor.client.lair;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import tremor.config.TremorConfig;
import tremor.core.lair.Grip;
import tremor.lair.MiniTremor;

/**
 * The grip of a lair in the world as this client's player meets it (the owner, 2026-11-21: its invisible blocks
 * were seen, caught the hits meant for a small one and could be stood on; it is to be solid the way an entity is).
 * Each finger and stone claw keeps the player off its shape as {@link LairGrip} draws it (its lumps along its curve;
 * the low roots are walked over): they cannot walk into it, and one who comes down into it (a jump, a landing) is
 * pushed out sideways, never up, so that nobody stands on it. The player's own motion is their client's: nothing of
 * this comes from the server. A stroke at a finger goes to the point of it struck, told to the server as a hit at
 * that point's cell (the game's own block hit, from as far as a block is reached:
 * {@code tremor.lair.WorldLairs#onLeftClickBlock}); a small one before it, or clinging to it, takes the stroke instead,
 * a block before it the block. Nothing behind a finger the crosshair rests on is outlined, mined or used. Main thread.
 */
public final class GripTouch {
    /**
     * How far out from a lump's middle it keeps the player off, and how far it takes a stroke (its turned corners
     * stand out farther than its sides), by the finger's thickness there.
     */
    private static final double SOLID = 0.55, STRUCK = 0.7;
    /** How far round the point to strike's gash, standing out on the finger's outer side, a stroke is taken by it (blocks). */
    private static final double GASH = 0.3;
    /** A lair's grip is felt this near its heart (blocks either way). */
    private static final double NEAR = 8;
    /** A root's box, low on the floor (a stroke at it is taken, and nothing comes of it). */
    private static final double ROOT_IN = 1 / 16.0, ROOT_HIGH = 6 / 16.0;

    /** Whether the attack key was down at the end of the last tick, the tick a stroke last began, the point it struck. */
    private static boolean attackDown;
    private static int strokeTick = -1;
    private static long struck = Long.MIN_VALUE;

    private GripTouch() {
    }

    /** What of a grip the crosshair rests on: its lair, its finger, how far, and the cell struck (a point's or a root's). */
    private record Aim(WorldLairClient.Known known, int finger, double distance, BlockPos cell) {
        long key() {
            return cell.asLong() * 31 + finger;
        }
    }

    /**
     * The lumps of the fingers of {@code known} as they stand, each {x, y, z, radius ({@code solid} of the finger's
     * thickness there), finger}: a standing one from its foot to its tip, a stone claw to where its tip snapped off; a
     * claw crumbled away, or a finger that ended in one of the spare ways (recoiled into the floor, or withered away),
     * is not there.
     */
    private static List<double[]> lumps(WorldLairClient.Known known, double solid) {
        int[] h = known.shape().heartAt;
        int[] heart = {known.x + h[0], known.y + h[1], known.z + h[2]};
        List<Grip.Finger> fingers = known.grip != null ? known.grip.fingers : Grip.fingers(known.shape(), known.seed);
        boolean stone = TremorConfig.CLIENT.gripEnding.get() == TremorConfig.GripEnding.PETRIFY;
        List<double[]> out = new ArrayList<>();
        for (int f = 0; f < fingers.size(); f++) {
            boolean gone = Grip.gone(known.gripState, f);
            if (gone && (!stone || Grip.crumbled(known.gripState, f))) {
                continue;
            }
            Grip.Finger finger = fingers.get(f);
            int lumps = LairGrip.LUMPS + 3 * finger.points().size();
            for (int k = 0; k < lumps; k++) {
                double t = k / (double) (lumps - 1);
                if (gone && t > LairGrip.TIP) {
                    break;
                }
                double[] p = finger.at(t, heart);
                out.add(new double[]{p[0], p[1], p[2], Grip.thickness(t) * solid, f});
            }
        }
        return out;
    }

    /** Whether {@code known}'s heart is within {@link #NEAR} of {@code x, y, z}. */
    private static boolean near(WorldLairClient.Known known, double x, double y, double z) {
        int[] h = known.shape().heartAt;
        return Math.abs(x - known.x - h[0] - 0.5) < NEAR && Math.abs(z - known.z - h[2] - 0.5) < NEAR
                && Math.abs(y - known.y - h[1]) < NEAR;
    }

    /** Each tick, after the player has moved: out of any finger or claw they have come into, sideways. */
    static void onPlayerTickPost(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof LocalPlayer player) || player.isSpectator() || player.noPhysics
                || WorldLairClient.KNOWN.isEmpty()) {
            return;
        }
        AABB box = player.getBoundingBox();
        double x = player.getX(), z = player.getZ(), half = player.getBbWidth() / 2, px = 0, pz = 0;
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level != player.level() || !near(known, x, player.getY(), z)) {
                continue;
            }
            int[] h = known.shape().heartAt;
            for (double[] l : lumps(known, SOLID)) {
                double r = l[3], dy = l[1] < box.minY ? box.minY - l[1] : l[1] > box.maxY ? l[1] - box.maxY : 0;
                if (dy >= r) {
                    continue;
                }
                double reach = half + Math.sqrt(r * r - dy * dy);
                double dx = x + px - l[0], dz = z + pz - l[2], d = Math.hypot(dx, dz);
                if (d >= reach) {
                    continue;
                }
                if (d < 1e-4) { // straight over its middle: out away from the heart
                    dx = l[0] - (known.x + h[0] + 0.5);
                    dz = l[2] - (known.z + h[2] + 0.5);
                    d = Math.max(1e-4, Math.hypot(dx, dz));
                    px += dx / d * reach;
                    pz += dz / d * reach;
                    continue;
                }
                px += dx / d * (reach - d);
                pz += dz / d * (reach - d);
            }
        }
        if (px == 0 && pz == 0) {
            return;
        }
        // Never into a wall: as far out as the blocks round them let them go.
        if (!player.level().noCollision(player, box.move(px, 0, pz))) {
            if (player.level().noCollision(player, box.move(px, 0, 0))) {
                pz = 0;
            } else if (player.level().noCollision(player, box.move(0, 0, pz))) {
                px = 0;
            } else {
                return;
            }
        }
        player.setPos(x + px, player.getY(), z + pz);
        double n = Math.hypot(px, pz), nx = px / n, nz = pz / n;
        Vec3 v = player.getDeltaMovement();
        double into = v.x * nx + v.z * nz;
        if (into < 0) {
            player.setDeltaMovement(v.x - nx * into, v.y, v.z - nz * into); // it does not give
        }
    }

    /**
     * The nearest of a grip along the crosshair's line within the reach a block has, or null: the point struck is the
     * one whose stretch of the finger's curve lies nearest where the stroke lands on it (a lump between two points is
     * either's), a root's cell for a root.
     */
    private static Aim aim(Minecraft mc, float partialTick) {
        LocalPlayer player = mc.player;
        if (player == null || WorldLairClient.KNOWN.isEmpty()) {
            return null;
        }
        Vec3 eye = player.getEyePosition(partialTick), look = player.getViewVector(partialTick);
        double reach = player.blockInteractionRange();
        Aim best = null;
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level != player.level() || !near(known, eye.x, eye.y, eye.z)) {
                continue;
            }
            int finger = -1;
            double least = Double.MAX_VALUE;
            for (double[] l : lumps(known, STRUCK)) {
                double t = along(eye, look, l[0], l[1], l[2], l[3]);
                if (t >= 0 && t <= reach && t < least) {
                    least = t;
                    finger = (int) l[4];
                }
            }
            List<Grip.Finger> fingers = known.grip != null ? known.grip.fingers : Grip.fingers(known.shape(), known.seed);
            int[] h = known.shape().heartAt;
            int[] heart = {known.x + h[0], known.y + h[1], known.z + h[2]};
            if (finger >= 0 && (best == null || least < best.distance)) {
                Grip.Finger on = fingers.get(finger);
                Vec3 hit = eye.add(look.scale(least));
                double nearest = 0, d = Double.MAX_VALUE;
                for (int j = 0; j <= 48; j++) {
                    double[] q = on.at(j / 48.0, heart);
                    double dd = hit.distanceToSqr(q[0], q[1], q[2]);
                    if (dd < d) {
                        d = dd;
                        nearest = j / 48.0;
                    }
                }
                int n = on.points().size();
                int[] p = on.points().get(Math.min(n - 1, (int) ((1 - nearest) * n)));
                best = new Aim(known, finger, least, new BlockPos(known.x + p[0], known.y + p[1], known.z + p[2]));
            }
            for (int f = 0; f < fingers.size(); f++) {
                Grip.Finger on = fingers.get(f);
                for (int i = 0; i < on.points().size() && !Grip.gone(known.gripState, f); i++) {
                    double[] g = on.side(on.pointT(i), heart, 0);
                    double t = Grip.look(known.gripState, f, i) == Grip.LIT ? along(eye, look, g[0], g[1], g[2], GASH) : -1;
                    if (t >= 0 && t <= reach && (best == null || t < best.distance)) {
                        int[] p = on.points().get(i);
                        best = new Aim(known, f, t, new BlockPos(known.x + p[0], known.y + p[1], known.z + p[2]));
                    }
                }
            }
            boolean stone = TremorConfig.CLIENT.gripEnding.get() == TremorConfig.GripEnding.PETRIFY;
            for (int f = 0; f < fingers.size(); f++) {
                if (Grip.gone(known.gripState, f) && (!stone || Grip.crumbled(known.gripState, f))) {
                    continue;
                }
                for (int[] r : fingers.get(f).roots()) {
                    double rx = known.x + r[0], ry = known.y + r[1], rz = known.z + r[2];
                    var at = new AABB(rx + ROOT_IN, ry, rz + ROOT_IN, rx + 1 - ROOT_IN, ry + ROOT_HIGH, rz + 1 - ROOT_IN)
                            .clip(eye, eye.add(look.scale(reach)));
                    double t = at.isPresent() ? at.get().distanceTo(eye) : Double.MAX_VALUE;
                    if (t <= reach && (best == null || t < best.distance)) {
                        best = new Aim(known, f, t, BlockPos.containing(rx, ry, rz));
                    }
                }
            }
        }
        return best;
    }

    /** How far along the line from {@code eye} the way of {@code look} (of unit length) it meets a ball; -1: never. */
    private static double along(Vec3 eye, Vec3 look, double x, double y, double z, double r) {
        double ox = eye.x - x, oy = eye.y - y, oz = eye.z - z;
        double b = ox * look.x + oy * look.y + oz * look.z, c = ox * ox + oy * oy + oz * oz - r * r, disc = b * b - c;
        if (disc < 0) {
            return -1;
        }
        double t = -b - Math.sqrt(disc);
        return t >= 0 ? t : -b + Math.sqrt(disc); // from inside it: where it leaves it
    }

    /**
     * Whether what the crosshair rests on of a grip comes before what the game itself found there (a block or an
     * entity farther off, or nothing): as an entity it hides what is behind it, and a small one on it or before it
     * takes the stroke.
     */
    private static boolean first(Aim aim, HitResult hit, Vec3 eye) {
        return aim != null && (hit == null || hit.getType() == HitResult.Type.MISS
                || hit.getLocation().distanceTo(eye) > aim.distance);
    }

    /**
     * Whether a small one clinging to a finger (mending its crack, or feeding a stone claw back) is on the crosshair's
     * line before what of the grip it rests on: the stroke is the small one's (the game gives it to it within the reach
     * an entity has; farther off, nothing comes of it), never the point's behind it.
     */
    private static boolean screened(Minecraft mc, Aim aim) {
        Vec3 eye = mc.player.getEyePosition(), end = eye.add(mc.player.getViewVector(1.0F).scale(aim.distance));
        for (MiniTremor mini : mc.level.getEntitiesOfClass(MiniTremor.class, new AABB(eye, end).inflate(1),
                m -> m.state() == MiniTremor.MEND || m.state() == MiniTremor.FEED)) {
            if (mini.getBoundingBox().inflate(0.1).clip(eye, end).isPresent()) {
                return true;
            }
        }
        return false;
    }

    /**
     * A stroke or a use with the crosshair on a finger or claw first: nothing behind it is hit, mined or used. A new
     * stroke (or one held onto another cell) is told to the server as a hit at the cell struck, the arm swinging as at
     * a block (what comes of it is the server's: the lit point bursts); with a small one clinging there before it, not.
     */
    static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!(event.isAttack() || event.isUseItem()) || mc.player == null || mc.level == null) {
            return;
        }
        Aim aim = aim(mc, 1.0F);
        if (!first(aim, mc.hitResult, mc.player.getEyePosition())) {
            return;
        }
        event.setCanceled(true);
        if (!event.isAttack()) {
            event.setSwingHand(false);
            return;
        }
        int tick = mc.player.tickCount;
        boolean fresh = !attackDown && strokeTick != tick;
        if (fresh) {
            strokeTick = tick;
        }
        event.setSwingHand(fresh);
        long key = aim.key();
        if ((fresh || key != struck) && !screened(mc, aim) && mc.getConnection() != null) {
            Vec3 look = mc.player.getViewVector(1.0F);
            mc.getConnection().send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                    aim.cell, Direction.getNearest(-look.x, -look.y, -look.z)));
        }
        struck = key;
    }

    /** No outline on a block behind a finger or claw the crosshair rests on. */
    static void onHighlight(RenderHighlightEvent.Block event) {
        Minecraft mc = Minecraft.getInstance();
        float partialTick = event.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        if (mc.player != null && first(aim(mc, partialTick), event.getTarget(), mc.player.getEyePosition(partialTick))) {
            event.setCanceled(true);
        }
    }

    /** The attack key as it is at the end of each tick: let go, the next stroke is a new one. */
    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        attackDown = mc.options.keyAttack.isDown();
        if (!attackDown) {
            struck = Long.MIN_VALUE;
        }
    }
}
