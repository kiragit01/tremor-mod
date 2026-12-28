package tremor.item;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import tremor.Tremor;

/**
 * The resonant helmet (the owner, 2026-11-21/22): an iron helmet with two lenses of amethyst and the tremor's shards
 * over the eyes. Worn, it shows a lair's small one opening its stone on its heart as it strikes, the moment a blow kills
 * one ({@code tremor.core.lair.HeartRules}; drawn by {@code tremor.client.lair.WorldLairClient}); to anyone else they
 * strike shut. It is made of an iron helmet and guards as one (the owner: the price is a better helmet left off).
 * Eight hearts torn out of nests by hand, laid round it, make it the echo helmet (the owner, 2026-12-28: «если собрал их и
 * выложил вокруг резонансного шлема, то вот тебе улучшение. и тогда типа надо будет как минимум два-три логова
 * залутать»; {@link KeepingRecipe}): its key clicks with it, and its wearer hears the world as the creature does for a
 * while, as the creature hears the click ({@code tremor.hearing.Echolocation#click}).
 */
public final class ResonantHelmetItem extends ArmorItem {
    private final boolean echo;
    private final ResourceLocation worn;

    public ResonantHelmetItem(Properties properties, boolean echo) {
        super(ArmorMaterials.IRON, Type.HELMET, properties.durability(Type.HELMET.getDurability(15)));
        this.echo = echo;
        worn = ResourceLocation.fromNamespaceAndPath(Tremor.MODID,
                "textures/models/armor/" + (echo ? "echo" : "resonant") + "_helmet_layer_1.png");
    }

    /** Whether {@code entity} has one on its head, either of the two. */
    public static boolean worn(LivingEntity entity) {
        return entity.getItemBySlot(EquipmentSlot.HEAD).getItem() instanceof ResonantHelmetItem;
    }

    /** Whether {@code entity} has one on its head that clicks: the echo helmet. */
    public static boolean clicks(LivingEntity entity) {
        return entity.getItemBySlot(EquipmentSlot.HEAD).getItem() instanceof ResonantHelmetItem helmet && helmet.echo;
    }

    @Override
    public ResourceLocation getArmorTexture(ItemStack stack, Entity entity, EquipmentSlot slot, ArmorMaterial.Layer layer,
                                            boolean innerModel) {
        return worn;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("item.tremor.resonant_helmet.sight").withStyle(ChatFormatting.GRAY));
        if (echo) {
            lines.add(Component.translatable("item.tremor.echo_helmet.click", Component.keybind("key.tremor.click")).withStyle(ChatFormatting.GRAY));
        }
    }
}
