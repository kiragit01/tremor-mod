package tremor.awakening;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import tremor.Tremor;
import tremor.core.clot.Angel;
import tremor.core.depth.DepthLook;

import java.util.List;

/**
 * A mock's command (the owner, 2026-12-22: «файт и большая тварь будет в своем измерении со своим стилем может психоза и в
 * светлых (а-ля райских) тонах»), {@code /tremor angel}: the player put into a pale place of its own, a ring of land in
 * waves round a hole in it with the same land hanging over it upside down, and the big creature ({@link Angel}) over the
 * hole. Nothing of the creature is on the server.
 */
public final class AngelMock {
    public static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "angel"));
    /** The land's height at the hole, the hole's radius and the land's, and how high over it the other hangs. */
    private static final int LAND = 62, HOLE = 27, FAR = 84, OVER = 150;
    /** The creature's middle over the land. */
    private static final int HANGS = 33;

    /** Where the player was before (for {@code stop}), and where they stand there. */
    private static ServerLevel from;
    private static Vec3 back, stands;

    private AngelMock() {
    }

    /** Nobody is lost down the hole: whoever falls is set back on the land. */
    public static void onServerTick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().getLevel(KEY);
        if (level == null || stands == null) {
            return;
        }
        for (ServerPlayer player : List.copyOf(level.players())) {
            if (player.getY() < 5) {
                player.resetFallDistance();
                player.teleportTo(level, stands.x, stands.y, stands.z, -90, -40);
            }
        }
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("angel").executes(AngelMock::start).then(Commands.literal("stop").executes(ctx -> {
            Angel.scene = null;
            ServerPlayer player = ctx.getSource().getPlayerOrException();
            if (from != null && player.serverLevel().dimension() == KEY) {
                player.teleportTo(from, back.x, back.y, back.z, 0, 0);
            }
            return 1;
        }));
    }

    private static int start(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerLevel level = ctx.getSource().getServer().getLevel(KEY);
        if (level == null) {
            return 0;
        }
        if (level.getBlockState(new BlockPos(0, LAND - 44, 0)).isAir()) {
            build(level);
        }
        // On the crest nearest the hole, nothing of the land before their eyes.
        int x = -(HOLE + 5);
        for (int k = x; k > -HOLE - 14; k--) {
            x = land(k, 0) > land(x, 0) ? k : x;
        }
        if (player.serverLevel() != level) {
            from = player.serverLevel();
            back = player.position();
        }
        stands = new Vec3(x + 0.5, land(x, 0) + 1, 0.5);
        // West of it and looking east: the place's sun, that never moves, stands behind it.
        player.teleportTo(level, stands.x, stands.y, stands.z, -90, -40);
        Angel.scene = new Angel.Scene(0, LAND + HANGS, 0, level.getGameTime() + 40, 7);
        return 1;
    }

    /** The land's top at (x, z): rings of low waves about the hole, rising outward like the seats of a theatre. */
    private static int land(int x, int z) {
        double r = Math.hypot(x, z), bent = r + 5 * (DepthLook.noise3(x / 19.0, 0, z / 19.0, 91) - 0.5);
        return (int) Math.round(LAND + 0.6 * Math.sin((bent - HOLE) / 12 * Math.PI) + 11 * Math.pow(Math.max(0, r - HOLE) / (FAR - HOLE), 1.8));
    }

    private static void build(ServerLevel level) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = -FAR - 4; x <= FAR + 4; x++) {
            for (int z = -FAR - 4; z <= FAR + 4; z++) {
                double r = Math.hypot(x, z), torn = 9 * (DepthLook.noise3(x / 6.0, 3, z / 6.0, 92) - 0.5) + 4 * (DepthLook.noise3(x / 2.3, 3, z / 2.3, 93) - 0.5);
                if (r < HOLE + torn * 0.5 || r > FAR - 4 + torn) {
                    continue;
                }
                double in = Math.min(r - HOLE - torn * 0.5, FAR - 4 + torn - r);
                int top = land(x, z), deep = 2 + (int) (Math.min(9, in * 0.8) * (0.4 + 0.6 * DepthLook.noise3(x / 5.0, 7, z / 5.0, 94)));
                for (int k = 0; k <= deep; k++) {
                    level.setBlock(at.set(x, top - k, z), k == 0 ? skin(x, z, r) : Blocks.CALCITE.defaultBlockState(),
                            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
                // The same land over it, upside down.
                for (int k = 0; k <= Math.min(2, deep); k++) {
                    level.setBlock(at.set(x, 2 * LAND + OVER - top + k, z), k == 0 ? skin(z, x, r) : Blocks.CALCITE.defaultBlockState(),
                            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
        level.setBlock(new BlockPos(0, LAND - 44, 0), Blocks.BARRIER.defaultBlockState(), Block.UPDATE_CLIENTS); // built
    }

    /** What lies on top there: white, and in rings of its own width a breath of colour. */
    private static BlockState skin(int x, int z, double r) {
        double n = DepthLook.noise3(x / 3.0, 11, z / 3.0, 95), ring = Math.sin((r + 7 * (DepthLook.noise3(x / 14.0, 5, z / 14.0, 96) - 0.5)) / 4.6);
        if (ring > 0.86) {
            return (n < 0.4 ? Blocks.PEARLESCENT_FROGLIGHT : Blocks.CHERRY_PLANKS).defaultBlockState();
        }
        if (ring < -0.9) {
            return (n < 0.5 ? Blocks.OCHRE_FROGLIGHT : Blocks.BIRCH_PLANKS).defaultBlockState();
        }
        if (DepthLook.unit(x, 1, z, 98) < 0.025) {
            return Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState(); // the land over it is lit from itself
        }
        return (n < 0.38 ? Blocks.CALCITE : n < 0.6 ? Blocks.WHITE_CONCRETE_POWDER : n < 0.72 ? Blocks.SMOOTH_QUARTZ : Blocks.SNOW_BLOCK)
                .defaultBlockState();
    }
}
