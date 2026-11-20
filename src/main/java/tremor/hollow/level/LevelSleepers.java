package tremor.hollow.level;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import tremor.hollow.HollowEntities;
import tremor.hollow.WallSleeper;
import tremor.sound.TremorSounds;

/**
 * The sleepers in the walls of a level of the hollow (from the second mark, {@link Complications}): one to three
 * {@link WallSleeper}s set into the side walls of the ways to the hearts, {@value #FROM_START} blocks or more from the
 * start, {@value #FROM_HEART} from a heart, {@value #APART} from each other; the first one where a straight stretch
 * leads up to it, so that it is seen before it is heard. Each listens ({@link #tick}): the player walking within
 * {@value #HEAR} blocks of it, or anything loud the player does there, wakes it; sneaking does not. Server thread.
 */
final class LevelSleepers {
    static final double FROM_START = 10;
    static final double FROM_HEART = 6;
    static final double APART = 8;
    /** It hears the player within this far (blocks, from the middle of its bulge to the player's middle). */
    static final double HEAR = 5;
    /** Faster than this a step is walking, not standing (blocks a tick, horizontally); sneaking is let off anyway. */
    private static final double MOVING = 0.03;

    private final List<WallSleeper> sleepers = new ArrayList<>();
    private final List<String> placed = new ArrayList<>();
    /** The cells of the way leading up to each sleeper set, nearest the sleeper last (for {@link #approach}). */
    private final List<List<BlockPos>> approaches = new ArrayList<>();
    private Vec3 last;
    private int woken;

    /** A place in a wall: the way's cell in front of it, the way out of the wall, how wide the way is there. */
    private record Spot(BlockPos cell, Direction out, int reach, int way, int index, boolean straight) {
    }

    /** Sets {@code count} sleepers into the walls of the ways {@code paths}, as they are now in {@code hollow}. */
    void place(ServerLevel hollow, List<List<Long>> paths, BlockPos start, List<BlockPos> hearts, int count,
               long seed) {
        if (count <= 0) {
            return;
        }
        List<Spot> spots = new ArrayList<>();
        for (int w = 0; w < paths.size(); w++) {
            List<Long> path = paths.get(w);
            for (int i = 1; i + 1 < path.size(); i++) {
                Spot spot = spot(hollow, path, i, w, start, hearts);
                if (spot != null) {
                    spots.add(spot);
                }
            }
        }
        Random random = new Random(seed);
        List<Spot> chosen = new ArrayList<>();
        // The first one along a straight stretch of a way (of the first way, if it has one).
        List<Spot> straight = spots.stream().filter(Spot::straight).toList();
        List<Spot> first = straight.stream().filter(s -> s.way() == 0).toList();
        List<Spot> from = first.isEmpty() ? straight.isEmpty() ? spots : straight : first;
        if (!from.isEmpty()) {
            chosen.add(from.get(random.nextInt(from.size())));
        }
        for (int tries = 0; chosen.size() < count && tries < 200 && !spots.isEmpty(); tries++) {
            Spot next = spots.get(random.nextInt(spots.size()));
            if (chosen.stream().allMatch(s -> Math.sqrt(s.cell().distSqr(next.cell())) >= APART)) {
                chosen.add(next);
            }
        }
        for (Spot spot : chosen) {
            WallSleeper sleeper = HollowEntities.WALL_SLEEPER.get().create(hollow);
            if (sleeper == null) {
                continue;
            }
            Direction out = spot.out();
            sleeper.place(spot.cell().getX() + 0.5 - out.getStepX() * 0.5, spot.cell().getY(),
                    spot.cell().getZ() + 0.5 - out.getStepZ() * 0.5, out, spot.reach());
            hollow.addFreshEntity(sleeper);
            sleepers.add(sleeper);
            List<Long> path = paths.get(spot.way());
            approaches.add(path.subList(Math.max(0, spot.index() - 12), spot.index() + 1).stream()
                    .map(BlockPos::of).toList());
            placed.add(String.format(Locale.ROOT, "%d %d %d facing %s over a way %d wide (way %d, cell %d%s)",
                    spot.cell().getX(), spot.cell().getY(), spot.cell().getZ(), out.getName(), spot.reach(),
                    spot.way(), spot.index(), spot.straight() ? ", a straight stretch before it" : ""));
        }
    }

    /**
     * The place in a side wall at the {@code i}th cell of {@code path}, or null: a cell a player stands in, far enough
     * from the start and the hearts, with a full wall beside it at the feet and the head square to the way.
     */
    private static Spot spot(ServerLevel hollow, List<Long> path, int i, int way, BlockPos start, List<BlockPos> hearts) {
        BlockPos cell = BlockPos.of(path.get(i));
        if (Math.sqrt(cell.distSqr(start)) < FROM_START
                || hearts.stream().anyMatch(h -> Math.sqrt(cell.distSqr(h)) < FROM_HEART)
                || !open(hollow, cell) || !open(hollow, cell.above()) || open(hollow, cell.below())) {
            return null;
        }
        BlockPos before = BlockPos.of(path.get(i - 1));
        BlockPos after = BlockPos.of(path.get(i + 1));
        int ax = after.getX() - before.getX();
        int az = after.getZ() - before.getZ();
        for (Direction out : Direction.Plane.HORIZONTAL) {
            // The wall is on the side opposite "out", square to the way (not the end of it).
            if (Math.abs(ax * out.getStepX() + az * out.getStepZ()) > 0) {
                continue;
            }
            BlockPos wall = cell.relative(out.getOpposite());
            if (!full(hollow, wall) || !full(hollow, wall.above())) {
                continue;
            }
            int reach = 1;
            while (reach < 3 && open(hollow, cell.relative(out, reach)) && open(hollow, cell.relative(out, reach).above())) {
                reach++;
            }
            return new Spot(cell, out, reach, way, i, Stretch.straight(path, i));
        }
        return null;
    }

    private static boolean open(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    private static boolean full(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.isCollisionShapeFullBlock(level, pos) && !state.hasBlockEntity();
    }

    /** One tick with {@code player} inside: a sleeper that hears them ({@code loud}: something loud this tick) wakes. */
    void tick(ServerLevel hollow, ServerPlayer player, boolean loud) {
        Vec3 at = player.position();
        double moved = last == null ? 0 : Math.hypot(at.x - last.x, at.z - last.z);
        boolean walking = moved > MOVING && moved < 1 // more is a teleport, not a step
                && !player.isShiftKeyDown();
        last = at;
        if (!walking && !loud) {
            return;
        }
        long now = hollow.getGameTime();
        Vec3 middle = at.add(0, player.getBbHeight() / 2, 0);
        for (WallSleeper sleeper : sleepers) {
            if (sleeper.isRemoved() || !sleeper.wakeable(now) || sleeper.middle().distanceTo(middle) > HEAR) {
                continue;
            }
            sleeper.wake(now);
            woken++;
            Vec3 m = sleeper.middle();
            hollow.playSound(null, m.x, m.y, m.z, TremorSounds.CRAWLER_GRIND.get(), SoundSource.HOSTILE, 1.0f, 0.6f);
            tremor.Tremor.LOGGER.info("Hollow level: a sleeper at {} woke ({} {} blocks away)",
                    BlockPos.containing(m).toShortString(), loud ? "a loud act" : "walking",
                    String.format(Locale.ROOT, "%.1f", m.distanceTo(middle)));
        }
    }

    /**
     * Debug ({@code /tremor hollow tosleeper [n] [blocks]}): the cell of the way {@code blocks} steps before sleeper
     * {@code n} and the cell it bulges over, or null if there is no such sleeper.
     */
    BlockPos[] approach(ServerLevel hollow, int n, double blocks) {
        if (n < 0 || n >= approaches.size()) {
            return null;
        }
        List<BlockPos> cells = approaches.get(n);
        BlockPos to = cells.get(cells.size() - 1);
        Vec3 middle = sleepers.get(n).middle();
        // The farthest cell of the way before it within that many blocks from which it is in sight.
        for (BlockPos cell : cells) {
            Vec3 eye = Vec3.atBottomCenterOf(cell).add(0, 1.62, 0);
            if (eye.distanceTo(middle) <= blocks + 0.5 && hollow.clip(new net.minecraft.world.level.ClipContext(eye,
                    middle.add(Vec3.atLowerCornerOf(sleepers.get(n).facing().getNormal()).scale(0.4)),
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes
                    .CollisionContext.empty())).getType() == net.minecraft.world.phys.HitResult.Type.MISS) {
                return new BlockPos[] {cell, to};
            }
        }
        return new BlockPos[] {cells.get(Math.max(0, cells.size() - 2)), to};
    }

    /**
     * Debug ({@code /tremor hollow atsleeper}): stands {@code player} {@code along} blocks along the wall from sleeper
     * {@code n}'s middle (toward the way before it) and {@code out} from its wall, on its floor, looking along the wall
     * at it (at the wall when {@code along} is 0); {@code wake}: it wakes now. Null if there is no such sleeper.
     */
    String stand(ServerLevel hollow, ServerPlayer player, int n, double along, double out, boolean wake) {
        if (n < 0 || n >= sleepers.size()) {
            return null;
        }
        WallSleeper s = sleepers.get(n);
        Direction o = s.facing();
        List<BlockPos> cells = approaches.get(n);
        BlockPos at = cells.get(cells.size() - 1);
        BlockPos before = cells.size() > 1 ? cells.get(cells.size() - 2) : at.relative(o.getClockWise());
        int fx = Integer.signum((before.getX() - at.getX()) * Math.abs(o.getStepZ()));
        int fz = Integer.signum((before.getZ() - at.getZ()) * Math.abs(o.getStepX()));
        if (fx == 0 && fz == 0) {
            fx = o.getClockWise().getStepX();
            fz = o.getClockWise().getStepZ();
        }
        double x = s.getX() + fx * along + o.getStepX() * out, z = s.getZ() + fz * along + o.getStepZ() * out;
        Vec3 m = s.middle();
        boolean side = Math.abs(along) > 0.05;
        double dx = side ? -fx * Math.signum(along) : -o.getStepX(), dz = side ? -fz * Math.signum(along) : -o.getStepZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = side ? (float) Math.toDegrees(Math.atan2(s.getY() + 1.62 - m.y, Math.abs(along))) : 0;
        player.teleportTo(hollow, x, s.getY(), z, yaw, pitch);
        if (wake) {
            s.wake(hollow.getGameTime());
        }
        return String.format(Locale.ROOT, "%.2f along the wall and %.2f out from sleeper %d (a way %.0f wide)%s",
                along, out, n, s.reach(), wake ? ", woken" : "");
    }

    /** The middle of sleeper {@code n}'s bulge. */
    Vec3 middle(int n) {
        return sleepers.get(n).middle();
    }

    /** The level ends: the sleepers go. */
    void remove() {
        sleepers.forEach(s -> s.discard());
        sleepers.clear();
    }

    String describe(int wanted) {
        if (wanted == 0) {
            return "no sleepers";
        }
        return String.format(Locale.ROOT, "sleepers: %d wanted, %d set%s, woken %d times", wanted, sleepers.size(),
                placed.isEmpty() ? "" : ": " + String.join("; ", placed), woken);
    }
}
