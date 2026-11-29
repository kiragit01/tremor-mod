package tremor.wasteland;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

import com.mojang.math.Transformation;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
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
import net.minecraft.world.level.block.Blocks;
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
 * place is made of, a stain of the oil on the shore with one of the things standing half out of it; the oil gives the
 * rest up, one after another, to the player who steps onto it, as it gives up the mobs, and draws back once it is
 * empty. (The owner kept this look once the wreck, swelling, rubble and mixed ones were filmed beside it, 2026-11-28.)
 * The things are never loose items: the store's entries of one item lie together, whole or in a few
 * parts but never piece by piece ({@link #things}), each as an item display (so none merges, splits or despawns), and
 * go into the pack of the player who walks over them by {@link #pick}, which takes each off the belly's store by
 * exactly what the pack took. What is not taken is still the store's when the shore is put away. Everything
 * seen is the game's own display entities and the stain the ending already has; nothing here is drawn by the client.
 */
final class ShoreCaches {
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
    /** A thing comes up out of the oil over RISE ticks, the next EVERY ticks after. */
    private static final int RISE = 26, EVERY = 7;
    /** Stain ids of the caches, clear of the ending's own. */
    private static int nextStain = 1 << 20;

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

    static final class Cache {
        final boolean old;
        final double x, z;
        final long seed;
        final List<Thing> things;
        double y;
        /** 0 shut, 1 opening, 2 open, 3 empty and put away. */
        int state, t;
        /** Its stain, when that started spreading and where its clock is held. */
        int stain = -1;
        long stainStart;
        float hold;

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

    /** A cache with its middle at (x, z): the stain already spread, the telling thing standing in it, the rest under. */
    static Cache lay(ServerLevel level, ServerPlayer player, boolean old, double x, double z, long seed,
                     List<Thing> things) {
        Cache c = new Cache(old, x, z, seed, things);
        c.y = ground(level, x, z);
        for (int i = 0; i < c.things.size(); i++) {
            Thing t = c.things.get(i);
            t.seed = BellyLayout.mix(seed, 100 + i);
            t.state = 3;
            t.shown = null;
        }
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
        return c;
    }

    // ---- the shore's ticks ----

    /** One tick of the caches on the shore: opening, the things coming out and being taken. */
    static void tick(List<Cache> caches, ServerLevel level, ServerPlayer player) {
        for (Cache c : caches) {
            c.t++;
            if (c.state == 0) {
                shut(c, level, player);
            } else if (c.state == 1) {
                opening(c, level);
            }
            // Its things can be taken as each comes to lie.
            if (c.state == 1 || c.state == 2) {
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
        if (!player.isSpectator() && Math.hypot(player.getX() - c.x, player.getZ() - c.z) <= OPEN_REACH) {
            open(c, level, player);
        }
    }

    /** The cache gives up what it holds: the stain wells on from where it was held, the things come up one by one. */
    static void open(Cache c, ServerLevel level, ServerPlayer player) {
        if (c.state != 0) {
            return;
        }
        c.state = 1;
        c.t = 0;
        c.stainStart = level.getGameTime() - Math.round(c.hold * 20);
        c.hold += WELL;
        stain(player, c, -1, 0);
        for (int i = 0; i < c.things.size(); i++) {
            c.things.get(i).at = i == 0 ? 0 : 3 + EVERY * i + (int) (4 * unit(c.seed, 500 + i));
        }
        level.playSound(null, c.x, c.y, c.z, SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.BLOCKS, 0.9F, 0.5F);
        tremor.sound.TrialCues.rises(level, c.x, c.y, c.z); // the things coming up out of the stain
    }

    private static void opening(Cache c, ServerLevel level) {
        boolean done = true;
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
        if (done) {
            c.state = 2;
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
     * Everything of the caches out of the level: the displays and the stains (at once: the screen is black). What was
     * not taken stays the store's.
     */
    static void clear(List<Cache> caches, ServerPlayer player) {
        for (Cache c : caches) {
            for (Thing t : c.things) {
                if (t.shown != null) {
                    t.shown.discard();
                    t.shown = null;
                }
            }
            if (c.stain >= 0 && player != null) {
                stain(player, c, 0, 0);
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
            return lying(t, 0.02f);
        }
        Item item = t.left.getItem();
        boolean tool = item instanceof TieredItem || item instanceof TridentItem || item instanceof MaceItem;
        // A tool's picture runs corner to corner: an eighth of a turn stands it on its handle.
        float roll = (float) Math.toRadians((tool ? 45 : 0) + 24 * (unit(t.seed, 3) - 0.5));
        float lean = (float) Math.toRadians(22 * (unit(t.seed, 4) - 0.5));
        Quaternionf turn = new Quaternionf().rotationY((float) (2 * Math.PI * unit(t.seed, 5))).rotateX(lean)
                .rotateZ(roll);
        return new Transformation(new Vector3f(0, SIZE * (0.5f - SUNK) * (tool ? 1.3f : 1), 0), turn,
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
