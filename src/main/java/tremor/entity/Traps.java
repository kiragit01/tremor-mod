package tremor.entity;

import net.minecraftforge.event.TickEvent;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.event.entity.item.ItemExpireEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import tremor.Tremor;
import tremor.block.NodeBlock;
import tremor.block.NodeBlockEntity;
import tremor.block.TremorBlocks;
import tremor.config.TremorConfig;
import tremor.core.behavior.Stage;
import tremor.core.behavior.TrapRules;
import tremor.core.graph.SurfaceGraph;
import tremor.core.math.Vec3;
import tremor.hearing.VibrationListener;
import tremor.sound.TremorSounds;

import java.util.HashMap;
import java.util.Map;

/**
 * The trap at work among the tremors ({@link TrapRules}; the blocks are {@code tremor.block.ThumperBlock} and
 * {@link NodeBlock}). A thumper's strike is a lure into the ground ({@value #LOUDNESS} loud, noticed even calm), so
 * tremors come to it; over a node it passes into the node through the nearest tremor pressed against it: one tremor is
 * pulled in whole (it crawls into the node's column, its hill sinking to nothing over {@value #PULL_TICKS} ticks, then
 * it is gone), a merged one has one tremor torn off it (its hill shrinks by one), a huge one breaks the thumper, which
 * goes into the belly. What comes out of a node (a spill, a burst) rises out of the ground round it, angry. A node
 * carried nearly full hums, and tremors hear whoever carries it; one who dies with it bursts it there. Nothing of a pull
 * is saved: one under way when the world is saved comes back as the tremor (the node has it counted already). A server
 * switches the catching off ({@code items.trap}): every strike then goes into the ground. Server thread only.
 */
public final class Traps {
    /** A strike is this loud (a door is 14, an explosion 20). */
    static final double LOUDNESS = 18;
    /** A tremor pulled in sinks to nothing over this long (ticks)... */
    static final int PULL_TICKS = 50;
    /** ...crawling into the node at most this fast (blocks a second). */
    static final double PULL_SPEED = 0.6;
    /** A tremor is pressed against the node when its middle is at most this far from the node's column (blocks)... */
    static final double PRESS_REACH = 2.5;
    /** ...or nearer than this many side lengths of its hill, and at most this far above or under the node. */
    static final double PRESS_SIDES = 1.2, PRESS_HEIGHT = 4;
    /** What comes out rises this far from the node at least (blocks), and as much farther as the crater is wide. */
    static final double OUT_NEAR = 3, OUT_MORE = 3;
    /** One after another, this many ticks apart: they rise out of the ground, they do not pop up. */
    static final int OUT_LAG = 5;
    /** A carried node is heard this often (ticks); its hum (8 s long) is played this often. */
    static final int HUM_TICKS = 40, HUM_SOUND_TICKS = 160;

    /** A catch is the doing of the players this near the node (blocks): its advancement is theirs. */
    static final double CATCH_SEEN = 48;
    /** The tremors being pulled into nodes, since when. */
    private static final Map<TremorRuntime, Long> PULLED = new HashMap<>();

    private Traps() {
    }

    /** Whether the runtime's tremor is being pulled into a node: nothing else takes it (joining, dividing). */
    static boolean pulled(TremorRuntime runtime) {
        return PULLED.containsKey(runtime);
    }

    /** A thumper at {@code thumper} struck the block under it. */
    public static void struck(ServerLevel level, BlockPos thumper) {
        BlockPos at = thumper.below();
        VibrationListener.lure(level, at, "thumper", LOUDNESS, "thumper");
        if (!TremorConfig.COMMON.trap.get() || !(level.getBlockEntity(at) instanceof NodeBlockEntity node)) {
            return; // into the ground (the trap switched off by the server catches nothing)
        }
        TremorRuntime key = pressed(level, at);
        if (key == null) {
            return; // nobody to pass through: into the ground
        }
        TremorEntity entity = key.entity();
        long now = level.getGameTime();
        TremorRuntime parent = Police.parent(key);
        if (parent != null) {
            Joining.callOff(key); // on its way back to its huge one: caught on the way
        }
        TrapRules.Strike strike = TrapRules.strike(entity.mass());
        switch (strike) {
            case BREAK -> {
                Tremor.LOGGER.info("Tremor #{} of mass {} does not fit into the node at {}: the thumper breaks",
                        entity.instance(), entity.mass(), at.toShortString());
                ItemStack taken = new ItemStack(level.getBlockState(thumper).getBlock());
                level.destroyBlock(thumper, false);
                Belly.keep(level, taken, null); // what it takes is its own
            }
            case TEAR -> {
                entity.setMass(entity.mass() - 1);
                entity.easeMass(entity.shownMass(), entity.mass(), now);
                entity.calmSince = -1;
                Tremor.LOGGER.info("The node at {} tears a tremor off tremor #{}, now of mass {}", at.toShortString(),
                        entity.instance(), entity.mass());
                caught(level, at, node);
            }
            case PULL -> {
                pull(key, at, now);
                caught(level, at, node);
            }
        }
        if (parent != null && strike != TrapRules.Strike.BREAK) {
            caughtPolice(key, parent, now);
        }
    }

    /**
     * A police caught by a node never flows back: its huge one, which sent it out without giving up any of its mass
     * ({@link Police}), is one lighter for it, and it is nobody's police any more.
     */
    private static void caughtPolice(TremorRuntime police, TremorRuntime parent, long now) {
        police.entity().setParent(0);
        TremorEntity big = parent.entity();
        if (big == null) {
            return;
        }
        big.setMass(Math.max(1, big.mass() - 1));
        big.easeMass(big.shownMass(), big.mass(), now);
        Tremor.LOGGER.info("The node takes police #{} of tremor #{}: it never flows back, tremor #{} is of mass {} now",
                police.entity().instance(), big.instance(), big.instance(), big.mass());
    }

    /**
     * Whether a police may be taken as a free tremor is ({@link Joining#free} leaves the police out): there, not flowing
     * into its huge one already, not carrying a player off.
     */
    private static boolean freePolice(TremorRuntime runtime) {
        TremorEntity entity = runtime.entity();
        return entity.parent() != 0 && !entity.leaving() && !entity.absorbed() && !runtime.absorbed() && !pulled(runtime)
                && !Joining.flowingIn(runtime) && !tremor.awakening.Carry.grabbing(runtime);
    }

    /** The free tremor (or police) nearest the node at {@code node} that is pressed against it, or null. */
    private static TremorRuntime pressed(ServerLevel level, BlockPos node) {
        double x = node.getX() + 0.5, z = node.getZ() + 0.5;
        TremorRuntime best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            TremorEntity entity = runtime.entity();
            if (entity == null || !Joining.free(runtime) && !freePolice(runtime)) {
                continue;
            }
            double distance = TremorManager.horizontal(entity, x, z);
            double reach = Math.max(PRESS_REACH, PRESS_SIDES * entity.shape().sigmaSide());
            if (distance <= reach && distance < bestDistance
                    && Math.abs(entity.crawler().position().y() - (node.getY() + 0.5)) <= PRESS_HEIGHT) {
                best = runtime;
                bestDistance = distance;
            }
        }
        return best;
    }

    /** One tremor is pulled into the node: it crawls into the node's column, its hill sinking to nothing. */
    private static void pull(TremorRuntime runtime, BlockPos node, long now) {
        TremorEntity entity = runtime.entity();
        PULLED.put(runtime, now);
        entity.easeMass(entity.shownMass(), 0, now, PULL_TICKS);
        entity.speedCap = PULL_SPEED;
        long goal = runtime.snap(node);
        if (goal != SurfaceGraph.NO_NODE) {
            runtime.moveTo(goal, null);
        }
        Tremor.LOGGER.info("The node at {} pulls tremor #{} in", node.toShortString(), entity.instance());
    }

    /** The node holds one more: heard taking it, and nearly full it may spill one, overfull it bursts. */
    private static void caught(ServerLevel level, BlockPos at, NodeBlockEntity node) {
        level.playSound(null, at, TremorSounds.PULL.get(), SoundSource.BLOCKS, 1.6f, 0.6f);
        level.playSound(null, at, TremorSounds.SIGH.get(), SoundSource.BLOCKS, 0.9f, 0.7f);
        for (ServerPlayer player : level.players()) { // whoever stands by their trap as it catches
            if (player.blockPosition().closerThan(at, CATCH_SEEN)) {
                tremor.advancement.TremorTriggers.fire(tremor.advancement.TremorTriggers.TRAP, player);
            }
        }
        int held = node.held() + 1, capacity = NodeBlock.capacity();
        TrapRules.Catch outcome = TrapRules.afterCatch(held, capacity, level.random.nextDouble());
        Tremor.LOGGER.info("The node at {} holds {} of {}: {}", at.toShortString(), held, capacity, outcome);
        node.setHeld(outcome == TrapRules.Catch.SPILL ? held - 1 : held);
        if (outcome == TrapRules.Catch.SPILL) {
            release(level, at, 1, 0, null);
        } else if (outcome == TrapRules.Catch.BURST) {
            for (ServerPlayer player : level.players()) { // whoever is as near as the rift is long, the safe ones too
                if (player.blockPosition().closerThan(at, TrapRules.riftLength(held, capacity))) {
                    tremor.advancement.TremorTriggers.fire(tremor.advancement.TremorTriggers.BURST, player);
                }
            }
            level.destroyBlock(at, false); // its removal bursts it with all it holds (NodeBlock.onRemove)
        }
    }

    /**
     * A node holding {@code held} bursts at {@code at} (overfull, broken, or carried by one who died): every tremor in
     * it comes out at once, and from half full on the ground tears into a ragged crater as wide as it held; one that
     * went over its capacity tears it into a rift through its place instead, as long as it held
     * ({@link TrapRules#riftLength}), along a way of its own.
     */
    public static void burst(ServerLevel level, BlockPos at, int held) {
        int length = TrapRules.riftLength(held, NodeBlock.capacity());
        int radius = length > 0 ? 0 : TrapRules.craterRadius(held, NodeBlock.capacity());
        tremor.awakening.RiftShape rift = length > 0 ? new tremor.awakening.RiftShape(length,
                level.random.nextDouble() * 360, at.asLong() ^ level.getSeed(), TrapRules.RIFT_WIDE) : null;
        Tremor.LOGGER.info("A node bursts at {} in {}: {} tremors come out{}", at.toShortString(),
                level.dimension().location(), held, rift != null ? ", a rift " + length + " long"
                        : radius > 0 ? ", a crater of radius " + radius : "");
        level.playSound(null, at, TremorSounds.CRACK.get(), SoundSource.BLOCKS, 3.0f, 0.7f);
        if (radius > 0 || rift != null) {
            level.playSound(null, at, TremorSounds.RAGE.get(), SoundSource.HOSTILE, 4.0f, 0.8f);
        }
        if (rift != null) {
            tremor.awakening.Craters.rift(level, at.above(), rift, "an overfull node bursts", () -> true, crater -> {
            });
        } else if (radius > 0) {
            tremor.awakening.Craters.dig(level, at.above(), "a node bursts", radius, radius, () -> true, crater -> {
            });
        }
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, TremorBlocks.NODE.get().defaultBlockState()),
                at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 40, 1.2, 0.4, 1.2, 0.3);
        release(level, at, held, radius, rift);
    }

    /** Places tried for one let out beside a rift before it rises wherever the last try fell. */
    static final int OUT_TRIES = 24;
    /** One let out beside a rift rises where nothing of it is dug this far round (blocks). */
    static final int OUT_CLEAR = 2;

    /**
     * {@code count} tremors come out of the node at {@code at}, each rising out of the ground somewhere round it a few
     * ticks after the one before, angry, one brood (they do not keep apart). Beside a {@code rift} (null: none), on
     * ground it leaves whole: not dropped into it as it opens.
     */
    private static void release(ServerLevel level, BlockPos at, int count, int crater,
                                tremor.awakening.RiftShape rift) {
        long now = level.getGameTime();
        int brood = 0;
        for (int i = 0; i < count; i++) {
            BlockPos to = null;
            for (int tries = 0; to == null || rift != null && tries < OUT_TRIES && cut(rift, to, at); tries++) {
                double angle = level.random.nextDouble() * 2 * Math.PI;
                // Beside a rift a little farther out, and farther with every try that fell into it.
                double distance = OUT_NEAR + crater + OUT_MORE * level.random.nextDouble()
                        + (rift == null ? 0 : 2 + Math.min(tries, 12) * 0.75);
                to = BlockPos.containing(at.getX() + 0.5 + Math.cos(angle) * distance, at.getY() + 1,
                        at.getZ() + 0.5 + Math.sin(angle) * distance);
            }
            TremorEntity entity = TremorManager.spawn(level, to, true, false);
            TremorRuntime runtime = entity == null ? null : TremorManager.byInstance(level, entity.instance());
            if (runtime == null) {
                continue; // no ground to rise from: it stays in
            }
            brood = brood == 0 ? entity.instance() : brood;
            entity.setBrood(brood);
            entity.setReleased(true);
            entity.easeMass(0, 1, now + (long) i * OUT_LAG);
            runtime.forceStage(Stage.HUNTING);
            Tremor.LOGGER.info("Tremor #{} comes out of the node at {}", entity.instance(), at.toShortString());
        }
    }

    /** Whether {@code rift} opened at the node at {@code at} digs anything within {@link #OUT_CLEAR} of {@code to}. */
    private static boolean cut(tremor.awakening.RiftShape rift, BlockPos to, BlockPos at) {
        int dx = to.getX() - at.getX(), dz = to.getZ() - at.getZ();
        for (int x = -OUT_CLEAR; x <= OUT_CLEAR; x++) {
            for (int z = -OUT_CLEAR; z <= OUT_CLEAR; z++) {
                if (rift.depthAt(dx + x, dz + z) > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- events ----

    /** The pulled tremors go on sinking; one sunk (or long enough) is gone into its node. */
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.level instanceof ServerLevel level) || PULLED.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        PULLED.entrySet().removeIf(pull -> {
            TremorRuntime runtime = pull.getKey();
            if (runtime.level() != level) {
                return false;
            }
            TremorEntity entity = runtime.entity();
            if (entity == null) {
                return true;
            }
            if (!entity.massEasing(now) && entity.crawler().amplitude() < Joining.GONE_HEIGHT
                    || now - pull.getValue() > PULL_TICKS + Joining.GONE_TICKS) {
                Tremor.LOGGER.info("Tremor #{} is gone into the node", entity.instance());
                TremorManager.despawn(runtime);
                return true;
            }
            return false;
        });
    }

    /** A nearly full node carried hums, and the tremors hear whoever carries it. */
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.player instanceof ServerPlayer player) || player.tickCount % HUM_TICKS != 0) {
            return;
        }
        int held = 0;
        for (ItemStack stack : player.getInventory().items) {
            held = Math.max(held, stack.is(TremorBlocks.NODE_ITEM.get()) ? NodeBlock.held(stack) : 0);
        }
        for (ItemStack stack : player.getInventory().offhand) {
            held = Math.max(held, stack.is(TremorBlocks.NODE_ITEM.get()) ? NodeBlock.held(stack) : 0);
        }
        double loudness = TrapRules.humLoudness(held, NodeBlock.capacity());
        if (loudness > 0) {
            VibrationListener.fromPlayer(player, "node_hum", loudness, "a node carried");
            if (player.tickCount % HUM_SOUND_TICKS == 0) {
                player.level().playSound(null, player, TremorSounds.HUM.get(), SoundSource.PLAYERS,
                        (float) (0.3 + 0.08 * loudness), 0.7f);
            }
        }
    }

    /** One who dies with a node holding tremors bursts it where they died (it is gone from what they leave). */
    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.isCanceled()) {
            return;
        }
        ServerLevel level = player.serverLevel();
        for (java.util.List<ItemStack> slots : java.util.List.of(player.getInventory().items,
                player.getInventory().offhand)) {
            for (int i = 0; i < slots.size(); i++) {
                ItemStack stack = slots.get(i);
                int held = stack.is(TremorBlocks.NODE_ITEM.get()) ? NodeBlock.held(stack) * stack.getCount() : 0;
                if (held > 0) {
                    slots.set(i, ItemStack.EMPTY);
                    burst(level, player.blockPosition(), held);
                }
            }
        }
    }

    /**
     * A node's item lost on the ground (burnt in lava or fire, blown up, despawned) bursts where it is, as strongly as it
     * holds, as breaking it does.
     */
    public static void lost(ItemEntity item) {
        ItemStack stack = item.getItem();
        int held = stack.is(TremorBlocks.NODE_ITEM.get()) ? NodeBlock.held(stack) * stack.getCount() : 0;
        if (held > 0 && item.level() instanceof ServerLevel level) {
            stack.removeTagKey(net.minecraft.world.item.BlockItem.BLOCK_ENTITY_TAG); // it bursts once
            burst(level, item.blockPosition(), held);
        }
    }

    /** A node's item despawning on the ground (registered last: nobody gave it more time) bursts there. */
    public static void onItemExpire(ItemExpireEvent event) {
        if (event.getExtraLife() <= 0) {
            lost(event.getEntity());
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        PULLED.clear();
    }

    // ---- the command ----

    /**
     * {@code /tremor trap node [held]}: a node into the inventory, holding {@code held} tremors (none by default);
     * {@code /tremor trap fill <pos> <held>}: the node at {@code pos} holds {@code held}.
     */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("trap")
                .then(Commands.literal("node").executes(ctx -> give(ctx.getSource(), 0))
                        .then(Commands.argument("held", IntegerArgumentType.integer(0, 64))
                                .executes(ctx -> give(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "held")))))
                .then(Commands.literal("fill").then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .then(Commands.argument("held", IntegerArgumentType.integer(0, 64)).executes(ctx -> {
                            BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
                            int held = IntegerArgumentType.getInteger(ctx, "held");
                            if (!(ctx.getSource().getLevel().getBlockEntity(pos) instanceof NodeBlockEntity node)) {
                                ctx.getSource().sendFailure(Component.literal("No node at " + pos.toShortString()));
                                return 0;
                            }
                            node.setHeld(held);
                            ctx.getSource().sendSuccess(() -> Component.literal("The node at " + pos.toShortString()
                                    + " holds " + held + " of " + NodeBlock.capacity()), true);
                            return 1;
                        }))));
    }

    private static int give(CommandSourceStack source, int held) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ItemStack stack = NodeBlock.item(held);
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
        source.sendSuccess(() -> Component.literal("A node holding " + held + " of " + NodeBlock.capacity()), true);
        return 1;
    }
}
