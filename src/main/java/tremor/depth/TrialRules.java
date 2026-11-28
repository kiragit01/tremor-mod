package tremor.depth;

import net.minecraftforge.event.TickEvent;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.event.entity.living.LivingUseTotemEvent;
import tremor.Tremor;
import tremor.config.TremorConfig;
import tremor.entity.Belly;
import tremor.item.TremorItems;
import tremor.wasteland.BellyEnding;
import tremor.wasteland.Wasteland;

/**
 * What holds for a player while the trial has them (the wasteland, the Depth and its tunnels, the belly's ending).
 * <p>
 * Being taken is a death, the game's own (the owner, 2026-11-13: "count everything as a death"): the wave, the
 * creature's catch and its lunge from below, the oil and an oil barring a crossing each deal their own killing blow
 * ({@link #take}), and running out of air kills as it does anywhere. So a hardcore world ends with it, each has its
 * death message, and a totem of undying saves: it is spent as the game spends it and the player is put back at the
 * start of the stage they were in ({@link #onUseTotem}), the only mercy. Nothing drops where they died: unless the
 * game's keepInventory rule is on, all they carried goes into the belly's store as their own things
 * ({@link #onLivingDrops}; the creature ate them) and waits in the lamp room on their next run.
 * <p>
 * {@code trial.realDeath} off in the config, for testing: being taken sends the player home unharmed, and so does any
 * blow that would have killed ({@link #onLivingDamage}).
 * <p>
 * Their hunger is full on arrival and does not fall ({@link #onPlayerTick}): without it nobody sprints, so nobody
 * swims fast or outruns the wave, and the trial would be lost before it began.
 * <p>
 * In the Depth nothing is built and the rock resists the pick as the hollow's ground does, by the hollow's own means
 * ({@code tremor.hollow.HollowDigging}): a block a survival or adventure player places is refused ({@link #onPlace};
 * no lights excepted as there: under water a door is air to breathe, and every light down here is the Depth's own),
 * and every block breaks {@code hollow.level.digFactor} times as fast as elsewhere ({@link #onBreakSpeed}).
 * <p>
 * Registered by {@link tremor.Tremor}.
 */
public final class TrialRules {
    /** The killing blows ({@code data/tremor/damage_type}), each with its death message. */
    public static final ResourceKey<DamageType> WAVE = blow("wave"), DEPTH = blow("depth"), BELOW = blow("depth_below"),
            OIL = blow("oil"), BAR = blow("oil_bar");
    /** Whether a totem answered the blow being dealt now. */
    private static boolean totem;

    private TrialRules() {
    }

    private static ResourceKey<DamageType> blow(String name) {
        return ResourceKey.create(Registries.DAMAGE_TYPE, new ResourceLocation(Tremor.MODID, name));
    }

    /**
     * Whether the trial cannot take {@code player} now: each taken player runs a trial of their own
     * ({@link TrialRuns}), so only one already in it, or with no slot free inside the world border (or no trial's
     * dimension). Every door asks this before anything is spent or anyone held.
     */
    public static boolean busy(ServerPlayer player) {
        return !TrialRuns.canTake(player);
    }

    /** Whether {@code level} is one of the trial's own places. */
    public static boolean in(Level level) {
        return Wasteland.is(level) || Depth.is(level);
    }

    /** The trial's own things, which are no player's: never kept for them. */
    public static boolean own(ItemStack stack) {
        return stack.is(TremorItems.UV_LAMP.get()) || stack.is(TremorItems.LAMP.get()) || stack.is(TremorItems.BELLY_LURE.get());
    }

    /**
     * The trial takes {@code player}: the one path every way of being taken ends in. Deals the killing blow of
     * {@code cause}; then the player is dead (the trial's {@code onLivingDeath} listeners end their events) or a totem
     * saved them ({@link #onUseTotem}). False if no blow was dealt, the real death being off or the player a film's
     * camera (creative, a spectator): the caller sends them home unharmed, as the prototype did.
     */
    public static boolean take(ServerPlayer player, ResourceKey<DamageType> cause) {
        if (!TremorConfig.COMMON.trial.realDeath.get()) {
            return false;
        }
        // The crafting grid and the cursor go back into the inventory first: carried too, the death would throw them
        // out where the player died.
        player.closeContainer();
        player.inventoryMenu.removed(player);
        totem = false;
        player.hurt(new DamageSource(player.server.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(cause)), Float.MAX_VALUE);
        return player.isDeadOrDying() || totem;
    }

    /**
     * A totem of undying answers a blow in the trial: the game spends it and the player lives, and the stage they
     * were in puts them back at its start.
     */
    public static void onUseTotem(LivingUseTotemEvent use) {
        if (use.getEntity() instanceof ServerPlayer player && (Wasteland.saved(player) || Depth.saved(player))) {
            totem = true;
        }
    }

    /**
     * Nothing drops where the trial killed: what the player carried (the death's drops, with the crafting grid and the
     * cursor) is the belly's, as their own things. Highest priority: before anyone else takes the drops for theirs.
     */
    public static void onLivingDrops(LivingDropsEvent drops) {
        if (drops.getEntity() instanceof ServerPlayer player && in(player.level())) {
            List<ItemStack> things = new ArrayList<>();
            for (ItemEntity drop : drops.getDrops()) {
                things.add(drop.getItem());
            }
            List<ItemStack> loose = tremor.hollow.HollowRules.takeLoose(player);
            if (player.level().getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY)) {
                loose.forEach(player.getInventory()::placeItemBackInInventory); // kept with the rest, not thrown out
            } else {
                things.addAll(loose);
            }
            things.removeIf(TrialRules::own);
            Belly.keepThings(player.server, player.getUUID(), things);
            Tremor.LOGGER.info("trial: {} died, {} stacks of theirs go into the belly", player.getGameProfile().getName(),
                    things.stream().filter(s -> !s.isEmpty()).count());
            drops.setCanceled(true);
        }
    }

    /** Nor any experience: there is nobody to pick it up there. */
    public static void onExperienceDrop(LivingExperienceDropEvent drop) {
        if (drop.getEntity() instanceof ServerPlayer player && in(player.level())) {
            drop.setCanceled(true);
        }
    }

    /**
     * Hunger held full in the trial's places, from the first tick there (under the black of arrival). The food bar is
     * kept at its top and, once the saturation under it is spent as the game spends it, so is the exhaustion that
     * would take a point off it: so the bar never moves, and healing stays the slow kind a full bar gives (holding
     * the saturation up instead would heal as fast as drowning hurts).
     */
    public static void onPlayerTick(TickEvent.PlayerTickEvent tick) {
        if (tick.phase != TickEvent.Phase.END) {
            return;
        }
        if (tick.player instanceof ServerPlayer player && !player.isCreative() && !player.isSpectator()
                && in(player.level())) {
            net.minecraft.world.food.FoodData food = player.getFoodData();
            if (food.getFoodLevel() < 20) {
                food.setFoodLevel(20);
            }
            if (food.getSaturationLevel() <= 0) {
                food.setExhaustion(0);
            }
        }
    }

    /** A survival or adventure player places no block in the Depth; the stack stays theirs. */
    public static void onPlace(net.minecraftforge.event.level.BlockEvent.EntityPlaceEvent place) {
        if (place.getEntity() instanceof ServerPlayer player && !player.isCreative() && !player.isSpectator()
                && Depth.is(player.level())) {
            place.setCanceled(true);
            player.containerMenu.sendAllDataToRemote(); // the client showed the placing and took one off its stack
        }
    }

    /** The Depth's blocks are as slow to give as the hollow's. Both sides: the client predicts the breaking. */
    public static void onBreakSpeed(net.minecraftforge.event.entity.player.PlayerEvent.BreakSpeed dig) {
        net.minecraft.world.entity.player.Player player = dig.getEntity();
        if (!player.isCreative() && !player.isSpectator() && Depth.is(player.level())) {
            dig.setNewSpeed(dig.getNewSpeed() * TremorConfig.COMMON.hollow.level.digFactor.get().floatValue());
        }
    }

    /**
     * With the real death off: a blow that would kill the trial's player is not dealt, their health is made whole,
     * and they are taken home unharmed instead, as when the creature catches them then. After armour and effects,
     * before the health changes: the one place every blow passes, {@code /kill} too.
     */
    public static void onLivingDamage(LivingDamageEvent hit) {
        if (!TremorConfig.COMMON.trial.realDeath.get() && hit.getEntity() instanceof ServerPlayer player
                && hit.getAmount() >= player.getHealth() + player.getAbsorptionAmount()
                && (Wasteland.taken(player) || Depth.taken(player, hit.getSource().getMsgId())
                || BellyEnding.taken(player))) {
            hit.setAmount(0);
            // Whole, too: the blows before this one were dealt (drowning's, two a second), and a player sent home at a
            // heart died there of the next small hurt (a fall 11 s after, in trialedge's run).
            player.setHealth(player.getMaxHealth());
        }
    }
}
