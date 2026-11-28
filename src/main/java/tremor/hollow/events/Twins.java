package tremor.hollow.events;

import java.util.List;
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
import net.minecraft.world.phys.Vec3;
import tremor.block.TremorBlocks;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.HollowParts;
import tremor.hollow.parts.SurfacePath;

/**
 * Event 8, twin hearts (the draft, 2026-11-27; apart, the owner, 2026-11-28: «сердца вблизи, в чем смысл таймера»):
 * a heart's twin stands apart from it, in the wall of its way {@value #FEWEST} to {@value #MOST} steps back (how far
 * and on which side by the hollow's seed, the way's own bends and steps between them), a living web cord over the
 * rock between them. Broken, one sets the count running along the cord; if the other is not broken within the count,
 * the first grows back. The count fits the way between them ({@link #seconds(int)}): tight but fair. Where no wall
 * takes a twin, it stands in the heart's own chamber as before, on the shortest count. A twin's first gives no time
 * (or breaking and waiting would be time without end); the pair's last gives it as any heart does. Server thread.
 */
final class Twins extends Placed {
    /** The twin stands this many steps of the way back from its heart (fewest, most; nearer only if no wall takes it). */
    static final int FEWEST = 7, MOST = 13, NEAREST = 5;
    /**
     * The count: the run between them at a walk ({@value #PACE} blocks a second; a sprint is 5.6, a step up costs a
     * jump), a heart broken by hand ({@value #BREAK} s: its strength 2.5, one and a half times that), and
     * {@value #SLACK} s to see where the cord leads and turn.
     */
    static final double PACE = 4.3, BREAK = 3.75, SLACK = 2.5;

    private HollowPart cord;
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

    /** The count for twins {@code steps} of the way apart (seconds): 7 steps 8 s, 10 steps 9 s, 13 steps 10 s; in one chamber 7 s. */
    static int seconds(int steps) {
        return (int) Math.ceil(steps / PACE + BREAK + SLACK);
    }

    static Twins lay(Ways ways, int w, Consumer<BlockPos> addHeart) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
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
        // Apart: in the wall of the way some steps back, at the height of the eyes, its face open to the way.
        int far = FEWEST + random.nextInt(MOST - FEWEST + 1);
        boolean left = random.nextBoolean();
        for (int back = far; back >= NEAREST && front != HollowParts.NONE; back--) {
            int i = path.size() - 1 - back;
            Direction heading = i < 2 ? null : Ways.step(path.get(i - 1), path.get(i));
            if (heading == null || !ways.free(w, i - 1, path.size() - 1, true)) {
                continue;
            }
            Direction[] sides = Ways.across(heading);
            for (int k = 0; k < sides.length; k++) {
                long host = HollowParts.wall(level, path.get(i).above(), sides[left ? k : sides.length - 1 - k]);
                BlockPos at = host == HollowParts.NONE ? null
                        : new BlockPos(SurfacePath.x(host), SurfacePath.y(host), SurfacePath.z(host));
                if (at == null || level.getBlockState(at).hasBlockEntity() || ways.hearts.contains(at)
                        || at.distManhattan(heart) < NEAREST) {
                    continue;
                }
                Twins event = twin(ways, w, heart, at, front, host, back, addHeart);
                if (event != null) {
                    return event;
                }
            }
        }
        // Failing that, in the heart's own chamber: a cell two or three blocks off it, on rock, not on the way in.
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
                    Twins event = twin(ways, w, heart, at, Ways.face(heart, toward.getOpposite()), Ways.face(at, toward),
                            0, addHeart);
                    if (event != null) {
                        return event;
                    }
                }
            }
        }
        ways.miss("no place for a twin");
        return null;
    }

    /**
     * The twin set at {@code at}, {@code back} steps of the way from its heart (0: in its chamber), a cord from the
     * heart's face {@code from} to the twin's {@code to}; null (and nothing changed) if no cord finds its way.
     */
    private static Twins twin(Ways ways, int w, BlockPos heart, BlockPos at, long from, long to, int back,
                              Consumer<BlockPos> addHeart) {
        ServerLevel level = ways.level;
        List<BlockPos> path = ways.path(w);
        net.minecraft.world.level.block.state.BlockState was = level.getBlockState(at);
        level.setBlock(at, TremorBlocks.HEART_NODE.get().defaultBlockState(), 3);
        int most = back == 0 ? 10 : 4 * back + 12;
        long[] faces = SurfacePath.open(ways.rock, from) && SurfacePath.open(ways.rock, to)
                ? wandering(ways, from, to, back + 6, most, ways.seed ^ at.asLong() * 3) : null;
        if (faces == null || faces.length > most) {
            level.setBlock(at, was, 3);
            return null;
        }
        Twins event = new Twins();
        addHeart.accept(at);
        event.one = heart;
        event.two = at;
        event.seconds = seconds(back == 0 ? (int) Math.round(Math.sqrt(at.distSqr(heart))) : back);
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
        event.where = "a twin heart at " + text(at) + (back == 0 ? " beside" : " in the wall " + back + " steps of the way from")
                + " the heart at " + text(heart) + ", " + event.seconds + " s for the other, a cord over " + faces.length + " faces";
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

    @Override
    String describe() {
        return super.describe() + (cord.gone() ? " (both broken)" : first != null ? " (one broken, counting)"
                : " (both standing" + (grown > 0 ? ", grown back " + grown + " times)" : ")"));
    }
}
