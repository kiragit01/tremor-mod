package tremor.client.hollow.parts;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import tremor.client.hint.SpotHints;
import tremor.hollow.events.FeelerRules;
import tremor.hollow.parts.HollowPart;

/**
 * The hollow's events hinted ({@link SpotHints}; the owner, 2026-12-05: «ну подсказки также можно раскидать на усики, на
 * капкан»): the ear's feelers, cut with shears (a snip each) or a sword or an axe (three strikes each), the hint at the
 * knot they stand out of, with the tool carried nearest the hand (shears if none); and the trap in the floor, sprung by
 * a thing thrown onto it, its hint showing a few of the player's own things in turn and never a tool, so that any
 * thing reads as right and a tool does not read as a thing to break it with («чтоб переключались предметы, чтоб игрок
 * не подумал что в капкан только один конкретный предмет надо, и на всякий случай инструменты для капкана не
 * показывать»), the ring's pointer on its mouth (the small arrow went, 2026-12-05: «стрелка фигово выглядит... там
 * пимпочка у круга вниз которая тоже неплохо читается»). Each tick, the parts within {@value #NEAR} blocks.
 */
public final class PartHints {
    /** Parts this near the player (blocks) are told to the hints. */
    private static final double NEAR = 8;
    /** Things to throw shown at the most, and those shown if the player carries nothing that will do. */
    private static final int THINGS = 4;
    private static final List<ItemStack> COMMON = List.of(new ItemStack(Items.COBBLESTONE), new ItemStack(Items.DIRT),
            new ItemStack(Items.STICK), new ItemStack(Items.ROTTEN_FLESH));
    private static final ItemStack SHEARS = new ItemStack(Items.SHEARS);

    private PartHints() {
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !SpotHints.on() || player.isSpectator()) {
            return;
        }
        for (HollowPart part : mc.level.getEntitiesOfClass(HollowPart.class, player.getBoundingBox().inflate(NEAR),
                p -> p.kind() == HollowPart.EAR || p.kind() == HollowPart.PLATE && p.geom().getBoolean("trap"))) {
            if (part.kind() == HollowPart.EAR) {
                ear(part);
            } else {
                trap(part, player);
            }
        }
    }

    /** An ear alive: its feelers' stages added up, out of three a feeler; a snip of the shears takes a whole one. */
    private static void ear(HollowPart part) {
        if (part.gone()) {
            return; // its block broken: dead, nothing to cut
        }
        int cut = part.hits(), stages = 0;
        for (int f = 0; f < FeelerRules.FEELERS; f++) {
            stages += FeelerRules.stage(cut, f);
        }
        SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.EAR, part, 0);
        s.point(part.getX(), part.getY() + 0.35, part.getZ());
        ItemStack tool = SpotHints.carried(t -> t.is(Items.SHEARS) || t.is(ItemTags.SWORDS) || t.is(ItemTags.AXES));
        s.tool = tool.isEmpty() ? SHEARS : tool;
        s.strikes = FeelerRules.FEELERS * (s.tool.is(Items.SHEARS) ? 1 : FeelerRules.OFF);
        s.done = stages / (double) (FeelerRules.FEELERS * FeelerRules.OFF);
    }

    /** A trap not yet sprung on a thing: its mouth, the things to throw. */
    private static void trap(HollowPart part, LocalPlayer player) {
        SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.TRAP, part, 0);
        s.point(part.getX(), part.getY() + 0.12, part.getZ());
        s.icon = SpotHints.Icon.THROW;
        s.strikes = 1;
        s.done = part.gone() ? 1 : 0; // sprung on a thing: shut for good
        s.items = throwable(player);
    }

    /**
     * A few of the player's own things to throw, the hotbar's first: none that wears (a tool, a weapon, armour), none
     * of the mod's own, one of each; the common ones if they carry nothing of the kind.
     */
    private static List<ItemStack> throwable(LocalPlayer player) {
        Inventory inv = player.getInventory();
        List<ItemStack> found = new ArrayList<>(THINGS);
        for (int i = 0; i < inv.items.size() && found.size() < THINGS; i++) {
            ItemStack s = inv.items.get(i);
            if (s.isEmpty() || s.isDamageableItem() || s.getMaxStackSize() == 1
                    || BuiltInRegistries.ITEM.getKey(s.getItem()).getNamespace().equals(tremor.Tremor.MODID)
                    || found.stream().anyMatch(f -> f.is(s.getItem()))) {
                continue;
            }
            found.add(s.copyWithCount(1));
        }
        return found.isEmpty() ? COMMON : found;
    }
}
