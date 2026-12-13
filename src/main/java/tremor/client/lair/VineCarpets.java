package tremor.client.lair;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferVertexConsumer;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.block.VineCarpetBlockEntity;
import tremor.core.lair.LairShape;
import tremor.core.shape.SwallowBlots;
import tremor.core.shape.VineFace;
import tremor.core.shape.VineSignal;
import tremor.core.shape.VineTendrils;
import tremor.core.shape.WebTexels;

/**
 * Draws the carpets of the lair's vine ({@code tremor.block.VineCarpetBlock}), set down anywhere (the owner,
 * 2026-11-26: «просто рендер для игрока будет особый получается»): strands of the lair's own vine, as {@link LairVeins}
 * draws it: hard pixels of the flesh just off the faces, its bright texels and its dark ones, lit by the light before
 * each face. Its web crawls out from where it was set like tentacles (the owner, 2026-12-01: «я думал чтобы оно именно как
 * тентакли расползалось от своего источника на ближайшие блоки»): many thin strands from the middle of each face it lies on,
 * as thin as the lair's own and long, wandering and branching, over the faces as they lie, round corners and over edges, never
 * through a block ({@link VineTendrils}), as long as the client's config lets them ({@code effects.vineReach}). Laid, they
 * grow out along themselves from its middle (2026-12-01: «когда чел ставит лозу опять же не должно быть сразу ровной
 * обрезки по блоку, можно сразу вот делать анимацию плавное распространения по изначальному блоку и побокам»): at once,
 * quick at first and slowing, over its own block in a few seconds and on over the sides, whole in
 * {@link VineFace#GROW} ticks ({@link VineFace#front}); each strand's tip pointed as it grows (its middle ahead of its
 * edges), so nothing is ever cut off straight, at its block's edge or anywhere. Broken, they die away where they lay
 * ({@link #gone}). Where carpets lie near each other (2026-12-01: «если лоза замечала другую лозу в
 * ближайшем радиусе то было там более крепкое сплетение»), a thick braid runs between them ({@link VineTendrils#braids},
 * drawn by the one of the two lower in the world), worked out with the ways.
 * Only drawn: no block is placed (glow lichen does not spread by itself either, and the server has nothing to do for
 * it). Its strands are worked out once a carpet, again only when the server says blocks near it changed
 * ({@link VineCarpetBlockEntity#version}) and they changed what its strands lie on or by or the light on them
 * ({@link Look#lies}), its own faces did or the reach was set anew, a few carpets a frame at most. By a mined node (the owner, 2026-11-25: «короче типа визуально пульсации будут от лазы видны и чем больше заполнен
 * узел, тем сильнее пульсация, а вообще надо подумать как можно понимать что последняя стадия, может как раз благодаря
 * лазе это сделать») a carpet whose strands come near it carries its beat on to the carpets whose strands come near its
 * own (2026-12-01: «сигнал от узла или другой лозы принимала на расстоянии блока-двух смотря как визуально она
 * располагается»; {@link VineSignal}, worked out again only once a carpet's strands or a node came or went): with each
 * beat of the node its light runs along their strands from where it came in, as a lair's beat runs through its web, at
 * {@link LairVeins#SPEED}; soft (2026-12-01: «импульс который распространяется от сердца он типа должен быть мягким и
 * плавным +- чтоб не чувствовалось что он по сетке блоков мерцает условно»): on along each strand as it lies, never face
 * by face, its light easing up at the band's head and easing away behind it ({@link #band}); brighter the fuller the node
 * (an empty one carries nothing), and the more often the fuller, if more seldom than the node beats ({@link #period}).
 * At its last stage the vine never goes dark between the beats: its bright strands smoulder in the dim light, breathing,
 * so the last stage is read off it far from the node. Grown whole, a carpet's strands at rest (and their smoulder) are
 * kept on the video card, as a lair's web is, and drawn from there after the block entities ({@link #onRenderLevelStage});
 * the beat's bands alone are made anew each frame. Render thread.
 */
public final class VineCarpets implements BlockEntityRenderer<VineCarpetBlockEntity> {
    private static final ResourceLocation FLESH = new ResourceLocation(Tremor.MODID, "block/lair_vein"),
            DIM = new ResourceLocation(Tremor.MODID, "block/lair_vein_dim"),
            LIT = new ResourceLocation(Tremor.MODID, "block/lair_vein_lit");
    /** A beat's light, its head and its tail, is this long (blocks), as a lair's; its head this share of it. */
    private static final double TAIL = 2.4, HEAD = 0.25;
    /** A band's three looks, the lit flesh, the dim and the flesh's own: from how bright on each is ({@link #beat}). */
    private static final double[] LOOKS = {2.3, 1.4, 0.6};
    /** The ways of the nodes' signals along the carpets ({@link LairShape#key} of each), and whether to work them out. */
    private static java.util.Map<Long, VineSignal.Way> ways = java.util.Map.of();
    private static boolean waysStale = true;
    /** When the ways were last worked out (ns): while carpets keep coming, once a quarter second at most. */
    private static long waysAt = Long.MIN_VALUE / 2;
    /**
     * The braids each carpet draws (the other carpets' sources, and {@link java.util.Arrays#deepHashCode} of them), and
     * whether to work them out, for which reach.
     */
    private static Map<VineCarpetBlockEntity, Braids> braids = Map.of();
    private static boolean braidsStale = true;
    private static int braidsFor = -1;
    /** The carpets broken (not let go with their chunk), dying away where they lay; who draws them. */
    private static final List<Dead> DEAD = new ArrayList<>();
    private static final VineCarpets OWN = new VineCarpets(null);
    /** Strands worked out in a frame, at most this long (ns): the rest wait for the next frames. */
    private static final long BUDGET = 2_000_000;
    private static long window, spent;
    /** As the lair's web: a strand's dark texels keep this much of the flesh's colour; how far off its face it lies. */
    private static final float RIM = 0.55f, LIFT = 0.003f, LIFT_DISTANCE = 16;
    /**
     * Kept on the video card, a carpet's strands lie this many of its lifts off the faces, their smoulder this many, the
     * beat's bands over them at least this many.
     */
    private static final float REST = 1.5f, GLOW = 2.5f, BAND = 3.5f;
    /** The carpets kept on the video card drawn this frame: each {look, its block, its smoulder's tone (NaN: none)}. */
    private static final List<Object[]> KEPT = new ArrayList<>();
    /** At most this many carpets' strands put on the video card in a frame; how many this frame, which frame. */
    private static final int BUILDS = 4;
    private static int builds, buildsIn, frame;
    private static BufferBuilder building;
    /**
     * A vertex of the block format (bytes); {@link #quad}'s vertices laid so far, how many bytes of them, for which
     * consumer, and the builder they go into ({@link #flush}; null: each vertex through the consumer's own call).
     */
    private static final int VERTEX = 32;
    private static final java.nio.ByteBuffer LAYING = java.nio.ByteBuffer.allocateDirect(1 << 16)
            .order(java.nio.ByteOrder.nativeOrder());
    private static final long LAYING_AT = MemoryUtil.memAddress(LAYING);
    private static int laid;
    private static VertexConsumer laidFor;
    private static BufferBuilder laidInto;
    private static final java.lang.invoke.MethodHandle FORMAT = format();
    private static final boolean LITTLE = java.nio.ByteOrder.nativeOrder() == java.nio.ByteOrder.LITTLE_ENDIAN;
    /** The carpets this client has, for the ways along them (every one loaded)... */
    static final Set<VineCarpetBlockEntity> LAID = Collections.newSetFromMap(new IdentityHashMap<>());
    /** ...and the nodes. */
    static final Set<net.minecraft.world.level.block.entity.BlockEntity> NODES =
            Collections.newSetFromMap(new IdentityHashMap<>());

    private final float[] shade = new float[6];
    private final int[] rows = new int[16], rects = new int[4 * 256], lit = new int[3 * 16];
    /**
     * The face being drawn under the pose ({@link #plane}): its corner, its axes, its normal (and its bytes as a vertex
     * holds them), its edge's overhang; the last colour {@link #quad} laid, and its bytes.
     */
    private final org.joml.Vector3f corner = new org.joml.Vector3f(), axisU = new org.joml.Vector3f(),
            axisV = new org.joml.Vector3f(), n = new org.joml.Vector3f();
    private int normal, colour, rgba; // colour naught: none yet (a colour of the flesh is never naught)
    private float over;

    public VineCarpets(BlockEntityRendererProvider.Context context) {
    }

    /** Mod bus. */
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(TremorBlocks.LAIR_VINE_ENTITY.get(), VineCarpets::new);
    }

    public static void laid(VineCarpetBlockEntity carpet) {
        LAID.add(carpet);
        changed();
    }

    /**
     * A carpet gone: broken, its strands die away where they lay (the owner, 2026-12-02: «при ломании желательно сделать
     * анимацию типа отмирания лозы»), from their tips back to its source ({@link VineFace#back}); let go with its chunk,
     * they go.
     */
    public static void gone(VineCarpetBlockEntity carpet) {
        LAID.remove(carpet);
        Level level = carpet.getLevel();
        if (carpet.look instanceof Look look) {
            look.close();
            if (!carpet.unloaded && level != null) {
                long now = level.getGameTime();
                double front = VineFace.front(now - carpet.placedAt(), look.far);
                float far = 0;
                for (Face face : look.faces) {
                    far = Math.max(far, face.die(new float[face.web.texels.length], now, front));
                    face.at = Long.MIN_VALUE;
                }
                for (Face face : look.faces) {
                    face.dieFar = far;
                }
                look.dying.addAll(look.faces);
                DEAD.add(new Dead(look, carpet.getBlockPos(), level, carpet.placedAt()));
            }
        }
        changed();
    }

    /** A carpet broken, dying away where it lay: its look, its block, its level, when it was laid. */
    private record Dead(Look look, BlockPos at, Level level, long placedAt) {
    }

    /** A node came (set down, or its chunk loaded): the carpets whose strands come near it carry its beat. */
    public static void nodeCame(net.minecraft.world.level.block.entity.BlockEntity node) {
        NODES.add(node);
        changed();
    }

    public static void nodeGone(net.minecraft.world.level.block.entity.BlockEntity node) {
        NODES.remove(node);
        changed();
    }

    /**
     * Game bus: a level of this client left (another dimension, or the game left): its carpets and nodes forgotten, their
     * strands let go of the video card. The game never tells the block entities of a level left that they are gone.
     */
    public static void onLevelUnload(net.minecraftforge.event.level.LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        int carpets = LAID.size(), nodes = NODES.size();
        LAID.removeIf(c -> {
            if (c.getLevel() != event.getLevel()) {
                return false;
            }
            if (c.look instanceof Look look) {
                look.close();
            }
            c.look = null;
            return true;
        });
        NODES.removeIf(n -> n.getLevel() == event.getLevel());
        DEAD.removeIf(d -> d.level() == event.getLevel());
        ways = java.util.Map.of();
        braids = Map.of();
        changed();
        Tremor.LOGGER.debug("Vine carpets: a level left, {} carpets and {} nodes forgotten", carpets - LAID.size(),
                nodes - NODES.size());
    }

    /**
     * A carpet's strands or a node came or went: the signals' ways and the braids are worked out again before the next
     * is drawn.
     */
    public static void changed() {
        waysStale = true;
        braidsStale = true;
    }

    /** The braids a carpet draws, and their hash (which braids its strands were worked out with). */
    private record Braids(List<double[]> to, int hash) {
        static final Braids NONE = new Braids(List.of(), java.util.Arrays.deepHashCode(new Object[0]));
    }

    /** The braids {@code carpet} draws: to the source of each carpet it braids with that lies higher in the world. */
    private static Braids braids(Level level, VineCarpetBlockEntity carpet, int reach) {
        if (braidsStale || braidsFor != reach) {
            braidsStale = false;
            braidsFor = reach;
            List<VineCarpetBlockEntity> carpets = new ArrayList<>();
            for (VineCarpetBlockEntity c : LAID) {
                if (c.getLevel() == level) {
                    carpets.add(c);
                }
            }
            carpets.sort(java.util.Comparator.comparingLong(c -> c.getBlockPos().asLong()));
            List<VineCarpetBlockEntity> laid = new ArrayList<>();
            List<double[]> sources = new ArrayList<>();
            for (VineCarpetBlockEntity c : carpets) {
                BlockPos p = c.getBlockPos();
                double[] source = VineTendrils.source(p.getX(), p.getY(), p.getZ(), sides(c.getBlockState()));
                if (source != null) {
                    laid.add(c);
                    sources.add(source);
                }
            }
            Map<VineCarpetBlockEntity, List<double[]>> to = new IdentityHashMap<>();
            for (int[] pair : VineTendrils.braids(sources, reach)) {
                to.computeIfAbsent(laid.get(pair[0]), k -> new ArrayList<>()).add(sources.get(pair[1]));
            }
            Map<VineCarpetBlockEntity, Braids> out = new IdentityHashMap<>();
            to.forEach((c, list) -> out.put(c, new Braids(list, java.util.Arrays.deepHashCode(list.toArray()))));
            braids = out;
        }
        return braids.getOrDefault(carpet, Braids.NONE);
    }

    /**
     * Whether {@code look} no longer fits {@code carpet}: none yet, the server said blocks near it changed, its faces
     * changed, the reach was set anew, or its braids changed.
     */
    private static boolean stale(Level level, VineCarpetBlockEntity carpet, Look look, int reach) {
        if (look == null || look.state != carpet.getBlockState() || look.reach != reach
                || look.braided != braids(level, carpet, reach).hash()) {
            return true;
        }
        if (look.version != carpet.version()) {
            if (!look.lies(level)) {
                return true;
            }
            look.version = carpet.version(); // blocks near it changed, none its strands lie on or by: they stay
            Tremor.LOGGER.debug("Vine carpet at {}: blocks near it changed, its strands kept",
                    carpet.getBlockPos().toShortString());
        }
        return false;
    }

    /**
     * {@code carpet}'s look, its strands worked out anew first if they are stale and this frame's budget lets them be
     * (else the stale one, or null: its turn comes in a frame or two). Worked out anew as what they lie on changed, only
     * the runs of them that changed change, the old dying away, the new growing in ({@link VineFace#shift}); for another
     * reach, all at once.
     */
    private static Look looked(Level level, VineCarpetBlockEntity carpet, int reach) {
        Look look = carpet.look instanceof Look l ? l : null;
        if (!stale(level, carpet, look, reach)) {
            return look;
        }
        if (!budgetLeft()) {
            return look;
        }
        long began = System.nanoTime();
        boolean moved = look != null && look.state != carpet.getBlockState();
        Look fresh = look(level, carpet);
        if (look != null) {
            look.close();
            if (look.reach == fresh.reach) {
                long now = level.getGameTime();
                fresh.dying.addAll(VineFace.shift(look.faces, look.dying, fresh.faces, now,
                        VineFace.front(now - carpet.placedAt(), look.far), fresh.far));
            }
        }
        look = fresh;
        carpet.look = look;
        waysStale = true; // its strands lie anew: the beat's ways along them too
        braidsStale |= moved; // its faces changed: where its strands come from may have
        spent += System.nanoTime() - began;
        return look;
    }

    /** Whether the budget for working strands out has some left in this window of 16 ms of the clock. */
    private static boolean budgetLeft() {
        long now = System.nanoTime();
        if (now - window > 16_000_000) {
            window = now;
            spent = 0;
        }
        return spent < BUDGET;
    }

    /** The faces of its cell a carpet lies on (Direction ordinals). */
    private static int[] sides(BlockState state) {
        return java.util.Arrays.stream(Direction.values()).filter(d -> MultifaceBlock.hasFace(state, d))
                .mapToInt(Direction::ordinal).toArray();
    }

    /** The way of a node's signal into {@code carpet}, or null: none reaches it. */
    private static VineSignal.Way way(Level level, VineCarpetBlockEntity carpet) {
        if (waysStale && System.nanoTime() - waysAt > 250_000_000L) {
            waysStale = false;
            waysAt = System.nanoTime();
            java.util.Map<Long, List<VineTendrils.Point>> strands = new java.util.HashMap<>();
            for (VineCarpetBlockEntity c : LAID) {
                if (c.getLevel() == level && c.look instanceof Look l) {
                    strands.put(LairShape.key(c.getBlockPos().getX(), c.getBlockPos().getY(), c.getBlockPos().getZ()), l.points);
                }
            }
            List<Long> nodes = new ArrayList<>();
            for (var n : NODES) {
                if (n.getLevel() == level) {
                    nodes.add(LairShape.key(n.getBlockPos().getX(), n.getBlockPos().getY(), n.getBlockPos().getZ()));
                }
            }
            ways = strands.isEmpty() || nodes.isEmpty() ? java.util.Map.of() : VineSignal.ways(strands, nodes);
        }
        BlockPos p = carpet.getBlockPos();
        return ways.get(LairShape.key(p.getX(), p.getY(), p.getZ()));
    }

    /** A carpet's strands as worked out: for which of the server's words and faces, and on each face. */
    static final class Look {
        /** The server's count of the changes near it it was worked out for, or found unchanged by ({@link #lies}). */
        int version;
        final int reach;
        /**
         * The cells its strands asked of as they were worked out ({@link LairShape#key} each), and their shapes then
         * ({@link #shape}): the same answers, the same strands.
         */
        long[] asked = new long[0];
        int[] answers = new int[0];
        final BlockState state;
        /** Which braids it was worked out with ({@link java.util.Arrays#deepHashCode} of them). */
        int braided;
        final List<Face> faces = new ArrayList<>();
        /** Faces of its strands dying away ({@link Face#dies}). */
        final List<Face> dying = new ArrayList<>();
        /** Points along its strands, for the signal. */
        List<VineTendrils.Point> points = List.of();
        /** Its farthest strand's length (blocks along it): grown whole once it is out that far. */
        float far;
        /** Grown whole; its strands at rest and their smoulder on the video card, and in which pixels of the flesh. */
        boolean whole;
        /** Whether any of its faces moves with its block ({@link Face#moves}): those are never kept on the card. */
        boolean moves;
        VertexBuffer rest, glow;
        TextureAtlasSprite builtWith;

        void close() {
            if (rest != null) {
                rest.close();
            }
            if (glow != null) {
                glow.close();
            }
            rest = glow = null;
        }

        /**
         * Whether its strands still lie as worked out: each cell they asked of open or not as it was, each face lit as it
         * was (else blocks near it changed what they lie on, or the light on them).
         */
        boolean lies(Level level) {
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int i = 0; i < asked.length; i++) {
                int[] c = LairShape.cell(asked[i]);
                if (shape(level, at.set(c[0], c[1], c[2])) != answers[i]) {
                    return false;
                }
            }
            for (Face face : faces) {
                if (net.minecraft.client.renderer.LevelRenderer.getLightColor(level, lit(face.web, face.thin, at))
                        != face.light) {
                    return false;
                }
            }
            return true;
        }

        Look(int version, BlockState state, int reach) {
            this.version = version;
            this.state = state;
            this.reach = reach;
        }
    }

    /**
     * A face the strands lie on ({@link VineTendrils.Face}: its block, side and texels), the light in the open cell
     * before it, its rectangles as grown at {@link #at} (MAX_VALUE: grown whole), the farthest arc on it.
     */
    static final class Face extends VineFace {
        final int light;
        int[] bright, dark;
        long at = Long.MIN_VALUE;
        /** Its block, for the view's frustum. */
        final AABB box;
        /**
         * Its texels by how far along they lie past the carpet's own place on its signal's way (blocks), nearest first:
         * which ({@code order}), how far ({@code sorted}), their u and v; the least and the most; for which way.
         */
        int[] order;
        float[] sorted;
        byte[] uv;
        float least, most;
        VineSignal.Way alongFor;
        /**
         * Of each texel in that order, how far behind a band's head (blocks) its three looks hold for a node
         * {@link #holdsFor} full ({@link #holds}): {lit from, to, dim from, to, any from, to}.
         */
        float[] holds;
        int holdsFor = -1;

        /**
         * On a low block's top ({@link VineTendrils.Face#raise}), how far its strands run down its side at each edge
         * (-u, +u, -v, +v; blocks): to the floor beyond, or to its own block's top where nothing is beyond.
         */
        final float[] drop = new float[4];
        /**
         * Its block; whether it lies on that block's panel or post ({@link #thin}), and whether it goes with the block as
         * it moves ({@link #moves}: drawn each frame as the block stands).
         */
        final BlockPos pos;
        boolean thin, moves;

        Face(VineTendrils.Face web, int light) {
            super(web);
            pos = new BlockPos(web.x, web.y, web.z);
            this.light = light;
            this.box = new AABB(web.x, web.y, web.z, web.x + 1, web.y + 1, web.z + 1);
        }
    }

    /** The strands of {@code carpet} worked out anew: from each face of the blocks round its cell it lies on. */
    static Look look(Level level, VineCarpetBlockEntity carpet) {
        BlockState state = carpet.getBlockState();
        int reach = tremor.config.TremorConfig.CLIENT.vineStrands();
        Look look = new Look(carpet.version(), state, reach);
        BlockPos at = carpet.getBlockPos();
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap asked = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        // The strands lie on the faces the blocks really have (the owner, 2026-12-07: «Можешь сделать чтоб лоза
        // распространялась на ступеньки, полублоки, заборы, двери/люки?»), on a carpet's, a plate's, a slab's top.
        tremor.core.path.PathMap.Cells open = new tremor.core.path.PathMap.Cells() {
            @Override
            public boolean open(int x, int y, int z) {
                return (shape(x, y, z) & tremor.core.path.PathMap.FULL) != tremor.core.path.PathMap.FULL;
            }

            @Override
            public int shape(int x, int y, int z) {
                int s = VineCarpets.shape(level, probe.set(x, y, z));
                asked.put(LairShape.key(x, y, z), s);
                return s;
            }
        };
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        Braids braids = braids(level, carpet, reach);
        look.braided = braids.hash();
        VineTendrils.Strands strands = VineTendrils.grow(open, at.getX(), at.getY(), at.getZ(), sides(state), reach,
                braids.to());
        look.points = strands.points();
        List<VineTendrils.Face> all = new ArrayList<>(strands.faces());
        all.addAll(climbers(level, open, strands.faces()));
        look.asked = asked.keySet().toLongArray();
        look.answers = new int[look.asked.length];
        for (int i = 0; i < look.asked.length; i++) {
            look.answers[i] = asked.get(look.asked[i]);
        }
        for (VineTendrils.Face f : all) {
            BlockState block = level.getBlockState(cell.set(f.x, f.y, f.z));
            boolean thin = thin(block);
            Face face = new Face(f, net.minecraft.client.renderer.LevelRenderer.getLightColor(level, lit(f, thin, cell)));
            face.thin = thin;
            face.moves = moves(block);
            look.moves |= face.moves;
            for (int e = 0; e < 4 && f.raise > 0; e++) {
                int[] axis = e < 2 ? SwallowBlots.AXIS_U[1] : SwallowBlots.AXIS_V[1];
                int sign = e % 2 == 0 ? -1 : 1, ox = sign * axis[0], oz = sign * axis[2];
                int over = shape(level, cell.set(f.x + ox, f.y + 1, f.z + oz));
                boolean floor = (shape(level, cell.set(f.x + ox, f.y, f.z + oz)) >> 1 & 1) != 0;
                int toward = ox > 0 ? 4 : ox < 0 ? 5 : oz > 0 ? 2 : 3;
                // Not over the face of a block standing beside it (its strands are its own).
                face.drop[e] = (over >> toward & 1) != 0 ? 0
                        : f.raise - (floor ? (over >> tremor.core.path.PathMap.LOW & 15) / 16f : 0);
            }
            look.faces.add(face);
            look.far = Math.max(look.far, face.far);
        }
        return look;
    }

    /**
     * The block's shape at {@code at} for the strands ({@code tremor.core.path.PathMap.Cells#shape}): a fence, a wall, a
     * door, a trapdoor air to them, but for the strands that climb onto it ({@link #climbers}). A vine set down is air
     * to them too: the game gives it a carpet's layer on each face it lies on, but nothing of it is there to see, so
     * its strands lie on the floor in its own cell and on the wall behind it, not a carpet's height off them (the
     * owner, 2026-12-08: «можно ли сделать также чтоб текстура рисовалась ровно на полу там где настил»).
     */
    static int shape(Level level, BlockPos at) {
        BlockState state = level.getBlockState(at);
        return state.isAir() || state.getBlock() instanceof tremor.block.VineCarpetBlock ? 0
                : thin(state) ? tremor.core.path.PathMap.THIN : tremor.client.hollow.HollowPaths.shape(state, level, at);
    }

    /** Where a face's light is taken: in the cell before it; on a door's panel or a fence's post, in that block's own cell. */
    private static BlockPos lit(VineTendrils.Face f, boolean thin, BlockPos.MutableBlockPos cell) {
        return thin ? cell.set(f.x, f.y, f.z)
                : cell.set(f.x + WebTexels.DX[f.side], f.y + WebTexels.DY[f.side], f.z + WebTexels.DZ[f.side]);
    }

    /**
     * The strands that climb onto the doors, trapdoors, fences and walls by the carpet's strands ({@link #thin}; to
     * those they are air, so the floor and the walls under and behind them keep theirs: the owner, 2026-12-07, «на полу
     * или стенах где люк/дверь/забор пустые пространства. это плохо выглядит»): where a strand on a face before such a
     * block reaches a door's or a trapdoor's hinge, or a fence's or a wall's post, a few climb on from there over its
     * panel or post ({@link VineTendrils#climb}, {@link #core}), as big as its own pixels, over its edges onto its other
     * sides («плюс на боковых гранях тоже пусто»); anywhere else they pass by it («лоза может заходить только с петель,
     * а вне них она проходить будто там пустое пространство»). Worked out on the panel shut and drawn on it as it
     * stands, so opening and shutting it changes nothing of them.
     */
    private static List<VineTendrils.Face> climbers(Level level, tremor.core.path.PathMap.Cells cells,
                                                    List<VineTendrils.Face> faces) {
        List<VineTendrils.Face> out = new ArrayList<>();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet climbed = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        for (VineTendrils.Face f : faces) {
            int[] fa = SwallowBlots.AXIS_U[f.side], fb = SwallowBlots.AXIS_V[f.side];
            // The block before the face (c 0), those beside the face's own block across its edges (1-4: a trapdoor in
            // the floor beside the floor's face, a door beside the wall's) and those beside the block before it (5-8).
            for (int c = 0; c < 9; c++) {
                int[] by = (c - 1) % 4 < 2 ? fa : fb;
                int across = c == 0 ? 0 : (c - 1) % 2 == 0 ? 1 : -1, front = c == 0 || c > 4 ? 1 : 0;
                int tx = f.x + WebTexels.DX[f.side] * front + across * by[0];
                int ty = f.y + WebTexels.DY[f.side] * front + across * by[1];
                int tz = f.z + WebTexels.DZ[f.side] * front + across * by[2];
                BlockState block = level.getBlockState(cell.set(tx, ty, tz));
                if (!thin(block) || climbed.contains(LairShape.key(tx, ty, tz))) {
                    continue;
                }
                // Where it is climbed onto (block coordinates): a panel's hinge, a post's foot and sides; and the box its
                // strands lie on, the panel shut or the post.
                AABB core = core(block, level, cell), zone;
                int hinge = -1, thinAxis = core.getXsize() < 0.5 ? 0 : core.getYsize() < 0.5 ? 1 : 2;
                if (moves(block)) {
                    net.minecraft.world.phys.shapes.VoxelShape opened = block.setValue(
                            net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN, true).getShape(level, cell);
                    AABB open = opened.isEmpty() ? null : opened.bounds();
                    if (open == null || !core.intersects(open)) {
                        continue;
                    }
                    zone = core.intersect(open);
                    double[] size = {zone.getXsize(), zone.getYsize(), zone.getZsize()};
                    double[] mid = {zone.getCenter().x, zone.getCenter().y, zone.getCenter().z};
                    for (int k = 0; k < 3; k++) {
                        if (k != thinAxis && size[k] < 0.9) {
                            hinge = 2 * k + (mid[k] > 0.5 ? 1 : 0); // the cube's side at the hinge (x: 0, 1; y: 2, 3; z: 4, 5)
                        }
                    }
                    if (hinge < 0) {
                        continue;
                    }
                    zone = zone.inflate(2 / 16.0);
                } else {
                    zone = new AABB(core.minX, 0, core.minZ, core.maxX, core.maxY, core.maxZ).inflate(1.5 / 16);
                }
                int[] o = SwallowBlots.ORIGIN[f.side], a = SwallowBlots.AXIS_U[f.side], b = SwallowBlots.AXIS_V[f.side];
                for (int i = 0; i < f.texels.length; i++) {
                    double fu = (WebTexels.u(f.texels[i]) + 0.5) / 16, fv = (WebTexels.v(f.texels[i]) + 0.5) / 16;
                    double px = f.x + o[0] + a[0] * fu + b[0] * fv - tx, py = f.y + o[1] + a[1] * fu + b[1] * fv - ty;
                    double pz = f.z + o[2] + a[2] * fu + b[2] * fv - tz;
                    if (!zone.contains(px, py, pz)) {
                        continue;
                    }
                    climbed.add(LairShape.key(tx, ty, tz));
                    // On the block's panel or post (block coordinates): the point on its side at the hinge, or on the
                    // post's side nearest it, at its foot; the strand's own place along the rest, within the box.
                    double[] lo = {core.minX, core.minY, core.minZ}, hi = {core.maxX, core.maxY, core.maxZ};
                    double[] box = {lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]}, p = {px, py, pz}, q = new double[3];
                    for (int j = 0; j < 3; j++) {
                        double rim = 0.03 * (hi[j] - lo[j]);
                        q[j] = Math.max(lo[j] + rim, Math.min(hi[j] - rim, p[j]));
                    }
                    long seed = LairShape.key(tx, ty, tz) * 31 + f.side;
                    int mains = 1 + (int) (2 * WebTexels.hash(tx, ty, tz, 501));
                    if (hinge >= 0) {
                        // On both of the panel's sides at once, from its hinge edge on across it.
                        int k = hinge / 2, other = 3 - thinAxis - k;
                        double rim = 0.03 * (hi[k] - lo[k]);
                        q[k] = hinge % 2 == 1 ? hi[k] - rim : lo[k] + rim;
                        for (int face = 0; face < 2; face++) {
                            q[thinAxis] = face == 0 ? lo[thinAxis] : hi[thinAxis];
                            double[] h = new double[3];
                            h[k] = hinge % 2 == 1 ? -1 : 1;
                            double r = WebTexels.hash(tx, ty, tz, 502 + face);
                            h[other] = other == 1 ? 0.3 + 0.9 * r : 0.8 * (r - 0.5); // up a door, either way on a trapdoor
                            int side = thinAxis == 0 ? 4 + face : thinAxis == 1 ? face : 2 + face;
                            out.addAll(VineTendrils.climb(cells, tx, ty, tz, side, tx + q[0], ty + q[1], tz + q[2], h[0],
                                    h[1], h[2], mains, 1.4, f.arc[i] + 0.05f, f.root[i], seed + face, box));
                        }
                    } else {
                        // Up the post from its foot, round it.
                        double cx = (lo[0] + hi[0]) / 2, cz = (lo[2] + hi[2]) / 2;
                        boolean alongX = Math.abs(p[0] - cx) / (hi[0] - lo[0]) >= Math.abs(p[2] - cz) / (hi[2] - lo[2]);
                        int k = alongX ? 0 : 2;
                        boolean far = p[k] > (k == 0 ? cx : cz);
                        q[k] = far ? hi[k] : lo[k];
                        q[1] = lo[1] + 0.03;
                        int side = alongX ? (far ? 5 : 4) : (far ? 3 : 2);
                        out.addAll(VineTendrils.climb(cells, tx, ty, tz, side, tx + q[0], ty + q[1], tz + q[2], 0, 1, 0,
                                mains + 1, 1.5, f.arc[i] + 0.05f, f.root[i], seed, box));
                    }
                    break;
                }
            }
        }
        return out;
    }

    /**
     * The box the strands climbing onto a thin block lie on (block coordinates): a fence's or a wall's post as it
     * stands alone, a door's or a trapdoor's panel shut.
     */
    private static AABB core(BlockState state, Level level, BlockPos pos) {
        BlockState rest = moves(state) ? state.setValue(net.minecraft.world.level.block.state.properties
                .BlockStateProperties.OPEN, false) : state.getBlock().defaultBlockState();
        net.minecraft.world.phys.shapes.VoxelShape shape = rest.getShape(level, pos);
        AABB post = shape.isEmpty() ? new AABB(0, 0, 0, 1, 1, 1) : shape.bounds();
        double most = -1;
        for (AABB box : shape.toAabbs()) {
            if (box.minX <= 0.5 && box.maxX >= 0.5 && box.minZ <= 0.5 && box.maxZ >= 0.5 && box.getYsize() > most) {
                most = box.getYsize();
                post = box;
            }
        }
        return post;
    }

    /**
     * Whether the carpet's strands pass the block as air and climb onto it only at its hinge or its post
     * ({@link #climbers}): a fence, a wall (the owner, 2026-12-07: «распространялась на ... заборы»), a door, a trapdoor.
     */
    static boolean thin(BlockState state) {
        return state.is(net.minecraft.tags.BlockTags.FENCES) || state.is(net.minecraft.tags.BlockTags.WALLS)
                || moves(state);
    }

    /**
     * Whether the strands on the block go with it as it moves: a door's or a trapdoor's panel, laid over both its sides at once and
     * turned with it as it opens and shuts, nothing of them worked out anew (the owner, 2026-12-07: «на дверях и люках
     * получается лоза распространялась сразу с двух сторон и при открытии/закрытии везде была лоза и ничего не
     * пересоздавалось»).
     */
    static boolean moves(BlockState state) {
        // A mod's block in those tags with no open and shut to it (or no shape) is a thin block as a fence is: its
        // panel turned by its open state threw, every frame its strands were drawn in.
        return (state.is(net.minecraft.tags.BlockTags.DOORS) || state.is(net.minecraft.tags.BlockTags.TRAPDOORS))
                && state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN);
    }

    /**
     * Of each state of a door or a trapdoor, how its panel shut is laid onto it as it stands ({@link #moves}): turned
     * a quarter about its hinge when open, else as it is (block coordinates).
     */
    private static final Map<BlockState, Matrix4f> PANELS = new IdentityHashMap<>();

    /** {@link #PANELS} for the block of {@code face} as it is now; null if it is not a door or a trapdoor. */
    private static Matrix4f panel(Face face) {
        Level level = Minecraft.getInstance().level;
        BlockState state = level == null ? null : level.getBlockState(face.pos);
        if (state == null || !moves(state)) {
            return null;
        }
        Matrix4f map = PANELS.get(state);
        if (map == null) {
            AABB post = core(state, level, face.pos);
            map = new Matrix4f();
            net.minecraft.world.phys.shapes.VoxelShape shape = state.getShape(level, face.pos);
            AABB now = shape.isEmpty() ? post : shape.bounds();
            if (!now.equals(post)) {
                // Open: the shut panel turned a quarter about its hinge, the long edge it shares with the open one.
                AABB hinge = post.intersect(now);
                org.joml.Vector3f axis = hinge.getYsize() > 0.9 ? new org.joml.Vector3f(0, 1, 0)
                        : hinge.getXsize() > 0.9 ? new org.joml.Vector3f(1, 0, 0) : new org.joml.Vector3f(0, 0, 1);
                Vec3 c = hinge.getCenter();
                for (int sign = -1; sign <= 1; sign += 2) {
                    Matrix4f turn = new Matrix4f().translate((float) c.x, (float) c.y, (float) c.z)
                            .rotate(sign * Mth.HALF_PI, axis).translate((float) -c.x, (float) -c.y, (float) -c.z);
                    org.joml.Vector3f a = turn.transformPosition((float) post.minX, (float) post.minY,
                            (float) post.minZ, new org.joml.Vector3f());
                    org.joml.Vector3f b = turn.transformPosition((float) post.maxX, (float) post.maxY,
                            (float) post.maxZ, new org.joml.Vector3f());
                    if (Math.abs(Math.min(a.x, b.x) - now.minX) + Math.abs(Math.max(a.x, b.x) - now.maxX)
                            + Math.abs(Math.min(a.z, b.z) - now.minZ) + Math.abs(Math.max(a.z, b.z) - now.maxZ)
                            + Math.abs(Math.min(a.y, b.y) - now.minY) + Math.abs(Math.max(a.y, b.y) - now.maxY) < 0.01) {
                        map = turn;
                        break;
                    }
                }
            }
            PANELS.put(state, map);
        }
        return map;
    }

    @Override
    public void render(VineCarpetBlockEntity carpet, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        Level level = carpet.getLevel();
        if (level == null) {
            return;
        }
        Look look = looked(level, carpet, tremor.config.TremorConfig.CLIENT.vineStrands());
        if (look == null) {
            return; // its turn comes in a frame or two
        }
        double now = level.getGameTime() + partialTick;
        // How far out along its strands it has grown (blocks), in steps of 5 ticks: its faces' rectangles made anew as
        // often.
        long step = (long) Math.floor(now / 5);
        double front = VineFace.front(5 * step - carpet.placedAt(), look.far);
        var atlas = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        TextureAtlasSprite flesh = atlas.getSprite(FLESH);
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = level.getShade(d, true);
        }
        Matrix4f m = pose.last().pose();
        float[] t = fromCamera(carpet.getBlockPos());
        float tx = t[0], ty = t[1], tz = t[2]; // the carpet's block from the camera
        BlockPos at = carpet.getBlockPos();
        float lift = lift(at);
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        // A node's beat it carries: how full the node is, read off its block each frame (an empty one carries nothing).
        VineSignal.Way signal = way(level, carpet);
        int fill = 0;
        if (signal != null) {
            int[] n = LairShape.cell(signal.node());
            BlockState node = level.getBlockState(new BlockPos(n[0], n[1], n[2]));
            fill = node.is(TremorBlocks.NODE.get()) ? node.getValue(tremor.block.NodeBlock.FILL) : 0;
            // Laid, it takes the beat once its strand has grown out to where the beat comes into it (the owner,
            // 2026-12-02: «новый настил я думаю не смертельно если сразу будет с анимацией, типа если это легко
            // исправить - то можешь»): by the growth it keeps anyway, nothing more worked out.
            signal = fill > 0 && front > signal.arc() ? signal : null;
        }
        // Grown whole, nothing of it dying or growing in anew: its strands at rest from the video card (put there a few
        // carpets a frame at most).
        if (!look.whole && settled(look, now) && front > look.far + VineFace.TIP + 0.05) {
            look.whole = true;
        }
        if (look.whole && (look.rest == null || look.builtWith != flesh)) {
            if (buildsIn != frame) {
                buildsIn = frame;
                builds = 0;
            }
            if (builds < BUILDS) {
                builds++;
                build(look, at, lift, flesh, atlas.getSprite(DIM));
            }
        }
        boolean kept = look.whole && look.rest != null && look.builtWith == flesh;
        TextureAtlasSprite[] looks = signal == null ? null
                : new TextureAtlasSprite[]{atlas.getSprite(LIT), atlas.getSprite(DIM), flesh};
        if (kept) {
            boolean last = signal != null && fill >= tremor.core.behavior.TrapRules.STAGES;
            KEPT.add(new Object[]{look, at, last ? smoulder(now, signal, fill) : Float.NaN});
            if (signal == null && !look.moves) {
                return;
            }
        }
        net.minecraft.client.renderer.culling.Frustum frustum = Minecraft.getInstance().levelRenderer.getFrustum();
        for (Face face : look.faces) {
            if (kept && signal == null && !face.moves) {
                continue;
            }
            int s = face.web.side, fx = face.web.x - at.getX(), fy = face.web.y - at.getY(), fz = face.web.z - at.getZ();
            float off = off(face, at, tx, ty, tz, frustum, lift);
            if (Float.isNaN(off)) {
                continue; // facing away, or out of view
            }
            if (face.at != Long.MAX_VALUE && face.at != step) {
                face.bright = rects(face, true, front, now);
                face.dark = rects(face, false, front, now);
                face.at = front > face.far + VineFace.TIP + 0.05 && face.from == null ? Long.MAX_VALUE : step;
            }
            if (face.bright.length + face.dark.length == 0) {
                continue;
            }
            if (!kept || face.moves) {
                plane(pose.last(), fx, fy, fz, s, off, face);
                int bright = colour(s, 1), dark = colour(s, RIM);
                for (int i = 0; i < face.bright.length; i += 4) {
                    quad(out, face.bright, i, face.light, bright, flesh);
                }
                for (int i = 0; i < face.dark.length; i += 4) {
                    quad(out, face.dark, i, face.light, dark, flesh);
                }
                risers(out, pose.last(), face, face.bright, bright, flesh);
                risers(out, pose.last(), face, face.dark, dark, flesh);
            }
            if (signal != null) {
                beat(out, pose.last(), face, fx, fy, fz, signal, fill, now, front, off, kept,
                        kept ? Math.max(2 * off, BAND * LIFT * lift) : 2 * off, looks);
            }
        }
        if (!look.dying.isEmpty()) {
            dying(look.dying, out, pose.last(), at, frustum, now, front, lift, flesh);
        }
        done();
    }

    /**
     * Its faces died away let go, its faces' new runs grown whole done with ({@link VineFace#settled}): whether none of
     * either is left.
     */
    private static boolean settled(Look look, double now) {
        look.dying.removeIf(f -> f.dead(now));
        boolean settled = look.dying.isEmpty();
        for (Face face : look.faces) {
            settled &= face.settled(now);
        }
        return settled;
    }

    /**
     * Each carpet's strands a little higher or lower off the faces than its neighbours', where theirs cross: never the
     * two at one depth, flickering. In lifts of the lair's ({@link #LIFT}).
     */
    private static float lift(BlockPos at) {
        return 1 + 0.3f * Math.floorMod(at.getX() * 3 + at.getY() * 7 + at.getZ() * 5, 4);
    }

    /**
     * How far off {@code face} of the carpet at {@code at} its strands lie (blocks), {@code tx, ty, tz} its block from
     * the camera; NaN: the face looks away or is out of view.
     */
    private static float off(Face face, BlockPos at, float tx, float ty, float tz,
                             net.minecraft.client.renderer.culling.Frustum frustum, float lift) {
        int s = face.web.side;
        float cx = tx + face.web.x - at.getX() + 0.5f + 0.5f * WebTexels.DX[s];
        float cy = ty + face.web.y - at.getY() + 0.5f + 0.5f * WebTexels.DY[s] + face.web.raise;
        float cz = tz + face.web.z - at.getZ() + 0.5f + 0.5f * WebTexels.DZ[s];
        if (!face.thin && cx * WebTexels.DX[s] + cy * WebTexels.DY[s] + cz * WebTexels.DZ[s] > 0.01f
                || frustum != null && !frustum.isVisible(face.box)) {
            return Float.NaN;
        }
        return LIFT * Math.max(1f, (float) Math.sqrt(cx * cx + cy * cy + cz * cz) / LIFT_DISTANCE) * lift;
    }

    /**
     * The dying faces of the carpet at {@code at} ({@link VineFace#dies}), each frame what is left of them: from their tips
     * back, dark where they wither, the whole of them darkening as they go.
     */
    private void dying(List<Face> faces, VertexConsumer out, PoseStack.Pose pose, BlockPos at,
                       net.minecraft.client.renderer.culling.Frustum frustum, double now, double front, float lift,
                       TextureAtlasSprite flesh) {
        float[] t = fromCamera(at);
        for (Face face : faces) {
            float off = off(face, at, t[0], t[1], t[2], frustum, lift);
            if (Float.isNaN(off)) {
                continue;
            }
            int[] bright = rects(face, true, front, now), dark = rects(face, false, front, now);
            if (bright.length + dark.length == 0) {
                continue;
            }
            int s = face.web.side;
            float tone = (float) (1 - 0.5 * Math.min(1, 2 * (now - face.diedAt) / VineFace.DIE));
            plane(pose, face.web.x - at.getX(), face.web.y - at.getY(), face.web.z - at.getZ(), s, off, face);
            for (int i = 0; i < bright.length; i += 4) {
                quad(out, bright, i, face.light, colour(s, tone), flesh);
            }
            for (int i = 0; i < dark.length; i += 4) {
                quad(out, dark, i, face.light, colour(s, RIM * tone), flesh);
            }
            risers(out, pose, face, bright, colour(s, tone), flesh);
            risers(out, pose, face, dark, colour(s, RIM * tone), flesh);
        }
    }

    /**
     * The carpets broken, dying away where they lay ({@link #gone}), drawn as their renderers drew them; let go once
     * died away, or their level left.
     */
    private static void dead(RenderLevelStageEvent event) {
        Level level = Minecraft.getInstance().level;
        if (DEAD.isEmpty() || level == null) {
            return;
        }
        double now = level.getGameTime() + event.getPartialTick();
        DEAD.removeIf(d -> {
            d.look().dying.removeIf(f -> f.dead(now));
            return d.level() != level || d.look().dying.isEmpty();
        });
        if (DEAD.isEmpty()) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        TextureAtlasSprite flesh = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS)
                .getSprite(FLESH);
        for (Direction d : Direction.values()) {
            OWN.shade[d.ordinal()] = level.getShade(d, true);
        }
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        PoseStack pose = new PoseStack();
        Matrix4f turn = event.getPoseStack().last().pose();
        pose.mulPoseMatrix(turn);
        pose.last().normal().mul(new org.joml.Matrix3f(turn));
        for (Dead d : DEAD) {
            pose.pushPose();
            pose.translate(d.at().getX() - cam.x, d.at().getY() - cam.y, d.at().getZ() - cam.z);
            OWN.dying(d.look().dying, out, pose.last(), d.at(), Minecraft.getInstance().levelRenderer.getFrustum(), now,
                    VineFace.front(now - d.placedAt(), d.look().far), lift(d.at()), flesh);
            pose.popPose();
        }
        done();
        buffers.endBatch(RenderType.solid());
    }

    /**
     * The node's beat on one face: the band of each beat as it passes along the strands ({@link VineSignal#band}), as strong as
     * the node is full; at its last stage, its bright texels smouldering in the dim light between the beats.
     */
    private void beat(VertexConsumer out, PoseStack.Pose pose, Face face, int fx, int fy, int fz, VineSignal.Way signal,
                      int fill, double now, double front, float off, boolean kept, float top, TextureAtlasSprite[] looks) {
        if (!signal.equals(face.alongFor)) {
            along(face, signal);
        }
        int period = period(fill);
        double perBlock = 20 / LairVeins.SPEED, phase = Math.floorMod(signal.node() * 31, period);
        boolean last = fill >= tremor.core.behavior.TrapRules.STAGES;
        int side = face.web.side;
        if (last && (!kept || face.moves)) {
            // Between the beats its strands smoulder, breathing slowly: the last stage, read off it anywhere along it.
            int colour = colour(side, smoulder(now, signal, fill));
            plane(pose, fx, fy, fz, side, 1.5f * off, face);
            for (int i = 0; i < face.bright.length; i += 4) {
                quad(out, face.bright, i, LightTexture.FULL_BRIGHT, colour, looks[1]);
            }
        }
        double since = Mth.positiveModulo(now - (signal.way() + face.least) * perBlock - phase, period);
        if (since * LairVeins.SPEED / 20 > TAIL + (face.most - face.least)) {
            return; // no band on it now
        }
        int any = 0; // which looks have texels lit (the rows of those not are naught: rects clears those it reads)
        // A quarter full: a dim flicker in the darker shades; full: all of a lair's beat (how far each look holds).
        if (face.holdsFor != fill) {
            holds(face, fill);
        }
        float[] holds = face.holds;
        byte[] uv = face.uv;
        // Where the bands' heads are along the strands now (blocks), one every this far: only the texels behind a head
        // by less than the band's length looked at, found among them sorted.
        double every = period / perBlock, head = Mth.positiveModulo((now - phase) / perBlock - signal.way(), every);
        for (long k = (long) Math.floor((face.least - head) / every); head + k * every - TAIL <= face.most; k++) {
            double h = head + k * every;
            for (int j = from(face.sorted, (float) (h - TAIL)); j < face.sorted.length && face.sorted[j] <= h; j++) {
                // Three looks, the lit flesh, the dim, the flesh's own, by how bright the band is there; the bounds
                // between them a little ragged by the texel's own number, never straight across the strand.
                double behind = h - face.sorted[j];
                int b = 6 * j;
                if (behind < holds[b + 4] || behind > holds[b + 5] || !kept && !face.shows(face.order[j], front, now)) {
                    continue;
                }
                int look = behind >= holds[b] && behind <= holds[b + 1] ? 0
                        : behind >= holds[b + 2] && behind <= holds[b + 3] ? 1 : 2;
                lit[16 * look + (uv[j] >> 4 & 15)] |= 1 << (uv[j] & 15);
                any |= 1 << look;
            }
        }
        if (any != 0) {
            plane(pose, fx, fy, fz, side, top, face);
        }
        for (int look = 0; look < 3; look++) {
            if ((any & 1 << look) == 0) {
                continue;
            }
            int count = SwallowBlots.rects(lit, 16 * look, rects), colour = colour(side, look < 2 ? 1 : RIM);
            for (int k = 0; k < count; k++) {
                quad(out, rects, 4 * k, LightTexture.FULL_BRIGHT, colour, looks[look]);
            }
        }
    }

    /** The first of {@code sorted} over {@code least}. */
    private static int from(float[] sorted, float least) {
        int lo = 0, hi = sorted.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (sorted[mid] <= least) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    /**
     * Ticks between two beats along the vine from a node {@code fill} full: half as long again as between the node's own
     * (the owner, 2026-12-02: «кстати частоту импульсов наверное можно чуть снизить, то слегка по глазам мерцание если
     * долго будет то неприятно»), still the sooner the fuller: a quarter full 72 ticks, half 48, three quarters 24, full 15.
     */
    static int period(int fill) {
        return tremor.core.behavior.TrapRules.beatTicks(fill) * 3 / 2;
    }

    /** How bright the last stage's smoulder is now: breathing slowly, each node's in its own time. */
    private static float smoulder(double now, VineSignal.Way signal, int fill) {
        int period = tremor.core.behavior.TrapRules.beatTicks(fill);
        return (float) (0.75 + 0.2 * Math.sin(now * 0.12 + Math.floorMod(signal.node() * 31, period)));
    }

    /**
     * The carpet's strands grown whole put on the video card, as {@link #render} lays them on the CPU (from its block,
     * {@link #REST} of its lifts off the faces), and their smoulder ({@link #GLOW} of them off, the dim flesh fully lit).
     */
    private void build(Look look, BlockPos at, float lift, TextureAtlasSprite flesh, TextureAtlasSprite dim) {
        if (building == null) {
            building = new BufferBuilder(1 << 16);
        }
        PoseStack.Pose still = new PoseStack().last();
        BufferBuilder buffer = building;
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
        for (Face face : look.faces) {
            if (face.at != Long.MAX_VALUE) {
                face.bright = rects(face, true, Double.MAX_VALUE, 0);
                face.dark = rects(face, false, Double.MAX_VALUE, 0);
                face.at = Long.MAX_VALUE;
            }
            if (face.moves) {
                continue; // drawn each frame, as its block stands
            }
            int s = face.web.side, fx = face.web.x - at.getX(), fy = face.web.y - at.getY(), fz = face.web.z - at.getZ();
            plane(still, fx, fy, fz, s, REST * LIFT * lift, face);
            int bright = colour(s, 1), dark = colour(s, RIM);
            for (int i = 0; i < face.bright.length; i += 4) {
                quad(buffer, face.bright, i, face.light, bright, flesh);
            }
            for (int i = 0; i < face.dark.length; i += 4) {
                quad(buffer, face.dark, i, face.light, dark, flesh);
            }
            risers(buffer, still, face, face.bright, bright, flesh);
            risers(buffer, still, face, face.dark, dark, flesh);
        }
        done();
        look.rest = upload(buffer.endOrDiscardIfEmpty(), look.rest);
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
        for (Face face : look.faces) {
            if (face.moves) {
                continue;
            }
            int s = face.web.side, fx = face.web.x - at.getX(), fy = face.web.y - at.getY(), fz = face.web.z - at.getZ();
            plane(still, fx, fy, fz, s, GLOW * LIFT * lift, face);
            int bright = colour(s, 1);
            for (int i = 0; i < face.bright.length; i += 4) {
                quad(buffer, face.bright, i, LightTexture.FULL_BRIGHT, bright, dim);
            }
        }
        done();
        look.glow = upload(buffer.endOrDiscardIfEmpty(), look.glow);
        look.builtWith = flesh;
    }

    /** {@code mesh} into {@code into} (made if null), or nothing (closed) if there is none. */
    private static VertexBuffer upload(BufferBuilder.RenderedBuffer mesh, VertexBuffer into) {
        if (mesh == null) {
            if (into != null) {
                into.close();
            }
            return null;
        }
        if (into == null) {
            into = new VertexBuffer(VertexBuffer.Usage.STATIC);
        }
        into.bind();
        into.upload(mesh);
        VertexBuffer.unbind();
        return into;
    }

    /**
     * Game bus: the carpets kept on the video card this frame drawn from there, in the state their strands are drawn in
     * on the CPU, each under the frame's matrix moved to its block; their smoulder by its tone.
     */
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        frame++;
        lookUnseen();
        dead(event);
        if (KEPT.isEmpty()) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        Matrix4f view = event.getPoseStack().last().pose(), m = new Matrix4f();
        RenderType solid = RenderType.solid();
        solid.setupRenderState();
        ShaderInstance shader = RenderSystem.getShader();
        if (shader != null && shader.MODEL_VIEW_MATRIX != null) {
            LairType.setDefaultUniforms(shader, VertexFormat.Mode.QUADS, view, RenderSystem.getProjectionMatrix());
            shader.apply();
            for (Object[] kept : KEPT) {
                Look look = (Look) kept[0];
                BlockPos at = (BlockPos) kept[1];
                float tone = (float) kept[2];
                if (look.rest == null) {
                    continue; // let go since
                }
                m.set(view).translate((float) (at.getX() - cam.x), (float) (at.getY() - cam.y), (float) (at.getZ() - cam.z));
                shader.MODEL_VIEW_MATRIX.set(m);
                shader.MODEL_VIEW_MATRIX.upload();
                look.rest.bind();
                look.rest.draw();
                if (!Float.isNaN(tone) && look.glow != null && shader.COLOR_MODULATOR != null) {
                    shader.COLOR_MODULATOR.set(tone, tone, tone, 1f);
                    shader.COLOR_MODULATOR.upload();
                    look.glow.bind();
                    look.glow.draw();
                    float[] colour = RenderSystem.getShaderColor();
                    shader.COLOR_MODULATOR.set(colour[0], colour[1], colour[2], colour[3]);
                    shader.COLOR_MODULATOR.upload();
                }
            }
            shader.clear();
        }
        VertexBuffer.unbind();
        solid.clearRenderState();
        KEPT.clear();
    }

    /**
     * While a node is in this level, the carpets never drawn (behind the player, past the draw distance, out of sight)
     * have their strands worked out all the same, within the frame's budget: the beat runs on through them to the carpets
     * seen. Only those whose chunks round them are here: strands worked out over a chunk not yet come would fall off its
     * edge.
     */
    private static void lookUnseen() {
        Level level = Minecraft.getInstance().level;
        boolean node = false;
        for (var n : NODES) {
            node |= n.getLevel() == level;
        }
        if (level == null || !node) {
            return;
        }
        // One a frame at most, and only while the budget's window has had none worked out: the carpets seen first.
        if (!budgetLeft() || spent > 0) {
            return;
        }
        int reach = tremor.config.TremorConfig.CLIENT.vineStrands(), r = reach + 2;
        for (VineCarpetBlockEntity c : LAID) {
            BlockPos p = c.getBlockPos();
            if (c.getLevel() == level && level.hasChunksAt(p.getX() - r, p.getZ() - r, p.getX() + r, p.getZ() + r)) {
                looked(level, c, reach);
                if (spent > 0) {
                    return;
                }
            }
        }
    }

    /**
     * How far along past where the beat comes into the carpet's strands each texel of the face lies (blocks): along the
     * strands, back to the source and out again where it is another's.
     */
    private static void along(Face face, VineSignal.Way signal) {
        VineTendrils.Face web = face.web;
        int n = web.texels.length;
        // Sorted by how far along, then by which texel (as a stable sort of them): never less than naught, so the bits
        // of the float sort as it does.
        long[] keys = new long[n];
        for (int i = 0; i < n; i++) {
            float a = (float) signal.to(web.arc[i], web.base[i], web.root[i]) + 0f;
            keys[i] = (long) Float.floatToIntBits(a) << 32 | i;
        }
        java.util.Arrays.sort(keys);
        face.order = new int[n];
        face.sorted = new float[n];
        face.uv = new byte[n];
        for (int j = 0; j < n; j++) {
            int i = (int) keys[j], t = web.texels[i];
            face.order[j] = i;
            face.sorted[j] = Float.intBitsToFloat((int) (keys[j] >>> 32));
            face.uv[j] = (byte) (WebTexels.u(t) | WebTexels.v(t) << 4);
        }
        face.least = n == 0 ? 0 : face.sorted[0];
        face.most = n == 0 ? 0 : face.sorted[n - 1];
        face.alongFor = signal;
        face.holdsFor = -1;
    }

    /**
     * For each texel of the face in its order along, how far behind a band's head its three looks hold (blocks) at a
     * node {@code fill} full: where {@code 3 band(x) strength + its own number's share} is at least the look's least
     * ({@link VineSignal#bright}).
     */
    private static void holds(Face face, int fill) {
        double strength = 0.4 + 0.6 * (fill - 1) / (tremor.core.behavior.TrapRules.STAGES - 1);
        int n = face.order.length;
        float[] holds = new float[6 * n];
        for (int j = 0; j < n; j++) {
            double own = 0.5 * (WebTexels.n(face.web.texels[face.order[j]]) - 0.5);
            for (int k = 0; k < 3; k++) {
                double[] at = VineSignal.bright((LOOKS[k] - own) / (3 * strength), HEAD);
                holds[6 * j + 2 * k] = (float) (TAIL * at[0]);
                holds[6 * j + 2 * k + 1] = (float) (TAIL * at[1]);
            }
        }
        face.holds = holds;
        face.holdsFor = fill;
    }

    /**
     * The face's texels of the bright or the dark shades showing {@code now} ({@link #shows}), grown in as far as
     * {@code front} along their strands, as rectangles; those withering dark.
     */
    private int[] rects(Face face, boolean bright, double front, double now) {
        java.util.Arrays.fill(rows, 0);
        int[] texels = face.web.texels;
        for (int i = 0; i < texels.length; i++) {
            int t = texels[i];
            if ((VeinMesh.bright(t) && !face.withers(i, now)) == bright && face.shows(i, front, now)) {
                rows[WebTexels.v(t)] |= 1 << WebTexels.u(t);
            }
        }
        return java.util.Arrays.copyOf(rects, 4 * SwallowBlots.rects(rows, 0, rects));
    }

    /**
     * The rectangles {@code r} of {@code face} (on a low block's top, {@link #plane} set for it) where they reach its
     * edges, on down its side by {@link Face#drop} (the owner, 2026-12-07: «на ступеньки, полублоки»): no strand breaks
     * off at a slab's or a carpet's edge to go on below. Both ways round, so seen from either side.
     */
    private void risers(VertexConsumer out, PoseStack.Pose pose, Face face, int[] r, int colour,
                        TextureAtlasSprite sprite) {
        if (face.web.raise == 0) {
            return;
        }
        org.joml.Vector3f c = corner, a = axisU, b = axisV;
        for (int e = 0; e < 4; e++) {
            float drop = face.drop[e];
            if (drop < 0.01f) {
                continue;
            }
            int[] axis = e < 2 ? SwallowBlots.AXIS_U[1] : SwallowBlots.AXIS_V[1];
            int sign = e % 2 == 0 ? -1 : 1;
            pose.normal().transform(sign * axis[0], 0, sign * axis[2], side);
            pose.pose().transformDirection(0, -drop, 0, down);
            for (int i = 0; i < r.length; i += 4) {
                if (e == 0 ? r[i] != 0 : e == 1 ? r[i + 2] != 16 : e == 2 ? r[i + 1] != 0 : r[i + 3] != 16) {
                    continue;
                }
                float u0 = (e == 1 ? 16 : e == 0 ? 0 : r[i]) / 16f, u1 = (e == 1 ? 16 : e == 0 ? 0 : r[i + 2]) / 16f;
                float v0 = (e == 3 ? 16 : e == 2 ? 0 : r[i + 1]) / 16f, v1 = (e == 3 ? 16 : e == 2 ? 0 : r[i + 3]) / 16f;
                for (int k = 0; k < 8; k++) {
                    int j = k < 4 ? k : 7 - k; // the second time the other way round
                    float u = j == 1 || j == 2 ? u1 : u0, v = j == 1 || j == 2 ? v1 : v0, dn = j >= 2 ? 1 : 0;
                    put(out, c.x + a.x * u + b.x * v + down.x * dn, c.y + a.y * u + b.y * v + down.y * dn,
                            c.z + a.z * u + b.z * v + down.z * dn, colour, sprite.getU(u * 16), sprite.getV(v * 16),
                            OverlayTexture.NO_OVERLAY, face.light, side.x, side.y, side.z);
                }
            }
        }
    }

    private final org.joml.Vector3f side = new org.joml.Vector3f(), down = new org.joml.Vector3f();

    /**
     * The face of the block at {@code fx, fy, fz} (from the carpet's) looking along {@code side}, {@code off} off it, as
     * {@code pose} sets it: its corner, its two axes and its normal there, for {@link #quad} (once a face, not a vertex).
     */
    private void plane(PoseStack.Pose pose, int fx, int fy, int fz, int side, float off, Face face) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        float nx = WebTexels.DX[side], ny = WebTexels.DY[side], nz = WebTexels.DZ[side];
        Matrix4f m = pose.pose();
        Matrix4f map = face.thin ? panel(face) : null;
        float in = face.web.inset; // on a panel's or a post's own face, within its block
        if (map != null) {
            // On a door's or a trapdoor's panel: laid on it shut, turned with it as it stands.
            map.transformPosition(o[0] - nx * in, o[1] - ny * in, o[2] - nz * in, corner);
            map.transformDirection(a[0], a[1], a[2], axisU);
            map.transformDirection(b[0], b[1], b[2], axisV);
            map.transformDirection(nx, ny, nz, n).normalize();
            corner.add(fx + n.x * off, fy + n.y * off, fz + n.z * off);
            m.transformPosition(corner);
            m.transformDirection(axisU);
            m.transformDirection(axisV);
            pose.normal().transform(n);
            over = off + 0.001f;
            return;
        }
        m.transformPosition(fx + o[0] + nx * (off - in), fy + o[1] + ny * (off - in) + face.web.raise,
                fz + o[2] + nz * (off - in), corner);
        m.transformDirection(a[0], a[1], a[2], axisU);
        m.transformDirection(b[0], b[1], b[2], axisV);
        pose.normal().transform(nx, ny, nz, n);
        normal = bytes(BufferVertexConsumer.normalIntValue(n.x), BufferVertexConsumer.normalIntValue(n.y),
                BufferVertexConsumer.normalIntValue(n.z), 0);
        over = off + 0.001f;
    }

    /** The colour of the flesh's pixels on a face looking along {@code side}, times {@code tone}. */
    private int colour(int side, float tone) {
        int g = Math.min(255, Math.round(255 * shade[side] * tone));
        return 0xFF000000 | g << 16 | g << 8 | g;
    }

    /**
     * The texels {@code r[i]..r[i + 3]} ({u0, v0, u1, v1} on the face's grid as {@link SwallowBlots} lays it) of the
     * face {@link #plane} last set, in the flesh's own pixels there of {@code sprite}, in {@code colour}; as
     * {@link LairVeins} lays a lair's, a rectangle on the face's edge drawn out past it by the lift and a hair.
     */
    private void quad(VertexConsumer out, int[] r, int i, int light, int colour, TextureAtlasSprite sprite) {
        if (out != laidFor) {
            flush();
            laidFor = out;
            // A film's check (DepthFilm.whole): each vertex through the builder's own call, as before.
            laidInto = !tremor.core.depth.DepthFilm.whole && out instanceof BufferBuilder builder && block(builder)
                    ? builder : null;
        }
        org.joml.Vector3f c = corner, a = axisU, b = axisV;
        if (laidInto == null) {
            for (int j = 0; j < 4; j++) {
                int ru = j == 1 || j == 2 ? r[i + 2] : r[i], rv = j >= 2 ? r[i + 3] : r[i + 1];
                float u = ru / 16f, v = rv / 16f;
                float pu = u + (ru == 0 ? -over : ru == 16 ? over : 0), pv = v + (rv == 0 ? -over : rv == 16 ? over : 0);
                put(out, c.x + a.x * pu + b.x * pv, c.y + a.y * pu + b.y * pv, c.z + a.z * pu + b.z * pv, colour,
                        sprite.getU(u * 16), sprite.getV(v * 16), OverlayTexture.NO_OVERLAY, light, n.x, n.y, n.z);
            }
            return;
        }
        // The same bytes the builder's own vertex call writes (the block format: position, colour, uv, light, normal and
        // a byte of padding), laid with plain writes and handed over a carpet at a time: on 1.20.1 each of the builder's
        // own writes is checked against its buffer's bounds, and the beat's bands are some thousands of quads a frame.
        if (laid + 4 * VERTEX > LAYING.capacity()) {
            flush();
        }
        if (colour != this.colour) {
            this.colour = colour;
            rgba = rgba(colour);
        }
        int uv2 = LITTLE ? light : (light & 0xFFFF) << 16 | light >>> 16;
        // Its two u and two v, where its corners lie (out past the face's edge on it) and in the sprite, once a quad.
        int u0 = r[i], v0 = r[i + 1], u1 = r[i + 2], v1 = r[i + 3];
        float pu0 = u0 / 16f + (u0 == 0 ? -over : u0 == 16 ? over : 0);
        float pu1 = u1 / 16f + (u1 == 0 ? -over : u1 == 16 ? over : 0);
        float pv0 = v0 / 16f + (v0 == 0 ? -over : v0 == 16 ? over : 0);
        float pv1 = v1 / 16f + (v1 == 0 ? -over : v1 == 16 ? over : 0);
        float su0 = sprite.getU(u0 / 16f * 16), su1 = sprite.getU(u1 / 16f * 16);
        float sv0 = sprite.getV(v0 / 16f * 16), sv1 = sprite.getV(v1 / 16f * 16);
        long at = LAYING_AT + laid;
        vertex(at, c, a, b, pu0, pv0, su0, sv0, rgba, uv2, normal);
        vertex(at + VERTEX, c, a, b, pu1, pv0, su1, sv0, rgba, uv2, normal);
        vertex(at + 2 * VERTEX, c, a, b, pu1, pv1, su1, sv1, rgba, uv2, normal);
        vertex(at + 3 * VERTEX, c, a, b, pu0, pv1, su0, sv1, rgba, uv2, normal);
        laid += 4 * VERTEX;
    }

    /**
     * One vertex of the block format at {@code at}: at {@code pu, pv} on the face {@link #plane} last set (its corner
     * {@code c}, its axes {@code a, b}), at {@code su, sv} in its sprite.
     */
    private static void vertex(long at, org.joml.Vector3f c, org.joml.Vector3f a, org.joml.Vector3f b, float pu,
                               float pv, float su, float sv, int rgba, int uv2, int normal) {
        MemoryUtil.memPutFloat(at, c.x + a.x * pu + b.x * pv);
        MemoryUtil.memPutFloat(at + 4, c.y + a.y * pu + b.y * pv);
        MemoryUtil.memPutFloat(at + 8, c.z + a.z * pu + b.z * pv);
        MemoryUtil.memPutInt(at + 12, rgba);
        MemoryUtil.memPutFloat(at + 16, su);
        MemoryUtil.memPutFloat(at + 20, sv);
        MemoryUtil.memPutInt(at + 24, uv2);
        MemoryUtil.memPutInt(at + 28, normal);
    }

    /** As far as the client's config has it drawn ({@code effects.vineDistance}). */
    @Override
    public int getViewDistance() {
        return tremor.config.TremorConfig.CLIENT.vineDistance.get();
    }

    /** The box its strands may lie in (1.20.1: the block entity's own render box asks it). */
    public static AABB box(VineCarpetBlockEntity carpet) {
        return new AABB(carpet.getBlockPos()).inflate(1 + Math.max(VineTendrils.BRAID,
                tremor.config.TremorConfig.CLIENT.vineStrands()));
    }

    /** One whole vertex through the bulk call of 1.20.1 (the fast path of a {@code BufferBuilder} in the block format). */
    private static void put(VertexConsumer out, float x, float y, float z, int argb, float u, float v, int overlay,
                            int light, float nx, float ny, float nz) {
        out.vertex(x, y, z, (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f, u, v, overlay, light, nx, ny, nz);
    }

    /** The bytes of {@code argb}'s four channels as {@link #put} has a builder write them: red, green, blue, alpha. */
    private static int rgba(int argb) {
        return bytes((int) ((argb >> 16 & 0xFF) / 255f * 255.0F), (int) ((argb >> 8 & 0xFF) / 255f * 255.0F),
                (int) ((argb & 0xFF) / 255f * 255.0F), (int) ((argb >>> 24) / 255f * 255.0F));
    }

    /** Four bytes as they lie in memory, first to last, read as one int in the machine's order. */
    private static int bytes(int b0, int b1, int b2, int b3) {
        return LITTLE ? (b0 & 0xFF) | (b1 & 0xFF) << 8 | (b2 & 0xFF) << 16 | b3 << 24
                : b0 << 24 | (b1 & 0xFF) << 16 | (b2 & 0xFF) << 8 | (b3 & 0xFF);
    }

    /** {@link #quad}'s vertices laid so far go into their builder at once; it stays the one they go to. */
    private static void flush() {
        if (laid > 0 && laidInto != null) {
            LAYING.position(0).limit(laid);
            laidInto.putBulkData(LAYING);
            LAYING.clear();
        }
        laid = 0;
    }

    /** As {@link #flush}, the builder forgotten: the next quad asks again what it takes (begun anew by then, maybe). */
    private static void done() {
        flush();
        laidFor = null;
        laidInto = null;
    }

    /** Whether {@code builder} is building in the game's own block format (another mod may have it build another). */
    private static boolean block(BufferBuilder builder) {
        try {
            return FORMAT != null && (VertexFormat) FORMAT.invokeExact(builder) == DefaultVertexFormat.BLOCK;
        } catch (Throwable t) {
            return false;
        }
    }

    /** A builder's format, private in 1.20.1 (its name in the dev game, then in the players'); null: unreachable. */
    private static java.lang.invoke.MethodHandle format() {
        for (String name : new String[]{"format", "f_85658_"}) {
            try {
                java.lang.reflect.Field f = BufferBuilder.class.getDeclaredField(name);
                f.setAccessible(true);
                return java.lang.invoke.MethodHandles.lookup().unreflectGetter(f);
            } catch (ReflectiveOperationException | RuntimeException e) {
                // the other name; with neither, each vertex goes through the builder as before
            }
        }
        return null;
    }

    /** Where the block at {@code at} is from the camera (blocks, unturned). */
    private static float[] fromCamera(BlockPos at) {
        net.minecraft.world.phys.Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        return new float[]{(float) (at.getX() - cam.x), (float) (at.getY() - cam.y), (float) (at.getZ() - cam.z)};
    }
}
