package tremor.hollow.events;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import tremor.Tremor;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.HollowParts;

/**
 * Event 10, tentacles across the way (the owner, 2026-12-04: «давай сделай что в изнанке надо будет разрубать кучу
 * щупалец которые по пути к узлу будут стоять типа просто несколько щупалец которые стоят на пути к узлу и не дают пройти
 * как и все остальные элементы»): four to seven tentacles of flesh stand across a tunnel of the way to the node, from
 * its floor, its roof and its walls, close enough that nobody gets between them or round them ({@link TentacleRules});
 * each is struck through as the vine's grab's are (shears, a sword or an axe in three strikes, anything else in eight:
 * {@link HollowPart#cut}), comes apart at the cut, its piece falling limp, drying and dying away and its stump staying
 * (drawn by {@code tremor.client.hollow.parts.TentacleLooks}); once enough are cut for a player to fit through, the way
 * is open. As with the overgrown passage, nothing grows back and it waits as long as the player does; it goes with the
 * level. Each tentacle is a part ({@link HollowPart#TENTACLE}). Server thread.
 */
final class Tentacles extends Placed {
    /** It is first seen this many steps of its way before it (the fog's reach), and passed this many after. */
    static final int BEFORE = 3, AFTER = 3;

    private final List<HollowPart> stands = new ArrayList<>();
    /** The section it stands across ({@link TentacleRules#layout}'s), its tentacles there, the fewest to cut (a mask). */
    private boolean[][] open;
    private int lo, bottom, fewest, cuts;
    private List<TentacleRules.Stand> layout = List.of();
    /** How many are cut through so far, and whether that let a player through. */
    private int cutSeen;
    private boolean opened;

    private Tentacles() {
        super(EventKind.TENTACLES);
    }

    static Tentacles lay(Ways ways, int w) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
        for (int i : ways.candidates(w, BEFORE, AFTER, 10)) {
            Direction heading = Ways.straight(path, i);
            BlockPos cell = path.get(i);
            int[] cells = heading == null ? null : HollowParts.section(level, cell, heading);
            if (cells == null) {
                ways.miss(heading == null ? "bent" : "no tunnel");
                continue;
            }
            Direction aside = heading.getClockWise();
            int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE, bottom = Integer.MAX_VALUE, top = Integer.MIN_VALUE;
            for (int c = 0; c + 2 < cells.length; c += 3) {
                int a = across(cell, aside, cells[c], cells[c + 2]);
                lo = Math.min(lo, a);
                hi = Math.max(hi, a);
                bottom = Math.min(bottom, cells[c + 1]);
                top = Math.max(top, cells[c + 1]);
            }
            boolean[][] open = new boolean[hi - lo + 1][top - bottom + 1];
            for (int c = 0; c + 2 < cells.length; c += 3) {
                open[across(cell, aside, cells[c], cells[c + 2]) - lo][cells[c + 1] - bottom] = true;
            }
            // On level ground: no step up or down into it or out of it, no hole under the way's own cell (else they
            // stand in a pit below the eyes of one coming, or reach up a step out of their reach).
            if (path.get(i - 1).getY() != cell.getY() || path.get(i + 1).getY() != cell.getY()
                    || cell.getY() - 1 >= bottom && open[-lo][cell.getY() - 1 - bottom]) {
                ways.miss("not level");
                continue;
            }
            long seed = ways.seed ^ cell.asLong() * 0x2545F4914F6CDD1DL;
            TentacleRules.Thicket thicket = TentacleRules.layout(open, lo, bottom, seed,
                    TentacleRules.forcedCuts == null ? 0 : TentacleRules.forcedCuts);
            if (thicket == null) {
                ways.miss("no tentacles that bar it and open");
                continue;
            }
            Tentacles event = new Tentacles();
            event.path = path;
            event.answerStep = i;
            event.senseStep = Math.max(0, i - BEFORE);
            event.lay(level, cell, heading, cells, open, lo, bottom, thicket, seed);
            keepOpen(ways, cells);
            ways.take(w, i - BEFORE, i + AFTER);
            return event;
        }
        return null;
    }

    /** How far across the way {@code x, z} lies from {@code cell} (cells, toward {@code aside}). */
    private static int across(BlockPos cell, Direction aside, int x, int z) {
        return (x - cell.getX()) * aside.getStepX() + (z - cell.getZ()) * aside.getStepZ();
    }

    /** The point {@code u} across, {@code v} up and {@code s} along the way of the section at {@code cell}, in the world. */
    private static Vec3 world(BlockPos cell, Direction heading, double u, double v, double s) {
        Direction aside = heading.getClockWise();
        return new Vec3(cell.getX() + 0.5 + u * aside.getStepX() + s * heading.getStepX(), v,
                cell.getZ() + 0.5 + u * aside.getStepZ() + s * heading.getStepZ());
    }

    /** Lays its tentacles, one part each, and the points the films face. */
    private void lay(ServerLevel level, BlockPos cell, Direction heading, int[] cells, boolean[][] open, int lo, int bottom,
                     TentacleRules.Thicket thicket, long seed) {
        this.open = open;
        this.lo = lo;
        this.bottom = bottom;
        layout = thicket.stands();
        fewest = thicket.fewest();
        cuts = thicket.cuts();
        int strike = answerStep - 1; // where a player strikes them from
        List<Integer> first = new ArrayList<>();
        List<double[]> curves = new ArrayList<>();
        for (int k = 0; k < layout.size(); k++) {
            TentacleRules.Stand st = layout.get(k);
            double[] curve = new double[12];
            for (int p = 0; p < 4; p++) {
                Vec3 at = world(cell, heading, st.curve()[3 * p], st.curve()[3 * p + 1], st.curve()[3 * p + 2]);
                curve[3 * p] = at.x;
                curve[3 * p + 1] = at.y;
                curve[3 * p + 2] = at.z;
            }
            double[] cut = new double[3], middle = new double[3];
            TentacleRules.point(curve, TentacleRules.at(TentacleRules.lengths(curve, 32), st.cut()), cut);
            TentacleRules.point(curve, 0.5, middle);
            Vec3 a = world(cell, heading, st.u0(), st.v0(), -TentacleRules.SLAB);
            Vec3 b = world(cell, heading, st.u1(), st.v1(), TentacleRules.SLAB);
            CompoundTag geom = new CompoundTag();
            for (int j = 0; j < 12; j++) {
                geom.putDouble("c" + j, curve[j]);
            }
            geom.putDouble("root", st.root());
            geom.putDouble("tip", st.tip());
            geom.putDouble("cut", st.cut());
            geom.putDouble("cx", cut[0]);
            geom.putDouble("cy", cut[1]);
            geom.putDouble("cz", cut[2]);
            geom.putDouble("x0", Math.min(a.x, b.x));
            geom.putDouble("y0", Math.min(a.y, b.y));
            geom.putDouble("z0", Math.min(a.z, b.z));
            geom.putDouble("x1", Math.max(a.x, b.x));
            geom.putDouble("y1", Math.max(a.y, b.y));
            geom.putDouble("z1", Math.max(a.z, b.z));
            geom.putInt("way", heading.get3DDataValue());
            geom.putLong("seed", seed * 31 + k);
            stands.add(add(level, HollowPart.TENTACLE, FLESH, geom, new Vec3(middle[0], middle[1], middle[2])));
            curves.add(curve);
            // What a film strikes: the middle of it (a stroke counts anywhere on it; its cut is low, near the root).
            points.put("t" + (k + 1), new Vec3(middle[0], middle[1], middle[2]));
            steps.put("t" + (k + 1), strike);
            if ((cuts >> k & 1) != 0) {
                first.add(k);
            }
        }
        // The fewest to cut, for a film: left to right as one coming sees them, each where nothing still standing
        // covers it from the eyes of one at the step before them (else a stroke lands on the one in front).
        first.sort(Comparator.comparingDouble(k -> (layout.get(k).u0() + layout.get(k).u1()) / 2));
        Vec3 eye = Vec3.atBottomCenterOf(path.get(Math.max(0, strike))).add(0, Ways.EYE, 0);
        List<Integer> cut = new ArrayList<>();
        for (int n = 0, all = first.size(); n < all; n++) {
            int pick = first.get(0);
            Vec3 aim = null;
            for (int k : first) {
                aim = clear(eye, k, curves.get(k), cut);
                if (aim != null) {
                    pick = k;
                    break;
                }
            }
            first.remove(Integer.valueOf(pick));
            cut.add(pick);
            points.put("cut" + (n + 1), aim != null ? aim : points.get("t" + (pick + 1)));
            steps.put("cut" + (n + 1), strike);
        }
        double middleU = lo + (open.length - 1) / 2.0;
        answer = world(cell, heading, middleU, bottom + 1.0, 0);
        sense = answer;
        points.put("gap", world(cell, heading, thicket.gapU(), thicket.gapV() + 0.9, 0));
        steps.put("gap", strike);
        // A film's walk through it: stood square in front of the gap, then on straight along the way.
        points.put("front", world(cell, heading, thicket.gapU(), thicket.gapV(), -1));
        points.put("beyond", world(cell, heading, thicket.gapU(), thicket.gapV() + 1.5, 4));
        int past = Math.min(path.size() - 1, answerStep + AFTER);
        points.put("past", Vec3.atBottomCenterOf(path.get(past)).add(0, 1.4, 0));
        steps.put("past", past);
        for (int c = 0; c + 2 < cells.length; c += 3) { // no moving wall takes or leaves the rock they grow out of
            for (Direction side : Direction.values()) {
                held.add(BlockPos.asLong(cells[c] + side.getStepX(), cells[c + 1] + side.getStepY(), cells[c + 2] + side.getStepZ()));
            }
        }
        where = String.format(Locale.ROOT, "%d tentacles across %s at %s (a section %d by %d), %d to cut through for a gap "
                        + "%.1f across", layout.size(), heading.getName(), text(cell), open.length, open[0].length, fewest,
                thicket.gapU());
    }

    /**
     * A point of tentacle {@code k} (its line {@code curve}) within a stroke's reach of {@code eye} that no other tentacle
     * standing (all but those in {@code cut}) covers from there; null if there is none.
     */
    private Vec3 clear(Vec3 eye, int k, double[] curve, List<Integer> cut) {
        double[] p = new double[3];
        for (double t : new double[]{0.5, 0.4, 0.6, 0.3, 0.7, 0.25, 0.75, 0.2, 0.8, 0.15, 0.85}) {
            TentacleRules.point(curve, t, p);
            Vec3 at = new Vec3(p[0], p[1], p[2]), far = eye.add(at.subtract(eye).scale(1.3));
            var own = stands.get(k).getBoundingBox().clip(eye, far);
            if (own.isEmpty() || own.get().distanceTo(eye) > 2.9) {
                continue;
            }
            boolean covered = false;
            for (int o = 0; o < stands.size() && !covered; o++) {
                if (o != k && !cut.contains(o)) {
                    var other = stands.get(o).getBoundingBox().clip(eye, far);
                    // Their boxes share one slab and overlap a little: one entered as near is as good as in front.
                    covered = other.isPresent() && other.get().distanceTo(eye) < own.get().distanceTo(eye) + 0.02;
                }
            }
            if (!covered) {
                return at;
            }
        }
        return null;
    }

    /** Whether {@code part} is one of the fewest to cut through for a gap (a test's walk cuts those). */
    boolean toCut(HollowPart part) {
        int k = stands.indexOf(part);
        return k >= 0 && (cuts >> k & 1) != 0;
    }

    /** Whether enough are cut through for a player to pass. */
    boolean opened() {
        return opened;
    }

    @Override
    void tick(ServerLevel level, ServerPlayer player, long now) {
        int cut = 0, standing = 0;
        for (int k = 0; k < stands.size(); k++) {
            if (stands.get(k).gone()) {
                cut++;
            } else {
                standing |= 1 << k;
            }
        }
        if (cut != cutSeen) {
            cutSeen = cut;
            boolean was = opened;
            opened = TentacleRules.passes(open, lo, bottom, layout, standing);
            Tremor.LOGGER.info("Hollow events: tentacles: {} of {} cut through{}", cut, stands.size(),
                    opened ? was ? ", open" : ", the way is open" : ", still shut");
        }
    }

    @Override
    String describe() {
        return super.describe() + String.format(Locale.ROOT, " (%d of %d cut through, %s)", cutSeen, stands.size(),
                opened ? "open" : "shut");
    }
}
