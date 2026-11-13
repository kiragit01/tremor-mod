package tremor.item;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/**
 * The cave diver's ultraviolet lamp, found in the Depth's tunnels ({@code tremor.depth.Depth}): with it the lantern can
 * be switched to ultraviolet (the swap-hands key), and its small charge is wound back by hand: holding the use key with
 * it cranks a little generator (the player swims slower meanwhile, and the lamp is dark). The charge and what it does
 * live in the Depth; here only the holding of the key, as the game's own using of an item, so the server sees it too.
 */
public final class UvLampItem extends Item {
    public UvLampItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(player.getItemInHand(hand));
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }
}
