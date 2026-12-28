package tremor.item;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import tremor.Tremor;

/**
 * The resonant helmet (the owner, 2026-11-21/22): an iron helmet with two lenses of amethyst and the tremor's shards
 * over the eyes. Worn, it shows a lair's small one opening its stone on its heart as it strikes, the moment a blow kills
 * one ({@code tremor.core.lair.HeartRules}; drawn by {@code tremor.client.lair.WorldLairClient}); to anyone else they
 * strike shut. It is made of an iron helmet and guards as one (the owner: the price is a better helmet left off).
 * Eight nests' hearts laid round it, as round any helmet, make it an {@link EchoHelmet}.
 */
public final class ResonantHelmetItem extends ArmorItem {
    private static final String WORN = new ResourceLocation(Tremor.MODID, "textures/models/armor/resonant_helmet_layer_1.png").toString();

    public ResonantHelmetItem(Properties properties) {
        super(ArmorMaterials.IRON, Type.HELMET, properties); // an iron helmet's durability, as on 1.21.1
    }

    /** Whether {@code entity} has one on its head. */
    public static boolean worn(LivingEntity entity) {
        return entity.getItemBySlot(EquipmentSlot.HEAD).getItem() instanceof ResonantHelmetItem;
    }

    @Override
    public String getArmorTexture(ItemStack stack, Entity entity, EquipmentSlot slot, String type) {
        return WORN;
    }

    @Override
    public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level level, List<Component> lines,
                                TooltipFlag flag) {
        lines.add(Component.translatable("item.tremor.resonant_helmet.sight").withStyle(ChatFormatting.GRAY));
    }
}
