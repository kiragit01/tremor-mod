package tremor.item;

import java.util.function.Function;

import com.google.gson.JsonObject;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.Level;

/**
 * Eight nests' hearts laid round any helmet ({@code data/tremor/recipes/echo_helmet.json}): it keeps all it had, its
 * enchantments, its trim, its name, its wear, and becomes an {@link EchoHelmet}. Not one that is one already.
 */
public final class KeepingRecipe extends ShapedRecipe {
    KeepingRecipe(ShapedRecipe of) {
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

    /** Reads a recipe as the game's own {@code of} does and makes it one that keeps the helmet, this or {@link ResonantRecipe}. */
    record Serializer<V extends CraftingRecipe, K extends V>(RecipeSerializer<V> of, Function<V, K> keeping) implements RecipeSerializer<K> {
        @Override
        public K fromJson(ResourceLocation id, JsonObject json) {
            return keeping.apply(of.fromJson(id, json));
        }

        @Override
        public K fromNetwork(ResourceLocation id, FriendlyByteBuf buf) {
            return keeping.apply(of.fromNetwork(id, buf));
        }

        @Override
        public void toNetwork(FriendlyByteBuf buf, K recipe) {
            of.toNetwork(buf, recipe);
        }
    }
}
