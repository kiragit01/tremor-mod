package tremor.client.lair;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.fml.common.asm.enumextension.EnumProxy;
import net.neoforged.neoforge.client.IArmPoseTransformer;
import net.neoforged.neoforge.client.event.CalculateDetachedCameraDistanceEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.core.lair.MainNest;
import tremor.core.lair.NestDrag;

/**
 * A main nest's strand takes a player as a film ({@link NestDrag}; the owner, 2026-12-03: «как игрока хватает лоза и
 * тянет за ноги и типа он прям видит своё майнкрафт тело и как ноги связаны и другие игроки тоже видят как его типо
 * волочит это щупальце по полу ... к основному гнезду ... и в воздухе держит верх ногами»), as every client near draws
 * it from the same numbers: the strand's end rises off the floor in small lumps of flesh and coils round both legs,
 * two and a half turns with gaps (his «Вариант 2»), growing turn by turn; the body falls onto its back and is dragged
 * feet first along the strand's way; at the nest three tentacles of such lumps rise from its clump to the feet and lift
 * them, the body hung head down, swaying; struck through, each dies back from the cut and the body drops onto its back
 * and stands up. Real blocks of flesh in free poses, each keeping a cube's shape. The held player's own client moves
 * its body along the way ({@link #onMovementInput}, as the pull into the oil is) and shows the film from a low camera
 * aside of its own ({@link #onCameraAngles}), eased in at the grab and back to the player's own eyes at the nest: hung,
 * the view is their own, first person, turned upside down with the body unless the player turned that off (the body
 * hung so that its eyes are where the player's own are), the bound legs drawn over it. Nothing of the view or the body
 * comes from the server. Main thread.
 */
public final class NestHold {
    /** The coil (the mock's look 2): lifts off this far ahead of the legs, its lumps' size there, at most, at its tip. */
    private static final double LAND = 0.9, FIRST = 0.13, MOST = 0.15, TIP = 0.10;
    /** Lumps this share of their size apart; turns round the legs; its top lump's middle this high up the legs. */
    private static final double GAP = 0.55, TURNS = 2.5, TOP = 0.62;
    /** The tentacles: so many lumps each, so big at the root and at the tip; their roots this far out on the clump, this high. */
    private static final int TENTACLE_LUMPS = 28;
    private static final double ROOT_SIZE = 0.22, TIP_SIZE = 0.14, ROOT_OUT = 0.5, ROOT_UP = 0.55;
    /** A lump grows in over this many lumps' worth of the front passing; one struck through dies over these ticks. */
    private static final double GROW_OVER = 3, DIE_SPREAD = 8, DIE_OVER = 5;
    /**
     * A piece of a tentacle struck through ({@link Rope}): falling this much faster a tick (blocks), keeping this share of
     * its speed, losing this share of it rubbing along a floor, held to itself in so many passes a tick, kept out of the
     * blocks by this share of a lump's size. Lying, it dries after {@link #SETTLE} ticks over {@link #DRY}, shrinking by
     * {@link #SHRINK} and darkening toward {@link #DEAD}, then dies away from the cut as a struck tentacle did.
     */
    private static final double WEIGHT = 0.05, KEEP = 0.96, RUB = 0.45, HALF = 0.7, SHRINK = 0.15;
    private static final int PASSES = 12, SETTLE = 24, DRY = 30;
    private static final float[] DEAD = {0.5F, 0.42F, 0.38F};
    /**
     * What it is kept off besides the blocks (both drawn, not blocks): the clump as a dome this wide from its middle and
     * this high, so a piece slides down it onto the floor instead of sinking out of sight in it; the hung body as a round
     * pillar this wide from its middle, from the feet this far down past the hands.
     */
    private static final double DOME_WIDE = 1.05, DOME_HIGH = 1.0, BODY_WIDE = 0.25, BODY_LONG = 2.3;
    /** The body's eyes over its feet, its back over the floor lying (blocks). */
    private static final double EYE = 1.62, BACK = 0.15;
    /** The low camera aside: this far from the body's middle, this high over the floor; its path out arched this high. */
    private static final double SIDE = 2.3, SIDE_UP = 0.75, ARCH = 0.35;
    /**
     * The hand sinks out of the view over {@link #HAND} ticks before the film's camera leaves the eyes (and rises back
     * after); the camera eases halfway out over {@link #CLOSE}, looking down at the legs being coiled, and on out over
     * {@link #CAM_IN} as the body falls; it stays aside through the lift and eases back to the eyes over
     * {@link #CAM_OUT} from {@link #OUT_EARLY} before the hang. Dropped free, it eases out over {@link #DROP_OUT} and
     * back as the body stands up.
     */
    private static final int HAND = 3, CLOSE = 8, CAM_IN = 14, CAM_OUT = 16, OUT_EARLY = 2, DROP_OUT = 10;
    /** Walls in its way: the camera comes nearer the body (and goes back out) at this share of its way a tick at most. */
    private static final double REACH_RATE = 0.06;
    /**
     * Walls aside: the camera swings up over the body toward the other side instead, on an arch from low on its right
     * (0) over it ({@link #RISE} over its middle) to low on its left (pi), tried at so many angles, chosen ahead of time.
     */
    private static final int ANGLES = 13;
    private static final double RISE = 2.0;
    /** Let go before the end, the body stands up from where it was and the coil withers over this long (ticks). */
    private static final int RELEASE = 14;
    /**
     * The camera this near the eyes: the head, body and arms are not drawn (blocks). The film's camera keeps the
     * player's own look until it is this far out, and is looking their own way again before it comes back this near,
     * so they go and come aside of the view, never popping in it.
     */
    private static final double HIDE = 0.7;
    /** Arms over the head (a hair forward of straight up: lying, never into the floor with the sway), a little apart. */
    private static final float ARMS_UP = (float) (0.12 - Math.PI), ARMS_APART = 0.22F;
    /**
     * Hung, the body turns about the vertical toward its front facing the player's look as a weight on a rope: pulled
     * this much a tick per degree off, keeping this share of its speed, at most so fast (degrees a tick); some 2 s round,
     * a little past and back. Its head turns at most this far from its front (degrees).
     */
    private static final double SPIN_PULL = 0.007, SPIN_KEEP = 0.915, SPIN_MOST = 6, HEAD_TURN = 75;

    private static final int NONE = 0, CINE = 1, HANG = 2;

    /**
     * The held body's arms: a pose of NeoForge's own, applied in the model's own setting up (no mixin; Forge 1.20.1 has
     * the same as {@code ArmPose.create}), the vanilla idle sway on top. Set while the body is drawn
     * ({@link #onRenderPlayerPre}); META-INF/enumextensions.json adds it to the game's arm poses.
     */
    public static final EnumProxy<HumanoidModel.ArmPose> HELD = new EnumProxy<>(HumanoidModel.ArmPose.class, false,
            (IArmPoseTransformer) NestHold::posed);
    /** The body being drawn with {@link #HELD}: its entity, how far its arms are over its head, the poses vanilla gave. */
    private static int armsOf = -1;
    private static float armsUp;
    private static HumanoidModel.ArmPose rightWas, leftWas;
    /**
     * Its head: how far turned to look where the player looks (head down), that turn and nod (radians); the time of its
     * strike's swing (0..1, 0: none), taken from the model's own; both done once a body.
     */
    private static float headDown, headYaw, headPitch, swing;
    private static boolean done;
    /** A hung body's turn ({@link #spin}), by entity: {its hold's holdAt, the turn now, a tick before, its speed}. */
    private static final Map<Integer, double[]> SPINS = new HashMap<>();

    /**
     * A body's pose: its feet (world), its facing (degrees, as a body's yaw), how far it is tipped back (degrees:
     * standing 0, on its back 90, head down 180), its swaying (radians about the world's x and z).
     */
    record Pose(double x, double y, double z, double yaw, double tilt, double swayX, double swayZ) {
        Quaternionf turn() {
            return new Quaternionf().rotateZ((float) swayZ).rotateX((float) swayX)
                    .rotateY((float) Math.toRadians(180 - yaw)).rotateX((float) Math.toRadians(tilt));
        }

        /** A point of the body (x across, y up from the feet, z back) in the world. */
        double[] at(double lx, double ly, double lz) {
            Vector3f v = turn().transform(new Vector3f((float) lx, (float) ly, (float) lz));
            return new double[]{x + v.x, y + v.y, z + v.z};
        }
    }

    /** One the strand let go of before the end: the pose it had, and the camera's share aside, at client time {@code at}. */
    private record Release(WorldLairClient.Known known, LairNests.Nest nest, int entity, double lift, double yaw,
                           double tilt, double swayX, double swayZ, double side, double at) {
    }

    private static final Map<Integer, Release> RELEASED = new HashMap<>();
    /** The coil's lumps in the body's frame, by the nest's seed: {x, y, z, size, yaw, tilt, spin, dark}. */
    private static final Map<Long, List<double[]>> COILS = new HashMap<>();
    /** The local player's camera now: the film's mode, the view type to put back, which side of the body the camera keeps. */
    private static int mode = NONE;
    private static CameraType before;
    /** When the view last came back to the player's own eyes (client time): the hand rises back in from then. */
    private static double eyesAgain = Double.NEGATIVE_INFINITY;
    /** The main hand was sunk this frame (the off hand's sinking would add to it). */
    private static boolean mainDipped;
    /**
     * Where on its arch the camera stands each tick of the film (radians) and how far out toward that spot (a share of
     * the way), chosen once a film ahead of time ({@link #prepare}): walls met early and smoothly, never a jump; the
     * last angle used, for a body let go early.
     */
    private static long sideFor = Long.MIN_VALUE;
    private static double[] arch = new double[0], reach = new double[0];
    private static double lastArch;
    /** Where the film's camera stands this frame (world), for the detached view to be put there. */
    private static Vec3 camAt;
    /** {@code probe nestgrab-cam-other}: a camera standing still a few blocks off, looking at the held player. */
    private static double[] watch;
    /** {@code probe nestgrab-aim-k}: the look the player's own turns to, over so many ticks still. */
    private static double[] turn;
    private static int turnLeft;
    /** The attack key at the end of the last tick, the tick a stroke last began (a held key strikes once). */
    private static boolean attackDown;
    private static int strokeTick = -1;
    private static java.lang.reflect.Method setPosition;
    private static boolean reflected;

    private NestHold() {
    }

    // ---- who is held ----

    /** A nest holding someone, with its lair. */
    record Held(WorldLairClient.Known known, LairNests.Nest nest) {
        double t(double now) {
            return now - nest.holdAt;
        }
    }

    /** The nest holding the entity {@code id} on this client, or null. */
    static Held held(int id) {
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            LairNests.Nest[] nests = LairNests.cached(known);
            if (nests == null) {
                continue;
            }
            for (LairNests.Nest nest : nests) {
                if (nest != null && nest.phase == MainNest.HOLD && nest.held == id && nest.drag != null && nest.way != null) {
                    return new Held(known, nest);
                }
            }
        }
        return null;
    }

    /**
     * The server told of {@code nest} anew: if it held {@code entity} and does not now, before the film's end, the body
     * stands up from where it was ({@link #RELEASE}). Called before the nest takes what it was told.
     */
    static void told(WorldLairClient.Known known, LairNests.Nest nest, int held, int phase) {
        if (nest.phase != MainNest.HOLD || nest.held < 0 || nest.drag == null || nest.way == null
                || phase == MainNest.HOLD && held == nest.held) {
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        Entity e = level == null ? null : level.getEntity(nest.held);
        double now = level == null ? 0 : level.getGameTime();
        if (e == null || nest.freeAt >= 0 && now >= nest.freeAt + NestDrag.DROP) {
            return;
        }
        Pose p = pose(known, nest, e, now, 1, false);
        RELEASED.put(e.getId(), new Release(known, nest, e.getId(), p.y - e.getY(), p.yaw, p.tilt, p.swayX, p.swayZ,
                side(new Held(known, nest), now), now));
    }

    private static Release released(int id, double now) {
        Release r = RELEASED.get(id);
        if (r != null && now - r.at > RELEASE) {
            RELEASED.remove(id);
            return null;
        }
        return r;
    }

    // ---- the body ----

    /** How far {@code x} (0..1) of a motion has gone, eased in and out. */
    static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /** The facing of a body lying along the way with its feet {@code arc} along it: toward the nest. */
    private static double wayYaw(WorldLairClient.Known known, LairNests.Nest nest, double arc) {
        double[] a = nest.way.along(arc + 1.5), b = nest.way.along(Math.max(0, arc - 0.3));
        double dx = b[0] - a[0], dz = b[2] - a[2];
        if (Math.hypot(dx, dz) < 1e-3) {
            dx = nest.at[0] + 0.5 - b[0];
            dz = nest.at[2] + 0.5 - b[2];
        }
        return Math.toDegrees(Math.atan2(-dx, dz));
    }

    /**
     * The pose of {@code e} held by {@code nest} at client time {@code now} (its position {@code pt} of the way from its
     * last tick): standing while the coil grows, falling onto its back as the drag sets off, lying while dragged and while
     * the tentacles grow, lifted head down, hung swaying, dropped onto its back once free and standing up.
     * {@code alive}: with the sway and the breath of the hang (the camera keeps still of them).
     */
    static Pose pose(WorldLairClient.Known known, LairNests.Nest nest, Entity e, double now, float pt, boolean alive) {
        double own = e instanceof LivingEntity l ? Mth.rotLerp(pt, l.yBodyRotO, l.yBodyRot) : e.getYRot();
        double[] s = SPINS.get(e.getId());
        double spin = s == null || s[0] != nest.holdAt ? 0 : Mth.lerp(pt, s[2], s[1]);
        return pose(known, nest, Mth.lerp(pt, e.xo, e.getX()), Mth.lerp(pt, e.yo, e.getY()), Mth.lerp(pt, e.zo, e.getZ()), own,
                spin, now, alive);
    }

    /**
     * The same of a body standing at {@code x, y, z} facing {@code own} (degrees) of itself, hung turned {@code spin}
     * (degrees) about the vertical from the way's facing ({@link #spin}); standing up after the drop it turns to its own.
     */
    static Pose pose(WorldLairClient.Known known, LairNests.Nest nest, double x, double y, double z, double own, double spin,
                     double now, boolean alive) {
        NestDrag d = nest.drag;
        double t = now - nest.holdAt;
        double way = wayYaw(known, nest, d.arc(Math.min(t, d.end())));
        double yaw = own + Mth.wrapDegrees(way - own) * smooth(t / (NestDrag.COIL + NestDrag.FALL)) + spin;
        double tilt, lift;
        double hung = nest.freeAt >= 0 ? Math.min(now, nest.freeAt) : now;
        double sway = smooth((hung - nest.holdAt - d.hang()) / 20.0);
        if (nest.freeAt >= 0 && now >= nest.freeAt) {
            // Falling, its chest comes round to the nest (it faced the look) while its feet go back along the way
            // (onMovementInput): it tips onto its back with its head where it hung, never into the nest.
            double u = now - nest.freeAt, turn = Mth.wrapDegrees(180 - spin);
            if (u < NestDrag.DROP_FALL) {
                double k = smooth(u / NestDrag.DROP_FALL);
                tilt = 180 - 90 * k;
                lift = NestDrag.FEET_UP + (BACK - NestDrag.FEET_UP) * k;
                sway *= 1 - k;
                yaw += turn * k;
            } else if (u < NestDrag.DROP_FALL + NestDrag.DROP_LIE) {
                tilt = 90;
                lift = BACK;
                sway = 0;
                yaw += turn;
            } else {
                double k = smooth((u - NestDrag.DROP_FALL - NestDrag.DROP_LIE) / NestDrag.DROP_STAND);
                tilt = 90 * (1 - k);
                lift = BACK * (1 - k);
                sway = 0;
                yaw += turn;
                yaw += Mth.wrapDegrees(own - yaw) * k; // standing, it faces as the game has it once the film ends
            }
        } else if (t < d.end() + NestDrag.GROW) { // lying on the ground under it, over a step behind the feet
            double k = smooth((t - d.off()) / NestDrag.FALL);
            double[] l = NestDrag.lying(nest.way, d.arc(Math.min(t, d.end())));
            tilt = (90 - l[0]) * k;
            lift = (BACK + l[1]) * k;
        } else {
            double k = smooth((t - d.end() - NestDrag.GROW) / NestDrag.LIFT);
            double[] l = NestDrag.lying(nest.way, d.to);
            tilt = 90 - l[0] * (1 - k) + 90 * k;
            lift = BACK + l[1] * (1 - k) + (NestDrag.FEET_UP - BACK) * k;
        }
        if (!alive) {
            sway = 0;
        }
        lift += 0.03 * sway * Math.sin(2 * Math.PI * t / 33);
        return new Pose(x, y + lift, z, yaw, tilt, 0.06 * sway * Math.sin(2 * Math.PI * t / 41),
                0.045 * sway * Math.sin(2 * Math.PI * t / 57 + 1.3));
    }

    /** The pose of {@code e} if a nest holds it or let go of it a moment ago; null else. */
    static Pose pose(Entity e, double now, float pt, boolean alive) {
        Held h = held(e.getId());
        if (h != null) {
            return pose(h.known, h.nest, e, now, pt, alive);
        }
        Release r = released(e.getId(), now);
        if (r == null) {
            return null;
        }
        double k = 1 - smooth((now - r.at) / RELEASE);
        double own = e instanceof LivingEntity l ? Mth.rotLerp(pt, l.yBodyRotO, l.yBodyRot) : e.getYRot();
        return new Pose(Mth.lerp(pt, e.xo, e.getX()), Mth.lerp(pt, e.yo, e.getY()) + r.lift * k, Mth.lerp(pt, e.zo, e.getZ()),
                own + Mth.wrapDegrees(r.yaw - own) * k, r.tilt * k, alive ? r.swayX * k : 0, alive ? r.swayZ * k : 0);
    }

    /** Hold the body: the film's pose instead of vanilla's standing, its legs still and together. */
    static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        var e = event.getEntity();
        if (mc.level == null || (WorldLairClient.KNOWN.isEmpty() && RELEASED.isEmpty())) {
            return;
        }
        float pt = event.getPartialTick();
        Pose p = pose(e, mc.level.getGameTime() + pt, pt, true);
        if (p == null || e.isDeadOrDying()) {
            return;
        }
        PoseStack stack = event.getPoseStack();
        stack.pushPose();
        stack.translate(p.x - Mth.lerp(pt, e.xo, e.getX()), p.y - Mth.lerp(pt, e.yo, e.getY()), p.z - Mth.lerp(pt, e.zo, e.getZ()));
        stack.mulPose(p.turn());
        stack.mulPose(Axis.YP.rotationDegrees(-(180 - Mth.rotLerp(pt, e.yBodyRotO, e.yBodyRot)))); // vanilla turns it so
        e.walkAnimation.setSpeed(0); // the legs held together: no stride while dragged
        PUSHED.add(e.getId());
        PlayerModel<?> m = event.getRenderer().getModel();
        // The arms go over the head as the body falls onto its back (hung head down, they dangle to the floor) and come
        // down as it stands up.
        armsUp = (float) (Math.min(p.tilt, 90) / 90);
        if (armsUp > 0) {
            armsOf = e.getId();
            rightWas = m.rightArmPose;
            leftWas = m.leftArmPose;
            m.rightArmPose = m.leftArmPose = HELD.getValue();
            // Tipped over its back, the body is vanilla's upside-down one turned half round: its head's turn and nod
            // mirrored, it looks where the player looks (as far as a neck turns), eased in with the lift.
            headDown = (float) smooth((p.tilt - 90) / 90);
            done = false;
            headYaw = (float) Math.toRadians(Mth.clamp(Mth.wrapDegrees(p.yaw + 180 - Mth.rotLerp(pt, e.yHeadRotO, e.yHeadRot)),
                    -HEAD_TURN, HEAD_TURN));
            headPitch = (float) Math.toRadians(-Mth.lerp(pt, e.xRotO, e.getXRot()));
        }
        if (e == mc.player && mc.gameRenderer.getMainCamera().getPosition().distanceTo(vec(p.at(0, EYE, 0))) < HIDE) {
            m.head.visible = m.hat.visible = m.body.visible = m.jacket.visible = false; // the camera in the head: legs only
            m.leftArm.visible = m.rightArm.visible = m.leftSleeve.visible = m.rightSleeve.visible = false;
        }
    }

    /**
     * {@link #HELD} on one arm: from where vanilla's own pose (empty or holding something) would have it, over the head.
     * A strike swings the striking arm from there forward and up at where the player looks (hung: at the tentacle above,
     * at the feet), out quick and back slow as vanilla's swing; vanilla's own is left out, it would carry the arm on past
     * the head. The owner, 2026-12-03: «почему-то удары рукой у него идут будто он рукой бьёт в другую сторону».
     */
    private static void posed(HumanoidModel<?> model, LivingEntity entity, HumanoidArm side) {
        if (entity.getId() != armsOf) {
            return;
        }
        if (!done) { // once a body: the model set its head from vanilla's numbers and took the swing's time just before
            done = true;
            swing = model.attackTime;
            model.attackTime = 0;
            model.head.yRot = Mth.lerp(headDown, model.head.yRot, headYaw);
            model.head.xRot = Mth.lerp(headDown, model.head.xRot, headPitch);
        }
        boolean right = side == HumanoidArm.RIGHT;
        ModelPart arm = right ? model.rightArm : model.leftArm;
        float from = (right ? rightWas : leftWas) == HumanoidModel.ArmPose.ITEM ? arm.xRot * 0.5F - (float) (Math.PI / 10) : arm.xRot;
        arm.xRot = Mth.lerp(armsUp, from, ARMS_UP);
        arm.yRot = 0;
        arm.zRot = Mth.lerp(armsUp, 0, right ? -ARMS_APART : ARMS_APART);
        HumanoidArm striking = entity.swingingArm == InteractionHand.OFF_HAND ? entity.getMainArm().getOpposite() : entity.getMainArm();
        if (swing > 0 && side == striking) {
            float back = 1 - swing, out = Mth.sin((1 - back * back * back * back) * (float) Math.PI);
            // Out from the body's front, as far up and round as the player looks (lying: straight up off the chest).
            arm.xRot = Mth.lerp(out, arm.xRot, (float) (-Math.PI / 2) + headDown * headPitch);
            arm.yRot = out * headDown * headYaw;
            arm.zRot = Mth.lerp(out, arm.zRot, 0);
        }
    }

    /**
     * Each tick: every hung body turned a step about the vertical toward its front facing where its player looks (a body
     * tipped over its back faces away from its yaw), as a weight dangling from the tentacles: pulled round, slowing, a
     * little past and back. Before the hang it stays as the drag left it, through the drop as it was when cut free.
     */
    private static void spin(ClientLevel level) {
        long now = level.getGameTime();
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            LairNests.Nest[] nests = LairNests.cached(known);
            for (int c = 0; nests != null && c < nests.length; c++) {
                LairNests.Nest nest = nests[c];
                if (nest == null || nest.phase != MainNest.HOLD || nest.drag == null || nest.way == null
                        || !(level.getEntity(nest.held) instanceof LivingEntity e)) {
                    continue;
                }
                double[] s = SPINS.get(e.getId());
                if (s == null || s[0] != nest.holdAt) {
                    SPINS.put(e.getId(), s = new double[]{nest.holdAt, 0, 0, 0});
                }
                s[2] = s[1];
                if (now - nest.holdAt < nest.drag.hang() || nest.freeAt >= 0 && now >= nest.freeAt) {
                    continue;
                }
                double off = Mth.wrapDegrees(e.getYHeadRot() + 180 - wayYaw(known, nest, nest.drag.to) - s[1]);
                s[3] = Mth.clamp(s[3] * SPIN_KEEP + off * SPIN_PULL, -SPIN_MOST, SPIN_MOST);
                s[1] += s[3];
            }
        }
    }

    private static final java.util.Set<Integer> PUSHED = new java.util.HashSet<>();

    static void onRenderPlayerPost(RenderPlayerEvent.Post event) {
        if (PUSHED.remove(event.getEntity().getId())) {
            event.getPoseStack().popPose();
        }
        armsOf = -1;
    }

    private static Vec3 vec(double[] p) {
        return new Vec3(p[0], p[1], p[2]);
    }

    // ---- the held player's own client: the body moved, the camera ----

    /**
     * The drag: the held player's own body moved along the strand's way, feet first, a step up climbed; dropped free,
     * its feet go back along the way as it falls onto its back ({@link NestDrag#back}).
     */
    static void onMovementInput(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer player)) {
            return;
        }
        Held h = held(player.getId());
        if (h == null) {
            return;
        }
        long now = player.level().getGameTime();
        double t = h.t(now), arc;
        NestDrag d = h.nest.drag;
        if (h.nest.freeAt >= 0) {
            if (now < h.nest.freeAt || now > h.nest.freeAt + NestDrag.DROP_FALL + NestDrag.DROP_LIE) {
                return;
            }
            arc = d.to + NestDrag.back(now - h.nest.freeAt + 1);
        } else if (t >= d.off() && t <= d.end() + 4) {
            arc = d.arc(t + 1);
        } else {
            return;
        }
        double[] p = h.nest.way.along(arc);
        double dx = h.known.x + p[0] - player.getX(), dz = h.known.z + p[2] - player.getZ(), n = Math.hypot(dx, dz);
        double most = h.nest.freeAt >= 0 ? 0.6 : 0.35; // the drop's feet keep up with the falling head's swing
        if (n > most) {
            dx *= most / n;
            dz *= most / n;
        }
        double vy = player.getDeltaMovement().y;
        if (player.onGround() && player.horizontalCollision && h.known.y + p[1] > player.getY() + 0.55) {
            vy = 0.42; // up a step, as a jump goes
        }
        player.setDeltaMovement(dx, vy, dz);
    }

    /** The film's camera mode for the local player now (whole ticks). */
    private static int mode(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            return NONE;
        }
        if (watch != null) {
            return CINE;
        }
        long now = mc.level.getGameTime();
        Held h = held(player.getId());
        if (h != null) {
            NestDrag d = h.nest.drag;
            long t = (long) h.t(now), hung = d.hang() - OUT_EARLY + CAM_OUT;
            if (h.nest.freeAt >= 0 && now >= h.nest.freeAt) {
                // Dropped: the hand sinks first if it showed, then the eyes go down with the body and up again.
                long u = now - h.nest.freeAt, sink = h.nest.freeAt - h.nest.holdAt >= hung ? HAND : 0;
                return u < sink ? HANG : u < NestDrag.DROP ? CINE : NONE;
            }
            return t < HAND ? NONE : t < hung ? CINE : HANG;
        }
        return released(player.getId(), now) != null ? CINE : NONE;
    }

    /** Each tick: the view type the film needs (a detached view moved by the film, or the first person hung). */
    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        attackDown = mc.options.keyAttack.isDown();
        if (mc.level != null && !WorldLairClient.KNOWN.isEmpty()) {
            spin(mc.level);
        }
        if (turn != null && mc.player != null) { // probe nestgrab-aim-k: the player's own look turned there smoothly
            double k = 1.0 / turnLeft--;
            mc.player.setYRot((float) (mc.player.getYRot() + Mth.wrapDegrees(turn[0] - mc.player.getYRot()) * k));
            mc.player.setXRot((float) (mc.player.getXRot() + (turn[1] - mc.player.getXRot()) * k));
            if (turnLeft <= 0) {
                turn = null;
            }
        }
        int m = mode(mc);
        if (m == mode) {
            return;
        }
        if (mode == NONE) {
            before = mc.options.getCameraType();
        }
        if (mode == CINE && mc.level != null) {
            eyesAgain = mc.level.getGameTime();
        }
        mode = m;
        mc.options.setCameraType(m == CINE ? CameraType.THIRD_PERSON_BACK : m == HANG ? CameraType.FIRST_PERSON
                : before == null ? CameraType.FIRST_PERSON : before);
        if (m == NONE) {
            before = null;
        }
    }

    /**
     * The hand held in the view sinks out before the film's camera leaves the eyes and rises back in once it is back:
     * nothing pops. The pose is shared by both hands' drawing, so it is moved once a frame.
     */
    static void onRenderHand(net.neoforged.neoforge.client.event.RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        boolean main = event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND;
        if (!main && mainDipped) {
            mainDipped = false;
            return;
        }
        mainDipped = false;
        if (mc.player == null || mc.level == null) {
            return;
        }
        double now = mc.level.getGameTime() + event.getPartialTick(), dip = 1 - smooth((now - eyesAgain) / HAND);
        Held h = WorldLairClient.KNOWN.isEmpty() ? null : held(mc.player.getId());
        if (h != null) {
            double t = h.t(now);
            dip = Math.max(dip, h.nest.freeAt >= 0 && now >= h.nest.freeAt ? smooth((now - h.nest.freeAt) / HAND)
                    : t < HAND ? smooth(t / HAND) : 0);
        }
        if (dip > 0) {
            event.getPoseStack().translate(0, -0.75 * dip, 0);
            mainDipped = main;
        }
    }

    /**
     * The share of the film's camera aside of the body (the rest at the eyes) {@code now}: out after the hand, halfway
     * while the legs are coiled, back after the lift; out and back again as the body drops free and stands up.
     */
    private static double side(Held h, double now) {
        double t = h.t(now);
        NestDrag d = h.nest.drag;
        double w = (0.5 * smooth((t - HAND) / CLOSE) + 0.5 * smooth((t - NestDrag.COIL) / CAM_IN))
                * (1 - smooth((t - d.hang() + OUT_EARLY) / CAM_OUT));
        if (h.nest.freeAt >= 0 && now >= h.nest.freeAt) {
            double u = now - h.nest.freeAt;
            w = Math.max(w, smooth((u - HAND) / DROP_OUT) * (1 - smooth((u - HAND - DROP_OUT) / (NestDrag.DROP - HAND - DROP_OUT))));
        }
        return w;
    }

    /**
     * The share of the film camera's look turned from the player's own: at the grab, down at the legs once it is out of
     * the head ({@link #HIDE}); else as far as it is out.
     */
    private static double looks(Held h, double now, double w) {
        double t = h.t(now);
        return h.nest.freeAt < 0 && t < NestDrag.COIL + CAM_IN ? smooth((t - HAND - CLOSE / 2.0) / CLOSE) : w * w;
    }

    /**
     * From where in the open (over the feet's place on the floor, where the way lies) the camera goes out to its full
     * spot at angle {@code th} of its arch (low ones over {@code floor}), and what it looks at on {@code body}.
     */
    private static Vec3[] spot(Pose body, double floor, double th) {
        double[] mid = body.at(0, 0.9, 0);
        double fy = Math.toRadians(body.yaw), fx = -Math.sin(fy), fz = Math.cos(fy), c = Math.cos(th);
        Vec3 target = new Vec3(mid[0] + fx * 0.2, Math.max(mid[1], body.y + 0.25), mid[2] + fz * 0.2);
        return new Vec3[]{new Vec3(body.x, floor + 0.5, body.z), new Vec3(target.x - fz * SIDE * c + fx * 0.3,
                Mth.lerp(Math.sin(th), floor + SIDE_UP, target.y + RISE), target.z + fx * SIDE * c + fz * 0.3), target};
    }

    /** How far out toward {@code at[1]} from {@code at[0]} the camera may stand before a block (a share of the way). */
    private static double room(Minecraft mc, Vec3[] at) {
        HitResult hit = mc.level.clip(new ClipContext(at[0], at[1], ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.MISS ? 1
                : Math.max(0, (hit.getLocation().distanceTo(at[0]) - 0.3) / Math.max(1e-3, at[0].distanceTo(at[1])));
    }

    /**
     * Once a film, ahead of it, along the drag's way and the body's poses: the room at each angle of the camera's arch
     * each tick; the angles kept (low aside rather than over the body, swinging at most one step a tick, where there is
     * room) and smoothed; how far out it may stand, met at most {@link #REACH_RATE} a tick early and left as slowly.
     */
    private static void prepare(Minecraft mc, Held h, double own) {
        if (sideFor == h.nest.holdAt) {
            return;
        }
        sideFor = h.nest.holdAt;
        NestDrag d = h.nest.drag;
        int n = d.hang() + CAM_OUT + 1;
        Pose[] poses = new Pose[n];
        double[] floors = new double[n];
        double[][] cost = new double[n][ANGLES];
        int[][] from = new int[n][ANGLES];
        for (int i = 0; i < n; i++) {
            double[] p = h.nest.way.along(d.arc(Math.min(i, d.end())));
            floors[i] = h.known.y + p[1];
            poses[i] = pose(h.known, h.nest, h.known.x + p[0], floors[i], h.known.z + p[2], own, 0, h.nest.holdAt + i, false);
            for (int k = 0; k < ANGLES; k++) {
                double th = Math.PI * k / (ANGLES - 1), local = 10 * (1 - room(mc, spot(poses[i], floors[i], th))) + 0.6 * Math.sin(th);
                double best = Double.MAX_VALUE;
                for (int j = Math.max(0, k - 1); i > 0 && j <= Math.min(ANGLES - 1, k + 1); j++) {
                    if (cost[i - 1][j] + 0.3 * Math.abs(j - k) < best) {
                        best = cost[i - 1][j] + 0.3 * Math.abs(j - k);
                        from[i][k] = j;
                    }
                }
                cost[i][k] = (i > 0 ? best : 0) + local;
            }
        }
        int[] path = new int[n];
        for (int k = 1; k < ANGLES; k++) {
            path[n - 1] = cost[n - 1][k] < cost[n - 1][path[n - 1]] ? k : path[n - 1];
        }
        for (int i = n - 1; i > 0; i--) {
            path[i - 1] = from[i][path[i]];
        }
        arch = new double[n];
        double[] room = new double[n];
        for (int i = 0; i < n; i++) {
            double sum = 0;
            for (int j = i - 6; j <= i + 6; j++) {
                sum += Math.PI * path[Mth.clamp(j, 0, n - 1)] / (ANGLES - 1);
            }
            arch[i] = sum / 13;
            room[i] = room(mc, spot(poses[i], floors[i], arch[i]));
        }
        reach = new double[n];
        for (int i = 0; i < n; i++) {
            double r = 1;
            for (int j = 0; j < n; j++) {
                r = Math.min(r, room[j] + Math.abs(i - j) * REACH_RATE);
            }
            reach[i] = r;
        }
        StringBuilder seen = new StringBuilder();
        for (int i = 0; i < n; i += 4) {
            seen.append(String.format(java.util.Locale.ROOT, " %.0f:%.2f", Math.toDegrees(arch[i]), reach[i]));
        }
        Tremor.LOGGER.info("Lair nests: the film's camera, every 4 ticks its angle over the body:reach{}", seen);
    }

    /**
     * The film's camera this frame: between the player's own eyes (looking where they look) and a low one aside of the
     * body, on an arch, looking at its legs while they are coiled and at its middle after, by {@link #side}; or
     * {@code watch}'s, still, looking at the body.
     */
    static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        camAt = null;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (mode == NONE || player == null || mc.level == null || event.getCamera().getEntity() != player) {
            return;
        }
        float pt = (float) event.getPartialTick();
        double now = mc.level.getGameTime() + pt;
        Pose body = pose(player, now, pt, false);
        // Hung head down, their own view turns upside down with the body (the hand and the HUD as they are; the mouse
        // as always, so against the screen it goes the other way), unless they turned it off.
        boolean roll = body != null && tremor.config.TremorConfig.CLIENT.hangUpsideDown.get();
        if (mode == HANG) {
            if (roll && mc.options.getCameraType().isFirstPerson()) {
                event.setRoll((float) NestDrag.roll(body.tilt, 1));
            }
            return;
        }
        double eyes = 0;
        double[] look;
        if (watch != null) {
            double[] at = body != null ? body.at(0, 0.9, 0) : new double[]{player.getX(), player.getEyeY(), player.getZ()};
            camAt = new Vec3(watch[0], watch[1], watch[2]);
            look = angles(camAt, at);
        } else {
            if (body == null) {
                return;
            }
            Held h = held(player.getId());
            Release r = h == null ? released(player.getId(), now) : null;
            double w = h != null ? side(h, now) : r != null ? r.side * (1 - smooth((now - r.at) / RELEASE)) : 0;
            eyes = 1 - w;
            Vec3 eye = player.getEyePosition(pt);
            double yaw = player.getViewYRot(pt), pitch = player.getViewXRot(pt);
            if (w > 0) {
                double t = h != null ? h.t(now) : 0;
                if (h != null) {
                    prepare(mc, h, Mth.rotLerp(pt, player.yBodyRotO, player.yBodyRot));
                }
                double floor = Mth.lerp(pt, player.yo, player.getY());
                int i = (int) Math.floor(t);
                if (h != null && arch.length > 0) {
                    lastArch = Mth.lerp(t - i, arch[Mth.clamp(i, 0, arch.length - 1)], arch[Mth.clamp(i + 1, 0, arch.length - 1)]);
                }
                Vec3[] at = spot(body, floor, lastArch);
                Vec3 target = at[2];
                if (h != null && t < NestDrag.COIL + NestDrag.FALL) { // the legs while they are coiled, then the middle
                    double[] legs = body.at(0, 0.35, 0);
                    target = new Vec3(legs[0], legs[1], legs[2]).lerp(target, smooth((t - NestDrag.COIL) / NestDrag.FALL));
                }
                double room = h == null || reach.length == 0 ? 1
                        : Mth.lerp(t - i, reach[Mth.clamp(i, 0, reach.length - 1)], reach[Mth.clamp(i + 1, 0, reach.length - 1)]);
                Vec3 side = at[0].add(at[1].subtract(at[0]).scale(room));
                HitResult hit = mc.level.clip(new ClipContext(at[0], side, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
                if (hit.getType() != HitResult.Type.MISS) { // the world is not as it was foreseen
                    side = hit.getLocation().add(at[0].subtract(side).normalize().scale(0.25));
                }
                double[] a = angles(side, new double[]{target.x, target.y, target.z});
                eye = eye.add(side.subtract(eye).scale(w)).add(0, ARCH * Math.sin(Math.PI * w), 0);
                a = angles(eye, new double[]{target.x, target.y, target.z}); // from where it is on its way out
                double wl = h != null ? looks(h, now, w) : w;
                yaw += Mth.wrapDegrees(a[0] - yaw) * wl;
                pitch += (a[1] - pitch) * wl;
            }
            camAt = eye;
            look = new double[]{yaw, pitch};
        }
        event.setYaw((float) look[0]);
        event.setPitch((float) look[1]);
        event.setRoll(roll ? (float) NestDrag.roll(body.tilt, eyes) : 0); // as far as the camera is in the eyes
    }

    /** The yaw and pitch from {@code from} toward {@code to}. */
    private static double[] angles(Vec3 from, double[] to) {
        double dx = to[0] - from.x, dy = to[1] - from.y, dz = to[2] - from.z;
        return new double[]{Math.toDegrees(Math.atan2(-dx, dz)), -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)))};
    }

    /** The detached view put where the film's camera stands, backed off from it by nothing. */
    static void onCameraDistance(CalculateDetachedCameraDistanceEvent event) {
        if (camAt == null || mode != CINE) {
            return;
        }
        if (!reflected) {
            reflected = true;
            try {
                setPosition = Camera.class.getDeclaredMethod("setPosition", Vec3.class);
                setPosition.setAccessible(true);
            } catch (ReflectiveOperationException | RuntimeException e) {
                Tremor.LOGGER.warn("Lair nests: cannot move the camera ({}); the film is seen from behind", e.toString());
            }
        }
        if (setPosition == null) {
            return;
        }
        try {
            setPosition.invoke(event.getCamera(), camAt);
            event.setDistance(0);
        } catch (ReflectiveOperationException | RuntimeException e) {
            setPosition = null;
        }
    }

    /** Hung, first person: the player's own bound legs drawn over their eyes (the game draws no body of its own there). */
    static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || mode != HANG || mc.player == null
                || !mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        LocalPlayer p = mc.player;
        Vec3 cam = event.getCamera().getPosition();
        var dispatcher = mc.getEntityRenderDispatcher();
        var buffers = mc.renderBuffers().bufferSource();
        dispatcher.render(p, Mth.lerp(pt, p.xo, p.getX()) - cam.x, Mth.lerp(pt, p.yo, p.getY()) - cam.y,
                Mth.lerp(pt, p.zo, p.getZ()) - cam.z, Mth.lerp(pt, p.yRotO, p.getYRot()), pt, event.getPoseStack(), buffers,
                dispatcher.getPackedLightCoords(p, pt));
        buffers.endBatch();
    }

    // ---- strikes ----

    /** A tentacle the crosshair rests on, within a block's reach and before what the game found: its nest, which, how far. */
    private record Aim(WorldLairClient.Known known, LairNests.Nest nest, int tentacle, double distance) {
    }

    private static Aim aim(Minecraft mc) {
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 eye = camera.getPosition(), look = new Vec3(camera.getLookVector());
        if (watch != null) { // the film's still camera: the player strikes from their own eyes
            eye = mc.player.getEyePosition();
            look = mc.player.getViewVector(1);
        }
        double reach = mc.player.blockInteractionRange(), now = mc.level.getGameTime();
        Aim best = null;
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            LairNests.Nest[] nests = LairNests.cached(known);
            if (nests == null || known.level != mc.level) {
                continue;
            }
            for (LairNests.Nest nest : nests) {
                if (nest == null || nest.phase != MainNest.HOLD || nest.freeAt >= 0 || nest.drag == null
                        || now - nest.holdAt < nest.drag.hang()) {
                    continue;
                }
                Entity e = mc.level.getEntity(nest.held);
                if (e == null) {
                    continue;
                }
                Pose body = pose(known, nest, e, now, 1, true);
                for (int k = 0; k < NestDrag.TENTACLES; k++) {
                    if (NestDrag.hits(nest.hits, k) >= NestDrag.THROUGH) {
                        continue;
                    }
                    for (double[] l : tentacle(known, nest, body, k, now)) {
                        double t = along(eye, look, l[0], l[1], l[2], Math.max(0.28, l[3] * 1.6));
                        if (t >= 0 && t <= reach && (best == null || t < best.distance)) {
                            best = new Aim(known, nest, k, t);
                        }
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
        return t >= 0 ? t : -b + Math.sqrt(disc);
    }

    /**
     * A stroke with the crosshair on a tentacle that hangs someone, before what the game found there: nothing behind it
     * is hit or mined; a new stroke is told to the server ({@code tremor.lair.MainNests#strike}), the arm swinging.
     */
    static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isAttack() || mc.player == null || mc.level == null || WorldLairClient.KNOWN.isEmpty()) {
            return;
        }
        Aim aim = aim(mc);
        HitResult hit = mc.hitResult;
        if (aim == null || hit != null && hit.getType() != HitResult.Type.MISS
                && hit.getLocation().distanceTo(mc.player.getEyePosition()) < aim.distance) {
            return;
        }
        event.setCanceled(true);
        int tick = mc.player.tickCount;
        boolean fresh = !attackDown && strokeTick != tick;
        event.setSwingHand(fresh);
        if (fresh && mc.getConnection() != null) {
            strokeTick = tick;
            int id = WorldLairClient.KNOWN.entrySet().stream().filter(en -> en.getValue() == aim.known).mapToInt(Map.Entry::getKey)
                    .findFirst().orElse(0);
            mc.getConnection().send(new tremor.network.TremorNestStrikePayload(id, aim.nest.cave, aim.tentacle));
        }
    }

    // ---- drawing ----

    /** The coil's lumps in the body's frame, from where it comes round the legs to its tip: its own by {@code seed}. */
    private static List<double[]> coil(long seed) {
        return COILS.computeIfAbsent(seed, s -> {
            Random random = new Random(s * 7 + 2);
            int dir = random.nextBoolean() ? 1 : -1;
            double start = Math.PI / 2 + dir * 0.7; // it comes in from ahead (the nest's side), aslant
            int round = (int) (90 * TURNS);
            List<double[]> out = new ArrayList<>();
            double walked = 0, next = 0;
            double[] last = null;
            for (int i = 0; i < round; i++) {
                double u = i / (double) (round - 1), size = MOST + (TIP - MOST) * u;
                double[] p = coilPoint(start + dir * 2 * Math.PI * TURNS * u, u, size);
                if (last != null) {
                    walked += Math.sqrt(sq(p[0] - last[0]) + sq(p[1] - last[1]) + sq(p[2] - last[2]));
                }
                last = p;
                if (walked < next) {
                    continue;
                }
                double s2 = size * (0.88 + 0.24 * random.nextDouble());
                next = walked + GAP * s2;
                out.add(new double[]{p[0], p[1], p[2], s2, random.nextFloat() * 6.283, (random.nextFloat() - 0.5) * 0.7,
                        random.nextFloat() * 6.283, random.nextDouble() < 0.25 ? 1 : 0});
            }
            return out;
        });
    }

    /**
     * A point of the coil round both legs held together (half a block across, a quarter deep) at angle {@code a} round
     * them, {@code u} of the way up it, of a lump {@code s} across: the body's frame (x across, y up, z back).
     */
    private static double[] coilPoint(double a, double u, double s) {
        double ex = 0.25 + 0.3 * s, ez = 0.125 + 0.3 * s;
        double low = 0.45 * MOST + 0.02, y = low + (TOP - low) * u;
        return new double[]{ex * Math.cos(a), y, -ez * Math.sin(a)};
    }

    /** How far out along its way the strand lies flat on the floor while it holds someone: up to where it lifts off. */
    static double flatTip(LairNests.Nest nest, double now) {
        double t = now - nest.holdAt;
        NestDrag d = nest.drag;
        if (t < d.end()) {
            return Math.max(0, d.arc(t) - LAND + 0.12);
        }
        return Math.max(0, d.to - LAND + 0.12) * (1 - smooth((t - d.end()) / NestDrag.GROW));
    }

    /**
     * The tentacles' lumps for tentacle {@code k} of {@code nest} with the body hung as {@code body}: {x, y, z, size,
     * yaw, tilt, spin, dark, along}, from the clump's top up and over to the coil at the feet, swaying a little.
     */
    private static List<double[]> tentacle(WorldLairClient.Known known, LairNests.Nest nest, Pose body, int k, double now) {
        double mx = known.x + nest.at[0] + 0.5, my = known.y + nest.at[1], mz = known.z + nest.at[2] + 0.5;
        double hx = body.x - mx, hz = body.z - mz, hn = Math.max(1e-3, Math.hypot(hx, hz));
        hx /= hn;
        hz /= hn;
        double a = Math.atan2(hz, hx) + (k - 1) * 0.75, ox = Math.cos(a), oz = Math.sin(a);
        double[] p0 = {mx + ox * ROOT_OUT, my + ROOT_UP, mz + oz * ROOT_OUT}, p3 = foot(nest, body, k);
        double[] p1 = {p0[0] + ox * 0.2, p0[1] + 1.2, p0[2] + oz * 0.2}, p2 = {p3[0] - hx * 0.25, p3[1] + 0.45, p3[2] - hz * 0.25};
        Random random = new Random(nest.seed * 31 + k);
        double t = now - nest.holdAt;
        List<double[]> out = new ArrayList<>(TENTACLE_LUMPS);
        for (int i = 0; i < TENTACLE_LUMPS; i++) {
            double u = i / (double) (TENTACLE_LUMPS - 1), v = 1 - u;
            double[] p = new double[3];
            for (int j = 0; j < 3; j++) {
                p[j] = v * v * v * p0[j] + 3 * v * v * u * p1[j] + 3 * v * u * u * p2[j] + u * u * u * p3[j];
            }
            double wave = 0.05 * Math.sin(Math.PI * u) * Math.sin(2 * Math.PI * (t / 37 + u * 1.3 + k));
            p[0] += -oz * wave;
            p[2] += ox * wave;
            p[1] += 0.5 * wave;
            double size = (ROOT_SIZE + (TIP_SIZE - ROOT_SIZE) * u) * (0.88 + 0.24 * random.nextDouble());
            out.add(new double[]{p[0], p[1], p[2], size, random.nextFloat() * 6.283, (random.nextFloat() - 0.5) * 0.7,
                    random.nextFloat() * 6.283, random.nextDouble() < 0.25 ? 1 : 0, u});
        }
        return out;
    }

    /** Where tentacle {@code k} of {@code nest} holds the legs of a body posed {@code body}: low on the coil. */
    private static double[] foot(LairNests.Nest nest, Pose body, int k) {
        List<double[]> coil = coil(nest.seed);
        double[] c = coil.get(Math.min(coil.size() - 1, 2 + k * coil.size() / 5));
        return body.at(c[0], c[1] * 0.5, c[2]);
    }

    /**
     * The coil round the legs of whoever {@code nest} holds (or let go of a moment ago), the strand's lifted end coming
     * up to it off the floor, and the tentacles from the clump to the feet: lumps of flesh, each grown in as the front
     * of its growth passes; one struck through comes apart at the cut into two limp pieces ({@link Rope}). Quads.
     */
    static int draw(VertexConsumer out, PoseStack pose, ClientLevel level, WorldLairClient.Known known, LairNests.Nest nest,
                    Vec3 cam, double now) {
        int fallen = ROPES.isEmpty() ? 0 : ropes(out, pose, level, nest, cam, now);
        float pt = (float) (now - Math.floor(now));
        Release release = null;
        Entity e;
        if (nest.phase == MainNest.HOLD && nest.drag != null && nest.way != null) {
            e = level.getEntity(nest.held);
        } else {
            e = null;
            for (Release r : RELEASED.values()) {
                if (r.nest == nest && now - r.at <= RELEASE) {
                    release = r;
                    e = level.getEntity(r.entity);
                }
            }
        }
        if (e == null || e instanceof LivingEntity l && l.isDeadOrDying() || nest.drag == null || nest.way == null) {
            return fallen;
        }
        Pose body = release != null ? pose(e, now, pt, true) : pose(known, nest, e, now, pt, true);
        if (body == null) {
            return fallen;
        }
        double t = now - nest.holdAt, gone = release == null ? 1 : 1 - smooth((now - release.at) / RELEASE);
        NestDrag d = nest.drag;
        List<double[]> coil = coil(nest.seed);
        // The lifted end: from the floor where it lifts off up to the coil's first lump, while the strand lies out.
        List<double[]> come = new ArrayList<>();
        double comeGone = t < d.end() ? 1 : 1 - smooth((t - d.end()) / NestDrag.GROW);
        if (comeGone > 0) {
            double[] a = nest.way.along(Math.max(0, d.arc(Math.min(t, d.end())) - LAND));
            double ax = known.x + a[0], ay = known.y + a[1], az = known.z + a[2];
            double[] c0 = body.at(coil.get(0)[0], coil.get(0)[1], coil.get(0)[2]);
            Random random = new Random(nest.seed * 13 + 5);
            double wander = random.nextDouble() * 6.3, len = Math.sqrt(sq(c0[0] - ax) + sq(c0[1] - ay) + sq(c0[2] - az));
            int n = Math.max(4, (int) Math.ceil(len / (GAP * MOST)));
            double ux = (c0[0] - ax) / Math.max(1e-6, len), uz = (c0[2] - az) / Math.max(1e-6, len);
            for (int i = 0; i < n; i++) {
                double v = i / (double) n, s = FIRST + (MOST - FIRST) * smooth(v);
                double side = 0.08 * Math.sin(Math.PI * v) * Math.sin(wander + 5 * v); // ragged, never straight
                double x = ax + (c0[0] - ax) * v - uz * side, z = az + (c0[2] - az) * v + ux * side;
                double y = ay + (c0[1] - ay) * v + s * (-0.22 * (1 - v)) + 0.1 * Math.sin(Math.PI * v); // sunk at first, lifting
                come.add(new double[]{x, y, z, s * (0.88 + 0.24 * random.nextDouble()), random.nextFloat() * 6.283,
                        (random.nextFloat() - 0.5) * 0.7, random.nextFloat() * 6.283, random.nextDouble() < 0.25 ? 1 : 0});
            }
        }
        // Growing in at the grab, the lifted end first and then turn by turn up the legs; withering from the tip once free.
        int all = come.size() + coil.size();
        double front = Math.min(t, NestDrag.COIL) / NestDrag.COIL * (all + GROW_OVER);
        BlockState flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState(), dark = TremorBlocks.LAIR_GRIP.get().defaultBlockState();
        var blocks = Minecraft.getInstance().getBlockRenderer();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        int quads = 0;
        for (int i = 0; i < all; i++) {
            double grown = smooth((front - i) / GROW_OVER) * (i < come.size() ? comeGone : 1) * gone;
            if (nest.freeAt >= 0 && i >= come.size()) {
                double dies = nest.freeAt + (all - 1 - i) / (double) all * 8;
                grown *= 1 - smooth((now - dies) / 4);
            }
            if (grown <= 0.01) {
                continue;
            }
            double[] l = i < come.size() ? come.get(i) : world(body, coil.get(i - come.size()));
            quads += lump(out, pose, level, cell, blocks, l, l[3] * grown, l[7] > 0 ? dark : flesh, cam);
        }
        // The tentacles, once at the nest: grown from the clump up to the feet, a gash where struck; once through, torn
        // into two pieces as they are drawn this frame, which fall from then on.
        if (t >= d.end()) {
            double up = smooth((t - d.end()) / NestDrag.GROW) * (TENTACLE_LUMPS + GROW_OVER);
            for (int k = 0; k < NestDrag.TENTACLES; k++) {
                int hits = NestDrag.hits(nest.hits, k);
                double struck = nest.hitSeen[k];
                double jolt = struck < 0 ? 0 : 0.08 * Math.max(0, 1 - (now - struck) / 6);
                boolean cut = nest.cutSeen[k] >= 0;
                if (cut && torn(nest, k)) {
                    continue;
                }
                List<double[]> lumps = tentacle(known, nest, body, k, now), apart = cut ? new ArrayList<>() : null;
                for (int i = 0; i < lumps.size(); i++) {
                    double[] l = lumps.get(i);
                    double u = l[8], gash = Math.exp(-sq((u - 0.5) / 0.08));
                    double grown = smooth((up - i) / GROW_OVER) * gone * (1 - 0.45 * gash * hits / NestDrag.THROUGH);
                    if (grown <= 0.01) {
                        continue;
                    }
                    l[0] += jolt * gash * Math.sin(now * 2.1 + k);
                    l[1] += jolt * gash * 0.5;
                    boolean darker = l[7] > 0 || gash * hits > NestDrag.THROUGH * 0.3;
                    if (cut) {
                        apart.add(new double[]{l[0], l[1], l[2], l[3] * grown, l[4], l[5], l[6], darker ? 1 : 0, u});
                    } else {
                        quads += lump(out, pose, level, cell, blocks, l, l[3] * grown, darker ? dark : flesh, cam);
                    }
                }
                if (cut) {
                    for (Rope r : tear(known, nest, k, e.getId(), apart, now)) {
                        quads += r.draw(out, pose, level, cell, blocks, cam, now, r.legs ? foot(nest, body, k) : null);
                    }
                }
            }
        }
        return quads + fallen;
    }

    private static double[] world(Pose body, double[] l) {
        double[] p = body.at(l[0], l[1], l[2]);
        return new double[]{p[0], p[1], p[2], l[3], l[4], l[5], l[6], l[7]};
    }

    private static int lump(VertexConsumer out, PoseStack pose, ClientLevel level, BlockPos.MutableBlockPos cell,
                            net.minecraft.client.renderer.block.BlockRenderDispatcher blocks, double[] l, double size,
                            BlockState state, Vec3 cam) {
        return lump(out, pose, level, cell, blocks, l, size, state, cam, null, 0);
    }

    /** The same turned first by {@code turn} (null: not), {@code dry} of the way dried to a dead colour. */
    private static int lump(VertexConsumer out, PoseStack pose, ClientLevel level, BlockPos.MutableBlockPos cell,
                            net.minecraft.client.renderer.block.BlockRenderDispatcher blocks, double[] l, double size,
                            BlockState state, Vec3 cam, Quaternionf turn, float dry) {
        int light = LevelRenderer.getLightColor(level, cell.set(l[0], l[1] + 0.05, l[2]));
        pose.pushPose();
        pose.translate(l[0] - cam.x, l[1] - cam.y, l[2] - cam.z);
        if (turn != null) {
            pose.mulPose(turn);
        }
        pose.mulPose(Axis.YP.rotation((float) l[4]));
        pose.mulPose(Axis.XP.rotation((float) l[5]));
        pose.mulPose(Axis.YP.rotation((float) l[6]));
        pose.scale((float) size, (float) size, (float) size);
        pose.translate(-0.5, -0.5, -0.5);
        LairVeins.cube(out, pose.last(), blocks.getBlockModel(state), state, light, 1 - (1 - DEAD[0]) * dry,
                1 - (1 - DEAD[1]) * dry, 1 - (1 - DEAD[2]) * dry);
        pose.popPose();
        return 6;
    }

    // ---- a tentacle struck through: its two pieces, limp ----

    /**
     * A piece of a tentacle struck through, gone limp under its weight as a rope of its lumps, each keeping its cube
     * shape and turned as the rope turns: from its root on the nest's clump (held there) to the cut, or from the cut to
     * the legs (held by them while they hang, falling when they drop). It swings, falls and settles on the floor (kept off
     * the clump, the hung body and the blocks), dries there and dies away from the cut as a struck tentacle did. Stepped a tick at a time from the
     * same start on every client.
     */
    private static final class Rope {
        final LairNests.Nest nest;
        final WorldLairClient.Known known;
        final long holdAt;
        final int k, entity, n;
        final boolean legs;
        /** Its lumps now, a step before (their speed), a tick before (drawn between the two); their size, place along. */
        final double[] x, y, z, px, py, pz, ox, oy, oz, size, u;
        /** How far apart each lump and the next were when cut; each lump's own turn and look, as drawn then. */
        final double[] rest;
        final float[] yaw, tilt, spin;
        final boolean[] dark;
        /** Each lump's way along the rope when cut: its cube turns as the rope turns from it. The root's place, held. */
        final Vector3f[] along;
        final double[] root;
        /** The tick it is stepped to; whether the legs let go of it; when it lay down to dry (-1: not yet). */
        long tick;
        boolean loose;
        double dryAt = -1;

        Rope(WorldLairClient.Known known, LairNests.Nest nest, int k, int entity, boolean legs, List<double[]> lumps, double now) {
            this.known = known;
            this.nest = nest;
            this.k = k;
            this.entity = entity;
            this.legs = legs;
            holdAt = nest.holdAt;
            n = lumps.size();
            x = new double[n];
            y = new double[n];
            z = new double[n];
            size = new double[n];
            u = new double[n];
            yaw = new float[n];
            tilt = new float[n];
            spin = new float[n];
            dark = new boolean[n];
            for (int i = 0; i < n; i++) {
                double[] l = lumps.get(i);
                x[i] = l[0];
                y[i] = l[1];
                z[i] = l[2];
                size[i] = l[3];
                yaw[i] = (float) l[4];
                tilt[i] = (float) l[5];
                spin[i] = (float) l[6];
                dark[i] = l[7] > 0;
                u[i] = l[8];
            }
            px = x.clone();
            py = y.clone();
            pz = z.clone();
            ox = x.clone();
            oy = y.clone();
            oz = z.clone();
            rest = new double[Math.max(0, n - 1)];
            for (int i = 0; i + 1 < n; i++) {
                rest[i] = Math.sqrt(sq(x[i + 1] - x[i]) + sq(y[i + 1] - y[i]) + sq(z[i + 1] - z[i]));
            }
            along = new Vector3f[n];
            for (int i = 0; i < n; i++) {
                along[i] = way(i, x, y, z);
            }
            root = new double[]{x[0], y[0], z[0]};
            tick = (long) Math.floor(now);
            if (!legs) {
                dryAt = tick + SETTLE;
            }
        }

        /** The way along the rope at lump {@code i} of the lumps at {@code ax, ay, az}: from the one before to the one after. */
        Vector3f way(int i, double[] ax, double[] ay, double[] az) {
            int a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
            Vector3f v = new Vector3f((float) (ax[b] - ax[a]), (float) (ay[b] - ay[a]), (float) (az[b] - az[a]));
            return v.lengthSquared() < 1e-10F ? new Vector3f(0, 1, 0) : v.normalize();
        }

        /**
         * One tick: each lump on as it went, falling; held to its neighbours as far apart as they were; its held end at
         * the root or in the legs of {@code body} (null: they let go); off the clump, the hung body and the blocks.
         */
        void step(ClientLevel level, Pose body, BlockPos.MutableBlockPos cell) {
            int fixed = legs ? n - 1 : 0;
            double[] hold = !legs ? root : body == null ? null : foot(nest, body, k);
            double[] feet = body == null ? null : body.at(0, 0, 0), hands = body == null ? null : body.at(0, BODY_LONG, 0);
            for (int i = 0; i < n; i++) {
                ox[i] = x[i];
                oy[i] = y[i];
                oz[i] = z[i];
                if (hold != null && i == fixed) {
                    continue;
                }
                double vx = (x[i] - px[i]) * KEEP, vy = (y[i] - py[i]) * KEEP, vz = (z[i] - pz[i]) * KEEP;
                px[i] = x[i];
                py[i] = y[i];
                pz[i] = z[i];
                x[i] += vx;
                y[i] += vy - WEIGHT;
                z[i] += vz;
            }
            if (hold != null) {
                x[fixed] = px[fixed] = hold[0];
                y[fixed] = py[fixed] = hold[1];
                z[fixed] = pz[fixed] = hold[2];
            }
            for (int pass = 0; pass < PASSES; pass++) {
                for (int i = 0; i + 1 < n; i++) {
                    double dx = x[i + 1] - x[i], dy = y[i + 1] - y[i], dz = z[i + 1] - z[i];
                    double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (d < 1e-6) {
                        continue;
                    }
                    boolean a = hold != null && i == fixed, b = hold != null && i + 1 == fixed;
                    double off = (d - rest[i]) / d, wa = a ? 0 : b ? 1 : 0.5, wb = b ? 0 : a ? 1 : 0.5;
                    x[i] += dx * off * wa;
                    y[i] += dy * off * wa;
                    z[i] += dz * off * wa;
                    x[i + 1] -= dx * off * wb;
                    y[i + 1] -= dy * off * wb;
                    z[i + 1] -= dz * off * wb;
                }
            }
            for (int i = 0; i < n; i++) {
                if (hold == null || i != fixed) {
                    collide(level, i, cell, feet, hands);
                }
            }
        }

        /**
         * Lump {@code i} out of what it came into: off the clump's dome and the hung body from {@code feet} to
         * {@code hands} (null: none), keeping only its motion along them, rubbed; off a wall either way; onto a floor.
         */
        void collide(ClientLevel level, int i, BlockPos.MutableBlockPos cell, double[] feet, double[] hands) {
            double h = size[i] * HALF;
            double cx = known.x + nest.at[0] + 0.5, cy = known.y + nest.at[1], cz = known.z + nest.at[2] + 0.5;
            double dx = x[i] - cx, dy = Math.max(0, y[i] - cy), dz = z[i] - cz, wide = DOME_WIDE + h, high = DOME_HIGH + h;
            double q = (dx * dx + dz * dz) / (wide * wide) + dy * dy / (high * high);
            if (q < 1 && q > 1e-8) {
                double s = 1 / Math.sqrt(q);
                off(i, cx + dx * s - x[i], cy + dy * s - y[i], cz + dz * s - z[i],
                        dx / (wide * wide), dy / (high * high), dz / (wide * wide));
            }
            if (feet != null) {
                double ex = hands[0] - feet[0], ey = hands[1] - feet[1], ez = hands[2] - feet[2];
                double t = Mth.clamp(((x[i] - feet[0]) * ex + (y[i] - feet[1]) * ey + (z[i] - feet[2]) * ez)
                        / (ex * ex + ey * ey + ez * ez), 0, 1);
                double ax = x[i] - feet[0] - ex * t, ay = y[i] - feet[1] - ey * t, az = z[i] - feet[2] - ez * t;
                double d = Math.sqrt(ax * ax + ay * ay + az * az), r = BODY_WIDE + h;
                if (d < r && d > 1e-6) {
                    off(i, ax * (r / d - 1), ay * (r / d - 1), az * (r / d - 1), ax, ay, az);
                }
            }
            for (int side = 0; side < 4; side++) {
                double ex = x[i] + (side == 0 ? h : side == 1 ? -h : 0), ez = z[i] + (side == 2 ? h : side == 3 ? -h : 0);
                if (level.getBlockState(cell.set(Mth.floor(ex), Mth.floor(y[i]), Mth.floor(ez))).getCollisionShape(level, cell).isEmpty()) {
                    continue;
                }
                if (side < 2) {
                    x[i] = px[i] = side == 0 ? cell.getX() - h : cell.getX() + 1 + h;
                } else {
                    z[i] = pz[i] = side == 2 ? cell.getZ() - h : cell.getZ() + 1 + h;
                }
            }
            cell.set(Mth.floor(x[i]), Mth.floor(y[i] - h), Mth.floor(z[i]));
            VoxelShape shape = level.getBlockState(cell).getCollisionShape(level, cell);
            if (!shape.isEmpty() && y[i] - h < cell.getY() + shape.max(Direction.Axis.Y)) {
                y[i] = py[i] = cell.getY() + shape.max(Direction.Axis.Y) + h;
                px[i] += (x[i] - px[i]) * RUB;
                pz[i] += (z[i] - pz[i]) * RUB;
            }
        }

        /** Lump {@code i} moved by {@code mx, my, mz} off a face looking along {@code nx, ny, nz}: its motion across the face dropped, the rest rubbed. */
        void off(int i, double mx, double my, double mz, double nx, double ny, double nz) {
            x[i] += mx;
            y[i] += my;
            z[i] += mz;
            double nn = Math.sqrt(nx * nx + ny * ny + nz * nz);
            double vx = x[i] - px[i], vy = y[i] - py[i], vz = z[i] - pz[i], vn = (vx * nx + vy * ny + vz * nz) / (nn * nn);
            px[i] = x[i] - (vx - vn * nx) * (1 - RUB);
            py[i] = y[i] - (vy - vn * ny) * (1 - RUB);
            pz[i] = z[i] - (vz - vn * nz) * (1 - RUB);
        }

        /** Its lumps drawn between the last two ticks, dried and dying as far as they are {@code now}; the held end at {@code hold}. */
        int draw(VertexConsumer out, PoseStack pose, ClientLevel level, BlockPos.MutableBlockPos cell,
                 net.minecraft.client.renderer.block.BlockRenderDispatcher blocks, Vec3 cam, double now, double[] hold) {
            double f = Mth.clamp(now - tick, 0, 1), dry = dryAt < 0 ? 0 : smooth((now - dryAt) / DRY), dies = dryAt + DRY;
            double[] ax = new double[n], ay = new double[n], az = new double[n];
            for (int i = 0; i < n; i++) {
                ax[i] = Mth.lerp(f, ox[i], x[i]);
                ay[i] = Mth.lerp(f, oy[i], y[i]);
                az[i] = Mth.lerp(f, oz[i], z[i]);
            }
            if (legs && !loose && hold != null) { // where the legs are this frame
                ax[n - 1] = hold[0];
                ay[n - 1] = hold[1];
                az[n - 1] = hold[2];
            }
            BlockState flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState(), darker = TremorBlocks.LAIR_GRIP.get().defaultBlockState();
            int quads = 0;
            for (int i = 0; i < n; i++) {
                double grown = dryAt < 0 ? 1 : 1 - smooth((now - dies - DIE_SPREAD * Math.abs(u[i] - 0.5) / 0.5) / DIE_OVER);
                double s = size[i] * grown * (1 - SHRINK * dry);
                if (s <= 0.01) {
                    continue;
                }
                quads += lump(out, pose, level, cell, blocks, new double[]{ax[i], ay[i], az[i], 0, yaw[i], tilt[i], spin[i]}, s,
                        dark[i] ? darker : flesh, cam, new Quaternionf().rotationTo(along[i], way(i, ax, ay, az)), (float) dry);
            }
            return quads;
        }

        boolean gone(double now) {
            return dryAt >= 0 && now > dryAt + DRY + DIE_SPREAD + DIE_OVER + 1;
        }
    }

    /** The pieces of tentacles struck through, every nest's, dead ones kept while their hold lasts (the tentacle stays torn). */
    private static final List<Rope> ROPES = new ArrayList<>();

    /** Whether tentacle {@code k} of what {@code nest} holds now is torn already. */
    private static boolean torn(LairNests.Nest nest, int k) {
        for (Rope r : ROPES) {
            if (r.nest == nest && r.holdAt == nest.holdAt && r.k == k) {
                return true;
            }
        }
        return false;
    }

    /** Tentacle {@code k} struck through, its lumps {@code lumps} as drawn now: torn at the cut into its two pieces. */
    private static List<Rope> tear(WorldLairClient.Known known, LairNests.Nest nest, int k, int entity, List<double[]> lumps,
                                   double now) {
        int cut = 0;
        while (cut < lumps.size() && lumps.get(cut)[8] < 0.5) {
            cut++;
        }
        List<Rope> out = new ArrayList<>(2);
        if (cut > 0) {
            out.add(new Rope(known, nest, k, entity, false, lumps.subList(0, cut), now));
        }
        if (cut < lumps.size()) {
            out.add(new Rope(known, nest, k, entity, true, lumps.subList(cut, lumps.size()), now));
        }
        ROPES.addAll(out);
        return out;
    }

    /** The body still hung that rope {@code r} came from, at client time {@code at} (position {@code pt} of a tick); null: let go. */
    private static Pose hung(ClientLevel level, Rope r, double at, float pt) {
        LairNests.Nest nest = r.nest;
        Entity e = level.getEntity(r.entity);
        if (e == null || nest.phase != MainNest.HOLD || nest.holdAt != r.holdAt || nest.drag == null || nest.way == null
                || nest.freeAt >= 0 && at >= nest.freeAt) {
            return null;
        }
        return pose(r.known, nest, e, at, pt, true);
    }

    /** {@code nest}'s pieces of tentacles struck through, stepped up to {@code now} and drawn. Quads. */
    private static int ropes(VertexConsumer out, PoseStack pose, ClientLevel level, LairNests.Nest nest, Vec3 cam, double now) {
        var blocks = Minecraft.getInstance().getBlockRenderer();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        int quads = 0;
        for (var it = ROPES.iterator(); it.hasNext(); ) {
            Rope r = it.next();
            if (r.nest != nest) {
                continue;
            }
            if (r.gone(now)) {
                if (nest.phase != MainNest.HOLD || nest.holdAt != r.holdAt) {
                    it.remove();
                }
                continue;
            }
            for (int steps = 0; r.tick < (long) Math.floor(now) && steps < 400; steps++) {
                r.tick++;
                Pose body = r.loose ? null : hung(level, r, r.tick, 1);
                if (r.legs && body == null && !r.loose) {
                    r.loose = true;
                    r.dryAt = r.tick + SETTLE;
                }
                r.step(level, body, cell);
            }
            Pose body = r.legs && !r.loose ? hung(level, r, now, (float) (now - Math.floor(now))) : null;
            quads += r.draw(out, pose, level, cell, blocks, cam, now, body == null ? null : foot(nest, body, r.k));
        }
        return quads;
    }

    private static double sq(double x) {
        return x * x;
    }

    // ---- the films' cameras (dev) ----

    /**
     * {@code probe nestgrab-cam-other}: from now on the view stands still a few blocks aside of the way between the
     * player and the nearest main nest, at a standing player's eyes, looking at the player (as another player there
     * would see them: the body drawn as others see it); {@code cam-off} back to the player's own.
     */
    public static String dev(String what) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            return "probe: no player";
        }
        if (what.equals("cam-off")) {
            watch = null;
            return "probe: the player's own view";
        }
        if (what.startsWith("aim-")) {
            int k = Integer.parseInt(what.substring(4));
            Held h = held(p.getId());
            if (h == null) {
                return "probe: not held";
            }
            double now = mc.level.getGameTime();
            double[] l = tentacle(h.known, h.nest, pose(h.known, h.nest, p, now, 1, false), k, now).get((int) (0.4 * TENTACLE_LUMPS));
            turn = angles(p.getEyePosition(), l);
            turnLeft = 6;
            return String.format(java.util.Locale.ROOT, "probe: the look turned to tentacle %d at %.1f %.1f %.1f", k, l[0], l[1], l[2]);
        }
        if (!what.equals("cam-other")) {
            throw new IllegalArgumentException("nestgrab-cam-other|cam-off");
        }
        double[] best = null;
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            LairNests.Nest[] nests = LairNests.cached(known);
            for (int c = 0; nests != null && c < nests.length; c++) {
                if (nests[c] != null) {
                    double[] m = {known.x + nests[c].at[0] + 0.5, known.y + nests[c].at[1], known.z + nests[c].at[2] + 0.5};
                    if (best == null || p.distanceToSqr(m[0], m[1], m[2]) < p.distanceToSqr(best[0], best[1], best[2])) {
                        best = m;
                    }
                }
            }
        }
        if (best == null) {
            return "probe: no main nest known";
        }
        double dx = best[0] - p.getX(), dz = best[2] - p.getZ(), n = Math.max(1e-3, Math.hypot(dx, dz));
        double k = Math.max(0, n - NestDrag.HANG_OFF) / 2 / n; // halfway between where they stand and where they will hang
        Vec3 mid = new Vec3(p.getX() + dx * k, p.getEyeY(), p.getZ() + dz * k);
        Vec3 pick = null;
        for (double sign : new double[]{1, -1}) {
            for (double far = 3; far >= 2 && pick == null; far -= 0.5) {
                Vec3 at = mid.add(-dz / n * far * sign, 0, dx / n * far * sign);
                if (mc.level.clip(new ClipContext(mid, at, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, p)).getType()
                        == HitResult.Type.MISS) {
                    pick = at;
                }
            }
        }
        if (pick == null) {
            pick = mid.add(-dz / n * 2, 0, dx / n * 2);
        }
        watch = new double[]{pick.x, pick.y, pick.z};
        return String.format(java.util.Locale.ROOT, "probe: the film watched from %.1f %.1f %.1f", pick.x, pick.y, pick.z);
    }

    /** Leaving a world: the view type put back, nothing kept. */
    static void reset() {
        Minecraft mc = Minecraft.getInstance();
        if (mode != NONE && before != null) {
            mc.options.setCameraType(before);
        }
        mode = NONE;
        before = null;
        watch = null;
        eyesAgain = Double.NEGATIVE_INFINITY;
        sideFor = Long.MIN_VALUE;
        lastArch = 0;
        RELEASED.clear();
        PUSHED.clear();
        SPINS.clear();
        ROPES.clear();
    }
}
