package tremor.awakening;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import tremor.block.NodeBlock;
import tremor.block.NodeBlockEntity;
import tremor.block.TremorBlocks;
import tremor.core.behavior.TrapRules;
import tremor.core.clot.Clot;
import tremor.sound.TremorSounds;

/**
 * A mock's command (the owner, 2026-12-22: «Делай макет»), {@code /tremor clot [stop]}: a full node set down ahead of the
 * player bursts into its rift, and the client shows the nine out of it gathering into one body ({@link Clot}). Nothing of
 * the body is on the server: it hurts nobody and an arrow flies through.
 */
public final class ClotMock {
    /** How far ahead of the player, and when after the command its oil is drawn in and the node bursts (ticks). */
    private static final int AHEAD = 27, DRAWN_IN = 60, BURST = 130;
    private static ServerLevel level;
    private static BlockPos node;
    private static long began = Long.MIN_VALUE;

    private ClotMock() {
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("clot").executes(ClotMock::start).then(Commands.literal("stop").executes(ctx -> {
            Clot.Scene s = Clot.scene;
            if (s != null) {
                Clot.scene = new Clot.Scene(s.x(), s.y(), s.z(), s.length(), s.yaw(), s.seed(), s.burst(),
                        ctx.getSource().getLevel().getGameTime());
            }
            return 1;
        }));
    }

    private static int start(CommandContext<CommandSourceStack> ctx) {
        level = ctx.getSource().getLevel();
        float yaw = ctx.getSource().getRotation().y;
        double a = Math.toRadians(yaw);
        int x = (int) Math.floor(ctx.getSource().getPosition().x - Math.sin(a) * AHEAD),
                z = (int) Math.floor(ctx.getSource().getPosition().z + Math.cos(a) * AHEAD);
        node = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
        level.setBlockAndUpdate(node, TremorBlocks.NODE.get().defaultBlockState());
        if (level.getBlockEntity(node) instanceof NodeBlockEntity it) {
            it.setHeld(NodeBlock.capacity());
        }
        began = level.getGameTime();
        // Across the player's view, a little aslant.
        Clot.scene = new Clot.Scene(x, node.getY(), z, TrapRules.riftLength(NodeBlock.capacity() + 1, NodeBlock.capacity()),
                yaw + 78, node.asLong() ^ level.getSeed(), began + BURST, Long.MAX_VALUE);
        ctx.getSource().sendSuccess(() -> Component.literal("The clot: a node bursts at " + node.toShortString()), false);
        return 1;
    }

    /** The rift of the scene: the same on both sides. */
    public static RiftShape rift(Clot.Scene s) {
        return new RiftShape(s.length(), s.yaw(), s.seed(), TrapRules.RIFT_WIDE);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (level == null || began == Long.MIN_VALUE) {
            return;
        }
        long t = level.getGameTime() - began;
        if (t == DRAWN_IN && level.getBlockEntity(node) instanceof NodeBlockEntity it) {
            it.drawIn(level, BURST - DRAWN_IN - 24);
            level.playSound(null, node, TremorSounds.PULL.get(), SoundSource.BLOCKS, 2, 0.6f);
        } else if (t >= BURST) {
            began = Long.MIN_VALUE;
            if (level.getBlockEntity(node) instanceof NodeBlockEntity it) {
                it.setHeld(0);
            }
            level.destroyBlock(node, false);
            level.playSound(null, node, TremorSounds.CRACK.get(), SoundSource.BLOCKS, 3.0f, 0.7f);
            level.playSound(null, node, TremorSounds.RAGE.get(), SoundSource.HOSTILE, 4.0f, 0.8f);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, TremorBlocks.NODE.get().defaultBlockState()),
                    node.getX() + 0.5, node.getY() + 1, node.getZ() + 0.5, 40, 1.2, 0.4, 1.2, 0.3);
            Craters.rift(level, node.above(), rift(Clot.scene), "the clot's mock", () -> true, crater -> {
            });
        }
    }
}
