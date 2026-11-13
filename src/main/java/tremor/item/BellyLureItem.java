package tremor.item;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import tremor.wasteland.BellyEnding;

/**
 * Given on the belly's shore ({@link BellyEnding}): used on one of the mobs come out of the oil, the oil takes it, and
 * it will come home. {@value #USES} uses, shown by the item's own bar (always shown, full at first); gone when spent.
 * Anywhere else it does nothing.
 */
public final class BellyLureItem extends Item {
    /** How many mobs the player may bring home: the one place this number lives. */
    public static final int USES = 3;

    public BellyLureItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target,
                                                  InteractionHand hand) {
        if (!(target instanceof Mob mob)) {
            return InteractionResult.PASS;
        }
        if (player.level().isClientSide) {
            // The server says whether it was one of the belly's; elsewhere it does nothing.
            return tremor.wasteland.Wasteland.is(player.level()) ? InteractionResult.SUCCESS : InteractionResult.PASS;
        }
        return player instanceof ServerPlayer p && BellyEnding.take(p, mob, stack) ? InteractionResult.SUCCESS
                : InteractionResult.PASS;
    }

    /** One use spent: the bar goes down; the last one and the item is gone. */
    public static void spend(ItemStack stack) {
        int used = stack.getDamageValue() + 1;
        if (used >= stack.getMaxDamage()) {
            stack.shrink(1);
        } else {
            stack.setDamageValue(used);
        }
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return false;
    }
}
