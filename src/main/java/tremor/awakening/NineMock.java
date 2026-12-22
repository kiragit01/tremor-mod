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
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import tremor.block.NodeBlock;
import tremor.block.NodeBlockEntity;
import tremor.block.TremorBlocks;
import tremor.core.behavior.TrapRules;
import tremor.core.clot.NineWaves;
import tremor.core.clot.Visit;
import tremor.sound.TremorSounds;

/**
 * A mock's command (the owner, 2026-12-22: «Делай макет»), {@code /tremor ninth}: a full node set down ahead of the player
 * bursts as {@link NineWaves} tells: after the ninth wave the sky is alight at once and the big creature comes down out of
 * it to the player; {@code /tremor ninth below}, the first way it ended: its sky at the rift's bottom. The rift is real;
 * the rest is the client's ({@code tremor.client.render.NineRenderer}). No tremor comes out of it: it hurts nobody.
 */
public final class NineMock {
    /** How far ahead of the player the node is, and how long it stands full before it is one too many (ticks). */
    private static final int AHEAD = 22, STANDS = 50;
    /** The rift's crack runs this long before the ground opens (ticks): {@code Craters}' own, and its plan. */
    private static final int CRACKS = 24;
    private static final int LEAST_DEPTH = 32;
    /** How much wider than any other rift the ninth's is: there is something to see in it. */
    private static final double WIDE = 2.6;
    private static ServerLevel level;

    private NineMock() {
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("ninth").executes(ctx -> start(ctx, false))
                .then(Commands.literal("below").executes(ctx -> start(ctx, true)));
    }

    private static int start(CommandContext<CommandSourceStack> ctx, boolean below) {
        level = ctx.getSource().getLevel();
        float yaw = ctx.getSource().getRotation().y;
        double a = Math.toRadians(yaw);
        int x = (int) Math.floor(ctx.getSource().getPosition().x - Math.sin(a) * AHEAD),
                z = (int) Math.floor(ctx.getSource().getPosition().z + Math.cos(a) * AHEAD);
        BlockPos node = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
        level.setBlockAndUpdate(node, TremorBlocks.NODE.get().defaultBlockState());
        if (level.getBlockEntity(node) instanceof NodeBlockEntity it) {
            it.setHeld(NodeBlock.capacity());
        }
        int length = TrapRules.riftLength(NodeBlock.capacity() + 1, NodeBlock.capacity());
        long seed = node.asLong() ^ level.getSeed();
        float along = yaw + 78; // across the player's view, a little aslant
        while (new RiftShape(length, along, seed, WIDE).depth() < LEAST_DEPTH) {
            seed++;
        }
        NineWaves.scene = new NineWaves.Scene(x, node.getY(), z, length, along, seed, level.getGameTime() + STANDS, below);
        ctx.getSource().sendSuccess(() -> Component.literal("The ninth wave: a node bursts at " + node.toShortString()), false);
        return 1;
    }

    /** The rift of the scene: the same on both sides. */
    public static RiftShape rift(NineWaves.Scene s) {
        return new RiftShape(s.length(), s.yaw(), s.seed(), WIDE);
    }

    private static int ticks(double seconds) {
        return (int) Math.round(seconds * 20);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        NineWaves.Scene s = NineWaves.scene;
        if (level == null || s == null || level.getServer() != event.getServer()) {
            return;
        }
        long t = level.getGameTime() - s.from();
        BlockPos node = new BlockPos(s.x(), s.y(), s.z());
        if (t == 0) {
            for (net.minecraft.server.level.ServerPlayer player : level.players()) { // not a sound but its own
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundStopSoundPacket(null, SoundSource.MUSIC));
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundStopSoundPacket(null, SoundSource.AMBIENT));
            }
            if (level.getBlockEntity(node) instanceof NodeBlockEntity it) {
                it.drawIn(level, 24);
            }
            sound(node, TremorSounds.PULL.get(), 2, 0.6f);
            sound(node, TremorSounds.SIGH.get(), 1.4f, 0.55f);
        }
        for (int k = 0; k < NineWaves.WAVES - 1; k++) {
            if (t == ticks(NineWaves.beat(k))) {
                if (level.getBlockEntity(node) instanceof NodeBlockEntity it) {
                    it.setHeld(Math.max(0, NodeBlock.capacity() - 1 - k)); // one goes with every wave: the rift digs an empty one out
                    it.drawIn(level, 12); // and its oil does not come back
                }
                sound(node, TremorSounds.NODE_BEAT.get(), 2 + 0.3f * k, 0.95f - 0.05f * k);
                sound(node, TremorSounds.THUMP.get(), 1 + 0.3f * k, 0.8f - 0.05f * k);
            }
        }
        if (t == ticks(NineWaves.NINTH) - CRACKS) {
            Craters.hurry = true;
            Craters.rift(level, node.above(), rift(s), "the ninth wave's mock", () -> true, crater -> Craters.hurry = false);
        }
        if (t == ticks(NineWaves.NINTH)) {
            level.destroyBlock(node, false);
            sound(node, TremorSounds.NODE_BEAT.get(), 5, 0.5f);
            sound(node, TremorSounds.CRACK.get(), 4, 0.6f);
            sound(node, TremorSounds.RAGE.get(), 4, 0.6f);
            sound(node, SoundEvents.GENERIC_EXPLODE.value(), 4, 0.5f);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, TremorBlocks.NODE.get().defaultBlockState()),
                    node.getX() + 0.5, node.getY() + 1, node.getZ() + 0.5, 60, 1.2, 0.6, 1.2, 0.4);
        }
        if (!s.below()) {
            double flash = NineWaves.NINTH + NineWaves.FLASH;
            if (t == ticks(flash)) {
                everywhere(SoundEvents.BEACON_ACTIVATE, 1.5f, 0.5f);
                everywhere(TremorSounds.HUM.get(), 1.2f, 0.7f);
            }
            if (t == ticks(flash + Visit.LOW - 1.5)) {
                everywhere(SoundEvents.TRIDENT_RIPTIDE_3.value(), 1, 0.5f);
            }
            if (t == ticks(flash + Visit.LOW)) {
                everywhere(TremorSounds.NODE_BEAT.get(), 2, 0.5f);
                everywhere(TremorSounds.SIGH.get(), 1.4f, 0.5f);
            }
            if (t == ticks(flash + Visit.SNAPS)) {
                everywhere(TremorSounds.PULL.get(), 1.5f, 0.8f);
                everywhere(TremorSounds.THUMP.get(), 1.2f, 0.6f);
            }
            if (t == ticks(flash + Visit.GONE)) {
                everywhere(SoundEvents.BEACON_DEACTIVATE, 1.2f, 0.5f);
            }
            return;
        }
        if (t == ticks(NineWaves.NINTH + NineWaves.COMES)) {
            sound(node, TremorSounds.HUM.get(), 5, 0.5f);
        }
        if (t == ticks(NineWaves.NINTH + NineWaves.FINDS)) {
            sound(node, TremorSounds.NODE_BEAT.get(), 6, 0.5f);
        }
        if (t == ticks(NineWaves.NINTH + NineWaves.SHUTS)) {
            sound(node, TremorSounds.RUMBLE.get(), 4, 0.5f);
        }
    }

    /** At every player's ears: the sky is everywhere. */
    private static void everywhere(SoundEvent sound, float volume, float pitch) {
        for (net.minecraft.server.level.ServerPlayer player : level.players()) {
            player.playNotifySound(sound, SoundSource.HOSTILE, volume, pitch);
        }
    }

    private static void sound(BlockPos at, SoundEvent sound, float volume, float pitch) {
        level.playSound(null, at, sound, SoundSource.HOSTILE, volume, pitch);
    }
}
