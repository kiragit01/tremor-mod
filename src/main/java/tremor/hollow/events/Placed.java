package tremor.hollow.events;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import tremor.hollow.HollowEntities;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.SurfacePath;

/**
 * One event laid in a level of the hollow: its parts, the cells of rock its parts lie on (the hollow's moving walls
 * leave them be), where along its way its sense and its answer are (the debug walks and the films stand by them). Each
 * kind is its own class with its own laying and rules; what is drawn is its parts' ({@link HollowPart}) and the blocks
 * it sets. Server thread.
 */
abstract class Placed {
    /** The families of the look, as the owner picked them for the parts (2026-11-27): the web, and flesh for a plug. */
    static final int WEB = 0, FLESH = 1;
    final EventKind kind;
    final List<HollowPart> parts = new ArrayList<>();
    /** Blocks of rock its parts lie on: the walls are not moved there. */
    final LongSet held = new LongOpenHashSet();
    /** The way it lies on, and the steps of it where its sense and its answer are. */
    List<BlockPos> path = List.of();
    int senseStep, answerStep;
    /** The points of its sense and of its answer, to face. */
    Vec3 sense = Vec3.ZERO, answer = Vec3.ZERO;
    /** Where it was laid, for the log and the status. */
    String where = "";
    /** A test's walk through has been by it ({@link Walkthrough}). */
    boolean walked;
    /** Its longest tick so far (nanoseconds), for the status. */
    long worstNanos;
    /** More points the films face by name ({@code /tremor hollow events face <n> <name>}): a root, an edge... */
    final java.util.Map<String, Vec3> points = new java.util.LinkedHashMap<>();

    /** Test only: the cells of a dug way past its mouth (the answer's step) to where its piece is struck, in order. */
    List<Vec3> walk = List.of();

    /** The step of its way each named point is by (a point not named here: the answer's step). */
    final java.util.Map<String, Integer> steps = new java.util.HashMap<>();

    /** The step of its way the point named {@code name} is by. */
    int stepOf(String name) {
        return name.equals("sense") ? senseStep : steps.getOrDefault(name, answerStep);
    }

    /** The point named {@code name}: {@code sense}, {@code answer} or one of {@link #points}; null if none. */
    Vec3 point(String name) {
        return name.equals("sense") ? sense : name.equals("answer") ? answer : points.get(name);
    }

    Placed(EventKind kind) {
        this.kind = kind;
    }

    /** The seconds it adds to the hollow's clock: its kind's, unless its own place says otherwise. */
    double seconds() {
        return kind.seconds;
    }

    /** Every tick of the level while it runs, {@code now} its game time. */
    void tick(ServerLevel level, ServerPlayer player, long now) {
    }

    /** A noise of the player at {@code at} as loud as {@code loudness} reached the ground (0: a sneaking step). */
    void noise(ServerLevel level, Vec3 at, double loudness, long now) {
    }

    /** Its ear, if it has one. */
    Ear ear() {
        return null;
    }

    /** Whether it holds the heart at {@code pos} so that it cannot be broken. */
    boolean holdsHeart(BlockPos pos) {
        return false;
    }

    /** The heart at {@code pos} was broken: whether the time a heart gives is held back for now. */
    boolean heartBroken(ServerLevel level, BlockPos pos, long now) {
        return false;
    }

    /** The level ended: what it laid goes. */
    void end(ServerLevel level) {
        parts.forEach(Entity::discard);
        parts.clear();
    }

    String describe() {
        return kind.id() + " " + where;
    }

    // ---- laying ----

    /** A part of {@code kind} and {@code family} told {@code geom}, at {@code at}, added to the level and kept. */
    HollowPart add(ServerLevel level, int kind, int family, CompoundTag geom, Vec3 at) {
        HollowPart part = HollowEntities.PART.get().create(level);
        part.set(kind, family, geom, at);
        level.addFreshEntity(part);
        parts.add(part);
        return part;
    }

    /** The cells {@code cells} ({@code x, y, z} of each) are kept open by the level, as its ways are. */
    static void keepOpen(Ways ways, int[] cells) {
        for (int i = 0; i + 2 < cells.length; i += 3) {
            ways.open.add(BlockPos.asLong(cells[i], cells[i + 1], cells[i + 2]));
        }
    }

    /** A plug of flesh over {@code cells} across {@code heading}, shut; the answer to face is its middle. */
    HollowPart plug(ServerLevel level, int[] cells, net.minecraft.core.Direction heading, long seed) {
        CompoundTag geom = new CompoundTag();
        geom.putIntArray("cells", cells);
        geom.putInt("way", heading.get3DDataValue());
        geom.putLong("seed", seed);
        HollowPart plug = add(level, HollowPart.PLUG, FLESH, geom, tremor.hollow.parts.HollowParts.middle(cells));
        answer = tremor.hollow.parts.HollowParts.middle(cells);
        for (int i = 0; i + 2 < cells.length; i += 3) { // no moving wall takes or leaves the rock its blocks come out of
            for (net.minecraft.core.Direction side : net.minecraft.core.Direction.values()) {
                held.add(BlockPos.asLong(cells[i] + side.getStepX(), cells[i + 1] + side.getStepY(), cells[i + 2] + side.getStepZ()));
            }
        }
        return plug;
    }

    /** The rock under each of {@code faces} is held, and every block within one of it: a cord's smear lies round it. */
    void hold(long[] faces) {
        for (long face : faces) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        held.add(BlockPos.asLong(SurfacePath.x(face) + dx, SurfacePath.y(face) + dy, SurfacePath.z(face) + dz));
                    }
                }
            }
        }
    }

    /**
     * The telling of a cord over {@code faces} from texel ({@code cu}, {@code cv}) of the first face to {@code end}
     * on the last: its faces, its ends, its line's length; {@code into} gets the line's first point.
     */
    static CompoundTag cord(long[] faces, double cu, double cv, double[] end, long seed, double[] into) {
        double[] line = SurfacePath.line(faces, SurfacePath.point(faces[0], cu, cv), end, seed);
        CompoundTag geom = new CompoundTag();
        geom.putLong("face", faces[0]);
        geom.putDouble("cu", cu);
        geom.putDouble("cv", cv);
        geom.putLongArray("cord", faces);
        geom.putDouble("ex", end[0]);
        geom.putDouble("ey", end[1]);
        geom.putDouble("ez", end[2]);
        geom.putDouble("length", SurfacePath.length(line));
        geom.putLong("seed", seed);
        geom.putDouble("swell", 1.8); // thicker and thinner along it, as a living thing
        if (into != null) {
            into[0] = line[0];
            into[1] = line[1];
            into[2] = line[2];
        }
        return geom;
    }

    /**
     * The faces of a cord from {@code from} to {@code to} wandering its own way by {@code seed} ({@link #wander}: over
     * the rock across planes, never a straight line along a wall; the owner, 2026-11-28: every cord alive and each time
     * a new weave), no longer than {@code most} faces; failing that the plain way ({@link SurfacePath#find}); null if
     * neither is found within {@code reach}.
     */
    static long[] wandering(Ways ways, long from, long to, int reach, int most, long seed) {
        long[] faces = SurfacePath.find(ways.rock, from, to, reach + 2, face -> wander(face, seed));
        return faces != null && faces.length <= most ? faces : SurfacePath.find(ways.rock, from, to, reach);
    }

    /**
     * What lying on {@code face} costs a cord more (or less) than the plain way: a field of noise of its own, so that
     * the cheapest way meanders, and the floor and the roof made cheaper, so that it crosses planes.
     */
    static double wander(long face, long seed) {
        int side = SurfacePath.side(face);
        long h = (SurfacePath.x(face) * 0x9E3779B97F4A7C15L) ^ (SurfacePath.y(face) * 0xC2B2AE3D27D4EB4FL + side)
                ^ (SurfacePath.z(face) * 0x165667B19E3779F9L) ^ seed;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        double noise = (h >>> 11) * 0x1.0p-53;
        return 3.2 * noise - (side == 1 ? 5 : side == 0 ? 1.5 : 0);
    }

    /** The damage type of a bite of a mouth in the floor ({@code data/tremor/damage_type/floor_bite.json}). */
    static final net.minecraft.resources.ResourceKey<net.minecraft.world.damagesource.DamageType> FLOOR_BITE =
            net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DAMAGE_TYPE,
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(tremor.Tremor.MODID, "floor_bite"));

    /** The mouth in the floor at {@code at} bites {@code player}: the hurt and its sound; nothing moves them. */
    static void bite(ServerLevel level, ServerPlayer player, BlockPos at, float amount) {
        player.hurt(new net.minecraft.world.damagesource.DamageSource(level.registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE).getHolderOrThrow(FLOOR_BITE)), amount);
        level.playSound(null, at, net.minecraft.sounds.SoundEvents.EVOKER_FANGS_ATTACK,
                net.minecraft.sounds.SoundSource.HOSTILE, 1.0f, 0.7f);
    }

    static String text(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    static String text(Vec3 at) {
        return String.format(Locale.ROOT, "%.1f %.1f %.1f", at.x, at.y, at.z);
    }
}
