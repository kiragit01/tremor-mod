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
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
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
import tremor.core.lair.NestHaul;
import tremor.core.lair.NestRoots;

/**
 * A main nest's strand takes a player as a film ({@link NestDrag}; the owner, 2026-12-03: «как игрока хватает лоза и
 * тянет за ноги и типа он прям видит своё майнкрафт тело и как ноги связаны и другие игроки тоже видят как его типо
 * волочит это щупальце по полу ... к основному гнезду ... и в воздухе держит верх ногами»), as every client near draws
 * it from the same numbers: the strand's end rises off the floor in small lumps of flesh and coils round both legs,
 * two and a half turns with gaps (his «Вариант 2»), growing turn by turn; the body falls onto its back and is dragged
 * feet first along the strand's way; at the nest three tentacles of such lumps rise from its open cup to the feet and lift
 * them, the body hung head down, swaying; struck through, each dies back from the cut and the body drops onto its back
 * and stands up. Real blocks of flesh in free poses, each keeping a cube's shape. The held player's own client moves
 * its body along the way ({@link #onMovementInput}, as the pull into the oil is) and shows the film from its own eyes
 * ({@link #onCameraAngles}), first person throughout: the eyes go with the head as the body falls, lies dragged, hangs
 * head down, drops and stands up, their own body drawn as others see it but for the head; the body leads and the look
 * follows: the player's own mouse, kept within a head's turn of the body and carried round with it as the strand and
 * the tentacles turn it (hung, they turn it round to face them, and only then can it strike them); hung, turned upside
 * down with the body unless the player turned that off (the body hung so that its eyes are where the player's own
 * are). Nothing of the view or the body comes from the server. Main thread.
 */
public final class NestHold {
    /** The coil (the mock's look 2): the strand lifts off the floor this far ahead of the legs; its lumps' size at most, at its tip. */
    private static final double LAND = NestDrag.LAND, MOST = 0.15, TIP = 0.10;
    /**
     * The strand risen into a tentacle: its lifted end counts this long for the wave that raises it (blocks), each lump
     * rising over this much of the wave's run, resting this far off the face under it (blocks: a little sunk in).
     */
    private static final double COME = NestDrag.COME, RISE_OVER = 0.6, LUMP_UP = 0.05;
    /**
     * It goes taut over this long (ticks) as the haul sets off, and wavers this far to the sides (blocks) as it hauls:
     * a living thing pulling, not a ruler. The owner, 2026-12-04: «его должно быстро тянуть просто не ровно как по рельсам».
     */
    private static final double TAUT_OVER = 6, WAVER = 0.06;
    /** Lumps this share of their size apart; turns round the legs; its top lump's middle this high up the legs. */
    private static final double GAP = 0.55, TURNS = 2.5, TOP = 0.62;
    /**
     * The tentacles: so many lumps each, so big at the root and at the tip; their roots this far out in the tulip's open
     * cup and this high, behind its heart as the body they hold sees it: up out of it and over the heart and the cup's rim
     * to the feet of a body hung outside it (the body sees the heart under them).
     */
    private static final int TENTACLE_LUMPS = 40;
    private static final double ROOT_SIZE = 0.22, TIP_SIZE = 0.14, ROOT_OUT = 0.4, ROOT_UP = 0.7;
    /** A lump grows in over this many lumps' worth of the front passing; one struck through dies over these ticks. */
    private static final double GROW_OVER = 3, DIE_SPREAD = 8, DIE_OVER = 5;
    /** A squeeze of the body it hangs (a blow at its heart by someone else) tightens its tentacles, eased off over this long (ticks). */
    private static final double SQUEEZE_OVER = 10;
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
     * What it is kept off besides the blocks (both drawn, not blocks): the tulip as a dome as wide and high as it stands
     * ({@link NestTulip.State#dome}), so a piece slides down it onto the floor instead of sinking out of sight in it; the
     * hung body as a round pillar this wide from its middle, from the feet this far down past the hands.
     */
    private static final double BODY_WIDE = 0.25, BODY_LONG = 2.3;
    /** The body's eyes over its feet, its back over the floor lying (blocks). */
    private static final double EYE = 1.62, BACK = 0.15;
    /**
     * At the grab the hand held in the view sinks out of it over {@link #HAND} ticks as the eyes go to the film's place
     * ({@link #eye}), then their own body comes into the view from behind them over as long; once the film is over the
     * body goes back out behind them as the hand comes back, then the eyes go back to their own place: nothing pops.
     */
    private static final int HAND = 3;
    /** Coming in and going out the body is this far behind its place (blocks, level: its shoulders' top stays over the eyes). */
    private static final double SLIDE = 0.8;
    /**
     * The eyes: before the chest this far off the body's middle (lying, raised this far, a head raised a little), this
     * high up it, under the top of its shoulders (1.5) and of what is worn there; turned at most {@link #NECK} degrees
     * either side of the body's front, nodding toward its feet and its head as far as {@link #feet} and {@link #head}
     * have it; easing out into a bound over its last {@link #SOFT} degrees, and brought back in over some
     * {@link #IN_AGAIN} ticks where the body turned past it.
     */
    private static final double BEFORE = 0.27, RAISE = 0.35, CHIN = 1.43, NECK = 75, SOFT = 20, IN_AGAIN = 3;
    /** Leggings stand off the legs this far (vanilla's inner armour, half a pixel), boots this far (its outer, a pixel). */
    private static final double LEGGINGS = 0.5 / 16, BOOTS = 1.0 / 16;
    /** Let go before the end, the body stands up from where it was and the coil withers over this long (ticks). */
    private static final int RELEASE = 14;
    /** Arms over the head (a hair forward of straight up: lying, never into the floor with the sway), a little apart. */
    private static final float ARMS_UP = (float) (0.12 - Math.PI), ARMS_APART = 0.22F;
    /** Tipped over, its head turns at most this far from its front (degrees) to look where its player looks. */
    private static final double HEAD_TURN = 75;

    /** The local player's view: their own; the film from their eyes; a probe's camera watching them (dev). */
    private static final int NONE = 0, FILM = 1, WATCH = 2;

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
    private static float headDown, headYaw, headPitch, swing, legsBend, armsTrail;
    private static boolean done;
    /** The body's own facing as the strand took it ({@link #grabbed}), by entity: {its hold's holdAt, the facing}. */
    private static final Map<Integer, double[]> GRABBED = new HashMap<>();
    /** Their own body is being drawn into the first person view ({@link #onRenderLevelStage}): its head left out. */
    private static boolean drawingOwn;

    /**
     * A body's pose: its feet as they would be with its legs straight (world), its facing (degrees, as a body's yaw),
     * how far it is tipped back (degrees: standing 0, on its back 90, head down 180), its swaying (radians about the
     * world's x and z), how far its legs are turned at the hips toward its back (degrees; less than none: its front).
     */
    record Pose(double x, double y, double z, double yaw, double tilt, double swayX, double swayZ, double bend) {
        Pose(double x, double y, double z, double yaw, double tilt, double swayX, double swayZ) {
            this(x, y, z, yaw, tilt, swayX, swayZ, 0);
        }

        Quaternionf turn() {
            return new Quaternionf().rotateZ((float) swayZ).rotateX((float) swayX)
                    .rotateY((float) Math.toRadians(180 - yaw)).rotateX((float) Math.toRadians(tilt));
        }

        /** A point of the body (x across, y up from the feet, z back) in the world, the legs' as they are turned. */
        double[] at(double lx, double ly, double lz) {
            if (ly < NestDrag.LEGS && bend != 0) { // below the hips: the legs, turned there
                double b = Math.toRadians(-bend), dy = ly - NestDrag.LEGS, c = Math.cos(b), s = Math.sin(b);
                ly = NestDrag.LEGS + dy * c - lz * s;
                lz = dy * s + lz * c;
            }
            Vector3f v = turn().transform(new Vector3f((float) lx, (float) ly, (float) lz));
            return new double[]{x + v.x, y + v.y, z + v.z};
        }
    }

    /** One the strand let go of before the end: the pose it had, off the player's own place, at client time {@code at}. */
    private record Release(WorldLairClient.Known known, LairNests.Nest nest, int entity, double dx, double lift, double dz,
                           double yaw, double tilt, double swayX, double swayZ, double bend, double at) {
    }

    private static final Map<Integer, Release> RELEASED = new HashMap<>();
    /** The coil's lumps in the body's frame, by the nest's seed: {x, y, z, size, yaw, tilt, spin, dark}. */
    private static final Map<Long, List<double[]>> COILS = new HashMap<>();
    /** The local player's view now ({@link #FILM}...), the view type to put back. */
    private static int mode = NONE;
    private static CameraType before;
    /** When the film last ended (client time): their own body sinks out of the view and the hand rises back in from then. */
    private static double eyesAgain = Double.NEGATIVE_INFINITY;
    /** The main hand was sunk this frame (the off hand's sinking would add to it). */
    private static boolean mainDipped;
    /**
     * The film's look ({@link #eyes}): where it went last frame (world, of unit length), the player's own turn and nod
     * set to it then (the mouse moves them on from there), at what client time, of which grab.
     */
    private static Vector3f seen;
    private static float seenYaw, seenPitch;
    private static double seenAt;
    private static long seenFor = Long.MIN_VALUE;
    /** Where the film's camera stands this frame (world). */
    private static Vec3 camAt;
    /** {@code probe nestgrab-cam-other}: a camera standing still a few blocks off, looking at the held player. */
    private static double[] watch;
    /** How high up the body (from the feet) the probe's camera looks. */
    private static double watchY = 0.9;
    /**
     * {@code probe nestgrab-aim-k}, {@code look-}: the look the player's own turns to, over so many ticks still, then
     * (aim, body) pushed on toward it a steady few degrees a tick at most so many ticks more, as a hand on the mouse holds
     * on against a bound.
     */
    private static double[] turn;
    private static int turnLeft, turnHold;
    /** Probe aim-heart: the heart's middle (world), the look kept on it from the eye as it moves (a jump). */
    private static double[] heartLook;
    /** Probe aim-snake: the snake the look is kept on as it moves. */
    private static SnakeLook snakeLook;
    /** Probe aim-k: the tentacle the look is kept on as the hung body swings (-1: none). */
    private static int tentacleLook = -1;

    private record SnakeLook(WorldLairClient.Known known, LairNests.Nest first, int i) {
    }
    /** {@code probe nestgrab-body-}: the look's aim kept so far aside and toward the head of the held body's front (degrees). */
    private static double[] bodyLook;
    /** {@code probe nestgrab-aim-haul}: for so many ticks more the look kept on the strand hauling someone else. */
    private static int haulAim;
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
        if (e == null) {
            return;
        }
        // Let go before the end it stands up from where it was; at the end, up, it turns to its own facing, eased.
        Pose p = pose(known, nest, e, now, 1, true);
        RELEASED.put(e.getId(), new Release(known, nest, e.getId(), p.x - e.getX(), p.y - e.getY(), p.z - e.getZ(), p.yaw,
                Mth.wrapDegrees(p.tilt), p.swayX, p.swayZ, p.bend, now));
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

    /**
     * The pose of {@code e} held by {@code nest} at client time {@code now} (its position {@code pt} of the way from its
     * last tick): standing while the coil grows, falling onto its back as the drag sets off, lying while dragged and while
     * the tentacles grow, lifted head down, hung swaying, dropped onto its back once free and standing up.
     * {@code alive}: with the sway and the breath of the hang (the camera keeps still of them).
     */
    static Pose pose(WorldLairClient.Known known, LairNests.Nest nest, Entity e, double now, float pt, boolean alive) {
        return pose(known, nest, Mth.lerp(pt, e.xo, e.getX()), Mth.lerp(pt, e.yo, e.getY()), Mth.lerp(pt, e.zo, e.getZ()),
                grabbed(e, nest, pt), now, alive);
    }

    /**
     * The body's own facing as the strand took it (degrees), kept through the hold: from then on only the strand and the
     * tentacles turn the body, never the player's look (vanilla's body turns after the head).
     */
    private static double grabbed(Entity e, LairNests.Nest nest, float pt) {
        double[] g = GRABBED.get(e.getId());
        if (g == null || g[0] != nest.holdAt) {
            GRABBED.put(e.getId(), g = new double[]{nest.holdAt,
                    e instanceof LivingEntity l ? Mth.rotLerp(pt, l.yBodyRotO, l.yBodyRot) : e.getYRot()});
        }
        return g[1];
    }

    /**
     * The same of a body standing at {@code x, y, z} that faced {@code own} (degrees) as the strand took it: turned by
     * the strand onto the way, by the tentacles as they hang it ({@link #turned}), as it was cut free through the drop.
     */
    static Pose pose(WorldLairClient.Known known, LairNests.Nest nest, double x, double y, double z, double own,
                     double now, boolean alive) {
        NestDrag d = nest.drag;
        double t = now - nest.holdAt;
        double way = haulYaw(nest, nest.freeAt >= 0 ? Math.min(t, nest.freeAt - nest.holdAt) : t);
        double yaw = own + Mth.wrapDegrees(way - own) * smooth(t / (NestDrag.COIL + NestDrag.FALL))
                + turned(nest, nest.freeAt >= 0 ? Math.min(t, nest.freeAt - nest.holdAt) : t);
        double tilt, lift, bend = 0, rx = 0, rz = 0;
        double hung = nest.freeAt >= 0 ? Math.min(now, nest.freeAt) : now;
        double sway = smooth((hung - nest.holdAt - d.hang()) / 20.0);
        if (nest.freeAt >= 0 && now >= nest.freeAt) {
            // One whole tumble in the hung body's own plane, never turning about the vertical, its head where it hung
            // and its feet going out from the nest (onMovementInput): its back facing out, onto its back and up with its
            // back to the nest; its back to the nest, onto its front and up facing it. Its turn to their own look comes
            // after, standing (told). The owner, 2026-12-04: «пусть встает лицом от гнезда, зато цельно чтоб выглядело».
            double u = now - nest.freeAt, over = backFall(nest, yaw) ? -1 : 1;
            if (u < NestDrag.DROP_FALL) {
                double k = smooth(u / NestDrag.DROP_FALL);
                tilt = 180 + over * 90 * k;
                lift = NestDrag.FEET_UP + (BACK - NestDrag.FEET_UP) * k;
                sway *= 1 - k;
            } else if (u < NestDrag.DROP_FALL + NestDrag.DROP_LIE) {
                tilt = 180 + over * 90;
                lift = BACK;
                sway = 0;
            } else {
                double k = smooth((u - NestDrag.DROP_FALL - NestDrag.DROP_LIE) / NestDrag.DROP_STAND);
                tilt = 180 + over * (90 + 90 * k);
                lift = BACK * (1 - k);
                sway = 0;
            }
        } else if (t < d.end() + NestDrag.GROW) {
            // From standing where they are, onto their back on the way's own ground, bent at the hips over a step: the
            // player's own place does not show (a hop up a step or a fall off one is theirs; the body lies on the ground).
            double k = smooth((t - d.off()) / NestDrag.FALL);
            Pose l = lying(known, nest, t, yaw);
            x += (l.x - x) * k;
            y += (l.y - y) * k;
            z += (l.z - z) * k;
            tilt = l.tilt * k;
            bend = l.bend * k;
            rx = l.swayX * k;
            rz = l.swayZ * k;
            lift = 0;
        } else { // lifted head down from lying, the legs straight again, up to where they hang over their own place
            double k = smooth((t - d.end() - NestDrag.GROW) / NestDrag.LIFT);
            Pose l = lying(known, nest, d.end() + NestDrag.GROW, yaw);
            rx = l.swayX * (1 - k);
            rz = l.swayZ * (1 - k);
            x = l.x + (x - l.x) * k;
            z = l.z + (z - l.z) * k;
            y = l.y + (y + NestDrag.FEET_UP - l.y) * k;
            tilt = l.tilt + (180 - l.tilt) * k;
            bend = l.bend * (1 - k);
            lift = 0;
        }
        if (!alive) {
            sway = 0;
        }
        lift += 0.03 * sway * Math.sin(2 * Math.PI * t / 33);
        // Swung by the hits on it once up, and still as it drops (the swing's own weight eased out with the fall).
        double hit = !alive ? 0 : nest.freeAt >= 0 && now >= nest.freeAt
                ? 1 - smooth((now - nest.freeAt) / NestDrag.DROP_FALL) : smooth((t - d.end() - NestDrag.GROW) / NestDrag.LIFT);
        double[] sw = hit > 0 ? swung(nest, now, yaw) : null;
        if (sw != null) {
            rx += sw[0] * hit;
            rz += sw[1] * hit;
            yaw += sw[2] * hit;
        }
        return new Pose(x, y + lift, z, yaw, tilt, rx + 0.06 * sway * Math.sin(2 * Math.PI * t / 41),
                rz + 0.045 * sway * Math.sin(2 * Math.PI * t / 57 + 1.3), bend);
    }

    /**
     * How the hits on the body {@code nest} hangs (facing {@code yaw}) swing it at {@code now} ({@link NestDrag#swing}),
     * each its own swing from its feet away from where it came from, added up: {about the world's x, about its z
     * (radians), its twist about its long axis (degrees), one way or the other by which side of its front the hit came
     * from}. Every client the same, from what it was told.
     */
    static double[] swung(LairNests.Nest nest, double now, double yaw) {
        double sx = 0, sz = 0, twist = 0, f = Math.toRadians(yaw);
        for (double[] k : nest.sways) {
            double s = now - k[0], strength = Math.hypot(k[1], k[2]);
            if (s <= 0 || s > 200 || strength < 1e-4) {
                continue;
            }
            double a = Math.toRadians(NestDrag.swing(s, strength)), ux = k[1] / strength, uz = k[2] / strength;
            sz += a * ux; // the head goes out toward (ux, uz): about z for x, about x against z
            sx -= a * uz;
            twist += NestDrag.twist(s, strength) * (-Math.sin(f) * uz - Math.cos(f) * ux >= 0 ? 1 : -1);
        }
        double n = Math.hypot(sx, sz), most = Math.toRadians(NestDrag.SWAY_MOST);
        if (n > most) {
            sx *= most / n;
            sz *= most / n;
        }
        return new double[]{sx, sz, Math.max(-NestDrag.TWIST_MOST, Math.min(NestDrag.TWIST_MOST, twist))};
    }

    /**
     * The body lying dragged {@code t} ticks after the grab, facing {@code yaw}: its feet where the strand hauls them as
     * a weight ({@link NestHaul.Weight}), its hips {@link NestDrag#LEGS} behind, its trunk and legs on the way's ground
     * there ({@link NestDrag#lying}: point 7's lie over a step), rocking about its length, bumped up over a step's edge.
     */
    private static Pose lying(WorldLairClient.Known known, LairNests.Nest nest, double t, double yaw) {
        NestDrag d = nest.drag;
        double arc = d.arc(Math.min(t, d.end()));
        double[] l = NestDrag.lying(nest.way, arc), w = nest.haul.at(t);
        double s = Math.toRadians(l[0]), out = NestDrag.LEGS * Math.cos(s), y = Math.toRadians(yaw);
        double fx = -Math.sin(y), fz = Math.cos(y), back = NestDrag.LEGS - out; // the feet before the hips, along it
        return new Pose(known.x + w[0] - fx * back, known.y + nest.way.along(arc + NestDrag.LEGS)[1] + BACK + l[1]
                - NestDrag.LEGS * Math.sin(s) + w[5], known.z + w[2] - fz * back, yaw, 90 - l[0], w[4] * fx, w[4] * fz, l[2]);
    }

    /** The body's facing as the strand hauls it ({@link NestHaul.Weight}), {@code t} ticks after the grab; still after the drag. */
    static double haulYaw(LairNests.Nest nest, double t) {
        return nest.haul.at(Math.min(t, nest.drag.end() + NestDrag.GROW))[3];
    }

    /**
     * Whether the body {@code nest} hung facing {@code yaw} falls onto its back when let go: its back (toward {@code
     * yaw}, the chest the other way) faces out from the nest along the way; else onto its front. Its feet go that way.
     */
    static boolean backFall(LairNests.Nest nest, double yaw) {
        double[] a = nest.way.along(nest.drag.to), b = nest.way.along(nest.drag.to + 1);
        double y = Math.toRadians(yaw);
        return -Math.sin(y) * (b[0] - a[0]) + Math.cos(y) * (b[2] - a[2]) >= 0;
    }

    /** How far the tentacles have turned the body {@code nest} hangs, {@code t} ticks after the grab ({@link NestDrag#turned}). */
    static double turned(LairNests.Nest nest, double t) {
        return NestDrag.turned(nest.seed, nest.holdAt, t - nest.drag.hang() + 2);
    }

    /** How far a body tipped {@code tilt} (degrees, as {@link Pose} has it) is from standing, whichever way round: 0..180. */
    static double fromUp(double tilt) {
        return Math.abs(Mth.wrapDegrees(tilt));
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
        return new Pose(Mth.lerp(pt, e.xo, e.getX()) + r.dx * k, Mth.lerp(pt, e.yo, e.getY()) + r.lift * k,
                Mth.lerp(pt, e.zo, e.getZ()) + r.dz * k, own + Mth.wrapDegrees(r.yaw - own) * k, r.tilt * k,
                alive ? r.swayX * k : 0, alive ? r.swayZ * k : 0, r.bend * k);
    }

    /** Hold the body: the film's pose instead of vanilla's standing, its legs still and together. */
    static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        var e = event.getEntity();
        if (drawingOwn && e == mc.player) {
            hide(event.getRenderer().getModel()); // the eyes are in the head: it is left out, the rest of the body drawn
        }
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
        // down as it stands up; lying on a slope over a step they stay over the head (not out before the eyes).
        double up = fromUp(p.tilt);
        armsUp = (float) (Math.min(Math.abs(flat(p.tilt)), 90) / 90);
        legsBend = (float) Math.toRadians(p.bend);
        armsTrail = 0;
        Held hh = held(e.getId());
        if (hh != null && hh.nest.haul != null) { // the arms over the head trail behind as the strand turns the body
            double t = hh.t(mc.level.getGameTime() + pt);
            armsTrail = (float) Mth.clamp(-0.035 * Mth.wrapDegrees(haulYaw(hh.nest, t) - haulYaw(hh.nest, t - 2)), -0.45, 0.45);
        }
        if (armsUp > 0) {
            armsOf = e.getId();
            rightWas = m.rightArmPose;
            leftWas = m.leftArmPose;
            m.rightArmPose = m.leftArmPose = HELD.getValue();
            // Tipped over its back, the body is vanilla's upside-down one turned half round: its head's turn and nod
            // mirrored, it looks where the player looks (as far as a neck turns), eased in with the lift. The look is
            // taken on the body as it sways, so the head swings with it as one piece. The owner, 2026-12-04: «желательно
            // чтоб всё тело и голова ощущались как одно целое».
            headDown = (float) smooth((up - 90) / 90);
            done = false;
            Vector3f look = toward(Mth.rotLerp(pt, e.yHeadRotO, e.yHeadRot), Mth.lerp(pt, e.xRotO, e.getXRot()))
                    .rotate(new Quaternionf().rotateZ((float) p.swayZ).rotateX((float) p.swayX).conjugate());
            headYaw = (float) Math.toRadians(Mth.clamp(Mth.wrapDegrees(p.yaw + 180 - Math.toDegrees(Math.atan2(-look.x, look.z))),
                    -HEAD_TURN, HEAD_TURN));
            headPitch = (float) Math.toRadians(asin(look.y));
        }
    }

    /** Their own body seen from their eyes: the head they look out of is not drawn (what is worn on it neither). */
    private static void hide(PlayerModel<?> m) {
        m.head.visible = m.hat.visible = false;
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
            model.rightLeg.xRot += legsBend; // turned at the hips over a step (the pants follow them)
            model.leftLeg.xRot += legsBend;
        }
        boolean right = side == HumanoidArm.RIGHT;
        ModelPart arm = right ? model.rightArm : model.leftArm;
        float from = (right ? rightWas : leftWas) == HumanoidModel.ArmPose.ITEM ? arm.xRot * 0.5F - (float) (Math.PI / 10) : arm.xRot;
        arm.xRot = Mth.lerp(armsUp, from, ARMS_UP);
        arm.yRot = 0;
        arm.zRot = Mth.lerp(armsUp, 0, right ? -ARMS_APART : ARMS_APART) + armsUp * armsTrail;
        HumanoidArm striking = entity.swingingArm == InteractionHand.OFF_HAND ? entity.getMainArm().getOpposite() : entity.getMainArm();
        if (swing > 0 && side == striking) {
            float back = 1 - swing, out = Mth.sin((1 - back * back * back * back) * (float) Math.PI);
            // Out from the body's front, as far up and round as the player looks (lying: straight up off the chest).
            arm.xRot = Mth.lerp(out, arm.xRot, (float) (-Math.PI / 2) + headDown * headPitch);
            arm.yRot = out * headDown * headYaw;
            arm.zRot = Mth.lerp(out, arm.zRot, 0);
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
     * its feet go out from the nest the way the body tumbles ({@link #backFall}) as far as its head swings out over them
     * ({@link NestDrag#back}).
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
        double t = h.t(now);
        NestDrag d = h.nest.drag;
        double[] p;
        if (h.nest.freeAt >= 0) {
            if (now < h.nest.freeAt || now > h.nest.freeAt + NestDrag.DROP_FALL + NestDrag.DROP_LIE) {
                return;
            }
            double yaw = haulYaw(h.nest, h.nest.freeAt - h.nest.holdAt) + turned(h.nest, h.nest.freeAt - h.nest.holdAt);
            double out = Math.toRadians(backFall(h.nest, yaw) ? yaw : yaw + 180), back = NestDrag.back(now - h.nest.freeAt + 1);
            p = h.nest.way.along(d.to);
            p = new double[]{p[0] - Math.sin(out) * back, p[1], p[2] + Math.cos(out) * back};
        } else if (t >= d.off() && t <= d.end() + 4) {
            p = h.nest.haul.at(t + 1); // where the strand hauls the feet as a weight, the same as every client draws
        } else {
            return;
        }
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
            return WATCH;
        }
        long now = mc.level.getGameTime();
        Held h = held(player.getId());
        if (h != null) {
            return h.nest.freeAt >= 0 && now >= h.nest.freeAt + NestDrag.DROP ? NONE : FILM;
        }
        Release r = released(player.getId(), now);
        return r != null && Math.abs(r.tilt) > 10 ? FILM : NONE; // (nearly) up already, only turning: their own view
    }

    /** Each tick: the view type the film needs (first person, or a probe's detached view), no walker's bob lying. */
    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        attackDown = mc.options.keyAttack.isDown();
        holdRoot(mc);
        if (bodyLook != null && mc.player != null && mc.level != null) { // probe body-: aimed anew in the body as it moves
            Pose body = pose(mc.player, mc.level.getGameTime(), 1, false);
            turn = body == null ? null : bodyAim(mc.player, body);
        }
        if (heartLook != null && turn != null && mc.player != null) {
            turn = angles(sight(mc)[0], heartLook);
        }
        if (snakeLook != null && turn != null && mc.player != null && mc.level != null) {
            List<double[]> lumps = NestSnakes.lumps(mc.level, snakeLook.known(), snakeLook.first(), snakeLook.i(), mc.level.getGameTime());
            if (!lumps.isEmpty()) {
                turn = angles(sight(mc)[0], lumps.get(lumps.size() * 3 / 4));
            }
        }
        if (tentacleLook >= 0 && turn != null && mc.player != null && mc.level != null) {
            Held h = held(mc.player.getId());
            double now = mc.level.getGameTime();
            turn = h == null ? turn : angles(sight(mc)[0], tentacle(h.known, h.nest, pose(h.known, h.nest, mc.player, now, 1, true),
                    mc.player, tentacleLook, now).get((int) (0.4 * TENTACLE_LUMPS)));
        }
        if (turn == null) {
            bodyLook = null;
            heartLook = null;
            snakeLook = null;
            tentacleLook = -1;
        }
        if (haulAim > 0 && mc.player != null && mc.level != null) { // probe aim-haul: kept on it 1.6 blocks from the legs
            haulAim--;
            double[] at = haulAt(mc, 1.6);
            if (at != null) {
                double[] look = angles(mc.player.getEyePosition(), at);
                mc.player.setYRot((float) look[0]);
                mc.player.setXRot((float) look[1]);
            }
        }
        if (turn != null && mc.player != null) { // probe nestgrab-aim-k, look-, body-: the player's own look turned there smoothly
            double dy = Mth.wrapDegrees(turn[0] - mc.player.getYRot()), dp = turn[1] - mc.player.getXRot();
            double k = turnLeft > 0 ? 1.0 / turnLeft-- : 0;
            mc.player.setYRot((float) (mc.player.getYRot() + (k > 0 ? dy * k : Mth.clamp(dy, -8, 8))));
            mc.player.setXRot((float) (mc.player.getXRot() + (k > 0 ? dp * k : Mth.clamp(dp, -8, 8))));
            if (turnLeft <= 0 && (bodyLook == null && heartLook == null && snakeLook == null && tentacleLook < 0 && Math.abs(dy) < 0.5
                    && Math.abs(dp) < 0.5 || turnHold-- <= 0)) {
                turn = null;
                bodyLook = null;
                heartLook = null;
                snakeLook = null;
                tentacleLook = -1;
            }
        }
        int m = mode(mc);
        if (m != mode) {
            if (mode == NONE) {
                before = mc.options.getCameraType();
            }
            if (mode == FILM && mc.level != null) {
                eyesAgain = mc.level.getGameTime();
            }
            mode = m;
            mc.options.setCameraType(m == WATCH ? CameraType.THIRD_PERSON_BACK : m == FILM ? CameraType.FIRST_PERSON
                    : before == null ? CameraType.FIRST_PERSON : before);
            if (m == NONE) {
                before = null;
            }
        }
        if (mode == FILM && mc.player != null) {
            mc.player.bob = mc.player.oBob = 0;
            if (!mc.options.getCameraType().isFirstPerson()) {
                mc.options.setCameraType(CameraType.FIRST_PERSON); // the film is seen from the eyes
            }
        }
    }

    /**
     * The hand held in the view sinks out at the grab as their own body rises into it, is not drawn while the body is
     * (its own arm holds and strikes, the owner, 2026-12-04: «чтоб он и руки и тело свое видел а не ток ноги»), and
     * rises back as the body goes out once the film is over ({@link #handOut}): nothing pops. The pose is shared by both
     * hands' drawing, so it is moved once a frame.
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
        if (otherBody()) {
            return; // another mod draws the body in first person: ours is not drawn, the hand stays as it is
        }
        double dip = handOut(mc, mc.level.getGameTime() + event.getPartialTick());
        if (dip >= 1) {
            event.setCanceled(true);
            return;
        }
        if (dip > 0) {
            event.getPoseStack().translate(0, -0.75 * dip, 0);
            mainDipped = main;
        }
    }

    /**
     * At client time {@code now}, {@code from} ticks of {@link #HAND} into the film's coming in (0: not yet, 1: done)
     * or, the film over, {@code from} ticks into its going out (1: not yet, 0: done).
     */
    private static double film(Minecraft mc, double now, int from) {
        if (mode == FILM) {
            Held h = WorldLairClient.KNOWN.isEmpty() ? null : held(mc.player.getId());
            return h != null ? smooth((h.t(now) - from) / HAND) : 1;
        }
        return 1 - smooth((now - eyesAgain - from) / HAND);
    }

    /** How far the hand held in the view has sunk out of it (1: out): over the first {@link #HAND} ticks, back as the film is over. */
    private static double handOut(Minecraft mc, double now) {
        return film(mc, now, 0);
    }

    /** How far the eyes are at the film's place ({@link #eye}): there as the hand sinks, back once the body is out of the view. */
    private static double eyeIn(Minecraft mc, double now) {
        return mode == FILM ? film(mc, now, 0) : film(mc, now, HAND);
    }

    /** How far their own body is in its place in the view (0: not drawn): in from behind once the eyes are there, out first. */
    private static double bodyIn(Minecraft mc, double now) {
        return mode == FILM ? film(mc, now, HAND) : film(mc, now, 0);
    }

    /**
     * Whether another mod draws the player's own body in first person ("First-person Model", "Real Camera"): ours is not
     * drawn then, so they never see two (untested: no such mod was tried).
     */
    private static boolean otherBody() {
        if (otherBody == null) {
            var mods = net.neoforged.fml.ModList.get();
            otherBody = mods.isLoaded("firstperson") || mods.isLoaded("realcamera");
        }
        return otherBody;
    }

    private static Boolean otherBody;

    /** The film's camera this frame: in the held player's own eyes ({@link #eyes}); or {@code watch}'s, still, looking at the body. */
    static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        camAt = null;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || event.getCamera().getEntity() != player) {
            return;
        }
        float pt = (float) event.getPartialTick();
        double now = mc.level.getGameTime() + pt;
        if (mode == NONE) { // the film over: the eyes stay before the chest till the body is out of the view, then go back
            double k = eyeIn(mc, now);
            if (k > 0 && mc.options.getCameraType().isFirstPerson()) {
                Pose body = pose(player, now, pt, false);
                camAt = eyeAt(mc, player, body != null ? body : new Pose(Mth.lerp(pt, player.xo, player.getX()),
                        Mth.lerp(pt, player.yo, player.getY()), Mth.lerp(pt, player.zo, player.getZ()),
                        Mth.rotLerp(pt, player.yBodyRotO, player.yBodyRot), 0, 0, 0), k, pt);
            }
            return;
        }
        Pose body = pose(player, now, pt, true); // swaying hung: the eyes go with the head, the look carried on it
        double[] w = watch;
        if (mode == WATCH) {
            if (w == null) { // a probe put it away since this tick's mode
                return;
            }
            double[] at = w.length >= 6 ? new double[]{w[3], w[4], w[5]} // looking at a point of its own (cam-at-x,y,z,tx,ty,tz)
                    : body != null ? body.at(0, watchY, 0) : new double[]{player.getX(), player.getEyeY(), player.getZ()};
            camAt = new Vec3(w[0], w[1], w[2]);
            double[] look = angles(camAt, at);
            event.setYaw((float) look[0]);
            event.setPitch((float) look[1]);
            event.setRoll(0);
        } else if (body != null) {
            eyes(event, mc, player, body, now, pt);
        }
    }

    /**
     * The film from the held player's own eyes: the camera in the head as the body falls, lies dragged, hangs head
     * down, drops and stands up (lying, raised a little off its middle), short of a wall the head goes into. The body
     * leads and the look follows: the player's own mouse from where it was, carried round with the body as the strand
     * turns it onto the way and tips it, as the tentacles lift it and turn it round to face them, as it drops, and kept
     * within a head's turn of the body's front ({@link #NECK}, {@link #feet}, {@link #head}), softly: dragged, the bound
     * legs show at the screen's edge and the crosshair never reaches them or the strand; hung, it looks away from the
     * tentacles till they have turned it to them. The player's own turn and nod are set to it, so what they strike at is
     * what they see. Hung head down, the view turns upside down with the body unless they turned that off, and the mouse
     * is turned with it, so that down on the mouse is down on the screen ({@link NestDrag#mouse}). Their options are not touched. The owner, 2026-12-04: «Синематик от первого лица а не сбоку. Чтоб зрение
     * не мог вывернуть выше наших ограничений»; «когда чела берут щупальца, то получается он должен смотреть только в
     * сторону ОТ них ... Ну и пока его крутит щупальце опять же обзор должен быть соответствующе ограничен».
     */
    private static void eyes(ViewportEvent.ComputeCameraAngles event, Minecraft mc, LocalPlayer player, Pose body,
                             double now, float pt) {
        camAt = eyeAt(mc, player, body, eyeIn(mc, now), pt); // put there in onComputeFov: the game sets the camera at the player's eyes after this
        Held h = held(player.getId());
        long film = h != null ? h.nest.holdAt : Long.MIN_VALUE + 1;
        if (seen == null || seenFor != film || now < seenAt) {
            seen = player.getViewVector(1).toVector3f();
            seenYaw = player.getYRot();
            seenPitch = player.getXRot();
            seenAt = now;
            seenFor = film;
        }
        // Carried: the body's turn from the last frame to this one (the strand's, the tentacles', its tipping).
        Pose was = still(player, seenAt, body.yaw);
        Quaternionf frame = body.turn();
        Vector3f carried = was == null ? new Vector3f(seen) : new Vector3f(seen).rotate(was.turn().conjugate()).rotate(frame);
        // The mouse since, on the player's own turn and nod, turned with the view as it is rolled.
        double roll = tremor.config.TremorConfig.CLIENT.hangUpsideDown.get() ? NestDrag.roll(fromUp(body.tilt), 1) : 0;
        double[] mouse = NestDrag.mouse(Mth.wrapDegrees(player.getYRot() - seenYaw), player.getXRot() - seenPitch, roll);
        double yaw = Math.toDegrees(Math.atan2(-carried.x, carried.z)) + mouse[0];
        double pitch = Mth.clamp(-Math.toDegrees(Math.asin(Mth.clamp(carried.y, -1, 1))) + mouse[1], -90, 90);
        // The bounds on the body as if it lay flat while dragged: over a step, its slope does not bring the crosshair
        // down onto the strand or the nest ahead of its feet.
        double flat = flat(body.tilt), up = Math.abs(flat);
        Quaternionf bounds = new Pose(0, 0, 0, body.yaw, flat, body.swayX, body.swayZ).turn();
        Quaternionf back = new Quaternionf(bounds).conjugate();
        Vector3f u0 = carried.rotate(back), u1 = toward(yaw, pitch).rotate(back);
        double dt = Mth.clamp(now - seenAt, 0, 5);
        double side = soft(asin(u0.x), asin(u1.x), -NECK, NECK, dt);
        double nod0 = Math.toDegrees(Math.atan2(u0.y, -u0.z));
        double nod = soft(nod0, nod0 + Mth.wrapDegrees(Math.toDegrees(Math.atan2(u1.y, -u1.z)) - nod0), -feet(up), head(up), dt);
        double cs = Math.cos(Math.toRadians(side));
        Vector3f view = new Vector3f((float) Math.sin(Math.toRadians(side)), (float) (cs * Math.sin(Math.toRadians(nod))),
                (float) (-cs * Math.cos(Math.toRadians(nod)))).rotate(bounds);
        float vy = player.getYRot() + Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-view.x, view.z)) - player.getYRot());
        float vp = (float) -Math.toDegrees(Math.asin(Mth.clamp(view.y, -1, 1)));
        player.setYRot(vy);
        player.setXRot(vp);
        seen = view;
        seenYaw = vy;
        seenPitch = vp;
        seenAt = now;
        event.setYaw(vy);
        event.setPitch(vp);
        event.setRoll((float) roll);
    }

    /**
     * The film's eye in the body (x across, y up from the feet, z back) tipped {@code tilt}, {@code k} of the way there
     * from the player's own eyes (0): before the chest, under the top of the shoulders, so that the top of the torso
     * where the head would be (the neck) is never seen, whatever the look and the field of view: that face looks away
     * from the eyes and the chest is before it. Lying it is raised a little more, as a head raised to see its feet. The
     * owner, 2026-12-04: «ну шею не надо видеть, типа надо проверить на разных углах обзора игрока ... на тело ты типа
     * можешь смотреть но не так чтоб в шею».
     */
    static double[] eye(double tilt, double k) {
        double before = BEFORE + (RAISE - BEFORE) * Math.abs(Math.sin(Math.toRadians(tilt)));
        return new double[]{0, EYE + (CHIN - EYE) * k, -before * k};
    }

    /** The film's eye of {@code body} in the world ({@link #eye}), short of a wall the head goes into. */
    private static Vec3 eyeAt(Minecraft mc, LocalPlayer player, Pose body, double k, float pt) {
        double[] e = eye(body.tilt, k);
        Vec3 eye = vec(body.at(e[0], e[1], e[2])), own = player.getEyePosition(pt);
        HitResult hit = mc.level.clip(new ClipContext(own, eye, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.MISS) { // in a wall: the eyes short of it, toward the player's own
            eye = hit.getLocation().add(own.subtract(eye).normalize().scale(0.2));
        }
        return eye;
    }

    /**
     * The local player's body at client time {@code at} as {@link #pose} has it still; let go, facing {@code yaw} as it
     * does now: its turn to their own is not carried (it would carry the view round on it again every frame).
     */
    private static Pose still(LocalPlayer p, double at, double yaw) {
        Held h = held(p.getId());
        if (h != null) {
            return pose(h.known, h.nest, p.getX(), p.getY(), p.getZ(), grabbed(p, h.nest, 1), at, true);
        }
        Release r = RELEASED.get(p.getId());
        if (r == null) {
            return null;
        }
        double k = 1 - smooth((at - r.at) / RELEASE); // standing up as it was let go
        return new Pose(p.getX(), p.getY(), p.getZ(), yaw, r.tilt * k, r.swayX * k, r.swayZ * k, r.bend * k);
    }

    /**
     * A body's tilt ({@link Pose}) as its look's bounds take it: lying on a slope (tipped 50 to 105 degrees) as lying flat,
     * the rest of the way down and up stretched to meet that; which way round kept.
     */
    private static double flat(double tilt) {
        double w = Mth.wrapDegrees(tilt), a = Math.abs(w);
        return Math.signum(w) * (a < 50 ? a * 90 / 50 : a <= 105 ? 90 : 90 + (a - 105) * 90 / 75);
    }

    /**
     * How far from the body's front toward its feet the look may go (degrees), the body {@code tilt} from standing:
     * standing, down till the coiled feet just show at the screen's lower edge; lying dragged, from overhead along the
     * body till the bound legs show at its edge, never onto them or the strand pulling them; hung head down, up its chest
     * till a little of the legs bound and held shows at the screen's edge at a field of view of 70 (more at a wider one),
     * the crosshair short of them and of the tentacles behind it till they turn it to them. The owner, 2026-12-04:
     * «можно наверное краям экрана видеть что ноги чем-то обмотаны, но навестись нельзя да»; «Ты должен слегка видеть
     * как ноги смотаны и держат».
     */
    private static double feet(double tilt) {
        return tilt < 90 ? 61 + 9 * smooth(tilt / 90) : 70 - 6 * smooth((tilt - 90) / 90);
    }

    /**
     * How far from its front toward its head (degrees): standing, straight up and a little back; lying, past overhead and
     * back the way they came as far as a neck bends back; hung head down, down at the floor as far.
     */
    private static double head(double tilt) {
        return tilt < 90 ? 95 - 30 * smooth(tilt / 90) : 65 + 3 * smooth((tilt - 90) / 90);
    }

    /** {@code was} moved to {@code to} by the player, kept between {@code lo} and {@code hi}, softly (degrees, {@code dt} ticks). */
    private static double soft(double was, double to, double lo, double hi, double dt) {
        double d = to - was, room = Math.max(0, d > 0 ? hi - was : was - lo);
        if (room < SOFT) {
            d *= room / SOFT; // easing out into the bound, never stopping hard
        }
        d = Math.signum(d) * Math.min(Math.abs(d), room); // and never past it, however fast the mouse
        double v = was + d, back = 1 - Math.exp(-dt / IN_AGAIN);
        return v > hi ? v - (v - hi) * back : v < lo ? v + (lo - v) * back : v;
    }

    private static double asin(double x) {
        return Math.toDegrees(Math.asin(Mth.clamp(x, -1, 1)));
    }

    /** The way a look of this turn and nod (degrees, as the game has them) goes, of unit length. */
    private static Vector3f toward(double yaw, double pitch) {
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        return new Vector3f((float) (-Math.sin(y) * Math.cos(p)), (float) -Math.sin(p), (float) (Math.cos(y) * Math.cos(p)));
    }

    /** The yaw and pitch from {@code from} toward {@code to}. */
    private static double[] angles(Vec3 from, double[] to) {
        double dx = to[0] - from.x, dy = to[1] - from.y, dz = to[2] - from.z;
        return new double[]{Math.toDegrees(Math.atan2(-dx, dz)), -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)))};
    }

    /**
     * The film's camera put in the eyes ({@link #eyes}) once the game has set it up at the player's own: the angles
     * come before that, the field of view after, first person or not.
     */
    static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (camAt != null && mode != WATCH) {
            place(event.getCamera(), camAt);
        }
    }

    /** The probe's detached view put where its camera stands, backed off from it by nothing. */
    static void onCameraDistance(CalculateDetachedCameraDistanceEvent event) {
        if (camAt != null && mode == WATCH && place(event.getCamera(), camAt)) {
            event.setDistance(0);
        }
    }

    /** The camera put at {@code at} (the game's own setting of it); false: it cannot be moved. */
    private static boolean place(Camera camera, Vec3 at) {
        if (!reflected) {
            reflected = true;
            try {
                setPosition = Camera.class.getDeclaredMethod("setPosition", Vec3.class);
                setPosition.setAccessible(true);
            } catch (ReflectiveOperationException | RuntimeException e) {
                Tremor.LOGGER.warn("Lair nests: cannot move the camera ({}); the film is seen from the player's place", e.toString());
            }
        }
        if (setPosition == null) {
            return false;
        }
        try {
            setPosition.invoke(camera, at);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            setPosition = null;
            return false;
        }
    }

    /**
     * In the film, first person: the player's own body drawn as the others see it (the game draws none of its own there),
     * but what is that near the eyes; the film over, its legs till they are out of the view.
     */
    /**
     * Their own body drawn in the first person view while held, as another player sees it (chest, arms, what they hold,
     * legs; its own arm strikes), its head left out ({@link #hide}) and whatever is worn on it, the eyes being in it;
     * come in at the grab and gone out once the film is over ({@link #bodyIn}). The owner, 2026-12-04: «желательно когда
     * он от первого лица, чтоб он и руки и тело свое видел а не ток ноги».
     */
    static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || mc.player == null || mc.level == null
                || !mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        double now = mc.level.getGameTime() + pt, in = bodyIn(mc, now);
        if (in <= 0 || otherBody()) {
            return;
        }
        LocalPlayer p = mc.player;
        // Coming in and going out, level from behind: its shoulders' top stays over the eyes, so the neck is never seen.
        Pose body = pose(p, now, pt, false);
        double yaw = Math.toRadians(body != null ? body.yaw : Mth.rotLerp(pt, p.yBodyRotO, p.yBodyRot)), off = SLIDE * (1 - in);
        Vec3 cam = event.getCamera().getPosition().add(-Math.sin(yaw) * off, 0, Math.cos(yaw) * off);
        var dispatcher = mc.getEntityRenderDispatcher();
        var buffers = mc.renderBuffers().bufferSource();
        List<ItemStack> armor = p.getInventory().armor;
        int head = EquipmentSlot.HEAD.getIndex();
        ItemStack worn = armor.get(head);
        armor.set(head, ItemStack.EMPTY); // a helmet or a head worn would be drawn round the eyes
        drawingOwn = true;
        try {
            dispatcher.render(p, Mth.lerp(pt, p.xo, p.getX()) - cam.x, Mth.lerp(pt, p.yo, p.getY()) - cam.y,
                    Mth.lerp(pt, p.zo, p.getZ()) - cam.z, Mth.lerp(pt, p.yRotO, p.getYRot()), pt, event.getPoseStack(), buffers,
                    dispatcher.getPackedLightCoords(p, pt));
        } finally {
            drawingOwn = false;
            armor.set(head, worn);
        }
        buffers.endBatch();
    }

    // ---- strikes ----

    /** A tentacle the crosshair rests on, within a block's reach and before what the game found: its nest, which, how far. */
    private record Aim(WorldLairClient.Known known, LairNests.Nest nest, int tentacle, double distance, double at) {
    }

    /** Where a stroke looks from and along: the camera (the film's eyes in first person), or under a probe's still camera the player's own eyes. */
    private static Vec3[] sight(Minecraft mc) {
        Camera camera = mc.gameRenderer.getMainCamera();
        return watch != null ? new Vec3[]{mc.player.getEyePosition(), mc.player.getViewVector(1)}
                : new Vec3[]{camera.getPosition(), new Vec3(camera.getLookVector())};
    }

    /**
     * Whether a strand of the nest whose first strand is {@code first} hangs this client's player now: they strike only
     * the tentacles holding them, not its heart, and see no ring at it (point 8 of briefs/fixes-nests.md).
     */
    static boolean hung(WorldLairClient.Known known, LairNests.Nest first, double now) {
        Entity player = Minecraft.getInstance().player;
        LairNests.Nest[] nests = LairNests.cached(known);
        for (int k = 0; player != null && nests != null && k < MainNest.STRANDS; k++) {
            int i = first.cave * MainNest.STRANDS + k;
            LairNests.Nest n = i < nests.length ? nests[i] : null;
            if (n != null && n.phase == MainNest.HOLD && n.held == player.getId() && n.freeAt < 0 && n.drag != null
                    && now - n.holdAt >= n.drag.hang()) {
                return true;
            }
        }
        return false;
    }

    private static Aim aim(Minecraft mc) {
        Vec3[] sight = sight(mc);
        Vec3 eye = sight[0], look = sight[1];
        double reach = mc.player.blockInteractionRange(), now = mc.level.getGameTime();
        Aim best = null, heart = null;
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            LairNests.Nest[] nests = LairNests.cached(known);
            if (nests == null || known.level != mc.level) {
                continue;
            }
            for (LairNests.Nest nest : nests) {
                if (nest != null && nest.which == 0 && nest.died == Long.MIN_VALUE && nest.tulip != null
                        && (nest.tulip.shown() > 0.6 || nest.tulip.ajar() && nest.tulip.throughGap(look.x, look.z)
                        || nest.tulip.exhaling())) {
                    // The heart in an open tulip's cup, by anyone but the one it hangs (they strike only its tentacles), or
                    // through the gap of one ajar, or between its petals parted by its out-breath.
                    double t = along(eye, look, known.x + nest.at[0] + 0.5, known.y + nest.at[1] + nest.tulip.heartUp(),
                            known.z + nest.at[2] + 0.5, 0.42);
                    if (t >= 0 && t <= reach && (heart == null || t < heart.distance) && !hung(known, nest, now) && (nest.tulip.shown() > 0.6
                            || nest.tulip.clear(eye.x, eye.y, eye.z, eye.x + look.x * t, eye.y + look.y * t, eye.z + look.z * t))) {
                        heart = new Aim(known, nest, NestDrag.HEART, t, 0);
                    }
                    // Its snakes, by anyone but the one it hangs (they strike only the tentacles holding them).
                    double[] snake = hung(known, nest, now) ? null : NestSnakes.aim(mc.level, known, nest, eye, look, reach, now);
                    if (snake != null && (best == null || snake[1] < best.distance)) {
                        best = new Aim(known, nest, NestDrag.SNAKE + (int) snake[0], snake[1], snake[2]); // at: its head
                    }
                }
                if (nest != null && nest.phase == MainNest.CLING && nest.way != null && mc.level.getEntity(nest.held) != null) {
                    Entity c = mc.level.getEntity(nest.held);
                    Pose body = standing(c, 1);
                    List<double[]> coil = coil(nest.seed, c), lumps = new ArrayList<>(clingLine(known, nest, body, coil, now - nest.holdAt));
                    for (double[] l : coil) {
                        lumps.add(world(body, l));
                    }
                    for (double[] l : lumps) { // the clinging strand: by anyone, the one it clings to striking at their own legs
                        double t = along(eye, look, l[0], l[1], l[2], Math.max(0.22, l[3] * 1.6));
                        if (t >= 0 && t <= reach && (best == null || t < best.distance)) {
                            best = new Aim(known, nest, NestDrag.HAUL, t, 0);
                        }
                    }
                    continue;
                }
                if (nest == null || nest.phase != MainNest.HOLD || nest.freeAt >= 0 || nest.drag == null || nest.haul == null) {
                    continue;
                }
                Entity e = mc.level.getEntity(nest.held);
                if (e == null) {
                    continue;
                }
                Pose body = pose(known, nest, e, now, 1, true);
                // The strand hauling them, anywhere along it, by anyone but the one it hauls. The owner, 2026-12-04:
                // «было бы круто, если бы другой игрок мог обрубить щупальца которые тащат игрока».
                if (now - nest.holdAt < nest.drag.end() && e != mc.player
                        && NestDrag.hits(nest.hits, NestDrag.HAUL) < NestDrag.THROUGH) {
                    for (double[] l : rope(known, nest, body, coil(nest.seed, e), now - nest.holdAt)) {
                        double t = l[9] < 0.5 ? -1 : along(eye, look, l[0], l[1], l[2], Math.max(0.22, l[3] * 1.6));
                        if (t >= 0 && t <= reach && (best == null || t < best.distance)) {
                            best = new Aim(known, nest, NestDrag.HAUL, t, l[10]);
                        }
                    }
                }
                if (now - nest.holdAt < nest.drag.hang()) {
                    continue;
                }
                for (int k = 0; k < NestDrag.TENTACLES; k++) {
                    if (NestDrag.hits(nest.hits, k) >= NestDrag.THROUGH) {
                        continue;
                    }
                    for (double[] l : tentacle(known, nest, body, e, k, now)) {
                        double t = along(eye, look, l[0], l[1], l[2], Math.max(0.28, l[3] * 1.6));
                        if (t >= 0 && t <= reach && (best == null || t < best.distance)) {
                            best = new Aim(known, nest, k, t, 0);
                        }
                    }
                }
            }
        }
        // A stroke through the heart strikes it, whatever lies before it (a hung body's own tentacles rise from round it).
        return heart != null ? heart : best;
    }

    /**
     * Whether a block stands before what is {@code distance} along the stroke's sight, or a creature the game found nearer:
     * on that sight, not the game's own, which is from the entity's eyes (hung, those stand on the floor under the body).
     */
    private static boolean blocked(Minecraft mc, double distance) {
        Vec3[] sight = sight(mc);
        HitResult block = mc.level.clip(new ClipContext(sight[0], sight[0].add(sight[1].scale(distance)), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, mc.player));
        HitResult hit = mc.hitResult;
        return block.getType() != HitResult.Type.MISS || hit != null && hit.getType() == HitResult.Type.ENTITY
                && hit.getLocation().distanceTo(mc.player.getEyePosition()) < distance;
    }

    /** How far along the line from {@code eye} the way of {@code look} (of unit length) it meets a ball; -1: never. */
    static double along(Vec3 eye, Vec3 look, double x, double y, double z, double r) {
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
        if (mc.player == null || mc.level == null || WorldLairClient.KNOWN.isEmpty()) {
            return;
        }
        if (event.isUseItem()) { // use held on a loose root works at it (holdRoot): nothing behind it is used, nothing set down
            RootAim root = rootHand(mc.player) ? rootNow(mc) : null;
            if (root != null && !blocked(mc, root.distance - 0.15) || rootHeld != null) { // a hold on a root, done or not: nothing set down
                event.setCanceled(true);
                event.setSwingHand(false);
            }
            return;
        }
        if (!event.isAttack()) {
            return;
        }
        Aim aim = aim(mc);
        if (aim == null || blocked(mc, aim.distance)) {
            return;
        }
        event.setCanceled(true);
        int tick = mc.player.tickCount;
        boolean fresh = !attackDown && strokeTick != tick;
        event.setSwingHand(fresh);
        if (fresh && mc.getConnection() != null) {
            strokeTick = tick;
            mc.getConnection().send(new tremor.network.TremorNestStrikePayload(id(aim.known), aim.nest.cave, aim.nest.which, aim.tentacle,
                    (float) aim.at));
            // As a hit does, and as the server counts every one of these (tremor.item.Blows#struck, the heart's own): the next
            // takes as much as the swing has come back, and the sword shows it coming back (the owner, 2026-12-08: «при
            // ударе щупалец не видно что меч перезарежается»).
            mc.player.resetAttackStrengthTicker();
        }
    }

    /** The number the server told {@code known} by. */
    private static int id(WorldLairClient.Known known) {
        return WorldLairClient.KNOWN.entrySet().stream().filter(en -> en.getValue() == known).mapToInt(Map.Entry::getKey)
                .findFirst().orElse(0);
    }

    // ---- the roots ----

    /** A loose root of a living nest's tulip the crosshair rests on: its lair, its nest's first strand, which root, how far. */
    private record RootAim(WorldLairClient.Known known, LairNests.Nest first, int root, double distance) {
    }

    /** When the local player's hold on a root began (game time; Long.MIN_VALUE: none); whether it jerked out of their hand since. */
    private static long rootSince = Long.MIN_VALUE;
    private static boolean rootLost;
    /** The root the local player's hold began on (null: none). */
    private static RootAim rootHeld;

    /** Whether {@code p}'s main hand may work at a root: empty, to pull it, or holding the lair's vine, to tie it ({@link NestRoots}). */
    private static boolean rootHand(LocalPlayer p) {
        return p.getMainHandItem().isEmpty() || p.getMainHandItem().is(TremorBlocks.LAIR_VINE_ITEM.get());
    }

    /** The loose root in the rock the crosshair rests on, the nearest within the hand's reach (its lumps out of the floor), or null. */
    private static RootAim rootAim(Minecraft mc) {
        Vec3[] sight = sight(mc);
        double reach = mc.player.blockInteractionRange(), now = mc.level.getGameTime();
        RootAim best = null;
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            LairNests.Nest[] nests = LairNests.cached(known);
            if (nests == null || known.level != mc.level) {
                continue;
            }
            for (LairNests.Nest first : nests) {
                if (first == null || first.which != 0 || !first.loose || first.died != Long.MIN_VALUE || first.tulip == null) {
                    continue;
                }
                for (int i = 0; i < first.tulip.roots.size() / NestRoots.LUMPS; i++) {
                    for (int k = 0; first.rootState[i] == NestRoots.IN && k < NestRoots.LUMPS; k++) {
                        double[] l = NestTulip.rootLump(first, i, k, now);
                        if (l[1] + l[3] / 2 < 0.02) {
                            continue; // under the floor: nothing to take hold of
                        }
                        double t = along(sight[0], sight[1], known.x + first.at[0] + 0.5 + l[0], known.y + first.at[1] + l[1],
                                known.z + first.at[2] + 0.5 + l[2], Math.max(0.2, l[3] * 0.7));
                        if (t >= 0 && t <= reach && (best == null || t < best.distance) && !behind(sight, t, known, first)) {
                            best = new RootAim(known, first, i, t);
                        }
                    }
                }
            }
        }
        return best;
    }

    /**
     * The root worked at now: the one the hold began on, while use stays held, its nest loose and alive and it in the rock,
     * the player within {@link NestRoots#REACH} of it (as the server counts it), wherever the crosshair has gone as its
     * lumps come out toward them; else the one the crosshair rests on.
     */
    private static RootAim rootNow(Minecraft mc) {
        RootAim h = rootHeld;
        if (h == null) {
            return rootAim(mc);
        }
        if (h.known.level == mc.level && h.first.loose && h.first.died == Long.MIN_VALUE && h.first.rootState[h.root] == NestRoots.IN) {
            tremor.core.lair.TulipShape.Lump l = h.first.tulip.roots.get(h.root * NestRoots.LUMPS + NestRoots.LUMPS / 2);
            double dx = h.known.x + h.first.at[0] + 0.5 + l.x() - mc.player.getX(), dz = h.known.z + h.first.at[2] + 0.5 + l.z() - mc.player.getZ();
            double dy = h.known.y + h.first.at[1] + Math.max(0, l.y()) - mc.player.getY();
            if (dx * dx + dy * dy + dz * dz <= NestRoots.REACH * NestRoots.REACH) {
                return h;
            }
        }
        return null; // its hold over (pulled out, tied, drawn back, out of reach): nothing more till use is let go of
    }

    /**
     * Whether the tulip of {@code first} stands between the eye and what lies {@code t} along the sight: the sight passes
     * nearer its middle than its petals reach, below its top, before it gets there (a root on its far side is not to be
     * had through it: go round).
     */
    private static boolean behind(Vec3[] sight, double t, WorldLairClient.Known known, LairNests.Nest first) {
        double mx = known.x + first.at[0] + 0.5, mz = known.z + first.at[2] + 0.5, sx = sight[1].x * t, sz = sight[1].z * t;
        double len = sx * sx + sz * sz, s = len < 1e-9 ? 0 : Math.max(0, Math.min(1, ((mx - sight[0].x) * sx + (mz - sight[0].z) * sz) / len));
        double cx = sight[0].x + sx * s - mx, cz = sight[0].z + sz * s - mz, cy = sight[0].y + sight[1].y * t * s - known.y - first.at[1];
        return s < 0.98 && Math.hypot(cx, cz) < first.tulip.reach() - 0.1 && cy < 1.7;
    }

    /**
     * Each tick, use held with the hand that may work at a root and the crosshair on a loose one: the server told of the
     * hold every other tick ({@code tremor.lair.MainNests#root}). A root that jerks back out of the hand is let go of: use
     * must be let go of before it takes hold again.
     */
    private static void holdRoot(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.screen != null || !mc.options.keyUse.isDown() || p.isSpectator() || !rootHand(p)) {
            rootSince = Long.MIN_VALUE;
            rootHeld = null;
            rootLost = false;
            return;
        }
        RootAim aim = rootLost || WorldLairClient.KNOWN.isEmpty() ? null : rootNow(mc);
        if (aim == null || blocked(mc, aim.distance - 0.15)) {
            return; // nothing in hand, or its hold over: use still kept from the block or the air behind till it is let go of
        }
        long now = mc.level.getGameTime();
        if (rootHeld == null) {
            rootSince = now; // taken hold of
            rootHeld = aim;
        }
        if (aim.first.rootJerk[aim.root] >= rootSince) {
            rootLost = true; // it jerked out of the hand
            return;
        }
        if ((now - rootSince) % 2 == 0 && mc.getConnection() != null) {
            mc.getConnection().send(new tremor.network.TremorNestStrikePayload(id(aim.known), aim.first.cave, aim.root,
                    NestDrag.ROOT, 0));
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
     * The coil's lumps round the legs of {@code e} ({@link #coil}), out over what it wears on its legs: leggings and boots
     * stand off the legs ({@link #LEGGINGS}, {@link #BOOTS}: boots over the lower legs), and the coil goes round over
     * them, never into them. Every client sees the same: what a player wears is told to all. The owner, 2026-12-04:
     * «Чтоб с броней ноги были видно что сплетены и когда игрок висит чтоб в броне тоже ноги видел».
     */
    private static List<double[]> coil(long seed, Entity e) {
        List<double[]> coil = coil(seed);
        double legs = 0, feet = 0;
        if (e instanceof LivingEntity l) {
            legs = l.getItemBySlot(EquipmentSlot.LEGS).getItem() instanceof net.minecraft.world.item.ArmorItem ? LEGGINGS : 0;
            feet = l.getItemBySlot(EquipmentSlot.FEET).getItem() instanceof net.minecraft.world.item.ArmorItem ? BOOTS : 0;
        }
        if (legs == 0 && feet == 0) {
            return coil;
        }
        List<double[]> out = new ArrayList<>(coil.size());
        for (double[] c : coil) {
            double w = Math.max(legs, feet * (1 - smooth((c[1] - 0.28) / 0.12))), f[] = c.clone();
            f[0] = c[0] * (1 + w / 0.29); // the coil's own reach round the legs, across and before them (coilPoint)
            f[2] = c[2] * (1 + w / 0.16);
            out.add(f);
        }
        return out;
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

    /**
     * How far out along its way the strand lies flat on the floor while it holds someone: up to where the wave that
     * raises it into a tentacle has got ({@link #wave}); none once it has run to the nest. The owner, 2026-12-04: «чтоб
     * щупальца которые из лозы превращаются в блоки фантомные, можно наверное сразу всю дорожку преопроборовать в
     * блочный вид».
     */
    static double flatTip(LairNests.Nest nest, double now) {
        double t = now - nest.holdAt;
        return Math.max(0, Math.min(lift(nest, t), wave(nest, t)));
    }

    /** Where along its way the strand lifts off the floor toward the coil {@code t} ticks after the grab. */
    private static double lift(LairNests.Nest nest, double t) {
        return Math.max(0, nest.drag.arc(Math.min(t, nest.drag.end())) - LAND);
    }

    /**
     * The wave that raises the strand into a tentacle, {@code t} ticks after the grab, as far along the way as it has
     * not yet got (its arc): from the legs (the lifted end, {@link #COME} beyond where it lifts off) to the nest over
     * the coiling, as the coil grows; below none once there.
     */
    private static double wave(LairNests.Nest nest, double t) {
        return (nest.drag.from - LAND + COME) * (1 - t / NestDrag.COIL);
    }

    /**
     * The strand risen into a tentacle of lumps (the coil's, the mock's look 2: small, with gaps), from the coil's first
     * lump down to the floor where it lifts off and along its way back to the nest's middle, {@code t} ticks after the
     * grab: {x, y, z, size, yaw, tilt, spin, dark, the arc the wave raises it at, how far it is out of the clump}. Each
     * lump is its own by its place from the legs, so it slides into the nest with the strand as it hauls and sinks
     * into the clump there. Every client the same, of the way and the film's times.
     */
    private static List<double[]> rope(WorldLairClient.Known known, LairNests.Nest nest, Pose body, List<double[]> coil,
                                       double t) {
        double lift = lift(nest, t);
        double[] c0 = body.at(coil.get(0)[0], coil.get(0)[1], coil.get(0)[2]), a = floor(known, nest, lift);
        // The path: the lifted end from the coil down to the floor, ragged and sagging, then along the way to the nest.
        List<double[]> path = new ArrayList<>(); // {x, y, z, wave arc}
        Random random = new Random(nest.seed * 13 + 5);
        double wander = random.nextDouble() * 6.3, len = Math.sqrt(sq(c0[0] - a[0]) + sq(c0[1] - a[1]) + sq(c0[2] - a[2]));
        double ux = (c0[0] - a[0]) / Math.max(1e-6, len), uz = (c0[2] - a[2]) / Math.max(1e-6, len);
        for (int i = 0; i < 8; i++) {
            double v = 1 - i / 8.0, side = 0.08 * Math.sin(Math.PI * v) * Math.sin(wander + 5 * v); // ragged, never straight
            path.add(new double[]{a[0] + (c0[0] - a[0]) * v - uz * side,
                    a[1] + (c0[1] - a[1]) * v - 0.03 * (1 - v) + 0.1 * Math.sin(Math.PI * v), // low at first, lifting
                    a[2] + (c0[2] - a[2]) * v + ux * side, lift + COME * v});
        }
        for (double arc = lift; arc > 0; arc -= 0.25) {
            double[] f = floor(known, nest, arc);
            path.add(new double[]{f[0], f[1], f[2], arc});
        }
        double[] f = floor(known, nest, 0);
        path.add(new double[]{f[0], f[1], f[2], 0});
        // Taut as it hauls: straight between the corners it bends round, off the floor there, never through a block.
        double tension = smooth((t - NestDrag.COIL) / TAUT_OVER);
        List<double[]> taut = tension <= 0 ? path : world(known, NestHaul.taut(known.shape()::air, lair(known, path), LUMP_UP));
        double whole = length(path), pulled = length(taut);
        // The lumps along it from the coil, each its own size and turn by its place, sinking into the clump at its end.
        List<double[]> out = new ArrayList<>();
        Random own = new Random(nest.seed * 29 + 11);
        double phase = own.nextDouble() * 100;
        for (double m = 0; m < whole; ) {
            double size = MOST * (0.85 + 0.3 * own.nextDouble());
            float yaw = own.nextFloat() * 6.283F, tilt = (own.nextFloat() - 0.5F) * 0.7F, spin = own.nextFloat() * 6.283F;
            boolean darker = own.nextDouble() < 0.25;
            double[] pa = at(path, m), pb = tension <= 0 ? pa : at(taut, m), u = {pa[0] + (pb[0] - pa[0]) * tension,
                    pa[1] + (pb[1] - pa[1]) * tension, pa[2] + (pb[2] - pa[2]) * tension};
            // Wavering a little to the sides, alive (not along a ruler), from the legs on.
            double side = WAVER * tension * Math.sin(m * 2.3 + t * 0.21 + phase) * smooth(m / 0.8);
            double[] dir = direction(tension <= 0 ? path : taut, m);
            out.add(new double[]{u[0] - dir[1] * side, u[1], u[2] + dir[0] * side, size, yaw, tilt, spin, darker ? 1 : 0, pa[3],
                    smooth((whole + (pulled - whole) * tension - m) / 0.6), m});
            m += GAP * size;
        }
        return out;
    }

    /** The strand's way {@code arc} along, off the face it lies on as far as a lump of it rests on it (world). */
    private static double[] floor(WorldLairClient.Known known, LairNests.Nest nest, double arc) {
        double[] p = nest.way.along(arc);
        int side = nest.way.face(nest.way.index(arc))[3];
        return new double[]{known.x + p[0] + tremor.core.shape.WebTexels.DX[side] * LUMP_UP,
                known.y + p[1] + tremor.core.shape.WebTexels.DY[side] * LUMP_UP,
                known.z + p[2] + tremor.core.shape.WebTexels.DZ[side] * LUMP_UP};
    }

    /** The point {@code m} along the polyline {@code path} (clamped to it): {x, y, z, its wave arc}. */
    private static double[] at(List<double[]> path, double m) {
        double from = 0;
        for (int i = 1; i < path.size(); i++) {
            double[] p = path.get(i - 1), q = path.get(i);
            double d = dist(p, q);
            if (from + d >= m || i == path.size() - 1) {
                double k = Math.max(0, Math.min(1, (m - from) / Math.max(1e-6, d)));
                return new double[]{p[0] + (q[0] - p[0]) * k, p[1] + (q[1] - p[1]) * k, p[2] + (q[2] - p[2]) * k,
                        p.length > 3 && q.length > 3 ? p[3] + (q[3] - p[3]) * k : 0};
            }
            from += d;
        }
        double[] p = path.get(0);
        return new double[]{p[0], p[1], p[2], p.length > 3 ? p[3] : 0};
    }

    /** The level way along {@code path} at {@code m} along it, of unit length ({x, z}). */
    private static double[] direction(List<double[]> path, double m) {
        double[] a = at(path, Math.max(0, m - 0.1)), b = at(path, m + 0.1);
        double dx = b[0] - a[0], dz = b[2] - a[2], n = Math.max(1e-6, Math.hypot(dx, dz));
        return new double[]{dx / n, dz / n};
    }

    private static double length(List<double[]> path) {
        double whole = 0;
        for (int i = 1; i < path.size(); i++) {
            whole += dist(path.get(i - 1), path.get(i));
        }
        return whole;
    }

    /** World points as the lair's own (from its mouth), and back. */
    private static List<double[]> lair(WorldLairClient.Known known, List<double[]> path) {
        List<double[]> out = new ArrayList<>(path.size());
        for (double[] p : path) {
            out.add(new double[]{p[0] - known.x, p[1] - known.y, p[2] - known.z, p.length > 3 ? p[3] : 0});
        }
        return out;
    }

    private static List<double[]> world(WorldLairClient.Known known, List<double[]> path) {
        List<double[]> out = new ArrayList<>(path.size());
        for (double[] p : path) {
            out.add(new double[]{p[0] + known.x, p[1] + known.y, p[2] + known.z, p.length > 3 ? p[3] : 0});
        }
        return out;
    }

    private static double dist(double[] a, double[] b) {
        return Math.sqrt(sq(b[0] - a[0]) + sq(b[1] - a[1]) + sq(b[2] - a[2]));
    }

    /**
     * The tentacles' lumps for tentacle {@code k} of {@code nest} with the body hung as {@code body}: {x, y, z, size,
     * yaw, tilt, spin, dark, along}, from inside the tulip's open cup behind its heart up and over the heart and the
     * cup's rim to the coil at the feet of the body hung outside it, swaying a little.
     */
    private static List<double[]> tentacle(WorldLairClient.Known known, LairNests.Nest nest, Pose body, Entity e, int k,
                                           double now) {
        double mx = known.x + nest.at[0] + 0.5, my = known.y + nest.at[1], mz = known.z + nest.at[2] + 0.5;
        double hx = body.x - mx, hz = body.z - mz, hn = Math.max(1e-3, Math.hypot(hx, hz));
        hx /= hn;
        hz /= hn;
        double a = Math.atan2(hz, hx) + Math.PI + (k - 1) * 0.75, ox = Math.cos(a), oz = Math.sin(a);
        double[] p0 = {mx + ox * ROOT_OUT, my + ROOT_UP, mz + oz * ROOT_OUT}, p3 = foot(nest, body, e, k);
        double[] p1 = {p0[0] + hx * 0.3, p0[1] + 1.4, p0[2] + hz * 0.3}, p2 = {p3[0] - hx * 0.25, p3[1] + 0.45, p3[2] - hz * 0.25};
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
    private static double[] foot(LairNests.Nest nest, Pose body, Entity e, int k) {
        List<double[]> coil = coil(nest.seed, e);
        double[] c = coil.get(Math.min(coil.size() - 1, 2 + k * coil.size() / 5));
        return body.at(c[0], c[1] * 0.5, c[2]);
    }

    /**
     * The coil round the legs of whoever {@code nest} holds (or let go of a moment ago), the strand's lifted end coming
     * up to it off the floor, and the tentacles from the tulip's cup to the feet: lumps of flesh, each grown in as the front
     * of its growth passes; one struck through comes apart at the cut into two limp pieces ({@link Rope}). Quads.
     */
    static int draw(VertexConsumer out, PoseStack pose, ClientLevel level, WorldLairClient.Known known, LairNests.Nest nest,
                    Vec3 cam, double now) {
        int fallen = ROPES.isEmpty() ? 0 : ropes(out, pose, level, nest, cam, now);
        float pt = (float) (now - Math.floor(now));
        if (nest.phase == MainNest.CLING && nest.way != null) {
            Entity c = level.getEntity(nest.held);
            return fallen + (c == null ? 0 : cling(out, pose, level, known, nest, c, cam, now, pt, -1));
        }
        double[] unclung = UNCLUNG.get(nest);
        if (unclung != null) { // let go: the coil withers on the legs
            Entity c = level.getEntity((int) unclung[0]);
            if (c == null || now - unclung[1] > CLING_WITHER) {
                UNCLUNG.remove(nest);
            } else {
                fallen += cling(out, pose, level, known, nest, c, cam, now, pt, unclung[1]);
            }
        }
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
        List<double[]> coil = coil(nest.seed, e);
        // The strand risen off the floor into a tentacle of lumps from the coil back to the nest, in one wave with the
        // coiling; sinking away once at the nest as the tentacles rise (or shrinking back onto the floor, let go).
        double tr = release != null ? Math.min(t, release.at - nest.holdAt) : t;
        List<double[]> rope = rope(known, nest, body, coil, tr);
        double ropeGone = (t < d.end() ? 1 : 1 - smooth((t - d.end()) / NestDrag.GROW)) * gone, wave = wave(nest, tr);
        // The coil grows turn by turn up the legs as the wave runs; withering from the tip once free.
        double front = Math.min(t, NestDrag.COIL) / NestDrag.COIL * (coil.size() + GROW_OVER);
        BlockState flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState(), dark = TremorBlocks.LAIR_GRIP.get().defaultBlockState();
        var blocks = Minecraft.getInstance().getBlockRenderer();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        int quads = 0;
        int haulHits = NestDrag.hits(nest.hits, NestDrag.HAUL);
        double haulJolt = nest.hitSeen[NestDrag.HAUL] < 0 ? 0 : 0.08 * Math.max(0, 1 - (now - nest.hitSeen[NestDrag.HAUL]) / 6);
        for (double[] l : haulHits >= NestDrag.THROUGH ? List.<double[]>of() : rope) { // torn: its pieces fall (cutHaul)
            double gash = haulHits == 0 ? 0 : Math.exp(-sq((l[10] - nest.haulAt) / 0.25));
            double grown = smooth((l[8] - wave) / RISE_OVER) * l[9] * ropeGone * (1 - 0.45 * gash * haulHits / NestDrag.THROUGH);
            if (grown > 0.01) {
                l[0] += haulJolt * gash * Math.sin(now * 2.1);
                l[1] += haulJolt * gash * 0.5;
                quads += lump(out, pose, level, cell, blocks, l, l[3] * grown,
                        l[7] > 0 || gash * haulHits > NestDrag.THROUGH * 0.3 ? dark : flesh, cam);
            }
        }
        for (int i = 0; i < coil.size(); i++) {
            double grown = smooth((front - i) / GROW_OVER) * gone;
            if (nest.freeAt >= 0) {
                double dies = nest.freeAt + (coil.size() - 1 - i) / (double) coil.size() * 8;
                grown *= 1 - smooth((now - dies) / 4);
            }
            if (grown <= 0.01) {
                continue;
            }
            double[] l = world(body, coil.get(i));
            quads += lump(out, pose, level, cell, blocks, l, l[3] * grown, l[7] > 0 ? dark : flesh, cam);
        }
        // The tentacles, once at the nest: grown from the cup up to the feet, a gash where struck; once through, torn
        // into two pieces as they are drawn this frame, which fall from then on. Squeezing the body (a blow at the heart
        // by someone else) they tighten: swell, darken and shiver along their whole length, and ease back.
        if (t >= d.end()) {
            double up = smooth((t - d.end()) / NestDrag.GROW) * (TENTACLE_LUMPS + GROW_OVER);
            double sq = nest.squeezeAt == Long.MIN_VALUE ? 0 : now - nest.squeezeAt;
            double squeezed = sq < 0 || sq > SQUEEZE_OVER ? 0 : sq < 2 ? smooth(sq / 2) : 1 - smooth((sq - 2) / (SQUEEZE_OVER - 2));
            for (int k = 0; k < NestDrag.TENTACLES; k++) {
                int hits = NestDrag.hits(nest.hits, k);
                double struck = nest.hitSeen[k];
                double jolt = struck < 0 ? 0 : 0.08 * Math.max(0, 1 - (now - struck) / 6);
                boolean cut = nest.cutSeen[k] >= 0;
                if (cut && torn(nest, k)) {
                    continue;
                }
                List<double[]> lumps = tentacle(known, nest, body, e, k, now), apart = cut ? new ArrayList<>() : null;
                LairHints.tentacle(nest, k, lumps, now); // the hint of where to strike it and with what
                for (int i = 0; i < lumps.size(); i++) {
                    double[] l = lumps.get(i);
                    double u = l[8], gash = Math.exp(-sq((u - 0.5) / 0.08));
                    double grown = smooth((up - i) / GROW_OVER) * gone * (1 - 0.45 * gash * hits / NestDrag.THROUGH);
                    if (grown <= 0.01) {
                        continue;
                    }
                    l[0] += jolt * gash * Math.sin(now * 2.1 + k) + 0.035 * squeezed * Math.sin(now * 3.3 + 1.7 * i + k);
                    l[1] += jolt * gash * 0.5;
                    l[2] += 0.035 * squeezed * Math.cos(now * 2.9 + 1.3 * i + k);
                    boolean darker = l[7] > 0 || gash * hits > NestDrag.THROUGH * 0.3 || squeezed > 0.5;
                    double size = l[3] * grown * (1 + 0.22 * squeezed);
                    if (cut) {
                        apart.add(new double[]{l[0], l[1], l[2], size, l[4], l[5], l[6], darker ? 1 : 0, u});
                    } else {
                        quads += lump(out, pose, level, cell, blocks, l, size, darker ? dark : flesh, cam);
                    }
                }
                if (cut) {
                    for (Rope r : tear(known, nest, k, e.getId(), apart, now)) {
                        quads += r.draw(out, pose, level, cell, blocks, cam, now, r.legs ? foot(nest, body, e, k) : null);
                    }
                }
            }
        }
        return quads + fallen;
    }

    // ---- the cling (in a lair's closing: point 13) ----

    /** The line from the strand's tip up to the coil: so many lumps, spread apart as it stretches (each keeps its size). */
    private static final int CLING_LUMPS = 20;
    /** Let go, the coil withers on the legs over so many ticks. */
    private static final double CLING_WITHER = 10;
    /** Clings let go on this client, by nest: {the entity, when}. */
    private static final Map<LairNests.Nest, double[]> UNCLUNG = new HashMap<>();

    /** The body of a player a strand clings to as it stands and moves this frame, upright. */
    private static Pose standing(Entity e, float pt) {
        double yaw = e instanceof LivingEntity l ? Mth.rotLerp(pt, l.yBodyRotO, l.yBodyRot) : e.getYRot();
        return new Pose(Mth.lerp(pt, e.xOld, e.getX()), Mth.lerp(pt, e.yOld, e.getY()), Mth.lerp(pt, e.zOld, e.getZ()), yaw, 0,
                0, 0, 0);
    }

    /**
     * The lumps of the clinging strand from its tip on the floor where it caught them up to the coil's lowest lump, as
     * drawn now ({x, y, z, size, yaw, tilt, spin, dark, u from the tip}): sagging while slack, straight and thinning a
     * little as they run from it; grown in from the tip over the first ticks.
     */
    private static List<double[]> clingLine(WorldLairClient.Known known, LairNests.Nest nest, Pose body, List<double[]> coil,
                                            double t) {
        double[] tip = nest.way.point(nest.tip), b = world(body, coil.get(0));
        double[] a = {known.x + tip[0], known.y + tip[1] + LUMP_UP, known.z + tip[2]};
        double len = dist(a, b), taut = smooth(len / tremor.core.lair.MainNest.TEAR);
        Random random = new Random(nest.seed * 37 + nest.holdAt);
        List<double[]> out = new ArrayList<>(CLING_LUMPS);
        for (int i = 0; i < CLING_LUMPS; i++) {
            double u = (i + 0.5) / CLING_LUMPS, sag = 0.3 * (1 - taut) * Math.sin(Math.PI * u);
            double size = MOST * (0.85 + 0.3 * random.nextDouble()) * (1 - 0.3 * taut);
            double grown = smooth((t * 2.5 - i) / 2.5);
            out.add(new double[]{a[0] + (b[0] - a[0]) * u, Math.max(a[1], a[1] + (b[1] - a[1]) * u - sag), a[2] + (b[2] - a[2]) * u,
                    size * grown, 360 * random.nextDouble(), 40 * random.nextDouble(), 360 * random.nextDouble(),
                    random.nextInt(4) == 0 ? 1 : 0, u});
        }
        return out;
    }

    /**
     * A strand clinging to {@code e}'s legs in the closing: its line from the tip and the coil round the legs, grown in as
     * the film's coil is; let go at {@code goneAt} (below 0: not), only the coil, withering from its top.
     */
    private static int cling(VertexConsumer out, PoseStack pose, ClientLevel level, WorldLairClient.Known known,
                             LairNests.Nest nest, Entity e, Vec3 cam, double now, float pt, double goneAt) {
        double t = now - nest.holdAt;
        Pose body = standing(e, pt);
        List<double[]> coil = coil(nest.seed, e);
        BlockState flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState(), dark = TremorBlocks.LAIR_GRIP.get().defaultBlockState();
        var blocks = Minecraft.getInstance().getBlockRenderer();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        int quads = 0;
        if (goneAt < 0) {
            for (double[] l : clingLine(known, nest, body, coil, t)) {
                if (l[3] > 0.004) {
                    quads += lump(out, pose, level, cell, blocks, l, l[3], l[7] > 0 ? dark : flesh, cam);
                }
            }
        }
        double front = Math.min(t, NestDrag.COIL) / NestDrag.COIL * (coil.size() + GROW_OVER);
        for (int i = 0; i < coil.size(); i++) {
            double grown = smooth((front - i) / GROW_OVER);
            if (goneAt >= 0) {
                grown *= 1 - smooth((now - goneAt - (coil.size() - 1 - i) / (double) coil.size() * 6) / 4);
            }
            if (grown > 0.01) {
                double[] l = world(body, coil.get(i));
                quads += lump(out, pose, level, cell, blocks, l, l[3] * grown, l[7] > 0 ? dark : flesh, cam);
            }
        }
        return quads;
    }

    /**
     * Told the strand clinging to someone has let them go (torn off or cut through): its line falls apart there as this
     * client draws it now, in two pieces that fall and dry as a cut tentacle's do, and the coil withers on the legs.
     */
    static void unclung(WorldLairClient.Known known, LairNests.Nest nest, double now) {
        ClientLevel level = Minecraft.getInstance().level;
        Entity e = level == null || nest.way == null ? null : level.getEntity(nest.held);
        if (e == null) {
            return;
        }
        List<double[]> line = clingLine(known, nest, standing(e, 1), coil(nest.seed, e), now - nest.holdAt);
        int half = line.size() / 2;
        ROPES.add(new Rope(known, nest, NestDrag.HAUL, e.getId(), false, new ArrayList<>(line.subList(0, half)), now));
        ROPES.add(new Rope(known, nest, NestDrag.HAUL, e.getId(), false, new ArrayList<>(line.subList(half, line.size())), now));
        UNCLUNG.put(nest, new double[]{e.getId(), now});
    }

    /** A lump of {@code look} (0 flesh, 1 darker, 2 lit) at {@code l} ({x, y, z, size, yaw, tilt, spin}), {@code size} big. Quads. */
    static int lump(VertexConsumer out, PoseStack pose, ClientLevel level, double[] l, double size, int look, Vec3 cam) {
        BlockState state = look == 2 ? TremorBlocks.LAIR_VEIN.get().defaultBlockState().setValue(tremor.block.LairVeinBlock.PULSE, 1)
                : look == 1 ? TremorBlocks.LAIR_GRIP.get().defaultBlockState() : TremorBlocks.LAIR_VEIN.get().defaultBlockState();
        return size <= 0.01 ? 0 : lump(out, pose, level, LUMP_CELL, Minecraft.getInstance().getBlockRenderer(), l, size, state, cam);
    }

    private static final BlockPos.MutableBlockPos LUMP_CELL = new BlockPos.MutableBlockPos();

    /**
     * Snake {@code i} of the tulip of {@code first} cut through, its lumps {@code lumps} as drawn now: torn at the cut into
     * two limp pieces as a tentacle is, the one on its root held there, the head's falling free; both dry and die away.
     */
    static void tearSnake(WorldLairClient.Known known, LairNests.Nest first, int i, List<double[]> lumps, double now) {
        int cut = 0;
        while (cut < lumps.size() && lumps.get(cut)[8] < 0.5) {
            cut++;
        }
        List<double[]> root = new ArrayList<>(), head = new ArrayList<>();
        for (int j = 0; j < lumps.size(); j++) {
            double[] l = lumps.get(j);
            double[] piece = {l[0], l[1], l[2], l[3], l[4], l[5], l[6], l[7] > 0 ? 1 : 0, l[8]};
            (j < cut ? root : head).add(piece);
        }
        if (root.size() >= 2) {
            ROPES.add(new Rope(known, first, NestDrag.SNAKE + i, -1, false, root, now));
        }
        if (head.size() >= 2) {
            ROPES.add(new Rope(known, first, NestDrag.SNAKE + i, -1, true, head, now)); // nobody holds it: it falls at once
        }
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
            double[] hold = !legs ? root : body == null ? null : foot(nest, body, level.getEntity(entity), k);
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
            double[] dome = NestTulip.dome(known, nest);
            double dx = x[i] - cx, dy = Math.max(0, y[i] - cy), dz = z[i] - cz, wide = dome[0] + h, high = dome[1] + h;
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

    /**
     * The strand of {@code nest} hauling someone struck through {@code at} blocks from their legs along it: torn there into
     * two limp pieces of its lumps as this client draws it now (point 4's): the one on the nest flops onto the floor from
     * the clump, the one on the legs falls from them as they are let go; both dry and die away.
     */
    static void cutHaul(WorldLairClient.Known known, LairNests.Nest nest, double at, double now) {
        ClientLevel level = Minecraft.getInstance().level;
        Entity e = level == null ? null : level.getEntity(nest.held);
        if (e == null) {
            return;
        }
        List<double[]> rope = rope(known, nest, pose(known, nest, e, now, 1, true), coil(nest.seed, e), now - nest.holdAt);
        double end = rope.isEmpty() ? 0 : rope.get(rope.size() - 1)[10];
        List<double[]> legs = new ArrayList<>(), root = new ArrayList<>();
        for (double[] l : rope) { // from the legs on
            if (l[9] < 0.05) {
                continue; // in the clump
            }
            double[] piece = {l[0], l[1], l[2], l[3] * l[9], l[4], l[5], l[6], l[7], 0};
            if (l[10] <= at) {
                piece[8] = 0.5 + 0.5 * (at - l[10]) / Math.max(1e-3, at);
                legs.add(0, piece); // from the cut to the legs
            } else {
                piece[8] = 0.5 - 0.5 * (l[10] - at) / Math.max(1e-3, end - at);
                root.add(0, piece); // from the clump to the cut
            }
        }
        if (legs.size() >= 2) {
            ROPES.add(new Rope(known, nest, NestDrag.HAUL, e.getId(), true, legs, now));
        }
        if (root.size() >= 2) {
            ROPES.add(new Rope(known, nest, NestDrag.HAUL, e.getId(), false, root, now));
        }
    }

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
            quads += r.draw(out, pose, level, cell, blocks, cam, now, body == null ? null : foot(nest, body, level.getEntity(r.entity), r.k));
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
     * would see them: the body drawn as others see it); {@code cam-at-x,y,z} the same from just there (world);
     * {@code cam-at-x,y,z,tx,ty,tz} from there looking at (tx, ty, tz); {@code cam-off} back to the player's own; {@code aim-k} their look
     * turned to tentacle k; {@code look-yaw,pitch} turned by so much more (degrees), as a mouse would; {@code body-side,nod}
     * turned to so far aside and toward the head (less than none: toward the feet) of the held body's front, as a mouse
     * would, kept there in the body as it moves for 24 ticks or so many more ({@code body-side,nod,ticks}; degrees; the
     * film's bounds stop it).
     */
    public static String dev(String what) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            return "probe: no player";
        }
        heartLook = null;
        snakeLook = null;
        tentacleLook = -1;
        if (what.equals("cam-off")) {
            watch = null;
            return "probe: the player's own view";
        }
        if (what.equals("aim-haul")) { // the look kept on the strand hauling someone else, as a hand on the mouse would
            haulAim = 12;
            return "probe: the look kept on the hauling strand";
        }
        if (what.equals("aim-cling")) { // the look turned down to the coil of a strand clinging to their own legs
            for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
                LairNests.Nest[] nests = LairNests.cached(known);
                for (int c = 0; nests != null && c < nests.length; c++) {
                    LairNests.Nest nest = nests[c];
                    if (nest != null && nest.phase == MainNest.CLING && nest.held == p.getId()) {
                        List<double[]> coil = coil(nest.seed, p);
                        turn = angles(sight(mc)[0], world(standing(p, 1), coil.get(coil.size() / 2)));
                        turnLeft = 4;
                        turnHold = 10;
                        return "probe: the look turned to the coil clinging to the legs";
                    }
                }
            }
            return "probe: nothing clings";
        }
        if (what.equals("aim-heart")) { // the look turned to the heart of the nearest main nest
            double[] best = null;
            for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
                LairNests.Nest[] nests = LairNests.cached(known);
                for (int c = 0; nests != null && c < nests.length; c += MainNest.STRANDS) {
                    if (nests[c] != null) {
                        double[] h = {known.x + nests[c].at[0] + 0.5, known.y + nests[c].at[1]
                                + (nests[c].tulip == null ? tremor.core.lair.NestHeart.UP : nests[c].tulip.heartUp()),
                                known.z + nests[c].at[2] + 0.5};
                        if (best == null || p.distanceToSqr(h[0], h[1], h[2]) < p.distanceToSqr(best[0], best[1], best[2])) {
                            best = h;
                        }
                    }
                }
            }
            if (best == null) {
                return "probe: no main nest known";
            }
            turn = angles(sight(mc)[0], best);
            heartLook = best;
            turnLeft = 4;
            turnHold = 16;
            return String.format(java.util.Locale.ROOT, "probe: the look turned to the heart at %.1f %.1f %.1f", best[0], best[1], best[2]);
        }
        if (what.equals("breath-scan")) { // from how much of the way round the nearest living tulip a line from an eye to its heart passes between its petals as drawn now
            LairNests.Nest near = null;
            double[] mid = null;
            for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
                LairNests.Nest[] nests = LairNests.cached(known);
                for (int c = 0; nests != null && c < nests.length; c += MainNest.STRANDS) {
                    LairNests.Nest first = nests[c];
                    double[] m = first == null ? null : new double[]{known.x + first.at[0] + 0.5, known.y + first.at[1], known.z + first.at[2] + 0.5};
                    if (m != null && first.tulip != null && first.died == Long.MIN_VALUE && first.tulip.boxed > 0
                            && (mid == null || p.distanceToSqr(m[0], m[1], m[2]) < p.distanceToSqr(mid[0], mid[1], mid[2]))) {
                        near = first;
                        mid = m;
                    }
                }
            }
            if (near == null) {
                return "probe: no living tulip drawn";
            }
            NestTulip.State st = near.tulip;
            // Its middle or its top seen from an eye so far off all round (the rim: as near as its cup lets a body come).
            double rim = Minecraft.getInstance().player.getBbWidth() / 2 + st.reach() + 0.02;
            StringBuilder out = new StringBuilder(String.format(java.util.Locale.ROOT, "probe: its heart seen between its petals"
                    + " (breath %.2f, parted %.2f, clenched %.2f, calm %.2f, heart %.2f up, the rim %.2f off), degrees round of 360:",
                    st.breath, st.part, st.clench, st.calm, st.heartUp(), rim));
            for (double far : new double[]{3.0, 1.5, rim}) {
                for (double eyeUp : new double[]{1.62, 1.27}) {
                    int seen = 0;
                    for (int d = 0; d < 360; d++) {
                        double b = Math.toRadians(d), ex = mid[0] + far * Math.cos(b), ez = mid[2] + far * Math.sin(b);
                        seen += st.clear(ex, mid[1] + eyeUp, ez, mid[0], mid[1] + st.heartUp(), mid[2])
                                || st.clear(ex, mid[1] + eyeUp, ez, mid[0], mid[1] + st.heartUp() + 0.11, mid[2]) ? 1 : 0;
                    }
                    out.append(String.format(java.util.Locale.ROOT, " %.2f blocks off, eye %.2f up: %d;", far, eyeUp, seen));
                }
            }
            return out.toString();
        }
        if (what.equals("gap-scan")) { // how far round from where each strand out leaves the nearest ajar tulip a line from an eye to its heart passes between its petals as drawn
            for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
                LairNests.Nest[] nests = LairNests.cached(known);
                for (int c = 0; nests != null && c < nests.length; c += MainNest.STRANDS) {
                    LairNests.Nest first = nests[c];
                    if (first == null || first.tulip == null || !first.tulip.ajar() || first.tulip.boxed == 0) {
                        continue;
                    }
                    double mx = known.x + first.at[0] + 0.5, my = known.y + first.at[1], mz = known.z + first.at[2] + 0.5;
                    StringBuilder out = new StringBuilder("probe: the stroke line to the heart clear between the petals (degrees round from each gap's middle)");
                    for (double g : first.tulip.gaps) {
                        out.append(String.format(java.util.Locale.ROOT, "; the gap at %.0f:", Math.toDegrees(g)));
                        for (double far : new double[]{2.0, 3.0}) {
                            for (double eyeUp : new double[]{1.62, 1.27}) {
                                int lo = 1, hi = -1;
                                for (int d = -90; d <= 90; d++) {
                                    double b = g + Math.toRadians(d);
                                    if (first.tulip.clear(mx + far * Math.cos(b), my + eyeUp, mz + far * Math.sin(b), mx,
                                            my + first.tulip.heartUp(), mz)) {
                                        lo = Math.min(lo, d);
                                        hi = Math.max(hi, d);
                                    }
                                }
                                out.append(String.format(java.util.Locale.ROOT, " %.0f blocks off, eye %.2f up: %s;", far, eyeUp,
                                        hi < lo ? "nowhere" : lo + " to " + hi));
                            }
                        }
                    }
                    return out.toString();
                }
            }
            return "probe: no ajar tulip drawn";
        }
        if (what.startsWith("gap-")) { // stands by the nearest ajar tulip so many degrees round from its first gap's middle, 2.3 blocks out, facing its heart
            double deg = Double.parseDouble(what.substring(4));
            for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
                LairNests.Nest[] nests = LairNests.cached(known);
                for (int c = 0; nests != null && c < nests.length; c += MainNest.STRANDS) {
                    LairNests.Nest first = nests[c];
                    if (first == null || first.tulip == null || first.tulip.gaps.length == 0) {
                        continue;
                    }
                    double b = first.tulip.gaps[0] + Math.toRadians(deg), mx = known.x + first.at[0] + 0.5, mz = known.z + first.at[2] + 0.5;
                    double y = known.y + first.at[1], x = mx + 2.3 * Math.cos(b), z = mz + 2.3 * Math.sin(b);
                    mc.player.connection.sendCommand(String.format(java.util.Locale.ROOT, "tp @s %.2f %.2f %.2f facing %.2f %.2f %.2f",
                            x, y, z, mx, y + first.tulip.heartUp(), mz));
                    return String.format(java.util.Locale.ROOT, "probe: stood %.0f degrees round from the gap at %.0f, at %.2f %.2f %.2f",
                            deg, Math.toDegrees(first.tulip.gaps[0]), x, y, z);
                }
            }
            return "probe: no tulip with a gap";
        }
        if (what.startsWith("aim-root-")) { // the look turned to root n of the nearest main nest (its middle lump as drawn), kept on it
            int n = Integer.parseInt(what.substring(9));
            double[] best = null;
            double now = mc.level.getGameTime();
            for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
                LairNests.Nest[] nests = LairNests.cached(known);
                for (int c = 0; nests != null && c < nests.length; c += MainNest.STRANDS) {
                    if (nests[c] != null && nests[c].tulip != null && n < nests[c].tulip.roots.size() / NestRoots.LUMPS) {
                        double[] l = NestTulip.rootLump(nests[c], n, 2, now);
                        double[] at = {known.x + nests[c].at[0] + 0.5 + l[0], known.y + nests[c].at[1] + Math.max(0.05, l[1]),
                                known.z + nests[c].at[2] + 0.5 + l[2]};
                        if (best == null || p.distanceToSqr(at[0], at[1], at[2]) < p.distanceToSqr(best[0], best[1], best[2])) {
                            best = at;
                        }
                    }
                }
            }
            if (best == null) {
                return "probe: no root known";
            }
            turn = angles(sight(mc)[0], best);
            heartLook = best; // kept on that point from the eye as it moves
            turnLeft = 4;
            turnHold = 16;
            return String.format(java.util.Locale.ROOT, "probe: the look turned to root %d at %.1f %.1f %.1f", n, best[0], best[1], best[2]);
        }
        if (what.equals("aim-player")) { // the look turned to the nearest other player's own body (where they are hit)
            Entity best = null;
            for (Entity e : mc.level.players()) {
                if (e != p && (best == null || e.distanceToSqr(p) < best.distanceToSqr(p))) {
                    best = e;
                }
            }
            if (best == null) {
                return "probe: no other player";
            }
            turn = angles(p.getEyePosition(), new double[]{best.getX(), best.getY() + best.getBbHeight() * 0.5, best.getZ()});
            turnLeft = 4;
            turnHold = 6;
            return "probe: the look turned to " + best.getName().getString();
        }
        if (what.startsWith("aim-snake")) { // the look turned to snake n of the nearest open tulip (aim-snake: the one striking, else the first up; aim-snake-near: the nearest; aim-snake-reel: the one parried)
            double now = mc.level.getGameTime();
            for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
                LairNests.Nest[] nests = LairNests.cached(known);
                for (int c = 0; nests != null && c < nests.length; c += MainNest.STRANDS) {
                    LairNests.Nest first = nests[c];
                    if (first == null || first.opened == Long.MIN_VALUE) {
                        continue;
                    }
                    String which = what.length() > 10 ? what.substring(10) : "";
                    int pick = which.isEmpty() || which.equals("near") || which.equals("reel") ? -1 : Integer.parseInt(which);
                    for (int i = 0; which.equals("reel") && i < tremor.core.lair.NestSnake.SNAKES; i++) {
                        if (!NestSnakes.cut(first, i) && first.snakeReel[i] != Long.MIN_VALUE
                                && now - first.snakeReel[i] < tremor.core.lair.NestSnake.REELS) {
                            pick = i; // the one parried, reeling
                        }
                    }
                    double nearest = Double.MAX_VALUE;
                    for (int i = 0; which.equals("near") && i < tremor.core.lair.NestSnake.SNAKES; i++) {
                        List<double[]> lumps = NestSnakes.cut(first, i) ? List.of() : NestSnakes.lumps(mc.level, known, first, i, now);
                        if (!lumps.isEmpty()) {
                            double[] h = lumps.get(lumps.size() - 1);
                            double d = p.distanceToSqr(h[0], h[1], h[2]);
                            if (d < nearest) {
                                nearest = d;
                                pick = i;
                            }
                        }
                    }
                    for (int i = 0; pick < 0 && i < tremor.core.lair.NestSnake.SNAKES; i++) {
                        if (!NestSnakes.cut(first, i) && first.snakeAt[i] != Long.MIN_VALUE) {
                            pick = i;
                        }
                    }
                    for (int i = 0; pick < 0 && i < tremor.core.lair.NestSnake.SNAKES; i++) {
                        if (!NestSnakes.cut(first, i)) {
                            pick = i;
                        }
                    }
                    if (pick < 0) {
                        continue;
                    }
                    List<double[]> lumps = NestSnakes.lumps(mc.level, known, first, pick, now);
                    if (lumps.isEmpty()) {
                        continue;
                    }
                    double[] l = lumps.get(lumps.size() * 3 / 4);
                    turn = angles(sight(mc)[0], l);
                    snakeLook = new SnakeLook(known, first, pick); // kept on it as it sways and strikes
                    turnLeft = 3;
                    turnHold = 16;
                    return String.format(java.util.Locale.ROOT, "probe: the look turned to snake %d at %.1f %.1f %.1f", pick, l[0], l[1], l[2]);
                }
            }
            return "probe: no snake up";
        }
        if (what.startsWith("fov-")) { // the field of view slider, for stills at 70, 90, 110
            mc.options.fov().set(Integer.parseInt(what.substring(4)));
            return "probe: field of view " + mc.options.fov().get();
        }
        bodyLook = null;
        if (what.startsWith("aim-")) { // aim-k: tentacle k; aim-next: the first not cut through
            Held h = held(p.getId());
            if (h == null) {
                return "probe: not held";
            }
            int k = 0;
            if (what.equals("aim-next")) {
                while (k < NestDrag.TENTACLES - 1 && NestDrag.hits(h.nest.hits, k) >= NestDrag.THROUGH) {
                    k++;
                }
            } else {
                k = Integer.parseInt(what.substring(4));
            }
            double now = mc.level.getGameTime();
            // As the stroke finds it (NestHold#aim): the body as drawn, swinging where it was struck.
            double[] l = tentacle(h.known, h.nest, pose(h.known, h.nest, p, now, 1, true), p, k, now).get((int) (0.4 * TENTACLE_LUMPS));
            Vec3 eye = sight(mc)[0]; // as the stroke looks: from the film's eyes in first person
            turn = angles(eye, l);
            turnLeft = 6;
            turnHold = 12;
            tentacleLook = k; // kept on it as the body swings
            return String.format(java.util.Locale.ROOT, "probe: the look turned to tentacle %d at %.1f %.1f %.1f", k, l[0], l[1], l[2]);
        }
        if (what.startsWith("look-")) { // turned by so much more as a mouse would, over 8 ticks
            String[] by = what.substring(5).split(",");
            turn = new double[]{p.getYRot() + Double.parseDouble(by[0]), Mth.clamp(p.getXRot() + Double.parseDouble(by[1]), -90, 90)};
            turnLeft = 8;
            turnHold = 0;
            return "probe: the look turned by " + by[0] + ", " + by[1];
        }
        if (what.startsWith("body-")) { // turned so far aside and toward the head (less than none: the feet) of the body's front
            String[] by = what.substring(5).split(",");
            Pose body = pose(p, mc.level.getGameTime(), 1, false);
            if (body == null) {
                return "probe: not held";
            }
            bodyLook = new double[]{Double.parseDouble(by[0]), Double.parseDouble(by[1])};
            turn = bodyAim(p, body);
            turnLeft = 8;
            turnHold = by.length > 2 ? Integer.parseInt(by[2]) : 24;
            return "probe: the look turned to " + by[0] + ", " + by[1] + " of the body's front";
        }
        if (what.startsWith("cam-at-")) { // a still camera just there (world), side on to a step; looking at a point of its own if given
            String[] at = what.substring(7).split(",");
            watch = new double[at.length >= 6 ? 6 : 3];
            for (int i = 0; i < watch.length; i++) {
                watch[i] = Double.parseDouble(at[i]);
            }
            return "probe: the film watched from " + what.substring(7);
        }
        if (!what.equals("cam-other") && !what.equals("cam-near")) {
            throw new IllegalArgumentException("nestgrab-cam-other|cam-at-x,y,z|cam-off|aim-k|look-yaw,pitch|body-side,nod|fov-n");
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
        boolean near = what.equals("cam-near");
        watchY = near ? 0.3 : 0.9; // near: at the bound feet, close (the coil over boots and leggings)
        double k = near ? 0 : Math.max(0, n - NestDrag.HANG_OFF) / 2 / n; // halfway between where they stand and where they will hang
        Vec3 mid = new Vec3(p.getX() + dx * k, p.getEyeY(), p.getZ() + dz * k);
        Vec3 pick = null;
        for (double sign : new double[]{1, -1}) {
            for (double far = near ? 1.6 : 3; far >= (near ? 1.2 : 2) && pick == null; far -= near ? 0.2 : 0.5) {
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

    /** The lump of a strand hauling someone else nearest {@code m} blocks from their legs along it (world), or null. */
    private static double[] haulAt(Minecraft mc, double m) {
        double now = mc.level.getGameTime();
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            LairNests.Nest[] nests = LairNests.cached(known);
            for (int c = 0; nests != null && c < nests.length; c++) {
                LairNests.Nest nest = nests[c];
                Entity e = nest == null || nest.phase != MainNest.HOLD || nest.drag == null || nest.haul == null ? null
                        : mc.level.getEntity(nest.held);
                if (e == null || e == mc.player || now - nest.holdAt >= nest.drag.end()) {
                    continue;
                }
                double[] best = null;
                for (double[] l : rope(known, nest, pose(known, nest, e, now, 1, true), coil(nest.seed, e), now - nest.holdAt)) {
                    if (l[9] > 0.5 && (best == null || Math.abs(l[10] - m) < Math.abs(best[10] - m))) {
                        best = l;
                    }
                }
                if (best != null) {
                    return best;
                }
            }
        }
        return null;
    }

    /** The turn and nod of a look {@link #bodyLook} of {@code body}'s front, near the player's own turn. */
    private static double[] bodyAim(LocalPlayer p, Pose body) {
        double side = Math.toRadians(bodyLook[0]), nod = Math.toRadians(bodyLook[1]);
        Vector3f v = new Vector3f((float) Math.sin(side), (float) (Math.cos(side) * Math.sin(nod)),
                (float) (-Math.cos(side) * Math.cos(nod))).rotate(body.turn());
        return new double[]{p.getYRot() + Mth.wrapDegrees(Math.toDegrees(Math.atan2(-v.x, v.z)) - p.getYRot()),
                -Math.toDegrees(Math.asin(Mth.clamp(v.y, -1, 1)))};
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
        drawingOwn = false;
        bodyLook = null;
        seen = null;
        seenFor = Long.MIN_VALUE;
        RELEASED.clear();
        PUSHED.clear();
        GRABBED.clear();
        ROPES.clear();
    }
}
