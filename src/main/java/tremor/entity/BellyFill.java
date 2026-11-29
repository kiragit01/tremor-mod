package tremor.entity;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * {@code /tremor belly fill}: a test set put straight into the store, as if the tremor had eaten it from the player who
 * runs the command: a named cat, a tamed wolf, two villagers of different trades, a named creeper, a saddled horse
 * (tamed), and a few stacks the player dropped. For the ending's films. {@code /tremor belly fill things}: the stacks
 * alone, so that no mob walks into a film of the caches. {@code /tremor belly fill pieces}: single pieces of nobody's,
 * as a lair keeps what it eats one block at a time ({@code WorldLairs.eat}): 70 torches, 20 cobblestone, 20 granite,
 * 19 cobbled deepslate, mixed.
 */
final class BellyFill {
    private BellyFill() {
    }

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("fill").executes(ctx -> fill(ctx, true))
                .then(Commands.literal("things").executes(ctx -> fill(ctx, false)))
                .then(Commands.literal("pieces").executes(BellyFill::pieces));
    }

    private static int pieces(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        net.minecraft.world.item.Item[] kinds = {Items.TORCH, Items.COBBLESTONE, Items.GRANITE, Items.COBBLED_DEEPSLATE};
        int[] left = {70, 20, 20, 19};
        int kept = 0;
        for (int i = 0; kept < 129; i++) {
            int k = i % kinds.length;
            if (left[k] > 0) {
                left[k]--;
                kept++;
                Belly.keep(level, new ItemStack(kinds[k]), null);
            }
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Belly filled: 129 single pieces"), false);
        return 1;
    }

    private static int fill(CommandContext<CommandSourceStack> ctx, boolean mobs) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        if (mobs) {
            mobs(level, player);
        }
        ItemStack[] stacks = {new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.TORCH, 23),
                new ItemStack(Items.BREAD, 7), new ItemStack(Items.DIAMOND, 3), new ItemStack(Items.OAK_LOG, 16),
                new ItemStack(Items.ENDER_PEARL, 2), new ItemStack(Items.SHIELD), new ItemStack(Items.GOLD_INGOT, 5)};
        for (ItemStack stack : stacks) {
            Belly.keep(level, new ItemEntity(level, player.getX(), player.getY(), player.getZ(), stack),
                    player.getUUID());
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Belly filled: " + (mobs ? "6 mobs, " : "") + stacks.length
                + " stacks"), false);
        return 1;
    }

    private static void mobs(ServerLevel level, ServerPlayer player) {
        var cat = make(level, player, EntityType.CAT);
        cat.setCustomName(Component.literal("Mittens"));
        var wolf = make(level, player, EntityType.WOLF);
        wolf.tame(player);
        var farmer = make(level, player, EntityType.VILLAGER);
        farmer.setVillagerData(farmer.getVillagerData().setProfession(VillagerProfession.FARMER).setLevel(2));
        Villager librarian = make(level, player, EntityType.VILLAGER);
        librarian.setVillagerData(librarian.getVillagerData().setProfession(VillagerProfession.LIBRARIAN).setLevel(3));
        var creeper = make(level, player, EntityType.CREEPER);
        creeper.setCustomName(Component.literal("Sparky"));
        var horse = make(level, player, EntityType.HORSE);
        horse.tameWithName(player);
        horse.equipSaddle(new ItemStack(Items.SADDLE), null);
        for (Mob mob : new Mob[]{cat, wolf, farmer, librarian, creeper, horse}) {
            Belly.keep(level, mob);
        }
    }

    private static <T extends Mob> T make(ServerLevel level, ServerPlayer player, EntityType<T> type) {
        T mob = type.create(level);
        mob.moveTo(player.getX(), player.getY(), player.getZ(), level.random.nextFloat() * 360, 0);
        mob.finalizeSpawn(level, level.getCurrentDifficultyAt(BlockPos.containing(player.position())),
                MobSpawnType.COMMAND, null);
        return mob;
    }
}
