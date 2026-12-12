package tremor.item;

import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.common.Tags;
import tremor.core.lair.NestDrag;

/**
 * A player's blow at a part of the creature's flesh, by the weapon's damage and not its kind ({@link NestDrag#blow}): the
 * attack damage the player has with it in hand (shears cut flesh as an iron sword does), its Sharpness as vanilla adds
 * it, as far as the swing has come back, half again critical. The owner, 2026-12-06: «надо многие механики переносить
 * относительно урона (?) типа те же усики в изнанке, игрок с деревянным мечом и с незеритовым должны одинаково бить по
 * количеству, наверное это странно, ведь игрок прокачивается».
 */
public final class Blows {
    /** Shears cut the creature's flesh as an iron sword does: the iron sword's attack over a bare hand's. */
    public static final double SHEARS = 5;

    private Blows() {
    }

    /** The damage of {@code player}'s blow now with what they hold (server); their swing then comes back anew. */
    public static double struck(Player player) {
        return struck(player, 0, 0, 0);
    }

    /**
     * {@link #struck(Player)} at a part of {@code life} whose own numbers say a bare hand (or anything that strikes as
     * one) takes it in {@code hand} full blows and shears in {@code shears} (0: by their damage): what such a blow
     * takes, as far as its swing had come back (the owner, 2026-12-06, his numbers for each part).
     */
    public static double struck(Player player, double life, int hand, int shears) {
        ItemStack stack = player.getMainHandItem();
        double attack = player.getAttributeValue(Attributes.ATTACK_DAMAGE) + (stack.is(Tags.Items.TOOLS_SHEAR) ? SHEARS : 0);
        double bonus = player.level() instanceof ServerLevel level ? EnchantmentHelper.modifyDamage(level, stack, player,
                player.damageSources().playerAttack(player), (float) attack) - attack : 0;
        double charge = player.getAttackStrengthScale(0.5F);
        boolean critical = critical(player, charge);
        player.resetAttackStrengthTicker();
        double damage = NestDrag.blow(attack, bonus, charge, critical);
        int own = own(player, stack, attack, hand, shears);
        // No attack left (Weakness on a bare hand or a light blade) takes nothing, as from a mob: it was 0/0 or x/0 here,
        // and x/0 overflowed NestDrag.strike (a part's least step, which 0 still is, as 0/0 came to).
        return own > 0 ? (attack > 0 ? damage / attack * life / own : 0) : damage;
    }

    /** The part's own count for what {@code stack} is ({@code attack} with it in hand): shears', a bare hand's, or 0. */
    private static int own(Player player, ItemStack stack, double attack, int hand, int shears) {
        return stack.is(Tags.Items.TOOLS_SHEAR) ? shears
                : attack <= player.getAttributeBaseValue(Attributes.ATTACK_DAMAGE) ? hand : 0;
    }

    /** Vanilla's critical strike: the swing back, falling, not climbing, in water, blinded, riding nor sprinting. */
    public static boolean critical(Player player, double charge) {
        return charge > 0.9 && player.fallDistance > 0 && !player.onGround() && !player.onClimbable() && !player.isInWater()
                && !player.hasEffect(MobEffects.BLINDNESS) && !player.isPassenger() && !player.isSprinting();
    }

    /**
     * A full swing's damage with {@code stack} in hand, not critical, from the item alone (either side: what the hints
     * count the blows by): a bare hand's, the item's own attack over it, shears as an iron sword, Sharpness as vanilla
     * adds it.
     */
    public static double full(Player player, ItemStack stack) {
        double[] attack = {player.getAttributeBaseValue(Attributes.ATTACK_DAMAGE) + (stack.is(Tags.Items.TOOLS_SHEAR) ? SHEARS : 0)};
        stack.getAttributeModifiers().forEach(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.is(Attributes.ATTACK_DAMAGE) && modifier.operation() == AttributeModifier.Operation.ADD_VALUE) {
                attack[0] += modifier.amount();
            }
        });
        // shortcut: of the enchantments only Sharpness (vanilla's 1 at its first level, a half more each next), not Smite's
        // nor Bane's, which count against undead and arthropods alone
        int sharpness = player.level().registryAccess().lookup(Registries.ENCHANTMENT).flatMap(r -> r.get(Enchantments.SHARPNESS))
                .map(stack.getEnchantments()::getLevel).orElse(0);
        return attack[0] + (sharpness > 0 ? 0.5 * sharpness + 0.5 : 0);
    }

    /** {@link #full(Player, ItemStack)} at a part of {@code life} with its own counts ({@link #struck(Player, double, int, int)}). */
    public static double full(Player player, ItemStack stack, double life, int hand, int shears) {
        double attack = full(player, stack);
        int own = own(player, stack, attack, hand, shears);
        return own > 0 ? life / own : attack;
    }
}
