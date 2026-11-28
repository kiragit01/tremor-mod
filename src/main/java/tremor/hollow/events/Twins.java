package tremor.hollow.events;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import tremor.block.TremorBlocks;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.HollowParts;
import tremor.hollow.parts.SurfacePath;

/**
 * Event 8, twin hearts (the draft, 2026-11-27): a heart and its twin, a living web cord over the rock between them.
 * Broken, one sets the count running along the cord; if the other is not broken within the count, the first grows
 * back. The count fits the way between them ({@link TwinWays#seconds(int)}): tight but fair. A twin's first gives no time (or
 * breaking and waiting would be time without end); the pair's last gives it as any heart does.
 * <p>
 * How the twin stands off its heart is one of four ways, by the hollow's seed ({@link TwinWays.Way}; the owner, 2026-11-28:
 * «я думал будут новые комнаты типа которые подальше будут или которые будут заставлены блоком между друг другом
 * так, чтобы игрок видел сердце и должен либо был сломать блок между сердцами и успеть сломать два сердца, либо
 * быстро обойти какое-то препятствие (может усложнение) или просто тунельный проход»); a way the rock will not take
 * gives way to the next, and where none will the twin stands in the heart's own chamber as at first, on the shortest
 * count. What is dug for a twin is dug by the hollow before the player comes; what stands between them is the
 * hollow's own flesh ({@code tremor:hollow_veil}: broken by hand, drops nothing). Server thread.
 */
final class Twins extends Placed {
    /** A test's way for the next twins, tried first ({@code /tremor hollow events twins}); null: by the hollow's seed. */
    static TwinWays.Way forcedWay;
    /** The twin stands this many steps of the way back from its heart (fewest, most; nearer only if no wall takes it). */
    static final int FEWEST = 7, MOST = 13, NEAREST = 5;
    /** A dug way sets out from the heart's way within its last this many steps. */
    static final int MOUTH_BACK = 16;
    private HollowPart cord, veil;
    private List<BlockPos> veilCells = List.of();
    private BlockPos one, two;
    /** The other must be broken within this long (seconds). */
    private int seconds;
    /** The one of them broken first while the other stands (null: none). */
    private BlockPos first;
    private long since;
    private int grown;

    private Twins() {
        super(EventKind.TWINS);
    }

    static Twins lay(Ways ways, int w, Consumer<BlockPos> addHeart) {
        List<BlockPos> path = ways.path(w);
        BlockPos heart = ways.hearts.get(w), end = path.get(path.size() - 1);
        if (!ways.free(w, Math.max(0, path.size() - 4), path.size() - 1, true)) {
            ways.miss("its way's end taken");
            return null;
        }
        // The heart's face open to the air nearest where its way comes in: the cord sets out there.
        long front = HollowParts.NONE;
        for (Direction side : Direction.values()) {
            long face = Ways.face(heart, side);
            if (side != Direction.DOWN && SurfacePath.open(ways.rock, face) && (front == HollowParts.NONE
                    || heart.relative(side).distSqr(end) < heart.relative(Direction.from3DDataValue(
                    SurfacePath.side(front))).distSqr(end))) {
                front = face;
            }
        }
        java.util.Random random = new java.util.Random(ways.seed ^ heart.asLong() * 41);
        for (TwinWays.Way way : front == HollowParts.NONE ? List.<TwinWays.Way>of()   : TwinWays.order(ways.seed ^ heart.asLong(), forcedWay)) {
            Twins event = way == TwinWays.Way.APART ? apart(ways, w, heart, front, random, addHeart)
                    : dug(ways, w, heart, front, way, random, addHeart);
            if (event != null) {
                return event;
            }
            ways.miss("no rock for the twins " + way.name().toLowerCase(java.util.Locale.ROOT));
        }
        // Failing that, in the heart's own chamber: a cell two or three blocks off it, on rock, not on the way in.
        ServerLevel level = ways.level;
        for (int r = 3; r >= 2; r--) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    BlockPos at = heart.offset(dx, 0, dz);
                    if (!HollowParts.standable(level, at) || !HollowParts.solid(level, at.below())
                            || path.contains(at)) {
                        continue;
                    }
                    Direction toward = Direction.getNearest(-dx, 0, -dz);
                    Twins event = twin(ways, w, heart, at, Ways.face(heart, toward.getOpposite()), Ways.face(at, toward), 0,
                            0, 0, Map.of(), List.of(), "beside", addHeart);
                    if (event != null) {
                        return event;
                    }
                }
            }
        }
        ways.miss("no place for a twin");
        return null;
    }

    /** Whether the hollow may dig or build at {@code at}: whole rock that is nobody's. */
    private static boolean rock(Ways ways, BlockPos at) {
        return HollowParts.solid(ways.level, at) && !ways.level.getBlockState(at).hasBlockEntity()
                && !ways.hearts.contains(at) && !ways.open.contains(at.asLong());
    }

    /**
     * {@link Way#APART}: in the wall of the way some steps back, at the height of the eyes, the wall cut away either
     * side of it along the way so that it stands out of the wall and is seen from the way (in the wall's own plane it
     * showed only at a grazing angle: run 20261128-025734).
     */
    private static Twins apart(Ways ways, int w, BlockPos heart, long front, java.util.Random random,
                               Consumer<BlockPos> addHeart) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
        int far = FEWEST + random.nextInt(MOST - FEWEST + 1);
        boolean left = random.nextBoolean();
        for (int back = far; back >= NEAREST; back--) {
            int i = path.size() - 1 - back;
            Direction heading = i < 2 ? null : Ways.step(path.get(i - 1), path.get(i));
            if (heading == null || !ways.free(w, i - 1, path.size() - 1, true)) {
                continue;
            }
            Direction[] sides = Ways.across(heading);
            for (int k = 0; k < sides.length; k++) {
                Direction side = sides[left ? k : sides.length - 1 - k];
                long host = HollowParts.wall(level, path.get(i).above(), side);
                BlockPos at = host == HollowParts.NONE ? null
                        : new BlockPos(SurfacePath.x(host), SurfacePath.y(host), SurfacePath.z(host));
                if (at == null || !rock(ways, at) || at.distManhattan(heart) < NEAREST) {
                    continue;
                }
                Map<BlockPos, BlockState> set = new LinkedHashMap<>();
                for (BlockPos beside : new BlockPos[]{at.relative(heading), at.relative(heading.getOpposite())}) {
                    if (rock(ways, beside)) {
                        set.put(beside, Blocks.AIR.defaultBlockState());
                    }
                }
                Twins event = twin(ways, w, heart, at, front, host, 0, back, back, set, List.of(), "in the wall " + back
                        + " steps of the way from", addHeart);
                if (event != null) {
                    return event;
                }
            }
        }
        return null;
    }

    /** A dug way ({@link TwinWays#plan}) off one of the last steps of the heart's way, nearest the heart first, either hand. */
    private static Twins dug(Ways ways, int w, BlockPos heart, long front, TwinWays.Way way, java.util.Random random,
                             Consumer<BlockPos> addHeart) {
        List<BlockPos> path = ways.path(w);
        TwinWays.Plan plan = TwinWays.plan(way, TwinWays.TUNNEL_FEWEST + random.nextInt(TwinWays.TUNNEL_MOST - TwinWays.TUNNEL_FEWEST + 1));
        boolean left = random.nextBoolean();
        // Why it found no place, for the log: mouths not free, tries whose rock ended so many cells in, tries with no cord.
        int taken = 0, cordless = 0;
        int[] ends = new int[plan.box()[0] + 1];
        for (int back = 2; back <= MOUTH_BACK && back < path.size() - 2; back++) {
            int i = path.size() - 1 - back;
            BlockPos mouth = path.get(i);
            if (!ways.free(w, i - 1, path.size() - 1, true) || !HollowParts.standable(ways.level, mouth)) {
                taken++;
                continue;
            }
            for (Direction on : Direction.Plane.HORIZONTAL) {
                for (int hand = 0; hand < 2; hand++) {
                    Direction aside = hand == 0 == left ? on.getClockWise() : on.getCounterClockWise();
                    int end = whole(ways, mouth, on, aside, plan);
                    if (end > 0) {
                        ends[end]++;
                        continue;
                    }
                    cordless++;
                    Map<BlockPos, BlockState> set = new LinkedHashMap<>();
                    plan.dug().forEach(c -> set.put(cell(mouth, on, aside, c), Blocks.AIR.defaultBlockState()));
                    List<BlockPos> veil = plan.veil().stream().map(c -> cell(mouth, on, aside, c)).toList();
                    veil.forEach(c -> set.put(c, TremorBlocks.HOLLOW_VEIL.get().defaultBlockState()));
                    BlockPos at = cell(mouth, on, aside, plan.twin());
                    Twins event = twin(ways, w, heart, at, front, Ways.face(at, on.getOpposite()),
                            way == TwinWays.Way.ROUND ? (int) TwinWays.TURNS : 0, back,
                            back + plan.steps(), set, veil, way.name().toLowerCase(java.util.Locale.ROOT) + ", "
                                    + plan.steps() + " steps off the way " + back + " steps from", addHeart);
                    if (event != null) {
                        if (!veil.isEmpty()) {
                            int[] cells = new int[3 * veil.size()];
                            for (int k = 0; k < veil.size(); k++) {
                                cells[3 * k] = veil.get(k).getX();
                                cells[3 * k + 1] = veil.get(k).getY();
                                cells[3 * k + 2] = veil.get(k).getZ();
                            }
                            Vec3 answer = event.answer;
                            event.veil = event.plug(ways.level, cells, on, ways.seed ^ at.asLong() * 7);
                            CompoundTag geom = event.veil.geom().copy();
                            geom.putBoolean("veil", true);
                            event.veil.set(HollowPart.PLUG, FLESH, geom, event.veil.position());
                            event.points.put("veil", event.answer);
                            event.answer = answer;
                            event.veilCells = veil;
                        }
                        event.points.put("mouth", Vec3.atBottomCenterOf(mouth).add(0, 1.4, 0));
                        event.walk = plan.walk().stream().map(c -> Vec3.atBottomCenterOf(cell(mouth, on, aside, c))).toList();
                        event.points.put("face", Ways.off(Ways.face(at, on.getOpposite()), 0.05)); // its face toward its way
                        return event;
                    }
                }
            }
        }
        tremor.Tremor.LOGGER.info("Hollow events: no rock for the twins {}: {} mouths not free, the rock ended so many cells"
                + " in {}, {} with no cord", way, taken, java.util.Arrays.toString(ends), cordless);
        return null;
    }

    /** The cell {forward, aside, up} of a plan's frame at {@code mouth}. */
    private static BlockPos cell(BlockPos mouth, Direction on, Direction aside, int[] c) {
        return mouth.relative(on, c[0]).relative(aside, c[1]).above(c[2]);
    }

    /**
     * 0 if the rock of {@code plan}'s box off {@code mouth} is whole and nobody's, a block under it and two over it
     * too; else how many cells in it first is not.
     */
    private static int whole(Ways ways, BlockPos mouth, Direction on, Direction aside, TwinWays.Plan plan) {
        int[] box = plan.box();
        for (int f = 1; f <= box[0]; f++) {
            for (int s = box[1]; s <= box[2]; s++) {
                for (int up = -1; up <= 2; up++) {
                    if (!rock(ways, cell(mouth, on, aside, new int[]{f, s, up}))) {
                        return f;
                    }
                }
            }
        }
        return 0;
    }

    /**
     * The twin set at {@code at}, {@code back} steps of the heart's way from its heart (0: in its chamber) and
     * {@code steps} of walking from it, a cord from the heart's face {@code from} to the twin's {@code to}; the blocks
     * of {@code set} are set first (what is dug, the veil); null (and nothing changed) if no cord finds its way.
     */
    private static Twins twin(Ways ways, int w, BlockPos heart, BlockPos at, long from, long to, int more, int back, int steps,
                              Map<BlockPos, BlockState> set, List<BlockPos> veil, String how, Consumer<BlockPos> addHeart) {
        ServerLevel level = ways.level;
        List<BlockPos> path = ways.path(w);
        Map<BlockPos, BlockState> was = new LinkedHashMap<>();
        was.put(at, level.getBlockState(at));
        set.keySet().forEach(pos -> was.put(pos, level.getBlockState(pos)));
        set.forEach((pos, state) -> level.setBlock(pos, state, 3));
        level.setBlock(at, TremorBlocks.HEART_NODE.get().defaultBlockState(), 3);
        int most = back == 0 ? 10 : 4 * steps + 12;
        long[] faces = SurfacePath.open(ways.rock, from) && SurfacePath.open(ways.rock, to)
                ? wandering(ways, from, to, steps + 8, most, ways.seed ^ at.asLong() * 3) : null;
        if (faces == null || faces.length > most) {
            was.forEach((pos, state) -> level.setBlock(pos, state, 3));
            return null;
        }
        Twins event = new Twins();
        addHeart.accept(at);
        set.forEach((pos, state) -> {
            if (state.isAir()) {
                ways.open.add(pos.asLong()); // the hollow's walls leave what was dug open
            }
        });
        event.one = heart;
        event.two = at;
        event.seconds = TwinWays.seconds(back == 0 ? (int) Math.round(Math.sqrt(at.distSqr(heart))) : steps)
                + (veil.isEmpty() ? 0 : (int) TwinWays.VEIL) + more;
        long seed = ways.seed ^ at.asLong() * 5;
        CompoundTag geom = cord(faces, 8, 6, SurfacePath.point(to, 8, 6), seed, null);
        // What the clients need to show the count on the other heart once one is broken.
        geom.putLong("a", heart.asLong());
        geom.putLong("b", at.asLong());
        geom.putDouble("seconds", event.seconds);
        event.cord = event.add(level, HollowPart.TWIN, WEB, geom, Vec3.atCenterOf(heart));
        event.cord.cordFamily(WEB);
        event.hold(faces);
        event.path = path;
        event.senseStep = path.size() - 1;
        event.answerStep = path.size() - 1 - back;
        event.sense = Vec3.atCenterOf(heart);
        event.answer = Vec3.atCenterOf(at);
        event.points.put("middle", event.sense.add(event.answer).scale(0.5));
        event.where = "a twin heart at " + text(at) + " " + how + " the heart at " + text(heart) + ", " + event.seconds
                + " s for the other, a cord over " + faces.length + " faces";
        ways.take(w, Math.max(0, path.size() - 1 - Math.max(4, back + 1)), path.size() - 1);
        return event;
    }

    @Override
    boolean heartBroken(ServerLevel level, BlockPos pos, long now) {
        if (!pos.equals(one) && !pos.equals(two) || cord.gone()) {
            return false;
        }
        if (first == null) {
            first = pos;
            since = now;
            cord.countdown(pos.equals(one) ? 1 : 2);
            tremor.Tremor.LOGGER.info("Hollow events: one of the twins at {} broken, the other within {} s", text(pos),
                    seconds);
            return true; // no time for half a pair
        }
        if (!pos.equals(first)) {
            cord.end();
            first = null;
            tremor.Tremor.LOGGER.info("Hollow events: both twins broken in time");
        }
        return false;
    }

    /** The heart a twin's growing back brings back into the level (set by it: {@link #grown}). */
    private Consumer<BlockPos> revive = pos -> {
    };

    void revive(Consumer<BlockPos> revive) {
        this.revive = revive;
    }

    @Override
    void tick(ServerLevel level, ServerPlayer player, long now) {
        // The veil: one of its blocks broken, all of it lets go and withers open.
        if (!veilCells.isEmpty() && veilCells.stream().anyMatch(c -> !level.getBlockState(c).is(TremorBlocks.HOLLOW_VEIL.get()))) {
            veilCells.forEach(c -> level.setBlock(c, Blocks.AIR.defaultBlockState(), 3));
            veilCells = List.of();
            veil.open();
            tremor.Tremor.LOGGER.info("Hollow events: the veil before the twin at {} was broken", text(two));
        }
        countBeat(level, now);
        if (first == null || now - since < seconds * 20L) {
            return;
        }
        // Too late: the first grows back where it stood (out of the player's way if they stand in it).
        if (!player.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(first))) {
            level.setBlock(first, TremorBlocks.HEART_NODE.get().defaultBlockState(), 3);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, TremorBlocks.LAIR_VEIN.get()
                    .defaultBlockState()), first.getX() + 0.5, first.getY() + 0.5, first.getZ() + 0.5, 30, 0.35, 0.35,
                    0.35, 0.05);
            level.playSound(null, first, SoundEvents.SCULK_BLOCK_SPREAD, SoundSource.HOSTILE, 1.2f, 0.5f);
            revive.accept(first);
            tremor.Tremor.LOGGER.info("Hollow events: the twin at {} grew back", text(first));
            first = null;
            grown++;
            cord.countdown(0);
        }
    }

    /**
     * Counting: the one still standing throbs each time the beat drawn along their cord ({@code PartsRenderer})
     * reaches it, faster in the last third of the count; the heart's own flesh, heard over the hollow's low heartbeat.
     */
    private void countBeat(ServerLevel level, long now) {
        if (first == null || cord.gone()) {
            return;
        }
        boolean late = (now - since) / 20.0 / seconds > 0.66;
        if (now % (late ? 9 : 18) == 0) {
            level.playSound(null, first.equals(one) ? two : one, SoundEvents.SCULK_CATALYST_STEP, SoundSource.HOSTILE,
                    1.0f, late ? 1.0f : 0.8f);
        }
    }

    @Override
    void end(ServerLevel level) {
        veilCells.forEach(c -> level.setBlock(c, Blocks.AIR.defaultBlockState(), 3));
        super.end(level);
    }

    @Override
    String describe() {
        return super.describe() + (cord.gone() ? " (both broken)" : first != null ? " (one broken, counting)"
                : " (both standing" + (grown > 0 ? ", grown back " + grown + " times)" : ")"));
    }
}
