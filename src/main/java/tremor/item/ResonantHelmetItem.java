package tremor.item;

import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import tremor.Tremor;

/**
 * A resonant helmet (the owner, 2026-11-21/22): two lenses of amethyst and the tremor's shards over the eyes. Worn, it
 * shows a lair's small one opening its stone on its heart as it strikes, the moment a blow kills one
 * ({@code tremor.core.lair.HeartRules}; drawn by {@code tremor.client.lair.WorldLairClient}); to anyone else they strike
 * shut. Any helmet is made one ({@link ResonantRecipe}; the owner, 2026-12-28: «другие шлемы можно было бы сделать
 * резонансными») and stays what it was, as an {@link EchoHelmet} does; one may be both. How the lenses look:
 * {@code tremor.client.HelmetLook}. The item itself is the iron one of before 2.6.0, kept for the worlds that have it.
 */
public final class ResonantHelmetItem extends ArmorItem {
    private static final String MADE = "tremor_resonant";
    private static final ResourceLocation WORN = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "textures/models/armor/resonant_helmet_layer_1.png");

    public ResonantHelmetItem(Properties properties) {
        super(ArmorMaterials.IRON, Type.HELMET, properties.durability(Type.HELMET.getDurability(15)));
    }

    /** Whether {@code stack} is a resonant helmet, made of any or the old one. */
    public static boolean is(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return stack.getItem() instanceof ResonantHelmetItem || data != null && data.contains(MADE);
    }

    /** Whether {@code entity} has one on its head. */
    public static boolean worn(LivingEntity entity) {
        return is(entity.getItemBySlot(EquipmentSlot.HEAD));
    }

    /** {@code helmet} with the lenses on it. */
    public static ItemStack of(ItemStack helmet) {
        ItemStack made = helmet.copyWithCount(1);
        CustomData.update(DataComponents.CUSTOM_DATA, made, tag -> tag.putBoolean(MADE, true));
        return made;
    }

    @Override
    public ResourceLocation getArmorTexture(ItemStack stack, Entity entity, EquipmentSlot slot, ArmorMaterial.Layer layer,
                                            boolean innerModel) {
        return WORN;
    }
}
