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
 * Event 10, the strands across the way (the owner, 2026-12-04: «в изнанке надо будет разрубать кучу щупалец которые по
 * пути к узлу будут стоять»; 2026-12-05, of the first take: «я думал чтоб эти жгуты прям наискосок и может свисали
 * слегка и чел бы их рубил и он типа на стенах бы свисали регдолом»): four to eight strands of flesh hang across a
 * tunnel of the way to the node, each a rope from one face of the rock to another, aslant and sagging
 * ({@link TentacleRules}, {@link StrandRope}); a body pulls them taut and they hold it back (each client its own
 * player: {@code tremor.client.hollow.parts.TentacleLooks}; here only {@link #hold}); each is wounded where it is
 * struck and torn where a wound has had its strokes ({@link HollowPart#cut}: the grab's rule), its halves left hanging
 * from their ends; once those left whole leave room for a player, the way is open. Nothing grows back and it waits as
 * long as the player does; it goes with the level. Each strand is a part ({@link HollowPart#TENTACLE}). Server thread.
 */
final class Tentacles extends Placed {
    /** It is first seen this many steps of its way before it (the fog's reach), and passed this many after. */
    static final int BEFORE = 3, AFTER = 3;

    private final List<HollowPart> stands = new ArrayList<>();
    /** The section it hangs across ({@link TentacleRules#layout}'s), its strands there, the fewest to tear (a mask). */
    private boolean[][] open;
    private int lo, bottom, fewest, cuts;
    private List<TentacleRules.Strand> layout = List.of();
    /** How many are torn so far, and whether that let a player through. */
    private int cutSeen;
    private boolean opened;
    /** The section's cell and the way's heading there; each strand's side of the player ({@link #hold}); where they last stood rightly. */
    private BlockPos cell;
    private Direction heading;
    private int[] side = new int[0];
    private Vec3 good;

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
                ways.miss("no strands that bar it and open");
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

    /** Lays its strands, one part each, and the points the films face. */
    private void lay(ServerLevel level, BlockPos cell, Direction heading, int[] cells, boolean[][] open, int lo, int bottom,
                     TentacleRules.Thicket thicket, long seed) {
        this.open = open;
        this.lo = lo;
        this.bottom = bottom;
        layout = thicket.strands();
        fewest = thicket.fewest();
        cuts = thicket.cuts();
        this.cell = cell;
        this.heading = heading;
        side = new int[layout.size()];
        int strike = answerStep - 1; // where a player strikes them from
        List<Integer> first = new ArrayList<>();
        for (int k = 0; k < layout.size(); k++) {
            TentacleRules.Strand st = layout.get(k);
            Vec3 a = world(cell, heading, st.a()[0], st.a()[1], st.a()[2]), b = world(cell, heading, st.b()[0], st.b()[1], st.b()[2]);
            Vec3 middle = at(st, 0.5);
            double x0 = Math.min(a.x, b.x), y0 = Math.min(a.y, b.y), z0 = Math.min(a.z, b.z);
            double x1 = Math.max(a.x, b.x), y1 = Math.max(a.y, b.y), z1 = Math.max(a.z, b.z);
            for (int p = 0; p < st.line().length; p += 3) {
                y0 = Math.min(y0, st.line()[p + 1]);
            }
            CompoundTag geom = new CompoundTag();
            geom.putDouble("ax", a.x);
            geom.putDouble("ay", a.y);
            geom.putDouble("az", a.z);
            geom.putDouble("bx", b.x);
            geom.putDouble("by", b.y);
            geom.putDouble("bz", b.z);
            geom.putDouble("length", st.length());
            geom.putDouble("size", st.size());
            geom.putDouble("x0", x0);
            geom.putDouble("y0", y0);
            geom.putDouble("z0", z0);
            geom.putDouble("x1", x1);
            geom.putDouble("y1", y1);
            geom.putDouble("z1", z1);
            geom.putInt("way", heading.get3DDataValue());
            geom.putLong("seed", seed * 31 + k);
            stands.add(add(level, HollowPart.TENTACLE, FLESH, geom, middle));
            points.put("t" + (k + 1), middle);
            steps.put("t" + (k + 1), strike);
            if ((cuts >> k & 1) != 0) {
                first.add(k);
            }
        }
        // The fewest to tear, for a film: left to right as one coming sees them, each struck where no other strand
        // still whole hangs before it (cut<n>), and at two more places along it, a third and two thirds (cut<n>a, b).
        first.sort(Comparator.comparingDouble(k -> (layout.get(k).a()[0] + layout.get(k).b()[0]) / 2));
        int torn = 0;
        for (int n = 0; n < first.size(); n++) {
            int k = first.get(n);
            TentacleRules.Strand st = layout.get(k);
            double clear = TentacleRules.clear(layout, k, torn);
            points.put("cut" + (n + 1), at(st, clear));
            points.put("cut" + (n + 1) + "a", at(st, clear < 0.5 ? clear : clear - 0.3));
            points.put("cut" + (n + 1) + "b", at(st, clear < 0.5 ? clear + 0.3 : clear));
            for (String name : new String[]{"", "a", "b"}) {
                steps.put("cut" + (n + 1) + name, strike);
            }
            torn |= 1 << k;
        }
        double middleU = lo + (open.length - 1) / 2.0;
        answer = world(cell, heading, middleU, bottom + 1.0, 0);
        sense = answer;
        points.put("gap", world(cell, heading, thicket.gapU(), thicket.gapV() + 0.9, 0));
        steps.put("gap", strike);
        // A film's walk through it: stood square in front of the gap, then on straight along the way.
        points.put("front", world(cell, heading, thicket.gapU(), thicket.gapV(), -1.2));
        points.put("beyond", world(cell, heading, thicket.gapU(), thicket.gapV() + 1.5, 4));
        // And into them whole: from the middle of the way a step before them.
        points.put("lean", world(cell, heading, middleU, cell.getY(), -1.6));
        points.put("into", world(cell, heading, middleU, cell.getY() + 1.4, 4));
        int past = Math.min(path.size() - 1, answerStep + AFTER);
        points.put("past", Vec3.atBottomCenterOf(path.get(past)).add(0, 1.4, 0));
        steps.put("past", past);
        for (int c = 0; c + 2 < cells.length; c += 3) { // no moving wall takes or leaves the rock they hang from
            for (Direction dir : Direction.values()) {
                held.add(BlockPos.asLong(cells[c] + dir.getStepX(), cells[c + 1] + dir.getStepY(), cells[c + 2] + dir.getStepZ()));
            }
        }
        where = String.format(Locale.ROOT, "%d strands across %s at %s (a section %d by %d), %d to tear for a gap "
                        + "%.1f across", layout.size(), heading.getName(), text(cell), open.length, open[0].length, fewest,
                thicket.gapU());
    }

    /** The place {@code t} (0..1) along strand {@code st} as it hangs at rest, in the world. */
    private Vec3 at(TentacleRules.Strand st, double t) {
        int i = 3 * (int) Math.round(Math.max(0, Math.min(1, t)) * (st.line().length / 3 - 1));
        return world(cell, heading, st.line()[i], st.line()[i + 1], st.line()[i + 2]);
    }

    /** The place {@code t} (0..1) along the strand {@code part} as it hangs at rest; null if it is none of these. */
    Vec3 at(HollowPart part, double t) {
        int k = stands.indexOf(part);
        return k < 0 ? null : at(layout.get(k), t);
    }

    /**
     * Nobody walks through a strand left whole. A player's own client holds them back as the strands they pull taut
     * let them no further; the server only watches: a strand whose line crosses the player's body, seen along the way,
     * is before them or behind them, as it was when it first crossed it, and stays so while it crosses it; a body that
     * has gone on past such a strand farther than the strand can be pulled has walked through it (a modified client,
     * or one that never got the strands), and is put back where it last stood rightly: its place only, never its
     * look. One moved by a test (a glide, a walk through) or over more than a block and a half in a tick is left be.
     */
    private void hold(ServerPlayer player) {
        Direction aside = heading.getClockWise();
        double x = player.getX() - cell.getX() - 0.5, z = player.getZ() - cell.getZ() - 0.5;
        double pu = x * aside.getStepX() + z * aside.getStepZ(), ps = x * heading.getStepX() + z * heading.getStepZ();
        double py = player.getY(), top = py + player.getBbHeight(), half = player.getBbWidth() / 2;
        if (player.isSpectator() || player.noPhysics || Math.abs(ps) > 4 || HollowEvents.driven(player)
                || good != null && good.distanceToSqr(player.position()) > 1.5 * 1.5) {
            java.util.Arrays.fill(side, 0);
            good = player.position();
            return;
        }
        boolean through = false;
        for (int k = 0; k < layout.size(); k++) {
            TentacleRules.Strand st = layout.get(k);
            double reach = st.reach(), sum = 0;
            int crossing = 0;
            for (int p = 0; p < st.line().length && !stands.get(k).gone(); p += 3) {
                if (Math.abs(st.line()[p] - pu) < half + reach && st.line()[p + 1] > py - reach && st.line()[p + 1] < top + reach) {
                    sum += st.line()[p + 2];
                    crossing++;
                }
            }
            if (crossing == 0) {
                side[k] = 0;
                continue;
            }
            double past = ps - sum / crossing;
            if (side[k] == 0) {
                side[k] = past < 0 ? -1 : 1;
            }
            through |= past * side[k] < -(half + st.give() + 0.25);
        }
        if (!through) {
            good = player.position();
        } else if (good != null) {
            Tremor.LOGGER.info("Hollow events: tentacles: {} went through a strand left whole, put back", player.getGameProfile().getName());
            player.teleportTo(player.serverLevel(), good.x, good.y, good.z, java.util.Set.of(
                    net.minecraft.world.entity.RelativeMovement.X_ROT, net.minecraft.world.entity.RelativeMovement.Y_ROT), 0, 0);
        }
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
        hold(player);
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
            Tremor.LOGGER.info("Hollow events: tentacles: {} of {} torn{}", cut, stands.size(),
                    opened ? was ? ", open" : ", the way is open" : ", still shut");
        }
    }

    @Override
    String describe() {
        return super.describe() + String.format(Locale.ROOT, " (%d of %d torn, %s)", cutSeen, stands.size(),
                opened ? "open" : "shut");
    }
}
