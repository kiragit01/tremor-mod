package tremor.item;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import tremor.wasteland.BellyEnding;

/**
 * The Rope from the Depth (the owner, 2026-11-15: the bait reworked, with lore and a tooltip saying why and how; its
 * id stays, so old worlds keep it): a piece of the rope the Depth's route lanterns hang on. Given on the belly's shore
 * ({@link BellyEnding}): used on one of the mobs come out of the oil, it ties it, the oil takes it, and it comes home
 * with the player (the click is caught before the mob's own answer, {@link BellyEnding#onEntityInteract}).
 * {@value #USES} uses, shown by the item's own bar (always shown, full at first) and by its tooltip; gone when spent.
 * Anywhere else it does nothing.
 */
public final class BellyLureItem extends Item {
    /** How many mobs the player may bring home: the one place this number lives. */
    public static final int USES = 3;

    public BellyLureItem(Properties properties) {
        super(properties);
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

    /** Why and how, and the uses left. */
    @Override
    public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level level, List<Component> lines,
                                TooltipFlag flag) {
        lines.add(Component.translatable("item.tremor.belly_lure.tie").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.tremor.belly_lure.home").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.tremor.belly_lure.left", stack.getMaxDamage() - stack.getDamageValue())
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
