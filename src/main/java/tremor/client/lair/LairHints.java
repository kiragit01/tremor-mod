package tremor.client.lair;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.Tags;
import tremor.client.hint.SpotHints;
import tremor.block.TremorBlocks;
import tremor.core.lair.Grip;
import tremor.core.lair.HeartRules;
import tremor.core.lair.MainNest;
import tremor.core.lair.NestDrag;
import tremor.core.lair.RaidRules;
import tremor.item.ResonantHelmetItem;
import tremor.lair.MiniTremor;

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
    private static final ItemStack IRON_PICKAXE = new ItemStack(Items.IRON_PICKAXE), IRON_SWORD = new ItemStack(Items.IRON_SWORD);
    /** Small ones and ticks this near the player are told (blocks). */
    private static final double MINIS = 10;

    /**
     * What this client last saw of a lair's lit point: which, how far cracked, how many burst, the times; the point
     * that burst last and when (its hint shown whole a moment as it goes).
     */
    private static final class Watch {
        int finger = -1, point = -1, cracked, burst, burstFinger = -1, burstPoint;
        long litAt, struckAt = Long.MIN_VALUE, burstAt;
        /** Its raid's bar seen (the heart touched). */
        boolean raided;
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
        cutting(s, NestDrag.hits(nest.hits, k), NestDrag.TENTACLE_LIFE, 0, 0);
    }

    /**
     * What cuts a nest's tentacle or strand, the strikes it takes, how far through it is: the full blows of the tool
     * shown that a part of {@code life} takes, a hand's and shears' by the part's own counts ({@link tremor.item.Blows#full}).
     */
    private static void cutting(SpotHints.Spot s, int hits, double life, int hand, int shears) {
        s.tool = SpotHints.carried(t -> t.is(Tags.Items.TOOLS_SHEAR) || t.is(ItemTags.SWORDS) || t.is(ItemTags.AXES));
        LocalPlayer player = Minecraft.getInstance().player;
        s.strikes = player == null ? 1 : NestDrag.blows(tremor.item.Blows.full(player, s.tool, life, hand, shears), life);
        s.done = Math.min(1, hits / (double) NestDrag.THROUGH);
    }

    /** Each tick: the strands hauling or clinging, and the heart's lit points. */
    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !SpotHints.on()) {
            WATCHED.clear();
            return;
        }
        long now = mc.level.getGameTime();
        minis(mc, player); // the hollow's too (its event of ticks), so before the lairs
        if (WorldLairClient.KNOWN.isEmpty()) {
            WATCHED.clear();
            return;
        }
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
                    tulip(known, nest, now);
                }
            }
            heart(known, eye, now);
            touch(known, eye);
            node(mc, player, known);
        }
    }

    /**
     * The ticks mending a crack as they cling (a blade's blow of 4 or more kills one: {@code HeartRules}), and the small
     * ones come up at a player in the resonant helmet, their ring lit only while the heart is open as they bite, the
     * moment a strike kills (the owner, 2026-12-05: «тоже надо»). Each its own hint; a kill shows its ring whole a moment.
     */
    private static void minis(Minecraft mc, LocalPlayer player) {
        boolean helmet = ResonantHelmetItem.worn(player);
        for (MiniTremor m : mc.level.getEntitiesOfClass(MiniTremor.class, player.getBoundingBox().inflate(MINIS))) {
            int state = m.state(), age = m.stateAge();
            boolean killed = state == MiniTremor.BURST && age < WHOLE;
            boolean mending = state == MiniTremor.MEND || state == MiniTremor.FEED || killed && m.struckMending();
            boolean small = !mending && helmet && (state == MiniTremor.UP || killed);
            if (!mending && !small) {
                continue;
            }
            SpotHints.Spot s = SpotHints.spot(mending ? SpotHints.Thing.MENDER : SpotHints.Thing.SMALL, m, 0);
            aimed(s, m.getX(), m.getY() + (mending ? 0.3 : 0.6), m.getZ(), 0.5);
            ItemStack blade = SpotHints.carried(t -> t.is(ItemTags.SWORDS) || t.is(ItemTags.AXES));
            s.tool = blade.isEmpty() ? IRON_SWORD : blade;
            s.done = killed ? 1 : 0;
            s.timed = small;
            s.open = small && (killed || HeartRules.open(age));
        }
    }

    /**
     * The heart of a lair not yet raided here (its raid's bar never seen, its grip whole): the fist, touch it (the
     * owner, 2026-12-05: «короче считай везде можно добавить»). Its bar coming while the player is by it: learnt.
     */
    private static void touch(WorldLairClient.Known known, Vec3 eye) {
        Watch w = WATCHED.computeIfAbsent(known, k -> new Watch());
        int[] h = known.shape().heartAt;
        double x = known.x + h[0] + 0.5, y = known.y + h[1] + 0.5, z = known.z + h[2] + 0.5;
        boolean raided = LairBar.raided(known);
        if (raided && !w.raided && eye.distanceTo(new Vec3(x, y, z)) < 6.5) {
            SpotHints.learn(SpotHints.Thing.TOUCH);
        }
        w.raided = raided;
        if (raided || known.stage < 0 || !whole(known) || known.takenAt != Long.MIN_VALUE) {
            return;
        }
        SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.TOUCH, known, 0);
        s.point(x, y, z);
        s.tool = ItemStack.EMPTY; // the fist: a touch, a strike or a use
    }

    /** A one-point spot the crosshair rests on within {@code r} blocks of it (its hint then shown before others near). */
    private static void aimed(SpotHints.Spot s, double x, double y, double z, double r) {
        s.points(1, true);
        s.at[0] = x;
        s.at[1] = y;
        s.at[2] = z;
        s.aim[0] = r;
        s.anchor = 0;
    }

    /** Whether every finger of {@code known}'s grip stands whole, no crack shown on it (a grip never touched). */
    private static boolean whole(WorldLairClient.Known known) {
        List<Grip.Finger> fingers = LairGrip.grip(known).fingers;
        for (int f = 0; f < fingers.size() && f < Grip.TOLD; f++) {
            if (Grip.gone(known.gripState, f) || Grip.cracked(known.gripState, f) > 0 || Grip.look(known.gripState, f, 0) != Grip.WHOLE) {
                return false;
            }
        }
        return true;
    }

    /** The node fallen at the heart's foot as the last tentacle let go: the mark, take it (taken: learnt). */
    private static void node(Minecraft mc, LocalPlayer player, WorldLairClient.Known known) {
        if (player.getInventory().hasAnyMatching(i -> i.is(TremorBlocks.NODE_ITEM.get()))) {
            SpotHints.learn(SpotHints.Thing.NODE);
        }
        if (known.stage >= 0 || known.takenAt != Long.MIN_VALUE) {
            return;
        }
        int[] h = known.shape().heartAt;
        AABB around = new AABB(known.x + h[0], known.y + h[1], known.z + h[2], known.x + h[0] + 1, known.y + h[1] + 1,
                known.z + h[2] + 1).inflate(8);
        for (ItemEntity e : mc.level.getEntitiesOfClass(ItemEntity.class, around, i -> i.getItem().is(TremorBlocks.NODE_ITEM.get()))) {
            SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.NODE, e, 0);
            s.point(e.getX(), e.getY() + 0.3, e.getZ());
            s.icon = SpotHints.Icon.GO;
        }
    }

    /**
     * The heart in an open tulip (as {@code NestHold.aim} takes it), to one who has stood by it a while: the blade
     * carried nearest (an iron sword if none), the strokes its life takes at that blade's full swing (the owner,
     * 2026-12-05: «тоже да»). Its life's share gone fills the ring.
     */
    private static void tulip(WorldLairClient.Known known, LairNests.Nest nest, long now) {
        if (nest.which != 0 || nest.died != Long.MIN_VALUE || nest.tulip == null || nest.tulip.shown() <= 0.6
                || NestHold.hung(known, nest, now)) {
            return;
        }
        SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.TULIP, nest, 0);
        aimed(s, known.x + nest.at[0] + 0.5, known.y + nest.at[1] + tremor.core.lair.TulipShape.HEART_UP, known.z + nest.at[2] + 0.5, 0.42);
        ItemStack blade = SpotHints.carried(t -> t.is(ItemTags.SWORDS) || t.is(ItemTags.AXES));
        s.tool = blade.isEmpty() ? IRON_SWORD : blade;
        double[] hit = {1}; // a hand's own, and the blade's
        s.tool.getAttributeModifiers().forEach(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.is(Attributes.ATTACK_DAMAGE)) {
                hit[0] += modifier.amount();
            }
        });
        s.strikes = (int) Math.ceil(nest.heartMost / hit[0]);
        s.done = 1 - nest.heartShare(now);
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
            cutting(s, NestDrag.hits(nest.hits, NestDrag.HAUL), NestDrag.CLING_LIFE, NestDrag.CLING_HAND, NestDrag.CLING_SHEARS);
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
            cutting(s, NestDrag.hits(nest.hits, NestDrag.HAUL), NestDrag.HAUL_LIFE, NestDrag.HAUL_HAND, NestDrag.HAUL_SHEARS);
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
