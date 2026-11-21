package tremor.wasteland;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import com.mojang.math.Transformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import tremor.block.TremorBlocks;
import tremor.core.shape.BellyLayout;
import tremor.entity.Belly;
import tremor.network.TremorBellyStainPayload;

/**
 * The caches on the shore of the belly's ending ({@link BellyEnding}): what the creature gives back lies in what this
 * place is made of. Three looks to compare beside the rubble caches there were ({@code /tremor belly ending look}):
 * <ul>
 * <li>{@link Look#OIL}: a stain of the oil on the shore with one of the things standing half out of it; the oil gives
 * the rest up, one after another, to the player who steps onto it, as it gives up the mobs, and draws back once it is
 * empty.</li>
 * <li>{@link Look#WRECK}: blocks of the swallowed world sunk to their tops in the pink ground and slowly stirring, the
 * player's own in blocks of the place they were taken from; struck or used, they sink and leave the things lying.</li>
 * <li>{@link Look#SWELL}: the plain itself risen over them in a low ragged swelling of its own layers; struck or
 * used, it settles layer by layer, as the shore settled.</li>
 * <li>{@link Look#RUBBLE}: the block of rubble there was, broken as gravel is.</li>
 * <li>{@link Look#MIXED}: the player's own in the oil, the old ones as wrecks: what it took from the player just now
 * the oil still holds, what it ate long ago has half gone into the plain; so the two are told apart at a glance.</li>
 * </ul>
 * Whatever the look, the things are never loose items: the store's entries of one item lie together, whole or in a few
 * parts but never piece by piece ({@link #things}), each as an item display (so none merges, splits or despawns), and
 * go into the pack of the player who walks over them by {@link #pick}, which takes each off the belly's store by
 * exactly what the pack took. What is not taken is still the store's when the shore is put away. Everything
 * seen is the game's own display entities and the stain the ending already has; nothing here is drawn by the client.
 */
final class ShoreCaches {
    enum Look { OIL, WRECK, SWELL, RUBBLE, MIXED }

    /** The look of the caches laid from now on. */
    static Look look = Look.OIL;

    /** How big a thing lies or stands (blocks across its picture): a texel of it to a texel of the ground. */
    private static final float SIZE = 1;
    /** A thing standing in its cache is sunk this share of its size. */
    private static final float SUNK = 0.36f;
    /** The oil: the player this near its middle is given the things (blocks). */
    private static final double OPEN_REACH = 1.7;
    /**
     * The oil's stain holds at OWN_HOLD or OLD_HOLD seconds of its spreading (about two blocks and one across, ragged;
     * {@code SwallowStain} spreads 0.3 s a block) and wells WELL more as it gives; RECEDE ticks to draw back.
     */
    private static final float OWN_HOLD = 0.62f, OLD_HOLD = 0.4f, WELL = 0.24f;
    private static final int RECEDE = 50;
    /** A thing comes up out of the oil over RISE ticks, the next EVERY ticks after; a standing one lies down over TIP. */
    private static final int RISE = 26, EVERY = 7, TIP = 22;
    /** The wreck's blocks sink over SINK ticks, each starting within SINK_SPREAD of the blow. */
    private static final int SINK = 30, SINK_SPREAD = 16;
    /** A click this near a wreck or a swelling opens it (blocks, across). */
    private static final double CLICK_REACH = 2.2;
    /** Stain ids of the caches, clear of the ending's own. */
    private static int nextStain = 1 << 20;

    /** Blocks of other places the creature has eaten, one set to an old wreck. */
    private static final Block[][] ELSEWHERE = {
            {Blocks.SANDSTONE, Blocks.SAND, Blocks.CUT_SANDSTONE},
            {Blocks.COBBLED_DEEPSLATE, Blocks.DEEPSLATE, Blocks.TUFF},
            {Blocks.OAK_PLANKS, Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE, Blocks.STONE_BRICKS},
            {Blocks.NETHERRACK, Blocks.NETHER_BRICKS, Blocks.BLACKSTONE},
            {Blocks.SNOW_BLOCK, Blocks.PACKED_ICE, Blocks.SPRUCE_PLANKS},
            {Blocks.PODZOL, Blocks.COARSE_DIRT, Blocks.SPRUCE_LOG},
            {Blocks.RED_SAND, Blocks.TERRACOTTA, Blocks.ORANGE_TERRACOTTA},
            {Blocks.END_STONE, Blocks.END_STONE_BRICKS, Blocks.PURPUR_BLOCK},
            {Blocks.MUD_BRICKS, Blocks.PACKED_MUD, Blocks.MANGROVE_PLANKS}};

    /** One stack to give back: the store's entries it holds and how much of each, what is left to take, how shown. */
    static final class Thing {
        /** The store's entries it is made of, and how much of each it still holds ({@link #things}; old loot: none). */
        final List<Belly.KeptItem> kept;
        final int[] share;
        final ItemStack left;
        Display.ItemDisplay shown;
        /** 0 standing in the cache or not yet out, 1 under the ground about to rise, 2 rising or lying down, 3 lying. */
        int state;
        /** The tick of its cache's opening it starts at, then the one it lies from. */
        int at;
        double x, y, z;
        /** Standing, it stands this much higher than it will lie (the block or the swelling under it). */
        float lift;
        long seed;

        Thing(ItemStack left, List<Belly.KeptItem> kept, int[] share) {
            this.kept = kept;
            this.share = share;
            this.left = left;
        }

        Thing(ItemStack loot) {
            this(loot.copy(), List.of(), new int[0]);
        }
    }

    /**
     * The store's entries as the things laid out: all the entries of one item (and the same data) taken together and
     * laid in a few parts ({@link BellyLayout#parts}: never piece by piece), each part knowing how much of which entry
     * it holds ({@link BellyLayout#shares}), so that what is taken of it comes off exactly those.
     */
    static List<Thing> things(List<Belly.KeptItem> entries, long seed) {
        List<Thing> things = new ArrayList<>();
        boolean[] laid = new boolean[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            if (laid[i]) {
                continue;
            }
            ItemStack first = entries.get(i).stack();
            List<Belly.KeptItem> pile = new ArrayList<>();
            for (int j = i; j < entries.size(); j++) {
                if (!laid[j] && ItemStack.isSameItemSameComponents(entries.get(j).stack(), first)) {
                    laid[j] = true;
                    pile.add(entries.get(j));
                }
            }
            int[] counts = pile.stream().mapToInt(k -> k.stack().getCount()).toArray();
            int[] parts = BellyLayout.parts(java.util.Arrays.stream(counts).sum(), first.getMaxStackSize(),
                    BellyLayout.mix(seed, i));
            int[][] shares = BellyLayout.shares(counts, parts);
            for (int p = 0; p < parts.length; p++) {
                things.add(new Thing(first.copyWithCount(parts[p]), pile, shares[p]));
            }
        }
        return things;
    }

    /** A block of a wreck: its display, how far its top stands out of the ground, when it stirs or sinks next. */
    private static final class Part {
        final Display.BlockDisplay shown;
        final BlockState state;
        final float out;
        int next;

        Part(Display.BlockDisplay shown, BlockState state, float out, int next) {
            this.shown = shown;
            this.state = state;
            this.out = out;
            this.next = next;
        }
    }

    static final class Cache {
        final boolean old;
        final double x, z;
        final long seed;
        final List<Thing> things;
        Look look;
        double y;
        /** 0 shut, 1 opening, 2 open, 3 empty and put away. */
        int state, t;
        /** Rubble: its block. */
        BlockPos block;
        /** The oil: its stain, when that started spreading and where its clock is held. */
        int stain = -1;
        long stainStart;
        float hold;
        final List<Part> parts = new ArrayList<>();
        /** A swelling's columns, or the rubble's one: {x, z, eighths as the plain had it, eighths raised to}. */
        final List<int[]> raised = new ArrayList<>();

        Cache(boolean old, double x, double z, long seed, List<Thing> things) {
            this.old = old;
            this.x = x;
            this.z = z;
            this.seed = seed;
            this.things = new ArrayList<>(things);
            // What tells most stands out of the cache: a tool or a weapon before armour, before anything else.
            this.things.sort(Comparator.comparingInt((Thing t) -> -showy(t.left)));
        }

        /** How many of its stacks are still to be taken. */
        int left() {
            return things.size();
        }
    }

    private ShoreCaches() {
    }

    // ---- laying ----

    /**
     * A cache with its middle at (x, z) in the look of the day; {@code block} is where the rubble's block goes (that
     * look alone), {@code ground} the blocks its wreck is made of when it is the player's own.
     */
    static Cache lay(ServerLevel level, ServerPlayer player, boolean old, double x, double z, long seed,
                     List<Thing> things, BlockPos block, List<BlockState> ground) {
        Cache c = new Cache(old, x, z, seed, things);
        c.look = look == Look.MIXED ? old ? Look.WRECK : Look.OIL : look;
        c.block = block;
        c.y = ground(level, x, z);
        for (int i = 0; i < c.things.size(); i++) {
            Thing t = c.things.get(i);
            t.seed = BellyLayout.mix(seed, 100 + i);
            t.state = 3;
            t.shown = null;
            t.lift = 0;
        }
        switch (c.look) {
            case OIL -> layOil(c, level, player);
            case WRECK -> layWreck(c, level, ground);
            case SWELL -> laySwell(c, level);
            case RUBBLE -> layRubble(c, level);
        }
        return c;
    }

    /** The oil: the stain already spread, the telling thing standing in its middle, the rest still under. */
    private static void layOil(Cache c, ServerLevel level, ServerPlayer player) {
        c.stain = nextStain++;
        c.hold = c.old ? OLD_HOLD : OWN_HOLD;
        c.stainStart = level.getGameTime() - 200;
        stain(player, c, -1, 0);
        for (int i = 0; i < c.things.size(); i++) {
            Thing t = c.things.get(i);
            // Round the middle in a ragged spiral, the first in it; drawn in toward the middle off a crack or a pit.
            double r = i == 0 ? 0.1 : 0.6 + 0.42 * Math.sqrt(i), a = i * 2.39996 + 6.28 * unit(c.seed, 1);
            while (r > 0.3 && hole(level, c.x + Math.cos(a) * r, c.z + Math.sin(a) * r)) {
                r -= 0.25;
            }
            put(t, level, c.x + Math.cos(a) * r, c.z + Math.sin(a) * r);
            t.state = 0;
        }
        if (!c.things.isEmpty()) {
            stand(c.things.get(0), level);
        }
    }

    /**
     * A wreck: five to eight blocks of somewhere else sunk in the ground to their tops in a ragged knot, the middle
     * one standing highest, each a hair bigger than a block so its sides win over the ground's; the things lie under
     * them.
     */
    private static void layWreck(Cache c, ServerLevel level, List<BlockState> ground) {
        List<BlockState> palette = new ArrayList<>(c.old ? List.of() : ground);
        if (palette.isEmpty()) {
            for (Block b : ELSEWHERE[(int) (unit(c.seed, 2) * ELSEWHERE.length)]) {
                palette.add(b.defaultBlockState());
            }
        }
        List<int[]> cells = knot(c, level, 5 + (int) (unit(c.seed, 3) * 4));
        for (int i = 0; i < cells.size(); i++) {
            int[] cell = cells.get(i);
            // In texels over the ground: the first stands highest, the rest low and unequal.
            float out = (i == 0 ? 6 + (int) (4 * unit(c.seed, 10 + i)) : 1 + (int) (5 * unit(c.seed, 10 + i))) / 16f;
            BlockState state = palette.get(i == 0 ? 0 : (int) (unit(c.seed, 30 + i) * palette.size()));
            Display.BlockDisplay d = EntityType.BLOCK_DISPLAY.create(level);
            d.moveTo(cell[0], ground(level, cell[0] + 0.5, cell[1] + 0.5), cell[1], 0, 0);
            d.addTag(BellyEnding.SHADE);
            retag(d, tag -> {
                tag.put("block_state", NbtUtils.writeBlockState(state));
                bright(tag);
                pose(tag, sunk(out), 0);
            });
            level.addFreshEntity(d);
            c.parts.add(new Part(d, state, out, 10 + (int) (60 * unit(c.seed, 50 + i))));
        }
        for (int i = 0; i < c.things.size(); i++) {
            Thing t = c.things.get(i);
            int[] cell = cells.get(i % cells.size());
            put(t, level, cell[0] + 0.5 + 0.14 * (unit(t.seed, 1) - 0.5), cell[1] + 0.5 + 0.14 * (unit(t.seed, 2) - 0.5));
            if (i == 0) {
                t.state = 0;
                t.lift = c.parts.get(0).out;
                stand(t, level);
            } else {
                t.shown = show(level, t, lying(t));
            }
        }
    }

    /**
     * A block the lake swallowed, left stranded on its drained bed at (x, z): of somewhere else (one of
     * {@link #ELSEWHERE}'s, or of {@code home}, the ground where the player was taken), sunk in it from a third to
     * two thirds of its height, turned and tipped its own way, so none lies square.
     */
    static Display.BlockDisplay strand(ServerLevel level, double x, double z, long seed, List<BlockState> home) {
        Block[] set = ELSEWHERE[(int) (unit(seed, 1) * ELSEWHERE.length)];
        BlockState state = !home.isEmpty() && unit(seed, 2) < 0.3 ? home.get((int) (unit(seed, 3) * home.size()))
                : set[(int) (unit(seed, 4) * set.length)].defaultBlockState();
        float out = 0.3f + 0.35f * (float) unit(seed, 5);
        Quaternionf turn = new Quaternionf().rotateY((float) (unit(seed, 6) * Math.PI * 2))
                .rotateX((float) Math.toRadians(8 + 26 * unit(seed, 7))).rotateZ((float) Math.toRadians(14 * (unit(seed, 8) - 0.5)));
        // About the block's middle, which stands out - 0.5 over the ground.
        org.joml.Matrix4f m = new org.joml.Matrix4f().translate(0.5f, out - 0.5f, 0.5f).rotate(turn).translate(-0.5f, -0.5f, -0.5f);
        Display.BlockDisplay d = EntityType.BLOCK_DISPLAY.create(level);
        d.moveTo(Math.floor(x), ground(level, x, z), Math.floor(z), 0, 0);
        d.addTag(BellyEnding.SHADE);
        retag(d, tag -> {
            tag.put("block_state", NbtUtils.writeBlockState(state));
            bright(tag);
            Transformation whole = new Transformation(m); // decomposed: the codec reads the parts, not the matrix
            pose(tag, new Transformation(whole.getTranslation(), whole.getLeftRotation(), whole.getScale(),
                    whole.getRightRotation()), 0);
        });
        level.addFreshEntity(d);
        return d;
    }

    /** A block display's place: its top {@code out} over the ground it stands in, a hair bigger than a block. */
    private static Transformation sunk(float out) {
        return new Transformation(new Vector3f(-0.002f, out - 1.004f, -0.002f), null,
                new Vector3f(1.004f, 1.004f, 1.004f), null);
    }

    /**
     * A swelling: the plain's own layers risen in a ragged knot of columns over the things, highest in the middle,
     * the telling thing standing out of its top.
     */
    private static void laySwell(Cache c, ServerLevel level) {
        List<int[]> cells = knot(c, level, 9 + (int) (unit(c.seed, 3) * 5));
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < cells.size(); i++) {
            int[] cell = cells.get(i);
            int before = (int) Math.round(WastelandScene.surfaceEighths(level, cell[0], cell[1]));
            double far = Math.hypot(cell[0] + 0.5 - c.x, cell[1] + 0.5 - c.z);
            int rise = i == 0 ? 4 : Math.max(1, (int) Math.round(3.4 - 1.25 * far + 1.4 * (unit(c.seed, 10 + i) - 0.5)));
            c.raised.add(new int[]{cell[0], cell[1], before, before + rise});
            WastelandScene.column(level, cell[0], cell[1], before + rise, pos);
        }
        // Under the columns that rose enough to cover one lying.
        List<int[]> deep = c.raised.stream().filter(r -> r[3] - r[2] >= 2).toList();
        for (int i = 0; i < c.things.size(); i++) {
            Thing t = c.things.get(i);
            int[] cell = deep.get(i % deep.size());
            t.x = cell[0] + 0.5 + 0.14 * (unit(t.seed, 1) - 0.5);
            t.z = cell[1] + 0.5 + 0.14 * (unit(t.seed, 2) - 0.5);
            t.y = WastelandScene.TOP + cell[2] / 8.0;
            if (i == 0) {
                t.state = 0;
                t.lift = (cell[3] - cell[2]) / 8f;
                stand(t, level);
            } else {
                t.shown = show(level, t, lying(t));
            }
        }
    }

    /** The rubble there was, in its block; it holds nothing itself, its things appear as it goes. */
    private static void layRubble(Cache c, ServerLevel level) {
        int before = (int) Math.round(WastelandScene.surfaceEighths(level, c.block.getX(), c.block.getZ()));
        c.raised.add(new int[]{c.block.getX(), c.block.getZ(), before, before});
        level.setBlock(c.block, TremorBlocks.RUBBLE_CACHE.get().defaultBlockState(), Block.UPDATE_ALL);
        for (Thing t : c.things) {
            t.x = c.block.getX() + 0.5 + 0.5 * (unit(t.seed, 1) - 0.5);
            t.z = c.block.getZ() + 0.5 + 0.5 * (unit(t.seed, 2) - 0.5);
            t.y = WastelandScene.TOP + before / 8.0;
            t.state = 0;
        }
    }

    /**
     * {@code n} columns of dry ground in a ragged knot from the cache's middle out: each next one beside one already
     * taken, by a hash; fewer where the oil is in the way.
     */
    private static List<int[]> knot(Cache c, ServerLevel level, int n) {
        Set<Long> taken = new LinkedHashSet<>();
        taken.add(BlockPos.asLong((int) Math.floor(c.x), 0, (int) Math.floor(c.z)));
        for (int k = 0; taken.size() < n && k < 8 * n; k++) {
            List<Long> have = List.copyOf(taken);
            long from = have.get((int) (unit(c.seed, 200 + 2 * k) * have.size()));
            int side = (int) (unit(c.seed, 201 + 2 * k) * 4);
            int x = BlockPos.getX(from) + (side == 0 ? 1 : side == 1 ? -1 : 0);
            int z = BlockPos.getZ(from) + (side == 2 ? 1 : side == 3 ? -1 : 0);
            double eighths = WastelandScene.surfaceEighths(level, x, z);
            if (!Double.isNaN(eighths) && eighths == Math.rint(eighths)) { // the oil's bed counts six and a half
                taken.add(BlockPos.asLong(x, 0, z));
            }
        }
        List<int[]> cells = new ArrayList<>();
        for (long cell : taken) {
            cells.add(new int[]{BlockPos.getX(cell), BlockPos.getZ(cell)});
        }
        return cells;
    }

    /**
     * The solid whole blocks of the ground where the player was taken, the ones on top first: what a wreck of their
     * own things is made of. Dirt and stone if there are none.
     */
    static List<BlockState> groundAt(ServerLevel home, BlockPos feet) {
        Set<Block> found = new LinkedHashSet<>();
        for (int down = 1; down <= 3 && found.size() < 4; down++) {
            for (BlockPos p : BlockPos.betweenClosed(feet.offset(-2, -down, -2), feet.offset(2, -down, 2))) {
                BlockState s = home.getBlockState(p);
                if (!s.hasBlockEntity() && s.getFluidState().isEmpty() && s.getRenderShape() == RenderShape.MODEL
                        && s.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
                        && Block.isShapeFullBlock(s.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO))) {
                    found.add(s.getBlock());
                }
            }
        }
        if (found.isEmpty()) {
            return List.of(Blocks.DIRT.defaultBlockState(), Blocks.STONE.defaultBlockState());
        }
        return found.stream().limit(4).map(Block::defaultBlockState).toList();
    }

    // ---- the shore's ticks ----

    /** One tick of the caches on the shore: stirring, opening, the things coming out and being taken. */
    static void tick(List<Cache> caches, ServerLevel level, ServerPlayer player) {
        for (Cache c : caches) {
            c.t++;
            if (c.state == 0) {
                shut(c, level, player);
            } else if (c.state == 1) {
                opening(c, level);
            }
            // The oil's things can be taken as each comes to lie; the others' once what covered them is gone.
            if (c.state == 2 || c.state == 1 && c.look == Look.OIL) {
                c.things.removeIf(t -> t.state == 3 && pick(level, player, t));
            }
            if (c.state == 2 && c.things.isEmpty()) {
                c.state = 3;
                if (c.stain >= 0) {
                    stain(player, c, level.getGameTime(), RECEDE);
                    tremor.sound.TrialCues.stain(level, c.x, c.y, c.z, true);
                }
            }
        }
    }

    private static void shut(Cache c, ServerLevel level, ServerPlayer player) {
        switch (c.look) {
            case OIL -> {
                if (!player.isSpectator() && Math.hypot(player.getX() - c.x, player.getZ() - c.z) <= OPEN_REACH) {
                    open(c, level, player);
                }
            }
            case WRECK -> {
                // Each block stirs by a texel or so on its own slow clock, never two together.
                for (int i = 0; i < c.parts.size(); i++) {
                    Part p = c.parts.get(i);
                    if (c.t >= p.next) {
                        int span = 40 + (int) (50 * unit(c.seed, 300 + i + 31L * c.t));
                        float out = p.out + (float) (unit(c.seed, 400 + i + 31L * c.t) - 0.5) * 3 / 16f;
                        retag(p.shown, tag -> pose(tag, sunk(out), span));
                        p.next = c.t + span;
                    }
                }
            }
            case RUBBLE -> {
                if (!level.getBlockState(c.block).is(TremorBlocks.RUBBLE_CACHE.get())) {
                    open(c, level, player);
                }
            }
            default -> {
            }
        }
    }

    /** A click on a block: the wreck or the swelling near it opens. True if one did. */
    static boolean click(List<Cache> caches, ServerLevel level, ServerPlayer player, BlockPos pos) {
        for (Cache c : caches) {
            if (c.state == 0 && (c.look == Look.WRECK || c.look == Look.SWELL)
                    && Math.hypot(pos.getX() + 0.5 - c.x, pos.getZ() + 0.5 - c.z) <= CLICK_REACH) {
                open(c, level, player);
                return true;
            }
        }
        return false;
    }

    /** The cache gives up what it holds, in its look's own way. */
    static void open(Cache c, ServerLevel level, ServerPlayer player) {
        if (c.state != 0) {
            return;
        }
        c.state = 1;
        c.t = 0;
        switch (c.look) {
            case OIL -> {
                // The stain wells on from where it was held; the things come up one after another.
                c.stainStart = level.getGameTime() - Math.round(c.hold * 20);
                c.hold += WELL;
                stain(player, c, -1, 0);
                for (int i = 0; i < c.things.size(); i++) {
                    c.things.get(i).at = i == 0 ? 0 : 3 + EVERY * i + (int) (4 * unit(c.seed, 500 + i));
                }
                level.playSound(null, c.x, c.y, c.z, SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.BLOCKS, 0.9F, 0.5F);
                tremor.sound.TrialCues.rises(level, c.x, c.y, c.z); // the things coming up out of the stain
            }
            case WRECK -> {
                for (int i = 0; i < c.parts.size(); i++) {
                    c.parts.get(i).next = 1 + (int) (SINK_SPREAD * unit(c.seed, 600 + i));
                }
                level.playSound(null, c.x, c.y, c.z, SoundEvents.ROOTED_DIRT_BREAK, SoundSource.BLOCKS, 0.9F, 0.5F);
            }
            case SWELL ->
                level.playSound(null, c.x, c.y, c.z, SoundEvents.WOOL_BREAK, SoundSource.BLOCKS, 0.9F, 0.5F);
            case RUBBLE -> {
                for (Thing t : c.things) {
                    t.shown = show(level, t, lying(t));
                    t.state = 3;
                }
            }
        }
    }

    private static void opening(Cache c, ServerLevel level) {
        boolean done = true;
        switch (c.look) {
            case OIL -> {
                for (Thing t : c.things) {
                    int k = c.t - t.at;
                    if (t.state == 0 && k >= 0) {
                        if (t.shown == null) {
                            t.shown = show(level, t, under(t));
                        }
                        t.state = 1;
                    } else if (t.state == 1 && k >= 3) {
                        // The client has it by now: up from under the ground, or down from standing, to lie.
                        retag(t.shown, tag -> pose(tag, lying(t), RISE));
                        t.state = 2;
                        level.playSound(null, t.x, t.y, t.z, SoundEvents.MUD_BREAK, SoundSource.BLOCKS, 0.5F,
                                0.5F + 0.3F * (float) unit(t.seed, 9));
                    } else if (t.state == 2) {
                        if (k % 2 == 0) {
                            OilPatch.specks(level, t.x, t.y + 0.25, t.z, 1, 0.2, 0.08);
                        }
                        if (k >= 3 + RISE) {
                            t.state = 3;
                        }
                    }
                    done &= t.state == 3;
                }
            }
            case WRECK -> {
                for (Part p : c.parts) {
                    if (c.t == p.next) {
                        retag(p.shown, tag -> pose(tag, sunk(-0.07f), SINK));
                        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, p.state), p.shown.getX() + 0.5,
                                p.shown.getY() + 0.1, p.shown.getZ() + 0.5, 6, 0.3, 0.05, 0.3, 0);
                    }
                    done &= c.t > p.next + SINK;
                }
                tip(c, 4);
                if (done) {
                    c.parts.forEach(p -> p.shown.discard());
                    c.parts.clear();
                }
            }
            case SWELL -> {
                // A layer off the highest column every other tick, ragged, as the shore settled.
                if (c.t % 2 == 0) {
                    int[] top = null;
                    for (int[] r : c.raised) {
                        if (r[3] > r[2] && (top == null || r[3] - r[2] > top[3] - top[2]
                                || r[3] - r[2] == top[3] - top[2] && unit(c.seed, 700 + r[0] * 31L + r[1] + c.t) < 0.5)) {
                            top = r;
                        }
                    }
                    if (top != null) {
                        top[3]--;
                        WastelandScene.column(level, top[0], top[1], top[3], new BlockPos.MutableBlockPos());
                    }
                }
                tip(c, 4);
                for (int[] r : c.raised) {
                    done &= r[3] <= r[2];
                }
            }
            default -> {
            }
        }
        done &= c.things.isEmpty() || c.things.get(0).state == 3 || c.look == Look.RUBBLE;
        if (done) {
            c.state = 2;
        }
    }

    /** The thing standing out of a wreck or a swelling lies down as its cover goes, from tick {@code from}. */
    private static void tip(Cache c, int from) {
        if (c.things.isEmpty()) {
            return;
        }
        Thing t = c.things.get(0);
        if (t.state == 0 && c.t >= from) {
            retag(t.shown, tag -> pose(tag, lying(t), TIP));
            t.state = 2;
            t.at = c.t + TIP;
        } else if (t.state == 2 && c.t >= t.at) {
            t.state = 3;
        }
    }

    /**
     * The player walks over a thing lying: as much of it as the pack has room for goes into the pack, and off the
     * store by the same count, in this one tick; nothing else ever moves it. True if all of it went.
     */
    private static boolean pick(ServerLevel level, ServerPlayer player, Thing t) {
        if (player.isSpectator() || !player.isAlive()
                || !player.getBoundingBox().inflate(1, 0.5, 1).contains(t.x, t.y + 0.1, t.z)) {
            return false;
        }
        var pack = player.getInventory();
        // In creative a pack with no room would swallow the stack and keep none of it.
        if (player.hasInfiniteMaterials() && pack.getFreeSlot() < 0 && pack.getSlotWithRemainingSpace(t.left) < 0) {
            return false;
        }
        Item item = t.left.getItem();
        int before = t.left.getCount();
        // Counted by what left the stack, not by what add() answers: it answers false when only part went in.
        pack.add(t.left);
        int took = before - t.left.getCount();
        if (took == 0) {
            return false;
        }
        for (int i = 0, rest = took; rest > 0 && i < t.kept.size(); i++) {
            int d = Math.min(rest, t.share[i]);
            if (d > 0) {
                Belly.took(level.getServer(), t.kept.get(i), d);
                t.share[i] -= d;
                rest -= d;
            }
        }
        player.awardStat(Stats.ITEM_PICKED_UP.get(item), took);
        if (!t.left.isEmpty()) {
            // Part of it: the rest lies on. The sound alone (the fly-in would take the whole display away).
            level.playSound(null, t.x, t.y, t.z, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.2F, 2.0F);
            return false;
        }
        // As a picked-up item does: it flies into the player with the game's own sound.
        level.getChunkSource().broadcast(t.shown, new ClientboundTakeItemEntityPacket(t.shown.getId(), player.getId(),
                took));
        t.shown.discard();
        return true;
    }

    // ---- putting away ----

    /**
     * Everything of the caches out of the level: the displays, the stains (at once: the screen is black, or the look
     * is being changed), the plain as it was. What was not taken stays the store's.
     */
    static void clear(List<Cache> caches, ServerLevel level, ServerPlayer player) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (Cache c : caches) {
            for (Thing t : c.things) {
                if (t.shown != null) {
                    t.shown.discard();
                    t.shown = null;
                }
            }
            c.parts.forEach(p -> p.shown.discard());
            c.parts.clear();
            if (c.stain >= 0 && player != null) {
                stain(player, c, 0, 0);
            }
            // A swelling's columns as the plain had them; the rubble's too, block and all.
            for (int[] r : c.raised) {
                WastelandScene.column(level, r[0], r[1], r[2], pos);
            }
        }
        caches.clear();
    }

    // ---- how a thing is shown ----

    /** Where a thing lies: on the ground at (x, z). */
    private static void put(Thing t, ServerLevel level, double x, double z) {
        t.x = x;
        t.z = z;
        t.y = ground(level, x, z);
    }

    /** The thing standing half sunk where it will lie, leaning its own way. */
    private static void stand(Thing t, ServerLevel level) {
        t.shown = show(level, t, standing(t));
    }

    private static Display.ItemDisplay show(ServerLevel level, Thing t, Transformation pose) {
        Display.ItemDisplay d = EntityType.ITEM_DISPLAY.create(level);
        d.moveTo(t.x, t.y, t.z, 0, 0);
        d.addTag(BellyEnding.SHADE);
        retag(d, tag -> {
            tag.put("item", t.left.save(level.registryAccess()));
            tag.putString("item_display", "fixed");
            bright(tag);
            pose(tag, pose, 0);
        });
        level.addFreshEntity(d);
        return d;
    }

    /** Whether the stack is drawn as a small block, not as a flat picture. */
    private static boolean cube(ItemStack stack) {
        return stack.getItem() instanceof BlockItem b && b.getBlock().defaultBlockState().isSolidRender(
                EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    /** Standing: upright, sunk by {@link #SUNK}, a tool turned head up, everything leaning by its own hash. */
    private static Transformation standing(Thing t) {
        if (cube(t.left)) {
            return lying(t, t.lift + 0.02f);
        }
        Item item = t.left.getItem();
        boolean tool = item instanceof TieredItem || item instanceof TridentItem || item instanceof MaceItem;
        // A tool's picture runs corner to corner: an eighth of a turn stands it on its handle.
        float roll = (float) Math.toRadians((tool ? 45 : 0) + 24 * (unit(t.seed, 3) - 0.5));
        float lean = (float) Math.toRadians(22 * (unit(t.seed, 4) - 0.5));
        Quaternionf turn = new Quaternionf().rotationY((float) (2 * Math.PI * unit(t.seed, 5))).rotateX(lean)
                .rotateZ(roll);
        return new Transformation(new Vector3f(0, t.lift + SIZE * (0.5f - SUNK) * (tool ? 1.3f : 1), 0), turn,
                new Vector3f(SIZE, SIZE, SIZE), null);
    }

    /** Lying: nearly flat, one edge a little in the ground, turned its own way. */
    private static Transformation lying(Thing t) {
        return lying(t, 0);
    }

    private static Transformation lying(Thing t, float up) {
        float yaw = (float) (2 * Math.PI * unit(t.seed, 6));
        if (cube(t.left)) {
            // A small block (half the size of a flat thing's picture), a little sunk and askew.
            Quaternionf turn = new Quaternionf().rotationY(yaw).rotateX((float) Math.toRadians(16 * (unit(t.seed, 7) - 0.5)));
            return new Transformation(new Vector3f(0, up + SIZE * 0.25f - 0.05f, 0), turn, new Vector3f(SIZE, SIZE, SIZE),
                    null);
        }
        float tilt = (float) Math.toRadians(6 + 12 * unit(t.seed, 7));
        Quaternionf turn = new Quaternionf().rotationY(yaw).rotateX((float) (-Math.PI / 2) + tilt);
        return new Transformation(new Vector3f(0, up + 0.03f + SIZE * 0.25f * (float) Math.sin(tilt), 0), turn,
                new Vector3f(SIZE, SIZE, SIZE), null);
    }

    /** As it will lie, but under the ground, out of sight: where it rises from. */
    private static Transformation under(Thing t) {
        return lying(t, -0.5f);
    }

    /** Writes a display's place into its data, to be reached over {@code ticks} from where it is drawn now. */
    private static void pose(CompoundTag tag, Transformation pose, int ticks) {
        tag.put("transformation", Transformation.EXTENDED_CODEC.encodeStart(NbtOps.INSTANCE, pose).getOrThrow());
        tag.putInt("interpolation_duration", ticks);
        tag.putInt("start_interpolation", 0);
    }

    /**
     * Full daylight whatever block the display's own point is in: half of each is in the ground, where the light is
     * none.
     */
    private static void bright(CompoundTag tag) {
        CompoundTag light = new CompoundTag();
        light.putInt("sky", 15);
        light.putInt("block", 0);
        tag.put("brightness", light);
    }

    /**
     * Changes a display through its saved data, as {@code /data merge} does: its setters are private, and only this
     * way does a new place start being reached smoothly ({@code start_interpolation} is sent even when unchanged).
     */
    private static void retag(Display display, Consumer<CompoundTag> change) {
        CompoundTag tag = display.saveWithoutId(new CompoundTag());
        change.accept(tag);
        display.load(tag);
    }

    private static void stain(ServerPlayer player, Cache c, long recede, int recedeTicks) {
        PacketDistributor.sendToPlayer(player, new TremorBellyStainPayload(c.stain, c.x, c.y, c.z, c.stainStart, recede,
                recedeTicks, c.hold));
    }

    /**
     * Where one stands at (x, z) of the wasteland (the oil's bed counts as its top); in a crack, a fissure or a pit on
     * its floor, under any oil running in it: never over it.
     */
    static double ground(ServerLevel level, double x, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        double eighths = WastelandScene.surfaceEighths(level, bx, bz);
        if (!Double.isNaN(eighths)) {
            return WastelandScene.TOP + eighths / 8.0;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(bx, WastelandScene.TOP + 4, bz);
        for (; pos.getY() > level.getMinBuildHeight(); pos.move(0, -1, 0)) {
            BlockState state = level.getBlockState(pos);
            if (state.is(TremorBlocks.OIL_BED.get())) { // it holds a source of the oil: ground all the same
                return pos.getY() + 13 / 16.0;
            }
            if (!state.isAir() && !state.is(Blocks.LIGHT) && state.getFluidState().isEmpty()) {
                return pos.getY() + (state.getBlock() instanceof tremor.block.WastelandLayerBlock
                        ? state.getValue(tremor.block.WastelandLayerBlock.LAYERS) / 8.0 : 1);
            }
        }
        return level.getMinBuildHeight();
    }

    /** Whether nothing lies to stand on at (x, z) as the shore's ground: a crack, a fissure, a pit, oil running. */
    private static boolean hole(ServerLevel level, double x, double z) {
        return Double.isNaN(WastelandScene.surfaceEighths(level, (int) Math.floor(x), (int) Math.floor(z)));
    }

    /** What stands out of a cache first: a tool or a weapon, then armour, then anything that does not stack. */
    private static int showy(ItemStack stack) {
        Item item = stack.getItem();
        int kind = item instanceof TieredItem || item instanceof TridentItem || item instanceof MaceItem ? 3
                : item instanceof ArmorItem || item instanceof ProjectileWeaponItem || item instanceof ShieldItem ? 2
                : stack.getMaxStackSize() == 1 ? 1 : 0;
        return kind * 8 + stack.getRarity().ordinal() * 2 + (stack.isEnchanted() ? 1 : 0);
    }

    /** A number 0..1 of a seed and an index, unrelated to its neighbours'. */
    private static double unit(long seed, long index) {
        return (BellyLayout.mix(seed, index) >>> 11) * 0x1.0p-53;
    }
}
