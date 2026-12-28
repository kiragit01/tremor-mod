package tremor.item;

import net.minecraft.core.RegistryAccess;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.Tags;

/**
 * Two tremor shards and two amethyst shards laid with any helmet ({@code data/tremor/recipes/resonant_helmet.json}): it
 * keeps all it had, as in {@link KeepingRecipe}, and is resonant ({@link ResonantHelmetItem}). Not one that is already.
 */
public final class ResonantRecipe extends ShapelessRecipe {
    ResonantRecipe(ShapelessRecipe of) {
        super(of.getId(), of.getGroup(), of.category(), of.getResultItem(null), of.getIngredients());
    }

    @Override
    public ItemStack assemble(CraftingContainer container, RegistryAccess registries) {
        return container.getItems().stream().filter(stack -> stack.is(Tags.Items.ARMORS_HELMETS)).findFirst().map(ResonantHelmetItem::of)
                .orElseGet(() -> super.assemble(container, registries));
    }

    @Override
    public boolean matches(CraftingContainer container, Level level) {
        return super.matches(container, level) && container.getItems().stream().noneMatch(ResonantHelmetItem::is);
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return TremorItems.RESONANT.get();
    }
}
