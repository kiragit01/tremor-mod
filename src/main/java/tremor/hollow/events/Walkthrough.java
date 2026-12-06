package tremor.hollow.events;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import tremor.Tremor;
import tremor.core.lair.NestDrag;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.HollowParts;

/**
 * Test only ({@code /tremor hollow events walkthrough <way>}): walks a player along one of the level's ways from its
 * mouth to its heart at a walk's pace, doing at each event what a player does there through the same doors the
 * player's own acts go through (a boil struck as the hand strikes it, a thing laid on a plate as a dropped one lands,
 * the heart broken as finished mining breaks it), and before every step makes sure the way ahead is open: no block,
 * no part of an event in it. Silent as a sneak: the ears never hear it. What it found is logged. Server thread.
 */
final class Walkthrough {
    /** A walk's pace (blocks a tick); a stroke every this many ticks; a part waited for at most this long (ticks). */
    private static final double PACE = 0.21;
    private static final int STROKE_TICKS = 8, WAIT_MOST = 100;
    private static final Map<UUID, Walkthrough> WALKING = new HashMap<>();

    private final List<BlockPos> path;
    private final List<Placed> events;
    private final BlockPos heart;
    private final int way;
    private int step;
    private double along;
    /** What is being done at the step now, and since when (ticks). */
    private final List<Runnable> doing = new ArrayList<>();
    private int waited;
    private boolean done;
    /** A heart's hold waited for after its boils were struck (the slack has to run its tentacles first). */
    private HollowPart holding;
    private final StringBuilder found = new StringBuilder();

    private Walkthrough(int way, List<BlockPos> path, List<Placed> events, BlockPos heart) {
        this.way = way;
        this.path = path;
        this.events = events;
        this.heart = heart;
    }

    /** Starts {@code player} along way {@code w} of {@code all}'s level from its mouth. */
    static String start(ServerPlayer player, HollowEvents all, int w, List<BlockPos> path, BlockPos heart) {
        List<Placed> on = new ArrayList<>();
        for (Placed event : all.placed()) {
            if (event.path == path) {
                on.add(event);
            }
        }
        Walkthrough walk = new Walkthrough(w, path, on, heart);
        BlockPos first = path.get(0);
        player.teleportTo(player.serverLevel(), first.getX() + 0.5, first.getY(), first.getZ() + 0.5, player.getYRot(), 10);
        WALKING.put(player.getUUID(), walk);
        Tremor.LOGGER.info("Hollow walkthrough: way {} of {} steps, {} events on it, its heart at {}", w, path.size(),
                on.size(), Placed.text(heart));
        return "Walking way " + w + " (" + path.size() + " steps, " + on.size() + " events)";
    }

    static boolean walking(ServerPlayer player) {
        return WALKING.containsKey(player.getUUID());
    }

    /** One tick of {@code player}'s walk, if any. */
    static void tick(ServerLevel level, ServerPlayer player) {
        Walkthrough walk = WALKING.get(player.getUUID());
        if (walk != null && walk.tick1(level, player)) {
            WALKING.remove(player.getUUID());
        }
    }

    /** True once the walk is over. */
    private boolean tick1(ServerLevel level, ServerPlayer player) {
        if (done) {
            return true;
        }
        if (!doing.isEmpty()) {
            if (waited++ % STROKE_TICKS == 0) {
                doing.remove(0).run();
            }
            return false;
        }
        if (holding != null) {
            if (!holding.gone() && ++waited < 4 * WAIT_MOST) {
                return false;
            }
            note(holding.gone() ? "the heart let go" : "the heart still held after " + waited + " ticks");
            holding = null;
            waited = 0;
        }
        // The events met at this step: do what a player does there.
        for (Placed event : events) {
            if (stepOf(event) == step && !event.walked) {
                event.walked = true;
                plan(level, player, event);
                if (!doing.isEmpty()) {
                    waited = 0;
                    return false;
                }
            }
        }
        if (step + 1 >= path.size()) {
            finish(level, player);
            return true;
        }
        BlockPos next = path.get(step + 1);
        String shut = shut(level, next);
        if (shut != null) {
            if (++waited > WAIT_MOST) {
                note("way " + way + " shut at step " + (step + 1) + " (" + Placed.text(next) + "): " + shut);
                Tremor.LOGGER.info("Hollow walkthrough: {}", found);
                return true;
            }
            return false; // a plug still opening
        }
        waited = 0;
        along += PACE;
        Vec3 a = Vec3.atBottomCenterOf(path.get(step)), b = Vec3.atBottomCenterOf(next);
        double length = Math.max(1e-6, a.distanceTo(b));
        if (along >= length) {
            along -= length;
            step++;
        }
        Vec3 at = a.add(b.subtract(a).scale(Math.min(1, along / length)));
        BlockPos ahead = path.get(Math.min(path.size() - 1, step + 2));
        double dx = ahead.getX() + 0.5 - at.x, dz = ahead.getZ() + 0.5 - at.z;
        float yaw = dx * dx + dz * dz < 1e-6 ? player.getYRot() : (float) Math.toDegrees(Math.atan2(-dx, dz));
        float turn = net.minecraft.util.Mth.wrapDegrees(yaw - player.getYRot());
        player.teleportTo(level, at.x, at.y, at.z, player.getYRot() + Math.max(-10, Math.min(10, turn)), 10);
        return false;
    }

    /** The step of the way an event is met at: its sense's, or the heart's end of the way for one at the heart. */
    private int stepOf(Placed event) {
        return event.kind.atHeart ? path.size() - 1 : event.senseStep;
    }

    /** What a player does at {@code event}: strikes its boils (not a knot), lays a thing on its plate, then waits for its plugs. */
    private void plan(ServerLevel level, ServerPlayer player, Placed event) {
        for (HollowPart part : event.parts) {
            if (part.kind() == HollowPart.BUD && part.isPickable()) {
                // As many as the hand's blows a stroke apart take (its swing as far back as it comes in that time), one more.
                double charge = Math.min(1, (STROKE_TICKS + 0.5) / player.getCurrentItemAttackStrengthDelay());
                int blows = 1 + NestDrag.blows(NestDrag.blow(tremor.item.Blows.full(player, player.getMainHandItem(),
                        part.life(), part.hand(), 0), 0, charge, false), part.life());
                for (int k = 0; k < blows; k++) {
                    doing.add(() -> {
                        if (part.isPickable()) {
                            face(player, part.getBoundingBox().getCenter());
                            part.skipAttackInteraction(player); // as the player's own stroke: HollowPart's door for it
                        }
                    });
                }
            } else if (part.kind() == HollowPart.TENTACLE && event instanceof Tentacles thicket && thicket.toCut(part)) {
                // The fewest that open a gap, each torn at its middle as the hand strikes it (twice the full blows: a
                // swing not come back takes less).
                for (int k = 0; k < 2 * TentacleRules.blows(1); k++) {
                    doing.add(() -> {
                        if (!part.gone()) {
                            face(player, thicket.at(part, 0.5));
                            part.cut(player, 0.5);
                        }
                    });
                }
            } else if (part.kind() == HollowPart.HOLD) {
                holding = part;
            } else if (part.kind() == HollowPart.PLATE) {
                doing.add(() -> {
                    ItemStack one = take(player);
                    if (!one.isEmpty()) {
                        Vec3 at = part.position();
                        level.addFreshEntity(new ItemEntity(level, at.x, at.y + 0.4, at.z, one)); // as a thing dropped on it lands
                    }
                });
            }
        }
        if (!doing.isEmpty()) {
            doing.add(() -> {
            }); // a beat to see it
        }
        if (event instanceof Tentacles thicket) {
            doing.add(() -> note("its tentacles " + (thicket.opened() ? "cut open" : "still shut")));
        }
        note(event.kind.id() + " met at step " + stepOf(event) + (doing.isEmpty() ? " (nothing to do)" : ""));
    }

    /** At the heart's end of the way: the heart broken (and a twin beside it at once). */
    private void finish(ServerLevel level, ServerPlayer player) {
        face(player, Vec3.atCenterOf(heart));
        boolean held = HeartGrip.held(level, heart);
        boolean broke = !held && player.gameMode.destroyBlock(heart);
        note("way " + way + " walked; its heart " + (held ? "still held" : broke ? "broken" : "not broken"));
        for (Placed event : events) {
            if (event instanceof Twins && event.answer != null) {
                BlockPos twin = BlockPos.containing(event.answer);
                note("its twin " + (player.gameMode.destroyBlock(twin) ? "broken at once" : "not broken"));
            }
        }
        Tremor.LOGGER.info("Hollow walkthrough: {}", found);
        done = true;
    }

    /**
     * Why a player could not step into {@code cell} now (a block, a part of an event), or null if it is open: a low
     * block a player steps up onto (a sculk sensor's half) is open if there is head room over it.
     */
    private static String shut(ServerLevel level, BlockPos cell) {
        var shape = level.getBlockState(cell).getCollisionShape(level, cell);
        double low = shape.isEmpty() ? 0 : shape.max(net.minecraft.core.Direction.Axis.Y);
        if (low > 0.6 || !HollowParts.passable(level, cell.above()) || low > 0.2 && !HollowParts.passable(level, cell.above(2))) {
            return "a block, " + level.getBlockState(low > 0.6 ? cell : HollowParts.passable(level, cell.above())
                    ? cell.above(2) : cell.above()).getBlock();
        }
        AABB box = new AABB(cell).expandTowards(0, 1, 0).deflate(0.2, 0, 0.2);
        for (HollowPart part : level.getEntitiesOfClass(HollowPart.class, box.inflate(0.5))) {
            // Tentacles are passed through the gap cut, not along the way's middle: whether it opened is noted at them.
            if (part.canBeCollidedWith() && part.kind() != HollowPart.TENTACLE && part.getBoundingBox().intersects(box)) {
                return "a part of kind " + part.kind();
            }
        }
        return null;
    }

    private static void face(ServerPlayer player, Vec3 at) {
        Vec3 eye = player.getEyePosition();
        double dx = at.x - eye.x, dy = at.y - eye.y, dz = at.z - eye.z;
        player.teleportTo(player.serverLevel(), player.getX(), player.getY(), player.getZ(),
                (float) Math.toDegrees(Math.atan2(-dx, dz)), (float) Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz))));
    }

    /** One thing out of {@code player}'s pockets (the last there is: not the sword in the first slot). */
    private static ItemStack take(ServerPlayer player) {
        for (int i = player.getInventory().items.size() - 1; i >= 0; i--) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty()) {
                return stack.split(1);
            }
        }
        return ItemStack.EMPTY;
    }

    private void note(String what) {
        found.append(found.isEmpty() ? "" : "; ").append(what);
    }
}
