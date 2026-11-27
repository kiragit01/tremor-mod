package tremor.hollow.events;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.HollowParts;
import tremor.hollow.parts.SurfacePath;

/**
 * Event 1, the overgrown passage: a plug of flesh shuts a tunnel of the way, the rock round it smeared with its flesh,
 * and {@value #FEWEST} to {@value #MOST} smaller boils sit on the rock of the way's last steps before it, each at its own
 * distance back from it and on different planes (walls, the floor, the roof), each within a stroke's reach from the way
 * and its rock kept from being built over, each burst
 * by one or two blows; a web cord runs from each to the plug's rim, wandering over the rock and across planes as a
 * living thing grows. With the last boil burst and its slack run home, the plug withers open, for good. (The owner,
 * 2026-11-27, on the first version: «выглядит как просто дверь с кнопкой а не живой организм ... провод идёт ровно по
 * стене к кнопке. Можно ли сделать чтобы было 3 нарыва причём на разных плоскостях ... по каждому надо 1-2 клика ...
 * Наросты можно наверное тогда чуть поменьше. И может чтобы рандомилось от 2-4».) The parts' own
 * ({@link HollowPart#BUD}, {@link HollowPart#PLUG}). Server thread.
 */
final class Overgrown extends Placed {
    /**
     * The boils lie on the rock round the way's last this many steps before its plug, each at its own distance back
     * (the owner, 2026-11-27: «и на разной дистанции чтобы тоже хаотичность ощущалась»): the steps are cut into as many
     * bands as there are boils, near to far, and each boil is taken from its own band.
     */
    static final int BACK = 9;
    /** A test's count of boils for the next plugs (2 to 4), or null: drawn ({@code /tremor hollow events boils}). */
    static Integer forcedBoils;
    /** As many boils as this at the fewest and the most, each burst by this many blows at the most. */
    static final int FEWEST = 2, MOST = 4, BLOWS = 2;
    /** A boil this much smaller than the parts' own. */
    static final double SIZE = 0.68;
    /** A boil lies within this far of the eyes of a player on the way (blocks; a stroke reaches 3). */
    static final double REACH = 2.6;
    /** Boils this far apart at the least (blocks). */
    static final double APART = 1.6;
    /** A cord over this many faces at the most. */
    static final int CORD_MOST = 34;

    Overgrown() {
        super(EventKind.OVERGROWN);
    }

    /** A face of rock a boil could sit on: the face, the air cell before it, the step it is reached from, its plane. */
    private record Spot(long face, BlockPos air, int step, int plane) {
        /** 0 the floor, 1 the roof, 2 a wall. */
        static int plane(int side) {
            return side == 1 ? 0 : side == 0 ? 1 : 2;
        }
    }

    static Overgrown lay(Ways ways, int w) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
        for (int i : ways.candidates(w, BACK + 1, 2, 1)) {
            Direction heading = Ways.straight(path, i);
            BlockPos cell = path.get(i);
            int[] cells = heading == null ? null : HollowParts.section(level, cell, heading);
            if (cells == null) {
                ways.miss(heading == null ? "bent" : "no tunnel");
                continue;
            }
            long seed = ways.seed ^ cell.asLong();
            Random random = new Random(seed);
            List<Long> rims = rims(level, cells, heading);
            List<Spot> spots = spots(ways, path, i, cells);
            Collections.shuffle(spots, random);
            int want = forcedBoils != null ? forcedBoils : FEWEST + random.nextInt(MOST - FEWEST + 1);
            List<Spot> chosen = new ArrayList<>();
            List<long[]> cords = new ArrayList<>();
            // Each boil from its own band of distance back from the plug, near to far, on a plane none before it took if
            // there is one; failing that, any plane in its band; failing that, anywhere left.
            for (int k = 0; k < want; k++) {
                int lo = 1 + k * BACK / want, hi = (k + 1) * BACK / want;
                for (int pass = 0; pass < 3 && chosen.size() == k; pass++) {
                    for (Spot spot : spots) {
                        int back = i - spot.step();
                        if (chosen.contains(spot) || chosen.stream().anyMatch(c -> far(c.face(), spot.face()) < APART)
                                || pass < 2 && (back < lo || back > hi)
                                || pass == 0 && chosen.stream().anyMatch(c -> c.plane() == spot.plane())) {
                            continue;
                        }
                        long[] faces = cord(ways, spot.face(), rims, seed + k * 31L);
                        if (faces != null) {
                            chosen.add(spot);
                            cords.add(faces);
                            break;
                        }
                    }
                }
            }
            if (chosen.size() < FEWEST) {
                ways.miss(spots.isEmpty() ? "no rock in reach for a boil" : "too few boils with a cord");
                continue;
            }
            Overgrown event = new Overgrown();
            event.lay(ways, cells, heading, chosen, cords, seed, random);
            event.path = path;
            event.answerStep = i;
            event.senseStep = chosen.stream().mapToInt(Spot::step).min().getAsInt();
            event.points.put("past", Vec3.atBottomCenterOf(path.get(Math.min(path.size() - 1, i + 3))).add(0, 1.4, 0));
            StringBuilder planesSeen = new StringBuilder();
            for (Spot spot : chosen) {
                planesSeen.append(spot.plane() == 0 ? "floor" : spot.plane() == 1 ? "roof" : "wall").append(" ")
                        .append(i - spot.step()).append(" back, ");
            }
            event.where = "the plug at " + text(cell) + " across " + heading.getName() + " (" + cells.length / 3
                    + " cells), " + chosen.size() + " boils (" + planesSeen + "steps of the way), cords over "
                    + cords.stream().mapToInt(c -> c.length).sum() + " faces";
            keepOpen(ways, cells);
            ways.take(w, i - BACK - 1, i + 1);
            return event;
        }
        return null;
    }

    /** Lays the plug held by {@code chosen} boils, each with its cord. */
    private void lay(Ways ways, int[] cells, Direction heading, List<Spot> chosen, List<long[]> cords, long seed,
                     Random random) {
        ServerLevel level = ways.level;
        HollowPart plug = plug(level, cells, heading, seed);
        CompoundTag shut = plug.geom().copy();
        shut.putInt("holds", chosen.size()); // it opens with the last of its boils
        plug.set(HollowPart.PLUG, FLESH, shut, plug.position());
        for (int k = 0; k < chosen.size(); k++) {
            Spot spot = chosen.get(k);
            long[] faces = cords.get(k);
            double cu = 5.5 + 5 * random.nextDouble(), cv = 5.5 + 5 * random.nextDouble();
            double[] at = new double[3];
            CompoundTag geom = cord(faces, cu, cv, SurfacePath.middle(faces[faces.length - 1]), seed + k, at);
            geom.putInt("target", plug.getId());
            geom.putInt("hits", 1 + random.nextInt(BLOWS));
            geom.putDouble("size", SIZE);
            geom.putDouble("swell", 1.8); // thicker and thinner along it, as a living thing
            geom.putBoolean("soft", true); // walked over and past, never into
            HollowPart boil = add(level, HollowPart.BUD, WEB, geom, new Vec3(at[0], at[1], at[2]));
            boil.cordFamily(WEB);
            hold(faces);
            ways.open.add(spot.air().asLong()); // never built over or shut away
            points.put("boil" + (k + 1), boil.getBoundingBox().getCenter());
            steps.put("boil" + (k + 1), spot.step());
            if (k == 0) {
                sense = boil.getBoundingBox().getCenter();
            }
        }
    }

    /** The faces of rock round the plug's cells that face into its plane (its rim on walls, floor and roof). */
    private static List<Long> rims(ServerLevel level, int[] cells, Direction heading) {
        List<Long> rims = new ArrayList<>();
        for (int c = 0; c + 2 < cells.length; c += 3) {
            BlockPos at = new BlockPos(cells[c], cells[c + 1], cells[c + 2]);
            for (Direction d : Direction.values()) {
                if (d.getAxis() != heading.getAxis() && HollowParts.solid(level, at.relative(d))) {
                    rims.add(Ways.face(at.relative(d), d.getOpposite()));
                }
            }
        }
        return rims;
    }

    /**
     * The faces of rock a boil could sit on: open to the air of the way's steps {@code i - BACK} to {@code i - 1} (at
     * the feet, the head and over it), within {@link #REACH} of the eyes of a player standing on one of them.
     */
    private static List<Spot> spots(Ways ways, List<BlockPos> path, int i, int[] cells) {
        ServerLevel level = ways.level;
        List<Spot> spots = new ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (int k = Math.max(0, i - BACK); k < i; k++) {
            BlockPos step = path.get(k);
            Vec3 eye = Vec3.atBottomCenterOf(step).add(0, 1.62, 0);
            for (int up = 0; up <= 2; up++) {
                BlockPos air = step.above(up);
                if (!HollowParts.passable(level, air)) {
                    break;
                }
                for (Direction d : Direction.values()) {
                    BlockPos rock = air.relative(d);
                    int side = d.getOpposite().get3DDataValue();
                    long face = SurfacePath.face(rock.getX(), rock.getY(), rock.getZ(), side);
                    if (!HollowParts.solid(level, rock) || level.getBlockState(rock).hasBlockEntity() || !seen.add(face)
                            || Ways.off(face, 0.15).distanceTo(eye) > REACH) {
                        continue;
                    }
                    spots.add(new Spot(face, air, k, Spot.plane(side)));
                }
            }
        }
        return spots;
    }

    /** A wandering cord from {@code from} to the nearest of {@code rims} it finds a way to; null if none. */
    private static long[] cord(Ways ways, long from, List<Long> rims, long seed) {
        List<Long> near = new ArrayList<>(rims);
        near.sort((a, b) -> Double.compare(far(a, from), far(b, from)));
        for (int t = 0; t < Math.min(4, near.size()); t++) {
            long[] faces = SurfacePath.find(ways.rock, from, near.get(t), 12, face -> wander(face, seed));
            if (faces != null && faces.length <= CORD_MOST && faces.length >= 2) {
                return faces;
            }
        }
        return null;
    }

    /**
     * What lying on {@code face} costs this cord more (or less) than the plain way: a field of noise of its own, so that
     * the cheapest way meanders, and the floor and the roof made cheaper, so that it crosses planes.
     */
    private static double wander(long face, long seed) {
        int side = SurfacePath.side(face);
        long h = (SurfacePath.x(face) * 0x9E3779B97F4A7C15L) ^ (SurfacePath.y(face) * 0xC2B2AE3D27D4EB4FL + side)
                ^ (SurfacePath.z(face) * 0x165667B19E3779F9L) ^ seed;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        double noise = (h >>> 11) * 0x1.0p-53;
        return 3.2 * noise - (side == 1 ? 5 : side == 0 ? 1.5 : 0);
    }

    /** How far apart the middles of two faces are (blocks). */
    private static double far(long a, long b) {
        double[] p = SurfacePath.middle(a), q = SurfacePath.middle(b);
        return Math.sqrt(sq(p[0] - q[0]) + sq(p[1] - q[1]) + sq(p[2] - q[2]));
    }

    private static double sq(double v) {
        return v * v;
    }
}
