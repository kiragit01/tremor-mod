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
 * Event 8, twin hearts (the draft, 2026-11-27): beside a heart a twin heart stands on the floor of its chamber, a
 * thick web cord between them. Broken, one sets a signal running along the cord back and forth; if the other is not
 * broken within {@value #SECONDS} seconds, the first grows back. A twin's first gives no time (or breaking and waiting
 * would be time without end); the pair's last gives it as any heart does. Server thread.
 */
final class Twins extends Placed {
    /** The other must be broken within this long (seconds): a few steps and the mining of a heart by hand. */
    static final int SECONDS = 12;

    private HollowPart cord;
    private BlockPos one, two;
    /** The one of them broken first while the other stands (null: none). */
    private BlockPos first;
    private long since;
    private int grown;

    private Twins() {
        super(EventKind.TWINS);
    }

    static Twins lay(Ways ways, int w, Consumer<BlockPos> addHeart) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
        BlockPos heart = ways.hearts.get(w);
        if (!ways.free(w, Math.max(0, path.size() - 4), path.size() - 1, true)) {
            ways.miss("its way's end taken");
            return null;
        }
        // A cell of the heart's chamber two or three blocks off it, on rock, not on the way in.
        for (int r = 2; r <= 3; r++) {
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
                    long from = Ways.face(heart, toward.getOpposite()), to = Ways.face(at, toward);
                    level.setBlock(at, TremorBlocks.HEART_NODE.get().defaultBlockState(), 3);
                    long[] faces = SurfacePath.open(ways.rock, from) && SurfacePath.open(ways.rock, to)
                            ? SurfacePath.find(ways.rock, from, to, 6) : null;
                    if (faces == null || faces.length > 10) {
                        level.setBlock(at, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                        continue;
                    }
                    Twins event = new Twins();
                    addHeart.accept(at);
                    event.one = heart;
                    event.two = at;
                    long seed = ways.seed ^ at.asLong() * 5;
                    CompoundTag geom = cord(faces, 8, 6, SurfacePath.point(to, 8, 6), seed, null);
                    // What the clients need to show the count on the other heart once one is broken.
                    geom.putLong("a", heart.asLong());
                    geom.putLong("b", at.asLong());
                    geom.putDouble("seconds", SECONDS);
                    event.cord = event.add(level, HollowPart.TWIN, WEB, geom, Vec3.atCenterOf(heart));
                    event.cord.cordFamily(WEB);
                    event.hold(faces);
                    event.path = path;
                    event.senseStep = event.answerStep = path.size() - 1;
                    event.sense = Vec3.atCenterOf(heart);
                    event.answer = Vec3.atCenterOf(at);
                    event.points.put("middle", event.sense.add(event.answer).scale(0.5));
                    event.where = "a twin heart at " + text(at) + " beside the heart at " + text(heart) + ", a cord over "
                            + faces.length + " faces";
                    ways.take(w, Math.max(0, path.size() - 4), path.size() - 1);
                    return event;
                }
            }
        }
        ways.miss("no cell for a twin");
        return null;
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
                    SECONDS);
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
        if (first == null || now - since < SECONDS * 20L) {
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
