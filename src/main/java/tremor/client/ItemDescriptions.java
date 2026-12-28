package tremor.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import tremor.Tremor;

/**
 * Grey lines under the name of the mod's things that have no tooltip of their own (the owner, 2026-11-24: not all of
 * them were explained): the text of {@code <its key>.desc} where the language has one, wrapped to {@link #WIDTH}.
 */
public final class ItemDescriptions {
    /** The widest a line of it runs (gui pixels), about vanilla's widest tooltips. */
    private static final int WIDTH = 180;

    private ItemDescriptions() {
    }

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(ItemDescriptions::onTooltip);
    }

    private static void onTooltip(ItemTooltipEvent event) {
        if (tremor.item.ResonantHelmetItem.is(event.getItemStack())) {
            event.getToolTip().add(Math.min(1, event.getToolTip().size()), Component.translatable("item.tremor.resonant_helmet.sight")
                    .withStyle(ChatFormatting.GRAY));
        }
        if (tremor.item.EchoHelmet.is(event.getItemStack())) {
            event.getToolTip().add(Math.min(1, event.getToolTip().size()), Component.translatable("item.tremor.echo_helmet.wakes",
                    Component.keybind("key.tremor.click")).withStyle(ChatFormatting.GRAY));
        }
        if (!Tremor.MODID.equals(BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem()).getNamespace())) {
            return;
        }
        String key = event.getItemStack().getDescriptionId() + ".desc";
        if (!I18n.exists(key)) {
            return;
        }
        int at = Math.min(1, event.getToolTip().size()); // under the name
        for (FormattedText line : Minecraft.getInstance().font.getSplitter().splitLines(I18n.get(key), WIDTH, Style.EMPTY)) {
            event.getToolTip().add(at++, Component.literal(line.getString()).withStyle(ChatFormatting.GRAY));
        }
    }
}
