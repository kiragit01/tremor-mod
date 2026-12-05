package tremor.client.lair;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.Tags;
import tremor.client.hint.SpotHints;
import tremor.core.lair.Grip;
import tremor.core.lair.MainNest;
import tremor.core.lair.NestDrag;
import tremor.core.lair.RaidRules;

/**
 * The lair's things hinted ({@link SpotHints}): the tentacles holding a hung player (told by {@link NestHold#draw}'s
 * one call, as drawn), the strand hauling someone to its nest (to the others: the one hauled cannot strike it) or
 * clinging to legs in a lair's closing, and the lit point of the tentacles holding the heart in a raid. Shears, a
 * sword or an axe cut a nest's tentacle or strand in 3 strikes, a bare hand in 8 ({@code MainNests.strike}); an iron
 * pickaxe bursts a lit point in 3, a diamond or netherite one in 2 ({@code WorldLairs}). Nobody striking the heart's
 * tentacles for {@value #HEART_IDLE} ticks, the hint is due to everyone in the lair (the owner, 2026-12-05: «на
 * щупальца которые держат сердце в логове типа со временем если чел не бьет то тоже всем показывать куда и чем бить»).
 */
final class LairHints {
    /** Nobody has struck the lit point for this long (ticks; or since it lit): everyone in the lair is shown it. */
    static final int HEART_IDLE = 15 * 20;
    private static final ItemStack IRON_PICKAXE = new ItemStack(Items.IRON_PICKAXE);

    /**
     * What this client last saw of a lair's lit point: which, how far cracked, how many burst, the times; the point
     * that burst last and when (its hint shown whole a moment as it goes).
     */
    private static final class Watch {
        int finger = -1, point = -1, cracked, burst, burstFinger = -1, burstPoint;
        long litAt, struckAt = Long.MIN_VALUE, burstAt;
    }

    /** A point burst, its hint is shown whole this long (ticks) as it goes. */
    private static final int WHOLE = 10;

    private static final Map<WorldLairClient.Known, Watch> WATCHED = new HashMap<>();

    private LairHints() {
    }

    /** NestHold's one call each frame: tentacle {@code k} of {@code nest} as drawn ({x, y, z, size, .., along} a lump). */
    static void tentacle(LairNests.Nest nest, int k, List<double[]> lumps, double now) {
        if (!SpotHints.on() || nest.freeAt >= 0 || nest.drag == null || now - nest.holdAt < nest.drag.hang()) {
            return;
        }
        SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.HUNG, nest, k);
        int n = lumps.size(), gash = 0;
        s.points(n, true);
        double nearest = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            double[] l = lumps.get(i);
            s.at[3 * i] = l[0];
            s.at[3 * i + 1] = l[1];
            s.at[3 * i + 2] = l[2];
            s.aim[i] = Math.max(0.28, l[3] * 1.6); // NestHold.aim's own test
            if (Math.abs(l[8] - 0.5) < nearest) { // its middle, where the gash opens
                nearest = Math.abs(l[8] - 0.5);
                gash = i;
            }
        }
        s.anchor = gash;
        cutting(s, NestDrag.hits(nest.hits, k));
    }

    /** What cuts a nest's tentacle or strand, the strikes it takes, how far through it is. */
    private static void cutting(SpotHints.Spot s, int hits) {
        s.tool = SpotHints.carried(t -> t.is(Tags.Items.TOOLS_SHEAR) || t.is(ItemTags.SWORDS) || t.is(ItemTags.AXES));
        s.strikes = (int) Math.ceil(NestDrag.THROUGH / (double) (s.tool.isEmpty() ? NestDrag.BARE : NestDrag.TOOL));
        s.done = Math.min(1, hits / (double) NestDrag.THROUGH);
    }

    /** Each tick: the strands hauling or clinging, and the heart's lit points. */
    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !SpotHints.on() || WorldLairClient.KNOWN.isEmpty()) {
            WATCHED.clear();
            return;
        }
        long now = mc.level.getGameTime();
        Vec3 eye = player.getEyePosition();
        WATCHED.keySet().removeIf(known -> !WorldLairClient.KNOWN.containsValue(known));
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level != mc.level || !known.near(eye.x, eye.y, eye.z, 24)) {
                continue;
            }
            LairNests.Nest[] nests = LairNests.cached(known);
            for (LairNests.Nest nest : nests == null ? new LairNests.Nest[0] : nests) {
                if (nest != null) {
                    strand(mc, known, nest, now);
                }
            }
            heart(known, eye, now);
        }
    }

    /**
     * The strand of {@code nest}: hauling someone to the nest (hinted to the others where it lifts off the floor toward
     * their legs), or clinging to someone's legs in a lair's closing (at the coil on the legs, for them too).
     */
    private static void strand(Minecraft mc, WorldLairClient.Known known, LairNests.Nest nest, long now) {
        Entity e = nest.held < 0 ? null : mc.level.getEntity(nest.held);
        if (e == null || nest.way == null) {
            return;
        }
        double t = now - nest.holdAt;
        if (nest.phase == MainNest.CLING) {
            SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.HAUL, nest, 0);
            s.point(e.getX(), e.getY() + 0.3, e.getZ());
            cutting(s, NestDrag.hits(nest.hits, NestDrag.HAUL));
        } else if (nest.phase == MainNest.HOLD && nest.drag != null && nest.haul != null && t < nest.drag.end()
                && e != mc.player && (nest.freeAt < 0 || now - nest.freeAt < WHOLE)) { // just cut: whole a moment as it goes
            // Where it lifts off the floor toward the legs (NestHold.rope's own: the floor of its way, LAND short of them).
            double lift = Math.max(0, nest.drag.arc(Math.min(t, nest.drag.end())) - NestDrag.LAND);
            double[] p = nest.way.along(lift);
            int side = nest.way.face(nest.way.index(lift))[3];
            SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.HAUL, nest, 0);
            s.point(known.x + p[0] + tremor.core.shape.WebTexels.DX[side] * 0.1,
                    known.y + p[1] + tremor.core.shape.WebTexels.DY[side] * 0.1,
                    known.z + p[2] + tremor.core.shape.WebTexels.DZ[side] * 0.1);
            cutting(s, NestDrag.hits(nest.hits, NestDrag.HAUL));
        }
    }

    /**
     * The lit point of {@code known}'s grip, if a crack is open, each point its own hint: with the pickaxe carried
     * nearest (an iron one if none fits), how far it is cracked; due to everyone in the lair once nobody has struck it
     * {@link #HEART_IDLE} ticks. A point burst, its hint goes with its ring whole.
     */
    private static void heart(WorldLairClient.Known known, Vec3 eye, long now) {
        if (known.stage < 0) {
            WATCHED.remove(known);
            return;
        }
        List<Grip.Finger> fingers = LairGrip.grip(known).fingers;
        int finger = -1, point = -1, burst = 0;
        for (int f = 0; f < fingers.size() && f < Grip.TOLD; f++) {
            if (Grip.gone(known.gripState, f)) {
                continue;
            }
            for (int i = 0; i < fingers.get(f).points().size(); i++) {
                int look = Grip.look(known.gripState, f, i);
                burst += look == Grip.BURST ? 1 : 0;
                if (look == Grip.LIT && finger < 0) {
                    finger = f;
                    point = i;
                }
            }
        }
        Watch w = WATCHED.computeIfAbsent(known, k -> new Watch());
        int cracked = finger < 0 ? 0 : Grip.cracked(known.gripState, finger);
        if (finger >= 0 && w.finger < 0) {
            w.litAt = now; // a crack has opened
        } else if (burst > w.burst || finger >= 0 && finger == w.finger && point == w.point && cracked > w.cracked) {
            w.struckAt = now; // a strike landed (a point burst, or the lit one cracked further)
        }
        int[] h = known.shape().heartAt;
        int[] heart = {known.x + h[0], known.y + h[1], known.z + h[2]};
        if (burst > w.burst && w.finger >= 0) { // the lit point burst: its hint goes, its ring whole
            w.burstFinger = w.finger;
            w.burstPoint = w.point;
            w.burstAt = now;
        }
        if (w.burstFinger >= 0 && now - w.burstAt < WHOLE && w.burstFinger < fingers.size()) {
            SpotHints.Spot s = point(known, fingers.get(w.burstFinger), w.burstFinger, w.burstPoint, heart);
            s.done = 1;
        }
        w.finger = finger;
        w.point = point;
        w.cracked = cracked;
        w.burst = burst;
        if (finger < 0) {
            return;
        }
        SpotHints.Spot s = point(known, fingers.get(finger), finger, point, heart);
        ItemStack pick = SpotHints.carried(i -> i.isCorrectToolForDrops(Blocks.DIAMOND_ORE.defaultBlockState()));
        s.tool = pick.isEmpty() ? IRON_PICKAXE : pick; // what it takes
        s.strikes = pick.isCorrectToolForDrops(Blocks.OBSIDIAN.defaultBlockState()) ? RaidRules.HITS_HARD : RaidRules.HITS;
        s.done = cracked / (double) RaidRules.CRACKED;
        s.due = now - Math.max(w.litAt, w.struckAt) >= HEART_IDLE && known.near(eye.x, eye.y, eye.z, 0);
    }

    /**
     * The hint of point {@code i} of finger {@code f} of {@code known}'s grip, each point its own: where it is struck
     * (on the finger's outer side, as {@code GripTouch} takes the stroke), and a little down and up the finger, its
     * way on the screen for where the hint sits.
     */
    private static SpotHints.Spot point(WorldLairClient.Known known, Grip.Finger on, int f, int i, int[] heart) {
        SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.HEART, known, f * 16 + i);
        double t = on.pointT(i), step = 0.5 / on.points().size();
        s.points(3, false);
        for (int j = 0; j < 3; j++) {
            double[] p = on.side(Math.max(0, Math.min(1, t + (j - 1) * step)), heart, 0.04);
            s.at[3 * j] = p[0];
            s.at[3 * j + 1] = p[1];
            s.at[3 * j + 2] = p[2];
        }
        s.anchor = 1;
        return s;
    }
}
