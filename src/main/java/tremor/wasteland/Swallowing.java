package tremor.wasteland;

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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.entity.Devour;
import tremor.fluid.TremorFluids;

/**
 * What the trial's places swallow. An ender pearl landing in the wasteland anywhere but in the oil is eaten by a small
 * ragged hill of its ground rising under it (the owner, 2026-11-17): no teleport, the pearl gone; one landing in the
 * oil works as usual. The hill is displays moved smoothly by the clients (as a lair draws the blocks it swallows), each
 * saved mid-way never coming back ({@link Devour#TAG}). Server thread only.
 */
public final class Swallowing {
    /** The pearl's hill: its blocks rise over RISE ticks, the pearl goes into the middle one, they sink over FALL. */
    static final int RISE = 6, EAT = 5, HOLD = 6, FALL = 18;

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

    public static void onServerTick(ServerTickEvent.Post tick) {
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
        SHOWN.clear();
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
            tag.put("item", new ItemStack(net.minecraft.world.item.Items.ENDER_PEARL).save(level.registryAccess()));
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
        tag.put("transformation", Transformation.EXTENDED_CODEC.encodeStart(NbtOps.INSTANCE, pose).getOrThrow());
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
