package tremor.wasteland;

import net.minecraftforge.event.TickEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import com.mojang.math.Transformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.depth.Depth;
import tremor.depth.TrialRules;
import tremor.entity.Belly;
import tremor.entity.Devour;
import tremor.fluid.TremorFluids;

/**
 * What the trial's places swallow (the owner, 2026-11-17; the mod's rule: what the player gives the creature is
 * swallowed whole into the belly). A thing let go in the wasteland or the Depth, thrown or dropped, sinks where it
 * comes to rest, into the ground, the oil or the dark water, and is kept in the belly's store as its player's, as what
 * a lair's oil swallows is kept: it comes back only through the trial's ending ({@link BellyEnding}). What nobody
 * dropped (a block broken there) is only eaten, as a lair's oil eats a plain block, so it never pushes older loot out of
 * the store. The trial's own things (its lamps, which float where let go, and the rope) are the trial's
 * ({@link TrialRules#own}). And an ender pearl landing in the wasteland anywhere but in the oil is eaten by a small
 * ragged hill of its ground rising under it: no teleport, the pearl gone; one landing in the oil works as usual.
 * <p>
 * The sinking and the hill are displays moved smoothly by the clients (as a lair draws the blocks it swallows), each
 * saved mid-way never coming back ({@link Devour#TAG}). Server thread only.
 */
public final class Swallowing {
    /** A thing lies this many ticks after it was let go, and has come to rest or touched a fluid, before it sinks. */
    static final int REST_TICKS = 20;
    /** In the ground or the oil it sinks this deep (blocks) over SINK ticks; in the Depth's water DEEP over DEEP_TICKS. */
    static final float SINK = 0.8f, DEEP = 6;
    static final int SINK_TICKS = 24, DEEP_TICKS = 60;
    /** The pearl's hill: its blocks rise over RISE ticks, the pearl goes into the middle one, they sink over FALL. */
    static final int RISE = 6, EAT = 5, HOLD = 6, FALL = 18;

    /** Things let go in the trial's places, until they come to rest. */
    private static final List<ItemEntity> LOOSE = new ArrayList<>();

    /** A display and what it does next: at each game time a pose, reached over so many ticks; gone at {@code goneAt}. */
    private record Move(long at, Transformation pose, int ticks) {
    }

    private static final class Shown {
        final Display display;
        final ArrayDeque<Move> moves = new ArrayDeque<>();
        long goneAt;

        Shown(Display display) {
            this.display = display;
        }
    }

    private static final List<Shown> SHOWN = new ArrayList<>();

    private Swallowing() {
    }

    /** A thing let go in the trial's places is watched until it comes to rest (after the trial's own joins, low priority). */
    public static void onEntityJoin(EntityJoinLevelEvent join) {
        if (!join.getLevel().isClientSide() && join.getEntity() instanceof ItemEntity item && TrialRules.in(join.getLevel())
                && !TrialRules.own(item.getItem())) {
            LOOSE.add(item);
        }
    }

    /** An ender pearl landing in the wasteland off the oil: no teleport, and a small hill eats it. */
    public static void onPearlLand(EntityTeleportEvent.EnderPearl landing) {
        var pearl = landing.getPearlEntity();
        if (!(pearl.level() instanceof ServerLevel level) || !Wasteland.is(level) || inOil(level, pearl.getX(),
                pearl.getY(), pearl.getZ())) {
            return;
        }
        landing.setCanceled(true);
        hill(level, pearl.getX(), pearl.getY(), pearl.getZ());
        Tremor.LOGGER.info("wasteland: a pearl eaten at {} {} {}", (int) Math.floor(pearl.getX()),
                (int) Math.floor(pearl.getY()), (int) Math.floor(pearl.getZ()));
    }

    /** In the oil: its bed or its fluid where the pearl came down, or anywhere in the lake's outline (its way out too). */
    private static boolean inOil(ServerLevel level, double x, double y, double z) {
        for (BlockPos pos : new BlockPos[]{BlockPos.containing(x, y, z), BlockPos.containing(x, y - 0.5, z)}) {
            BlockState state = level.getBlockState(pos);
            if (state.is(TremorBlocks.OIL_BED.get()) || state.getFluidState().is(TremorFluids.OIL_TAG)) {
                return true;
            }
        }
        return Wasteland.inLake(x, z);
    }

    public static void onServerTick(TickEvent.ServerTickEvent tick) {
        if (tick.phase != TickEvent.Phase.END) {
            return;
        }
        LOOSE.removeIf(item -> {
            if (item.isRemoved() || !TrialRules.in(item.level())) {
                return true;
            }
            boolean deep = Depth.is(item.level());
            // In the Depth's water a thing floats up: it sinks once its throw has slowed. Elsewhere once it lies still
            // or touches the oil.
            if (item.tickCount < REST_TICKS || !deep && !item.onGround() && !item.isInFluidType() && item.tickCount < 200) {
                return false;
            }
            swallow((ServerLevel) item.level(), item, deep, false);
            return true;
        });
        SHOWN.removeIf(s -> {
            if (s.display.isRemoved()) {
                return true;
            }
            long now = s.display.level().getGameTime();
            while (!s.moves.isEmpty() && s.moves.peek().at() <= now) {
                Move m = s.moves.poll();
                retag(s.display, tag -> pose(tag, m.pose(), m.ticks()));
            }
            if (now >= s.goneAt) {
                s.display.discard();
                return true;
            }
            return false;
        });
    }

    public static void onServerStopped(ServerStoppedEvent stopped) {
        LOOSE.clear();
        SHOWN.clear();
    }

    /**
     * A thing comes to rest: kept in the belly as its player's if a player let it go, and a display of it sinks where
     * it lay, the thing itself gone at once.
     */
    private static void swallow(ServerLevel level, ItemEntity item, boolean deep, boolean whole) {
        ItemStack stack = item.getItem().copy();
        CompoundTag data = item.getPersistentData();
        boolean kept = whole || data.hasUUID(Devour.DROPPED_BY);
        if (kept) {
            Belly.keep(level, stack, data.hasUUID(Devour.DROPPED_BY) ? data.getUUID(Devour.DROPPED_BY) : null);
        }
        item.discard();
        // Turned to the eye as a thing lying is mostly seen (its own spin is the client's, not to be matched), so the
        // change from the thing to its display is not a turn.
        float tilt = (level.random.nextFloat() - 0.5f) * 0.6f;
        Shown s = show(level, EntityType.ITEM_DISPLAY, item.getX(), item.getY() + 0.2, item.getZ(), tag -> {
            tag.put("item", stack.save(new CompoundTag()));
            tag.putString("item_display", "ground");
            tag.putString("billboard", "vertical");
        }, pose(0, 0, new Quaternionf(), 1));
        long now = level.getGameTime();
        Quaternionf askew = new Quaternionf().rotationZ(tilt);
        if (deep) {
            // Down into the dark water, leaning more and growing small as it goes.
            s.moves.add(new Move(now + 1, pose(0, -DEEP * 0.6f, askew, 0.8f), DEEP_TICKS * 3 / 5));
            s.moves.add(new Move(now + 1 + DEEP_TICKS * 3 / 5, pose(0, -DEEP, askew.rotateZ(tilt * 2), 0.2f),
                    DEEP_TICKS * 2 / 5));
            s.goneAt = now + 2 + DEEP_TICKS;
        } else {
            // Into the ground or the oil, a little askew, as a thing goes under.
            s.moves.add(new Move(now + 1, pose(0, -SINK, askew, 1), SINK_TICKS));
            s.goneAt = now + 2 + SINK_TICKS;
            BlockState under = level.getBlockState(BlockPos.containing(item.getX(), item.getY() - 0.2, item.getZ()));
            if (!item.isInFluidType() && !under.isAir() && under.getFluidState().isEmpty()) {
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, under), item.getX(), item.getY() + 0.1,
                        item.getZ(), 6, 0.15, 0.05, 0.15, 0.02);
            } else {
                level.sendParticles(ParticleTypes.SQUID_INK, item.getX(), item.getY() + 0.2, item.getZ(), 3, 0.15, 0.05,
                        0.15, 0.02);
            }
            tremor.sound.TrialCues.swallows(level, item.getX(), item.getY(), item.getZ());
        }
        Tremor.LOGGER.info("trial: {} {} sinks at {} {} {}{}", stack.getCount(), stack.getHoverName().getString(),
                (int) Math.floor(item.getX()), (int) Math.floor(item.getY()), (int) Math.floor(item.getZ()),
                kept ? ", into the belly" : ", eaten");
    }

    /**
     * A thing come to rest in a lair's oil ({@code tremor.lair.Lairs}): it sinks as in the trial's oil and is kept in
     * the belly whole, as its thrower's where known, nobody's else.
     */
    public static void intoLair(ServerLevel level, ItemEntity item) {
        swallow(level, item, false, true);
    }

    /**
     * The pearl's hill: a ragged knot of four to six blocks of the plain's ground, rising out of it round where the
     * pearl came down, the middle one highest, the pearl lifted on it and drawn into it; then the knot sinks back.
     */
    private static void hill(ServerLevel level, double px, double py, double pz) {
        var random = level.random;
        long now = level.getGameTime();
        int cx = (int) Math.floor(px), cz = (int) Math.floor(pz);
        List<int[]> cells = new ArrayList<>(List.of(new int[]{cx, cz}));
        List<int[]> round = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx != 0 || dz != 0) {
                    round.add(new int[]{cx + dx, cz + dz});
                }
            }
        }
        java.util.Collections.shuffle(round, new java.util.Random(random.nextLong()));
        cells.addAll(round.subList(0, 3 + random.nextInt(3)));
        double middleTop = 0;
        for (int i = 0; i < cells.size(); i++) {
            int x = cells.get(i)[0], z = cells.get(i)[1];
            double ground = ShoreCaches.ground(level, x + 0.5, z + 0.5);
            float high = i == 0 ? 0.75f + 0.3f * random.nextFloat() : 0.2f + 0.45f * random.nextFloat();
            float tilt = (random.nextFloat() - 0.5f) * 0.12f;
            BlockState state = WastelandScene.groundAt(x, z);
            int wait = random.nextInt(3), fall = FALL + random.nextInt(8);
            // Placed in the air over its column, drawn a block lower: under the ground's top at first, out of sight.
            Shown s = show(level, EntityType.BLOCK_DISPLAY, x, ground, z,
                    tag -> tag.put("block_state", NbtUtils.writeBlockState(state)), block(-1.05f, 0));
            s.moves.add(new Move(now + 1 + wait, block(high - 1, tilt), RISE));
            s.moves.add(new Move(now + 1 + RISE + EAT + HOLD + wait, block(-1.05f, -tilt), fall));
            s.goneAt = now + 3 + RISE + EAT + HOLD + wait + fall;
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), x + 0.5, ground + 0.1, z + 0.5, 6,
                    0.3, 0.05, 0.3, 0.05);
            if (i == 0) {
                middleTop = ground + high;
            }
        }
        // The pearl as it lay, facing the eye as a thrown one is drawn: lifted on the middle block, then drawn into it.
        float up = (float) (middleTop - py);
        Shown pearl = show(level, EntityType.ITEM_DISPLAY, px, py, pz, tag -> {
            tag.put("item", new ItemStack(net.minecraft.world.item.Items.ENDER_PEARL).save(new CompoundTag()));
            tag.putString("item_display", "ground");
            tag.putString("billboard", "center");
        }, pose(0, 0, new Quaternionf(), 1));
        pearl.moves.add(new Move(now + 1, pose(0, up + 0.1f, new Quaternionf(), 1), RISE));
        pearl.moves.add(new Move(now + 1 + RISE, pose(0, up - 0.45f, new Quaternionf(), 0.6f), EAT));
        pearl.goneAt = now + 2 + RISE + EAT;
        level.playSound(null, px, py, pz, WastelandScene.groundAt(cx, cz).getSoundType().getBreakSound(),
                SoundSource.BLOCKS, 0.8f, 0.6f);
        tremor.sound.TrialCues.swallows(level, px, py, pz);
    }

    /** A block display's pose: its block {@code dy} up from where it stands, a little askew about its middle. */
    private static Transformation block(float dy, float tilt) {
        Quaternionf q = new Quaternionf().rotateXYZ(tilt, 0, -tilt * 0.6f);
        Vector3f back = q.transform(new Vector3f(0.5f)).negate().add(0.5f, 0.5f, 0.5f);
        return new Transformation(new Vector3f(back.x, back.y + dy, back.z), q, new Vector3f(1), null);
    }

    private static Transformation pose(float dx, float dy, Quaternionf turn, float scale) {
        return new Transformation(new Vector3f(dx, dy, 0), new Quaternionf(turn), new Vector3f(scale), null);
    }

    private static Shown show(ServerLevel level, EntityType<? extends Display> type, double x, double y, double z,
                              Consumer<CompoundTag> look, Transformation first) {
        Display d = type.create(level);
        d.moveTo(x, y, z, 0, 0);
        retag(d, tag -> {
            look.accept(tag);
            pose(tag, first, 0);
        });
        level.addFreshEntity(d);
        d.addTag(Devour.TAG); // once in: saved mid-way, it does not come back (Devour turns away such a join)
        Shown s = new Shown(d);
        SHOWN.add(s);
        return s;
    }

    private static void pose(CompoundTag tag, Transformation pose, int ticks) {
        tag.put("transformation", Transformation.EXTENDED_CODEC.encodeStart(NbtOps.INSTANCE, pose).getOrThrow(false, e -> { }));
        tag.putInt("interpolation_duration", ticks);
        tag.putInt("start_interpolation", 0);
    }

    /** Changes a display through its saved data, as {@code /data merge} does: only so does a new pose start smoothly. */
    private static void retag(Display display, Consumer<CompoundTag> change) {
        CompoundTag tag = display.saveWithoutId(new CompoundTag());
        change.accept(tag);
        display.load(tag);
    }
}
