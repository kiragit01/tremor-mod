package tremor.hollow.events;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.HollowParts;
import tremor.hollow.parts.SurfacePath;

/**
 * Event 6, the heart in tentacles (the draft, 2026-11-27): motionless tentacles of flesh hold a heart (what holds a
 * heart is tentacles, the owner, 2026-11-23), each running over the rock from a boil on a wall of the way's last steps;
 * a heart held so cannot be broken (it takes no damage from a pickaxe: {@link #held}). Three blows burst a boil, the
 * slack runs along its tentacle and it withers off the heart; with the last one gone the heart is free. Server thread.
 */
final class HeartGrip extends Placed {
    /** Boils (and tentacles): this many, one more in a nightmare; on walls within this many last steps of the way. */
    static final int BOILS = 2, WITHIN = 9;

    private HollowPart hold;
    private BlockPos heart;

    private HeartGrip() {
        super(EventKind.GRIP);
    }

    /**
     * Whether the heart at {@code pos} of {@code level} is held by tentacles (on either side: the client's mining shows
     * no progress either).
     */
    static boolean held(Level level, BlockPos pos) {
        return !level.getEntitiesOfClass(HollowPart.class, new AABB(pos).inflate(0.5),
                part -> part.kind() == HollowPart.HOLD && !part.gone() && part.heart().equals(pos)).isEmpty();
    }

    static HeartGrip lay(Ways ways, int w) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
        BlockPos heart = ways.hearts.get(w), end = path.get(path.size() - 1);
        if (!ways.free(w, Math.max(0, path.size() - WITHIN), path.size() - 1, true)) {
            ways.miss("its way's end taken");
            return null;
        }
        // The face of the heart open to the air nearest where its way comes in: the tentacles take hold there.
        long front = HollowParts.NONE;
        for (Direction side : Direction.values()) {
            long face = Ways.face(heart, side);
            if (side != Direction.DOWN && SurfacePath.open(ways.rock, face) && (front == HollowParts.NONE
                    || heart.relative(side).distSqr(end) < heart.relative(Direction.from3DDataValue(
                    SurfacePath.side(front))).distSqr(end))) {
                front = face;
            }
        }
        if (front == HollowParts.NONE) {
            ways.miss("the heart's faces shut");
            return null;
        }
        int want = BOILS + (ways.nightmare ? 1 : 0);
        Random random = new Random(ways.seed ^ heart.asLong());
        List<long[]> cords = new ArrayList<>();
        List<Long> hosts = new ArrayList<>();
        List<Integer> boilSteps = new ArrayList<>();
        for (int i = path.size() - 2; i >= Math.max(1, path.size() - WITHIN) && cords.size() < want; i--) {
            BlockPos cell = path.get(i);
            Direction heading = Ways.step(path.get(i), path.get(i + 1));
            if (heading == null) {
                continue;
            }
            for (Direction aside : Ways.across(heading)) {
                long host = HollowParts.wall(level, cell.above(), aside);
                if (host == HollowParts.NONE || hosts.stream().anyMatch(h -> near(h, host))) {
                    continue;
                }
                long[] faces = wandering(ways, host, front, 10, 16, ways.seed ^ host * 37);
                if (faces != null && faces.length <= 16) {
                    cords.add(faces);
                    hosts.add(host);
                    boilSteps.add(i);
                    break;
                }
            }
        }
        if (cords.size() < BOILS) {
            ways.miss("only " + cords.size() + " boils");
            return null;
        }
        HeartGrip event = new HeartGrip();
        event.heart = heart;
        CompoundTag holds = new CompoundTag();
        holds.putLong("heart", heart.asLong());
        holds.putInt("holds", cords.size());
        event.hold = event.add(level, HollowPart.HOLD, WEB, holds, Vec3.atCenterOf(heart));
        for (int k = 0; k < cords.size(); k++) {
            long[] faces = cords.get(k);
            long seed = ways.seed ^ faces[0] * 7;
            // Each tentacle takes hold of the heart at its own place on its face.
            double angle = 2 * Math.PI * (k + 0.3 * random.nextDouble()) / cords.size();
            double[] grip = SurfacePath.point(front, 8 + 4.5 * Math.cos(angle), 8 + 4.5 * Math.sin(angle));
            double[] point = new double[3];
            CompoundTag geom = cord(faces, 6.5 + 3 * random.nextDouble(), 6.5 + 3 * random.nextDouble(), grip, seed, point);
            geom.putInt("target", event.hold.getId());
            HollowPart boil = event.add(level, HollowPart.BUD, WEB, geom, new Vec3(point[0], point[1], point[2]));
            boil.cordFamily(WEB); // the web's flat band, wound on over the heart (the owner's pick, 2026-11-28)
            event.hold(faces);
            if (k == 0) {
                event.sense = boil.getBoundingBox().getCenter();
            }
            event.points.put("boil" + (k + 1), boil.getBoundingBox().getCenter());
            event.steps.put("boil" + (k + 1), boilSteps.get(k));
        }
        event.path = path;
        event.senseStep = event.answerStep = path.size() - 1;
        event.answer = Ways.off(front, 0.1);
        event.where = cords.size() + " tentacles on the heart at " + text(heart) + " from boils within its way's last "
                + WITHIN + " steps";
        ways.take(w, Math.max(0, path.size() - WITHIN), path.size() - 1);
        return event;
    }

    /** Whether two faces lie within a block of each other (two boils not on one spot). */
    private static boolean near(long a, long b) {
        return Math.abs(SurfacePath.x(a) - SurfacePath.x(b)) + Math.abs(SurfacePath.y(a) - SurfacePath.y(b))
                + Math.abs(SurfacePath.z(a) - SurfacePath.z(b)) <= 1;
    }

    @Override
    boolean holdsHeart(BlockPos pos) {
        return pos.equals(heart) && !hold.gone();
    }

    @Override
    String describe() {
        return super.describe() + String.format(" (%d of %d let go%s)", hold.hits(), hold.geom().getInt("holds"),
                hold.gone() ? ", the heart free" : "");
    }
}
