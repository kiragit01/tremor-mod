package tremor.client.lair;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.client.event.EntityRenderersEvent;
import tremor.block.TremorBlocks;
import tremor.client.ClientTremor;
import tremor.config.TremorConfig;
import tremor.core.behavior.Stage;
import tremor.core.lair.LairShape;
import tremor.core.lair.RaidRules;
import tremor.core.math.Vec3;
import tremor.core.shape.BumpFrame;
import tremor.core.shape.BumpParams;
import tremor.lair.LairEntities;
import tremor.lair.MiniTremor;
import tremor.lair.SleeperEntity;
import tremor.network.TremorLairPayload;

/**
 * What a client draws of the lairs in the world ({@code tremor.lair.WorldLairs}) besides their blocks: the bumps of the
 * small ones in the ground, handed to the hill renderer as bumps of their own (as the shards' mounds are,
 * {@link tremor.client.ShardMounds}), so they are the ground's own blocks rising; the small ones' clumps when they come
 * up ({@link MiniRenderer}); and the nearest lair's stain for the seismograph. The sleepers are knots of the web, drawn
 * by {@link LairKnots}. Render thread.
 */
public final class WorldLairClient {
    private static final Vec3 UP = new Vec3(0, 1, 0);
    /** A small one's bump in the ground, and how much higher it stands while it is up (blocks). */
    private static final double MINI = 0.42, MINI_UP = 0.5;
    private static final BumpParams MINI_SHAPE = new BumpParams(MINI, 0.75, 1.1, 0.85, 0, 1, 0, 0.06);

    /**
     * A lair in the world as this client has been told of it ({@link TremorLairPayload#HEART}): where its mouth is, its
     * seed and sizes (its shape follows from them, worked out here as on the server), and the beat of its heart, by
     * which {@link LairVeins} draws the pulses along its veins and the heart's own swelling.
     */
    static final class Known {
        final ClientLevel level;
        final int x, y, z;
        final long seed;
        private final int[] sizes;
        private LairShape shape;
        private tremor.client.lair.VeinMesh veins;
        private java.util.concurrent.CompletableFuture<tremor.client.lair.VeinMesh> working;
        /** The heart's stage (-1: it is gone), the game time of its next beat and the ticks between beats (0: none). */
        int stage, period;
        long nextBeat;
        /** The game times of its latest beats, oldest first: their pulses are still running out along the veins. */
        private final long[] beats = new long[BEATS];
        private int count;
        /** Its heart block as last seen ({@link LairVeins}), and the time it was seen torn off (NaN: it was not). */
        BlockState heart;
        double tornAt = Double.NaN;
        /** Its closing's front as last told (points of the way; 0: not closing) and when ({@link AvalancheClient}). */
        double front;
        long toldAt;
        /** When its node was taken (its closing first told; the lair flinched), as this client saw it; MIN_VALUE: not. */
        long takenAt = Long.MIN_VALUE;
        /** Its grip as this client draws it ({@link LairGrip}). */
        LairGrip.Held grip;
        /** Its grip as last told: each finger broken away or not, and the looks of its points ({@code Grip.pack}). */
        long gripState;
        /** How many fingers its grip has besides its own, as last told (a lair whose raids failed). */
        int more;
        /** When it was won (game time; MIN_VALUE: it was not): its web dries away from then ({@link LairVeins}). */
        long wonAt = Long.MIN_VALUE;
        /**
         * The faces of its web the shears took off ({@code tremor.lair.VineScrape}: {@link LairShape#key} of the block
         * shifted by 3, its side), each with the game time this client was told (MIN_VALUE: before it knew the lair, gone
         * already); and whether it has been told them yet.
         */
        final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap scraped = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
        boolean scrapedTold;

        Known(ClientLevel level, TremorLairPayload p) {
            this.level = level;
            x = (int) p.x();
            y = (int) p.y();
            z = (int) p.z();
            seed = p.seed();
            sizes = p.sizes();
        }

        synchronized LairShape shape() {
            if (shape == null) {
                shape = new LairShape(seed, sizes[0], sizes[1], sizes[2], sizes[3]);
            }
            return shape;
        }

        /**
         * Its veins as texels, or null while they are being worked out: off the render thread (some 50 ms a lair,
         * a frame that long was felt), asked for when the lair is first told of.
         */
        tremor.client.lair.VeinMesh veins() {
            if (veins == null) {
                if (working == null) {
                    working = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                        long began = System.nanoTime();
                        tremor.client.lair.VeinMesh mesh = tremor.client.lair.VeinMesh.build(shape(), seed);
                        tremor.Tremor.LOGGER.info("Lair veins: {} texels on {} faces worked out in {} ms", mesh.texels,
                                mesh.faces, (System.nanoTime() - began) / 1_000_000);
                        return mesh;
                    });
                }
                veins = working.getNow(null);
            }
            return veins;
        }

        /** How much of face {@code face}'s web the shears have taken off at game time {@code now}, 0..1 ({@link #SCRAPE_TICKS}). */
        float scraped(tremor.client.lair.VeinMesh.Face face, long now) {
            return scraped(face.x, face.y, face.z, face.side, now);
        }

        /** The same for face {@code side} of its block {@code x, y, z} (a block its closing laid too). */
        float scraped(int x, int y, int z, int side, long now) {
            long key = LairShape.key(x, y, z) << 3 | side;
            if (scraped.isEmpty() || !scraped.containsKey(key)) {
                return 0;
            }
            long at = scraped.get(key);
            return at == Long.MIN_VALUE ? 1 : Math.min(1, Math.max(0, now - at) / (float) SCRAPE_TICKS);
        }

        /** Its veins worked out anew (a dev switch changed how they are laid). */
        void layAgain() {
            veins = null;
            working = null;
        }

        /** The box the lair's air fills, in the world. */
        AABB box() {
            LairShape s = shape();
            return new AABB(x + s.min[0], y + s.min[1], z + s.min[2], x + s.max[0] + 1, y + s.max[1] + 1, z + s.max[2] + 1);
        }

        /** Whether {@code px, py, pz} is within {@code reach} blocks of the box the lair's air fills. */
        boolean near(double px, double py, double pz, double reach) {
            LairShape s = shape();
            return px >= x + s.min[0] - reach && px <= x + s.max[0] + 1 + reach && pz >= z + s.min[2] - reach
                    && pz <= z + s.max[2] + 1 + reach && py >= y + s.min[1] - reach && py <= y + s.max[1] + 1 + reach;
        }

        /** The heart has beaten at game time {@code at}. */
        void beat(long at) {
            if (count == BEATS) {
                System.arraycopy(beats, 1, beats, 0, --count);
            }
            beats[count++] = at;
        }

        /** Ticks from the latest beat at or before game time {@code at} to {@code at}; a great many if there was none. */
        double sinceBeat(double at) {
            return since(at, beatAt(at, -1, count - 1));
        }

        /**
         * Which of its kept beats is the latest at or before game time {@code at} ({@link #latest}), known to lie between
         * {@code lo} and {@code hi}: the one at or before an earlier time, and the one at or before a later.
         */
        int beatAt(double at, int lo, int hi) {
            return latest(beats, at, lo, hi);
        }

        /** {@link #beatAt} among all its kept beats. */
        int beatAt(double at) {
            return latest(beats, at, -1, count - 1);
        }

        /** {@link #sinceBeat} of {@code at} whose latest beat is {@code beat} ({@link #beatAt}). */
        double since(double at, int beat) {
            return beat < 0 ? 1e9 : at - beats[beat];
        }

        /**
         * The last of {@code beats} at or before {@code at} (-1: none), known to be {@code lo} or one after it up to
         * {@code hi}. That of a later time is never an earlier one, so between those of two times lie those of all the
         * times between them.
         */
        static int latest(long[] beats, double at, int lo, int hi) {
            for (int i = hi; i > lo; i--) {
                if (beats[i] <= at) {
                    return i;
                }
            }
            return lo;
        }
    }

    /** The shears take a face's web off over this many ticks, texel by texel: it thins out, it never blinks out. */
    static final int SCRAPE_TICKS = 8;
    /** As many of a heart's latest beats are kept: at its fastest, the pulses of the last half minute. */
    private static final int BEATS = 64;
    /** A lair this far from the player (blocks, from the box its air fills) is let go ({@link #onClientTick}). */
    static final double FORGET = 320;
    static final Map<Integer, Known> KNOWN = new java.util.HashMap<>();
    /**
     * The veins' frames since the autotest last asked: the last frame's quads, the time taken, the longest frame, the
     * longest and those over 3 ms of the frames no garbage collection stopped, and how many it did stop.
     */
    private static int drawnQuads;
    private static long drawnFrames, drawnTotal, drawnMost, drawnClean, drawnOver, drawnCollected;

    private static final List<Entity> SEEN = new ArrayList<>();
    private static long scanned = Long.MIN_VALUE;
    private static ClientLevel scannedLevel;

    private WorldLairClient() {
    }

    /** The server tells of a lair in the world: kept, its beat taken over. */
    public static void accept(TremorLairPayload p) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        Known known = KNOWN.get(p.id());
        if (known == null || known.level != level || known.seed != p.seed() || known.x != (int) p.x()
                || known.z != (int) p.z()) {
            known = new Known(level, p);
            KNOWN.put(p.id(), known);
            known.veins(); // begun at once: there by the time the lair is near enough to be drawn
        }
        known.stage = p.stage();
        known.period = (int) p.r1();
        known.nextBeat = p.t0();
        if (known.front <= 0 && p.wet() > 0 && p.stage() < 0) {
            // The node taken, its heart gone: the wound's pulse flashes out along every strand, the cave flinches.
            known.beat(level.getGameTime());
            known.takenAt = level.getGameTime();
        }
        known.front = p.wet();
        known.toldAt = level.getGameTime();
        known.gripState = p.grip();
        known.wonAt = p.won();
        if (known.wonAt == Long.MIN_VALUE && known.scrapedTold) {
            known.scraped.clear(); // alive again (a command's): its web whole
            known.scrapedTold = false;
        }
        if (known.more != p.more()) {
            known.more = p.more(); // its grip grew a finger (its raids failed) or came back as its own: drawn anew
            known.grip = null;
        }
    }

    /**
     * The server tells which faces of a won lair's web the shears took off (with every word of it): those new since it
     * last told are thinned out from now, each looked at again at once; those it told first, gone already.
     */
    public static void acceptScraped(tremor.network.TremorVinePayload p) {
        Known known = KNOWN.get(p.id());
        ClientLevel level = Minecraft.getInstance().level;
        if (known == null || known.level != level) {
            return;
        }
        VeinMesh mesh = known.veins();
        for (long face : p.faces()) {
            if (!known.scraped.containsKey(face)) {
                known.scraped.put(face, known.scrapedTold ? level.getGameTime() : Long.MIN_VALUE);
                int[] c = LairShape.cell(face >> 3);
                VeinMesh.Face on = mesh == null ? null : mesh.at(c[0], c[1], c[2], (int) (face & 7));
                if (on != null) {
                    on.looked = Integer.MIN_VALUE / 2; // looked at again in the next frame it is drawn
                }
            }
        }
        known.scrapedTold = true;
    }

    /** A client tick: each heart that is due beats (its clock runs on between the server's words). */
    static void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END || KNOWN.isEmpty() || mc.level == null
                || mc.isPaused()) {
            return;
        }
        // Those of another level let go, and those gone far from (the server tells a lair again within STAIN_TRACK, 192
        // blocks of it): every one this client had seen in a session kept its shape, web, oil and their buffers on the
        // GPU, some tens of MB a lair. Nothing of a lair is drawn or heard so far off.
        KNOWN.values().removeIf(known -> known.level != mc.level || mc.player != null
                && !known.near(mc.player.getX(), mc.player.getY(), mc.player.getZ(), FORGET));
        long now = mc.level.getGameTime();
        for (Known known : KNOWN.values()) {
            LairGrip.tick(mc.level, known, now); // a crumbling claw's lumps breaking as they come down
            if (known.period <= 0 || known.stage < 0) {
                continue;
            }
            if (known.nextBeat < now - 4L * known.period) {
                known.nextBeat = now; // told long ago, or the game stood still: on from now
            }
            while (known.nextBeat <= now) {
                known.beat(known.nextBeat);
                known.nextBeat += known.period;
            }
        }
    }

    static void forget() {
        KNOWN.clear();
    }

    /** Whether {@code x, y, z} is by a lair this client knows (within {@code reach} of the box its air fills). */
    public static boolean nearLair(double x, double y, double z, double reach) {
        ClientLevel level = Minecraft.getInstance().level;
        for (Known known : KNOWN.values()) {
            if (known.level == level && known.near(x, y, z, reach)) {
                return true;
            }
        }
        return false;
    }

    /** Dev only: every lair's veins worked out anew and drawn from them (a switch changed how they are laid). */
    public static void layVeinsAgain() {
        KNOWN.values().forEach(Known::layAgain);
        LairVeins.forgetCells();
    }

    static void drawn(int quads, long nanos, boolean collected) {
        drawnQuads = quads;
        drawnFrames++;
        drawnTotal += nanos;
        drawnMost = Math.max(drawnMost, nanos);
        if (collected) {
            drawnCollected++;
        } else {
            drawnClean = Math.max(drawnClean, nanos);
            drawnOver += nanos > 3_000_000 ? 1 : 0;
        }
    }

    /** For the autotest's report: the veins' cost over the frames since it last asked (ms), and from now on anew. */
    public static String cost() {
        String cost = String.format(java.util.Locale.ROOT, "lair veins: %.3f ms a frame over %d, %.3f ms at most "
                        + "(%.3f in the frames no collection stopped, %d frames it did), %d frames over 3 ms, %d quads the last",
                drawnFrames == 0 ? 0 : drawnTotal / 1e6 / drawnFrames, drawnFrames, drawnMost / 1e6, drawnClean / 1e6,
                drawnCollected, drawnOver, drawnQuads);
        drawnFrames = drawnTotal = drawnMost = drawnClean = drawnOver = drawnCollected = 0;
        return cost;
    }

    /**
     * For the autotest's films: the point of the nearest lair's way {@code ahead} points on from where
     * {@code px, py, pz} is (inward to the heart, or out to the mouth), at a walker's eye height; null with no lair.
     */
    public static double[] ahead(ClientLevel level, double px, double py, double pz, boolean in, int ahead) {
        Known best = null;
        for (Known known : KNOWN.values()) {
            if (known.level == level && (best == null || Math.hypot(px - known.x, pz - known.z)
                    < Math.hypot(px - best.x, pz - best.z))) {
                best = known;
            }
        }
        if (best == null) {
            return null;
        }
        LairShape shape = best.shape();
        double x = px - best.x, y = py - best.y, z = pz - best.z;
        int i = (int) shape.nearestRoute(x - 0.5, y, z - 0.5)[0], last = shape.route.size() - 1;
        java.util.Set<Long> socket = new java.util.HashSet<>();
        shape.socket.forEach(c -> socket.add(LairShape.key(c[0], c[1], c[2])));
        // The way's first points stand on the socket: going out, a walker makes for the first one past it.
        while (!in && i < last && Math.hypot(shape.route.get(i)[0] - shape.heart.x, shape.route.get(i)[2] - shape.heart.z) < 3) {
            i++;
        }
        // The farthest of the next few points it could walk straight to through the lair's air (its whole height
        // clear, the socket's blocks not): one behind a bend's corner, or over a step, walks its walker into the wall.
        int to = Math.max(0, Math.min(last, i + (in ? -1 : 1)));
        for (int k = 2; k <= ahead; k++) {
            int j = Math.max(0, Math.min(last, i + (in ? -k : k)));
            double[] q = shape.route.get(j);
            double dx = q[0] + 0.5 - x, dy = q[1] - y, dz = q[2] + 0.5 - z, d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            boolean seen = true;
            for (double t = 0.6; t < d && seen; t += 0.4) {
                int cx = (int) Math.floor(x + dx * t / d), cz = (int) Math.floor(z + dz * t / d);
                double cy = y + dy * t / d;
                for (double up : new double[]{0.6, 1.6}) {
                    long cell = LairShape.key(cx, (int) Math.floor(cy + up), cz);
                    seen &= shape.air.containsKey(cell) && !socket.contains(cell);
                }
            }
            if (!seen) {
                break;
            }
            to = j;
        }
        double[] p = shape.route.get(to);
        double tx = p[0] + 0.5, tz = p[2] + 0.5;
        if (!in) {
            // By the socket with that point on its far side: round it, past its side nearer the way.
            double hx = shape.heart.x + 0.5, hz = shape.heart.z + 0.5, ax = x - hx, az = z - hz, r = Math.hypot(ax, az);
            double bx = tx - x, bz = tz - z, b2 = bx * bx + bz * bz;
            double t = b2 < 1e-9 ? 0 : Math.max(0, Math.min(1, -(ax * bx + az * bz) / b2));
            if (r < 4.5 && Math.hypot(ax + t * bx, az + t * bz) < Math.min(2.2, r - 0.3)) {
                double a = Math.atan2(az, ax) + (ax * bz - az * bx >= 0 ? 1 : -1) * Math.PI / 2;
                tx = hx + 3.6 * Math.cos(a);
                tz = hz + 3.6 * Math.sin(a);
            }
        }
        return new double[]{best.x + tx, best.y + p[1] + 1.62, best.z + tz};
    }

    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(LairEntities.SLEEPER.get(), NoopRenderer::new);
        event.registerEntityRenderer(LairEntities.MINI_TREMOR.get(), MiniRenderer::new);
    }

    /** The bumps of this frame: every small one near the camera (looked for once a tick). */
    public static List<ClientTremor.RenderState> states(ClientLevel level, float partialTick) {
        if (level == null) {
            return List.of();
        }
        long tick = level.getGameTime();
        if (tick != scanned || level != scannedLevel) {
            scanned = tick;
            scannedLevel = level;
            SEEN.clear();
            net.minecraft.world.phys.Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double across = 2 * TremorConfig.CLIENT.deformationDistance();
            SEEN.addAll(level.getEntitiesOfClass(MiniTremor.class, AABB.ofSize(camera, across, across, across)));
        }
        if (SEEN.isEmpty()) {
            return List.of();
        }
        double now = (tick + partialTick) / 20.0;
        List<ClientTremor.RenderState> states = new ArrayList<>(SEEN.size());
        for (Entity e : SEEN) {
            if (e.isRemoved()) {
                continue;
            }
            ClientTremor.RenderState state = mini((MiniTremor) e, e.getPosition(partialTick), forward(e), partialTick, now);
            if (state != null) {
                states.add(state);
            }
        }
        return states;
    }

    private static Vec3 forward(Entity e) {
        double dx = e.getX() - e.xo, dz = e.getZ() - e.zo, d = Math.hypot(dx, dz);
        return d > 1e-4 ? new Vec3(dx / d, 0, dz / d) : new Vec3(Math.sin(e.getId()), 0, Math.cos(e.getId()));
    }

    private static ClientTremor.RenderState mini(MiniTremor m, net.minecraft.world.phys.Vec3 at, Vec3 forward,
                                                 float partialTick, double now) {
        if (tremor.lair.MotionTrace.ON) {
            tremor.lair.MotionTrace.line("F", m, partialTick, at.x, at.y, at.z, "");
        }
        double age = m.stateAge() + partialTick;
        double height = MINI * (1 + 0.12 * Math.sin(now * 5 + m.getId()));
        // Its strike is seen only through the resonant helmet (the owner, 2026-11-22): to anyone else the ground over
        // it never heaves up for it, its creeping bump stays as it is.
        float sight = ResonantSight.sight();
        switch (m.state()) {
            case MiniTremor.UP -> height += MINI_UP * up(age) * sight;
            case MiniTremor.MEND, MiniTremor.FEED -> {
                // Gone up into the finger: its bump stays at the foot it went in by, as it was.
                at = m.mendBase();
            }
            case MiniTremor.BURST -> height = (height + (m.struckMending() ? 0 : MINI_UP * up(m.struckAt()) * sight))
                    * Math.max(0, 1 - age / RaidRules.BURST_TICKS);
            case MiniTremor.SINK -> height *= Math.max(0, 1 - age / MiniTremor.SINK_TICKS);
            default -> {
            }
        }
        // It rises out of the floor once it is out of its sleeper's knot (in the knot it is the knot's to draw).
        height *= LairKnots.out(m, partialTick);
        if (height < 0.02) {
            return null;
        }
        return new ClientTremor.RenderState(new BumpFrame(new Vec3(at.x, at.y, at.z), UP, forward),
                MINI_SHAPE.withAmplitude(height), MINI + MINI_UP, now, Integer.MIN_VALUE / 2 + m.getId(),
                Stage.HUNTING, Double.NaN, null);
    }

    /** How far up a small one is at {@code age} ticks into its rise, 0..1: up fast, held, down again. */
    static double up(double age) {
        return up(age, RaidRules.UP_TICKS);
    }

    /** {@link #up} for a rise of {@code ticks} (a small one up mending the grip stays longer). */
    static double up(double age, int ticks) {
        return SleeperEntity.smooth(age / RaidRules.RISE_TICKS)
                * (1 - SleeperEntity.smooth((age - (ticks - RaidRules.SINK_TICKS)) / RaidRules.SINK_TICKS));
    }

    /**
     * The nearest lair in the world whose stain this client knows, within {@code range} blocks of {@code x, z}:
     * {x, z} of its hole, or null.
     */
    public static double[] nearestLair(ClientLevel level, double x, double z, double range) {
        double[] best = null;
        double bestD = range * range;
        for (LairClient.Seen seen : LairClient.LAIRS.values()) {
            if (seen.level != level || (seen.p.flags() & TremorLairPayload.WORLD) == 0 || seen.p.r1() <= 0) {
                continue;
            }
            double d = (seen.p.x() - x) * (seen.p.x() - x) + (seen.p.z() - z) * (seen.p.z() - z);
            if (d < bestD) {
                bestD = d;
                best = new double[]{seen.p.x(), seen.p.z()};
            }
        }
        return best;
    }

    /**
     * A small one up out of the ground: a clump of the floor's own blocks and the oil's, each its own size and turn,
     * shut round a lump of the creature's flesh, rising out of the floor in the light that falls there. Over its
     * strike, the moment a blow kills it, the clump stands open, its blocks apart, the flesh in it lit, but only to one
     * wearing the resonant helmet ({@link ResonantSight}); to anyone else it strikes shut. A blow that glances off
     * knocks it back. It shuts and sinks back; struck, its blocks fly apart cracking and shrink to nothing.
     */
    static final class MiniRenderer extends EntityRenderer<MiniTremor> {
        private static final int SHELL = 7;
        private final BlockRenderDispatcher blocks;

        MiniRenderer(EntityRendererProvider.Context context) {
            super(context);
            blocks = context.getBlockRenderDispatcher();
            shadowRadius = 0;
        }

        @Override
        public void render(MiniTremor mini, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers,
                           int light) {
            int state = mini.state();
            if (state != MiniTremor.UP && state != MiniTremor.BURST && state != MiniTremor.MEND && state != MiniTremor.FEED) {
                return;
            }
            boolean burst = state == MiniTremor.BURST;
            // Mending, it clings to the finger it climbed out of, smaller, open, facing it, its flesh throbbing.
            boolean mends = state == MiniTremor.MEND || state == MiniTremor.FEED || burst && mini.struckMending();
            int held = RaidRules.LATCH_TICKS + (state == MiniTremor.FEED ? RaidRules.FEED_TICKS : RaidRules.MEND_TICKS);
            int all = held + RaidRules.DROP_TICKS;
            // Struck, it goes on from where it was in its rise, its blocks flying apart from there.
            float fly = burst ? mini.stateAge() + partialTick : 0, was = burst ? mini.struckAt() : 0;
            float age = burst ? was + fly : mini.stateAge() + partialTick;
            BlockState ground = mini.level().getBlockState(net.minecraft.core.BlockPos.containing(mini.getX(),
                    mini.getY() - 0.5, mini.getZ()));
            BlockState oil = TremorBlocks.OILED_STONE.get().defaultBlockState();
            if (ground.isAir() || !ground.getFluidState().isEmpty() || ground.is(TremorBlocks.OILED_STONE.get())
                    || ground.getRenderShape() != net.minecraft.world.level.block.RenderShape.MODEL) {
                // Where the floor is the oil's black (or none), the rock under the oil: a clump all of black was
                // not seen coming up, whatever light fell on it.
                ground = (mini.getY() < 0 ? net.minecraft.world.level.block.Blocks.DEEPSLATE
                        : net.minecraft.world.level.block.Blocks.STONE).defaultBlockState();
            }
            Random random = new Random(mini.getId() * 0x9E3779B97F4A7C15L);
            float risen = burst ? was : age;
            // Striking, it comes up out of the floor only to one wearing the resonant helmet (the owner, 2026-11-22: the
            // strike must not be seen without it); to anyone else it stays under the floor and its bite just lands.
            float sight = ResonantSight.sight();
            double up = mends ? SleeperEntity.smooth(risen / 5.0) * (1 - SleeperEntity.smooth((risen - held) / RaidRules.DROP_TICKS))
                    : up(risen) * sight;
            // How far its shell stands open: clinging to the grip, from the tick it can be struck to the tick it no longer
            // can; striking, only to one wearing the resonant helmet, over the moment its heart is open (the owner: to
            // anyone else it strikes shut; HeartRules); burst, all.
            double open = mends ? SleeperEntity.smooth((risen - RaidRules.HIT_FROM) / 3.0)
                    * (1 - SleeperEntity.smooth((risen - (held - 3)) / 3.0))
                    : tremor.core.lair.HeartRules.drawnOpen(risen) * sight;
            open += (1 - open) * SleeperEntity.smooth(fly / 3.0);
            // A blow glanced off its stone: the clump knocked back from its player and settling.
            float knock = Math.max(0, 1 - (mini.sinceGlance() + partialTick) / 6F);
            float gone = burst ? (float) Math.max(0, 1 - fly / RaidRules.BURST_TICKS) : 1;
            float scale = mends ? 0.95F * (float) Math.max(0.05, up) : 1;
            double middle = (mends ? 0.3 : -0.8 + up * 1.38) + 0.03 * Math.sin(age * 0.9)
                    + (burst ? 0.1 * fly - 0.014 * fly * fly : 0);
            // Its bite: the flesh in it lunges out at its player (it came up a cell off them) and back; to one without
            // the helmet it strikes without a move, a shut clump (the owner, 2026-11-22: the bite just lands).
            double lunge = mends || burst ? 0 : sight * 1.25 * SleeperEntity.smooth((risen - (RaidRules.BITE_AT - 3)) / 3.0)
                    * (1 - SleeperEntity.smooth((risen - RaidRules.BITE_AT) / 5.0));
            // Up at its player as it is up over it (one on a step: the owner, 2026-11-24), never down at their feet.
            net.minecraft.client.player.LocalPlayer me = Minecraft.getInstance().player;
            double rise = 0.1;
            if (me != null && lunge > 0) {
                double hx = me.getX() - mini.getX(), hz = me.getZ() - mini.getZ();
                double dy = me.getY() + 0.9 - (mini.getY() + middle);
                rise = Math.max(0.1, Math.min(1.5, dy / Math.max(0.8, Math.sqrt(hx * hx + hz * hz))));
            }
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(-yaw));
            if (knock > 0) {
                pose.translate(0, 0, -0.1 * knock * Math.cos((mini.sinceGlance() + partialTick) * 1.4));
                pose.mulPose(Axis.XP.rotation(-0.14F * knock));
            }
            // The flesh in it.
            BlockState flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState().setValue(tremor.block.LairVeinBlock.PULSE,
                    open > 0.6 ? 1 : open > 0.2 ? 2 : 0);
            float core = 0.5F * gone * scale * (1 + (mends ? 0.13F : 0.07F) * (float) Math.sin(age * (mends ? 1.1 : 1.4)));
            if (core > 0.01F) {
                pose.pushPose();
                pose.translate(0, middle + rise * lunge, lunge + (mends ? 0.12 : 0));
                pose.mulPose(Axis.YP.rotation(age * 0.07F));
                pose.mulPose(Axis.XP.rotation(0.5F));
                pose.scale(core, core, core);
                pose.translate(-0.5, -0.5, -0.5);
                blocks.renderSingleBlock(flesh, pose, buffers, open > 0.6 ? net.minecraft.client.renderer.LightTexture.FULL_BRIGHT
                        : light, OverlayTexture.NO_OVERLAY);
                pose.popPose();
            }
            // Its shell: round the flesh and over it, shut tight or standing apart.
            for (int i = 0; i < SHELL; i++) {
                boolean top = i == SHELL - 1;
                double a = 2 * Math.PI * i / (SHELL - 1) + (random.nextDouble() - 0.5) * 0.7;
                double away = (top ? 0 : (0.3 + 0.1 * random.nextDouble()) * (1 + 0.8 * open + 0.5 * fly)) * scale;
                double high = (top ? 0.34 + 0.32 * open + 0.12 * fly : (random.nextDouble() - 0.45) * 0.42) * scale;
                float size = (0.4F + 0.2F * random.nextFloat()) * gone * scale, spin = random.nextFloat() * 6.283F,
                        wobble = random.nextFloat() * 6.283F;
                BlockState block = random.nextInt(4) == 0 ? oil : ground;
                if (size <= 0.01F) {
                    continue;
                }
                pose.pushPose();
                pose.translate(away * Math.cos(a), middle + high, away * Math.sin(a));
                pose.mulPose(Axis.YP.rotation(spin + (float) fly * 0.3F));
                pose.mulPose(Axis.XP.rotation((float) Math.sin(wobble + age * 0.2) * 0.25F + (float) (0.5 * open)));
                pose.scale(size, size, size);
                pose.translate(-0.5, -0.5, -0.5);
                blocks.renderSingleBlock(block, pose, buffers, light, OverlayTexture.NO_OVERLAY);
                if (burst) { // breaking as the game's blocks break, cracks running through it as it flies apart
                    ResonantSight.cracks(buffers.getBuffer(net.minecraft.client.renderer.Sheets.cutoutBlockSheet()),
                            pose.last(), Math.min(9, 4 + (int) (fly * 1.5F)), light);
                }
                pose.popPose();
            }
            pose.popPose();
        }

        @Override
        public ResourceLocation getTextureLocation(MiniTremor mini) {
            return InventoryMenu.BLOCK_ATLAS;
        }
    }
}
