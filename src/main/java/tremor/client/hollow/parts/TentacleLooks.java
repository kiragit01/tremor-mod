package tremor.client.hollow.parts;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.core.lair.NestDrag;
import tremor.hollow.events.StrandRope;
import tremor.hollow.events.TentacleRules;
import tremor.hollow.parts.HollowPart;
import net.minecraftforge.event.TickEvent;
import tremor.network.TremorNetwork;

/**
 * The strands across the way (event 10, {@code tremor.hollow.events.Tentacles}; the owner, 2026-12-05: «я думал чтоб эти
 * жгуты прям наискосок и может свисали слегка и чел бы их рубил и он типа на стенах бы свисали регдолом»), on this
 * client: each a rope ({@link StrandRope}) hung between its two ends in the rock and stepped a tick at a time here,
 * drawn as the vine's grab draws its tentacles ({@code tremor.client.lair.NestHold}): lumps of flesh along it, each a
 * real block in a free pose keeping its cube's shape, in the hollow's flesh as its grip's tentacles are
 * ({@link EventLooks}). It sags, and sways slowly. A body walking into it pushes its points before it and so pulls it
 * taut; the tauter, the harder it pushes this client's own player back, until it lets them no further ({@link #hold}:
 * «игрок... мог бы их своим телом натягивать слегка проступая вперед, но так как жгут динамически из-за него натянут
 * он не дает дальше его натянуть типа опять же как выталкивание из мобов»); let go, it hangs a little longer than
 * before. A stroke is found on the strand itself, where the crosshair rests on it ({@link #aim}), and told to the
 * server; it dents the strand there, the dent running along it and dying down, and the wound it leaves narrows,
 * darkens and stretches the strand at that place ({@link #loosen}); torn there, its two halves swing from their own
 * ends and stay hanging, drying. Nothing here is the server's but the wounds and the tear. Main thread (the steps) and
 * render thread (the drawing): one thread on a client.
 */
public final class TentacleLooks {
    /** Lumps this share of their size apart along the strand (the grab's coil's gap). */
    private static final double GAP = 0.55;
    /** A wound reaches this far either way along the strand (blocks), narrowing the lumps it reaches by this share at the most. */
    private static final double GASH = 0.22, NARROW = 0.5;
    /** A stroke knocks the strand's points at it on this fast (blocks a tick), those within about this far along it (blocks). */
    private static final double DENT = 0.22, DENT_WIDE = 0.28;
    /** It sways as if pushed this much a tick (blocks a tick each tick), slowly, each its own way and pace. */
    private static final double SWAY = 0.008;
    /**
     * The way round the body longer than the strand by {@link #FEEL} of it, it pushes its player back this fast a tick
     * for each of its two sides (in between, by as much of that), following by this share a tick.
     */
    private static final double PULL = 0.2, FEEL = 0.09, EASE = 0.3;
    /** Strands within this far of this client's player are stepped (blocks). */
    private static final double NEAR = 24;
    /**
     * A point on a block is kept out of it by this share of a lump's size and loses this share of its speed along a
     * floor. Torn, a strand's halves dry after {@link #SETTLE} ticks over {@link #DRY}, this far toward {@link #DEAD},
     * shrinking by {@link #SHRINK}; its lumps within {@link #FRAY} blocks of the tear are smaller, the nearer the more.
     */
    private static final double RUB = 0.45, HALF = 0.7, DRIES = 0.55, SHRINK = 0.1, FRAY = 0.3;
    private static final int SETTLE = 30, DRY = 60;
    private static final float[] DEAD = {0.5F, 0.42F, 0.38F};

    private static final PoseStack POSE = new PoseStack();
    private static final RandomSource RANDOM = RandomSource.create(42);
    private static BlockState flesh, dim, dark;
    /** Each flesh's cube, its faces by side (6: those facing no side), asked of its model once. */
    private static final java.util.Map<BlockState, List<List<BakedQuad>>> FACES = new java.util.HashMap<>();
    /** The bodies near this tick, the strand being stepped and its level ({@link #out}). */
    private static final List<Player> BODIES = new ArrayList<>();
    private static Kept stepping;
    private static ClientLevel steppingLevel;
    private static LocalPlayer own;
    private static final BlockPos.MutableBlockPos CELL = new BlockPos.MutableBlockPos();
    /** The last game time the attack key was up at a tick's end, and that of the last stroke (a click is one stroke). */
    private static long upAt, blowAt = -1;
    /** What the steps cost: nanoseconds, strands stepped and ticks, told in the log now and then. */
    private static long stepNanos, stepped, stepTicks;
    private static final boolean TRACE = false;

    private TentacleLooks() {
    }

    /** Out of the world: the cubes asked of the models go (a resource pack may change them). */
    static void forget() {
        FACES.clear();
        BODIES.clear();
        stepping = null;
        steppingLevel = null;
        own = null;
    }

    /** A strand on this client: its rope, its lumps, what of the server's telling it has taken in. */
    static final class Kept {
        StrandRope rope;
        double length, size;
        /** Each lump {its place along the rope's points, its size, yaw, tilt, spin, which flesh (0..1), how far along (blocks)}. */
        final List<double[]> lumps = new ArrayList<>();
        /** Each lump's way along the rope as it hung at first: its cube turns as the rope turns from it. */
        Vector3f[] along;
        /** The wounds taken in; the game time it was stepped up to and that of its tear. */
        int[] wounds = new int[0];
        long tick = Long.MIN_VALUE, tornTick;
        /** How much longer it has been pulled for good, and the tautest of the pull it is in. */
        double loose, peak;
        /** How it pushes this client's player back now (blocks a tick each tick). */
        Vec3 pull = Vec3.ZERO;
        /** Its sway's paces (ticks a swing), moments and ways, by its seed. */
        double pace1, pace2, phase1, phase2, swayX, swayZ;
        /** The points this client's player pushed this tick. */
        boolean[] touch;
    }

    private static Kept kept(CompoundTag geom) {
        Kept kept = new Kept();
        kept.length = geom.getDouble("length");
        kept.size = geom.getDouble("size");
        kept.rope = new StrandRope(new double[]{geom.getDouble("ax"), geom.getDouble("ay"), geom.getDouble("az")},
                new double[]{geom.getDouble("bx"), geom.getDouble("by"), geom.getDouble("bz")}, kept.length);
        kept.touch = new boolean[kept.rope.n];
        Random random = new Random(geom.getLong("seed"));
        double[] p = new double[3], q = new double[3];
        List<Vector3f> along = new ArrayList<>();
        for (double s = 0; s <= kept.length; ) {
            double u = s / Math.max(1e-6, kept.length), f = u * (kept.rope.n - 1);
            // Thicker by its ends in the rock, each lump its own size.
            double size = kept.size * (1 + 0.25 * sq(2 * u - 1)) * (1 - TentacleRules.SPREAD + 2 * TentacleRules.SPREAD * random.nextDouble());
            kept.lumps.add(new double[]{f, size, random.nextFloat() * 6.283, (random.nextFloat() - 0.5) * 0.7,
                    random.nextFloat() * 6.283, random.nextDouble(), s});
            kept.rope.point(f - 0.5, 1, p);
            kept.rope.point(f + 0.5, 1, q);
            Vector3f way = new Vector3f((float) (q[0] - p[0]), (float) (q[1] - p[1]), (float) (q[2] - p[2]));
            along.add(way.lengthSquared() < 1e-10F ? new Vector3f(0, 1, 0) : way.normalize());
            s += GAP * size;
        }
        kept.along = along.toArray(new Vector3f[0]);
        kept.pace1 = 70 + 50 * random.nextDouble();
        kept.pace2 = kept.pace1 * (1.3 + 0.3 * random.nextDouble());
        kept.phase1 = random.nextDouble();
        kept.phase2 = random.nextDouble();
        double turn = 6.283 * random.nextDouble();
        kept.swayX = Math.cos(turn);
        kept.swayZ = Math.sin(turn);
        return kept;
    }

    /**
     * {@code part}'s strand as the server tells it at {@code now}: made if there is none ({@code kept} null) or it is
     * whole again (a film's); each new stroke dents it and its wound stretches it; torn, it comes apart there (one torn
     * before this client saw it hangs settled at once).
     */
    private static Kept sync(Kept kept, HollowPart part, ClientLevel level, long now) {
        boolean fresh = kept == null || !part.gone() && kept.rope.torn >= 0;
        if (fresh) {
            kept = kept(part.geom());
        }
        int[] wounds = part.wounds();
        if (!java.util.Arrays.equals(wounds, kept.wounds)) {
            for (int w = 0; w + 2 < wounds.length; w += 3) {
                boolean struck = w + 2 >= kept.wounds.length || kept.wounds[w + 2] != wounds[w + 2];
                if (struck && now - wounds[w + 2] < 10) {
                    dent(kept, level, wounds[w] / 1000.0);
                }
            }
            kept.wounds = wounds;
            loosen(kept);
        }
        if (part.gone() && kept.rope.torn < 0) {
            double torn = TentacleRules.torn(wounds);
            kept.rope.tear((int) Math.floor((torn < 0 ? 0.5 : torn) * (kept.rope.n - 1)));
            kept.tornTick = Math.round(now - part.sinceGone(now));
            if (now - kept.tornTick > 5) {
                stepping = kept;
                steppingLevel = level;
                BODIES.clear();
                kept.rope.settle(100, TentacleLooks::out);
            }
        }
        return kept;
    }

    /** Each stretch of the strand is as long as its wounds and the pulls it has had leave it. */
    private static void loosen(Kept kept) {
        StrandRope rope = kept.rope;
        for (int i = 0; i + 1 < rope.n; i++) {
            rope.more[i] = 1 + kept.loose + TentacleRules.GASH_MORE * gash(kept, (i + 0.5) / (rope.n - 1) * kept.length);
        }
    }

    /** How deep the strand is wounded {@code at} blocks along it: 1 through, at a wound's middle; nothing far from any. */
    private static double gash(Kept kept, double at) {
        double most = 0;
        for (int w = 0; w + 2 < kept.wounds.length; w += 3) {
            double d = (at - kept.wounds[w] / 1000.0 * kept.length) / GASH;
            most = Math.max(most, Math.exp(-d * d) * kept.wounds[w + 1] / NestDrag.THROUGH);
        }
        return most;
    }

    /** A stroke {@code at} (0..1) along the strand knocks it on there, away from whoever stands nearest: a dent. */
    private static void dent(Kept kept, ClientLevel level, double at) {
        StrandRope rope = kept.rope;
        int mid = (int) Math.round(at * (rope.n - 1));
        Player by = level.getNearestPlayer(rope.x[mid], rope.y[mid], rope.z[mid], 8, false);
        Vec3 way = by == null ? new Vec3(0, -1, 0) : by.getViewVector(1);
        for (int i = 1; i < rope.n - 1; i++) {
            double d = (i - at * (rope.n - 1)) * kept.length / (rope.n - 1) / DENT_WIDE, push = DENT * Math.exp(-d * d);
            rope.push(i, way.x * push, way.y * push, way.z * push);
        }
    }

    // ---- its steps, and the bodies in it ----

    /** Each tick, after this client's player has moved: the strands near are stepped, and hold the player back. */
    public static void onPlayerTickPost(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.player instanceof LocalPlayer player)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = player.clientLevel;
        long now = level.getGameTime();
        if (!mc.options.keyAttack.isDown()) {
            upAt = now;
        }
        if (PartsRenderer.SEEN.isEmpty()) {
            return;
        }
        long began = System.nanoTime();
        own = player;
        boolean any = false;
        for (HollowPart part : PartsRenderer.SEEN) {
            PartsRenderer.Built built = PartsRenderer.BUILT.get(part.getId());
            if (part.kind() != HollowPart.TENTACLE || built == null || part.isRemoved() || part.level() != level
                    || part.distanceToSqr(player) > NEAR * NEAR) {
                continue;
            }
            if (!any) {
                any = true;
                BODIES.clear();
                for (Player body : level.players()) {
                    if (!body.isSpectator() && body.distanceToSqr(part) < 8 * 8) {
                        BODIES.add(body);
                    }
                }
            }
            Kept kept = built.tentacle = sync(built.tentacle, part, level, now);
            if (kept.tick == now) {
                continue;
            }
            stepping = kept;
            steppingLevel = level;
            StrandRope rope = kept.rope;
            java.util.Arrays.fill(kept.touch, false);
            for (int i = 1; i < rope.n - 1; i++) {
                double u = i / (double) (rope.n - 1), reach = rope.torn < 0 ? Math.sin(Math.PI * u) : 0.3;
                double a = SWAY * reach * Math.sin(2 * Math.PI * (now / kept.pace1 + kept.phase1) - 2 * u);
                double b = 0.6 * SWAY * reach * Math.sin(2 * Math.PI * (now / kept.pace2 + kept.phase2) - 1.3 * u);
                rope.push(i, kept.swayX * a - kept.swayZ * b, 0.3 * b, kept.swayZ * a + kept.swayX * b);
            }
            rope.step(TentacleLooks::out);
            kept.tick = now;
            stepped++;
            if (rope.torn < 0 && !player.isSpectator() && !player.noPhysics) {
                hold(kept, player);
            }
        }
        if (any) {
            stepNanos += System.nanoTime() - began;
            if (++stepTicks >= 600) {
                tremor.Tremor.LOGGER.info("Hollow strands: {} stepped a tick, {} ms a tick", stepped / stepTicks,
                        String.format(java.util.Locale.ROOT, "%.3f", stepNanos / 1e6 / stepTicks));
                stepNanos = stepped = stepTicks = 0;
            }
        }
    }

    /**
     * Point {@code i} of the strand being stepped is put out of the bodies near (out the side of the body it was on
     * before the body moved, so a body walking into it carries it along before it) and, once a tick, out of the blocks
     * (off a wall, onto a floor); the points this client's player pushed are marked.
     */
    private static void out(StrandRope rope, int i, boolean last) {
        Kept kept = stepping;
        double r = 0.5 * kept.size + 0.03;
        for (Player body : BODIES) {
            AABB box = body.getBoundingBox();
            double x0 = box.minX - r, x1 = box.maxX + r, y0 = box.minY - r, y1 = box.maxY + r, z0 = box.minZ - r, z1 = box.maxZ + r;
            double x = rope.x[i], y = rope.y[i], z = rope.z[i];
            if (x <= x0 || x >= x1 || y <= y0 || y >= y1 || z <= z0 || z >= z1) {
                continue;
            }
            double mx = body.getX() - body.xo, my = body.getY() - body.yo, mz = body.getZ() - body.zo, e = 1e-6;
            double wx = rope.ox[i], wy = rope.oy[i], wz = rope.oz[i];
            double[] in = {x - x0, x1 - x, y - y0, y1 - y, z - z0, z1 - z};
            boolean[] was = {wx <= x0 - mx + e, wx >= x1 - mx - e, wy <= y0 - my + e, wy >= y1 - my - e, wz <= z0 - mz + e,
                    wz >= z1 - mz - e};
            int side = -1;
            for (int pass = 0; pass < 2 && side < 0; pass++) { // the side it was on; else the nearest
                for (int f = 0; f < 6; f++) {
                    if ((pass == 1 || was[f]) && (side < 0 || in[f] < in[side])) {
                        side = f;
                    }
                }
            }
            switch (side) {
                case 0 -> rope.x[i] = x0;
                case 1 -> rope.x[i] = x1;
                case 2 -> rope.y[i] = y0;
                case 3 -> rope.y[i] = y1;
                case 4 -> rope.z[i] = z0;
                default -> rope.z[i] = z1;
            }
            kept.touch[i] |= body == own;
        }
        if (!last || i < 2 || i > rope.n - 3 || steppingLevel == null) {
            return; // by its ends it is in its own rock
        }
        ClientLevel level = steppingLevel;
        double h = kept.size * HALF;
        for (int side = 0; side < 4; side++) {
            double ex = rope.x[i] + (side == 0 ? h : side == 1 ? -h : 0), ez = rope.z[i] + (side == 2 ? h : side == 3 ? -h : 0);
            if (level.getBlockState(CELL.set(Mth.floor(ex), Mth.floor(rope.y[i]), Mth.floor(ez))).getCollisionShape(level, CELL).isEmpty()) {
                continue;
            }
            if (side < 2) {
                rope.x[i] = rope.px[i] = side == 0 ? CELL.getX() - h : CELL.getX() + 1 + h;
            } else {
                rope.z[i] = rope.pz[i] = side == 2 ? CELL.getZ() - h : CELL.getZ() + 1 + h;
            }
        }
        CELL.set(Mth.floor(rope.x[i]), Mth.floor(rope.y[i] - h), Mth.floor(rope.z[i]));
        VoxelShape shape = level.getBlockState(CELL).getCollisionShape(level, CELL);
        if (!shape.isEmpty() && rope.y[i] - h < CELL.getY() + shape.max(Direction.Axis.Y)) {
            rope.y[i] = rope.py[i] = CELL.getY() + shape.max(Direction.Axis.Y) + h;
            rope.px[i] += (rope.x[i] - rope.px[i]) * RUB;
            rope.pz[i] += (rope.z[i] - rope.pz[i]) * RUB;
        }
    }

    /**
     * A strand left whole holds {@code player}, who pushed it this tick, back: as a rope pulled round a body pulls on
     * it, along the strand away from the body on both sides of it, the harder the tauter ({@link #PULL}, as the game
     * pushes one out of a mob: speed, never place); pulled as taut as it goes ({@link TentacleRules#STRETCH}), the
     * player's speed into it is gone too. Slack, it holds nobody; let go after a pull, it stays a little longer than
     * it was ({@link TentacleRules#LOOSEN} at the most).
     */
    private static void hold(Kept kept, LocalPlayer player) {
        StrandRope rope = kept.rope;
        int a = -1, b = -1;
        for (int i = 1; i < rope.n - 1; i++) {
            if (kept.touch[i]) {
                a = a < 0 ? i : a;
                b = i;
            }
        }
        if (a < 0) {
            kept.pull = kept.pull.scale(1 - EASE);
            if (kept.peak > 0) {
                kept.loose = Math.min(TentacleRules.LOOSEN, kept.loose + 0.35 * kept.peak);
                kept.peak = 0;
                loosen(kept);
            }
            return;
        }
        double taut = rope.taut(a, b);
        kept.peak = Math.max(kept.peak, taut);
        Vec3 one = new Vec3(rope.x[a - 1] - rope.x[a], rope.y[a - 1] - rope.y[a], rope.z[a - 1] - rope.z[a]).normalize();
        Vec3 other = new Vec3(rope.x[b + 1] - rope.x[b], rope.y[b + 1] - rope.y[b], rope.z[b + 1] - rope.z[b]).normalize();
        Vec3 pull = one.add(other).scale(PULL * Math.max(0, taut) / FEEL);
        if (pull.lengthSqr() > 0.2 * 0.2) { // no kick: past that it only stops them
            pull = pull.normalize().scale(0.2);
        }
        // Eased in over a few ticks: the pull follows the body a tick late, and by itself would shake it.
        pull = kept.pull = kept.pull.add(pull.subtract(kept.pull).scale(EASE));
        if (pull.lengthSqr() < 1e-8) {
            return;
        }
        Vec3 back = pull.normalize(), v = player.getDeltaMovement();
        double into = v.dot(back);
        if (into < 0) { // its speed into the strand dies in it, the more the tauter
            v = v.subtract(back.scale(into * Math.min(1, Math.max(0, taut) / FEEL)));
        }
        v = v.add(pull.x, Math.min(0.06, pull.y), pull.z); // never lifted off the floor
        player.setDeltaMovement(v);
        if (TRACE) {
            tremor.Tremor.LOGGER.info("Hollow strands: holds the player at {}: pulled {} of {} longer, pushed back {} a tick", String.format(
                    java.util.Locale.ROOT, "%.2f %.2f %.2f", player.getX(), player.getY(), player.getZ()), String.format(java.util.Locale.ROOT,
                    "%.3f", taut), FEEL, String.format(java.util.Locale.ROOT, "%.3f", pull.length()));
        }
    }

    // ---- a stroke at it ----

    /** A strand the crosshair rests on, within a hand's reach and before what the game found: which, where along it, how far. */
    private record Aim(HollowPart part, double at, double distance) {
    }

    private static Aim aim(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || PartsRenderer.SEEN.isEmpty()) {
            return null;
        }
        Vec3 eye = player.getEyePosition(), look = player.getViewVector(1);
        double reach = player.getEntityReach(); // the game's own: 3, in creative 6 on 1.20.1 (1.21.1: 5)
        if (mc.hitResult != null && mc.hitResult.getType() != HitResult.Type.MISS) {
            reach = Math.min(reach, mc.hitResult.getLocation().distanceTo(eye));
        }
        Aim best = null;
        for (HollowPart part : PartsRenderer.SEEN) {
            PartsRenderer.Built built = PartsRenderer.BUILT.get(part.getId());
            if (part.kind() != HollowPart.TENTACLE || part.gone() || part.isRemoved() || part.level() != player.level()
                    || built == null || built.tentacle == null) {
                continue;
            }
            StrandRope rope = built.tentacle.rope;
            double r = 0.5 * built.tentacle.size + 0.07;
            for (int i = 0; i < rope.n; i++) {
                double cx = rope.x[i] - eye.x, cy = rope.y[i] - eye.y, cz = rope.z[i] - eye.z;
                double t = cx * look.x + cy * look.y + cz * look.z, off = cx * cx + cy * cy + cz * cz - t * t;
                if (t < 0 || off > r * r) {
                    continue;
                }
                double d = t - Math.sqrt(r * r - off);
                if (d <= reach && (best == null || d < best.distance)) {
                    best = new Aim(part, i / (double) (rope.n - 1), d);
                }
            }
        }
        return best;
    }

    /**
     * A click with the crosshair on a strand left whole first: nothing behind it is hit or mined. A new click is a
     * stroke, told to the server with where along the strand it landed; the arm swings, and the swing comes back as
     * after any blow. Where a hint at the strands would be shown from: {@link #aim} is not null (or a strand is near).
     */
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isAttack() || mc.player == null || mc.level == null) {
            return;
        }
        Aim aim = aim(mc);
        if (aim == null) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        if (blowAt < upAt && !mc.player.isSpectator()) {
            blowAt = mc.level.getGameTime();
            TremorNetwork.sendToServer(new tremor.network.TremorStrandPayload(aim.part.getId(), (float) aim.at));
            mc.player.swing(InteractionHand.MAIN_HAND);
            mc.player.resetAttackStrengthTicker();
        }
    }

    /**
     * Test only ({@code probe strand-<n>,<at>}): turns this client's player, by 15 degrees at the most, to look at the
     * {@code n}-th of the strands a film tears (the server's {@code film} of its telling), about {@code at} (0..1) along
     * it as it hangs now, at the place nearest that where the crosshair rests on that strand and no other.
     */
    public static String dev(String what) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        String[] by = what.split(",");
        int n = Integer.parseInt(by[0]);
        double at = by.length > 1 ? Double.parseDouble(by[1]) : 0.5;
        if (player == null) {
            return "probe: no player";
        }
        for (HollowPart part : PartsRenderer.SEEN) {
            PartsRenderer.Built built = PartsRenderer.BUILT.get(part.getId());
            if (part.kind() != HollowPart.TENTACLE || part.geom().getInt("film") != n || built == null || built.tentacle == null) {
                continue;
            }
            StrandRope rope = built.tentacle.rope;
            Vec3 eye = player.getEyePosition();
            float yaw0 = player.getYRot(), pitch0 = player.getXRot();
            float yaw = yaw0, pitch = pitch0;
            boolean clear = false;
            for (double off : new double[]{0, -0.04, 0.04, -0.08, 0.08, -0.12, 0.12, -0.16, 0.16, -0.2, 0.2, 0}) {
                int i = (int) Math.round(Math.max(0.1, Math.min(0.9, at + off)) * (rope.n - 1));
                double dx = rope.x[i] - eye.x, dy = rope.y[i] - eye.y, dz = rope.z[i] - eye.z;
                yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz)));
                player.setYRot(yaw);
                player.setXRot(pitch);
                Aim aim = aim(mc);
                clear = aim != null && aim.part == part;
                if (clear) {
                    break;
                }
            }
            float turn = Mth.wrapDegrees(yaw - yaw0), nod = pitch - pitch0;
            player.setYRot(yaw0 + Mth.clamp(turn, -15, 15));
            player.setXRot(pitch0 + Mth.clamp(nod, -15, 15));
            return String.format(java.util.Locale.ROOT, "probe: turning to strand %d at %.2f (%s), %.0f and %.0f degrees to go", n, at,
                    clear ? "clear" : "covered", Math.abs(turn) - Math.min(15, Math.abs(turn)), Math.abs(nod) - Math.min(15, Math.abs(nod)));
        }
        return "probe: no strand " + n;
    }

    // ---- drawing ----

    /** {@code part}'s strand at {@code now}: its lumps along its rope as it hangs, whole or in its two halves. Quads. */
    static int draw(VertexConsumer out, float[] shade, ClientLevel level, HollowPart part, PartsRenderer.Built built,
                    double now, Vec3 cam) {
        if (flesh == null) { // the hollow's tentacle flesh, as EventLooks has it
            dim = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
            flesh = dim.setValue(LairVeinBlock.PULSE, 2);
            dark = TremorBlocks.LAIR_GRIP.get().defaultBlockState();
        }
        Kept kept = built.tentacle = sync(built.tentacle, part, level, (long) Math.floor(now));
        StrandRope rope = kept.rope;
        double partial = kept.tick == Long.MIN_VALUE ? 1 : Mth.clamp(now - kept.tick, 0, 1);
        boolean torn = rope.torn >= 0;
        double tornAt = torn ? (rope.torn + 0.5) / (rope.n - 1) * kept.length : 0;
        double dry = torn ? smooth((now - kept.tornTick - SETTLE) / DRY) : 0;
        double[] p = new double[3], q = new double[3], l = new double[7];
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        int quads = 0;
        for (int i = 0; i < kept.lumps.size(); i++) {
            double[] lump = kept.lumps.get(i);
            double f = lump[0], lo = 0, hi = rope.n - 1;
            if (torn) { // on its own half
                boolean first = f <= rope.torn + 0.5;
                lo = first ? 0 : rope.torn + 1;
                hi = first ? rope.torn : rope.n - 1;
                f = Math.max(lo, Math.min(hi, f));
            }
            rope.point(f, partial, l);
            rope.point(Math.max(lo, f - 0.5), partial, p);
            rope.point(Math.min(hi, f + 0.5), partial, q);
            Vector3f way = new Vector3f((float) (q[0] - p[0]), (float) (q[1] - p[1]), (float) (q[2] - p[2]));
            double gash = gash(kept, lump[6]), frayed = torn ? smooth(Math.abs(lump[6] - tornAt) / FRAY) : 1;
            double size = lump[1] * (1 - NARROW * gash) * (0.45 + 0.55 * frayed) * (1 - SHRINK * dry);
            BlockState state = lump[5] < 0.15 || gash > 0.3 || frayed < 0.5 ? dark : lump[5] < 0.45 ? dim : flesh;
            l[4] = lump[2];
            l[5] = lump[3];
            l[6] = lump[4];
            quads += lump(out, shade, level, cell, l, size, state, cam, way.lengthSquared() < 1e-10F ? null
                    : new Quaternionf().rotationTo(kept.along[i], way.normalize()), (float) (DRIES * dry));
        }
        return quads;
    }

    /**
     * One real block of {@code state} in a free pose, {@code size} across, at {@code l} (from the camera: {@code cam}),
     * turned first by {@code turn} (null: not), dried {@code dry} of the way to a dead colour: the faces shaded as
     * {@link EventLooks}'s lumps are, in the place's light, never under the parts' floor.
     */
    private static int lump(VertexConsumer out, float[] shade, ClientLevel level, BlockPos.MutableBlockPos cell, double[] l,
                            double size, BlockState state, Vec3 cam, Quaternionf turn, float dry) {
        if (size < 0.02) {
            return 0;
        }
        int packed = LevelRenderer.getLightColor(level, cell.set(l[0], l[1] + 0.05, l[2]));
        int light = LightTexture.pack(Math.max(LightTexture.block(packed), PartsRenderer.LIGHT_FLOOR), LightTexture.sky(packed));
        POSE.pushPose();
        POSE.translate(l[0] - cam.x, l[1] - cam.y, l[2] - cam.z);
        if (turn != null) {
            POSE.mulPose(turn);
        }
        POSE.mulPose(Axis.YP.rotation((float) l[4]));
        POSE.mulPose(Axis.XP.rotation((float) l[5]));
        POSE.mulPose(Axis.YP.rotation((float) l[6]));
        POSE.scale((float) size, (float) size, (float) size);
        POSE.translate(-0.5, -0.5, -0.5);
        List<List<BakedQuad>> faces = FACES.computeIfAbsent(state, s -> {
            BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(s);
            List<List<BakedQuad>> bySide = new ArrayList<>();
            for (int f = 0; f <= 6; f++) {
                RANDOM.setSeed(42);
                bySide.add(List.copyOf(model.getQuads(s, f < 6 ? Direction.from3DDataValue(f) : null, RANDOM, ModelData.EMPTY,
                        null)));
            }
            return bySide;
        });
        PoseStack.Pose last = POSE.last();
        int quads = 0;
        float r = 1 - (1 - DEAD[0]) * dry, g = 1 - (1 - DEAD[1]) * dry, b = 1 - (1 - DEAD[2]) * dry;
        for (int f = 0; f <= 6; f++) {
            float tone = f == 6 ? 1 : 0.55f + 0.45f * shade[f];
            for (BakedQuad quad : faces.get(f)) {
                out.putBulkData(last, quad, tone * r, tone * g, tone * b, light, OverlayTexture.NO_OVERLAY);
                quads++;
            }
        }
        POSE.popPose();
        return quads;
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    private static double sq(double x) {
        return x * x;
    }
}
