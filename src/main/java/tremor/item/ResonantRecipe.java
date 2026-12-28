package tremor.item;

import net.minecraft.core.HolderLookup;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;

/**
 * Two tremor shards and two amethyst shards laid with any helmet ({@code data/tremor/recipe/resonant_helmet.json}): it
 * keeps all it had, as in {@link KeepingRecipe}, and is resonant ({@link ResonantHelmetItem}). Not one that is already.
 */
public final class ResonantRecipe extends ShapelessRecipe {
    ResonantRecipe(ShapelessRecipe of) {
        super(of.getGroup(), of.category(), of.getResultItem(null), of.getIngredients());
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        return input.items().stream().filter(stack -> stack.is(ItemTags.HEAD_ARMOR)).findFirst().map(ResonantHelmetItem::of)
                .orElseGet(() -> super.assemble(input, registries));
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return super.matches(input, level) && input.items().stream().noneMatch(ResonantHelmetItem::is);
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return TremorItems.RESONANT.get();
    }
}
