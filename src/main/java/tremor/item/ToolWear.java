package tremor.item;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * A blow of a tool or weapon at one of the mod's own struck things (a tick, an ear's feeler, a boil, the seam, the
 * lair's grip and heart, a main nest's tentacles, strand, snakes and heart) wears it as a blow at a mob does (the owner, 2026-12-04: «прочность чтоб тратилась при ударе
 * о клещей»; of the rest: «ну окей давай трать»): none of them is a mob to the game, so the game wears nothing.
 * Vanilla's own wear: Unbreaking counts, a tool worn out breaks, nothing in creative.
 */
public final class ToolWear {
    private ToolWear() {
    }

    /** {@code player}'s main hand struck such a thing ({@link tremor.core.lair.HeartRules#wear}). */
    public static void strike(Player player) {
        ItemStack held = player.getMainHandItem();
        Item item = held.getItem();
        int wear = tremor.core.lair.HeartRules.wear(item instanceof net.minecraft.world.item.SwordItem
                        || item instanceof net.minecraft.world.item.MaceItem || item instanceof net.minecraft.world.item.TridentItem,
                item instanceof net.minecraft.world.item.DiggerItem);
        if (wear > 0) {
            held.hurtAndBreak(wear, player, EquipmentSlot.MAINHAND);
        }
    }
}
