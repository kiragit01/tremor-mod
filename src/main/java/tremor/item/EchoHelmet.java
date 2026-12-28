package tremor.item;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * Any helmet with eight nests' hearts grown into it ({@link KeepingRecipe}; the owner, 2026-12-28: «вайбом как с разным
 * дизайном на броню, типа и тут наносить на разные шлема»): it stays what it was, and lets its wearer hear the world as the
 * creature does ({@link tremor.hearing.Echolocation#click}). How it looks: {@code tremor.client.echo.EchoLook}.
 */
public final class EchoHelmet {
    private static final String GROWN = "tremor_echo";

    private EchoHelmet() {
    }

    public static boolean is(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.contains(GROWN);
    }

    /** Whether {@code entity} has one on its head. */
    public static boolean worn(LivingEntity entity) {
        return is(entity.getItemBySlot(EquipmentSlot.HEAD));
    }

    /** {@code helmet} with the hearts in it. */
    public static ItemStack of(ItemStack helmet) {
        ItemStack grown = helmet.copyWithCount(1);
        CustomData.update(DataComponents.CUSTOM_DATA, grown, tag -> tag.putBoolean(GROWN, true));
        return grown;
    }
}
