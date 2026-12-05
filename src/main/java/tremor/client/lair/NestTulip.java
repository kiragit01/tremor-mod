package tremor.client.lair;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.core.lair.MainNest;
import tremor.core.lair.NestRoots;
import tremor.core.lair.TulipShape;
import tremor.core.lair.TulipShape.Lump;
import tremor.core.lair.TulipShape.Petal;

/**
 * The main nest of an ordinary lair's cave as a tulip of flesh (the owner, 2026-12-04, on the bud mock: «Тюльпан, держит
 * чашей ... в обычных логовах как раз будут гнезда, которые просто тебя держат над землей ... сделать наверное когда
 * визуал менее мощным, оставить его для большего логова»): five or six petals of real blocks of flesh in free poses,
 * each keeping a cube's shape, smaller to their tips and darker there, rooted in the floor by a few roots of lumps going
 * into it, oil at their feet; its own by the nest's seed, nothing mirrored. Asleep it is shut and breathes; listening it
 * stands ajar, the petals over a strand out parted for it; holding someone it opens wide as a cup (it never closes over
 * anyone: the great lair's is the one that will), its heart a lit lump of flesh beating in the cup's middle, its wounds
 * the game's own cracks of a block breaking, deeper the less life it has ({@code tremor.core.lair.NestHeart}), flinching
 * when struck. Every change eased. Render thread.
 */
final class NestTulip {
    /** Ajar while a strand of it is out (the share of fully open its petals go to). */
    static final double AJAR = 0.24;
    /** It opens over this many ticks at the quickest, shuts over this many; a petal parts over a strand out over this many. */
    private static final double OPENS = 24, SHUTS = 40, PARTS = 15;
    /** A breath: so many ticks. */
    private static final double BREATH = NestRoots.BREATH;
    /** Dead, its colour goes down to this share of its own (the mock's state 5), over this many ticks from its death. */
    private static final float[] DEAD = {0.5F, 0.42F, 0.38F};
    private static final double DIES = 60;
    /**
     * Its roots loose ({@link tremor.core.lair.NestRoots}): they rise this far out of the rock at most (blocks: their
     * deepest lump the whole of it, the one at the foot a third), over this many ticks, and draw back over this many.
     */
    private static final double RISE = 0.26, RISES = 20, SINKS = 30;
    /**
     * Each in-breath a loose root drinks ({@link NestRoots#breath}): a shimmer of lighter flesh runs up it from the floor
     * into the tulip, this wide along it (a share of the root), and it swells this much, then holds fast; on the
     * out-breath it is this much duller and sags this far (blocks). Its flesh is drawn in the lair's lit flesh tinted down
     * to its own colour (the flesh's, the grip's) at rest, up to {@link #DRINK} as the shimmer passes: flat colour on its
     * own lumps, no halo, nothing round it lit; in a cave darker than that the lumps the shimmer passes are lit up to
     * {@link #SHINE} (a block's light level) as the lair's veins flash on a beat, or in the cave's own dark (the lair's
     * caves are lit by nothing) no colour of theirs would show at all. The owner, 2026-12-05: «чтоб сами корни это
     * показывали условным "насыщением кислорода" типа чтоб было видно что на вдохе они начинает впитывать грубо говоря
     * что-то может типа переливом».
     */
    private static final double SHIMMER = 0.3, SWELL = 0.1, DULL = 0.22, SAG = 0.03, SHINE = 9;
    private static final float[] FLESH = {0.26F, 0.165F, 0.275F}, GRIP = {0.30F, 0.18F, 0.31F}, DRINK = {0.78F, 0.62F, 0.66F};

    /**
     * How far dead the nest of {@code first} is at {@code now} (0 alive .. 1 fallen, dried and shrunk), eased: falling
     * over {@link #DIES} from its death, filling out again over the last minute before it grows back
     * ({@code tremor.core.lair.NestHeart#back}).
     */
    static double dead(LairNests.Nest first, double now) {
        return first.died == Long.MIN_VALUE ? 0 : NestHold.smooth((now - first.died) / DIES)
                * (1 - tremor.core.lair.NestHeart.back(first.died, now));
    }

    /** A nest's tulip as built from its seed, and how it stands now on this client (eased). */
    static final class State {
        final List<Petal> petals;
        final List<Lump> roots, core;
        /** How far open it is (0 shut .. 1 a cup), each petal parted over a strand out (its lift, its turn aside). */
        double open = Double.NaN;
        /** The bearings its strands out leave it at now (radians round from +x): its petals part over them. */
        double[] gaps = new double[0];
        final double[] lift, aside;
        double at = Double.NaN;
        /** How far its roots stand risen out of the rock, loose (0 drawn back .. 1), eased. */
        double rise;

        State(long seed) {
            TulipShape shape = new TulipShape(seed);
            petals = shape.petals;
            roots = shape.roots;
            core = shape.core;
            lift = new double[petals.size()];
            aside = new double[petals.size()];
        }

        /**
         * Eased on to now: open toward {@code target} (opening faster than it shuts), each petal parted over the strands
         * out at the bearings {@code exits} (radians round from +x; none: closed up again).
         */
        void ease(double target, double[] exits, boolean loose, double now) {
            double dt = Double.isNaN(at) ? 1e9 : Math.max(0, Math.min(5, now - at));
            at = now;
            if (Double.isNaN(open)) {
                open = target;
                rise = loose ? 1 : 0;
                dt = 1e9;
            }
            open += Math.max(-dt / SHUTS, Math.min(dt / OPENS, target - open));
            rise += Math.max(-dt / SINKS, Math.min(dt / RISES, (loose ? 1 : 0) - rise));
            gaps = exits;
            for (int i = 0; i < petals.size(); i++) {
                double up = 0, side = 0;
                for (double exit : exits) {
                    double d = Math.IEEEremainder(petals.get(i).a() - exit, 2 * Math.PI), k = Math.max(0, 1 - Math.abs(d) / 1.1);
                    up = Math.max(up, k);
                    side += Math.signum(d) * 0.35 * k;
                }
                lift[i] += Math.max(-dt / PARTS, Math.min(dt / PARTS, up - lift[i]));
                aside[i] += Math.max(-dt / PARTS * 0.35, Math.min(dt / PARTS * 0.35, side - aside[i]));
            }
        }

        /** Dead and fallen: it keeps the player off only round its middle. */
        boolean fallen;

        /** How far out its petals reach from its middle now (blocks across): it keeps the player off as far. */
        double reach() {
            if (fallen) {
                return 0.95;
            }
            return 0.95 + (tremor.core.lair.NestDrag.CUP - 0.95) * shown();
        }

        /** How far open it stands now, eased (0 shut .. 1 a cup). */
        double shown() {
            return Double.isNaN(open) ? 0 : NestHold.smooth(open);
        }

        /** Whether it stands ajar now, its heart risen into the gap of its parted petals (struck through it). */
        boolean ajar() {
            return !fallen && !Double.isNaN(open) && open >= 0.8 * AJAR && gaps.length > 0;
        }

        /** Whether a stroke going {@code dx, dz} comes into it through a gap of its parted petals ({@code NestHeart#GAP}). */
        boolean throughGap(double dx, double dz) {
            double from = Math.atan2(-dz, -dx);
            for (double g : gaps) {
                if (Math.abs(Math.IEEEremainder(from - g, 2 * Math.PI)) <= tremor.core.lair.NestHeart.GAP) {
                    return true;
                }
            }
            return false;
        }

        /**
         * How high its heart's middle stands over the floor now (blocks): sunk in the bud shut, risen into the gap
         * between its parted petals ajar ({@code NestHeart#AJAR_RISE}), on its stalk at the open cup's rim.
         */
        double heartUp() {
            double rise = fallen || Double.isNaN(open) ? shown()
                    : Math.max(shown(), tremor.core.lair.NestHeart.AJAR_RISE * NestHold.smooth(open / AJAR));
            return tremor.core.lair.NestHeart.UP_SHUT + (tremor.core.lair.NestHeart.UP - tremor.core.lair.NestHeart.UP_SHUT) * rise;
        }
    }

    /** The tulip of the nest of strand {@code nest} as a dome {wide from its middle, high} (blocks): what falls slides off it. */
    static double[] dome(WorldLairClient.Known known, LairNests.Nest nest) {
        LairNests.Nest[] nests = LairNests.cached(known);
        State st = nests == null ? null : nests[nest.cave * MainNest.STRANDS].tulip;
        double o = st == null ? 0 : st.shown();
        if (st != null && st.fallen) {
            return new double[]{1.0, 0.7}; // dead: its petals lie flat round its sunk heart
        }
        return new double[]{st == null ? 0.95 : st.reach(), 2.0 - 0.85 * o};
    }

    private NestTulip() {
    }

    /**
     * Where the tulip of {@code first} (its nest's first strand) is going: open wide once a strand of it has dragged
     * someone to it, ajar while any is out, else shut; and the bearings its strands out leave it at.
     */
    static void ease(LairNests.Nest[] nests, LairNests.Nest first, double now) {
        double target = 0;
        double[] exits = new double[MainNest.STRANDS];
        int n = 0;
        for (int k = 0; k < MainNest.STRANDS; k++) {
            LairNests.Nest s = nests[first.cave * MainNest.STRANDS + k];
            if (s == null || s.phase == MainNest.REST) {
                continue;
            }
            target = Math.max(target, s.phase == MainNest.HOLD && s.drag != null && now - s.holdAt >= s.drag.end() ? 1 : AJAR);
            if (s.way != null && s.way.size() > 1) {
                double[] p = s.way.point(Math.min(1.4, s.way.length()));
                exits[n++] = Math.atan2(p[2] - first.at[2] - 0.5, p[0] - first.at[0] - 0.5);
            }
        }
        if (first.tulip == null) {
            first.tulip = new State(first.seed);
        }
        first.tulip.fallen = first.died != Long.MIN_VALUE;
        if (first.tulip.fallen) {
            // Dead: fallen open a little, nothing out of it; shut again as it grows back.
            target = 0.15 * (1 - tremor.core.lair.NestHeart.back(first.died, now));
            n = 0;
        }
        first.tulip.ease(target, java.util.Arrays.copyOf(exits, n), first.loose && !first.tulip.fallen, now);
    }

    /** The tulip of {@code first} at (mx, my, mz) as it stands now ({@link #ease} first), its heart's wounds into {@code cut}. Quads. */
    static int draw(VertexConsumer out, VertexConsumer cut, PoseStack pose, Minecraft mc, LairNests.Nest first, double mx,
                    double my, double mz, double now, int light, Vec3 cam) {
        State st = first.tulip;
        BlockRenderDispatcher blocks = mc.getBlockRenderer();
        BlockState flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
        BlockState[] states = {flesh, flesh.setValue(LairVeinBlock.PULSE, 2), flesh.setValue(LairVeinBlock.PULSE, 1),
                TremorBlocks.LAIR_GRIP.get().defaultBlockState(), TremorBlocks.OILED_STONE.get().defaultBlockState()};
        double open = st.open, dead = dead(first, now), alive = 1 - dead, own = (first.seed & 1023) / 1023.0;
        float tr = 1 - (1 - DEAD[0]) * (float) dead, tg = 1 - (1 - DEAD[1]) * (float) dead, tb = 1 - (1 - DEAD[2]) * (float) dead;
        int n = 0;
        // Its heart: beating (a beat and a lesser one), flinching when struck, its light its own, its wounds cracks.
        // Dead, the heart fills out again as the nest grows back (its light and its cracks with it).
        double share = first.died != Long.MIN_VALUE ? 1 - dead : first.heartShare(now), since = now - first.heartStruck;
        double flinch = first.heartStruck == Long.MIN_VALUE || since < 0 ? 0 : Math.max(0, 1 - since / 8);
        double t = ((now + 97 * own) % 30 + 30) % 30;
        double beat = (t < 4 ? Math.sin(Math.PI * t / 4) : t >= 6 && t < 10 ? 0.6 * Math.sin(Math.PI * (t - 6) / 4) : 0) * alive;
        int cracks = tremor.core.lair.NestHeart.cracks(share, 1);
        int glow = net.minecraft.client.renderer.LightTexture.pack(Math.max(net.minecraft.client.renderer.LightTexture.block(light), 11),
                net.minecraft.client.renderer.LightTexture.sky(light));
        double sunk = tremor.core.lair.NestHeart.UP - st.heartUp(); // risen as it stands ajar and opens
        for (int i = 0; i < st.core.size(); i++) {
            Lump l = st.core.get(i);
            BlockState state = l.look() == 2 && dead > 0.5 ? states[3] : l.look() == 2 && share < 0.4 ? states[1] : states[l.look()];
            double jolt = 0.05 * flinch * Math.sin(now * 2.3 + 1.9 * i), size = l.size() * (1 + 0.07 * beat - 0.1 * flinch) * (1 - 0.35 * dead);
            double y = my + l.y() - sunk + 0.5 * jolt; // dead, it sinks with the fallen cup
            n += cube(out, pose, blocks, state, mx + l.x() + jolt, y, mz + l.z() - jolt, size, l.yaw(), l.tilt(), l.spin(),
                    l.look() == 2 && dead < 0.5 ? glow : light, cam, tr, tg, tb);
            if (cracks >= 0 && i < 3) { // the heart and the two against it; not its stalk
                n += cracks(cut, pose, mx + l.x() + jolt, y, mz + l.z() - jolt, size, l.yaw(), l.tilt(), l.spin(), cracks, light, cam);
            }
        }
        // Its roots: loose, risen out of the rock (the deepest lumps the most), drinking on the in-breath, slack on the out.
        double rise = NestHold.smooth(st.rise) * alive, phase = NestRoots.breath(first.seed, now);
        double swell = rise * (phase < 0.5 ? NestHold.smooth(phase / 0.25) : 1 - NestHold.smooth((phase - 0.5) / 0.1));
        double slack = rise * (phase < 0.5 ? 0 : NestHold.smooth((phase - 0.5) / 0.1) * (1 - NestHold.smooth((phase - 0.9) / 0.1)));
        double front = phase < 0.5 ? 1.25 - 1.6 * phase / 0.45 : 9; // the shimmer's middle along a root: from the floor (1) on into the tulip
        float dull = (float) (1 - DULL * slack);
        for (Lump l : st.roots) {
            double up = RISE * rise * (0.35 + 0.65 * l.u()) - SAG * slack, g = Math.max(0, 1 - Math.abs(l.u() - front) / SHIMMER);
            float lit = (float) (NestHold.smooth(g) * rise);
            float[] its = l.look() == 3 ? GRIP : FLESH;
            boolean oil = l.look() == 4;
            int shone = (light & 0xFFFF0000) | Math.max(light & 0xFFFF, (int) Math.round(16 * SHINE * lit)); // eased: a fraction of a level
            n += cube(out, pose, blocks, oil ? states[4] : states[2], mx + l.x(), my + l.y() + up - 0.1 * dead, mz + l.z(),
                    l.size() * (1 + SWELL * swell - 0.04 * slack), l.yaw(), l.tilt(), l.spin(), oil ? light : shone, cam,
                    tr * dull * (oil ? 1 : its[0] + (DRINK[0] - its[0]) * lit), tg * dull * (oil ? 1 : its[1] + (DRINK[1] - its[1]) * lit),
                    tb * dull * (oil ? 1 : its[2] + (DRINK[2] - its[2]) * lit));
        }
        for (int i = 0; i < st.petals.size(); i++) {
            Petal p = st.petals.get(i);
            double lifted = open + 0.45 * st.lift[i] * (1 - open); // parted over a strand out
            double o = NestHold.smooth((lifted - p.delay()) / p.span());
            double b = Math.sin(2 * Math.PI * (now / BREATH + own - 0.35 * p.lag() / 6)) * alive; // a breath through it
            double quiver = 0.025 * Math.sin(now * 0.9 + 1.7 * i) * Math.sin(Math.PI * Math.min(1, open / 0.5)) * alive;
            double phi = lerp(lerp(p.shut()[0], p.open()[0], o), p.dead()[0], dead) - 0.04 * b + quiver;
            double curl = lerp(lerp(p.shut()[1], p.open()[1], o), p.dead()[1], dead);
            double a = p.a() + st.aside[i], rad = p.r0(), y = p.y0() - 0.12 * dead, ca = Math.cos(a), sa = Math.sin(a);
            double grow = (1 + 0.03 * b) * (1 - 0.22 * dead);
            double[] s = p.sizes();
            for (int k = 0; k < s.length; k++) {
                double size = s[k] * grow, side = p.twist() * k * 0.12;
                n += cube(out, pose, blocks, states[p.tone()[k]], mx + ca * rad - sa * side, my + y, mz + sa * rad + ca * side,
                        size, (float) (Math.PI / 2 - a) + p.jitter()[3 * k], (float) phi + p.jitter()[3 * k + 1],
                        p.jitter()[3 * k + 2], light, cam, tr, tg, tb);
                if (k + 1 < s.length) {
                    double step = 0.75 * (s[k] + s[k + 1]) / 2 * grow, phi2 = phi + curl * step / grow, m = (phi + phi2) / 2;
                    rad += Math.sin(m) * step;
                    y += Math.cos(m) * step;
                    phi = phi2;
                }
            }
        }
        return n;
    }

    private static int cube(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, BlockState state, double x,
                            double y, double z, double size, float yaw, float tilt, float spin, int light, Vec3 cam, float r,
                            float g, float b) {
        if (size < 0.02) {
            return 0;
        }
        pose.pushPose();
        pose.translate(x - cam.x, y - cam.y, z - cam.z);
        pose.mulPose(Axis.YP.rotation(yaw));
        pose.mulPose(Axis.XP.rotation(tilt));
        pose.mulPose(Axis.YP.rotation(spin));
        pose.scale((float) size, (float) size, (float) size);
        pose.translate(-0.5, -0.5, -0.5);
        LairVeins.cube(out, pose.last(), blocks.getBlockModel(state), state, light, r, g, b);
        pose.popPose();
        return 6;
    }

    /** The game's own cracks of a block breaking at {@code stage} over the lump placed as {@link #cube} places it. Quads. */
    private static int cracks(VertexConsumer cut, PoseStack pose, double x, double y, double z, double size, float yaw,
                              float tilt, float spin, int stage, int light, Vec3 cam) {
        if (size < 0.02) {
            return 0;
        }
        pose.pushPose();
        pose.translate(x - cam.x, y - cam.y, z - cam.z);
        pose.mulPose(Axis.YP.rotation(yaw));
        pose.mulPose(Axis.XP.rotation(tilt));
        pose.mulPose(Axis.YP.rotation(spin));
        pose.scale((float) size, (float) size, (float) size);
        pose.translate(-0.5, -0.5, -0.5);
        ResonantSight.cracks(cut, pose.last(), stage, light);
        pose.popPose();
        return 6;
    }

    private static double lerp(double a, double b, double k) {
        return a + (b - a) * k;
    }
}
