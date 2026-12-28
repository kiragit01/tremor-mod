package tremor.item;

import com.google.gson.JsonObject;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.Level;

/**
 * Eight nests' hearts laid round any helmet ({@code data/tremor/recipes/echo_helmet.json}): it keeps all it had, its
 * enchantments, its trim, its name, its wear, and becomes an {@link EchoHelmet}. Not one that is one already.
 */
public final class KeepingRecipe extends ShapedRecipe {
    private KeepingRecipe(ShapedRecipe of) {
        super(of.getId(), of.getGroup(), of.category(), of.getWidth(), of.getHeight(), of.getIngredients(), of.getResultItem(null),
                of.showNotification());
    }

    @Override
    public ItemStack assemble(CraftingContainer container, RegistryAccess registries) {
        return container.getItems().stream().filter(stack -> !stack.isEmpty() && !stack.is(TremorItems.NEST_HEART.get())).findFirst()
                .map(EchoHelmet::of).orElseGet(() -> super.assemble(container, registries));
    }

    @Override
    public boolean matches(CraftingContainer container, Level level) {
        return super.matches(container, level) && container.getItems().stream().noneMatch(EchoHelmet::is);
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return TremorItems.KEEPING.get();
    }

    static final class Serializer implements RecipeSerializer<KeepingRecipe> {
        @Override
        public KeepingRecipe fromJson(ResourceLocation id, JsonObject json) {
            return new KeepingRecipe(RecipeSerializer.SHAPED_RECIPE.fromJson(id, json));
        }

        @Override
        public KeepingRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buf) {
            return new KeepingRecipe(RecipeSerializer.SHAPED_RECIPE.fromNetwork(id, buf));
        }

        @Override
        public void toNetwork(FriendlyByteBuf buf, KeepingRecipe recipe) {
            RecipeSerializer.SHAPED_RECIPE.toNetwork(buf, recipe);
        }
    }
}
