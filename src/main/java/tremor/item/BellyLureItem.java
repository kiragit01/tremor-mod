package tremor.item;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import tremor.wasteland.BellyEnding;

/**
 * Given on the belly's shore ({@link BellyEnding}): used on one of the mobs come out of the oil, the oil takes it, and
 * it will come home (the click is caught before the mob's own answer, {@link BellyEnding#onEntityInteract}). {@value #USES} uses, shown by the item's own bar (always shown, full at first); gone when spent.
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
}
