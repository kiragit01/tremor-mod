package tremor.hollow.events;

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
 * Event 1, the overgrown passage (the draft, 2026-11-27; its look the owner's pick of the parts the same day): a plug of
 * flesh shuts a tunnel of the way, the rock round it smeared with its flesh; a thick web cord runs back along the wall
 * {@value #BACK} steps to a boil; three blows of the hand burst the boil, the slack runs along the cord and the plug
 * withers open, for good. All of it is the parts' own ({@link HollowPart#BUD}, {@link HollowPart#PLUG}). Server thread.
 */
final class Overgrown extends Placed {
    /** The boil lies this many steps of the way before its plug (the owner: not right by it). */
    static final int BACK = 6;
    Overgrown() {
        super(EventKind.OVERGROWN);
    }

    static Overgrown lay(Ways ways, int w) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
        for (int i : ways.candidates(w, BACK + 1, 2, 1)) {
            Direction heading = Ways.straight(path, i);
            BlockPos cell = path.get(i), boil = path.get(i - BACK);
            int[] cells = heading == null ? null : HollowParts.section(level, cell, heading);
            if (cells == null) {
                ways.miss(heading == null ? "bent" : "no tunnel");
                continue;
            }
            for (Direction aside : Ways.across(heading)) {
                long rim = HollowParts.wall(level, cell.above(), aside);
                long host = rim == HollowParts.NONE ? HollowParts.NONE : boilWall(level, path, i - BACK, aside);
                long[] faces = host == HollowParts.NONE ? null : SurfacePath.find(ways.rock, host, rim, 10);
                if (faces == null || faces.length > 2 * BACK + 8) {
                    ways.miss(rim == HollowParts.NONE ? "no rim" : host == HollowParts.NONE ? "no wall for the boil"
                            : "no cord");
                    continue;
                }
                Overgrown event = new Overgrown();
                long seed = ways.seed ^ cell.asLong();
                event.plugAndBoil(level, cells, heading, faces, rim, seed, null);
                keepOpen(ways, cells);
                event.path = path;
                event.senseStep = i - BACK;
                event.answerStep = i;
                event.points.put("past", Vec3.atBottomCenterOf(path.get(Math.min(path.size() - 1, i + 3))).add(0, 1.4, 0));
                event.where = "the plug at " + text(cell) + " across " + heading.getName() + " (" + cells.length / 3
                        + " cells), its boil " + BACK + " steps back at " + text(boil) + ", a cord over " + faces.length
                        + " faces, the way straight for " + Ways.straightRun(path, i + 1, 12) + " steps to it";
                ways.take(w, i - BACK - 1, i + 1);
                return event;
            }
        }
        return null;
    }

    /** The wall face beside step {@code at} at the height of the eyes: on {@code aside} first, else across the way. */
    static long boilWall(ServerLevel level, List<BlockPos> path, int at, Direction aside) {
        BlockPos cell = path.get(at);
        Direction heading = Ways.step(path.get(at), path.get(at + 1));
        for (Direction side : new Direction[]{aside, aside.getOpposite()}) {
            if (heading != null && side.getAxis() == heading.getAxis()) {
                continue; // that is the way on, not its wall
            }
            long face = HollowParts.wall(level, cell.above(), side);
            if (face != HollowParts.NONE) {
                return face;
            }
        }
        return HollowParts.NONE;
    }

    /**
     * Lays a plug of flesh over {@code cells} across {@code heading} and a boil at the first of {@code faces}, its web
     * cord over them to {@code rim}, the boil holding the plug shut: the parts as the owner picked them. The plug, and
     * {@code boilOut} (if given) gets the boil.
     */
    HollowPart plugAndBoil(ServerLevel level, int[] cells, Direction heading, long[] faces, long rim, long seed,
                           HollowPart[] boilOut) {
        HollowPart plug = plug(level, cells, heading, seed);
        Random random = new Random(seed);
        double cu = 6.5 + 3 * random.nextDouble(), cv = 6.5 + 3 * random.nextDouble();
        double[] at = new double[3];
        CompoundTag geom = cord(faces, cu, cv, SurfacePath.middle(rim), seed, at);
        geom.putInt("target", plug.getId());
        HollowPart boil = add(level, HollowPart.BUD, WEB, geom, new Vec3(at[0], at[1], at[2]));
        boil.cordFamily(WEB);
        hold(faces);
        sense = boil.getBoundingBox().getCenter();
        if (boilOut != null) {
            boilOut[0] = boil;
        }
        return plug;
    }
}
