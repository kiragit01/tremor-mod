package tremor.item;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;

/**
 * The cave diver's ultraviolet lamp, found in the Depth's tunnels ({@code tremor.depth.Depth}): with it the lantern can
 * shine ultraviolet while the attack key is held with it in hand, and its small charge is wound back by hand: holding the use key with
 * it cranks a little generator (the player swims slower meanwhile). It gives no ordinary light: that is the plain lamp's. The charge and what it does
 * live in the Depth; here only the holding of the key, as the game's own using of an item, so the server sees it too,
 * and how the lamp shows its charge as the game shows such things: a bar on its slot in the lamp's violet (as a tool
 * shows its wear, hidden when full), its lens bright to dark in the hand (the models' {@code tremor:charge}), its crank
 * turning while it is wound ({@code tremor:crank}), and its tooltip naming the two keys by their real bindings.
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

    /** Its charge is written on it as it runs down or is wound: the lamp stays held out, not lowered and raised again. */
    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || !oldStack.is(newStack.getItem());
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }

    /** The charge the Depth last wrote on the lamp, 0 to 1 (a lamp never used is full). */
    public static float charge(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.contains(CHARGE) ? data.copyTag().getFloat(CHARGE) : 1f;
    }

    public static void charge(ItemStack stack, float charge) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putFloat(CHARGE, charge));
    }

    private static final String CHARGE = "uv_charge";

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return charge(stack) < 0.999f;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(13 * Math.max(0, Math.min(1, charge(stack))));
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return 0x9E62F2;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("item.tremor.uv_lamp.switch", Component.keybind("key.attack")).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.tremor.uv_lamp.crank", Component.keybind("key.use")).withStyle(ChatFormatting.GRAY));
    }
}
