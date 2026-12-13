package tremor.client.hollow.parts;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import tremor.client.hint.SpotHints;
import tremor.core.lair.NestDrag;
import tremor.hollow.events.FeelerRules;
import tremor.hollow.parts.HollowPart;
import net.minecraftforge.event.TickEvent;
import tremor.item.Blows;

/**
 * The hollow's events hinted ({@link SpotHints}; the owner, 2026-12-05: «ну подсказки также можно раскидать на усики, на
 * капкан»): the ear's feelers, cut with shears (a snip each) or by blows (as many as their damage takes), the hint at the
 * knot they stand out of, with the tool carried nearest the hand (shears if none); and the trap in the floor, sprung by
 * a thing thrown onto it, its hint showing a few of the player's own things in turn and never a tool, so that any
 * thing reads as right and a tool does not read as a thing to break it with («чтоб переключались предметы, чтоб игрок
 * не подумал что в капкан только один конкретный предмет надо, и на всякий случай инструменты для капкана не
 * показывать»), the ring's pointer on its mouth (the small arrow went, 2026-12-05: «стрелка фигово выглядит... там
 * пимпочка у круга вниз которая тоже неплохо читается»). Each tick, the parts within {@value #NEAR} blocks.
 */
public final class PartHints {
    /** Parts this near the player (blocks) are told to the hints; the twins' cord (at the first heart) this near. */
    private static final double NEAR = 8, TWINS = 40;
    /** Things to throw shown at the most, and those shown if the player carries nothing that will do. */
    private static final int THINGS = 4;
    private static final List<ItemStack> COMMON = List.of(new ItemStack(Items.COBBLESTONE), new ItemStack(Items.DIRT),
            new ItemStack(Items.STICK), new ItemStack(Items.ROTTEN_FLESH));
    private static final ItemStack SHEARS = new ItemStack(Items.SHEARS);

    private PartHints() {
    }

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !SpotHints.on() || player.isSpectator()) {
            return;
        }
        long now = mc.level.getGameTime();
        for (HollowPart part : mc.level.getEntitiesOfClass(HollowPart.class, player.getBoundingBox().inflate(NEAR),
                p -> p.kind() == HollowPart.EAR || p.kind() == HollowPart.PLATE && p.geom().getBoolean("trap")
                        || p.kind() == HollowPart.PLUG && p.geom().getBoolean("throat")
                        || p.kind() == HollowPart.BUD && !p.geom().getBoolean("self"))) {
            switch (part.kind()) {
                case HollowPart.EAR -> ear(part, player);
                case HollowPart.PLATE -> trap(part, player);
                case HollowPart.PLUG -> throat(part, now);
                default -> boil(part, player);
            }
        }
        for (HollowPart part : mc.level.getEntitiesOfClass(HollowPart.class, player.getBoundingBox().inflate(TWINS),
                p -> p.kind() == HollowPart.TWIN)) {
            twin(part, now);
        }
    }

    /**
     * The throat, the way shut while it hears (any sound by its ear or by it; a sneak makes none) and open after a quiet
     * while: the player's own sneak key on a key cap (the owner, 2026-12-05: «типа с надписью шифт? ну тоже можно»).
     * Open: done (it shows only while shut; opened by them: learnt).
     */
    private static void throat(HollowPart part, long now) {
        int[] c = part.geom().getIntArray("cells");
        int n = c.length / 3;
        double x = 0, y = 0, z = 0;
        for (int i = 0; i < n; i++) {
            x += c[3 * i];
            y += c[3 * i + 1];
            z += c[3 * i + 2];
        }
        SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.THROAT, part, 0);
        if (n == 0) {
            s.point(part.getX(), part.getY() + 0.5, part.getZ());
        } else {
            s.point(x / n + 0.5, y / n + 0.5, z / n + 0.5);
        }
        s.icon = SpotHints.Icon.KEY;
        s.key = SpotHints.keyName(Minecraft.getInstance().options.keyShift);
        s.done = part.openTicks(now) > 0 ? 1 : 0;
    }

    /**
     * A boil, of the tentacles holding a hollow's heart or of an overgrown way: any blow counts (a fist too), by its
     * damage; the blade carried nearest shown if there is one (the owner, 2026-12-05: «да надо»), with the full blows it
     * takes.
     */
    private static void boil(HollowPart part, LocalPlayer player) {
        SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.BOIL, part, 0);
        s.point(part.getX(), part.getY(), part.getZ());
        s.tool = SpotHints.carried(t -> t.is(ItemTags.SWORDS) || t.is(ItemTags.AXES));
        s.strikes = NestDrag.blows(Blows.full(player, s.tool, part.life(), part.hand(), 0), part.life());
        s.done = part.gone() ? 1 : part.hits() / (double) NestDrag.THROUGH;
    }

    /**
     * The twins, one heart broken: the mark on the other while its count runs (the owner, 2026-12-05: «можно тоже»);
     * both broken: done.
     */
    private static void twin(HollowPart part, long now) {
        int broken = part.brokenTwin();
        if (broken == 0 || part.secondsLeft(now) < 0 && !part.gone()) {
            return;
        }
        BlockPos other = BlockPos.of(part.geom().getLong(broken == 2 ? "a" : "b"));
        SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.TWIN, part, 0);
        s.point(other.getX() + 0.5, other.getY() + 0.5, other.getZ() + 0.5);
        s.icon = SpotHints.Icon.GO;
        s.done = part.gone() ? 1 : 0;
    }

    /**
     * An ear alive: how far its feelers are cut, all of them; a snip of the shears takes a whole one, a blow its damage
     * of one ({@link FeelerRules#LIFE}).
     */
    private static void ear(HollowPart part, LocalPlayer player) {
        if (part.gone()) {
            return; // its block broken: dead, nothing to cut
        }
        int cut = part.hits(), through = 0;
        for (int f = 0; f < FeelerRules.FEELERS; f++) {
            through += FeelerRules.hits(cut, f);
        }
        SpotHints.Spot s = SpotHints.spot(SpotHints.Thing.EAR, part, 0);
        s.point(part.getX(), part.getY() + 0.35, part.getZ());
        ItemStack tool = SpotHints.carried(t -> t.is(Items.SHEARS) || t.is(ItemTags.SWORDS) || t.is(ItemTags.AXES));
        s.tool = tool.isEmpty() ? SHEARS : tool;
        s.strikes = FeelerRules.FEELERS * NestDrag.blows(Blows.full(player, s.tool, FeelerRules.LIFE, FeelerRules.HAND,
                FeelerRules.SHEARS), FeelerRules.LIFE);
        s.done = through / (double) (FeelerRules.FEELERS * NestDrag.THROUGH);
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
