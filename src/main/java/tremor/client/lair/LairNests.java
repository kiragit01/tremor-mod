package tremor.client.lair;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4fStack;
import tremor.Tremor;
import tremor.core.lair.LairShape;
import tremor.core.lair.MainNest;
import tremor.core.shape.NestStrand;
import tremor.core.shape.SwallowBlots;
import tremor.core.shape.VineTendrils;
import tremor.core.shape.WebTexels;

/**
 * Draws the main nests of the lairs' caves ({@link MainNest}; the owner, 2026-12-03: «свой органически живой
 * визуал, от которого будет отходить лоза»): in the middle of each cave on the way a tulip of the creature's flesh
 * ({@link NestTulip}), shut and breathing asleep, ajar while a strand of it is out, open wide as a cup while it holds
 * someone; its strands, the lair's own vine, curled round it on the floor in hard pixels as the web is drawn
 * ({@link NestStrand#curls}), lit by the cave's own light. Render thread.
 */
public final class LairNests {
    private static final ResourceLocation FLESH = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/lair_vein");
    /** Its lumps are drawn this far from the camera at most (blocks), its strands this far, their dark texels this far. */
    private static final double FAR = 64, STRANDS_FAR = 40, RIM_FAR = 20;
    /** A strand's texels lie this far off their face (blocks), more far off; its dark texels keep this much colour. */
    private static final float LIFT = 0.0045f, LIFT_DISTANCE = 16, RIM = 0.55f;
    /**
     * The creeping strand's tip: its middle reaches as far as it is out, its edges this much less (blocks), so it ends
     * in a point; each texel's own number moves that this much either way, so the point is ragged.
     */
    private static final double POINT = 0.45, RAG = 0.3;
    /** A part cut off dies away from the cut out this fast (blocks a tick), darkening this far ahead of where it is gone. */
    private static final double DIE = 0.2, WITHER = 0.9;

    /**
     * One strand of a main nest as this client keeps it: where, its nest's lumps and curls' faces (and their rectangles,
     * worked out once, for its first strand; the others share them).
     */
    static final class Nest {
        final int cave;
        /** Which of its nest's strands it is ({@link MainNest#STRANDS}); the first draws the clump and curls. */
        final int which;
        final int[] at;
        final long seed;
        final List<VineTendrils.Face> curls;
        final int[][] bright, dark;
        /** Its strand as last told: what it does, its tip at game time {@code told} and how fast it goes from there. */
        int phase;
        double tip, rate;
        long told;
        int[] legs = new int[0];
        NestStrand.Way way;
        Strand strand;
        /** Its nest's tulip as this client has it (its first strand's alone). */
        NestTulip.State tulip;
        /** Its nest's heart as last told (its first strand's alone): its life of its whole at {@code heartAt}, healing so much a tick from then; when it was last struck. */
        double heart = Double.NaN, heartMost = tremor.core.lair.NestHeart.LIFE, heartHeals;
        long heartAt, heartStruck = Long.MIN_VALUE;
        /**
         * Its tulip's snakes as last told ({@link NestSnakes}; its first strand's alone): when it opened (Long.MIN_VALUE:
         * shut) and when this client saw it shut, their strikes taken, when each strike began, at whom, when each last
         * dodged; and as this client draws them: where each lunges (for which strike), which way each faces and when that
         * was eased last, when it last saw each struck, for which opening it tore each cut one.
         */
        long opened = Long.MIN_VALUE, shutAt = Long.MIN_VALUE;
        /** When its nest died as last told (its first strand's alone; Long.MIN_VALUE: it lives; 0: long ago), and how. */
        long died = Long.MIN_VALUE;
        int death;
        /**
         * Its breath as last told (its first strand's alone, {@link tremor.core.lair.NestRoots#breath}): where it stood
         * when its nest was last angered, then, and how angry; when a horn or a bell last flared its tulip open.
         */
        double breathFrom, anger;
        long angerAt, flared = Long.MIN_VALUE;

        /** Where its nest's breath is at {@code now} (its first strand's). */
        double breath(double now) {
            return tremor.core.lair.NestRoots.breath(breathFrom, angerAt, anger, now);
        }
        /**
         * Its tulip's roots as last told ({@link tremor.core.lair.NestRoots}; its first strand's alone): whether they stand
         * loose, each root's state and when that last changed.
         */
        boolean loose;
        final int[] rootState = new int[tremor.core.lair.NestRoots.MOST];
        final long[] rootAt = new long[tremor.core.lair.NestRoots.MOST], rootJerk = new long[tremor.core.lair.NestRoots.MOST];
        /**
         * Each root as last told: how far drawn out of the floor (lumps), the way it is drawn out toward, how far the vine is
         * wound round it; when this client saw its tie torn (Long.MIN_VALUE: not); when its last root was tied (the tulip
         * dying from then; Long.MIN_VALUE: not).
         */
        final float[] rootPull = new float[tremor.core.lair.NestRoots.MOST], rootYaw = new float[tremor.core.lair.NestRoots.MOST],
                rootTie = new float[tremor.core.lair.NestRoots.MOST];
        final long[] rootTorn = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
        long strangled = Long.MIN_VALUE;
        int snakeHits;
        final long[] snakeAt = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE}, snakeDodge = {Long.MIN_VALUE, Long.MIN_VALUE,
                Long.MIN_VALUE}, snakeToFor = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE}, snakeTorn = {Long.MIN_VALUE,
                Long.MIN_VALUE, Long.MIN_VALUE}, snakeReel = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE},
                snakeCut = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
        final int[] snakeAim = {-1, -1, -1};
        final double[][] snakeTo = new double[3][];
        final double[] snakeFace = {Double.NaN, Double.NaN, Double.NaN}, snakeFaceAt = new double[3], snakeHitSeen = {-1, -1, -1};

        /** How much of its whole life its heart has now (1: whole). */
        double heartShare(double now) {
            return Double.isNaN(heart) ? 1 : Math.max(0, Math.min(heartMost, heart + heartHeals * Math.max(0, now - heartAt))) / heartMost;
        }
        /** The part cut off it last, dying from {@code cut} out to {@code cutEnd} from {@code cutAt}. */
        Strand dying;
        double cut, cutEnd;
        long cutAt = Long.MIN_VALUE;
        /**
         * Whom it holds (an entity id; -1: none) since {@code holdAt} and the film of it ({@link NestHold}), its
         * tentacles struck so far, when the last went through (-1: not yet); when this client saw each go through and
         * last saw each struck (-1: not yet).
         */
        int held = -1, hits;
        /** Where the strand hauling them was struck last (blocks from the legs along it; below 0: not struck). */
        double haulAt = -1;
        long holdAt = Long.MIN_VALUE, freeAt = -1;
        tremor.core.lair.NestDrag drag;
        /** The body hauled as a weight by the strand ({@link tremor.core.lair.NestHaul.Weight}), worked out with the drag. */
        tremor.core.lair.NestHaul.Weight haul;
        final double[] cutSeen = new double[tremor.core.lair.NestDrag.TENTACLES],
                hitSeen = new double[tremor.core.lair.NestDrag.TENTACLES + 1]; // the hauling strand's the last
        /**
         * The hits on the body it hangs this client has heard of, the latest few: {when it swings from (as soon as told,
         * so nothing jumps), the push the way the body goes x, z} ({@link NestHold#swung}); the last one told.
         */
        final java.util.ArrayDeque<double[]> sways = new java.util.ArrayDeque<>();
        long swayTold = Long.MIN_VALUE;
        /**
         * When it last squeezed the body it hangs, as told (a blow at its heart by someone else: its tentacles tighten,
         * {@link NestHold}); till when its nest flinches with its tulip held open (its first strand's alone; the one it
         * held just cut free, {@link NestTulip#ease}).
         */
        long squeezeAt = Long.MIN_VALUE, flinchUntil = Long.MIN_VALUE;
        /** When the ground under its way was last looked at ({@link #relay}); its part shed then, withering from {@code shedFrom} to {@code shedTo}. */
        long checked;
        Strand shed;
        double shedFrom, shedTo, shedAt;

        Nest(LairShape shape, long lairSeed, int cave, int which, Nest first) {
            this.cave = cave;
            this.which = which;
            seed = MainNest.seed(lairSeed, cave, which);
            breathFrom = tremor.core.lair.NestRoots.start(seed);
            if (first != null) { // its nest's, kept with the first strand
                at = first.at;
                curls = first.curls;
                bright = first.bright;
                dark = first.dark;
                return;
            }
            at = MainNest.at(shape, cave);
            curls = NestStrand.curls(shape::air, at, seed);
            bright = new int[curls.size()][];
            dark = new int[curls.size()][];
            for (int f = 0; f < curls.size(); f++) {
                bright[f] = rects(curls.get(f), true);
                dark[f] = rects(curls.get(f), false);
            }
        }
    }

    /**
     * A strand's texels by face as {@link NestStrand.Way#ink} lays them, and for each face its texels' least and most
     * reach along it and their rectangles whole (most faces are drawn whole: worked out once).
     */
    static final class Strand {
        final List<VineTendrils.Face> faces;
        final float[] least, most;
        final int[][] bright, dark;

        Strand(List<VineTendrils.Face> faces) {
            this.faces = faces;
            least = new float[faces.size()];
            most = new float[faces.size()];
            bright = new int[faces.size()][];
            dark = new int[faces.size()][];
            for (int f = 0; f < faces.size(); f++) {
                VineTendrils.Face face = faces.get(f);
                float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
                for (int i = 0; i < face.texels.length; i++) {
                    lo = Math.min(lo, face.arc[i]);
                    hi = Math.max(hi, face.arc[i]);
                }
                least[f] = lo - (float) RAG;
                most[f] = hi + (float) (POINT + RAG);
                bright[f] = rects(face, true);
                dark[f] = rects(face, false);
            }
        }
    }

    private static final Map<WorldLairClient.Known, Nest[]> NESTS = new WeakHashMap<>();
    private static final int[] ROWS = new int[16];
    private static final float[] shade = new float[6];
    private static long logNanos, logMost, logFrames, logQuads;

    private LairNests() {
    }

    /** Whether the nests are drawn at all ({@code probe nest-off|nest-on}: their frame's cost against none, as in 2.1.0). */
    static boolean drawn = true;

    /**
     * A strand's texels left out where nothing holds them now or no room is left ({@code probe nest-held-off}: drawn
     * where they were laid all the same, as before, to film the two side by side).
     */
    static boolean held = true;

    /** The dev switch: {@code off} or {@code on}; {@code held-off} or {@code held-on}. */
    public static String dev(String what) {
        if (what.startsWith("breath-") || what.startsWith("death-")) {
            return NestTulip.dev(what);
        }
        if (what.equals("held-off") || what.equals("held-on")) {
            held = what.equals("held-on");
            return "probe: the strands' texels " + (held ? "left out where nothing holds them" : "drawn where they were laid");
        }
        if (!what.equals("off") && !what.equals("on")) {
            throw new IllegalArgumentException("nest-off|nest-on|nest-held-off|nest-held-on");
        }
        drawn = what.equals("on");
        return "probe: the main nests " + (drawn ? "drawn" : "not drawn");
    }

    /**
     * The strands of the main nests of {@code known}, cave c's {@link MainNest#STRANDS} from c times as many, the heart's
     * none (null there), worked out once.
     */
    static Nest[] nests(WorldLairClient.Known known) {
        return NESTS.computeIfAbsent(known, k -> {
            LairShape shape = k.shape();
            Nest[] out = new Nest[shape.chambers.size() * MainNest.STRANDS];
            for (int c = 0; c < shape.chambers.size(); c++) {
                for (int s = 0; s < MainNest.STRANDS && !shape.chambers.get(c).heart; s++) {
                    out[c * MainNest.STRANDS + s] = new Nest(shape, k.seed, c, s, out[c * MainNest.STRANDS]);
                }
            }
            return out;
        });
    }

    /**
     * {@code nest}'s way to the sounds {@code legs} as the server laid it: each leg kept off its nest's other strands as
     * they lie now ({@link MainNest#avoid}) and off its own way so far ({@link MainNest#leg}); only the one added since it
     * was last told, if that is all that changed.
     */
    private static NestStrand.Way way(WorldLairClient.Known known, Nest[] nests, Nest nest, int[] legs, boolean whole) {
        if (legs.length == 0) {
            return null;
        }
        List<NestStrand.Way> others = new ArrayList<>();
        for (int s = 0; s < MainNest.STRANDS; s++) {
            Nest o = nests[nest.cave * MainNest.STRANDS + s];
            if (o != nest && o.way != null) {
                others.add(o.way);
            }
        }
        int n = legs.length / MainNest.LEG;
        boolean on = !whole && nest.way != null && nest.legs.length == legs.length - MainNest.LEG
                && java.util.Arrays.equals(nest.legs, 0, nest.legs.length, legs, 0, nest.legs.length);
        // shortcut: told of it late (come near while it was out), its earlier legs keep off the others as they lie now,
        // not as they lay when it was sent there; exact again once it has rested.
        java.util.Set<Long> avoid = MainNest.avoid(nest.at, others);
        NestStrand.Way way = on ? nest.way : null;
        tremor.core.path.PathMap.Cells ground = tremor.lair.NestGround.of(known.level, known.shape(), known.x, known.y, known.z);
        for (int i = on ? n - 1 : 0; i < n; i++) {
            way = MainNest.leg(way, ground, nest.at, legs, i, nest.seed, avoid);
        }
        return way;
    }

    /**
     * Every few ticks it is drawn, whether the ground under {@code nest}'s way (out, lying or drawing back) is as it was:
     * a block broken under it or put on it since, its way laid anew from the sounds it was sent to, over the ground as it
     * is now, as the server lays it ({@code tremor.lair.MainNests#relay}).
     */
    private static void relay(WorldLairClient.Known known, Nest[] nests, Nest nest, long now) {
        if (nest.way == null || nest.phase == MainNest.HOLD || nest.phase == MainNest.CLING || now - nest.checked < 4) {
            return;
        }
        nest.checked = now;
        if (nest.way.holds(tremor.lair.NestGround.of(known.level, known.shape(), known.x, known.y, known.z))) {
            return;
        }
        NestStrand.Way old = nest.way;
        Strand was = nest.strand;
        double tip = tipNow(nest, now);
        nest.way = way(known, nests, nest, nest.legs, true);
        nest.strand = nest.way == null || nest.way.size() < 2 ? null
                : new Strand(nest.way.ink(tremor.core.math.SeedMix.of(nest.seed, 0x1C4)));
        double keep = nest.way == null ? 0 : NestStrand.Way.same(old, nest.way);
        if (was != null && keep < Math.min(tip, old.length())) { // its part past where the ways part withers, the tip creeps on from there
            nest.shed = was;
            nest.shedFrom = keep;
            nest.shedTo = Math.min(tip, old.length());
            nest.shedAt = now;
            nest.tip = keep;
            nest.told = now;
        }
    }

    /** The main nests of {@code known} if this client has worked them out (null: not yet). */
    static Nest[] cached(WorldLairClient.Known known) {
        return NESTS.get(known);
    }

    /**
     * The server tells of a main nest's strand ({@code tremor.lair.MainNests}): its way worked out anew when the sounds it
     * was sent to changed (the same as there, from the lair's shape); a new cut keeps the strand as it lay, its part from
     * the cut out dying away.
     */
    public static void accept(tremor.network.TremorNestPayload p) {
        ClientLevel level = Minecraft.getInstance().level;
        WorldLairClient.Known known = WorldLairClient.KNOWN.get(p.id());
        if (level == null || known == null || known.level != level) {
            return;
        }
        Nest[] nests = nests(known);
        int i = p.cave() * MainNest.STRANDS + p.strand();
        Nest nest = p.cave() >= 0 && p.strand() >= 0 && p.strand() < MainNest.STRANDS && i < nests.length ? nests[i] : null;
        if (nest == null) {
            return;
        }
        if (!java.util.Arrays.equals(nest.legs, p.legs())) {
            nest.way = way(known, nests, nest, p.legs(), false);
            nest.legs = p.legs();
            nest.strand = nest.way == null || nest.way.size() < 2 ? null
                    : new Strand(nest.way.ink(tremor.core.math.SeedMix.of(nest.seed, 0x1C4)));
        }
        if (p.cut() >= 0 && p.cutAt() != nest.cutAt) {
            nest.cutAt = p.cutAt();
            nest.cut = p.cut();
            nest.cutEnd = p.cutEnd();
            // Told of it late (come near after): what is left of it then.
            nest.dying = level.getGameTime() - p.cutAt() > (p.cutEnd() - p.cut() + WITHER) / DIE ? null : nest.strand;
        }
        if (nest.phase == MainNest.HOLD && nest.drag != null && nest.haul != null
                && tremor.core.lair.NestDrag.hits(p.hits(), tremor.core.lair.NestDrag.HAUL) >= tremor.core.lair.NestDrag.THROUGH
                && tremor.core.lair.NestDrag.hits(nest.hits, tremor.core.lair.NestDrag.HAUL) < tremor.core.lair.NestDrag.THROUGH) {
            NestHold.cutHaul(known, nest, p.haulAt(), level.getGameTime()); // torn as this client draws it now, before it lets go
        }
        if (nest.phase == MainNest.CLING && p.phase() != MainNest.CLING) {
            NestHold.unclung(known, nest, level.getGameTime()); // torn off or cut: its line falls as this client draws it now
        }
        NestHold.told(known, nest, p.held(), p.phase());
        if (p.phase() == MainNest.HOLD && p.holdAt() != nest.holdAt && nest.way != null) {
            nest.drag = new tremor.core.lair.NestDrag(p.tip(), p.hang()); // where the server hangs them, apart from the others
            nest.haul = new tremor.core.lair.NestHaul.Weight(nest.way,
                    tremor.lair.NestGround.of(known.level, known.shape(), known.x, known.y, known.z), nest.drag,
                    tremor.core.math.SeedMix.of(nest.seed, p.holdAt()));
            nest.hits = 0;
            java.util.Arrays.fill(nest.cutSeen, -1);
            java.util.Arrays.fill(nest.hitSeen, -1);
            nest.sways.clear();
        }
        if (p.swayAt() != Long.MIN_VALUE && p.swayAt() != nest.swayTold) {
            nest.swayTold = p.swayAt();
            if (level.getGameTime() - p.swayAt() < 20) { // told of an old one late (come near after): long still
                nest.sways.addLast(new double[]{Math.max(p.swayAt(), level.getGameTime()), p.swayX(), p.swayZ()});
                while (nest.sways.size() > 6) {
                    nest.sways.removeFirst();
                }
            }
        }
        double now = level.getGameTime();
        for (int k = 0; k <= tremor.core.lair.NestDrag.HAUL; k++) {
            int was = tremor.core.lair.NestDrag.hits(nest.hits, k), is = tremor.core.lair.NestDrag.hits(p.hits(), k);
            if (p.phase() == MainNest.HOLD && is > was) {
                nest.hitSeen[k] = now;
                if (k < tremor.core.lair.NestDrag.TENTACLES && is >= tremor.core.lair.NestDrag.THROUGH && nest.cutSeen[k] < 0) {
                    nest.cutSeen[k] = now;
                }
            }
        }
        nest.held = p.held();
        nest.holdAt = p.holdAt();
        nest.hits = p.hits();
        nest.squeezeAt = p.squeezeAt();
        nest.haulAt = p.haulAt();
        nest.freeAt = p.freeAt();
        nest.phase = p.phase();
        nest.tip = p.tip();
        nest.told = p.at();
        nest.rate = p.rate();
    }

    /** The server tells of a main nest's heart ({@code tremor.lair.MainNests}): its life, healing, when last struck. */
    public static void acceptHeart(tremor.network.TremorNestHeartPayload p) {
        ClientLevel level = Minecraft.getInstance().level;
        WorldLairClient.Known known = WorldLairClient.KNOWN.get(p.id());
        if (level == null || known == null || known.level != level) {
            return;
        }
        Nest[] nests = nests(known);
        int i = p.cave() * MainNest.STRANDS;
        Nest first = p.cave() >= 0 && i < nests.length ? nests[i] : null;
        if (first == null) {
            return;
        }
        first.heart = p.life();
        first.heartMost = Math.max(1, p.most());
        first.heartHeals = p.heals();
        first.heartAt = p.at();
        first.heartStruck = p.struck();
        double now = level.getGameTime();
        if (p.opened() == Long.MIN_VALUE && first.opened != Long.MIN_VALUE) {
            first.shutAt = level.getGameTime(); // its snakes sink back into the cup from now
        }
        for (int s = 0; s < tremor.core.lair.NestSnake.SNAKES; s++) {
            if (p.opened() == first.opened && tremor.core.lair.NestDrag.hits(p.snakeHits(), s) > tremor.core.lair.NestDrag.hits(first.snakeHits, s)) {
                first.snakeHitSeen[s] = now;
            }
        }
        first.opened = p.opened();
        first.died = p.died();
        first.death = p.death();
        first.breathFrom = p.breath();
        first.angerAt = p.angerAt();
        first.anger = p.anger();
        first.flared = p.flared();
        first.loose = p.loose();
        for (int r = 0; r < first.rootState.length; r++) {
            if (first.rootState[r] == tremor.core.lair.NestRoots.TIED && p.rootState()[r] == tremor.core.lair.NestRoots.IN
                    && first.died == Long.MIN_VALUE) {
                first.rootTorn[r] = level.getGameTime(); // its tie torn: the vine dies back as broken vine does
            }
        }
        System.arraycopy(p.rootState(), 0, first.rootState, 0, first.rootState.length);
        System.arraycopy(p.rootTie(), 0, first.rootTie, 0, first.rootTie.length);
        first.strangled = p.strangled();
        first.flinchUntil = p.flinch();
        System.arraycopy(p.rootAt(), 0, first.rootAt, 0, first.rootAt.length);
        System.arraycopy(p.rootPull(), 0, first.rootPull, 0, first.rootPull.length);
        System.arraycopy(p.rootYaw(), 0, first.rootYaw, 0, first.rootYaw.length);
        System.arraycopy(p.rootJerk(), 0, first.rootJerk, 0, first.rootJerk.length);
        first.snakeHits = p.snakeHits();
        System.arraycopy(p.snakeAt(), 0, first.snakeAt, 0, first.snakeAt.length);
        System.arraycopy(p.snakeAim(), 0, first.snakeAim, 0, first.snakeAim.length);
        System.arraycopy(p.snakeDodge(), 0, first.snakeDodge, 0, first.snakeDodge.length);
        System.arraycopy(p.snakeReel(), 0, first.snakeReel, 0, first.snakeReel.length);
        System.arraycopy(p.snakeCut(), 0, first.snakeCut, 0, first.snakeCut.length);
    }

    /** The tulip keeps the player off as far as its petals reach ({@link NestTulip.State#reach}) and this high (as {@link GripTouch}). */
    private static final double SOLID_HIGH = 2.1;

    /**
     * Each tick, after the player has moved: out of a tulip they have come into, sideways (its blocks are drawn, not
     * blocks of the world: walked into, it would swallow the camera). Their own client's motion, nothing from the server.
     */
    static void onPlayerTickPost(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof net.minecraft.client.player.LocalPlayer player) || player.isSpectator()
                || player.noPhysics || WorldLairClient.KNOWN.isEmpty()) {
            return;
        }
        double x = player.getX(), y = player.getY(), z = player.getZ();
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level != player.level() || !known.near(x, y, z, 4)) {
                continue;
            }
            for (Nest nest : nests(known)) {
                if (nest == null || nest.which != 0) { // one tulip a nest
                    continue;
                }
                double reach = player.getBbWidth() / 2 + (nest.tulip == null ? 0.95 : nest.tulip.reach());
                double mx = known.x + nest.at[0] + 0.5, my = known.y + nest.at[1], mz = known.z + nest.at[2] + 0.5;
                double dx = x - mx, dz = z - mz, d = Math.hypot(dx, dz);
                if (d >= reach || y >= my + SOLID_HIGH || y + player.getBbHeight() <= my) {
                    continue;
                }
                if (d < 1e-4) {
                    dx = 1;
                    dz = 0;
                    d = 1;
                }
                double px = dx / d * (reach - d), pz = dz / d * (reach - d);
                if (player.level().noCollision(player, player.getBoundingBox().move(px, 0, pz))) {
                    player.setPos(x + px, y, z + pz);
                    Vec3 v = player.getDeltaMovement();
                    double into = (v.x * dx + v.z * dz) / d;
                    if (into < 0) {
                        player.setDeltaMovement(v.x - dx / d * into, v.y, v.z - dz / d * into);
                    }
                }
                return;
            }
        }
    }

    // ---- drawing ----

    static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || WorldLairClient.KNOWN.isEmpty()
                || mc.level == null || !drawn) {
            return;
        }
        ClientLevel level = mc.level;
        Vec3 cam = event.getCamera().getPosition();
        long began = System.nanoTime();
        double now = level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = level.getShade(d, true);
        }
        TextureAtlasSprite fleshTex = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).getSprite(FLESH);
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.set(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.solid()), cracks = buffers.getBuffer(RenderType.cutout());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        PoseStack pose = new PoseStack();
        int quads = 0;
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level != level || !known.near(cam.x, cam.y, cam.z, FAR)) {
                continue;
            }
            Nest[] all = nests(known);
            for (Nest nest : all) {
                if (nest == null) {
                    continue;
                }
                double mx = known.x + nest.at[0] + 0.5, my = known.y + nest.at[1], mz = known.z + nest.at[2] + 0.5;
                double far = Math.sqrt((mx - cam.x) * (mx - cam.x) + (my - cam.y) * (my - cam.y) + (mz - cam.z) * (mz - cam.z));
                pos.set(known.x + nest.at[0], known.y + nest.at[1], known.z + nest.at[2]);
                if (far > FAR || !level.isLoaded(pos) || level.getBlockState(pos).isSolidRender(level, pos)) {
                    continue; // far, or its cave filled (a closing)
                }
                if (nest.which == 0) {
                    NestTulip.ease(all, nest, now, mx, my, mz);
                }
                if (nest.which == 0 && event.getFrustum().isVisible(new AABB(mx - 4, my - 1, mz - 4, mx + 4, my + 3, mz + 4))) {
                    int light = LevelRenderer.getLightColor(level, pos);
                    quads += NestTulip.draw(out, cracks, pose, mc, nest, mx, my, mz, now, light, cam);
                    if (far <= STRANDS_FAR) {
                        quads += curls(out, level, known, nest, cam, fleshTex, pos, far <= RIM_FAR,
                                nest.died == Long.MIN_VALUE ? 1 : 1 - 0.45F * (float) NestTulip.dead(nest, now));
                    }
                }
                // Its strand and whoever it holds may lie out of sight of the clump (the camera on them alone).
                relay(known, all, nest, (long) now);
                quads += strand(out, level, known, nest, cam, fleshTex, pos, now);
                quads += NestHold.draw(out, pose, level, known, nest, cam, now);
                if (nest.which == 0 && far <= FAR) {
                    quads += NestSnakes.draw(out, pose, level, known, nest, cam, now);
                }
            }
        }
        // The texels' depth bias, as the web's and the knots'; the lumps share it.
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -4f);
        buffers.endBatch(RenderType.solid());
        buffers.endBatch(RenderType.cutout()); // a heart's wounds, the game's own cracks over its lumps
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
        if (quads > 0) {
            long spent = System.nanoTime() - began;
            logNanos += spent;
            logMost = Math.max(logMost, spent);
            logQuads += quads;
            if (++logFrames == 300) {
                Tremor.LOGGER.info("Lair nests: {} ms a frame on average, {} ms at most, {} quads a frame; the tulips' roots {} ms of it",
                        String.format(java.util.Locale.ROOT, "%.3f", logNanos / 300e6),
                        String.format(java.util.Locale.ROOT, "%.3f", logMost / 1e6), logQuads / 300,
                        String.format(java.util.Locale.ROOT, "%.3f", NestTulip.rootNanos / 300e6));
                logNanos = logMost = logQuads = logFrames = 0;
                NestTulip.rootNanos = 0;
            }
        }
    }

    /** The strands curled round it at rest: each face's bright rectangles, and its dark ones near enough. Quads. */
    private static int curls(VertexConsumer out, ClientLevel level, WorldLairClient.Known known, Nest nest, Vec3 cam,
                             TextureAtlasSprite sprite, BlockPos.MutableBlockPos pos, boolean rims, float dry) {
        int n = 0;
        for (int f = 0; f < nest.curls.size(); f++) {
            VineTendrils.Face face = nest.curls.get(f);
            int side = face.side, wx = known.x + face.x, wy = known.y + face.y, wz = known.z + face.z;
            double cx = wx + 0.5 + 0.5 * WebTexels.DX[side] - cam.x, cy = wy + 0.5 + 0.5 * WebTexels.DY[side] - cam.y;
            double cz = wz + 0.5 + 0.5 * WebTexels.DZ[side] - cam.z;
            if (cx * WebTexels.DX[side] + cy * WebTexels.DY[side] + cz * WebTexels.DZ[side] > 0.01) {
                continue; // facing away
            }
            pos.set(wx + WebTexels.DX[side], wy + WebTexels.DY[side], wz + WebTexels.DZ[side]);
            int light = LevelRenderer.getLightColor(level, pos);
            float off = LIFT * Math.max(1f, (float) Math.sqrt(cx * cx + cy * cy + cz * cz) / LIFT_DISTANCE);
            int[] r = nest.bright[f];
            for (int i = 0; i < r.length; i += 4) {
                quad(out, side, wx - cam.x, wy - cam.y, wz - cam.z, r, i, off, light, dry, sprite);
            }
            n += r.length / 4;
            if (rims) {
                r = nest.dark[f];
                for (int i = 0; i < r.length; i += 4) {
                    quad(out, side, wx - cam.x, wy - cam.y, wz - cam.z, r, i, off, light, RIM * dry, sprite);
                }
                n += r.length / 4;
            }
        }
        return n;
    }

    /** Its strand's tip as this client has it now: where it was told, on as it goes since (blocks of way). */
    private static double tipNow(Nest nest, double now) {
        return nest.phase == MainNest.OUT && nest.legs.length >= MainNest.LEG
                ? Math.max(0, nest.tip + nest.rate * MainNest.crept(nest.seed, nest.told, now,
                MainNest.feels(nest.legs[nest.legs.length - 1] / 100.0)))
                : Math.max(0, nest.tip + nest.rate * Math.max(0, now - nest.told));
    }

    /**
     * Shears on a face a strand lies on cut it ({@code tremor.lair.MainNests#cut}, the server's): the click is theirs here
     * as well, so that the other hand is not used after them as after shears that did nothing (a torch put down). The
     * owner, 2026-12-08: «при срезки щупалец с пола также прожимается и слот в левой руке, типа факела на пол ставятся
     * хотя я просто режу лозу». The server is told of the click as ever.
     */
    static void onRightClickBlock(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide() || event.getFace() == null || event.getEntity().isSpectator()
                || !event.getItemStack().is(net.neoforged.neoforge.common.Tags.Items.TOOLS_SHEAR)) {
            return;
        }
        BlockPos pos = event.getPos();
        double now = event.getLevel().getGameTime();
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            Nest[] nests = NESTS.get(known);
            for (int i = 0; nests != null && i < nests.length; i++) {
                Nest nest = nests[i];
                if (nest != null && nest.way != null && nest.strand != null && nest.phase != MainNest.REST
                        && nest.phase != MainNest.HOLD && !Double.isNaN(nest.way.on(pos.getX() - known.x, pos.getY() - known.y,
                        pos.getZ() - known.z, event.getFace().ordinal(), tipNow(nest, now)))) {
                    event.setCanceled(true);
                    event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
                    return;
                }
            }
        }
    }

    /**
     * The strand out of the nest as it is now (its tip where it was told, on as it goes since; under the feet of a player
     * it holds, flat on the face there), and its part cut off dying away. Quads.
     */
    private static int strand(VertexConsumer out, ClientLevel level, WorldLairClient.Known known, Nest nest, Vec3 cam,
                              TextureAtlasSprite sprite, BlockPos.MutableBlockPos pos, double now) {
        int n = 0;
        if (nest.strand != null && nest.phase != MainNest.REST) {
            double tip = nest.phase == MainNest.HOLD && nest.drag != null ? NestHold.flatTip(nest, now) // its end lifted off
                    : tipNow(nest, now);
            n += texels(out, level, known, nest.strand, Double.NEGATIVE_INFINITY, tip, cam, sprite, pos);
        }
        if (nest.shed != null) { // laid anew over changed ground: its old part past where the ways part withers as a cut one
            double front = nest.shedFrom + DIE * (now - nest.shedAt);
            if (front > nest.shedTo + WITHER) {
                nest.shed = null;
            } else {
                n += texels(out, level, known, nest.shed, front, nest.shedTo, cam, sprite, pos);
            }
        }
        if (nest.dying != null) {
            double front = nest.cut + DIE * (now - nest.cutAt);
            if (front > nest.cutEnd + WITHER) {
                nest.dying = null;
            } else {
                n += texels(out, level, known, nest.dying, front, nest.cutEnd, cam, sprite, pos);
            }
        }
        return n;
    }

    /**
     * The texels of {@code strand} along it from {@code from} (its part nearer the nest gone, ragged; darkening ahead
     * of that) to {@code to} (ending in a ragged point), those of its faces facing the camera. Quads.
     */
    private static int texels(VertexConsumer out, ClientLevel level, WorldLairClient.Known known, Strand strand,
                              double from, double to, Vec3 cam, TextureAtlasSprite sprite, BlockPos.MutableBlockPos pos) {
        int n = 0;
        for (int f = 0; f < strand.faces.size(); f++) {
            if (strand.least[f] > to || strand.most[f] + WITHER < from) {
                continue;
            }
            VineTendrils.Face face = strand.faces.get(f);
            int side = face.side, wx = known.x + face.x, wy = known.y + face.y, wz = known.z + face.z;
            double cx = wx + 0.5 + 0.5 * WebTexels.DX[side] - cam.x, cy = wy + 0.5 + 0.5 * WebTexels.DY[side] - cam.y;
            double cz = wz + 0.5 + 0.5 * WebTexels.DZ[side] - cam.z;
            double far = cx * cx + cy * cy + cz * cz;
            if (cx * WebTexels.DX[side] + cy * WebTexels.DY[side] + cz * WebTexels.DZ[side] > 0.01
                    || far > STRANDS_FAR * STRANDS_FAR) {
                continue;
            }
            // Laid on the ground as it was: where a block it lies on has gone since (nothing holds it) or one has been
            // put on it (no room), none of it is there till it is laid anew a moment on (relay), as vine on a block
            // broken or covered.
            if (held && (tremor.lair.NestGround.open(level, pos.set(wx, wy, wz))
                    || !tremor.lair.NestGround.open(level, pos.set(wx + WebTexels.DX[side], wy + WebTexels.DY[side], wz + WebTexels.DZ[side])))) {
                continue;
            }
            pos.set(wx + WebTexels.DX[side], wy + WebTexels.DY[side], wz + WebTexels.DZ[side]);
            int light = LevelRenderer.getLightColor(level, pos);
            float off = LIFT * Math.max(1f, (float) Math.sqrt(far) / LIFT_DISTANCE);
            boolean whole = strand.most[f] <= to && strand.least[f] > from + WITHER;
            for (int b = 0; b < 2; b++) {
                if (b == 1 && far > RIM_FAR * RIM_FAR) {
                    break;
                }
                int[] r = whole ? (b == 0 ? strand.bright[f] : strand.dark[f]) : part(face, b == 0, from, to);
                for (int i = 0; i < r.length; i += 4) {
                    quad(out, side, wx - cam.x, wy - cam.y, wz - cam.z, r, i, off, light, b == 0 ? 1 : RIM, sprite);
                }
                n += r.length / 4;
            }
        }
        return n;
    }

    /** The bright (or the dark) texels of a face of a strand drawn from {@code from} to {@code to}, as rectangles. */
    private static int[] part(VineTendrils.Face face, boolean bright, double from, double to) {
        java.util.Arrays.fill(ROWS, 0);
        for (int i = 0; i < face.texels.length; i++) {
            int t = face.texels[i];
            double own = RAG * (WebTexels.n(t) - 0.5), arc = face.arc[i] + own;
            if (arc + POINT * face.edge[i] > to || arc <= from) {
                continue;
            }
            if ((WebTexels.shade(t) >= 2 && arc > from + WITHER) == bright) {
                ROWS[WebTexels.v(t)] |= 1 << WebTexels.u(t);
            }
        }
        int[] rects = new int[4 * 256];
        return java.util.Arrays.copyOf(rects, 4 * SwallowBlots.rects(ROWS, 0, rects));
    }

    /** A face's bright texels (or its dark ones) as rectangles {u0, v0, u1, v1, ...}. */
    static int[] rects(VineTendrils.Face face, boolean bright) {
        java.util.Arrays.fill(ROWS, 0);
        for (int t : face.texels) {
            if (WebTexels.shade(t) >= 2 == bright) {
                ROWS[WebTexels.v(t)] |= 1 << WebTexels.u(t);
            }
        }
        int[] rects = new int[4 * 256];
        return java.util.Arrays.copyOf(rects, 4 * SwallowBlots.rects(ROWS, 0, rects));
    }

    /**
     * The texels {@code r[i]..r[i + 3]} ({u0, v0, u1, v1} on the face's grid) of face {@code side} of the block at
     * (ox, oy, oz) from the camera, {@code off} off the face, in the texture's own pixels there, its colour times
     * {@code tone}. As the web's.
     */
    static void quad(VertexConsumer out, int side, double ox, double oy, double oz, int[] r, int i, float off, int light,
                     float tone, TextureAtlasSprite sprite) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        float nx = WebTexels.DX[side], ny = WebTexels.DY[side], nz = WebTexels.DZ[side];
        int g = Math.min(255, Math.round(255 * shade[side] * tone));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        for (int j = 0; j < 4; j++) {
            float u = (j == 1 || j == 2 ? r[i + 2] : r[i]) / 16f, v = (j >= 2 ? r[i + 3] : r[i + 1]) / 16f;
            double x = o[0] + a[0] * u + b[0] * v + nx * off;
            double y = o[1] + a[1] * u + b[1] * v + ny * off;
            double z = o[2] + a[2] * u + b[2] * v + nz * off;
            out.addVertex((float) (ox + x), (float) (oy + y), (float) (oz + z), colour, sprite.getU(u), sprite.getV(v),
                    OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        }
    }
}
