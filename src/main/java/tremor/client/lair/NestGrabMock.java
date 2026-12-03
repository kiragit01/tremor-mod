package tremor.client.lair;

import java.util.Random;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import tremor.block.TremorBlocks;
import tremor.core.lair.MainNest;

/**
 * MOCK, does not ship (the owner, 2026-12-03, on the vine taking a player by the legs: «проблема что лоза на полу
 * рисуется пикселями, а не объемна, и её обхват или поднятия в воздух просто бредово будет работать наверное»; on a mock
 * first: «Да, макет»). While a main nest's strand holds this client's player ({@link MainNest#HOLD}), its flat end lifts
 * off the floor as real blocks of flesh in free poses, as the heart's grip fingers are made, and coils round both legs:
 * {@code probe nestgrab-1} lumps as thick as the heart's fingers, {@code -2} smaller lumps in more turns, {@code -3} one
 * thick cord in two turns; {@code -0} the flat strand as it is. The flat strand stops a little under the first lump.
 * {@code probe nestgrab-cam-other|feet|off}: the view from another player's eye a few blocks off, or close at the feet,
 * from a camera of this client's own (the player drawn as others see them). Nothing else: no pull, no hanging.
 */
public final class NestGrabMock {
    /** 0: off; else the look's number. */
    static int variant;
    /** Where the flat strand last lifted off (world), for the cameras to stand on its side. */
    private static double[] lastLand;

    /**
     * A look: lifts off this far from the legs' middle (blocks); its lumps' size where it lifts off, thickest, at its tip;
     * lumps this share of their size apart; turns round the legs; its top lump's middle this high; lumps turned along it.
     */
    private record Look(double land, double first, double most, double tip, double gap, double turns, double top,
                        boolean along) {
    }

    private static final Look[] LOOKS = {null,
            new Look(1.3, 0.16, 0.56, 0.27, 0.55, 1.5, 0.58, false), // the heart's fingers: 0.6 at the foot, 0.27 tip
            new Look(0.9, 0.13, 0.15, 0.10, 0.55, 2.5, 0.62, false), // turns apart: the legs show between
            new Look(1.1, 0.14, 0.24, 0.20, 0.3, 1.75, 0.62, true)};
    private NestGrabMock() {
    }

    public static String dev(String what) {
        if (what.startsWith("cam-")) {
            return camera(what.substring(4));
        }
        variant = Integer.parseInt(what);
        if (variant < 0 || variant >= LOOKS.length) {
            variant = 0;
            throw new IllegalArgumentException("nestgrab-0|1|2|3|cam-other|cam-feet|cam-off");
        }
        return "probe: nest grab mock " + variant;
    }

    /** The arc along {@code nest}'s strand where it lifts off the floor for this client's player it holds; NaN: none. */
    static double land(WorldLairClient.Known known, LairNests.Nest nest, double tip) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (variant == 0 || player == null || nest.phase != MainNest.HOLD || nest.way == null) {
            return Double.NaN;
        }
        double reach = LOOKS[variant].land;
        for (double arc = 0; arc <= tip; arc += tremor.core.shape.NestStrand.STEP) {
            double[] p = nest.way.point(arc);
            if (Math.hypot(known.x + p[0] - player.getX(), known.z + p[2] - player.getZ()) < reach
                    && Math.abs(known.y + p[1] - player.getY()) < 0.6) {
                return arc;
            }
        }
        return Double.NaN;
    }

    /** The strand's lifted end, its lumps from the floor up round the legs. Quads. */
    static int draw(VertexConsumer out, PoseStack pose, ClientLevel level, WorldLairClient.Known known, LairNests.Nest nest,
                    Vec3 cam) {
        double a0 = nest.strand == null ? Double.NaN : land(known, nest, nest.tip);
        if (Double.isNaN(a0)) {
            return 0;
        }
        Look look = LOOKS[variant];
        LocalPlayer player = Minecraft.getInstance().player;
        double[] p0 = nest.way.point(a0);
        double ax = known.x + p0[0], ay = known.y + p0[1], az = known.z + p0[2];
        lastLand = new double[]{ax, ay, az};
        double cx = player.getX(), floor = player.getY(), cz = player.getZ();
        double b = Math.toRadians(player.yBodyRot);
        double fx = -Math.sin(b), fz = Math.cos(b), lx = Math.cos(b), lz = Math.sin(b); // facing; across the legs
        Random random = new Random(nest.seed * 7 + variant);
        int dir = random.nextBoolean() ? 1 : -1;
        double from = Math.atan2((ax - cx) * fx + (az - cz) * fz, (ax - cx) * lx + (az - cz) * lz);
        double start = from + dir * 0.7; // it comes in aslant, on round the way it turns
        // The way as points {x, y, z, size}: over the floor to the legs, rising; then round them, up.
        int come = 60, round = (int) (90 * look.turns);
        double[][] way = new double[come + round][];
        double[] h0 = coil(look, start, 0, cx, floor, cz, fx, fz, lx, lz, look.most);
        double wander = random.nextDouble() * 6.3;
        for (int i = 0; i < come; i++) {
            double v = i / (double) come, s = look.first + (look.most - look.first) * smooth(v);
            double side = 0.08 * Math.sin(Math.PI * v) * Math.sin(wander + 5 * v); // ragged, never straight
            double x = ax + (h0[0] - ax) * v, z = az + (h0[2] - az) * v;
            double ux = h0[0] - ax, uz = h0[2] - az, len = Math.max(1e-6, Math.hypot(ux, uz));
            x += -uz / len * side;
            z += ux / len * side;
            // From mostly sunk into the floor (only its top showing, as the flat strand's width) to lying on it.
            double y = ay + (floor - ay) * v + s * (-0.22 + 0.72 * smooth(v));
            way[i] = new double[]{x, y, z, s};
        }
        for (int i = 0; i < round; i++) {
            double u = i / (double) (round - 1), s = look.most + (look.tip - look.most) * u;
            way[come + i] = coil(look, start + dir * 2 * Math.PI * look.turns * u, u, cx, floor, cz, fx, fz, lx, lz, s);
        }
        BlockState flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
        BlockState dark = TremorBlocks.LAIR_GRIP.get().defaultBlockState();
        var blocks = Minecraft.getInstance().getBlockRenderer();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        int n = 0;
        double walked = 0, next = 0;
        for (int i = 0; i < way.length; i++) {
            if (i > 0) {
                walked += Math.sqrt(sq(way[i][0] - way[i - 1][0]) + sq(way[i][1] - way[i - 1][1]) + sq(way[i][2] - way[i - 1][2]));
            }
            if (walked < next) {
                continue;
            }
            double[] p = way[i];
            double size = p[3] * (0.88 + 0.24 * random.nextDouble());
            next = walked + look.gap * size;
            int j = Math.min(way.length - 1, i + 2), k = Math.max(0, i - 2);
            double tx = way[j][0] - way[k][0], ty = way[j][1] - way[k][1], tz = way[j][2] - way[k][2];
            float yaw, tilt, spin;
            if (look.along) { // a cord: each lump turned along it, a little off
                yaw = (float) (Math.atan2(tx, tz) + 0.25 * (random.nextDouble() - 0.5));
                tilt = (float) (-Math.atan2(ty, Math.hypot(tx, tz)) + 0.3 * (random.nextDouble() - 0.5));
                spin = (float) (0.5 * (random.nextDouble() - 0.5));
            } else { // lumps as the grip's: turned any way
                yaw = random.nextFloat() * 6.283f;
                tilt = (random.nextFloat() - 0.5f) * 0.7f;
                spin = random.nextFloat() * 6.283f;
            }
            BlockState state = random.nextDouble() < 0.25 ? dark : flesh;
            int light = LevelRenderer.getLightColor(level, cell.set(p[0], Math.max(p[1], floor + 0.05), p[2]));
            pose.pushPose();
            pose.translate(p[0] - cam.x, p[1] - cam.y, p[2] - cam.z);
            pose.mulPose(Axis.YP.rotation(yaw));
            pose.mulPose(Axis.XP.rotation(tilt));
            pose.mulPose(Axis.YP.rotation(spin));
            pose.scale((float) size, (float) size, (float) size);
            pose.translate(-0.5, -0.5, -0.5);
            LairVeins.cube(out, pose.last(), blocks.getBlockModel(state), state, light);
            pose.popPose();
            n += 6;
        }
        return n;
    }

    /**
     * A point of the coil round both legs (held together: half a block across, a quarter deep) at angle {@code a} round
     * them in the body's frame, {@code u} of the way up it, of a lump {@code s} across: lumps sunk a little into the legs.
     */
    private static double[] coil(Look look, double a, double u, double cx, double floor, double cz, double fx, double fz,
                                 double lx, double lz, double s) {
        double ex = 0.25 + 0.3 * s, ez = 0.125 + 0.3 * s;
        double low = 0.45 * look.most + 0.02, y = floor + low + (look.top - low) * u;
        double across = ex * Math.cos(a), ahead = ez * Math.sin(a);
        return new double[]{cx + lx * across + fx * ahead, y, cz + lz * across + fz * ahead, s};
    }

    /**
     * A camera of this client's own (a marker never in the level) on the side the strand came in from: {@code other}
     * three blocks off at the eyes, looking at the held player's middle; {@code feet} at knee height a block and a half off,
     * looking at the shins; {@code off} back to the player's own view.
     */
    private static String camera(String which) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            return "probe: no player";
        }
        if (which.equals("off")) {
            mc.setCameraEntity(p);
            return "probe: the player's own view";
        }
        double b = Math.toRadians(p.yBodyRot), fx = -Math.sin(b), fz = Math.cos(b), lx = Math.cos(b), lz = Math.sin(b);
        double sideSign = lastLand == null ? 1
                : Math.signum((lastLand[0] - p.getX()) * lx + (lastLand[2] - p.getZ()) * lz + 1e-9);
        // {across, up from the feet, ahead, the height looked at}
        double[] c = switch (which) {
            case "other" -> new double[]{3.0, 1.62, 1.2, 0.85};
            case "feet" -> new double[]{1.6, 0.6, 0.4, 0.35};
            default -> throw new IllegalArgumentException("nestgrab-cam-other|feet|off");
        };
        double x = p.getX() + lx * c[0] * sideSign + fx * c[2], y = p.getY() + c[1], z = p.getZ() + lz * c[0] * sideSign + fz * c[2];
        double dx = p.getX() - x, dy = p.getY() + c[3] - y, dz = p.getZ() - z;
        Marker m = new Marker(EntityType.MARKER, mc.level);
        m.moveTo(x, y, z, (float) Math.toDegrees(Math.atan2(-dx, dz)), (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        mc.setCameraEntity(m);
        return "probe: nest grab camera " + which;
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    private static double sq(double x) {
        return x * x;
    }
}
